//! Biquad filters using the public-domain "RBJ Audio EQ Cookbook" formulas.
//! Math is done in f64 for accuracy; audio samples stay f32.

use crate::api::FilterKind;
use std::f64::consts::PI;

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Biquad {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
}

impl Biquad {
    /// Design a filter. Returns None for impossible settings
    /// (frequency at or above Nyquist, non-positive Q, non-finite input).
    pub fn design(kind: FilterKind, fs: f64, f0: f64, gain_db: f64, q: f64) -> Option<Self> {
        if !(fs.is_finite() && f0.is_finite() && gain_db.is_finite() && q.is_finite()) {
            return None;
        }
        if f0 <= 0.0 || f0 >= fs * 0.5 || q <= 0.0 {
            return None;
        }
        let w0 = 2.0 * PI * f0 / fs;
        let (sin, cos) = w0.sin_cos();
        let alpha = sin / (2.0 * q);
        let a = 10f64.powf(gain_db / 40.0);
        let sqa2alpha = 2.0 * a.sqrt() * alpha;

        let (b0, b1, b2, a0, a1, a2) = match kind {
            FilterKind::Peaking => (
                1.0 + alpha * a,
                -2.0 * cos,
                1.0 - alpha * a,
                1.0 + alpha / a,
                -2.0 * cos,
                1.0 - alpha / a,
            ),
            FilterKind::LowShelf => (
                a * ((a + 1.0) - (a - 1.0) * cos + sqa2alpha),
                2.0 * a * ((a - 1.0) - (a + 1.0) * cos),
                a * ((a + 1.0) - (a - 1.0) * cos - sqa2alpha),
                (a + 1.0) + (a - 1.0) * cos + sqa2alpha,
                -2.0 * ((a - 1.0) + (a + 1.0) * cos),
                (a + 1.0) + (a - 1.0) * cos - sqa2alpha,
            ),
            FilterKind::HighShelf => (
                a * ((a + 1.0) + (a - 1.0) * cos + sqa2alpha),
                -2.0 * a * ((a - 1.0) + (a + 1.0) * cos),
                a * ((a + 1.0) + (a - 1.0) * cos - sqa2alpha),
                (a + 1.0) - (a - 1.0) * cos + sqa2alpha,
                2.0 * ((a - 1.0) - (a + 1.0) * cos),
                (a + 1.0) - (a - 1.0) * cos - sqa2alpha,
            ),
            FilterKind::LowPass => (
                (1.0 - cos) / 2.0,
                1.0 - cos,
                (1.0 - cos) / 2.0,
                1.0 + alpha,
                -2.0 * cos,
                1.0 - alpha,
            ),
            FilterKind::HighPass => (
                (1.0 + cos) / 2.0,
                -(1.0 + cos),
                (1.0 + cos) / 2.0,
                1.0 + alpha,
                -2.0 * cos,
                1.0 - alpha,
            ),
            FilterKind::Notch => (1.0, -2.0 * cos, 1.0, 1.0 + alpha, -2.0 * cos, 1.0 - alpha),
            FilterKind::BandPass => (alpha, 0.0, -alpha, 1.0 + alpha, -2.0 * cos, 1.0 - alpha),
        };

        Some(Biquad {
            b0: b0 / a0,
            b1: b1 / a0,
            b2: b2 / a0,
            a1: a1 / a0,
            a2: a2 / a0,
        })
    }

    /// Magnitude response in dB at `freq` for sample rate `fs`.
    pub fn response_db(&self, fs: f64, freq: f64) -> f64 {
        let w = 2.0 * PI * freq / fs;
        let (s1, c1) = w.sin_cos();
        let (s2, c2) = (2.0 * w).sin_cos();
        // numerator and denominator at e^{-jw}
        let nr = self.b0 + self.b1 * c1 + self.b2 * c2;
        let ni = -(self.b1 * s1 + self.b2 * s2);
        let dr = 1.0 + self.a1 * c1 + self.a2 * c2;
        let di = -(self.a1 * s1 + self.a2 * s2);
        let num = nr * nr + ni * ni;
        let den = dr * dr + di * di;
        10.0 * (num / den).max(1e-300).log10()
    }
}

/// Per-channel filter memory (transposed direct form II).
#[derive(Debug, Clone, Copy, Default)]
pub struct BiquadState {
    z1: f64,
    z2: f64,
}

impl BiquadState {
    #[inline]
    pub fn process(&mut self, f: &Biquad, x: f32) -> f32 {
        let x = x as f64;
        let y = f.b0 * x + self.z1;
        self.z1 = f.b1 * x - f.a1 * y + self.z2;
        self.z2 = f.b2 * x - f.a2 * y;
        y as f32
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const FS: f64 = 48_000.0;

    fn db_at(kind: FilterKind, f0: f64, gain: f64, q: f64, probe: f64) -> f64 {
        Biquad::design(kind, FS, f0, gain, q)
            .unwrap()
            .response_db(FS, probe)
    }

    #[test]
    fn peaking_hits_requested_gain_at_center() {
        for gain in [-12.0, -3.0, 3.0, 9.0] {
            let got = db_at(FilterKind::Peaking, 1000.0, gain, 1.41, 1000.0);
            assert!((got - gain).abs() < 0.01, "gain {gain} got {got}");
        }
    }

    #[test]
    fn peaking_far_from_center_is_flat() {
        assert!(db_at(FilterKind::Peaking, 1000.0, 6.0, 4.0, 20.0).abs() < 0.2);
        assert!(db_at(FilterKind::Peaking, 1000.0, 6.0, 4.0, 20_000.0).abs() < 0.5);
    }

    #[test]
    fn zero_gain_peaking_is_flat() {
        assert!(db_at(FilterKind::Peaking, 500.0, 0.0, 1.0, 500.0).abs() < 1e-9);
    }

    #[test]
    fn low_shelf_boosts_lows_only() {
        assert!((db_at(FilterKind::LowShelf, 200.0, 6.0, 0.707, 20.0) - 6.0).abs() < 0.1);
        assert!(db_at(FilterKind::LowShelf, 200.0, 6.0, 0.707, 10_000.0).abs() < 0.1);
    }

    #[test]
    fn high_shelf_boosts_highs_only() {
        assert!((db_at(FilterKind::HighShelf, 8000.0, -5.0, 0.707, 20_000.0) + 5.0).abs() < 0.3);
        assert!(db_at(FilterKind::HighShelf, 8000.0, -5.0, 0.707, 100.0).abs() < 0.1);
    }

    #[test]
    fn lowpass_and_highpass_are_minus_3db_at_cutoff() {
        let q = std::f64::consts::FRAC_1_SQRT_2;
        assert!((db_at(FilterKind::LowPass, 1000.0, 0.0, q, 1000.0) + 3.01).abs() < 0.05);
        assert!((db_at(FilterKind::HighPass, 1000.0, 0.0, q, 1000.0) + 3.01).abs() < 0.05);
    }

    #[test]
    fn notch_is_deep_at_center() {
        assert!(db_at(FilterKind::Notch, 1000.0, 0.0, 5.0, 1000.0) < -60.0);
    }

    #[test]
    fn bandpass_peaks_at_zero_db() {
        assert!(db_at(FilterKind::BandPass, 1000.0, 0.0, 2.0, 1000.0).abs() < 0.01);
    }

    #[test]
    fn impossible_settings_are_rejected() {
        assert!(Biquad::design(FilterKind::Peaking, FS, 24_000.0, 3.0, 1.0).is_none());
        assert!(Biquad::design(FilterKind::Peaking, FS, 30_000.0, 3.0, 1.0).is_none());
        assert!(Biquad::design(FilterKind::Peaking, FS, 1000.0, 3.0, 0.0).is_none());
        assert!(Biquad::design(FilterKind::Peaking, FS, f64::NAN, 3.0, 1.0).is_none());
        assert!(Biquad::design(FilterKind::Peaking, FS, -5.0, 3.0, 1.0).is_none());
    }

    #[test]
    fn filtering_a_sine_matches_the_response() {
        let f = Biquad::design(FilterKind::Peaking, FS, 1000.0, 6.0, 1.0).unwrap();
        let mut st = BiquadState::default();
        let mut peak = 0.0f32;
        for n in 0..48_000 {
            let x = (2.0 * PI * 1000.0 * n as f64 / FS).sin() as f32 * 0.25;
            let y = st.process(&f, x);
            if n > 24_000 {
                peak = peak.max(y.abs());
            }
        }
        let gain_db = 20.0 * (peak / 0.25).log10();
        assert!((gain_db - 6.0).abs() < 0.05, "measured {gain_db}");
    }
}
