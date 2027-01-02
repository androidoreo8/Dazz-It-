//! Unified read-only PCM decoder for Tier C (managed mixer), DSP, and analysis paths.
//!
//! Strictly decoding only: never touches `fidelity.rs` or sets `OutputStatus`.
//! Supports FLAC, WAV/PCM (`U8`, `S16LE`, `S24LE`, `S32LE`, `S16BE`, `S24BE`, `F32LE`),
//! ALAC, AAC (`isomp4`/ADTS), and Opus (in MKV/WebM via `libopus`).

use std::fs::File;
use std::path::Path;

use symphonia::core::audio::{SampleBuffer, SignalSpec};
use symphonia::core::codecs::{
    CodecParameters, CodecType, Decoder, DecoderOptions, CODEC_TYPE_AAC, CODEC_TYPE_ALAC,
    CODEC_TYPE_FLAC, CODEC_TYPE_MP3, CODEC_TYPE_OPUS, CODEC_TYPE_PCM_F32BE, CODEC_TYPE_PCM_F32LE,
    CODEC_TYPE_PCM_S16BE, CODEC_TYPE_PCM_S16LE, CODEC_TYPE_PCM_S24BE, CODEC_TYPE_PCM_S24LE,
    CODEC_TYPE_PCM_S32BE, CODEC_TYPE_PCM_S32LE, CODEC_TYPE_PCM_U8, CODEC_TYPE_VORBIS,
};
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::formats::{FormatOptions, FormatReader, SeekMode, SeekTo};
use symphonia::core::io::{MediaSource, MediaSourceStream};
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use symphonia::core::units::{Time, TimeBase};

use crate::api::PlayerError;

const OPUS_SAMPLE_RATE: u32 = 48_000;
/// Maximum Opus packet duration is 120 ms = 5,760 frames at 48 kHz.
const OPUS_MAX_FRAME_SAMPLES: usize = 5_760;
const DEFAULT_SYMPHONIA_PREALLOC_FRAMES: u64 = 4_096;
const MAX_SYMPHONIA_PREALLOC_FRAMES: u64 = 65_536;

fn decode_err(err: impl std::fmt::Display) -> PlayerError {
    PlayerError::Decode {
        msg: err.to_string(),
    }
}

fn codec_info(codec: CodecType) -> Option<(&'static str, bool)> {
    match codec {
        CODEC_TYPE_FLAC => Some(("flac", true)),
        CODEC_TYPE_ALAC => Some(("alac", true)),
        CODEC_TYPE_PCM_S16LE => Some(("pcm_s16le", true)),
        CODEC_TYPE_PCM_S24LE => Some(("pcm_s24le", true)),
        CODEC_TYPE_PCM_S32LE => Some(("pcm_s32le", true)),
        CODEC_TYPE_PCM_S16BE => Some(("pcm_s16be", true)),
        CODEC_TYPE_PCM_S24BE => Some(("pcm_s24be", true)),
        CODEC_TYPE_PCM_S32BE => Some(("pcm_s32be", true)),
        CODEC_TYPE_PCM_U8 => Some(("pcm_u8", true)),
        CODEC_TYPE_PCM_F32LE => Some(("pcm_f32le", true)),
        CODEC_TYPE_PCM_F32BE => Some(("pcm_f32be", true)),
        CODEC_TYPE_MP3 => Some(("mp3", false)),
        CODEC_TYPE_VORBIS => Some(("vorbis", false)),
        CODEC_TYPE_AAC => Some(("aac", false)),
        CODEC_TYPE_OPUS => Some(("opus", false)),
        _ => None,
    }
}

fn codec_default_bit_depth(codec: CodecType) -> u16 {
    match codec {
        CODEC_TYPE_PCM_U8 => 8,
        CODEC_TYPE_PCM_S24LE | CODEC_TYPE_PCM_S24BE => 24,
        CODEC_TYPE_PCM_S32LE | CODEC_TYPE_PCM_S32BE | CODEC_TYPE_PCM_F32LE
        | CODEC_TYPE_PCM_F32BE => 32,
        _ => 16,
    }
}

fn resolve_channels(dparams: &CodecParameters, params: &CodecParameters) -> Option<u8> {
    dparams
        .channels
        .or(params.channels)
        .map(|c| c.count() as u8)
        .or_else(|| {
            dparams
                .channel_layout
                .or(params.channel_layout)
                .map(|l| l.into_channels().count() as u8)
        })
}

/// Parses `ALACSpecificConfig` (RFC/Apple ALAC 24-byte magic cookie):
/// `[5]` = bitDepth, `[9]` = numChannels, `[20..24]` = sampleRate (BE u32).
fn parse_alac_cookie(extra_data: Option<&[u8]>) -> Option<(u16, u8, u32)> {
    let cookie = extra_data?;
    if cookie.len() < 24 {
        return None;
    }
    let bit_depth = u16::from(cookie[5]);
    let channels = cookie[9];
    let sample_rate = u32::from_be_bytes([cookie[20], cookie[21], cookie[22], cookie[23]]);
    Some((bit_depth, channels, sample_rate))
}

/// Parses an RFC 7845 `OpusHead` header from Matroska/WebM `CodecPrivate`.
/// Returns `(channels, pre_skip_48k, output_gain_q8_db)`.
fn parse_opus_head(extra_data: Option<&[u8]>) -> (Option<u8>, u64, i16) {
    let Some(data) = extra_data else {
        return (None, 0, 0);
    };
    if data.len() < 12 || &data[..8] != b"OpusHead" {
        return (None, 0, 0);
    }
    let ch = (data[9] > 0).then_some(data[9]);
    let pre_skip = u64::from(u16::from_le_bytes([data[10], data[11]]));
    let gain = if data.len() >= 18 {
        i16::from_le_bytes([data[16], data[17]])
    } else {
        0
    };
    (ch, pre_skip, gain)
}

fn ticks_to_ms(ticks: u64, tb: Option<TimeBase>, sample_rate: u32) -> u64 {
    if let Some(tb) = tb {
        if tb.denom > 0 {
            return (u128::from(ticks) * u128::from(tb.numer) * 1_000 / u128::from(tb.denom))
                as u64;
        }
    }
    (u128::from(ticks) * 1_000 / u128::from(sample_rate)) as u64
}

fn ticks_to_frames(ticks: u64, tb: Option<TimeBase>, sample_rate: u32) -> u64 {
    if let Some(tb) = tb {
        if tb.denom > 0 {
            if tb.numer == 1 && tb.denom == sample_rate {
                return ticks;
            }
            return (u128::from(ticks) * u128::from(tb.numer) * u128::from(sample_rate)
                / u128::from(tb.denom)) as u64;
        }
    }
    ticks
}

fn ms_to_frames(ms: u64, sample_rate: u32) -> u64 {
    (u128::from(ms) * u128::from(sample_rate) / 1_000) as u64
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

enum DecodeBackend {
    Symphonia {
        decoder: Box<dyn Decoder>,
        sample_buf: Option<SampleBuffer<f32>>,
        buf_pos: usize,
    },
    Opus {
        decoder: opus::Decoder,
        buf: Vec<f32>,
        buf_len: usize,
        buf_pos: usize,
        pre_skip: u64,
    },
}

impl DecodeBackend {
    fn buffered_slice(&self) -> &[f32] {
        match self {
            Self::Symphonia {
                sample_buf,
                buf_pos,
                ..
            } => sample_buf
                .as_ref()
                .map(|b| &b.samples()[*buf_pos..])
                .unwrap_or(&[]),
            Self::Opus {
                buf,
                buf_len,
                buf_pos,
                ..
            } => &buf[*buf_pos..*buf_len],
        }
    }

    fn consume_samples(&mut self, n: usize) {
        match self {
            Self::Symphonia { buf_pos, .. } | Self::Opus { buf_pos, .. } => *buf_pos += n,
        }
    }

    fn clear_buffer(&mut self) {
        match self {
            Self::Symphonia {
                sample_buf,
                buf_pos,
                ..
            } => {
                if let Some(b) = sample_buf.as_mut() {
                    b.clear();
                }
                *buf_pos = 0;
            }
            Self::Opus {
                buf_len, buf_pos, ..
            } => {
                *buf_len = 0;
                *buf_pos = 0;
            }
        }
    }

    fn reset(&mut self) {
        match self {
            Self::Symphonia { decoder, .. } => decoder.reset(),
            Self::Opus { decoder, .. } => {
                let _ = decoder.reset_state();
            }
        }
        self.clear_buffer();
    }

    fn opus_pre_skip(&self) -> u64 {
        match self {
            Self::Opus { pre_skip, .. } => *pre_skip,
            Self::Symphonia { .. } => 0,
        }
    }
}

/// Stateful unified decoding session yielding interleaved `f32` PCM frames.
pub struct DecodeSession {
    reader: Box<dyn FormatReader>,
    backend: DecodeBackend,
    track_id: u32,
    time_base: Option<TimeBase>,
    codec_name: &'static str,
    is_lossless: bool,
    format: DecodedFormat,
    /// Current playback cursor measured in decoded frames.
    position_frames: u64,
    /// Leading frames to discard after open (Opus pre-skip) or packet-aligned range seek.
    skip_frames: u64,
    /// Optional CUE sub-track end boundary measured in frames.
    range_end_frames: Option<u64>,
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
        let time_base = params.time_base;

        let (codec_name, is_lossless) = codec_info(params.codec).ok_or_else(|| {
            decode_err(format!(
                "Codec {:?} is not yet enabled in unified Rust decoder",
                params.codec
            ))
        })?;

        if params.codec == CODEC_TYPE_OPUS {
            let (head_ch, head_pre_skip, head_gain) = parse_opus_head(params.extra_data.as_deref());
            let channels = head_ch
                .or_else(|| resolve_channels(params, params))
                .unwrap_or(2);
            let opus_channels = match channels {
                1 => opus::Channels::Mono,
                2 => opus::Channels::Stereo,
                other => {
                    return Err(decode_err(format!(
                        "Unsupported Opus channel count: {other}"
                    )));
                }
            };
            let mut decoder =
                opus::Decoder::new(OPUS_SAMPLE_RATE, opus_channels).map_err(decode_err)?;
            if head_gain != 0 {
                let _ = decoder.set_gain(i32::from(head_gain));
            }
            let pre_skip = params
                .delay
                .map(u64::from)
                .filter(|&d| d > 0)
                .unwrap_or(head_pre_skip);
            let raw_ticks = params.n_frames;
            let total_frames = raw_ticks.map(|t| ticks_to_frames(t, time_base, OPUS_SAMPLE_RATE));
            let duration_ms = raw_ticks.map(|t| ticks_to_ms(t, time_base, OPUS_SAMPLE_RATE));
            let bit_depth = params.bits_per_sample.unwrap_or(16) as u16;
            let buf = vec![0.0f32; OPUS_MAX_FRAME_SAMPLES * usize::from(channels)];

            return Ok(Self {
                reader,
                backend: DecodeBackend::Opus {
                    decoder,
                    buf,
                    buf_len: 0,
                    buf_pos: 0,
                    pre_skip,
                },
                track_id,
                time_base,
                codec_name,
                is_lossless,
                format: DecodedFormat {
                    sample_rate: OPUS_SAMPLE_RATE,
                    channels,
                    bit_depth,
                    total_frames,
                    duration_ms,
                },
                position_frames: 0,
                skip_frames: pre_skip,
                range_end_frames: None,
                eof: false,
            });
        }

        let decoder = symphonia::default::get_codecs()
            .make(params, &DecoderOptions::default())
            .map_err(decode_err)?;
        let dparams = decoder.codec_params();

        let default_bits = codec_default_bit_depth(params.codec);
        let (bit_depth, channels, sample_rate) = if params.codec == CODEC_TYPE_ALAC {
            let cookie = parse_alac_cookie(params.extra_data.as_deref());
            let fallback_bits = dparams
                .bits_per_sample
                .or(params.bits_per_sample)
                .unwrap_or(u32::from(default_bits)) as u16;
            let fallback_ch = resolve_channels(dparams, params).unwrap_or(2);
            let fallback_rate = dparams.sample_rate.or(params.sample_rate).unwrap_or(0);
            if let Some((c_bits, c_ch, c_rate)) = cookie {
                (
                    if c_bits > 0 { c_bits } else { fallback_bits },
                    if c_ch > 0 { c_ch } else { fallback_ch },
                    if fallback_rate > 0 {
                        fallback_rate
                    } else {
                        c_rate
                    },
                )
            } else {
                (fallback_bits, fallback_ch, fallback_rate)
            }
        } else {
            (
                dparams
                    .bits_per_sample
                    .or(params.bits_per_sample)
                    .unwrap_or(u32::from(default_bits)) as u16,
                resolve_channels(dparams, params).unwrap_or(2),
                dparams.sample_rate.or(params.sample_rate).unwrap_or(0),
            )
        };

        if sample_rate == 0 || channels == 0 {
            return Err(decode_err("Invalid sample rate or channel count"));
        }

        let eff_tb = dparams.time_base.or(time_base);
        let raw_ticks = dparams.n_frames.or(params.n_frames);
        let total_frames = raw_ticks.map(|t| ticks_to_frames(t, eff_tb, sample_rate));
        let duration_ms = raw_ticks.map(|t| ticks_to_ms(t, eff_tb, sample_rate));

        // Pre-allocate the reusable SampleBuffer when channel assignment is known so
        // the steady-state read path performs zero heap allocations.
        let sample_buf = dparams
            .channels
            .or(params.channels)
            .or_else(|| {
                dparams
                    .channel_layout
                    .or(params.channel_layout)
                    .map(|l| l.into_channels())
            })
            .map(|ch_mask| {
                let cap_frames = dparams
                    .max_frames_per_packet
                    .or(params.max_frames_per_packet)
                    .unwrap_or(DEFAULT_SYMPHONIA_PREALLOC_FRAMES)
                    .clamp(1, MAX_SYMPHONIA_PREALLOC_FRAMES);
                SampleBuffer::<f32>::new(cap_frames, SignalSpec::new(sample_rate, ch_mask))
            });

        Ok(Self {
            reader,
            backend: DecodeBackend::Symphonia {
                decoder,
                sample_buf,
                buf_pos: 0,
            },
            track_id,
            time_base: eff_tb,
            codec_name,
            is_lossless,
            format: DecodedFormat {
                sample_rate,
                channels,
                bit_depth,
                total_frames,
                duration_ms,
            },
            position_frames: 0,
            skip_frames: 0,
            range_end_frames: None,
            eof: false,
        })
    }

    pub(crate) fn pre_skip(&self) -> u64 {
        self.backend.opus_pre_skip()
    }

    pub fn format(&self) -> DecodedFormat {
        self.format
    }

    /// Short canonical codec identifier (e.g. `"flac"`, `"alac"`, `"pcm_s24le"`, `"aac"`, `"opus"`).
    pub fn codec_name(&self) -> &'static str {
        self.codec_name
    }

    /// Informational codec classification (FLAC/ALAC/PCM vs lossy AAC/Opus).
    /// Never affects `OutputStatus`; `rust-core/src/fidelity.rs` remains the sole authority.
    pub fn is_lossless_codec(&self) -> bool {
        self.is_lossless
    }

    pub fn position_ms(&self) -> u64 {
        (u128::from(self.position_frames) * 1_000 / u128::from(self.format.sample_rate)) as u64
    }

    pub fn is_eof(&self) -> bool {
        self.eof && self.backend.buffered_slice().is_empty()
    }

    /// Configures a CUE sub-track playback window `[start_ms, end_ms)`.
    /// Seeks cleanly to `start_ms` (skipping any packet-alignment lead-in) and stops
    /// at the exact `end_ms` frame boundary without bleeding into the next track.
    pub fn set_range_ms(&mut self, start_ms: u64, end_ms: Option<u64>) -> Result<(), PlayerError> {
        if let Some(end) = end_ms {
            if end < start_ms {
                return Err(decode_err(format!(
                    "Invalid range: end_ms ({end}) < start_ms ({start_ms})"
                )));
            }
        }
        let start_frame = ms_to_frames(start_ms, self.format.sample_rate);
        let end_frame = end_ms.map(|end| {
            let raw = ms_to_frames(end, self.format.sample_rate);
            self.format.total_frames.map_or(raw, |tot| raw.min(tot))
        });

        // Check past-end start even for open-ended ranges.
        if self
            .format
            .total_frames
            .is_some_and(|tot| start_frame >= tot)
        {
            self.range_end_frames = end_frame;
            self.position_frames = start_frame;
            self.skip_frames = 0;
            self.backend.clear_buffer();
            self.eof = true;
            return Ok(());
        }

        if let Some(end) = end_frame {
            if start_frame >= end {
                self.range_end_frames = Some(end);
                self.position_frames = start_frame;
                self.skip_frames = 0;
                self.backend.clear_buffer();
                self.eof = true;
                return Ok(());
            }
        }

        self.range_end_frames = end_frame;
        self.seek_ms_inner(start_ms)?;
        if self.position_frames < start_frame {
            let delta = start_frame - self.position_frames;
            self.skip_frames = self.skip_frames.saturating_add(delta);
            self.position_frames = start_frame;
        }
        if self
            .range_end_frames
            .is_some_and(|end| self.position_frames >= end)
        {
            self.backend.clear_buffer();
            self.eof = true;
        }
        Ok(())
    }

    /// Read only the selected range. Bound memory even for high-rate masters and
    /// pad a short final line to keep the following video's timestamps exact.
    #[cfg(any(unix, test))]
    pub(crate) fn lyric_clip_pcm(
        &mut self,
        start: u64,
        duration: u64,
    ) -> Result<Vec<u8>, PlayerError> {
        let rate = self.format.sample_rate;
        let channels = usize::from(self.format.channels);
        if !(1..=crate::api::lyric_audio::MAX_CLIP_MS).contains(&duration)
            || !(8000..=768_000).contains(&rate)
            || !(1..=8).contains(&channels)
            || start > u64::MAX / 768_000 - duration
        {
            return Err(decode_err("Invalid lyric clip"));
        }
        self.set_range_ms(start, Some(start + duration))?;
        Self::clip_stereo(rate, channels, duration, |input| self.read_f32_into(input))
    }

    #[cfg(any(unix, test))]
    pub(crate) fn clip_stereo(
        rate: u32,
        channels: usize,
        duration: u64,
        mut read: impl FnMut(&mut [f32]) -> Result<usize, PlayerError>,
    ) -> Result<Vec<u8>, PlayerError> {
        let mut converter =
            (rate != 48_000).then(|| crate::automix::ClockConverter::new(rate, 48_000, 2));
        let mut input = vec![0.0; 4096 * channels];
        let target = duration as usize * 48 * 4;
        let mut bytes = Vec::with_capacity(target);
        loop {
            let frames = read(&mut input)?;
            let mut stereo = Vec::with_capacity(frames * 2);
            for frame in input[..frames * channels].chunks_exact(channels) {
                let left = frame[0];
                let right = frame.get(1).copied().unwrap_or(left);
                let extra = frame.iter().skip(2).sum::<f32>() * 0.5;
                let weight = 1.0 + channels.saturating_sub(2) as f32 * 0.5;
                stereo.extend([(left + extra) / weight, (right + extra) / weight]);
            }
            if let Some(filter) = &mut converter {
                stereo = filter.process(&stereo, frames == 0);
            }
            for sample in stereo {
                bytes.extend(((sample * 32768.0).round() as i16).to_le_bytes());
            }
            if frames == 0 || bytes.len() >= target {
                break;
            }
        }
        if bytes.is_empty() {
            return Err(decode_err("No audio in lyric clip"));
        }
        bytes.resize(target, 0);
        Ok(bytes)
    }

    /// Reads up to `out.len() / channels` interleaved `f32` PCM frames into `out`
    /// with zero per-call heap allocation. Returns the number of **frames** written.
    pub fn read_f32_into(&mut self, out: &mut [f32]) -> Result<usize, PlayerError> {
        if self.eof {
            return Ok(0);
        }
        let ch = usize::from(self.format.channels);
        let mut max_frames = out.len() / ch;
        if let Some(end_frame) = self.range_end_frames {
            let remaining = end_frame.saturating_sub(self.position_frames);
            if remaining == 0 {
                self.backend.clear_buffer();
                self.eof = true;
                return Ok(0);
            }
            max_frames = max_frames.min(remaining as usize);
        }
        if max_frames == 0 {
            return Ok(0);
        }

        let mut frames_written = 0usize;
        while frames_written < max_frames {
            if self.backend.buffered_slice().is_empty() && !self.decode_next_packet()? {
                self.backend.clear_buffer();
                self.eof = true;
                break;
            }

            let avail_frames = self.backend.buffered_slice().len() / ch;
            if avail_frames == 0 {
                self.backend.clear_buffer();
                continue;
            }

            if self.skip_frames > 0 {
                let to_skip = self.skip_frames.min(avail_frames as u64) as usize;
                self.backend.consume_samples(to_skip * ch);
                self.skip_frames -= to_skip as u64;
                continue;
            }

            let to_copy = (max_frames - frames_written).min(avail_frames);
            let sample_count = to_copy * ch;
            let dst_start = frames_written * ch;
            let src = &self.backend.buffered_slice()[..sample_count];
            out[dst_start..dst_start + sample_count].copy_from_slice(src);
            self.backend.consume_samples(sample_count);
            frames_written += to_copy;
            self.position_frames += to_copy as u64;
        }

        if self
            .range_end_frames
            .is_some_and(|end| self.position_frames >= end)
        {
            self.backend.clear_buffer();
            self.eof = true;
        }

        Ok(frames_written)
    }

    /// Reads up to `max_frames` interleaved `f32` PCM frames (normalized `[-1.0, 1.0]`).
    /// Returns an empty `Vec` only when end-of-stream (or CUE range end) has been reached.
    pub fn read_f32(&mut self, max_frames: usize) -> Result<Vec<f32>, PlayerError> {
        if max_frames == 0 {
            return Ok(Vec::new());
        }
        let ch = usize::from(self.format.channels);
        let mut out = vec![0.0f32; max_frames.saturating_mul(ch)];
        let frames = self.read_f32_into(&mut out)?;
        out.truncate(frames * ch);
        Ok(out)
    }

    /// Seeks to `position_ms` using accurate packet seeking and clears buffered samples.
    pub fn seek_ms(&mut self, position_ms: u64) -> Result<u64, PlayerError> {
        self.seek_ms_inner(position_ms)?;
        if self
            .range_end_frames
            .is_some_and(|end| self.position_frames >= end)
        {
            self.backend.clear_buffer();
            self.eof = true;
        }
        Ok(self.position_ms())
    }

    fn seek_ms_inner(&mut self, position_ms: u64) -> Result<(), PlayerError> {
        let clamped_ms = self
            .format
            .duration_ms
            .map_or(position_ms, |dur| position_ms.min(dur));
        let seconds = clamped_ms / 1_000;
        let frac = (clamped_ms % 1_000) as f64 / 1_000.0;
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
        self.backend.reset();
        self.eof = false;
        self.position_frames =
            ticks_to_frames(seeked.actual_ts, self.time_base, self.format.sample_rate);
        self.skip_frames = if clamped_ms == 0 && self.position_frames == 0 {
            self.backend.opus_pre_skip()
        } else {
            0
        };
        Ok(())
    }

    fn decode_next_packet(&mut self) -> Result<bool, PlayerError> {
        let expected_ch = usize::from(self.format.channels);
        loop {
            let packet = match self.reader.next_packet() {
                Ok(p) => p,
                Err(SymphoniaError::IoError(e))
                    if e.kind() == std::io::ErrorKind::UnexpectedEof =>
                {
                    return Ok(false);
                }
                Err(SymphoniaError::ResetRequired) => {
                    self.backend.reset();
                    continue;
                }
                Err(e) => return Err(decode_err(e)),
            };

            if packet.track_id() != self.track_id {
                continue;
            }

            match &mut self.backend {
                DecodeBackend::Symphonia {
                    decoder,
                    sample_buf,
                    buf_pos,
                } => {
                    let decoded = match decoder.decode(&packet) {
                        Ok(buf) => buf,
                        Err(SymphoniaError::DecodeError(_)) | Err(SymphoniaError::IoError(_)) => {
                            continue;
                        }
                        Err(e) => return Err(decode_err(e)),
                    };

                    let spec = *decoded.spec();
                    let frames = decoded.frames();
                    if frames == 0 {
                        continue;
                    }
                    let pkt_ch = spec.channels.count();
                    if pkt_ch != expected_ch {
                        return Err(decode_err(format!(
                            "Channel count changed mid-stream ({expected_ch} -> {pkt_ch})"
                        )));
                    }

                    let needed_samples = frames.saturating_mul(pkt_ch);
                    let needs_alloc = match sample_buf.as_ref() {
                        Some(b) => b.capacity() < needed_samples,
                        None => true,
                    };
                    if needs_alloc {
                        *sample_buf = Some(SampleBuffer::<f32>::new(frames as u64, spec));
                    }
                    let buf = sample_buf.as_mut().expect("sample_buf initialized");
                    buf.copy_interleaved_ref(decoded);
                    *buf_pos = 0;
                    return Ok(true);
                }
                DecodeBackend::Opus {
                    decoder,
                    buf,
                    buf_len,
                    buf_pos,
                    ..
                } => {
                    if packet.data.is_empty() {
                        continue;
                    }
                    let frames = match decoder.decode_float(&packet.data, buf, false) {
                        Ok(n) => n,
                        Err(_) => continue,
                    };
                    if frames == 0 {
                        continue;
                    }
                    *buf_len = frames * expected_ch;
                    *buf_pos = 0;
                    return Ok(true);
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    fn sine_sample(frame: u32, sample_rate: u32) -> f32 {
        let t = frame as f32 / sample_rate as f32;
        (t * 440.0 * std::f32::consts::TAU).sin() * 0.5
    }

    fn wav_header(
        format_tag: u16,
        sample_rate: u32,
        channels: u16,
        bits: u16,
        frames: u32,
    ) -> Vec<u8> {
        let block_align = channels * (bits / 8);
        let data_len = frames * u32::from(block_align);
        let mut buf = Vec::with_capacity(44 + data_len as usize);
        buf.extend_from_slice(b"RIFF");
        buf.extend_from_slice(&(36 + data_len).to_le_bytes());
        buf.extend_from_slice(b"WAVE");
        buf.extend_from_slice(b"fmt ");
        buf.extend_from_slice(&16u32.to_le_bytes());
        buf.extend_from_slice(&format_tag.to_le_bytes());
        buf.extend_from_slice(&channels.to_le_bytes());
        buf.extend_from_slice(&sample_rate.to_le_bytes());
        buf.extend_from_slice(&(sample_rate * u32::from(block_align)).to_le_bytes());
        buf.extend_from_slice(&block_align.to_le_bytes());
        buf.extend_from_slice(&bits.to_le_bytes());
        buf.extend_from_slice(b"data");
        buf.extend_from_slice(&data_len.to_le_bytes());
        buf
    }

    fn make_wav_s16(sample_rate: u32, frames: u32) -> Vec<u8> {
        let mut buf = wav_header(1, sample_rate, 2, 16, frames);
        for n in 0..frames {
            let s = (sine_sample(n, sample_rate) * i16::MAX as f32) as i16;
            buf.extend_from_slice(&s.to_le_bytes());
            buf.extend_from_slice(&s.to_le_bytes());
        }
        buf
    }

    fn make_wav_s24(sample_rate: u32, frames: u32) -> Vec<u8> {
        let mut buf = wav_header(1, sample_rate, 2, 24, frames);
        for n in 0..frames {
            let s = (sine_sample(n, sample_rate) * 8_388_607.0) as i32;
            let b = s.to_le_bytes();
            buf.extend_from_slice(&b[..3]);
            buf.extend_from_slice(&b[..3]);
        }
        buf
    }

    fn make_wav_s32(sample_rate: u32, frames: u32) -> Vec<u8> {
        let mut buf = wav_header(1, sample_rate, 2, 32, frames);
        for n in 0..frames {
            let s = (sine_sample(n, sample_rate) * (i32::MAX as f64) as f32) as i32;
            buf.extend_from_slice(&s.to_le_bytes());
            buf.extend_from_slice(&s.to_le_bytes());
        }
        buf
    }

    fn make_wav_f32(sample_rate: u32, frames: u32) -> Vec<u8> {
        let mut buf = wav_header(3, sample_rate, 2, 32, frames);
        for n in 0..frames {
            let s = sine_sample(n, sample_rate);
            buf.extend_from_slice(&s.to_le_bytes());
            buf.extend_from_slice(&s.to_le_bytes());
        }
        buf
    }

    fn make_wav_u8(sample_rate: u32, frames: u32) -> Vec<u8> {
        let mut buf = wav_header(1, sample_rate, 2, 8, frames);
        for n in 0..frames {
            let s = ((sine_sample(n, sample_rate) * 127.0) + 128.0).clamp(0.0, 255.0) as u8;
            buf.push(s);
            buf.push(s);
        }
        buf
    }

    fn load_flac_fixture() -> Vec<u8> {
        let s: String = include_str!("flac.hex").split_whitespace().collect();
        (0..s.len())
            .step_by(2)
            .map(|i| u8::from_str_radix(&s[i..i + 2], 16).unwrap())
            .collect()
    }

    fn ebml_element(id: &[u8], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::with_capacity(id.len() + 8 + payload.len());
        out.extend_from_slice(id);
        let len = payload.len() as u64;
        if len < 0x7F {
            out.push(0x80 | (len as u8));
        } else if len < 0x3FFF {
            out.push(0x40 | ((len >> 8) as u8));
            out.push(len as u8);
        } else {
            out.push(0x20 | ((len >> 16) as u8));
            out.push((len >> 8) as u8);
            out.push(len as u8);
        }
        out.extend_from_slice(payload);
        out
    }

    /// Builds a minimal valid WebM container carrying real `libopus`-encoded stereo packets.
    fn make_webm_opus(packet_count: usize, pre_skip: u16) -> Vec<u8> {
        let mut enc = opus::Encoder::new(
            OPUS_SAMPLE_RATE,
            opus::Channels::Stereo,
            opus::Application::Audio,
        )
        .unwrap();
        let frame_size = 960usize; // 20 ms at 48 kHz
        let mut packets = Vec::with_capacity(packet_count);
        for p in 0..packet_count {
            let mut pcm = vec![0.0f32; frame_size * 2];
            for n in 0..frame_size {
                let global = (p * frame_size + n) as u32;
                let s = sine_sample(global, OPUS_SAMPLE_RATE);
                pcm[n * 2] = s;
                pcm[n * 2 + 1] = s;
            }
            let mut encoded = vec![0u8; 4000];
            let len = enc.encode_float(&pcm, &mut encoded).unwrap();
            encoded.truncate(len);
            packets.push(encoded);
        }

        // EBML header with DocType = "webm".
        let mut ebml_body = Vec::new();
        ebml_body.extend(ebml_element(&[0x42, 0x86], &[1])); // EBMLVersion
        ebml_body.extend(ebml_element(&[0x42, 0xF7], &[1])); // EBMLReadVersion
        ebml_body.extend(ebml_element(&[0x42, 0xF2], &[4])); // EBMLMaxIDLength
        ebml_body.extend(ebml_element(&[0x42, 0xF3], &[8])); // EBMLMaxSizeLength
        ebml_body.extend(ebml_element(&[0x42, 0x82], b"webm")); // DocType
        ebml_body.extend(ebml_element(&[0x42, 0x87], &[4])); // DocTypeVersion
        ebml_body.extend(ebml_element(&[0x42, 0x85], &[2])); // DocTypeReadVersion

        // Segment Info: TimestampScale = 1_000_000 ns (1 ms ticks), Duration in ms.
        let total_ms = (packet_count * 20) as f64;
        let mut info_body = Vec::new();
        info_body.extend(ebml_element(
            &[0x2A, 0xD7, 0xB1],
            &1_000_000u32.to_be_bytes(),
        ));
        info_body.extend(ebml_element(&[0x44, 0x89], &total_ms.to_be_bytes()));

        // OpusHead CodecPrivate (19 bytes).
        let mut opus_head = Vec::with_capacity(19);
        opus_head.extend_from_slice(b"OpusHead");
        opus_head.push(1); // version
        opus_head.push(2); // channels
        opus_head.extend_from_slice(&pre_skip.to_le_bytes());
        opus_head.extend_from_slice(&OPUS_SAMPLE_RATE.to_le_bytes());
        opus_head.extend_from_slice(&0i16.to_le_bytes()); // output gain
        opus_head.push(0); // channel mapping family

        // Audio sub-element: SamplingFrequency = 48000.0, Channels = 2.
        let mut audio_body = Vec::new();
        audio_body.extend(ebml_element(&[0xB5], &48_000.0f64.to_be_bytes()));
        audio_body.extend(ebml_element(&[0x9F], &[2]));

        // TrackEntry.
        let mut track_body = Vec::new();
        track_body.extend(ebml_element(&[0xD7], &[1])); // TrackNumber = 1
        track_body.extend(ebml_element(&[0x73, 0xC5], &[1])); // TrackUID = 1
        track_body.extend(ebml_element(&[0x83], &[2])); // TrackType = audio (2)
        track_body.extend(ebml_element(&[0x86], b"A_OPUS"));
        track_body.extend(ebml_element(&[0x63, 0xA2], &opus_head));
        track_body.extend(ebml_element(&[0xE1], &audio_body));
        let tracks_body = ebml_element(&[0xAE], &track_body);

        // Cluster with SimpleBlocks spaced 20 ms apart.
        let mut cluster_body = Vec::new();
        cluster_body.extend(ebml_element(&[0xE7], &[0])); // Timestamp = 0
        for (idx, pkt) in packets.iter().enumerate() {
            let rel_ts = (idx * 20) as i16;
            let mut sb = Vec::with_capacity(4 + pkt.len());
            sb.push(0x81); // Track 1 vint
            sb.extend_from_slice(&rel_ts.to_be_bytes());
            sb.push(0x80); // keyframe flag
            sb.extend_from_slice(pkt);
            cluster_body.extend(ebml_element(&[0xA3], &sb));
        }

        let info_el = ebml_element(&[0x15, 0x49, 0xA9, 0x66], &info_body);
        let tracks_el = ebml_element(&[0x16, 0x54, 0xAE, 0x6B], &tracks_body);
        let cluster_el = ebml_element(&[0x1F, 0x43, 0xB6, 0x75], &cluster_body);

        // Place Cues before Cluster so Symphonia parses the seek index during open
        // without requiring a SeekHead jump.
        let mut seg_body = Vec::new();
        seg_body.extend(info_el);
        seg_body.extend(tracks_el);
        let prefix_len = seg_body.len();
        let make_cues = |cluster_offset: u64| {
            let mut cue_track_pos = Vec::new();
            cue_track_pos.extend(ebml_element(&[0xF7], &[1])); // CueTrack = 1
            cue_track_pos.extend(ebml_element(&[0xF1], &cluster_offset.to_be_bytes())); // CueClusterPosition
            let mut cue_point = Vec::new();
            cue_point.extend(ebml_element(&[0xB3], &[0])); // CueTime = 0
            cue_point.extend(ebml_element(&[0xB7], &cue_track_pos));
            ebml_element(
                &[0x1C, 0x53, 0xBB, 0x6B],
                &ebml_element(&[0xBB], &cue_point),
            )
        };
        let cues_placeholder = make_cues(0);
        let cluster_offset = (prefix_len + cues_placeholder.len()) as u64;
        let cues_el = make_cues(cluster_offset);
        assert_eq!(cues_el.len(), cues_placeholder.len());
        seg_body.extend(cues_el);
        seg_body.extend(cluster_el);

        let mut file = ebml_element(&[0x1A, 0x45, 0xDF, 0xA3], &ebml_body);
        file.extend(ebml_element(&[0x18, 0x53, 0x80, 0x67], &seg_body));
        file
    }

    fn drain_all_read_f32(session: &mut DecodeSession, chunk_frames: usize) -> Vec<f32> {
        let mut all = Vec::new();
        loop {
            let chunk = session.read_f32(chunk_frames).unwrap();
            if chunk.is_empty() {
                break;
            }
            all.extend_from_slice(&chunk);
        }
        all
    }

    fn drain_all_read_f32_into(session: &mut DecodeSession, buf_len: usize) -> Vec<f32> {
        let ch = usize::from(session.format().channels);
        let mut scratch = vec![0.0f32; buf_len];
        let mut all = Vec::new();
        loop {
            let frames = session.read_f32_into(&mut scratch).unwrap();
            if frames == 0 {
                break;
            }
            all.extend_from_slice(&scratch[..frames * ch]);
        }
        all
    }

    #[test]
    fn decodes_wav_format_and_streams_exact_chunks() {
        let wav = make_wav_s16(44_100, 44_100);
        let mut session =
            DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap();
        let fmt = session.format();
        assert_eq!(fmt.sample_rate, 44_100);
        assert_eq!(fmt.channels, 2);
        assert_eq!(fmt.bit_depth, 16);
        assert_eq!(fmt.duration_ms, Some(1_000));
        assert_eq!(session.codec_name(), "pcm_s16le");
        assert!(session.is_lossless_codec());

        let samples = drain_all_read_f32(&mut session, 1_024);
        assert!(samples.iter().all(|s| (-1.0..=1.0).contains(s)));
        assert!(session.is_eof());
        assert_eq!(samples.len(), 44_100 * 2);
    }

    #[test]
    fn decodes_wav_u8_s24_s32_and_f32() {
        let cases: [(&str, u16, bool, Vec<u8>); 4] = [
            ("pcm_u8", 8, true, make_wav_u8(48_000, 4_800)),
            ("pcm_s24le", 24, true, make_wav_s24(48_000, 4_800)),
            ("pcm_s32le", 32, true, make_wav_s32(48_000, 4_800)),
            ("pcm_f32le", 32, true, make_wav_f32(48_000, 4_800)),
        ];
        for (expected_codec, expected_bits, expected_lossless, bytes) in cases {
            let mut session =
                DecodeSession::from_source(Box::new(Cursor::new(bytes)), Some("wav")).unwrap();
            let fmt = session.format();
            assert_eq!(fmt.sample_rate, 48_000, "{expected_codec}");
            assert_eq!(fmt.channels, 2, "{expected_codec}");
            assert_eq!(fmt.bit_depth, expected_bits, "{expected_codec}");
            assert_eq!(fmt.duration_ms, Some(100), "{expected_codec}");
            assert_eq!(session.codec_name(), expected_codec);
            assert_eq!(session.is_lossless_codec(), expected_lossless);

            let samples = drain_all_read_f32_into(&mut session, 513);
            assert_eq!(samples.len(), 4_800 * 2, "{expected_codec}");
            let peak = samples.iter().fold(0.0f32, |m, s| m.max(s.abs()));
            assert!((0.4..=0.6).contains(&peak), "{expected_codec} peak={peak}");
            assert!(session.is_eof(), "{expected_codec}");
        }
    }

    #[test]
    fn lyric_clip_bounds_and_rates() {
        for rate in [44100, 48000, 96000, 192000] {
            let source = Cursor::new(make_wav_s24(rate, rate));
            let mut session = DecodeSession::from_source(Box::new(source), Some("wav")).unwrap();
            let clip = session.lyric_clip_pcm(370, 105).unwrap();
            assert_eq!(clip.len(), 105 * 48 * 4);
            assert!(clip.iter().any(|&x| x != 0));
            assert!(session.lyric_clip_pcm(0, 65_001).is_err());
            assert!(session.lyric_clip_pcm(1200, 50).is_err());
        }
        let source = Cursor::new(load_flac_fixture());
        let mut session = DecodeSession::from_source(Box::new(source), Some("flac")).unwrap();
        assert_eq!(session.lyric_clip_pcm(0, 100).unwrap().len(), 19200);
    }

    #[test]
    fn decodes_embedded_flac_fixture_and_matches_read_f32_into() {
        let flac = load_flac_fixture();
        let mut s_vec =
            DecodeSession::from_source(Box::new(Cursor::new(flac.clone())), Some("flac")).unwrap();
        let mut s_into =
            DecodeSession::from_source(Box::new(Cursor::new(flac)), Some("flac")).unwrap();

        assert_eq!(s_vec.codec_name(), "flac");
        assert!(s_vec.is_lossless_codec());
        assert_eq!(s_vec.format(), s_into.format());

        let vec_samples = drain_all_read_f32(&mut s_vec, 128);
        // Use an odd slice length to verify frame alignment for stereo/mono.
        let into_samples = drain_all_read_f32_into(&mut s_into, 73);
        assert!(!vec_samples.is_empty());
        assert_eq!(vec_samples, into_samples);
        assert!(s_vec.is_eof());
        assert!(s_into.is_eof());
    }

    #[test]
    fn read_f32_into_matches_read_f32_exactly_across_unaligned_buffers() {
        let wav = make_wav_s24(48_000, 12_345);
        let mut s1 =
            DecodeSession::from_source(Box::new(Cursor::new(wav.clone())), Some("wav")).unwrap();
        let mut s2 = DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap();

        let ref_samples = drain_all_read_f32(&mut s1, 1_000);
        // 11 floats on a stereo stream must write at most 5 complete frames (10 floats).
        let into_samples = drain_all_read_f32_into(&mut s2, 11);
        assert_eq!(ref_samples.len(), 12_345 * 2);
        assert_eq!(ref_samples, into_samples);
        assert!(s2.is_eof());
    }

    #[test]
    fn cue_range_cuts_off_at_exact_frame_boundary() {
        let wav = make_wav_s16(48_000, 48_000); // 1,000 ms
        let mut full_session =
            DecodeSession::from_source(Box::new(Cursor::new(wav.clone())), Some("wav")).unwrap();
        let full = drain_all_read_f32_into(&mut full_session, 2_048);

        let mut ranged =
            DecodeSession::from_source(Box::new(Cursor::new(wav.clone())), Some("wav")).unwrap();
        ranged.set_range_ms(250, Some(750)).unwrap();
        let slice = drain_all_read_f32_into(&mut ranged, 777);
        assert_eq!(slice.len(), 24_000 * 2);
        assert_eq!(slice, full[12_000 * 2..36_000 * 2]);
        assert!(ranged.is_eof());
        assert_eq!(ranged.position_ms(), 750);
        assert_eq!(ranged.read_f32_into(&mut [0.0f32; 64]).unwrap(), 0);

        // Open-ended range runs cleanly to track end.
        let mut tail =
            DecodeSession::from_source(Box::new(Cursor::new(wav.clone())), Some("wav")).unwrap();
        tail.set_range_ms(500, None).unwrap();
        let tail_samples = drain_all_read_f32_into(&mut tail, 1_024);
        assert_eq!(tail_samples, full[24_000 * 2..]);
        assert!(tail.is_eof());

        // Empty range sets EOF immediately.
        let mut empty =
            DecodeSession::from_source(Box::new(Cursor::new(wav.clone())), Some("wav")).unwrap();
        empty.set_range_ms(500, Some(500)).unwrap();
        assert!(empty.is_eof());
        assert!(empty.read_f32(128).unwrap().is_empty());

        // Inverted range returns a decode error.
        let mut bad = DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap();
        assert!(bad.set_range_ms(700, Some(500)).is_err());
    }

    #[test]
    fn seek_repositions_accurately_and_resets_eof() {
        let wav = make_wav_s16(48_000, 48_000 * 2); // 2 seconds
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

        // Seek backwards to 250 ms and confirm continuous playback.
        let back_ms = session.seek_ms(250).unwrap();
        assert!((back_ms as i64 - 250).abs() <= 50, "landed at {back_ms}ms");
        let resumed = session.read_f32(256).unwrap();
        assert_eq!(resumed.len(), 256 * 2);

        // Seek past an active CUE range end keeps EOF latched.
        session.set_range_ms(200, Some(600)).unwrap();
        session.seek_ms(800).unwrap();
        assert!(session.is_eof());
        assert_eq!(session.read_f32_into(&mut [0.0f32; 64]).unwrap(), 0);
    }

    #[test]
    fn decodes_opus_in_webm_with_preskip_and_seek_reset() {
        let pre_skip = 312u16;
        let packets = 15usize; // 300 ms
        let webm = make_webm_opus(packets, pre_skip);
        let mut session =
            DecodeSession::from_source(Box::new(Cursor::new(webm)), Some("webm")).unwrap();
        let fmt = session.format();
        assert_eq!(fmt.sample_rate, OPUS_SAMPLE_RATE);
        assert_eq!(fmt.channels, 2);
        assert_eq!(fmt.duration_ms, Some((packets * 20) as u64));
        assert_eq!(session.codec_name(), "opus");
        assert!(!session.is_lossless_codec());

        let samples = drain_all_read_f32_into(&mut session, 1_024);
        let expected_frames = packets * 960 - usize::from(pre_skip);
        assert_eq!(samples.len(), expected_frames * 2);
        assert!(session.is_eof());

        let peak = samples.iter().fold(0.0f32, |m, s| m.max(s.abs()));
        assert!(peak > 0.1, "expected audible Opus sine, peak={peak}");

        // Seeking resets Opus decoder state and clears EOF cleanly.
        let landed = session.seek_ms(100).unwrap();
        assert!(landed <= 200, "unexpected seek landing: {landed}ms");
        assert!(!session.is_eof());
        let resumed = session.read_f32(256).unwrap();
        assert_eq!(resumed.len(), 256 * 2);
    }

    #[test]
    fn parses_alac_cookie_and_opus_head_helpers() {
        let mut cookie = [0u8; 24];
        cookie[5] = 24; // bitDepth
        cookie[9] = 2; // channels
        cookie[20..24].copy_from_slice(&96_000u32.to_be_bytes());
        assert_eq!(parse_alac_cookie(Some(&cookie)), Some((24, 2, 96_000)));
        assert_eq!(parse_alac_cookie(Some(&[0u8; 10])), None);

        let mut head = Vec::new();
        head.extend_from_slice(b"OpusHead");
        head.push(1);
        head.push(2);
        head.extend_from_slice(&312u16.to_le_bytes());
        head.extend_from_slice(&44_100u32.to_le_bytes());
        head.extend_from_slice(&(-256i16).to_le_bytes());
        assert_eq!(parse_opus_head(Some(&head)), (Some(2), 312, -256));
        assert_eq!(parse_opus_head(Some(b"bad")), (None, 0, 0));
    }

    #[test]
    fn codec_info_supports_mp3_vorbis_aiff_and_lossless_flags() {
        assert_eq!(codec_info(CODEC_TYPE_MP3), Some(("mp3", false)));
        assert_eq!(codec_info(CODEC_TYPE_VORBIS), Some(("vorbis", false)));
        assert_eq!(codec_info(CODEC_TYPE_PCM_S32BE), Some(("pcm_s32be", true)));
        assert_eq!(codec_info(CODEC_TYPE_PCM_F32BE), Some(("pcm_f32be", true)));
        assert_eq!(codec_default_bit_depth(CODEC_TYPE_PCM_S32BE), 32);
        assert_eq!(codec_default_bit_depth(CODEC_TYPE_PCM_F32BE), 32);
    }
}
