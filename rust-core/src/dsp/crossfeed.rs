//! Clean-room stereo headphone crossfeed filter matching `Crossfeed.kt`.
//!
//! Only the inter-channel difference (L - R) below ~700 Hz is blended across
//! ears, preserving center-panned tone while simulating speaker head shadow.

use std::f64::consts::PI;

const CORNER_HZ: f64 = 700.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum CrossfeedLevel {
    #[default]
    Off,
    Light,
    Medium,
    Strong,
}

impl CrossfeedLevel {
    #[inline]
    pub fn blend(self) -> f32 {
        match self {
            CrossfeedLevel::Off => 0.0,
            CrossfeedLevel::Light => 0.24,
            CrossfeedLevel::Medium => 0.31,
            CrossfeedLevel::Strong => 0.37,
        }
    }

    #[inline]
    pub fn is_active(self) -> bool {
        self != CrossfeedLevel::Off
    }
}

/// Zero-allocation stereo interleaved headphone crossfeed processor.
pub struct CrossfeedProcessor {
    level: CrossfeedLevel,
    blend: f32,
    smoothing: f32,
    headroom: f32,
    low: f32,
}

impl CrossfeedProcessor {
    pub fn new(sample_rate: u32, level: CrossfeedLevel) -> Self {
        let rate = sample_rate.max(8_000) as f64;
        let smoothing = (1.0 - (-2.0 * PI * CORNER_HZ / rate).exp()) as f32;
        let blend = level.blend();
        let headroom = 1.0 / (1.0 + blend);
        Self {
            level,
            blend,
            smoothing,
            headroom,
            low: 0.0,
        }
    }

    pub fn set_level(&mut self, level: CrossfeedLevel) {
        if self.level == level {
            return;
        }
        self.level = level;
        self.blend = level.blend();
        self.headroom = 1.0 / (1.0 + self.blend);
        if !level.is_active() {
            self.low = 0.0;
        }
    }

    #[inline]
    pub fn level(&self) -> CrossfeedLevel {
        self.level
    }

    #[inline]
    pub fn is_active(&self) -> bool {
        self.level.is_active()
    }

    pub fn reset(&mut self) {
        self.low = 0.0;
    }

    /// Process stereo interleaved f32 frames in place. Exact no-op when `Off`.
    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        if !self.is_active() {
            return;
        }
        let blend = self.blend;
        let smoothing = self.smoothing;
        let headroom = self.headroom;
        let mut low = self.low;
        for frame in samples.as_chunks_mut::<2>().0 {
            let left = if frame[0].is_finite() { frame[0] } else { 0.0 };
            let right = if frame[1].is_finite() { frame[1] } else { 0.0 };
            low += smoothing * (left - right - low);
            if low.abs() < 1e-15 {
                low = 0.0;
            }
            let shared = blend * low;
            frame[0] = (left - shared) * headroom;
            frame[1] = (right + shared) * headroom;
        }
        self.low = low;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::f64::consts::TAU;

    #[test]
    fn off_is_bit_transparent() {
        let mut cf = CrossfeedProcessor::new(48_000, CrossfeedLevel::Off);
        assert!(!cf.is_active());
        let mut samples = [-0.0f32, 1.25, f32::from_bits(0x7fc0_0001), -0.5];
        let bits = samples.map(f32::to_bits);
        cf.process_interleaved(&mut samples);
        assert_eq!(samples.map(f32::to_bits), bits);
    }

    #[test]
    fn center_signal_preserves_exact_balance_and_tone() {
        let mut cf = CrossfeedProcessor::new(48_000, CrossfeedLevel::Medium);
        let headroom = 1.0 / (1.0 + CrossfeedLevel::Medium.blend());
        let mut samples: Vec<f32> = (0..2_000)
            .flat_map(|i| {
                let s = (TAU * 1_000.0 * i as f64 / 48_000.0).sin() as f32 * 0.8;
                [s, s]
            })
            .collect();
        let orig = samples.clone();
        cf.process_interleaved(&mut samples);
        for (out, &inp) in samples
            .as_chunks::<2>()
            .0
            .iter()
            .zip(orig.as_chunks::<2>().0)
        {
            assert!((out[0] - out[1]).abs() < 1e-7);
            assert!((out[0] - inp[0] * headroom).abs() < 1e-6);
        }
    }

    #[test]
    fn low_frequency_bleeds_more_than_high_frequency() {
        let bleed_ratio = |freq_hz: f64| {
            let mut cf = CrossfeedProcessor::new(48_000, CrossfeedLevel::Strong);
            let mut samples: Vec<f32> = (0..9_600)
                .flat_map(|i| {
                    let s = (TAU * freq_hz * i as f64 / 48_000.0).sin() as f32 * 0.5;
                    [s, 0.0]
                })
                .collect();
            cf.process_interleaved(&mut samples);
            let tail = &samples.as_chunks::<2>().0[4_800..];
            let l_rms: f64 = (tail.iter().map(|f| f64::from(f[0]).powi(2)).sum::<f64>()
                / tail.len() as f64)
                .sqrt();
            let r_rms: f64 = (tail.iter().map(|f| f64::from(f[1]).powi(2)).sum::<f64>()
                / tail.len() as f64)
                .sqrt();
            r_rms / l_rms
        };
        let low_bleed = bleed_ratio(100.0);
        let high_bleed = bleed_ratio(10_000.0);
        assert!(low_bleed > 0.45, "low bleed {low_bleed}");
        assert!(high_bleed < 0.05, "high bleed {high_bleed}");
        assert!(low_bleed > high_bleed * 8.0);
    }

    #[test]
    fn hard_panned_full_scale_never_clips_and_reset_clears_state() {
        let mut cf = CrossfeedProcessor::new(48_000, CrossfeedLevel::Strong);
        let mut samples = [1.0f32, -1.0].repeat(4_000);
        cf.process_interleaved(&mut samples);
        assert!(samples.iter().all(|s| s.is_finite() && s.abs() <= 1.0001));
        cf.reset();
        let mut impulse = [0.0f32, 0.0];
        cf.process_interleaved(&mut impulse);
        assert_eq!(impulse, [0.0, 0.0]);
    }
}
