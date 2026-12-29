//! Pure numerical EQ optimization & conversion math (clean-room, std-only).
//!
//! Includes:
//! - Public-domain RBJ Audio EQ Cookbook biquad design & magnitude evaluation (`f64`).
//! - ISO 10-band Graphic EQ <-> Parametric EQ conversion with constant-Q (`1.414`)
//!   basis solving and clipping-safe negative preamp calculation.
//! - Target-curve Auto-EQ / Earmagination PEQ solver using 128-point log-frequency
//!   interpolation, fractional-octave smoothing, greedy peak/dip placement, and
//!   coordinate-descent refinement.
//! - Speaker / room measurement curve smoothing with variable high-frequency
//!   damping and room-mode cut prioritization.

use std::f64::consts::PI;

/// Default sample rate used when evaluating biquad responses in solver helpers.
pub const DEFAULT_SAMPLE_RATE_HZ: f64 = 48_000.0;

/// Standard ISO 10-band octave center frequencies (Hz).
pub const ISO_10_BANDS_HZ: [f32; 10] = [
    31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0,
];

/// ISO constant-Q value for 1-octave band spacing: `sqrt(2) / (2 - 1) = sqrt(2)`.
pub const ISO_10_BAND_Q: f32 = std::f32::consts::SQRT_2;

/// Number of log-spaced frequency points used by the Auto-EQ target fitter.
const FIT_GRID_POINTS: usize = 128;
const FIT_MIN_FREQ_HZ: f64 = 20.0;
const FIT_MAX_FREQ_HZ: f64 = 20_000.0;

/// Filter shape supported by the self-contained RBJ solver.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SolverFilterKind {
    Peaking,
    LowShelf,
    HighShelf,
}

/// Parametric EQ band produced or consumed by the solver.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct SolverBand {
    pub kind: SolverFilterKind,
    pub freq_hz: f32,
    pub gain_db: f32,
    pub q: f32,
}

/// Single frequency-response point (Hz, dB).
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct FreqPoint {
    pub freq_hz: f64,
    pub db: f64,
}

/// Result of a GEQ->PEQ conversion or target-curve PEQ fit.
#[derive(Debug, Clone, PartialEq)]
pub struct SolvedPeq {
    pub bands: Vec<SolverBand>,
    pub preamp_db: f32,
    pub rmse_db: f32,
}

/// Configuration for [`fit_peq_to_target`].
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct FitConfig {
    pub max_bands: usize,
    pub max_boost_db: f32,
    pub max_cut_db: f32,
    pub min_q: f32,
    pub max_q: f32,
    pub smoothing_octaves: f32,
}

impl Default for FitConfig {
    fn default() -> Self {
        Self {
            max_bands: 10,
            max_boost_db: 9.0,
            max_cut_db: 12.0,
            min_q: 0.5,
            max_q: 6.0,
            smoothing_octaves: 1.0 / 6.0,
        }
    }
}

impl FitConfig {
    fn sanitized(self) -> Self {
        let min_q = finite_or(self.min_q, 0.5).clamp(0.1, 20.0);
        let max_q = finite_or(self.max_q, 6.0).clamp(min_q, 30.0);
        Self {
            max_bands: self.max_bands.min(64),
            max_boost_db: finite_or(self.max_boost_db, 9.0).clamp(0.0, 24.0),
            max_cut_db: finite_or(self.max_cut_db, 12.0).clamp(0.0, 24.0),
            min_q,
            max_q,
            smoothing_octaves: finite_or(self.smoothing_octaves, 1.0 / 6.0).clamp(0.0, 2.0),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq)]
struct SolverBiquad {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
}

impl SolverBiquad {
    /// RBJ Audio EQ Cookbook filter design in `f64`.
    fn design(kind: SolverFilterKind, fs: f64, f0: f64, gain_db: f64, q: f64) -> Option<Self> {
        if !(fs.is_finite() && f0.is_finite() && gain_db.is_finite() && q.is_finite()) {
            return None;
        }
        if fs <= 0.0 || f0 <= 0.0 || f0 >= fs * 0.5 || q <= 0.0 {
            return None;
        }
        let w0 = 2.0 * PI * f0 / fs;
        let (sin, cos) = w0.sin_cos();
        let alpha = sin / (2.0 * q);
        let a = 10f64.powf(gain_db / 40.0);
        let sqa2alpha = 2.0 * a.sqrt() * alpha;

        let (b0, b1, b2, a0, a1, a2) = match kind {
            SolverFilterKind::Peaking => (
                1.0 + alpha * a,
                -2.0 * cos,
                1.0 - alpha * a,
                1.0 + alpha / a,
                -2.0 * cos,
                1.0 - alpha / a,
            ),
            SolverFilterKind::LowShelf => (
                a * ((a + 1.0) - (a - 1.0) * cos + sqa2alpha),
                2.0 * a * ((a - 1.0) - (a + 1.0) * cos),
                a * ((a + 1.0) - (a - 1.0) * cos - sqa2alpha),
                (a + 1.0) + (a - 1.0) * cos + sqa2alpha,
                -2.0 * ((a - 1.0) + (a + 1.0) * cos),
                (a + 1.0) + (a - 1.0) * cos - sqa2alpha,
            ),
            SolverFilterKind::HighShelf => (
                a * ((a + 1.0) + (a - 1.0) * cos + sqa2alpha),
                -2.0 * a * ((a - 1.0) + (a + 1.0) * cos),
                a * ((a + 1.0) + (a - 1.0) * cos - sqa2alpha),
                (a + 1.0) - (a - 1.0) * cos + sqa2alpha,
                2.0 * ((a - 1.0) - (a + 1.0) * cos),
                (a + 1.0) - (a - 1.0) * cos - sqa2alpha,
            ),
        };

        if !a0.is_finite() || a0.abs() < 1e-30 {
            return None;
        }
        Some(Self {
            b0: b0 / a0,
            b1: b1 / a0,
            b2: b2 / a0,
            a1: a1 / a0,
            a2: a2 / a0,
        })
    }

    /// Magnitude response in dB at `freq` Hz for sample rate `fs`.
    fn response_db(&self, fs: f64, freq: f64) -> f64 {
        let w = 2.0 * PI * freq / fs;
        let (s1, c1) = w.sin_cos();
        let (s2, c2) = (2.0 * w).sin_cos();
        let nr = self.b0 + self.b1 * c1 + self.b2 * c2;
        let ni = -(self.b1 * s1 + self.b2 * s2);
        let dr = 1.0 + self.a1 * c1 + self.a2 * c2;
        let di = -(self.a1 * s1 + self.a2 * s2);
        let num = nr * nr + ni * ni;
        let den = dr * dr + di * di;
        10.0 * (num / den.max(1e-300)).max(1e-300).log10()
    }
}

#[inline]
fn finite_or(v: f32, fallback: f32) -> f32 {
    if v.is_finite() {
        v
    } else {
        fallback
    }
}

#[inline]
fn finite_or_f64(v: f64, fallback: f64) -> f64 {
    if v.is_finite() {
        v
    } else {
        fallback
    }
}

/// ISO constant-Q formula: `Q = sqrt(2^(1/N)) / (2^(1/N) - 1)`.
pub fn constant_q_for_bands_per_octave(bands_per_octave: f64) -> f32 {
    let n = finite_or_f64(bands_per_octave, 1.0).clamp(0.5, 6.0);
    let r = 2.0f64.powf(1.0 / n);
    (r.sqrt() / (r - 1.0)).clamp(0.5, 12.0) as f32
}

/// Estimates constant-Q from a slice of graphic EQ center frequencies (Hz).
pub fn estimate_default_q(freqs_hz: &[f32]) -> f32 {
    let mut sorted: Vec<f32> = freqs_hz
        .iter()
        .copied()
        .filter(|f| f.is_finite() && *f > 0.0)
        .collect();
    if sorted.len() < 2 {
        return ISO_10_BAND_Q;
    }
    sorted.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
    let mut sum_oct = 0.0f64;
    let mut count = 0usize;
    for pair in sorted.windows(2) {
        if pair[1] > pair[0] {
            sum_oct += (pair[1] as f64 / pair[0] as f64).log2();
            count += 1;
        }
    }
    if count == 0 || sum_oct <= 0.0 {
        return ISO_10_BAND_Q;
    }
    constant_q_for_bands_per_octave(count as f64 / sum_oct)
}

/// Combined magnitude response (dB) of `bands` plus `preamp_db` at `freq_hz`.
pub fn combined_response_db(
    bands: &[SolverBand],
    preamp_db: f32,
    sample_rate_hz: f64,
    freq_hz: f64,
) -> f64 {
    let fs = finite_or_f64(sample_rate_hz, DEFAULT_SAMPLE_RATE_HZ).max(8_000.0);
    if !freq_hz.is_finite() || freq_hz <= 0.0 || freq_hz >= fs * 0.5 {
        return finite_or(preamp_db, 0.0) as f64;
    }
    let mut total = finite_or(preamp_db, 0.0) as f64;
    for b in bands {
        if let Some(bq) =
            SolverBiquad::design(b.kind, fs, b.freq_hz as f64, b.gain_db as f64, b.q as f64)
        {
            total += bq.response_db(fs, freq_hz);
        }
    }
    total
}

/// Computes a clipping-safe negative preamp (`<= 0.0 dB`) that keeps the combined
/// magnitude response of `bands` at or below `0.0 dB` across 20 Hz .. Nyquist.
pub fn recommended_preamp_db(bands: &[SolverBand], sample_rate_hz: f64) -> f32 {
    if bands.is_empty() {
        return 0.0;
    }
    let fs = finite_or_f64(sample_rate_hz, DEFAULT_SAMPLE_RATE_HZ).max(8_000.0);
    let filters: Vec<SolverBiquad> = bands
        .iter()
        .filter_map(|b| {
            SolverBiquad::design(b.kind, fs, b.freq_hz as f64, b.gain_db as f64, b.q as f64)
        })
        .collect();
    if filters.is_empty() {
        return 0.0;
    }
    let top = (fs * 0.49).min(20_000.0);
    let mut peak = 0.0f64;
    const STEPS: usize = 400;
    for i in 0..=STEPS {
        let t = i as f64 / STEPS as f64;
        let f = FIT_MIN_FREQ_HZ * (top / FIT_MIN_FREQ_HZ).powf(t);
        let sum: f64 = filters.iter().map(|bq| bq.response_db(fs, f)).sum();
        if sum.is_finite() && sum > peak {
            peak = sum;
        }
    }
    if peak <= 0.0 {
        return 0.0;
    }
    // Round downward (more negative) to 0.1 dB to strictly guarantee max combined gain <= 0 dB.
    let floored = ((-peak) * 10.0).floor() / 10.0;
    floored.min(0.0) as f32
}

/// Converts ISO 10-band Graphic EQ gains (dB) into constant-Q (`1.414`) peaking
/// parametric bands, skipping flat/non-finite bands and computing a safe preamp.
pub fn geq_to_peq(gains_db: &[f32; 10]) -> SolvedPeq {
    let mut bands = Vec::with_capacity(10);
    for (&freq_hz, &raw_gain) in ISO_10_BANDS_HZ.iter().zip(gains_db.iter()) {
        if !raw_gain.is_finite() {
            continue;
        }
        let gain_db = raw_gain.clamp(-12.0, 12.0);
        if gain_db.abs() < 0.05 {
            continue;
        }
        bands.push(SolverBand {
            kind: SolverFilterKind::Peaking,
            freq_hz,
            gain_db,
            q: ISO_10_BAND_Q,
        });
    }
    let preamp_db = recommended_preamp_db(&bands, DEFAULT_SAMPLE_RATE_HZ);
    SolvedPeq {
        bands,
        preamp_db,
        rmse_db: 0.0,
    }
}

/// Evaluates the combined biquad magnitude response of `bands` (plus `preamp_db`)
/// at the 10 ISO centers and solves best-fit constant-Q GEQ gains clamped to `[-12.0, 12.0]`.
pub fn peq_to_geq(bands: &[SolverBand], preamp_db: f32) -> [f32; 10] {
    let pre = finite_or(preamp_db, 0.0);
    let mut target = [0.0f64; 10];
    for (i, &freq_hz) in ISO_10_BANDS_HZ.iter().enumerate() {
        let resp = combined_response_db(bands, pre, DEFAULT_SAMPLE_RATE_HZ, freq_hz as f64);
        target[i] = finite_or_f64(resp, 0.0);
    }

    // Build interaction matrix A[i][j] = response of unit-gain (1 dB) ISO band j at center i.
    // Because RBJ peaking response in dB is nearly linear in gain_db over [-12, 12],
    // solving (A + lambda*I) * g = target gives a tight fit that accounts for band overlap.
    let mut a = [[0.0f64; 10]; 10];
    for j in 0..10 {
        if let Some(unit) = SolverBiquad::design(
            SolverFilterKind::Peaking,
            DEFAULT_SAMPLE_RATE_HZ,
            ISO_10_BANDS_HZ[j] as f64,
            1.0,
            ISO_10_BAND_Q as f64,
        ) {
            for i in 0..10 {
                a[i][j] = unit.response_db(DEFAULT_SAMPLE_RATE_HZ, ISO_10_BANDS_HZ[i] as f64);
            }
        } else {
            a[j][j] = 1.0;
        }
        a[j][j] += 1e-4;
    }

    let mut gains = solve_linear_10x10(&a, &target).unwrap_or(target);
    for g in &mut gains {
        *g = finite_or_f64(*g, 0.0).clamp(-12.0, 12.0);
    }

    // Short coordinate-descent polish using the exact nonlinear biquad response
    // at the 10 ISO centers (especially helpful when any band hits the ±12 dB clamp).
    let eval_at_centers = |gs: &[f64; 10]| -> [f64; 10] {
        let mut resp = [0.0f64; 10];
        for j in 0..10 {
            if gs[j].abs() < 1e-6 {
                continue;
            }
            if let Some(bq) = SolverBiquad::design(
                SolverFilterKind::Peaking,
                DEFAULT_SAMPLE_RATE_HZ,
                ISO_10_BANDS_HZ[j] as f64,
                gs[j],
                ISO_10_BAND_Q as f64,
            ) {
                for i in 0..10 {
                    resp[i] += bq.response_db(DEFAULT_SAMPLE_RATE_HZ, ISO_10_BANDS_HZ[i] as f64);
                }
            }
        }
        resp
    };

    for _ in 0..2 {
        let mut cur_resp = eval_at_centers(&gains);
        for j in 0..10 {
            let err = target[j] - cur_resp[j];
            if err.abs() < 1e-3 {
                continue;
            }
            let new_g = (gains[j] + err).clamp(-12.0, 12.0);
            if (new_g - gains[j]).abs() < 1e-4 {
                continue;
            }
            gains[j] = new_g;
            cur_resp = eval_at_centers(&gains);
        }
    }

    let mut out = [0.0f32; 10];
    for i in 0..10 {
        let rounded = (gains[i] * 100.0).round() / 100.0;
        out[i] = rounded.clamp(-12.0, 12.0) as f32;
    }
    out
}

/// Gaussian elimination with partial pivoting for a 10x10 linear system `A x = b`.
fn solve_linear_10x10(a: &[[f64; 10]; 10], b: &[f64; 10]) -> Option<[f64; 10]> {
    let mut m = [[0.0f64; 11]; 10];
    for i in 0..10 {
        for j in 0..10 {
            m[i][j] = a[i][j];
        }
        m[i][10] = b[i];
    }

    for col in 0..10 {
        let mut pivot_row = col;
        let mut pivot_val = m[col][col].abs();
        for (row, row_vals) in m.iter().enumerate().skip(col + 1) {
            let v = row_vals[col].abs();
            if v > pivot_val {
                pivot_val = v;
                pivot_row = row;
            }
        }
        if !pivot_val.is_finite() || pivot_val < 1e-12 {
            return None;
        }
        if pivot_row != col {
            m.swap(col, pivot_row);
        }
        let diag = m[col][col];
        for row in (col + 1)..10 {
            let factor = m[row][col] / diag;
            for k in col..=10 {
                m[row][k] -= factor * m[col][k];
            }
        }
    }

    let mut x = [0.0f64; 10];
    for i in (0..10).rev() {
        let mut sum = m[i][10];
        for j in (i + 1)..10 {
            sum -= m[i][j] * x[j];
        }
        let val = sum / m[i][i];
        if !val.is_finite() {
            return None;
        }
        x[i] = val;
    }
    Some(x)
}

/// Cleans raw `(freq_hz, db)` points: drops non-finite / non-positive frequencies,
/// sorts ascending, and averages duplicate frequencies.
fn sanitize_curve(points: &[(f64, f64)]) -> Vec<FreqPoint> {
    let mut clean: Vec<FreqPoint> = points
        .iter()
        .filter(|(f, d)| f.is_finite() && d.is_finite() && *f > 0.0)
        .map(|(f, d)| FreqPoint {
            freq_hz: *f,
            db: *d,
        })
        .collect();
    if clean.is_empty() {
        return clean;
    }
    clean.sort_by(|a, b| {
        a.freq_hz
            .partial_cmp(&b.freq_hz)
            .unwrap_or(std::cmp::Ordering::Equal)
    });

    let mut merged: Vec<FreqPoint> = Vec::with_capacity(clean.len());
    let mut i = 0;
    while i < clean.len() {
        let f = clean[i].freq_hz;
        let mut sum = clean[i].db;
        let mut count = 1usize;
        i += 1;
        while i < clean.len() && (clean[i].freq_hz - f).abs() <= f * 1e-6 {
            sum += clean[i].db;
            count += 1;
            i += 1;
        }
        merged.push(FreqPoint {
            freq_hz: f,
            db: sum / count as f64,
        });
    }
    merged
}

/// Logarithmic-frequency linear interpolation of dB values.
fn interpolate_log_db(points: &[FreqPoint], freq_hz: f64) -> f64 {
    if points.is_empty() || !freq_hz.is_finite() || freq_hz <= 0.0 {
        return 0.0;
    }
    if freq_hz <= points[0].freq_hz {
        return points[0].db;
    }
    let last = points[points.len() - 1];
    if freq_hz >= last.freq_hz {
        return last.db;
    }
    let mut lo = 0usize;
    let mut hi = points.len() - 1;
    while lo + 1 < hi {
        let mid = (lo + hi) / 2;
        if points[mid].freq_hz <= freq_hz {
            lo = mid;
        } else {
            hi = mid;
        }
    }
    let a = points[lo];
    let b = points[hi];
    let denom = b.freq_hz.ln() - a.freq_hz.ln();
    if denom.abs() < 1e-12 {
        return a.db;
    }
    let t = (freq_hz.ln() - a.freq_hz.ln()) / denom;
    a.db + (b.db - a.db) * t
}

/// Builds a 128-point log-spaced frequency grid from 20 Hz to 20 kHz.
fn make_log_grid() -> [f64; FIT_GRID_POINTS] {
    let lo = FIT_MIN_FREQ_HZ.ln();
    let hi = FIT_MAX_FREQ_HZ.ln();
    let mut grid = [0.0f64; FIT_GRID_POINTS];
    for (i, slot) in grid.iter_mut().enumerate() {
        let t = i as f64 / (FIT_GRID_POINTS - 1) as f64;
        *slot = (lo + (hi - lo) * t).exp();
    }
    grid
}

/// Gaussian fractional-octave smoothing on a log-spaced frequency grid.
fn smooth_grid_octave(freqs: &[f64], values: &[f64], octaves: f64) -> Vec<f64> {
    let n = freqs.len();
    if n == 0 || octaves <= 0.001 || !octaves.is_finite() {
        return values.to_vec();
    }
    let log2_f: Vec<f64> = freqs.iter().map(|f| f.log2()).collect();
    let base_sigma = octaves * 0.5;
    let mut out = vec![0.0f64; n];
    for i in 0..n {
        let center = log2_f[i];
        let mut w_sum = 0.0f64;
        let mut v_sum = 0.0f64;
        for j in 0..n {
            let d = (log2_f[j] - center) / base_sigma;
            if d.abs() > 3.5 {
                continue;
            }
            let w = (-0.5 * d * d).exp();
            w_sum += w;
            v_sum += w * values[j];
        }
        out[i] = if w_sum > 0.0 {
            v_sum / w_sum
        } else {
            values[i]
        };
    }
    out
}

/// Per-frequency perceptual weight emphasizing midrange accuracy and taming extremes.
fn perceptual_weight(freq_hz: f64) -> f64 {
    if freq_hz < 35.0 {
        0.5
    } else if freq_hz > 12_000.0 {
        0.45
    } else if (200.0..=6_000.0).contains(&freq_hz) {
        1.15
    } else {
        1.0
    }
}

/// Bass/treble-safe boost limiting factor for Auto-EQ error curves.
fn safe_boost_limit(freq_hz: f64, max_boost_db: f64) -> f64 {
    if freq_hz < 35.0 {
        max_boost_db.min(4.0)
    } else if freq_hz > 10_000.0 {
        max_boost_db.min(4.5)
    } else {
        max_boost_db
    }
}

fn weighted_rmse(err: &[f64], weights: &[f64]) -> f64 {
    let mut num = 0.0f64;
    let mut den = 0.0f64;
    for (&e, &w) in err.iter().zip(weights.iter()) {
        num += w * e * e;
        den += w;
    }
    if den <= 0.0 {
        0.0
    } else {
        (num / den).sqrt()
    }
}

fn band_loss(
    residual: &[f64],
    freqs: &[f64],
    weights: &[f64],
    kind: SolverFilterKind,
    fc: f64,
    gain: f64,
    q: f64,
) -> f64 {
    let Some(bq) = SolverBiquad::design(kind, DEFAULT_SAMPLE_RATE_HZ, fc, gain, q) else {
        return f64::INFINITY;
    };
    let mut loss = 0.0f64;
    for i in 0..freqs.len() {
        let diff = residual[i] - bq.response_db(DEFAULT_SAMPLE_RATE_HZ, freqs[i]);
        loss += weights[i] * diff * diff;
    }
    loss
}

#[derive(Clone, Copy)]
struct BandBounds {
    max_boost: f64,
    max_cut: f64,
    min_q: f64,
    max_q: f64,
}

/// Refines a single band's `(freq_hz, gain_db, q)` via coordinate descent against `residual`.
fn refine_band_cd(
    residual: &[f64],
    freqs: &[f64],
    weights: &[f64],
    kind: SolverFilterKind,
    initial: (f64, f64, f64),
    bounds: BandBounds,
) -> (f64, f64, f64, f64) {
    let (mut fc, mut gain, mut q) = initial;
    let mut best_loss = band_loss(residual, freqs, weights, kind, fc, gain, q);
    let mut freq_step = 0.16f64; // fractional octaves
    let mut gain_step = 1.0f64; // dB
    let mut q_step = 0.35f64; // log factor

    for _ in 0..4 {
        // Frequency sweep
        for &dir in &[-1.0f64, 1.0f64] {
            let cand_fc = (fc * 2.0f64.powf(dir * freq_step)).clamp(FIT_MIN_FREQ_HZ, 18_000.0);
            let max_b = safe_boost_limit(cand_fc, bounds.max_boost);
            let cand_g = gain.clamp(-bounds.max_cut, max_b);
            let loss = band_loss(residual, freqs, weights, kind, cand_fc, cand_g, q);
            if loss < best_loss {
                best_loss = loss;
                fc = cand_fc;
                gain = cand_g;
            }
        }
        // Gain sweep
        let max_b = safe_boost_limit(fc, bounds.max_boost);
        for &dir in &[-1.0f64, 1.0f64] {
            let cand_g = (gain + dir * gain_step).clamp(-bounds.max_cut, max_b);
            let loss = band_loss(residual, freqs, weights, kind, fc, cand_g, q);
            if loss < best_loss {
                best_loss = loss;
                gain = cand_g;
            }
        }
        // Q sweep (multiplicative in log-Q space)
        for &dir in &[-1.0f64, 1.0f64] {
            let cand_q = (q * (dir * q_step).exp()).clamp(bounds.min_q, bounds.max_q);
            let loss = band_loss(residual, freqs, weights, kind, fc, gain, cand_q);
            if loss < best_loss {
                best_loss = loss;
                q = cand_q;
            }
        }
        freq_step *= 0.5;
        gain_step *= 0.5;
        q_step *= 0.5;
    }

    (fc, gain, q, best_loss)
}

/// Fits parametric EQ bands to compensate `measured` toward `target`.
///
/// Pipeline:
/// 1. Sanitizes and log-interpolates both curves onto a 128-point log grid (20 Hz–20 kHz).
/// 2. Applies fractional-octave smoothing (`config.smoothing_octaves`).
/// 3. Centers out weighted mean DC offset and applies bass/treble-safe boost limits.
/// 4. Greedily places peaking filters with coordinate-descent refinement, followed by
///    multi-band coordinate-descent polish.
/// 5. Computes clipping-safe `preamp_db` and residual `rmse_db`.
pub fn fit_peq_to_target(
    measured: &[(f64, f64)],
    target: &[(f64, f64)],
    config: FitConfig,
) -> SolvedPeq {
    let cfg = config.sanitized();
    let meas_clean = sanitize_curve(measured);
    let targ_clean = sanitize_curve(target);
    if meas_clean.is_empty() || targ_clean.is_empty() || cfg.max_bands == 0 {
        return SolvedPeq {
            bands: Vec::new(),
            preamp_db: 0.0,
            rmse_db: 0.0,
        };
    }

    let freqs = make_log_grid();
    let weights: Vec<f64> = freqs.iter().map(|&f| perceptual_weight(f)).collect();

    let meas_grid: Vec<f64> = freqs
        .iter()
        .map(|&f| interpolate_log_db(&meas_clean, f))
        .collect();
    let targ_grid: Vec<f64> = freqs
        .iter()
        .map(|&f| interpolate_log_db(&targ_clean, f))
        .collect();

    let smooth_oct = cfg.smoothing_octaves as f64;
    let meas_smooth = smooth_grid_octave(&freqs, &meas_grid, smooth_oct);
    let targ_smooth = smooth_grid_octave(&freqs, &targ_grid, smooth_oct);

    let raw_error: Vec<f64> = targ_smooth
        .iter()
        .zip(meas_smooth.iter())
        .map(|(t, m)| t - m)
        .collect();

    // Remove weighted mean offset so we don't spend bands on overall loudness mismatch.
    let w_sum: f64 = weights.iter().sum();
    let mean_err: f64 = raw_error
        .iter()
        .zip(weights.iter())
        .map(|(e, w)| e * w)
        .sum::<f64>()
        / w_sum.max(1e-12);

    let max_boost = cfg.max_boost_db as f64;
    let max_cut = cfg.max_cut_db as f64;
    let min_q = cfg.min_q as f64;
    let max_q = cfg.max_q as f64;

    let target_error: Vec<f64> = raw_error
        .iter()
        .enumerate()
        .map(|(i, &e)| {
            let centered = e - mean_err;
            centered.clamp(-max_cut * 1.5, safe_boost_limit(freqs[i], max_boost) * 1.5)
        })
        .collect();

    let initial_max = target_error.iter().fold(0.0f64, |acc, &v| acc.max(v.abs()));
    if initial_max < 0.15 {
        return SolvedPeq {
            bands: Vec::new(),
            preamp_db: 0.0,
            rmse_db: weighted_rmse(&target_error, &weights) as f32,
        };
    }

    let mut residual = target_error.clone();
    let q_candidates: Vec<f64> = [0.71f64, 1.0, 1.41, 2.0, 3.0, 4.5, 6.0, 8.0]
        .iter()
        .map(|&q| q.clamp(min_q, max_q))
        .collect();
    let mut placed: Vec<(f64, f64, f64)> = Vec::with_capacity(cfg.max_bands);

    // Stage 1: Greedy peak/dip placement + local coordinate-descent refinement.
    for _ in 0..cfg.max_bands {
        let mut best_idx = 0usize;
        let mut best_score = -1.0f64;
        for (i, &r) in residual.iter().enumerate() {
            let score = r.abs() * weights[i];
            if score > best_score {
                best_score = score;
                best_idx = i;
            }
        }
        if residual[best_idx].abs() < 0.15 {
            break;
        }

        let init_fc = freqs[best_idx];
        let local_max_b = safe_boost_limit(init_fc, max_boost);
        let init_gain = residual[best_idx].clamp(-max_cut, local_max_b);
        if init_gain.abs() < 0.1 {
            break;
        }

        let mut best_fc = init_fc;
        let mut best_gain = init_gain;
        let mut best_q = (ISO_10_BAND_Q as f64).clamp(min_q, max_q);
        let mut best_loss = f64::INFINITY;

        for &qc in &q_candidates {
            for &scale in &[0.7, 0.85, 1.0, 1.15] {
                let g = (init_gain * scale).clamp(-max_cut, local_max_b);
                let loss = band_loss(
                    &residual,
                    &freqs,
                    &weights,
                    SolverFilterKind::Peaking,
                    init_fc,
                    g,
                    qc,
                );
                if loss < best_loss {
                    best_loss = loss;
                    best_gain = g;
                    best_q = qc;
                }
            }
        }

        let bounds = BandBounds {
            max_boost,
            max_cut,
            min_q,
            max_q,
        };
        let (rf, rg, rq, refined_loss) = refine_band_cd(
            &residual,
            &freqs,
            &weights,
            SolverFilterKind::Peaking,
            (best_fc, best_gain, best_q),
            bounds,
        );
        let before_loss: f64 = residual
            .iter()
            .zip(weights.iter())
            .map(|(r, w)| w * r * r)
            .sum();
        if refined_loss + 1e-4 >= before_loss {
            break;
        }
        best_fc = rf;
        best_gain = rg;
        best_q = rq;

        if let Some(bq) = SolverBiquad::design(
            SolverFilterKind::Peaking,
            DEFAULT_SAMPLE_RATE_HZ,
            best_fc,
            best_gain,
            best_q,
        ) {
            for i in 0..FIT_GRID_POINTS {
                residual[i] -= bq.response_db(DEFAULT_SAMPLE_RATE_HZ, freqs[i]);
            }
            placed.push((best_fc, best_gain, best_q));
        } else {
            break;
        }
    }

    // Stage 2: Joint coordinate-descent polish across all placed bands.
    if placed.len() >= 2 {
        let bounds = BandBounds {
            max_boost,
            max_cut,
            min_q,
            max_q,
        };
        for _ in 0..3 {
            for band in &mut placed {
                let (old_fc, old_gain, old_q) = *band;
                if let Some(old_bq) = SolverBiquad::design(
                    SolverFilterKind::Peaking,
                    DEFAULT_SAMPLE_RATE_HZ,
                    old_fc,
                    old_gain,
                    old_q,
                ) {
                    for i in 0..FIT_GRID_POINTS {
                        residual[i] += old_bq.response_db(DEFAULT_SAMPLE_RATE_HZ, freqs[i]);
                    }
                }
                let (nf, ng, nq, _) = refine_band_cd(
                    &residual,
                    &freqs,
                    &weights,
                    SolverFilterKind::Peaking,
                    (old_fc, old_gain, old_q),
                    bounds,
                );
                if let Some(new_bq) = SolverBiquad::design(
                    SolverFilterKind::Peaking,
                    DEFAULT_SAMPLE_RATE_HZ,
                    nf,
                    ng,
                    nq,
                ) {
                    for i in 0..FIT_GRID_POINTS {
                        residual[i] -= new_bq.response_db(DEFAULT_SAMPLE_RATE_HZ, freqs[i]);
                    }
                    *band = (nf, ng, nq);
                }
            }
        }
    }

    // Build final rounded, sorted band list.
    let mut bands: Vec<SolverBand> = placed
        .into_iter()
        .filter(|(_, g, _)| g.abs() >= 0.05)
        .map(|(fc, g, q)| SolverBand {
            kind: SolverFilterKind::Peaking,
            freq_hz: fc.round() as f32,
            gain_db: ((g * 10.0).round() / 10.0) as f32,
            q: ((q * 100.0).round() / 100.0) as f32,
        })
        .collect();
    bands.sort_by(|a, b| {
        a.freq_hz
            .partial_cmp(&b.freq_hz)
            .unwrap_or(std::cmp::Ordering::Equal)
    });

    // Recompute residual & RMSE against the exact final rounded bands.
    let mut final_residual = target_error;
    for b in &bands {
        if let Some(bq) = SolverBiquad::design(
            b.kind,
            DEFAULT_SAMPLE_RATE_HZ,
            b.freq_hz as f64,
            b.gain_db as f64,
            b.q as f64,
        ) {
            for i in 0..FIT_GRID_POINTS {
                final_residual[i] -= bq.response_db(DEFAULT_SAMPLE_RATE_HZ, freqs[i]);
            }
        }
    }

    let preamp_db = recommended_preamp_db(&bands, DEFAULT_SAMPLE_RATE_HZ);
    let rmse_db = weighted_rmse(&final_residual, &weights) as f32;

    SolvedPeq {
        bands,
        preamp_db,
        rmse_db: finite_or(rmse_db, 0.0),
    }
}

/// Applies variable fractional-octave smoothing to a speaker/room measurement curve
/// and prioritizes room-mode cuts by limiting positive boosts (especially above 4 kHz).
pub fn smooth_measurement_curve(
    points: &[(f64, f64)],
    octaves: f64,
    max_boost_db: f64,
) -> Vec<(f64, f64)> {
    let clean = sanitize_curve(points);
    if clean.is_empty() {
        return Vec::new();
    }
    let base_oct = finite_or_f64(octaves, 1.0 / 3.0).clamp(0.0, 2.0);
    let safe_max_boost = finite_or_f64(max_boost_db, 4.5).max(0.0);

    let log2_f: Vec<f64> = clean.iter().map(|p| p.freq_hz.log2()).collect();
    let mut smoothed = vec![0.0f64; clean.len()];

    // Variable fractional-octave Gaussian smoothing: heavier above 4 kHz to avoid
    // chasing narrow uncalibrated mic reflections.
    for i in 0..clean.len() {
        if base_oct <= 0.001 {
            smoothed[i] = clean[i].db;
            continue;
        }
        let f = clean[i].freq_hz;
        let treble_factor = if f > 4_000.0 {
            ((f / 4_000.0).log2() / 2.32).clamp(0.0, 1.0)
        } else {
            0.0
        };
        let eff_sigma = base_oct * 0.5 * (1.0 + 0.75 * treble_factor);
        let center = log2_f[i];
        let mut w_sum = 0.0f64;
        let mut v_sum = 0.0f64;
        for j in 0..clean.len() {
            let d = (log2_f[j] - center) / eff_sigma;
            if d.abs() > 3.5 {
                continue;
            }
            let w = (-0.5 * d * d).exp();
            w_sum += w;
            v_sum += w * clean[j].db;
        }
        smoothed[i] = if w_sum > 0.0 {
            v_sum / w_sum
        } else {
            clean[i].db
        };
    }

    // Center relative to midrange (250–2000 Hz) when available, else full-band average.
    let mid_vals: Vec<f64> = clean
        .iter()
        .zip(smoothed.iter())
        .filter(|(p, _)| (250.0..=2_000.0).contains(&p.freq_hz))
        .map(|(_, &d)| d)
        .collect();
    let ref_db = if !mid_vals.is_empty() {
        mid_vals.iter().sum::<f64>() / mid_vals.len() as f64
    } else {
        smoothed.iter().sum::<f64>() / smoothed.len() as f64
    };

    // Room-mode cut prioritization: preserve negative dips naturally (capped at -12 dB)
    // while limiting positive boosts more tightly, especially in sub-bass & upper treble.
    clean
        .iter()
        .zip(smoothed.iter())
        .map(|(p, &db)| {
            let rel = db - ref_db;
            let boost_cap = if p.freq_hz < 40.0 || p.freq_hz > 4_000.0 {
                (safe_max_boost * 0.5).min(safe_max_boost)
            } else {
                safe_max_boost
            };
            let clamped = finite_or_f64(rel, 0.0).clamp(-12.0, boost_cap);
            (p.freq_hz, clamped)
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    type CurvePoints = Vec<(f64, f64)>;

    fn synthetic_curve_with_peak_and_dip() -> (CurvePoints, CurvePoints) {
        let grid = make_log_grid();
        let target: Vec<(f64, f64)> = grid.iter().map(|&f| (f, 0.0)).collect();
        let bq_peak = SolverBiquad::design(
            SolverFilterKind::Peaking,
            DEFAULT_SAMPLE_RATE_HZ,
            250.0,
            6.0,
            2.0,
        )
        .unwrap();
        let bq_dip = SolverBiquad::design(
            SolverFilterKind::Peaking,
            DEFAULT_SAMPLE_RATE_HZ,
            3_000.0,
            -6.0,
            2.5,
        )
        .unwrap();
        let measured: Vec<(f64, f64)> = grid
            .iter()
            .map(|&f| {
                let d = bq_peak.response_db(DEFAULT_SAMPLE_RATE_HZ, f)
                    + bq_dip.response_db(DEFAULT_SAMPLE_RATE_HZ, f);
                (f, d)
            })
            .collect();
        (measured, target)
    }

    #[test]
    fn geq_to_peq_skips_flat_and_sets_safe_preamp() {
        let mut gains = [0.0f32; 10];
        gains[2] = 6.0; // 125 Hz +6 dB
        gains[7] = -4.0; // 4 kHz -4 dB
        let solved = geq_to_peq(&gains);
        assert_eq!(solved.bands.len(), 2);
        assert!((solved.bands[0].freq_hz - 125.0).abs() < 0.1);
        assert!((solved.bands[0].gain_db - 6.0).abs() < 0.01);
        assert!((solved.bands[0].q - ISO_10_BAND_Q).abs() < 0.01);
        assert!((solved.bands[1].freq_hz - 4000.0).abs() < 0.1);
        assert!(solved.preamp_db <= -6.0);

        // Verify clipping safety: combined response + preamp <= 0 dB across audible band.
        for i in 0..=200 {
            let f = 20.0 * (20_000.0f64 / 20.0).powf(i as f64 / 200.0);
            let r =
                combined_response_db(&solved.bands, solved.preamp_db, DEFAULT_SAMPLE_RATE_HZ, f);
            assert!(r <= 1e-3, "clipping at {f} Hz: {r} dB");
        }
    }

    #[test]
    fn geq_peq_geq_round_trip_accuracy() {
        let original: [f32; 10] = [4.0, 2.5, 0.0, -3.0, -1.5, 1.0, 3.5, 2.0, -2.5, -4.0];
        let solved = geq_to_peq(&original);
        let recovered = peq_to_geq(&solved.bands, 0.0);
        for (i, (&orig, &rec)) in original.iter().zip(recovered.iter()).enumerate() {
            assert!(
                (orig - rec).abs() < 0.15,
                "band {i} ({} Hz): orig={orig}, rec={rec}",
                ISO_10_BANDS_HZ[i]
            );
        }

        // Preamp shift is reflected and clamped to [-12, 12].
        let shifted = peq_to_geq(&solved.bands, -10.0);
        for &g in &shifted {
            assert!((-12.0..=12.0).contains(&g), "out of range: {g}");
        }
    }

    #[test]
    fn fit_peq_reduces_rmse_by_over_80_percent() {
        let (measured, target) = synthetic_curve_with_peak_and_dip();
        let raw_rmse =
            (measured.iter().map(|(_, d)| d * d).sum::<f64>() / measured.len() as f64).sqrt();
        let solved = fit_peq_to_target(
            &measured,
            &target,
            FitConfig {
                max_bands: 6,
                max_boost_db: 9.0,
                max_cut_db: 9.0,
                min_q: 0.5,
                max_q: 6.0,
                smoothing_octaves: 1.0 / 12.0,
            },
        );
        assert!(!solved.bands.is_empty());
        assert!(
            (solved.rmse_db as f64) < raw_rmse * 0.2,
            "expected >80% RMSE reduction: raw={raw_rmse:.3}, fitted={:.3}",
            solved.rmse_db
        );

        // Clipping-safe preamp guarantees combined response <= 0 dB.
        for i in 0..=200 {
            let f = 20.0 * (20_000.0f64 / 20.0).powf(i as f64 / 200.0);
            let r =
                combined_response_db(&solved.bands, solved.preamp_db, DEFAULT_SAMPLE_RATE_HZ, f);
            assert!(r <= 1e-3, "clipping at {f} Hz: {r} dB");
        }
    }

    #[test]
    fn flat_target_returns_zero_bands_and_zero_preamp() {
        let grid = make_log_grid();
        let flat: Vec<(f64, f64)> = grid.iter().map(|&f| (f, 0.0)).collect();
        let solved = fit_peq_to_target(&flat, &flat, FitConfig::default());
        assert!(solved.bands.is_empty());
        assert_eq!(solved.preamp_db, 0.0);
        assert!(solved.rmse_db < 1e-4);

        // Constant offset (loudness shift only) also returns 0 bands.
        let shifted: Vec<(f64, f64)> = grid.iter().map(|&f| (f, 5.0)).collect();
        let solved_off = fit_peq_to_target(&shifted, &flat, FitConfig::default());
        assert!(solved_off.bands.is_empty());
        assert_eq!(solved_off.preamp_db, 0.0);
    }

    #[test]
    fn handles_messy_inputs_without_nan_or_inf() {
        let messy = vec![
            (f64::NAN, 1.0),
            (100.0, f64::INFINITY),
            (-50.0, 2.0),
            (0.0, 3.0),
            (1000.0, 4.0),
            (1000.0, 2.0), // duplicate frequency
            (500.0, -3.0),
        ];
        let solved =
            fit_peq_to_target(&messy, &[(500.0, 0.0), (1000.0, 0.0)], FitConfig::default());
        assert!(solved.preamp_db.is_finite());
        assert!(solved.rmse_db.is_finite());
        for b in &solved.bands {
            assert!(b.freq_hz.is_finite() && b.gain_db.is_finite() && b.q.is_finite());
        }

        let smoothed = smooth_measurement_curve(&messy, 1.0 / 3.0, 4.5);
        assert_eq!(smoothed.len(), 2);
        for (f, d) in &smoothed {
            assert!(f.is_finite() && d.is_finite());
        }

        let mut bad_geq = [0.0f32; 10];
        bad_geq[0] = f32::NAN;
        bad_geq[5] = f32::INFINITY;
        bad_geq[9] = f32::NEG_INFINITY;
        let peq = geq_to_peq(&bad_geq);
        assert!(peq.bands.is_empty());
        assert_eq!(peq.preamp_db, 0.0);

        let geq_back = peq_to_geq(&[], f32::NAN);
        assert!(geq_back.iter().all(|g| g.is_finite() && *g == 0.0));
    }

    #[test]
    fn smooth_measurement_curve_limits_boosts_and_tames_treble() {
        let curve = vec![
            (63.0, 10.0),   // huge room-mode peak
            (250.0, 0.0),   // midrange ref
            (500.0, 0.0),   // midrange ref
            (1000.0, 0.0),  // midrange ref
            (2000.0, 0.0),  // midrange ref
            (8000.0, 12.0), // harsh uncalibrated treble spike
            (12000.0, -9.0),
        ];
        let smoothed = smooth_measurement_curve(&curve, 1.0 / 3.0, 4.5);
        assert_eq!(smoothed.len(), curve.len());
        for (f, d) in &smoothed {
            assert!(f.is_finite() && d.is_finite());
            if *f > 4_000.0 {
                assert!(*d <= 2.25 + 1e-6, "treble boost not capped at {f} Hz: {d}");
            } else {
                assert!(*d <= 4.5 + 1e-6, "boost exceeded cap at {f} Hz: {d}");
            }
            assert!(*d >= -12.0 - 1e-6);
        }
    }
}
