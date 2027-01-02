//! Mix cue cache v3. Keep hop boundaries independent of codec buffer splits.
use super::{ks_correlate_camelot, pcm_frames, stereo};
use std::f64::consts::TAU;

const MAX_HOPS: usize = 1800;
const NOTES: usize = 24;

#[derive(Debug, uniffi::Record)]
pub struct MixEstimate {
    pub bpm: f32,
    pub first_beat_offset_ms: i64,
    pub bpm_confidence: f32,
    pub camelot_key: Option<String>,
    pub key_confidence: f32,
    pub rms_db: f32,
}

#[derive(Default)]
pub(crate) struct MixScan {
    start_ms: i64,
    rate: usize,
    stride: usize,
    frames: usize,
    total_sq: f64,
    hop_frames: usize,
    hop_sq: f64,
    envelope: Vec<f32>,
    downsample: f64,
    coeff: [f64; NOTES],
    prev: [f64; NOTES],
    older: [f64; NOTES],
    chroma: [f64; 12],
    invalid: bool,
}

impl MixScan {
    pub(crate) fn new(start_ms: i64) -> Self {
        Self {
            start_ms: start_ms.max(0),
            envelope: Vec::with_capacity(MAX_HOPS),
            ..Self::default()
        }
    }

    pub(super) fn set_rate(&mut self, rate: usize) {
        if self.rate == rate {
            return;
        }
        self.rate = rate;
        self.stride = (rate / 4000).max(1);
        for (bin, c) in self.coeff.iter_mut().enumerate() {
            let hz = 130.8128 * 2.0f64.powf(bin as f64 / 12.0);
            *c = 2.0 * (TAU * hz * self.stride as f64 / rate as f64).cos();
        }
    }

    pub(crate) fn push(&mut self, pcm: &[u8], frames: i32, rate: i32, channels: i32) -> bool {
        let Some(block) = pcm_frames(pcm, frames, channels, 16_384) else {
            self.invalid = true;
            return false;
        };
        if self.invalid || !(8000..=192000).contains(&rate) {
            self.invalid = true;
            return false;
        }
        self.set_rate(rate as usize);
        for frame in block {
            let [l, r] = stereo(frame);
            if !self.sample((l + r) * 0.5) {
                return false;
            }
        }
        true
    }

    pub(super) fn sample(&mut self, value: f32) -> bool {
        if self.envelope.len() == MAX_HOPS {
            return false;
        }
        let sq = f64::from(value * value);
        if !sq.is_finite() {
            self.invalid = true;
            return false;
        }
        self.hop_sq += sq;
        self.total_sq += sq;
        self.frames += 1;
        self.downsample += f64::from(value);
        if self.frames.is_multiple_of(self.stride) {
            let x = self.downsample / self.stride as f64;
            for i in 0..NOTES {
                let next = x + self.coeff[i] * self.prev[i] - self.older[i];
                self.older[i] = self.prev[i];
                self.prev[i] = next;
            }
            self.downsample = 0.0;
        }
        self.hop_frames += 1;
        if self.hop_frames >= self.rate / 100 {
            self.envelope
                .push((self.hop_sq / self.hop_frames as f64).sqrt() as f32);
            self.hop_frames = 0;
            self.hop_sq = 0.0;
            // Only complete 300 ms Goertzel windows contribute to the key.
            if self.envelope.len().is_multiple_of(30) {
                for i in 0..NOTES {
                    let x = self.prev[i];
                    let y = self.older[i];
                    self.chroma[i % 12] += (x * x + y * y - self.coeff[i] * x * y).max(0.0);
                }
                self.prev.fill(0.0);
                self.older.fill(0.0);
            }
        }
        self.envelope.len() < MAX_HOPS
    }

    pub(crate) fn finish(&self, clean_end: bool) -> Option<MixEstimate> {
        if self.invalid
            || self.envelope.len() < 300
            || (!clean_end && self.envelope.len() < MAX_HOPS)
        {
            return None;
        }
        let result = self.estimate();
        // No onset evidence: don't publish the first lag as a measured tempo.
        (result.bpm_confidence > 0.0).then_some(result)
    }

    pub(super) fn estimate(&self) -> MixEstimate {
        let (bpm, first_beat_offset_ms, bpm_confidence) = tempo(&self.envelope, self.start_ms);
        let (camelot_key, key_confidence) = ks_correlate_camelot(&self.chroma);
        let mean = self.total_sq / self.frames.max(1) as f64;
        MixEstimate {
            bpm,
            first_beat_offset_ms,
            bpm_confidence,
            camelot_key,
            key_confidence,
            rms_db: (20.0 * mean.max(1e-8).sqrt().log10()).clamp(-36.0, 0.0) as f32,
        }
    }
}

fn tempo(env: &[f32], start_ms: i64) -> (f32, i64, f32) {
    let available_hops = env.len();
    if available_hops < 200 {
        return (0.0, 0, 0.0);
    }
    let mut flux = vec![0.0f32; available_hops];
    for i in 1..available_hops {
        let d = env[i] - env[i - 1];
        if d > 0.0 {
            flux[i] = d;
        }
    }

    let power: f64 = flux.iter().map(|&v| (v * v) as f64).sum::<f64>() / available_hops as f64;
    if power == 0.0 {
        return (0.0, 0, 0.0);
    }

    let mut best_lag = 50usize;
    let mut best_score = -1.0f64;

    for lag in 33..=86 {
        let count = available_hops - lag;
        let mut sum = 0.0f64;
        for i in 0..count {
            sum += (flux[i] * flux[i + lag]) as f64;
        }
        let norm = sum / count as f64;
        let bpm_cand = 6_000.0 / lag as f32;
        let diff = bpm_cand - 122.0;
        let prior = 1.0 + 0.12 * (-(diff * diff) / (2.0 * 36.0 * 36.0)).exp() as f64;
        let score = norm * prior;
        if score > best_score {
            best_score = score;
            best_lag = lag;
        }
    }

    let mut bpm = 6_000.0 / best_lag as f32;
    while bpm < 80.0 {
        bpm *= 2.0;
    }
    while bpm > 168.0 {
        bpm *= 0.5;
    }
    let rounded_bpm = (bpm * 10.0).round_ties_even() / 10.0;

    let beat_period_hops = (6_000.0 / rounded_bpm).clamp(25.0, 100.0) as usize;
    let mut best_phase = 0usize;
    let mut best_phase_energy = -1.0f64;
    for phase in 0..beat_period_hops {
        let mut e = 0.0f64;
        let mut k = phase;
        while k < available_hops {
            e += flux[k] as f64;
            k += beat_period_hops;
        }
        if e > best_phase_energy {
            best_phase_energy = e;
            best_phase = phase;
        }
    }
    let period_ms = (beat_period_hops * 10) as i64;
    let first_beat_offset_ms = (start_ms % period_ms + (best_phase * 10) as i64) % period_ms;
    let confidence = (best_score / power.max(1e-10)).clamp(0.0, 1.0) as f32;

    (rounded_bpm, first_beat_offset_ms, confidence)
}
