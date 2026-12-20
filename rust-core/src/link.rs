//! Streaming stereo conversion with a phase-continuous, windowed-sinc low-pass filter.
//! Exact PCM paths never enter this converter.
use crate::api::PlayerError;
use opus::{Application, Bitrate, Channels};
use std::f64::consts::PI;

fn bad(msg: impl ToString) -> PlayerError {
    PlayerError::Decode {
        msg: msg.to_string(),
    }
}

const PHASES: usize = 256;
const FRAME: usize = 960;

struct Filter {
    input: u64,
    output: u64,
    half: usize,
    taps: Vec<f32>,
    frames: Vec<[f32; 2]>,
    cursor: u64,
}

impl Filter {
    fn new(input: u32, output: u32) -> Self {
        let scale = (output as f64 / input as f64).min(1.0);
        let half = (24.0 / scale).ceil().min(256.0) as usize;
        let cutoff = 0.94 * scale;
        let mut taps = Vec::with_capacity(2 * half * PHASES);
        for phase in 0..PHASES {
            let start = taps.len();
            for k in 0..2 * half {
                let t = k as f64 - (half - 1) as f64 - phase as f64 / PHASES as f64;
                let p = PI * t;
                let theta = p / half as f64;
                let window = 0.42 + 0.5 * theta.cos() + 0.08 * (2.0 * theta).cos();
                let sinc = if t == 0.0 {
                    cutoff
                } else {
                    (p * cutoff).sin() / p
                };
                taps.push((sinc * window) as f32);
            }
            let sum: f32 = taps[start..].iter().sum();
            for x in &mut taps[start..] {
                *x /= sum;
            }
        }
        Self {
            input: input.into(),
            output: output.into(),
            half,
            taps,
            frames: vec![[0.0; 2]; half - 1],
            cursor: 0,
        }
    }

    fn run(&mut self, input: &[[f32; 2]], end: bool) -> Vec<[f32; 2]> {
        self.frames.extend_from_slice(input);
        if end {
            self.frames.resize(self.frames.len() + self.half, [0.0; 2]);
        }
        let width = self.half * 2;
        let mut result = Vec::new();
        loop {
            let start = (self.cursor / self.output) as usize;
            if start + width > self.frames.len() {
                break;
            }
            let phase = ((self.cursor % self.output) * PHASES as u64 / self.output) as usize;
            let taps = &self.taps[phase * width..(phase + 1) * width];
            let mut pair = [0.0; 2];
            for (v, c) in self.frames[start..start + width].iter().zip(taps) {
                pair[0] += v[0] * c;
                pair[1] += v[1] * c;
            }
            result.push(pair);
            self.cursor += self.input;
        }
        let used = ((self.cursor / self.output) as usize).min(self.frames.len());
        self.frames.drain(..used);
        self.cursor -= used as u64 * self.output;
        result
    }
}

struct Compressed {
    opus: opus::Encoder,
    pending: Vec<f32>,
    skip: usize,
    owed: usize,
}

impl Compressed {
    fn push(&mut self, frames: &[[f32; 2]], end: bool) -> Result<Vec<Vec<u8>>, PlayerError> {
        self.owed += frames.len();
        self.pending.extend_from_slice(frames.as_flattened());
        let mut output = Vec::new();
        let mut used = 0;
        while self.pending.len() - used >= FRAME * 2 || (end && self.owed > 0) {
            if self.pending.len() - used < FRAME * 2 {
                self.pending.resize(used + FRAME * 2, 0.0);
            }
            let coded = self
                .opus
                .encode_vec_float(&self.pending[used..used + 2 * FRAME], 1500)
                .map_err(bad)?;
            let count = (FRAME - self.skip).min(self.owed);
            let mut block = Vec::with_capacity(coded.len() + 4);
            block.extend_from_slice(&(self.skip as u16).to_be_bytes());
            block.extend_from_slice(&(count as u16).to_be_bytes());
            block.extend_from_slice(&coded);
            output.push(block);
            self.skip = 0;
            self.owed -= count;
            used += 2 * FRAME;
        }
        self.pending.drain(..used);
        Ok(output)
    }
}

pub struct Encoder {
    width: usize,
    filter: Option<Filter>,
    codec: Option<Compressed>,
    ended: bool,
}

impl Encoder {
    pub fn new(input: u32, bits: u16, output: u32, kbps: u32) -> Result<Self, PlayerError> {
        if !(8000..=768000).contains(&input)
            || !(8000..=768000).contains(&output)
            || !matches!(bits, 16 | 24)
            || (kbps != 0 && (output != 48000 || !(32..=512).contains(&kbps)))
        {
            return Err(bad("Invalid transport format"));
        }
        let codec = if kbps == 0 {
            None
        } else {
            let mut opus =
                opus::Encoder::new(48000, Channels::Stereo, Application::Audio).map_err(bad)?;
            opus.set_bitrate(Bitrate::Bits((kbps * 1000) as i32))
                .map_err(bad)?;
            opus.set_complexity(6).map_err(bad)?;
            let skip = opus.get_lookahead().map_err(bad)? as usize;
            if skip >= FRAME {
                return Err(bad("Invalid Opus delay"));
            }
            Some(Compressed {
                opus,
                pending: Vec::new(),
                skip,
                owed: 0,
            })
        };
        Ok(Self {
            width: usize::from(bits / 8),
            filter: (input != output).then(|| Filter::new(input, output)),
            codec,
            ended: false,
        })
    }

    pub fn push(&mut self, bytes: &[u8], end: bool) -> Result<Vec<Vec<u8>>, PlayerError> {
        if self.ended || bytes.len() > 65535 || !bytes.len().is_multiple_of(2 * self.width) {
            return Err(bad("Invalid PCM block"));
        }
        self.ended = end;
        if self.codec.is_none() && self.filter.is_none() {
            return Ok(if bytes.is_empty() {
                vec![]
            } else {
                vec![bytes.to_vec()]
            });
        }
        let sample = |s: &[u8]| {
            if self.width == 2 {
                i16::from_le_bytes([s[0], s[1]]) as f32 / 32768.0
            } else {
                i32::from_le_bytes([0, s[0], s[1], s[2]]) as f32 / 2147483648.0
            }
        };
        let mut frames: Vec<_> = bytes
            .chunks_exact(2 * self.width)
            .map(|s| [sample(s), sample(&s[self.width..])])
            .collect();
        if let Some(filter) = &mut self.filter {
            frames = filter.run(&frames, end);
        }
        if let Some(c) = &mut self.codec {
            return c.push(&frames, end);
        }
        let mut output = Vec::new();
        for part in frames.chunks(2048) {
            let mut raw = Vec::with_capacity(part.len() * 6);
            for &value in part.as_flattened() {
                let packed =
                    ((value * 8388608.0).round().clamp(-8388608.0, 8388607.0) as i32).to_le_bytes();
                raw.extend_from_slice(&packed[..3]);
            }
            output.push(raw);
        }
        Ok(output)
    }
}

pub fn decoder() -> Result<opus::Decoder, PlayerError> {
    opus::Decoder::new(48000, Channels::Stereo).map_err(bad)
}
pub fn decode(dec: &mut opus::Decoder, data: &[u8]) -> Result<Vec<u8>, PlayerError> {
    if !(5..=1504).contains(&data.len()) {
        return Err(bad("Invalid Opus block"));
    }
    let skip = usize::from(u16::from_be_bytes([data[0], data[1]]));
    let take = usize::from(u16::from_be_bytes([data[2], data[3]]));
    let mut pcm = [0i16; FRAME * 2];
    if skip + take > FRAME
        || take == 0
        || dec.decode(&data[4..], &mut pcm, false).map_err(bad)? != FRAME
    {
        return Err(bad("Invalid Opus frame"));
    }
    Ok(pcm[skip * 2..(skip + take) * 2]
        .iter()
        .flat_map(|v| v.to_le_bytes())
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn exact_pcm_and_nonintegral_ratio_across_chunks() {
        let pcm = [0, 1, 2, 3, 4, 128].repeat(4410);
        assert_eq!(
            Encoder::new(44100, 24, 44100, 0)
                .unwrap()
                .push(&pcm, true)
                .unwrap()[0],
            pcm
        );
        let mut split = Encoder::new(44100, 24, 48000, 0).unwrap();
        let mut bytes = vec![];
        for block in pcm.chunks(246) {
            bytes.extend(split.push(block, false).unwrap().concat());
        }
        bytes.extend(split.push(&[], true).unwrap().concat());
        assert_eq!(bytes.len(), 4800 * 6);
        assert_eq!(
            bytes,
            Encoder::new(44100, 24, 48000, 0)
                .unwrap()
                .push(&pcm, true)
                .unwrap()
                .concat()
        );
    }
    #[test]
    fn opus_accounts_for_delay_and_tail() {
        let mut e = Encoder::new(192000, 24, 48000, 160).unwrap();
        let mut d = decoder().unwrap();
        let blocks = e.push(&vec![0; 6 * 8172], true).unwrap();
        let received: usize = blocks
            .iter()
            .map(|b| decode(&mut d, b).unwrap().len())
            .sum();
        assert_eq!(received, 2043 * 4);
        assert!(decode(&mut d, &[0; 4]).is_err());
        assert!(e.push(&[], true).is_err());
    }
}
