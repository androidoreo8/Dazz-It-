//! Discrete ladder nonlinearity, settling, NOS droop and Class-A I/V voicing.

use super::{unit_control, AnalogVoicing, Biquad};
use crate::api::FilterKind;
use std::f64::consts::PI;

#[derive(Clone, Copy, PartialEq)]
pub struct R2rDacSettings {
    enabled: bool,
    topology: u8,
    texture: f32,
    rolloff: f32,
    warmth: f32,
    wet: f32,
}

impl Default for R2rDacSettings {
    fn default() -> Self {
        Self::new(false, 1, 0.45, 0.55, 0.45, 0.75)
    }
}

impl R2rDacSettings {
    pub fn new(
        enabled: bool,
        topology: u8,
        texture: f32,
        rolloff: f32,
        warmth: f32,
        wet: f32,
    ) -> Self {
        Self {
            enabled,
            topology: if topology <= 2 { topology } else { 1 },
            texture: unit_control(texture),
            rolloff: unit_control(rolloff),
            warmth: unit_control(warmth),
            wet: unit_control(wet),
        }
    }

    pub fn is_active(self) -> bool {
        self.enabled && self.wet > 0.005
    }
}

pub struct R2rDacProcessor {
    pub(super) settings: R2rDacSettings,
    dnl: f32,
    harmonic: f32,
    slew: f32,
    settled: [f32; 2],
    voicing: AnalogVoicing,
}

impl R2rDacProcessor {
    pub fn new(settings: R2rDacSettings, sample_rate: u32) -> Self {
        let rate = f64::from(sample_rate.max(8_000));
        let (corner, attenuation, scale, body, richness): (f64, f32, f32, f32, f32) =
            match settings.topology {
                0 => (13_600.0, -3.4, 0.24, 1.35, 0.14),  // NOS Classic
                2 => (18_500.0, -0.65, 0.08, 0.55, 0.06), // OS Precision
                _ => (15_800.0, -2.2, 0.14, 0.90, 0.09),  // NOS Discrete
            };
        let nos = Biquad::design(
            FilterKind::HighShelf,
            rate,
            corner.min(rate * 0.45),
            f64::from(attenuation * (0.25 + settings.rolloff * 1.15)),
            0.58,
        );
        let iv = Biquad::design(
            FilterKind::LowShelf,
            rate,
            145.0,
            f64::from(body * (0.30 + settings.warmth * 1.20)),
            0.66,
        );
        Self {
            settings,
            dnl: scale * (0.25 + settings.texture * 0.95),
            harmonic: richness * (0.30 + settings.warmth * 0.90),
            slew: (0.04 + settings.rolloff * 0.14).clamp(0.02, 0.24) * 0.35,
            settled: [0.0; 2],
            voicing: AnalogVoicing::new(rate, [nos, iv]),
        }
    }

    #[inline]
    fn shape(&self, x: f32) -> f32 {
        let contour = x * (1.0 + self.dnl * 0.085 * (-f64::from(x.abs()) * 6.5).exp() as f32);
        let ripple = self.dnl
            * 0.012
            * (f64::from(x) * 16.0 * PI).sin() as f32
            * (1.0 / (1.0 + x.abs() * 3.0));
        let density = self.harmonic * 0.14 * (x * x);
        let scale = 1.0 + self.harmonic * 0.35;
        f64::from(contour * scale).tanh() as f32 / scale + ripple + density
    }

    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        self.process_channels(samples, 2);
    }

    pub(super) fn process_channels(&mut self, samples: &mut [f32], channels: usize) {
        if !self.settings.is_active() {
            return;
        }
        for frame in samples.chunks_exact_mut(channels) {
            for (ch, sample) in frame.iter_mut().enumerate() {
                let input = if sample.is_finite() { *sample } else { 0.0 };
                let shaped = self.shape(input);
                let settled = shaped * (1.0 - self.slew) + self.settled[ch] * self.slew;
                self.settled[ch] = settled;
                *sample = self
                    .voicing
                    .process(ch, input, settled, 1.0, self.settings.wet);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ladder_topologies_match_kotlin_stereo_reference() {
        // AudiophileDspProcessors.kt at 48 kHz with default controls.
        let expected = [
            [
                0.6112024,
                -0.33323592,
                -0.5627378,
                -0.042955566,
                -0.09517924,
                8.609985e-4,
                0.3294301,
                -0.25147685,
            ],
            [
                0.64127123,
                -0.35103646,
                -0.62479305,
                -0.02844408,
                -0.08027795,
                0.006575683,
                0.36245763,
                -0.26768625,
            ],
            [
                0.67016625,
                -0.36795104,
                -0.6939169,
                -0.008153593,
                -0.03924099,
                0.0037244633,
                0.37751442,
                -0.28209296,
            ],
        ];
        for topology in [0, 1, 2, 255] {
            let cfg = R2rDacSettings::new(true, topology, 0.45, 0.55, 0.45, 0.75);
            let mut dac = R2rDacProcessor::new(cfg, 48_000);
            let mut x = [0.8, -0.4, -0.9, 0.01, 0.0, 0.0, 0.4, -0.3];
            dac.process_interleaved(&mut x[..2]);
            dac.process_interleaved(&mut x[2..]);
            let reference = expected.get(topology as usize).unwrap_or(&expected[1]);
            for (a, b) in x.iter().zip(reference) {
                assert!((a - b).abs() < 1e-6);
            }
        }
    }

    #[test]
    fn ladder_settling_is_channel_local_and_dc_decays() {
        let mut dac = R2rDacProcessor::new(R2rDacSettings::new(true, 0, 1.0, 1.0, 1.0, 1.0), 8_000);
        let mut x = [0.0; 4096];
        for frame in x.as_chunks_mut::<2>().0 {
            frame[0] = 0.5;
        }
        dac.process_interleaved(&mut x);
        assert!(x[0] > 0.1);
        assert!(x[4094].abs() < 1e-6);
        assert!(x.as_chunks::<2>().0.iter().all(|f| f[1] == 0.0));
    }
}
