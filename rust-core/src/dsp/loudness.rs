//! Two-shelf approximation to the change in ISO 226:2023 contours.
//! The reference is an estimate of SPL at 1 kHz, not a device calibration.

use super::biquad::{Biquad, BiquadState};
use crate::api::FilterKind;
use std::f64::consts::FRAC_1_SQRT_2;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Iso226LoudnessSettings {
    pub enabled: bool,
    pub reference_db: f32,
    pub attenuation_db: f32,
    pub strength: f32,
}

impl Default for Iso226LoudnessSettings {
    fn default() -> Self {
        Self {
            enabled: false,
            reference_db: 80.0,
            attenuation_db: 0.0,
            strength: 1.0,
        }
    }
}

// ISO 226:2023, equation (1). Subtract the 1 kHz level to get relative SPL.
fn contour(phon: f64, alpha: f64, lu: f64, threshold: f64) -> f64 {
    let excitation = (4e-10_f64).powf(0.3 - alpha) * (10f64.powf(0.03 * phon) - 10f64.powf(0.072));
    let floor = 10f64.powf(alpha * (threshold + lu) / 10.0);
    10.0 / alpha * (excitation + floor).log10() - lu - phon
}

fn shelf_mix(boost: f64, cap: f64, strength: f64) -> f64 {
    let db = boost.clamp(0.0, cap) * strength;
    (10f64.powf(db / 20.0) - 1.0) / (10f64.powf(cap / 20.0) - 1.0)
}

struct Shelf {
    filter: Biquad,
    state: [BiquadState; 2],
    peak_bound: f64,
    weight: f64,
    target: f64,
}

impl Shelf {
    fn new(kind: FilterKind, rate: f64, hz: f64, db: f64) -> Self {
        let filter = Biquad::design(kind, rate, hz, db, FRAC_1_SQRT_2).unwrap();
        // Sum the absolute impulse response at setup. This reserves headroom
        // for transients, including ringing beyond the steady-state boost.
        let mut probe = BiquadState::default();
        let mut peak_bound = f64::from(probe.process(&filter, 1.0)).abs();
        for _ in 0..(12.0 * rate / hz.min(rate * 0.5 - hz)).ceil() as usize {
            peak_bound += f64::from(probe.process(&filter, 0.0)).abs();
        }
        Self {
            filter,
            state: [BiquadState::default(); 2],
            peak_bound: peak_bound + 1e-6,
            weight: 0.0,
            target: 0.0,
        }
    }

    fn contribution(&mut self, channel: usize, x: f32) -> f64 {
        let y = self.state[channel].process(&self.filter, x);
        self.weight * (f64::from(y) - self.peak_bound * f64::from(x))
    }
}

pub struct Iso226Loudness {
    channels: usize,
    low: Shelf,
    high: Option<Shelf>,
    ramp_frames: usize,
    remaining: usize,
    active: bool,
}

impl Iso226Loudness {
    pub fn new(sample_rate: u32, channels: usize, settings: Iso226LoudnessSettings) -> Self {
        assert!(sample_rate >= 8000 && matches!(channels, 1 | 2));
        let rate = f64::from(sample_rate);
        let mut processor = Self {
            channels,
            low: Shelf::new(FilterKind::LowShelf, rate, 100.0, 10.0),
            high: (sample_rate >= 22_050)
                .then(|| Shelf::new(FilterKind::HighShelf, rate, 10_000.0, 4.0)),
            ramp_frames: (rate * 0.015).round() as usize,
            remaining: 0,
            active: false,
        };
        processor.set_settings(settings);
        processor
    }

    pub fn is_active(&self) -> bool {
        self.active
    }

    pub fn reset(&mut self) {
        self.low.state = [BiquadState::default(); 2];
        self.low.weight = 0.0;
        if let Some(high) = &mut self.high {
            high.state = [BiquadState::default(); 2];
            high.weight = 0.0;
        }
        self.remaining = self.ramp_frames;
    }

    /// Retarget from the live mix. Bypass takes effect immediately.
    pub fn set_settings(&mut self, settings: Iso226LoudnessSettings) {
        self.active = settings.enabled
            && settings.reference_db.is_finite()
            && settings.attenuation_db.is_finite()
            && settings.attenuation_db < -0.5
            && settings.strength.is_finite()
            && settings.strength > 0.0;
        if !self.active {
            self.reset();
            return;
        }
        let reference = f64::from(settings.reference_db.clamp(65.0, 90.0));
        let attenuation = f64::from(settings.attenuation_db.max(-48.0));
        let strength = f64::from(settings.strength.min(1.0));
        // Table 1 at 100 Hz and 10 kHz. Anchor the high band at
        // 80 phon or below. Stop at the 10 kHz relative peak (~26 phon).
        let delta = |level: f64, floor, alpha, lu, threshold| {
            contour((level + attenuation).max(floor), alpha, lu, threshold)
                - contour(level, alpha, lu, threshold)
        };
        let low = shelf_mix(delta(reference, 20.0, 0.433, -8.2, 26.5), 10.0, strength);
        let high = shelf_mix(
            delta(reference.min(80.0), 26.0, 0.323, -10.9, 13.9),
            4.0,
            strength,
        );
        let mut bound = 1.0 + low * (self.low.peak_bound - 1.0);
        if let Some(shelf) = &mut self.high {
            bound += high * (shelf.peak_bound - 1.0);
            shelf.target = high / bound;
        }
        self.low.target = low / bound;
        self.remaining = self.ramp_frames;
    }

    pub fn process(&mut self, samples: &mut [f32]) {
        if !self.active {
            return;
        }
        for frame in samples.chunks_exact_mut(self.channels) {
            if self.remaining > 0 {
                let step = 1.0 / self.remaining as f64;
                self.low.weight += (self.low.target - self.low.weight) * step;
                if let Some(high) = &mut self.high {
                    high.weight += (high.target - high.weight) * step;
                }
                self.remaining -= 1;
            }
            for (ch, sample) in frame.iter_mut().enumerate() {
                let x = if sample.is_finite() { *sample } else { 0.0 };
                let mut y = f64::from(x) + self.low.contribution(ch, x);
                if let Some(high) = &mut self.high {
                    y += high.contribution(ch, x);
                }
                *sample = y as f32;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn settings(attenuation_db: f32) -> Iso226LoudnessSettings {
        Iso226LoudnessSettings {
            enabled: true,
            attenuation_db,
            ..Default::default()
        }
    }

    #[test]
    fn bypass_is_immediate_and_preserves_bits() {
        let mut processor = Iso226Loudness::new(48_000, 2, settings(-24.0));
        processor.process(&mut [0.25; 100]);
        for bypass in [
            settings(0.0),
            settings(-0.5),
            Iso226LoudnessSettings {
                enabled: false,
                ..settings(-48.0)
            },
            Iso226LoudnessSettings {
                strength: 0.0,
                ..settings(-48.0)
            },
        ] {
            processor.set_settings(bypass);
            assert!(!processor.is_active());
            let mut samples = [-0.0, 1.25, -1.25, f32::from_bits(0x7fc0_0001)];
            let bits = samples.map(f32::to_bits);
            processor.process(&mut samples);
            assert_eq!(samples.map(f32::to_bits), bits);
        }
    }

    fn power_db(attenuation: f32, hz: f64) -> f64 {
        let mut processor = Iso226Loudness::new(48_000, 1, settings(attenuation));
        assert!(processor.is_active());
        let mut samples: Vec<f32> = (0..9600)
            .map(|i| (std::f64::consts::TAU * hz * f64::from(i) / 48_000.0).sin() as f32)
            .collect();
        processor.process(&mut samples);
        assert!(samples.iter().all(|s| s.abs() <= 1.0));
        let power: f64 = samples[4800..].iter().map(|&s| f64::from(s).powi(2)).sum();
        10.0 * power.log10()
    }

    #[test]
    fn quieter_listening_boosts_both_shelves_relative_to_midrange() {
        let boosts = |attenuation| {
            let mid = power_db(attenuation, 1000.0);
            (
                power_db(attenuation, 30.0) - mid,
                power_db(attenuation, 18_000.0) - mid,
            )
        };
        let (low, high) = boosts(-8.0);
        let (quiet_low, quiet_high) = boosts(-40.0);
        assert!(low > 1.0 && quiet_low > low && quiet_low <= 10.1);
        assert!(high > 0.2 && quiet_high > high && quiet_high <= 4.1);
        let delta = contour(60.0, 0.433, -8.2, 26.5) - contour(80.0, 0.433, -8.2, 26.5);
        assert!((delta - 6.0434).abs() < 0.001);
    }

    #[test]
    fn volume_retarget_ramps_and_leaves_transient_headroom() {
        let mut processor = Iso226Loudness::new(48_000, 1, settings(-8.0));
        let mut samples = vec![0.75; 4800];
        processor.process(&mut samples);
        let before = samples[4799];
        processor.set_settings(settings(-48.0));
        samples.fill(0.75);
        processor.process(&mut samples);
        assert!((samples[0] - before).abs() < 0.001);
        assert!((samples[4799] - before).abs() > 0.01);
        for (i, x) in samples.iter_mut().enumerate() {
            *x = if i % 317 < 110 { 1.0 } else { -1.0 };
        }
        processor.process(&mut samples);
        assert!(samples.iter().all(|s| s.abs() <= 1.0));
    }
}
