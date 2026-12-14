//! Streaming low-pass FIR evaluated only at PCM output instants. Each lookup
//! accounts for eight consecutive MSB-first bits, including across packet edges.
use super::PlayerError;
use std::{
    f64::consts::PI,
    sync::{Arc, Mutex},
};

#[derive(uniffi::Object)]
pub struct DsdFilter {
    rate: u32,
    step: usize,
    taps: Vec<[f32; 256]>,
    history: Mutex<Vec<Vec<u8>>>,
}

fn invalid() -> PlayerError {
    PlayerError::Decode {
        msg: "Unsupported DSD format or channel layout".into(),
    }
}

#[uniffi::export]
impl DsdFilter {
    #[uniffi::constructor]
    pub fn new(hz: u32, channels: u8) -> Result<Arc<Self>, PlayerError> {
        let rate = match hz {
            2822400 | 5644800 | 11289600 | 22579200 => 88200,
            3072000 | 6144000 | 12288000 | 24576000 => 96000,
            _ => return Err(invalid()),
        };
        if !(1..=8).contains(&channels) {
            return Err(invalid());
        }
        let step = (hz / rate / 8) as usize;
        let span = step * 20;
        let n = span * 8;
        // Blackman-windowed sinc. 30 kHz leaves a transition band above
        // audible frequencies and below the first folding band.
        let fc = 30000.0 / hz as f64;
        let weights: Vec<_> = (0..n)
            .map(|i| {
                let phase = 2.0 * PI * i as f64 / (n - 1) as f64;
                let x = PI * (i as f64 - (n - 1) as f64 / 2.0);
                (2.0 * fc * x).sin() / x * (0.42 - 0.5 * phase.cos() + 0.08 * (2.0 * phase).cos())
            })
            .collect();
        let norm = 0.5 / weights.iter().sum::<f64>();
        let taps = weights
            .as_chunks::<8>()
            .0
            .iter()
            .map(|w| {
                std::array::from_fn(|byte| {
                    (norm
                        * w.iter()
                            .enumerate()
                            .map(|(bit, v)| if byte & (128 >> bit) != 0 { *v } else { -*v })
                            .sum::<f64>()) as f32
                })
            })
            .collect();
        Ok(Arc::new(Self {
            rate,
            step,
            taps,
            history: Mutex::new(vec![vec![0x69; span - step]; channels as usize]),
        }))
    }

    pub fn output_rate(&self) -> u32 {
        self.rate
    }

    pub fn reset(&self) {
        for h in self.history.lock().unwrap().iter_mut() {
            h.clear();
            h.resize(self.taps.len() - self.step, 0x69)
        }
    }

    pub fn convert(&self, planes: Vec<Vec<u8>>) -> Result<Vec<u8>, PlayerError> {
        let mut history = self.history.lock().unwrap();
        if planes.len() != history.len() || planes.iter().any(|p| p.len() != planes[0].len()) {
            return Err(invalid());
        }
        for (h, p) in history.iter_mut().zip(planes) {
            h.extend(p)
        }
        let frames = (history[0].len() + self.step - self.taps.len()) / self.step;
        let mut out = Vec::with_capacity(frames * history.len() * 4);
        for frame in 0..frames {
            for h in history.iter() {
                let samples = &h[frame * self.step..];
                let sum: f32 = self
                    .taps
                    .iter()
                    .zip(samples)
                    .map(|(row, &b)| row[b as usize])
                    .sum();
                out.extend(sum.to_le_bytes());
            }
        }
        for h in history.iter_mut() {
            h.drain(..frames * self.step);
        }
        Ok(out)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn run(hz: u32, bytes: &[u8]) -> Vec<f32> {
        let filter = DsdFilter::new(hz, 1).unwrap();
        let raw = filter.convert(vec![bytes.to_vec()]).unwrap();
        raw.as_chunks::<4>()
            .0
            .iter()
            .map(|x| f32::from_le_bytes(*x))
            .collect()
    }
    #[test]
    fn split_blocks_reset_and_stereo() {
        for hz in [
            2822400, 5644800, 11289600, 22579200, 3072000, 6144000, 12288000, 24576000,
        ] {
            let filter = DsdFilter::new(hz, 2).unwrap();
            let data: Vec<u8> = (0..4096).map(|i| i as u8).collect();
            let convert = |b: &[u8]| {
                filter
                    .convert(vec![b.to_vec(), vec![0x69; b.len()]])
                    .unwrap()
            };
            let all = convert(&data);
            filter.reset();
            assert_eq!(all, data.chunks(127).flat_map(convert).collect::<Vec<_>>());
            assert_eq!(all.len(), 4096 / filter.step * 8);
            for pair in all.as_chunks::<8>().0 {
                assert!(f32::from_le_bytes(pair[4..].try_into().unwrap()).abs() < 1e-6)
            }
        }
    }
    #[test]
    fn reject_noise_that_folds_to_dc() {
        for hz in [2822400, 5644800, 11289600, 22579200] {
            let step = hz as usize / 88200 / 8;
            let input: Vec<_> = (0..step * 256)
                .map(|i| if i % step < step / 2 { 255 } else { 0 })
                .collect();
            let samples = run(hz, &input);
            assert!(samples[24..].iter().all(|x| x.abs() < 0.00001));
            let dc = run(hz, &vec![255; step * 64]);
            assert!((dc[50] - 0.5).abs() < 0.00001);
        }
    }
}

#[cfg(test)]
#[test]
fn generated_reference_levels() {
    let Ok(dir) = std::env::var("DSD_REFERENCES") else {
        return;
    };
    for multiple in [64, 128, 256, 512] {
        let bytes = std::fs::read(format!("{dir}/Reference-DSD{multiple}.dsf")).unwrap();
        let filter = DsdFilter::new(44100 * multiple, 2).unwrap();
        let mut pcm = vec![];
        for block in bytes[92..].as_chunks::<8192>().0 {
            let data = block
                .as_chunks::<4096>()
                .0
                .iter()
                .map(|c| c.iter().map(|v| v.reverse_bits()).collect())
                .collect();
            let raw = filter.convert(data).unwrap();
            pcm.extend(
                raw.as_chunks::<4>()
                    .0
                    .iter()
                    .map(|v| f32::from_le_bytes(*v) as f64),
            );
        }
        for channel in 0..2 {
            let level = |start: usize| {
                let sum: f64 = (start..start + 44100)
                    .map(|i| pcm[i * 2 + channel].powi(2))
                    .sum();
                10.0 * (sum / 44100.0).log10()
            };
            let quiet = level(22050);
            let tone = level(132300);
            println!("DSD{multiple} channel {channel} quiet {quiet:.1} dBFS tone {tone:.1} dBFS");
            assert!(quiet < -82.0 && (tone + 33.01).abs() < 0.15);
        }
    }
}
