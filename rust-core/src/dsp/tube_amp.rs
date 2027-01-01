//! Asymmetric tube transfer and transformer voicing for interleaved stereo.

use super::{unit_control, AnalogVoicing, Biquad};
use crate::api::FilterKind;

#[derive(Clone, Copy, PartialEq)]
pub struct TubeAmpSettings {
    enabled: bool,
    topology: u8,
    drive: f32,
    bias: f32,
    warmth: f32,
    wet: f32,
}

impl Default for TubeAmpSettings {
    fn default() -> Self {
        Self::new(false, 0, 0.35, 0.40, 0.45, 0.70)
    }
}

impl TubeAmpSettings {
    pub fn new(enabled: bool, topology: u8, drive: f32, bias: f32, warmth: f32, wet: f32) -> Self {
        Self {
            enabled,
            topology: if topology <= 3 { topology } else { 0 },
            drive: unit_control(drive),
            bias: unit_control(bias),
            warmth: unit_control(warmth),
            wet: unit_control(wet),
        }
    }

    pub fn is_active(self) -> bool {
        self.enabled && self.wet > 0.005
    }
}

pub struct TubeAmpProcessor {
    pub(super) settings: TubeAmpSettings,
    pre_gain: f32,
    bias_shift: f32,
    odd_scale: f32,
    curvature: f32,
    trim: f32,
    voicing: AnalogVoicing,
}

impl TubeAmpProcessor {
    pub fn new(settings: TubeAmpSettings, sample_rate: u32) -> Self {
        let rate = f64::from(sample_rate.max(8_000));
        let (even, odd, warmth_db, corner): (f32, f32, f32, f64) = match settings.topology {
            1 => (0.16, 0.20, 1.3, 12_800.0), // EL34 pentode
            2 => (0.09, 0.24, 0.9, 16_500.0), // KT88 push-pull
            3 => (0.30, 0.15, 1.5, 11_200.0), // 12AX7 preamp
            _ => (0.26, 0.08, 1.8, 14_500.0), // 300B triode
        };
        let drive = settings.drive;
        let warmth = Biquad::design(
            FilterKind::LowShelf,
            rate,
            115.0,
            f64::from(warmth_db * (0.35 + settings.warmth * 1.35)),
            0.68,
        );
        let silk = Biquad::design(
            FilterKind::HighShelf,
            rate,
            corner.min(rate * 0.44),
            -0.6 - f64::from(settings.warmth) * 2.8,
            0.65,
        );
        Self {
            settings,
            pre_gain: 1.0 + drive * 2.8,
            bias_shift: settings.bias * even * (0.45 + drive * 0.95),
            odd_scale: 1.0 + odd * (0.6 + drive * 1.4),
            curvature: even * 0.22 * drive,
            trim: 1.0 / (1.0 + drive * 0.72),
            voicing: AnalogVoicing::new(rate, [warmth, silk]),
        }
    }

    #[inline]
    fn shape(&self, x: f32) -> f32 {
        let driven = x * self.pre_gain + self.bias_shift;
        let core = if driven >= 0.0 {
            f64::from(driven * self.odd_scale).tanh() as f32
        } else {
            let neg = driven * (0.86 + 0.14 * self.odd_scale);
            neg / (1.0 + 0.58 * neg.abs())
        };
        core + self.curvature * (core * core)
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
                *sample = self
                    .voicing
                    .process(ch, input, shaped, self.trim, self.settings.wet);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tube_topologies_match_kotlin_stereo_reference() {
        // AudiophileDspProcessors.kt at 48 kHz with default controls.
        let expected = [
            [
                0.73549473,
                -0.37772626,
                -0.64625394,
                0.029153913,
                -0.014924248,
                0.056850474,
                0.5133728,
                -0.28602076,
            ],
            [
                0.73316574,
                -0.38623202,
                -0.6494404,
                0.013909083,
                -0.022798857,
                0.036426984,
                0.51100606,
                -0.29506004,
            ],
            [
                0.7470089,
                -0.40173253,
                -0.67487204,
                0.0047859796,
                -0.049320027,
                0.032663226,
                0.5467075,
                -0.3170241,
            ],
            [
                0.73052675,
                -0.3693381,
                -0.6331883,
                0.038793076,
                0.011484468,
                0.058396716,
                0.5068848,
                -0.2743249,
            ],
        ];
        for topology in [0, 1, 2, 3, 255] {
            let cfg = TubeAmpSettings::new(true, topology, 0.35, 0.4, 0.45, 0.7);
            let mut amp = TubeAmpProcessor::new(cfg, 48_000);
            let mut x = [0.8, -0.4, -0.9, 0.01, 0.0, 0.0, 0.4, -0.3];
            amp.process_interleaved(&mut x[..4]);
            amp.process_interleaved(&mut x[4..]);
            let reference = expected.get(topology as usize).unwrap_or(&expected[0]);
            for (a, b) in x.iter().zip(reference) {
                assert!((a - b).abs() < 1e-6);
            }
        }
    }

    #[test]
    fn tube_dc_blocker_removes_bias() {
        let mut amp =
            TubeAmpProcessor::new(TubeAmpSettings::new(true, 3, 1.0, 1.0, 1.0, 1.0), 8_000);
        let mut x = [0.0; 4096];
        amp.process_interleaved(&mut x);
        assert!(x[0] > 0.1);
        assert!(x[4095].abs() < 1e-6);
    }
}
