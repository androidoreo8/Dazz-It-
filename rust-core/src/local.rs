//! Local lossless decode. File I/O and conversion stay on the worker.
use crate::api::{AudioFormat, LocalCodec, PlayerError};
use std::io::ErrorKind;
use symphonia::core::{
    audio::SampleBuffer,
    codecs::*,
    errors::Error,
    formats::{FormatOptions, FormatReader},
    io::{MediaSource, MediaSourceStream},
    probe::Hint,
};

fn error(e: impl ToString) -> PlayerError {
    PlayerError::Decode { msg: e.to_string() }
}
pub struct Track {
    reader: Box<dyn FormatReader>,
    decoder: Box<dyn Decoder>,
    id: u32,
    pub codec: LocalCodec,
    pub format: AudioFormat,
    pub duration_ms: u64,
    first: Option<Vec<f32>>,
}
impl Track {
    pub fn open(source: Box<dyn MediaSource>) -> Result<Self, PlayerError> {
        let stream = MediaSourceStream::new(source, Default::default());
        let reader = symphonia::default::get_probe()
            .format(
                &Hint::new(),
                stream,
                &FormatOptions {
                    enable_gapless: true,
                    ..Default::default()
                },
                &Default::default(),
            )
            .map_err(error)?
            .format;
        let track = reader
            .default_track()
            .ok_or_else(|| error("No audio track"))?;
        let id = track.id;
        let p = &track.codec_params;
        let codec = match p.codec {
            CODEC_TYPE_FLAC => LocalCodec::Flac,
            CODEC_TYPE_ALAC => LocalCodec::Alac,
            CODEC_TYPE_PCM_U8 | CODEC_TYPE_PCM_S16LE | CODEC_TYPE_PCM_S24LE
            | CODEC_TYPE_PCM_S32LE | CODEC_TYPE_PCM_F32LE | CODEC_TYPE_PCM_F64LE => LocalCodec::Wav,
            _ => {
                return Err(error(
                    "Choose FLAC, PCM WAV or ALAC (.m4a). AAC is unsupported.",
                ))
            }
        };
        let sample_rate = p
            .sample_rate
            .filter(|r| (8000..=384000).contains(r))
            .ok_or_else(|| error("Unsupported sample rate"))?;
        let format = AudioFormat {
            sample_rate,
            channels: 0,
            bit_depth: p.bits_per_sample.unwrap_or(0) as u16,
        };
        let duration_ms = p.n_frames.unwrap_or(0).saturating_mul(1000) / u64::from(sample_rate);
        let decoder = symphonia::default::get_codecs()
            .make(p, &Default::default())
            .map_err(error)?;
        let mut track = Self {
            first: None,
            reader,
            decoder,
            id,
            codec,
            format,
            duration_ms,
        };
        // ALAC in MP4 can omit channel metadata. Probe PCM once and retain it.
        let first = track.next()?.ok_or_else(|| error("No decoded audio"))?;
        track.first = Some(first);
        Ok(track)
    }
    pub fn next(&mut self) -> Result<Option<Vec<f32>>, PlayerError> {
        if self.first.is_some() {
            return Ok(self.first.take());
        }
        loop {
            let packet = match self.reader.next_packet() {
                Ok(p) => p,
                Err(Error::IoError(e)) if e.kind() == ErrorKind::UnexpectedEof => return Ok(None),
                Err(e) => return Err(error(e)),
            };
            if packet.track_id() != self.id {
                continue;
            }
            let decoded = self.decoder.decode(&packet).map_err(error)?;
            let spec = *decoded.spec();
            if self.format.channels == 0 {
                let n = spec.channels.count();
                if !matches!(n, 1 | 2) {
                    return Err(error("Only mono or stereo supported"));
                }
                self.format.channels = n as u8;
            }
            if spec.rate != self.format.sample_rate
                || spec.channels.count() != self.format.channels as usize
            {
                return Err(error("Midstream format change"));
            }
            let mut buf = SampleBuffer::<f32>::new(decoded.capacity() as u64, spec);
            buf.copy_interleaved_ref(decoded);
            let samples = buf.samples();
            if samples.is_empty() {
                continue;
            }
            let stereo = if self.format.channels == 1 {
                samples.iter().flat_map(|&s| [s, s]).collect()
            } else {
                samples.to_vec()
            };
            return Ok(Some(stereo));
        }
    }
}

pub type Frame = (f32, f32);
/// Called from Oboe. No allocations, locks, I/O or cross-language calls.
pub fn render(rx: &mut rtrb::Consumer<Frame>, frames: &mut [Frame]) -> usize {
    for i in 0..frames.len() {
        if let Ok(frame) = rx.pop() {
            frames[i] = frame;
        } else {
            frames[i..].fill((0., 0.));
            return i;
        }
    }
    frames.len()
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;
    fn fixture(s: &str) -> Vec<u8> {
        s.trim()
            .as_bytes()
            .as_chunks::<2>()
            .0
            .iter()
            .map(|x| u8::from_str_radix(std::str::from_utf8(x).unwrap(), 16).unwrap())
            .collect()
    }
    #[test]
    fn decodes_flac_and_alac_stereo() {
        for (codec, hex) in [
            (LocalCodec::Flac, include_str!("flac.hex")),
            (LocalCodec::Alac, include_str!("m4a.hex")),
        ] {
            let mut t = Track::open(Box::new(Cursor::new(fixture(hex)))).unwrap();
            assert_eq!(t.codec, codec);
            assert_eq!(t.duration_ms, 23);
            let mut all = vec![];
            while let Some(block) = t.next().unwrap() {
                all.extend(block);
            }
            assert_eq!(all, [0.125, -0.25].repeat(1024));
        }
    }
    #[test]
    fn mono_wav_duplicates_and_corruption_is_rejected() {
        let mut wav=b"RIFF\x28\0\0\0WAVEfmt \x10\0\0\0\x01\0\x01\0\x44\xac\0\0\x88\x58\x01\0\x02\0\x10\0data\x04\0\0\0\0\x40\0\xc0".to_vec();
        let mut t = Track::open(Box::new(Cursor::new(wav.clone()))).unwrap();
        assert_eq!(t.next().unwrap().unwrap(), [0.5, 0.5, -0.5, -0.5]);
        wav.truncate(7);
        assert!(Track::open(Box::new(Cursor::new(wav))).is_err());
    }
    #[test]
    fn callback_zero_fills_underflow_and_recovers() {
        let (mut tx, mut rx) = rtrb::RingBuffer::new(2);
        let mut out = [(1., 1.); 3];
        for i in 1..4 {
            tx.push((i as f32, 0.)).unwrap();
            assert_eq!(render(&mut rx, &mut out), 1);
            assert_eq!(out, [(i as f32, 0.), (0., 0.), (0., 0.)]);
        }
    }
}
