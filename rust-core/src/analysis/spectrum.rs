//! Seek-sampled spectra. The static card averages all channels. The detail
//! sheet uses the first two channels, duplicating mono as the decoder did.
use super::report::Measurements;
use super::{pcm_frames, read_sample, stereo, SampledReport, WindowFft};

const CARD_SIZE: usize = 1024;
const DETAIL_SIZE: usize = 4096;
const CARD_FLOOR: f32 = -72.0;
const DETAIL_FLOOR: f32 = -120.0;

#[derive(Debug, uniffi::Record)]
pub struct TrackSpectrum {
    pub matrix: Vec<u8>,
    pub cutoff_hz: Option<f32>,
}

enum Band {
    Interpolate(usize, f32),
    Peak(usize, usize),
}

fn log_bands(rate: i32, size: usize, bins: usize, detailed: bool) -> Vec<Band> {
    let low = 20.0_f64.ln();
    let span = (rate as f64 / 2.0).ln() - low;
    let half = size / 2;
    let edge = |i: usize| {
        let hz = (low + span * (i as f64 / bins as f64)).exp();
        if detailed {
            hz / (rate as f64 / size as f64)
        } else {
            f64::from(hz as f32 / (rate as f32 / size as f32))
        }
    };
    (0..bins)
        .map(|i| {
            let a = edge(i).clamp(1.0, (half - detailed as usize) as f64);
            let b = edge(i + 1).clamp(a, half as f64);
            let threshold = if detailed { 1.0 } else { 1.15 };
            if b - a < threshold {
                let mid = ((a + b) * 0.5).min((half - 1) as f64);
                Band::Interpolate(mid as usize, mid.fract() as f32)
            } else {
                Band::Peak(a as usize, b.ceil() as usize)
            }
        })
        .collect()
}

struct Projector {
    fft: WindowFft,
    db: Vec<f32>,
    average: Vec<f32>,
    bands: Vec<Band>,
    rate: i32,
    floor: f32,
    populated: usize,
    columns: usize,
    bins: usize,
    detailed: bool,
    energy: [(f64, usize); 4],
}

impl Projector {
    fn new(columns: usize, bins: usize, detailed: bool) -> Self {
        let size = if detailed { DETAIL_SIZE } else { CARD_SIZE };
        Self {
            fft: WindowFft::new(size),
            db: vec![0.0; size / 2 + 1],
            average: vec![0.0; size / 2 + 1],
            bands: Vec::new(),
            rate: 0,
            floor: if detailed { DETAIL_FLOOR } else { CARD_FLOOR },
            populated: 0,
            columns,
            bins,
            detailed,
            energy: [(0.0, 0); 4],
        }
    }

    fn set_rate(&mut self, rate: i32) -> bool {
        if !(8000..=768000).contains(&rate) {
            return false;
        }
        if self.rate == 0 {
            self.rate = rate;
            self.bands = log_bands(rate, self.fft.input.len(), self.bins, self.detailed);
        }
        self.rate == rate
    }

    fn project(
        &mut self,
        samples: impl Fn(usize) -> f32,
        matrix: &mut Vec<u8>,
        combined: bool,
    ) -> Option<()> {
        let size = self.fft.input.len() as f32;
        let spectrum = self.fft.transform(samples)?;
        for (k, c) in spectrum.iter().enumerate() {
            let mag = c.norm() / (size * 0.25);
            if !mag.is_finite() {
                return None;
            }
            let db = if mag <= 1e-7 {
                self.floor
            } else {
                ((20.0 * f64::from(mag).log10()) as f32).clamp(self.floor, 0.0)
            };
            self.db[k] = db;
            if !combined {
                continue;
            }
            if self.detailed {
                self.average[k] += db / self.columns as f32;
                let hz = k as f32 * self.rate as f32 / size;
                // First matching range wins, including the overlap at 20..30 Hz.
                let band = if (1.0..=30.0).contains(&hz) {
                    0
                } else if (20.0..=250.0).contains(&hz) {
                    1
                } else if (250.0..=4000.0).contains(&hz) {
                    2
                } else if (4000.0..=20000.0).contains(&hz) {
                    3
                } else {
                    continue;
                };
                self.energy[band].0 += f64::from(mag * mag);
                self.energy[band].1 += 1;
            } else {
                self.average[k] += db;
            }
        }
        if combined {
            self.populated += 1;
        }
        for band in &self.bands {
            let value = match *band {
                Band::Interpolate(i, fraction) => {
                    self.db[i] * (1.0 - fraction) + self.db[i + 1] * fraction
                }
                Band::Peak(start, end) => self.db[start..=end]
                    .iter()
                    .copied()
                    .fold(self.floor, f32::max),
            };
            matrix.extend_from_slice(&value.clamp(self.floor, 0.0).to_le_bytes());
        }
        Some(())
    }

    fn cutoff(&self) -> Option<f32> {
        let divisor = if self.detailed {
            1.0
        } else {
            self.populated as f32
        };
        let peak = self.average[1..]
            .iter()
            .map(|v| v / divisor)
            .fold(CARD_FLOOR, f32::max);
        if peak < -64.0 {
            return None;
        }
        let threshold = (CARD_FLOOR + 8.0).max(peak - 36.0);
        let k = self.average[1..]
            .iter()
            .rposition(|v| v / divisor >= threshold)?
            + 1;
        Some(k as f32 * (self.rate as f32 / self.fft.input.len() as f32))
    }
}

pub(crate) struct SpectrumScan {
    projector: Projector,
    received: usize,
    matrix: Vec<u8>,
    left: Vec<u8>,
    right: Vec<u8>,
    stereo: Vec<[f32; 2]>,
    mono: Vec<f32>,
    stats: Measurements,
    failed: bool,
}

impl SpectrumScan {
    pub(crate) fn new(columns: i32, bins: i32, detailed: bool) -> Option<Self> {
        if !(1..=768).contains(&columns) || !(1..=384).contains(&bins) {
            return None;
        }
        let (columns, bins) = (columns as usize, bins as usize);
        let bytes = columns * bins * 4;
        let channel_bytes = if detailed { bytes } else { 0 };
        Some(Self {
            projector: Projector::new(columns, bins, detailed),
            received: 0,
            matrix: Vec::with_capacity(bytes),
            left: Vec::with_capacity(channel_bytes),
            right: Vec::with_capacity(channel_bytes),
            // The detail sheet re-spaces columns over concatenated short seeks.
            // Keep just that capped excerpt (at most 24 MiB), never the full file.
            stereo: Vec::with_capacity(if detailed { columns * DETAIL_SIZE } else { 0 }),
            mono: vec![0.0; if detailed { 0 } else { CARD_SIZE }],
            stats: Measurements::default(),
            failed: false,
        })
    }

    pub(crate) fn push(&mut self, pcm: &[u8], frames: i32, rate: i32, channels: i32) -> bool {
        if self.failed || self.received >= self.projector.columns {
            return false;
        }
        self.failed = self.add_window(pcm, frames, rate, channels).is_none();
        !self.failed
    }

    fn add_window(&mut self, pcm: &[u8], frames: i32, rate: i32, channels: i32) -> Option<()> {
        let p = &mut self.projector;
        let block = pcm_frames(pcm, frames, channels, p.fft.input.len())?;
        self.received += 1;
        if frames > 0 && !p.set_rate(rate) {
            return None;
        }
        if p.detailed {
            let start = self.stereo.len();
            for frame in block {
                let pair = stereo(frame);
                if pair.iter().any(|&v| !(v * v).is_finite()) {
                    return None;
                }
                self.stereo.push(pair);
            }
            self.stats.observe(&self.stereo[start..], start);
        } else if frames <= 64 {
            for _ in 0..p.bins {
                self.matrix.extend_from_slice(&CARD_FLOOR.to_le_bytes());
            }
        } else {
            self.mono.fill(0.0);
            for (dst, frame) in self.mono.iter_mut().zip(block) {
                *dst = frame
                    .as_chunks::<4>()
                    .0
                    .iter()
                    .map(|b| read_sample(b))
                    .sum::<f32>()
                    / channels as f32;
            }
            p.project(|i| self.mono[i], &mut self.matrix, true)?;
        }
        Some(())
    }

    pub(crate) fn finish_spectrum(self) -> Option<TrackSpectrum> {
        let p = self.projector;
        if self.failed || self.received != p.columns || p.detailed || p.populated == 0 {
            return None;
        }
        Some(TrackSpectrum {
            matrix: self.matrix,
            cutoff_hz: p.cutoff(),
        })
    }

    /// Return true only if another batch is needed. finish_report checks completeness.
    pub(crate) fn step(&mut self, duration_ms: i64) -> bool {
        let p = &mut self.projector;
        if self.failed
            || self.received != p.columns
            || !p.detailed
            || self.stereo.len() < 128
            || duration_ms <= 0
        {
            return false;
        }
        let n = self.stereo.len();
        let block = (n / p.columns).max(1);
        let last_start = n.saturating_sub(DETAIL_SIZE);
        for col in p.populated..(p.populated + 8).min(p.columns) {
            let frac = col as f32 / (p.columns - 1).max(1) as f32;
            let start = (frac * last_start as f32) as usize;
            let slice = &self.stereo[start..];
            let pair = |i: usize| slice.get(i).copied().unwrap_or_default();
            if p.project(|i| pair(i)[0], &mut self.left, false).is_none()
                || p.project(|i| pair(i)[1], &mut self.right, false).is_none()
                || p.project(
                    |i| {
                        let [l, r] = pair(i);
                        (l + r) * 0.5
                    },
                    &mut self.matrix,
                    true,
                )
                .is_none()
            {
                self.failed = true;
                return false;
            }
            let from = col * block;
            if from < n {
                let end = (from + block).min(n);
                self.stats.loudness(&self.stereo[from..end]);
                let to = if col + 1 == p.columns { n } else { end };
                self.stats
                    .silence(&self.stereo[from..to], from, duration_ms);
            }
        }
        p.populated < p.columns
    }

    pub(crate) fn finish_report(
        self,
        duration_ms: i64,
        tag_gain_db: Option<f32>,
    ) -> Option<SampledReport> {
        let p = self.projector;
        if self.failed || !p.detailed || p.populated != p.columns || duration_ms <= 0 {
            return None;
        }
        let spectrum = TrackSpectrum {
            matrix: self.matrix,
            cutoff_hz: p.cutoff(),
        };
        let bands = p.energy.map(|(sum, count)| {
            if count == 0 || sum <= 1e-12 {
                -60.0
            } else {
                (10.0 * (sum / count as f64).log10()).clamp(-60.0, 0.0) as f32
            }
        });
        Some(self.stats.finish(
            duration_ms,
            tag_gain_db,
            p.columns,
            bands,
            spectrum,
            [self.left, self.right],
        ))
    }
}
