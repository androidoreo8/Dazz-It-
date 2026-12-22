//! Unified read-only Symphonia PCM decoder for Tier C (managed mixer) and DSP paths.
//!
//! Strictly decoding only: never touches `fidelity.rs` or sets `OutputStatus`.
//! Supports FLAC, WAV, integer PCM, and ALAC out of the box using the existing
//! `symphonia` feature flags in `rust-core/Cargo.toml`.

use std::collections::VecDeque;
use std::fs::File;
use std::path::Path;

use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::{
    Decoder, DecoderOptions, CODEC_TYPE_ALAC, CODEC_TYPE_FLAC, CODEC_TYPE_PCM_S16LE,
    CODEC_TYPE_PCM_S24LE, CODEC_TYPE_PCM_S32LE,
};
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::formats::{FormatOptions, FormatReader, SeekMode, SeekTo};
use symphonia::core::io::{MediaSource, MediaSourceStream};
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use symphonia::core::units::Time;

use crate::api::PlayerError;

fn decode_err(err: impl std::fmt::Display) -> PlayerError {
    PlayerError::Decode {
        msg: err.to_string(),
    }
}

/// Stream format metadata discovered from a decoded audio track.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DecodedFormat {
    pub sample_rate: u32,
    pub channels: u8,
    pub bit_depth: u16,
    pub total_frames: Option<u64>,
    pub duration_ms: Option<u64>,
}

/// Stateful Symphonia decoding session yielding interleaved `f32` PCM frames.
pub struct DecodeSession {
    reader: Box<dyn FormatReader>,
    decoder: Box<dyn Decoder>,
    track_id: u32,
    format: DecodedFormat,
    /// Interleaved `f32` samples buffered across Symphonia packet boundaries.
    pending: VecDeque<f32>,
    /// Current playback cursor measured in decoded frames.
    position_frames: u64,
    eof: bool,
}

impl DecodeSession {
    /// Opens a local audio file path for streaming `f32` PCM decoding.
    pub fn open_path(path: impl AsRef<Path>) -> Result<Self, PlayerError> {
        let p = path.as_ref();
        let file = File::open(p).map_err(|e| PlayerError::Io { msg: e.to_string() })?;
        let ext = p.extension().and_then(|s| s.to_str());
        Self::from_source(Box::new(file), ext)
    }

    /// Opens a raw file descriptor (Android `ParcelFileDescriptor.detachFd()`).
    /// Takes ownership of `input_fd` on Unix/Android.
    pub fn open_fd(input_fd: i32, hint_ext: Option<&str>) -> Result<Self, PlayerError> {
        #[cfg(unix)]
        {
            use std::os::unix::io::FromRawFd;
            if input_fd < 0 {
                return Err(PlayerError::Io {
                    msg: format!("Invalid file descriptor: {input_fd}"),
                });
            }
            let file = unsafe { File::from_raw_fd(input_fd) };
            Self::from_source(Box::new(file), hint_ext)
        }
        #[cfg(not(unix))]
        {
            let _ = (input_fd, hint_ext);
            Err(PlayerError::Io {
                msg: "Raw fd decoding is only supported on Unix/Android".into(),
            })
        }
    }

    /// Opens any `MediaSource` (file, memory cursor, etc.) with an optional extension hint.
    pub fn from_source(
        source: Box<dyn MediaSource>,
        hint_ext: Option<&str>,
    ) -> Result<Self, PlayerError> {
        let mss = MediaSourceStream::new(source, Default::default());
        let mut hint = Hint::new();
        if let Some(ext) = hint_ext {
            if !ext.is_empty() {
                hint.with_extension(ext);
            }
        }

        let probed = symphonia::default::get_probe()
            .format(
                &hint,
                mss,
                &FormatOptions::default(),
                &MetadataOptions::default(),
            )
            .map_err(decode_err)?;
        let reader = probed.format;

        let track = reader
            .default_track()
            .ok_or_else(|| decode_err("Missing default audio track"))?;
        let track_id = track.id;
        let params = &track.codec_params;

        if !matches!(
            params.codec,
            CODEC_TYPE_FLAC
                | CODEC_TYPE_ALAC
                | CODEC_TYPE_PCM_S16LE
                | CODEC_TYPE_PCM_S24LE
                | CODEC_TYPE_PCM_S32LE
        ) {
            return Err(decode_err(format!(
                "Codec {:?} is not yet enabled in unified Rust decoder",
                params.codec
            )));
        }

        let decoder = symphonia::default::get_codecs()
            .make(params, &DecoderOptions::default())
            .map_err(decode_err)?;
        let dparams = decoder.codec_params();

        let (bit_depth, channels) = if params.codec == CODEC_TYPE_ALAC {
            if let Some(cookie) = params.extra_data.as_deref().filter(|v| v.len() >= 24) {
                (u16::from(cookie[5]), cookie[9])
            } else {
                (
                    dparams
                        .bits_per_sample
                        .or(params.bits_per_sample)
                        .unwrap_or(16) as u16,
                    dparams.channels.map_or(2, |c| c.count()) as u8,
                )
            }
        } else {
            (
                dparams
                    .bits_per_sample
                    .or(params.bits_per_sample)
                    .unwrap_or(16) as u16,
                dparams.channels.map_or(2, |c| c.count()) as u8,
            )
        };

        let sample_rate = dparams.sample_rate.or(params.sample_rate).unwrap_or(0);
        if sample_rate == 0 || channels == 0 {
            return Err(decode_err("Invalid sample rate or channel count"));
        }

        let total_frames = dparams.n_frames.or(params.n_frames);
        let duration_ms =
            total_frames.map(|frames| (frames as u128 * 1000 / sample_rate as u128) as u64);

        Ok(Self {
            reader,
            decoder,
            track_id,
            format: DecodedFormat {
                sample_rate,
                channels,
                bit_depth,
                total_frames,
                duration_ms,
            },
            pending: VecDeque::new(),
            position_frames: 0,
            eof: false,
        })
    }

    pub fn format(&self) -> DecodedFormat {
        self.format
    }

    pub fn position_ms(&self) -> u64 {
        (self.position_frames as u128 * 1000 / self.format.sample_rate as u128) as u64
    }

    pub fn is_eof(&self) -> bool {
        self.eof && self.pending.is_empty()
    }

    /// Reads up to `max_frames` interleaved `f32` PCM frames (normalized `[-1.0, 1.0]`).
    /// Returns an empty `Vec` only when end-of-stream has been reached.
    pub fn read_f32(&mut self, max_frames: usize) -> Result<Vec<f32>, PlayerError> {
        if max_frames == 0 {
            return Ok(Vec::new());
        }
        let ch = usize::from(self.format.channels);
        let want_samples = max_frames.saturating_mul(ch);

        while self.pending.len() < want_samples && !self.eof {
            if !self.decode_next_packet()? {
                self.eof = true;
                break;
            }
        }

        let take = want_samples.min(self.pending.len());
        let aligned_take = (take / ch) * ch;
        let mut out = Vec::with_capacity(aligned_take);
        for _ in 0..aligned_take {
            if let Some(s) = self.pending.pop_front() {
                out.push(s);
            }
        }
        self.position_frames += (out.len() / ch) as u64;
        Ok(out)
    }

    /// Seeks to `position_ms` using accurate packet seeking and clears buffered samples.
    pub fn seek_ms(&mut self, position_ms: u64) -> Result<u64, PlayerError> {
        let clamped_ms = self
            .format
            .duration_ms
            .map_or(position_ms, |dur| position_ms.min(dur));
        let seconds = clamped_ms / 1000;
        let frac = (clamped_ms % 1000) as f64 / 1000.0;
        let seeked = self
            .reader
            .seek(
                SeekMode::Accurate,
                SeekTo::Time {
                    time: Time::new(seconds, frac),
                    track_id: Some(self.track_id),
                },
            )
            .map_err(decode_err)?;
        self.decoder.reset();
        self.pending.clear();
        self.eof = false;
        self.position_frames = seeked.actual_ts;
        Ok(self.position_ms())
    }

    fn decode_next_packet(&mut self) -> Result<bool, PlayerError> {
        loop {
            let packet = match self.reader.next_packet() {
                Ok(p) => p,
                Err(SymphoniaError::IoError(e))
                    if e.kind() == std::io::ErrorKind::UnexpectedEof =>
                {
                    return Ok(false);
                }
                Err(SymphoniaError::ResetRequired) => {
                    self.decoder.reset();
                    continue;
                }
                Err(e) => return Err(decode_err(e)),
            };

            if packet.track_id() != self.track_id {
                continue;
            }

            let decoded = match self.decoder.decode(&packet) {
                Ok(buf) => buf,
                Err(SymphoniaError::DecodeError(_)) => continue,
                Err(SymphoniaError::IoError(_)) => continue,
                Err(e) => return Err(decode_err(e)),
            };

            let spec = *decoded.spec();
            let frames = decoded.frames();
            if frames == 0 {
                continue;
            }

            let mut sample_buf = SampleBuffer::<f32>::new(frames as u64, spec);
            sample_buf.copy_interleaved_ref(decoded);
            self.pending.extend(sample_buf.samples().iter().copied());
            return Ok(true);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    /// Builds a valid stereo 16-bit PCM WAV in memory containing a 440 Hz sine wave.
    fn make_wav_bytes(sample_rate: u32, frames: u32) -> Vec<u8> {
        let channels = 2u16;
        let bits = 16u16;
        let block_align = channels * (bits / 8);
        let data_len = frames * u32::from(block_align);
        let mut buf = Vec::with_capacity(44 + data_len as usize);
        buf.extend_from_slice(b"RIFF");
        buf.extend_from_slice(&(36 + data_len).to_le_bytes());
        buf.extend_from_slice(b"WAVE");
        buf.extend_from_slice(b"fmt ");
        buf.extend_from_slice(&16u32.to_le_bytes());
        buf.extend_from_slice(&1u16.to_le_bytes()); // PCM
        buf.extend_from_slice(&channels.to_le_bytes());
        buf.extend_from_slice(&sample_rate.to_le_bytes());
        buf.extend_from_slice(&(sample_rate * u32::from(block_align)).to_le_bytes());
        buf.extend_from_slice(&block_align.to_le_bytes());
        buf.extend_from_slice(&bits.to_le_bytes());
        buf.extend_from_slice(b"data");
        buf.extend_from_slice(&data_len.to_le_bytes());
        for n in 0..frames {
            let t = n as f32 / sample_rate as f32;
            let sample = ((t * 440.0 * std::f32::consts::TAU).sin() * 16_000.0) as i16;
            buf.extend_from_slice(&sample.to_le_bytes()); // L
            buf.extend_from_slice(&sample.to_le_bytes()); // R
        }
        buf
    }

    #[test]
    fn decodes_wav_format_and_streams_exact_chunks() {
        let wav = make_wav_bytes(44_100, 44_100);
        let mut session =
            DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap();
        let fmt = session.format();
        assert_eq!(fmt.sample_rate, 44_100);
        assert_eq!(fmt.channels, 2);
        assert_eq!(fmt.bit_depth, 16);
        assert_eq!(fmt.duration_ms, Some(1_000));

        let mut total_samples = 0usize;
        loop {
            let chunk = session.read_f32(1_024).unwrap();
            if chunk.is_empty() {
                break;
            }
            for &s in &chunk {
                assert!((-1.0..=1.0).contains(&s));
            }
            total_samples += chunk.len();
        }
        assert!(session.is_eof());
        assert_eq!(total_samples, 44_100 * 2);
    }

    #[test]
    fn seek_repositions_accurately_and_resets_eof() {
        let wav = make_wav_bytes(48_000, 48_000 * 2); // 2 seconds
        let mut session =
            DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap();

        // Drain to EOF first.
        while !session.read_f32(4_096).unwrap().is_empty() {}
        assert!(session.is_eof());

        let landed_ms = session.seek_ms(1_000).unwrap();
        assert!(
            (landed_ms as i64 - 1_000).abs() <= 50,
            "landed at {landed_ms}ms"
        );
        assert!(!session.is_eof());

        let after = session.read_f32(512).unwrap();
        assert_eq!(after.len(), 512 * 2);
    }
}
