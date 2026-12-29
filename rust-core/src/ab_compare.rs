//! Clean-room blind A/B comparison and DazzU sound-profile preference solver.
//!
//! Pure `std` + `serde` math migrated from `AbCompareEngine.kt` and
//! `SoundProfilePreferenceEngine.kt`. Contains zero Android framework code and
//! never alters `fidelity.rs` `OutputStatus` truth rules.

use serde::{Deserialize, Serialize};
use std::f64::consts::PI;

/// Maximum safe loudness-matching attenuation/trim magnitude in decibels.
pub const MAX_LOUDNESS_TRIM_DB: f64 = 12.0;

/// Minimum dB floor used for RMS / K-weighted loudness on silence.
const SILENCE_FLOOR_DB: f64 = -120.0;

/// Minimum linear power corresponding to `SILENCE_FLOOR_DB`.
const SILENCE_POWER_FLOOR: f64 = 1e-12;

/// Maximum per-axis listener taste offset during DazzU blind rounds.
pub const MAX_AXIS_GAIN_DB: f32 = 6.5;

/// Maximum combined baseline + taste PEQ band gain in decibels.
pub const MAX_BAND_GAIN_DB: f32 = 9.0;

/// Standard headroom margin kept below ceiling during DazzU blind comparisons.
const TEST_ROOM_DB: f32 = 5.0;

/// Default reference sample rate used when evaluating ITU-R BS.1770 curves.
pub const DEFAULT_SAMPLE_RATE_HZ: u32 = 48_000;

/// Adaptive step schedule (dB half-span) across DazzU preference passes.
const PREFERENCE_STEPS_DB: [f32; 3] = [3.0, 1.6, 0.9];

// ---------------------------------------------------------------------------
// Deterministic PRNG (SplitMix64) — portable across platforms, no extra crate
// ---------------------------------------------------------------------------

#[derive(Debug, Clone)]
struct SplitMix64 {
    state: u64,
}

impl SplitMix64 {
    fn new(seed: u64) -> Self {
        Self { state: seed }
    }

    fn next_u64(&mut self) -> u64 {
        self.state = self.state.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.state;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^ (z >> 31)
    }

    fn next_range_usize(&mut self, bound: usize) -> usize {
        if bound <= 1 {
            return 0;
        }
        (self.next_u64() as usize) % bound
    }

    fn next_range_u64(&mut self, min_inclusive: u64, max_exclusive: u64) -> u64 {
        if max_exclusive <= min_inclusive {
            return min_inclusive;
        }
        let span = max_exclusive - min_inclusive;
        min_inclusive + (self.next_u64() % span)
    }

    fn shuffle<T>(&mut self, slice: &mut [T]) {
        for i in (1..slice.len()).rev() {
            let j = self.next_range_usize(i + 1);
            slice.swap(i, j);
        }
    }
}

// ---------------------------------------------------------------------------
// Exact log-gamma / log-factorial & one-tailed binomial p-value
// ---------------------------------------------------------------------------

/// Lanczos approximation of `ln(Gamma(x))` for `x > 0` (full `f64` precision).
fn ln_gamma(x: f64) -> f64 {
    const COEFFS: [f64; 9] = [
        0.999_999_999_999_809_9,
        676.520_368_121_885_1,
        -1_259.139_216_722_402_8,
        771.323_428_777_653_1,
        -176.615_029_162_140_6,
        12.507_343_278_686_905,
        -0.138_571_095_265_720_12,
        9.984_369_578_019_572e-6,
        1.505_632_735_149_311_6e-7,
    ];
    if x < 0.5 {
        let sin_pi_x = (PI * x).sin().abs().max(1e-300);
        return PI.ln() - sin_pi_x.ln() - ln_gamma(1.0 - x);
    }
    let z = x - 1.0;
    let mut acc = COEFFS[0];
    for (idx, &coeff) in COEFFS.iter().enumerate().skip(1) {
        acc += coeff / (z + idx as f64);
    }
    let t = z + 7.5;
    0.5 * (2.0 * PI).ln() + (z + 0.5) * t.ln() - t + acc.ln()
}

/// Natural log of `n!` without overflow for any `u32`.
fn ln_factorial(n: u32, table: Option<&[f64]>) -> f64 {
    if let Some(tbl) = table {
        if let Some(&v) = tbl.get(n as usize) {
            return v;
        }
    }
    if n <= 1 {
        return 0.0;
    }
    ln_gamma(n as f64 + 1.0)
}

/// Exact one-tailed binomial probability `P(X >= correct | n = trials, p = 0.5)`.
///
/// Uses exact log-factorial / log-gamma differences in log space so large trial
/// counts never overflow `f64`. Matches `AbCompareEngine.binomialTailPValue`
/// for all small trial counts while remaining exact past `trials = 60`.
pub fn ab_binomial_p_value(correct: u32, trials: u32) -> f64 {
    if trials == 0 || correct == 0 {
        return 1.0;
    }
    if correct > trials {
        return 0.0;
    }

    // Build exact prefix sum of ln(i) for moderate trial counts.
    let table = if trials <= 4096 {
        let mut tbl = Vec::with_capacity(trials as usize + 1);
        tbl.push(0.0);
        let mut acc = 0.0;
        for i in 1..=trials {
            acc += (i as f64).ln();
            tbl.push(acc);
        }
        Some(tbl)
    } else {
        None
    };

    let ln_n_fact = ln_factorial(trials, table.as_deref());
    let ln_two_pow_n = (trials as f64) * std::f64::consts::LN_2;

    let mut sum = 0.0_f64;
    for k in correct..=trials {
        let ln_prob = ln_n_fact
            - ln_factorial(k, table.as_deref())
            - ln_factorial(trials - k, table.as_deref())
            - ln_two_pow_n;
        // Avoid underflow noise when far in the tail.
        if ln_prob > -745.0 {
            sum += ln_prob.exp();
        }
    }
    sum.clamp(0.0, 1.0)
}

// ---------------------------------------------------------------------------
// Biquad math (RBJ Audio EQ Cookbook + ITU-R BS.1770 K-weighting)
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum ProfileFilterKind {
    Peaking,
    LowShelf,
    HighShelf,
}

#[derive(Debug, Clone, Copy)]
struct BiquadCoeffs {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
}

impl BiquadCoeffs {
    /// Designs an RBJ peaking, low-shelf, or high-shelf filter in `f64`.
    fn design(
        kind: ProfileFilterKind,
        sample_rate_hz: f64,
        freq_hz: f64,
        gain_db: f64,
        q: f64,
    ) -> Option<Self> {
        if sample_rate_hz <= 0.0 || freq_hz <= 0.0 || freq_hz >= sample_rate_hz * 0.499 || q <= 0.0
        {
            return None;
        }
        if gain_db.abs() < 1e-6 {
            return Some(Self {
                b0: 1.0,
                b1: 0.0,
                b2: 0.0,
                a1: 0.0,
                a2: 0.0,
            });
        }
        let a_lin = 10.0_f64.powf(gain_db / 40.0);
        let w0 = 2.0 * PI * freq_hz / sample_rate_hz;
        let cos_w0 = w0.cos();
        let sin_w0 = w0.sin();
        let alpha = sin_w0 / (2.0 * q);

        let (b0, b1, b2, a0, a1, a2) = match kind {
            ProfileFilterKind::Peaking => (
                1.0 + alpha * a_lin,
                -2.0 * cos_w0,
                1.0 - alpha * a_lin,
                1.0 + alpha / a_lin,
                -2.0 * cos_w0,
                1.0 - alpha / a_lin,
            ),
            ProfileFilterKind::LowShelf => {
                let two_sqrt_a_alpha = 2.0 * a_lin.sqrt() * alpha;
                (
                    a_lin * ((a_lin + 1.0) - (a_lin - 1.0) * cos_w0 + two_sqrt_a_alpha),
                    2.0 * a_lin * ((a_lin - 1.0) - (a_lin + 1.0) * cos_w0),
                    a_lin * ((a_lin + 1.0) - (a_lin - 1.0) * cos_w0 - two_sqrt_a_alpha),
                    (a_lin + 1.0) + (a_lin - 1.0) * cos_w0 + two_sqrt_a_alpha,
                    -2.0 * ((a_lin - 1.0) + (a_lin + 1.0) * cos_w0),
                    (a_lin + 1.0) + (a_lin - 1.0) * cos_w0 - two_sqrt_a_alpha,
                )
            }
            ProfileFilterKind::HighShelf => {
                let two_sqrt_a_alpha = 2.0 * a_lin.sqrt() * alpha;
                (
                    a_lin * ((a_lin + 1.0) + (a_lin - 1.0) * cos_w0 + two_sqrt_a_alpha),
                    -2.0 * a_lin * ((a_lin - 1.0) + (a_lin + 1.0) * cos_w0),
                    a_lin * ((a_lin + 1.0) + (a_lin - 1.0) * cos_w0 - two_sqrt_a_alpha),
                    (a_lin + 1.0) - (a_lin - 1.0) * cos_w0 + two_sqrt_a_alpha,
                    2.0 * ((a_lin - 1.0) - (a_lin + 1.0) * cos_w0),
                    (a_lin + 1.0) - (a_lin - 1.0) * cos_w0 - two_sqrt_a_alpha,
                )
            }
        };

        if a0.abs() < 1e-18 {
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

    /// Magnitude-squared power response `|H(e^{jω})|^2` at `freq_hz`.
    fn power_response(&self, sample_rate_hz: f64, freq_hz: f64) -> f64 {
        let w = 2.0 * PI * freq_hz / sample_rate_hz;
        let cos_w = w.cos();
        let sin_w = w.sin();
        let cos_2w = (2.0 * w).cos();
        let sin_2w = (2.0 * w).sin();

        let num_re = self.b0 + self.b1 * cos_w + self.b2 * cos_2w;
        let num_im = self.b1 * sin_w + self.b2 * sin_2w;
        let den_re = 1.0 + self.a1 * cos_w + self.a2 * cos_2w;
        let den_im = self.a1 * sin_w + self.a2 * sin_2w;

        let num = num_re * num_re + num_im * num_im;
        let den = (den_re * den_re + den_im * den_im).max(1e-30);
        num / den
    }

    fn response_db(&self, sample_rate_hz: f64, freq_hz: f64) -> f64 {
        10.0 * self
            .power_response(sample_rate_hz, freq_hz)
            .max(1e-30)
            .log10()
    }
}

/// Direct Form II transposed biquad filter state for time-domain processing.
#[derive(Debug, Clone, Copy)]
struct BiquadState {
    coeffs: BiquadCoeffs,
    z1: f64,
    z2: f64,
}

impl BiquadState {
    fn new(coeffs: BiquadCoeffs) -> Self {
        Self {
            coeffs,
            z1: 0.0,
            z2: 0.0,
        }
    }

    fn process(&mut self, x: f64) -> f64 {
        let y = self.coeffs.b0 * x + self.z1;
        self.z1 = self.coeffs.b1 * x - self.coeffs.a1 * y + self.z2;
        self.z2 = self.coeffs.b2 * x - self.coeffs.a2 * y;
        y
    }
}

/// Returns the two ITU-R BS.1770-4 K-weighting biquad stages for `sample_rate`.
///
/// Uses the canonical exact 48 kHz coefficients directly; for other rates,
/// synthesizes the matching analog prototypes (high-shelf ~1681.97 Hz / +4 dB
/// and RLB high-pass ~38.14 Hz / Q 0.5003) via bilinear transform.
fn k_weighting_stages(sample_rate: u32) -> (BiquadCoeffs, BiquadCoeffs) {
    let fs = sample_rate.max(8_000) as f64;
    if sample_rate == 48_000 {
        let pre = BiquadCoeffs {
            b0: 1.535_124_859_586_97,
            b1: -2.691_696_189_406_38,
            b2: 1.198_392_810_852_85,
            a1: -1.690_659_293_182_41,
            a2: 0.732_480_774_215_85,
        };
        let rlb = BiquadCoeffs {
            b0: 1.0,
            b1: -2.0,
            b2: 1.0,
            a1: -1.990_047_454_833_98,
            a2: 0.990_072_250_366_21,
        };
        return (pre, rlb);
    }

    // Stage 1: ITU-R BS.1770 acoustic head-model high shelf
    let db_gain = 3.999_843_853_973_347_f64;
    let f0_pre = 1_681.974_450_955_533_f64;
    let q_pre = 0.707_175_236_955_419_6_f64;
    let k_pre = (PI * f0_pre / fs).tan();
    let vh = 10.0_f64.powf(db_gain / 20.0);
    let vb = vh.powf(0.499_666_774_154_541_6);
    let a0_pre = 1.0 + k_pre / q_pre + k_pre * k_pre;
    let pre = BiquadCoeffs {
        b0: (vh + vb * k_pre / q_pre + k_pre * k_pre) / a0_pre,
        b1: 2.0 * (k_pre * k_pre - vh) / a0_pre,
        b2: (vh - vb * k_pre / q_pre + k_pre * k_pre) / a0_pre,
        a1: 2.0 * (k_pre * k_pre - 1.0) / a0_pre,
        a2: (1.0 - k_pre / q_pre + k_pre * k_pre) / a0_pre,
    };

    // Stage 2: RLB high-pass weighting filter
    let f0_rlb = 38.135_470_876_024_44_f64;
    let q_rlb = 0.500_327_037_323_877_3_f64;
    let k_rlb = (PI * f0_rlb / fs).tan();
    let a0_rlb = 1.0 + k_rlb / q_rlb + k_rlb * k_rlb;
    let rlb = BiquadCoeffs {
        b0: 1.0 / a0_rlb,
        b1: -2.0 / a0_rlb,
        b2: 1.0 / a0_rlb,
        a1: 2.0 * (k_rlb * k_rlb - 1.0) / a0_rlb,
        a2: (1.0 - k_rlb / q_rlb + k_rlb * k_rlb) / a0_rlb,
    };

    (pre, rlb)
}

fn mean_square_rms(samples: &[f32]) -> f64 {
    if samples.is_empty() {
        return 0.0;
    }
    let sum: f64 = samples
        .iter()
        .map(|&s| {
            let v = if s.is_finite() { s as f64 } else { 0.0 };
            v * v
        })
        .sum();
    sum / samples.len() as f64
}

fn mean_square_k_weighted(samples: &[f32], sample_rate: u32) -> f64 {
    if samples.is_empty() {
        return 0.0;
    }
    let (pre, rlb) = k_weighting_stages(sample_rate);
    let mut s1 = BiquadState::new(pre);
    let mut s2 = BiquadState::new(rlb);
    let sum: f64 = samples
        .iter()
        .map(|&s| {
            let v = if s.is_finite() { s as f64 } else { 0.0 };
            let y = s2.process(s1.process(v));
            y * y
        })
        .sum();
    sum / samples.len() as f64
}

fn power_to_db(power: f64) -> f64 {
    if power <= SILENCE_POWER_FLOOR {
        SILENCE_FLOOR_DB
    } else {
        10.0 * power.log10()
    }
}

fn db_to_linear(db: f64) -> f32 {
    10.0_f64.powf(db / 20.0) as f32
}

// ---------------------------------------------------------------------------
// 1. Blind A/B Loudness Matching
// ---------------------------------------------------------------------------

/// Equal-loudness calibration result for two blind A/B PCM excerpts.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct LoudnessMatchResult {
    /// Unweighted RMS level of excerpt A in dBFS.
    pub rms_a_db: f64,
    /// Unweighted RMS level of excerpt B in dBFS.
    pub rms_b_db: f64,
    /// ITU-R BS.1770 K-weighted loudness of excerpt A in dB (unoffset).
    pub k_weighted_a_db: f64,
    /// ITU-R BS.1770 K-weighted loudness of excerpt B in dB (unoffset).
    pub k_weighted_b_db: f64,
    /// `k_weighted_a_db - k_weighted_b_db` (positive means A sounds louder).
    pub diff_db: f64,
    /// Attenuation applied to A in dB, safely clamped to `[-12.0, 0.0]`.
    pub gain_trim_a_db: f64,
    /// Attenuation applied to B in dB, safely clamped to `[-12.0, 0.0]`.
    pub gain_trim_b_db: f64,
    /// Linear gain multiplier for A (`<= 1.0`).
    pub linear_gain_a: f32,
    /// Linear gain multiplier for B (`<= 1.0`).
    pub linear_gain_b: f32,
    /// True if either excerpt is empty or effectively silent.
    pub silent: bool,
}

/// Computes RMS and ITU-R BS.1770 K-weighted dB difference and safe linear
/// gain trims (clamped to `±12 dB`, attenuating only the louder clip so
/// neither clip can boost into clipping).
pub fn ab_loudness_match(a: &[f32], b: &[f32], sample_rate: u32) -> LoudnessMatchResult {
    let rms_a_pow = mean_square_rms(a);
    let rms_b_pow = mean_square_rms(b);
    let kw_a_pow = mean_square_k_weighted(a, sample_rate);
    let kw_b_pow = mean_square_k_weighted(b, sample_rate);

    let rms_a_db = power_to_db(rms_a_pow);
    let rms_b_db = power_to_db(rms_b_pow);
    let k_weighted_a_db = power_to_db(kw_a_pow);
    let k_weighted_b_db = power_to_db(kw_b_pow);

    let silent = a.is_empty()
        || b.is_empty()
        || kw_a_pow <= SILENCE_POWER_FLOOR
        || kw_b_pow <= SILENCE_POWER_FLOOR;

    if silent {
        return LoudnessMatchResult {
            rms_a_db,
            rms_b_db,
            k_weighted_a_db,
            k_weighted_b_db,
            diff_db: 0.0,
            gain_trim_a_db: 0.0,
            gain_trim_b_db: 0.0,
            linear_gain_a: 1.0,
            linear_gain_b: 1.0,
            silent: true,
        };
    }

    let diff_db = k_weighted_a_db - k_weighted_b_db;
    let clamped_diff = diff_db.clamp(-MAX_LOUDNESS_TRIM_DB, MAX_LOUDNESS_TRIM_DB);

    let (gain_trim_a_db, gain_trim_b_db) = if clamped_diff > 0.0 {
        (-clamped_diff, 0.0)
    } else if clamped_diff < 0.0 {
        (0.0, clamped_diff)
    } else {
        (0.0, 0.0)
    };

    LoudnessMatchResult {
        rms_a_db,
        rms_b_db,
        k_weighted_a_db,
        k_weighted_b_db,
        diff_db,
        gain_trim_a_db,
        gain_trim_b_db,
        linear_gain_a: db_to_linear(gain_trim_a_db),
        linear_gain_b: db_to_linear(gain_trim_b_db),
        silent: false,
    }
}

/// Convenience loudness matcher using `48_000 Hz`.
pub fn ab_loudness_match_default(a: &[f32], b: &[f32]) -> LoudnessMatchResult {
    ab_loudness_match(a, b, DEFAULT_SAMPLE_RATE_HZ)
}

// ---------------------------------------------------------------------------
// 2. Blind A/B/X Trial Sequencing & Confidence Summary
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum AbSlot {
    A,
    B,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum AbxChoice {
    A,
    B,
    X,
}

/// One scheduled blind A/B or ABX trial in a deterministic test sequence.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct AbTrialSpec {
    pub trial_number: u32,
    pub expected_slot: AbSlot,
    pub swapped_ab: bool,
    pub is_repeat: bool,
    pub repeat_of_trial: Option<u32>,
}

/// Completed blind A/B or ABX trial outcome.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct AbTrialOutcome {
    pub trial_number: u32,
    pub expected: AbSlot,
    pub guessed: AbSlot,
    pub is_repeat: bool,
    pub repeat_of_trial: Option<u32>,
}

impl AbTrialOutcome {
    pub fn is_correct(&self) -> bool {
        self.expected == self.guessed
    }
}

/// Statistical summary for a completed blind A/B or ABX session.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AbConfidenceSummary {
    pub wins: u32,
    pub trials: u32,
    pub accuracy_percent: u32,
    pub p_value: f64,
    pub confidence_percent: f64,
    pub repeat_consistency: Option<f64>,
    pub statistically_significant_05: bool,
    pub statistically_significant_01: bool,
    pub verdict: String,
}

/// Generates a balanced, deterministically shuffled A/B/X trial sequence.
///
/// The primary `trial_count` trials contain an equal (or ±1 for odd counts)
/// number of `A` and `B` targets and balanced `swapped_ab` presentations.
/// Up to `repeat_count` extra repeat trials are inserted into the second half
/// with their A/B assignment flipped to measure listener consistency.
pub fn ab_generate_trial_sequence(
    trial_count: u32,
    seed: u64,
    repeat_count: u32,
) -> Vec<AbTrialSpec> {
    if trial_count == 0 {
        return Vec::new();
    }
    let mut rng = SplitMix64::new(seed);
    let n = trial_count as usize;

    let mut targets = Vec::with_capacity(n);
    let mut swaps = Vec::with_capacity(n);
    for i in 0..n {
        targets.push(if i % 2 == 0 { AbSlot::A } else { AbSlot::B });
        swaps.push(i % 2 == 1);
    }
    rng.shuffle(&mut targets);
    rng.shuffle(&mut swaps);

    let mut schedule: Vec<(AbSlot, bool, bool, Option<usize>)> = (0..n)
        .map(|i| (targets[i], swaps[i], false, None))
        .collect();

    let repeats = (repeat_count as usize).min(n);
    if repeats > 0 {
        // Pick distinct early trials (preferring the first half) to replay later.
        let pool_len = (n / 2).max(repeats).min(n);
        let mut pool: Vec<usize> = (0..pool_len).collect();
        rng.shuffle(&mut pool);
        pool.truncate(repeats);

        let start = n / 2;
        let gap = (n - start).max(1) as f64 / repeats as f64;
        let mut insertions: Vec<(usize, usize)> = pool
            .into_iter()
            .enumerate()
            .map(|(k, src_idx)| {
                let pos = (start + (gap * (k + 1) as f64) as usize).min(n);
                (pos, src_idx)
            })
            .collect();
        // Insert from back to front so earlier indices remain stable.
        insertions.sort_by_key(|(pos, _)| std::cmp::Reverse(*pos));
        for (pos, src_idx) in insertions {
            let (target, swapped, _, _) = schedule[src_idx];
            schedule.insert(pos, (target, !swapped, true, Some(src_idx)));
        }
    }

    schedule
        .into_iter()
        .enumerate()
        .map(
            |(idx, (expected_slot, swapped_ab, is_repeat, repeat_of))| AbTrialSpec {
                trial_number: idx as u32 + 1,
                expected_slot,
                swapped_ab,
                is_repeat,
                repeat_of_trial: repeat_of.map(|s| s as u32 + 1),
            },
        )
        .collect()
}

/// Fraction (`0.0..=1.0`) of repeated trials whose guess matched the original
/// trial's effective choice (correct vs incorrect / same target).
pub fn ab_repeat_consistency(outcomes: &[AbTrialOutcome]) -> Option<f64> {
    let mut matched = 0u32;
    let mut total = 0u32;
    for outcome in outcomes {
        if !outcome.is_repeat {
            continue;
        }
        let Some(orig_num) = outcome.repeat_of_trial else {
            continue;
        };
        if let Some(orig) = outcomes.iter().find(|o| o.trial_number == orig_num) {
            total += 1;
            if outcome.is_correct() == orig.is_correct() {
                matched += 1;
            }
        }
    }
    if total == 0 {
        None
    } else {
        Some(matched as f64 / total as f64)
    }
}

/// Computes exact binomial p-value, confidence, repeat consistency, and verdict
/// matching `AbCompareEngine.kt`.
pub fn ab_summarize_session(outcomes: &[AbTrialOutcome]) -> AbConfidenceSummary {
    let trials = outcomes.len() as u32;
    let wins = outcomes.iter().filter(|o| o.is_correct()).count() as u32;
    let accuracy_percent = if trials == 0 {
        0
    } else {
        ((wins as f32 * 100.0) / trials as f32) as u32
    };
    let p_value = ab_binomial_p_value(wins, trials);
    let confidence_percent = if trials < 4 {
        0.0
    } else {
        ((1.0 - p_value) * 100.0).clamp(0.0, 99.99)
    };
    let repeat_consistency = ab_repeat_consistency(outcomes);
    let sig_01 = trials >= 4 && p_value < 0.01;
    let sig_05 = trials >= 4 && p_value < 0.05;

    let verdict = if trials < 4 {
        "Keep going (4+ trials for verdict)".to_string()
    } else if p_value < 0.01 {
        "Statistically Proven · Golden Ears".to_string()
    } else if p_value < 0.05 {
        "Significant (p<0.05) · Real difference heard".to_string()
    } else if accuracy_percent >= 65 {
        "Leaning real · Try a longer test".to_string()
    } else {
        "Coin-flip territory · Hard to tell apart".to_string()
    };

    AbConfidenceSummary {
        wins,
        trials,
        accuracy_percent,
        p_value,
        confidence_percent,
        repeat_consistency,
        statistically_significant_05: sig_05,
        statistically_significant_01: sig_01,
        verdict,
    }
}

/// Picks a deterministic mid-song clip start offset (avoids dead intro/outro).
pub fn ab_pick_random_clip_start_ms(duration_ms: u64, clip_length_ms: u64, seed: u64) -> u64 {
    if duration_ms <= clip_length_ms.saturating_add(8_000) {
        return 0;
    }
    let min_start = ((duration_ms as f64) * 0.12) as u64;
    let min_start = min_start.max(4_000);
    let max_end = ((duration_ms as f64) * 0.85) as u64;
    if max_end <= clip_length_ms {
        return min_start;
    }
    let max_start = max_end - clip_length_ms;
    if max_start <= min_start {
        return min_start;
    }
    let mut rng = SplitMix64::new(seed);
    rng.next_range_u64(min_start, max_start)
}

// ---------------------------------------------------------------------------
// 3. DazzU Blind Sound Profile Preference Solver (Bradley-Terry + PEQ synth)
// ---------------------------------------------------------------------------

/// Frequency-response preference axes matching `PreferenceAxis` in Kotlin.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum PreferenceAxis {
    SubBass,
    BassPunch,
    LowMidWarmth,
    Clarity,
    VocalPresence,
    TrebleBite,
    Air,
}

impl PreferenceAxis {
    pub const ALL: [PreferenceAxis; 7] = [
        Self::SubBass,
        Self::BassPunch,
        Self::LowMidWarmth,
        Self::Clarity,
        Self::VocalPresence,
        Self::TrebleBite,
        Self::Air,
    ];

    pub fn spec(self) -> (ProfileFilterKind, f32, f32) {
        match self {
            Self::SubBass => (ProfileFilterKind::LowShelf, 48.0, 0.71),
            Self::BassPunch => (ProfileFilterKind::Peaking, 105.0, 1.15),
            Self::LowMidWarmth => (ProfileFilterKind::Peaking, 260.0, 1.25),
            Self::Clarity => (ProfileFilterKind::Peaking, 550.0, 1.35),
            Self::VocalPresence => (ProfileFilterKind::Peaking, 2_400.0, 1.40),
            Self::TrebleBite => (ProfileFilterKind::Peaking, 5_800.0, 1.60),
            Self::Air => (ProfileFilterKind::HighShelf, 11_000.0, 0.71),
        }
    }

    pub fn title(self) -> &'static str {
        match self {
            Self::SubBass => "Sub-Bass Weight",
            Self::BassPunch => "Bass Punch",
            Self::LowMidWarmth => "Warmth",
            Self::Clarity => "Mud / Clarity",
            Self::VocalPresence => "Vocal Presence",
            Self::TrebleBite => "Detail & Bite",
            Self::Air => "Air & Brilliance",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum PreferenceTestDepth {
    Quick,
    Standard,
    Deep,
}

impl PreferenceTestDepth {
    pub fn passes(self) -> usize {
        match self {
            Self::Quick | Self::Standard => 2,
            Self::Deep => 3,
        }
    }

    pub fn checks(self) -> usize {
        match self {
            Self::Quick => 2,
            Self::Standard => 3,
            Self::Deep => 4,
        }
    }

    pub fn axes(self) -> &'static [PreferenceAxis] {
        match self {
            Self::Quick => &[
                PreferenceAxis::SubBass,
                PreferenceAxis::BassPunch,
                PreferenceAxis::VocalPresence,
                PreferenceAxis::Air,
            ],
            Self::Standard => &[
                PreferenceAxis::SubBass,
                PreferenceAxis::BassPunch,
                PreferenceAxis::LowMidWarmth,
                PreferenceAxis::VocalPresence,
                PreferenceAxis::TrebleBite,
                PreferenceAxis::Air,
            ],
            Self::Deep => &PreferenceAxis::ALL,
        }
    }

    pub fn total_rounds(self) -> usize {
        self.passes() * self.axes().len() + self.checks()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum PreferenceChoice {
    A,
    Same,
    B,
}

/// One blind A/B preference comparison round.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct PreferenceRound {
    pub number: usize,
    pub total_rounds: usize,
    pub axis: PreferenceAxis,
    pub candidate_a_gain_db: f32,
    pub candidate_b_gain_db: f32,
    pub is_repeat: bool,
}

/// Listener response to a single DazzU comparison round.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct PreferenceRoundOutcome {
    pub axis: PreferenceAxis,
    pub low_gain_db: f32,
    pub high_gain_db: f32,
    pub low_is_a: bool,
    pub choice: PreferenceChoice,
    pub is_repeat: bool,
    /// Zero-based index into the non-repeat outcomes list when `is_repeat == true`.
    pub repeat_of_index: Option<usize>,
}

/// Parametric EQ band produced by the DazzU sound profile solver.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct SolvedProfileBand {
    pub enabled: bool,
    pub kind: ProfileFilterKind,
    pub freq_hz: f32,
    pub gain_db: f32,
    pub q: f32,
}

/// Final solved DazzU preference curve with repeatability checks and safe preamp.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SolvedPreferenceProfile {
    pub name: String,
    pub bands: Vec<SolvedProfileBand>,
    /// Clipping-safe negative preamp rounded down to 0.1 dB (`<= 0.0`).
    pub preamp_db: f32,
    pub axis_gains_db: Vec<(PreferenceAxis, f32)>,
    /// Repeat-pair agreement (`0.0..=1.0`), or `None` if no repeats were evaluated.
    pub consistency: Option<f32>,
    /// Trust dampening factor (`1.0`, `0.6`, or `0.3`).
    pub trust: f32,
    /// True when repeat checks indicate contradictory/random guessing.
    pub likely_guessing: bool,
    /// Estimated ITU-R BS.1770 music-spectrum loudness delta before preamp.
    pub estimated_loudness_db: f32,
}

/// Generates a deterministic DazzU round plan (primary passes + repeat slots).
pub fn build_preference_plan(depth: PreferenceTestDepth, seed: u64) -> Vec<Option<PreferenceAxis>> {
    let mut rng = SplitMix64::new(seed);
    let axes = depth.axes();
    let mut main = Vec::with_capacity(depth.passes() * axes.len());
    for _ in 0..depth.passes() {
        let mut pass = axes.to_vec();
        rng.shuffle(&mut pass);
        main.extend(pass);
    }

    let start = main.len() / 2;
    let checks = depth.checks();
    let gap = (main.len() - start) as f32 / checks as f32;
    let after: Vec<usize> = (1..=checks)
        .map(|i| start + (gap * i as f32) as usize)
        .collect();

    let mut plan = Vec::with_capacity(main.len() + checks);
    for (idx, axis) in main.into_iter().enumerate() {
        plan.push(Some(axis));
        let count = after.iter().filter(|&&p| p == idx + 1).count();
        for _ in 0..count {
            plan.push(None);
        }
    }
    plan
}

/// Computes the next round's step bounds given previous rounds for an axis.
pub fn next_preference_bounds(current_gain_db: f32, axis_pass_index: usize) -> (f32, f32) {
    let step = PREFERENCE_STEPS_DB[axis_pass_index.min(PREFERENCE_STEPS_DB.len() - 1)];
    let low = (current_gain_db - step).max(-MAX_AXIS_GAIN_DB);
    let high = (current_gain_db + step).min(MAX_AXIS_GAIN_DB);
    (low, high)
}

/// Evaluates repeat-pair consistency (`0.0..=1.0`) from completed outcomes.
pub fn preference_consistency(outcomes: &[PreferenceRoundOutcome]) -> Option<f32> {
    let non_repeats: Vec<&PreferenceRoundOutcome> =
        outcomes.iter().filter(|o| !o.is_repeat).collect();
    let mut scores = Vec::new();
    for outcome in outcomes.iter().filter(|o| o.is_repeat) {
        let Some(orig_idx) = outcome.repeat_of_index else {
            continue;
        };
        let Some(orig) = non_repeats.get(orig_idx) else {
            continue;
        };
        let orig_picked_low = picked_low(orig.choice, orig.low_is_a);
        let rep_picked_low = picked_low(outcome.choice, outcome.low_is_a);
        let score = if rep_picked_low == orig_picked_low {
            1.0
        } else if rep_picked_low.is_none() {
            0.5
        } else {
            0.0
        };
        scores.push(score);
    }
    if scores.is_empty() {
        None
    } else {
        Some(scores.iter().sum::<f32>() / scores.len() as f32)
    }
}

fn picked_low(choice: PreferenceChoice, low_is_a: bool) -> Option<bool> {
    match choice {
        PreferenceChoice::A => Some(low_is_a),
        PreferenceChoice::B => Some(!low_is_a),
        PreferenceChoice::Same => None,
    }
}

/// Trust weight derived from repeat consistency, matching `PreferenceTest.trust`.
pub fn preference_trust(consistency: Option<f32>, has_decisive_answer: bool) -> f32 {
    if !has_decisive_answer {
        return 1.0;
    }
    match consistency {
        None => 1.0,
        Some(c) if c >= 0.75 => 1.0,
        Some(c) if c >= 0.50 => 0.6,
        Some(_) => 0.3,
    }
}

/// Clean-room Bradley-Terry logistic preference estimator per axis.
///
/// Treats each listener comparison as a soft paired win/loss between `low_gain_db`
/// and `high_gain_db` under a logistic link `P(gain_i > gain_j) = sigmoid((g - mu) * k)`.
/// Solves the strictly concave regularized log-likelihood via Newton-Raphson updates
/// to find the listener's latent preferred gain `mu` on each axis.
pub fn solve_bradley_terry_scores(
    outcomes: &[PreferenceRoundOutcome],
) -> Vec<(PreferenceAxis, f32)> {
    // Sensitivity slope (per dB) and L2 prior precision pulling ambiguous axes to 0 dB.
    const LOGIT_K: f64 = 0.85;
    const PRIOR_LAMBDA: f64 = 0.12;

    let mut result = Vec::new();
    for &axis in &PreferenceAxis::ALL {
        let axis_outcomes: Vec<&PreferenceRoundOutcome> = outcomes
            .iter()
            .filter(|o| o.axis == axis && !o.is_repeat)
            .collect();
        if axis_outcomes.is_empty() {
            continue;
        }

        // Newton-Raphson maximization of concave Bradley-Terry log-posterior over mu.
        let mut mu = 0.0_f64;
        for _ in 0..24 {
            let mut grad = -PRIOR_LAMBDA * mu;
            let mut hess = -PRIOR_LAMBDA;

            for o in &axis_outcomes {
                let target = match picked_low(o.choice, o.low_is_a) {
                    Some(true) => 0.0,
                    Some(false) => 1.0,
                    None => 0.5,
                };
                let mid = 0.5 * (o.low_gain_db as f64 + o.high_gain_db as f64);
                let z = (LOGIT_K * (mu - mid)).clamp(-20.0, 20.0);
                let p = 1.0 / (1.0 + (-z).exp());
                grad += LOGIT_K * (target - p);
                hess -= LOGIT_K * LOGIT_K * p * (1.0 - p);
            }

            if hess.abs() < 1e-12 {
                break;
            }
            let step = (grad / hess).clamp(-2.5, 2.5);
            mu = (mu - step).clamp(-(MAX_AXIS_GAIN_DB as f64), MAX_AXIS_GAIN_DB as f64);
            if step.abs() < 1e-5 {
                break;
            }
        }

        // Round cleanly to 0.1 dB.
        let rounded = ((mu * 10.0).round() / 10.0) as f32;
        result.push((axis, rounded));
    }
    result
}

/// Evaluates combined EQ frequency response (dB) at `freq_hz`.
pub fn peq_response_db_at(bands: &[SolvedProfileBand], sample_rate: u32, freq_hz: f64) -> f64 {
    let fs = sample_rate.max(8_000) as f64;
    bands
        .iter()
        .filter(|b| b.enabled)
        .filter_map(|b| {
            BiquadCoeffs::design(b.kind, fs, b.freq_hz as f64, b.gain_db as f64, b.q as f64)
        })
        .map(|c| c.response_db(fs, freq_hz))
        .sum()
}

/// Computes a clipping-safe negative preamp recommendation (rounded down to 0.1 dB)
/// by scanning the combined EQ magnitude response logarithmically from 20 Hz to 20 kHz.
pub fn recommended_preamp_db(bands: &[SolvedProfileBand], sample_rate: u32) -> f32 {
    let fs = sample_rate.max(8_000) as f64;
    let nyquist = (fs * 0.495).min(20_000.0);
    let mut peak_db = 0.0_f64;
    const POINTS: usize = 160;
    for i in 0..POINTS {
        let frac = i as f64 / (POINTS - 1) as f64;
        let hz = 20.0 * (nyquist / 20.0).powf(frac);
        let db = peq_response_db_at(bands, sample_rate, hz);
        if db > peak_db {
            peak_db = db;
        }
    }
    if peak_db <= 0.0 {
        0.0
    } else {
        ((-peak_db * 10.0).floor() / 10.0) as f32
    }
}

/// Estimates how much louder a PEQ preset makes typical music (dB, without preamp),
/// using ITU-R BS.1770 K-weighting over a representative average music spectrum.
pub fn profile_loudness_db(bands: &[SolvedProfileBand], sample_rate: u32) -> f32 {
    let fs = sample_rate.max(8_000) as f64;
    let (pre, rlb) = k_weighting_stages(sample_rate.max(8_000));
    let filters: Vec<BiquadCoeffs> = bands
        .iter()
        .filter(|b| b.enabled)
        .filter_map(|b| {
            BiquadCoeffs::design(b.kind, fs, b.freq_hz as f64, b.gain_db as f64, b.q as f64)
        })
        .collect();

    let mut before = 0.0_f64;
    let mut after = 0.0_f64;
    const BINS: usize = 96;
    for i in 0..BINS {
        let hz = 30.0 * (16_000.0 / 30.0_f64).powf(i as f64 / (BINS - 1) as f64);
        let spectrum_db = (if hz > 150.0 {
            -1.5 * (hz / 150.0).log2()
        } else {
            0.0
        }) + (if hz < 50.0 {
            -6.0 * (50.0 / hz).log2()
        } else {
            0.0
        });
        let power = 10.0_f64.powf(spectrum_db / 10.0)
            * pre.power_response(fs, hz)
            * rlb.power_response(fs, hz);
        before += power;
        let eq_db: f64 = filters.iter().map(|f| f.response_db(fs, hz)).sum();
        after += power * 10.0_f64.powf(eq_db / 10.0);
    }
    if before <= 0.0 || after <= 0.0 {
        0.0
    } else {
        (10.0 * (after / before).log10()) as f32
    }
}

/// Computes equal-loudness preamp trims `(preamp_a_db, preamp_b_db)` for two blind
/// DazzU candidate EQ presets relative to the listener's base correction preset.
pub fn ab_profile_equal_loudness_preamps(
    bands_a: &[SolvedProfileBand],
    bands_b: &[SolvedProfileBand],
    base_bands: &[SolvedProfileBand],
    sample_rate: u32,
) -> (f32, f32) {
    let ceiling = |b: &[SolvedProfileBand]| {
        profile_loudness_db(b, sample_rate) + recommended_preamp_db(b, sample_rate)
    };
    let level = (ceiling(base_bands) - TEST_ROOM_DB)
        .min(ceiling(bands_a))
        .min(ceiling(bands_b));
    (
        level - profile_loudness_db(bands_a, sample_rate),
        level - profile_loudness_db(bands_b, sample_rate),
    )
}

/// Solves blind DazzU A/B outcomes into a clipping-safe parametric EQ profile.
pub fn solve_sound_profile(
    name: &str,
    outcomes: &[PreferenceRoundOutcome],
    baseline_offsets_db: &[(PreferenceAxis, f32)],
    sample_rate: u32,
) -> SolvedPreferenceProfile {
    let consistency = preference_consistency(outcomes);
    let has_decisive = outcomes
        .iter()
        .any(|o| !o.is_repeat && o.choice != PreferenceChoice::Same);
    let trust = preference_trust(consistency, has_decisive);
    let likely_guessing = consistency.is_some_and(|c| c < 0.55);

    let raw_scores = solve_bradley_terry_scores(outcomes);
    let axis_gains_db: Vec<(PreferenceAxis, f32)> = raw_scores
        .into_iter()
        .map(|(axis, g)| (axis, ((g * trust * 10.0).round()) / 10.0))
        .collect();

    let mut bands = Vec::new();
    for &axis in &PreferenceAxis::ALL {
        let base_db = baseline_offsets_db
            .iter()
            .find(|(a, _)| *a == axis)
            .map(|(_, g)| *g)
            .unwrap_or(0.0);
        let taste_db = axis_gains_db
            .iter()
            .find(|(a, _)| *a == axis)
            .map(|(_, g)| *g)
            .unwrap_or(0.0);
        let combined = (base_db + taste_db).clamp(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB);
        if combined.abs() < 0.25 {
            continue;
        }
        let (kind, freq_hz, q) = axis.spec();
        bands.push(SolvedProfileBand {
            enabled: true,
            kind,
            freq_hz,
            gain_db: (combined * 10.0).round() / 10.0,
            q,
        });
    }

    let preamp_db = recommended_preamp_db(&bands, sample_rate);
    let estimated_loudness_db = profile_loudness_db(&bands, sample_rate);

    SolvedPreferenceProfile {
        name: name.to_string(),
        bands,
        preamp_db,
        axis_gains_db,
        consistency,
        trust,
        likely_guessing,
        estimated_loudness_db,
    }
}

/// Formats a solved DazzU profile as clean Equalizer APO text.
pub fn format_solved_profile_apo(profile: &SolvedPreferenceProfile) -> String {
    let mut lines = Vec::with_capacity(profile.bands.len() + 1);
    lines.push(format!("Preamp: {:.1} dB", profile.preamp_db));
    for (idx, band) in profile.bands.iter().enumerate() {
        let state = if band.enabled { "ON" } else { "OFF" };
        let kind = match band.kind {
            ProfileFilterKind::Peaking => "PK",
            ProfileFilterKind::LowShelf => "LSC",
            ProfileFilterKind::HighShelf => "HSC",
        };
        lines.push(format!(
            "Filter {}: {} {} Fc {:.0} Hz Gain {:.1} dB Q {:.2}",
            idx + 1,
            state,
            kind,
            band.freq_hz,
            band.gain_db,
            band.q
        ));
    }
    lines.join("\n")
}

// ---------------------------------------------------------------------------
// Tests
// ---------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;

    fn sine_wave(freq_hz: f32, amp: f32, sample_rate: u32, len: usize) -> Vec<f32> {
        (0..len)
            .map(|i| {
                amp * (2.0 * std::f32::consts::PI * freq_hz * i as f32 / sample_rate as f32).sin()
            })
            .collect()
    }

    #[test]
    fn binomial_p_value_matches_exact_values() {
        assert_eq!(ab_binomial_p_value(0, 0), 1.0);
        assert_eq!(ab_binomial_p_value(0, 10), 1.0);
        assert_eq!(ab_binomial_p_value(11, 10), 0.0);

        // 5/10: C(10,5..10) = 638 / 1024 = 0.623046875
        let p_5_10 = ab_binomial_p_value(5, 10);
        assert!((p_5_10 - 0.623_046_875).abs() < 1e-12, "got {p_5_10}");

        // 8/10: (45 + 10 + 1) / 1024 = 56 / 1024 = 0.0546875
        let p_8_10 = ab_binomial_p_value(8, 10);
        assert!((p_8_10 - 0.054_687_5).abs() < 1e-12, "got {p_8_10}");

        // 9/10: (10 + 1) / 1024 = 11 / 1024 = 0.0107421875
        let p_9_10 = ab_binomial_p_value(9, 10);
        assert!((p_9_10 - 0.010_742_187_5).abs() < 1e-12, "got {p_9_10}");

        // 10/10: 1 / 1024
        let p_10_10 = ab_binomial_p_value(10, 10);
        assert!((p_10_10 - 1.0 / 1024.0).abs() < 1e-12, "got {p_10_10}");
    }

    #[test]
    fn binomial_p_value_handles_large_trial_counts_without_overflow() {
        let p_half = ab_binomial_p_value(500, 1000);
        assert!(
            p_half.is_finite() && p_half > 0.49 && p_half < 0.54,
            "got {p_half}"
        );

        let p_strong = ab_binomial_p_value(560, 1000);
        assert!(
            p_strong.is_finite() && p_strong > 0.0 && p_strong < 1e-4,
            "got {p_strong}"
        );

        let p_huge = ab_binomial_p_value(2600, 5000);
        assert!(
            p_huge.is_finite() && p_huge > 0.0 && p_huge < 0.01,
            "got {p_huge}"
        );
    }

    #[test]
    fn loudness_match_calibrates_scaled_sines_and_clamps() {
        let sr = 48_000;
        let len = 48_000;
        let a = sine_wave(1_000.0, 0.5, sr, len);
        let b = sine_wave(1_000.0, 0.25, sr, len); // exactly -6.0206 dB relative to A

        let res = ab_loudness_match(&a, &b, sr);
        assert!(!res.silent);
        assert!(
            (res.diff_db - 6.0206).abs() < 0.05,
            "diff_db={}",
            res.diff_db
        );
        assert!((res.gain_trim_a_db + 6.0206).abs() < 0.05);
        assert_eq!(res.gain_trim_b_db, 0.0);
        assert!((res.linear_gain_a - 0.5).abs() < 0.01);
        assert!((res.linear_gain_b - 1.0).abs() < 1e-6);

        // Extreme +24 dB difference must clamp safely to -12 dB attenuation.
        let loud = sine_wave(1_000.0, 0.8, sr, len);
        let quiet = sine_wave(1_000.0, 0.05, sr, len);
        let clamped = ab_loudness_match(&loud, &quiet, sr);
        assert!((clamped.gain_trim_a_db + 12.0).abs() < 1e-6);
        assert_eq!(clamped.gain_trim_b_db, 0.0);
        assert!(clamped.linear_gain_a <= 1.0 && clamped.linear_gain_a >= 0.25);

        // Empty / silent input never produces NaN.
        let silent = ab_loudness_match(&[], &a, sr);
        assert!(silent.silent);
        assert_eq!(silent.linear_gain_a, 1.0);
        assert_eq!(silent.linear_gain_b, 1.0);
    }

    #[test]
    fn loudness_match_supports_non_48k_sample_rate() {
        let sr = 44_100;
        let a = sine_wave(1_000.0, 0.2, sr, 44_100);
        let b = sine_wave(1_000.0, 0.4, sr, 44_100);
        let res = ab_loudness_match(&a, &b, sr);
        assert!((res.diff_db + 6.0206).abs() < 0.05);
        assert_eq!(res.gain_trim_a_db, 0.0);
        assert!((res.gain_trim_b_db + 6.0206).abs() < 0.05);
    }

    #[test]
    fn trial_sequence_is_deterministic_balanced_and_tracks_consistency() {
        let s1 = ab_generate_trial_sequence(12, 42, 2);
        let s2 = ab_generate_trial_sequence(12, 42, 2);
        assert_eq!(s1, s2);
        assert_eq!(s1.len(), 14);

        let primary: Vec<&AbTrialSpec> = s1.iter().filter(|t| !t.is_repeat).collect();
        assert_eq!(primary.len(), 12);
        let a_count = primary
            .iter()
            .filter(|t| t.expected_slot == AbSlot::A)
            .count();
        let b_count = primary
            .iter()
            .filter(|t| t.expected_slot == AbSlot::B)
            .count();
        assert_eq!(a_count, 6);
        assert_eq!(b_count, 6);

        let repeats: Vec<&AbTrialSpec> = s1.iter().filter(|t| t.is_repeat).collect();
        assert_eq!(repeats.len(), 2);
        for rep in repeats {
            let orig = s1
                .iter()
                .find(|t| Some(t.trial_number) == rep.repeat_of_trial)
                .expect("repeat target must exist");
            assert_eq!(rep.swapped_ab, !orig.swapped_ab);
        }

        // Perfect consistent outcomes -> consistency = 1.0, proven verdict.
        let outcomes_good: Vec<AbTrialOutcome> = s1
            .iter()
            .map(|t| AbTrialOutcome {
                trial_number: t.trial_number,
                expected: t.expected_slot,
                guessed: t.expected_slot,
                is_repeat: t.is_repeat,
                repeat_of_trial: t.repeat_of_trial,
            })
            .collect();
        let summary = ab_summarize_session(&outcomes_good);
        assert_eq!(summary.wins, 14);
        assert_eq!(summary.repeat_consistency, Some(1.0));
        assert!(summary.statistically_significant_01);
        assert!(summary.verdict.contains("Statistically Proven"));
    }

    #[test]
    fn preference_solver_distinguishes_consistent_vs_contradictory_answers() {
        let consistent = vec![
            PreferenceRoundOutcome {
                axis: PreferenceAxis::SubBass,
                low_gain_db: -3.0,
                high_gain_db: 3.0,
                low_is_a: true,
                choice: PreferenceChoice::B, // picked +3 dB
                is_repeat: false,
                repeat_of_index: None,
            },
            PreferenceRoundOutcome {
                axis: PreferenceAxis::SubBass,
                low_gain_db: 1.4,
                high_gain_db: 4.6,
                low_is_a: false,
                choice: PreferenceChoice::A, // picked +4.6 dB
                is_repeat: false,
                repeat_of_index: None,
            },
            PreferenceRoundOutcome {
                axis: PreferenceAxis::SubBass,
                low_gain_db: -3.0,
                high_gain_db: 3.0,
                low_is_a: false,
                choice: PreferenceChoice::A, // flipped side, still picked +3 dB
                is_repeat: true,
                repeat_of_index: Some(0),
            },
        ];

        let profile_ok = solve_sound_profile("Consistent", &consistent, &[], 48_000);
        assert_eq!(profile_ok.consistency, Some(1.0));
        assert_eq!(profile_ok.trust, 1.0);
        assert!(!profile_ok.likely_guessing);
        assert!(!profile_ok.bands.is_empty());
        assert!(profile_ok.preamp_db <= 0.0);
        assert!(profile_ok.bands[0].gain_db > 1.5);

        // Now flip the repeat answer -> inconsistent guessing.
        let mut contradictory = consistent.clone();
        contradictory[2].choice = PreferenceChoice::B;
        let profile_bad = solve_sound_profile("Random", &contradictory, &[], 48_000);
        assert_eq!(profile_bad.consistency, Some(0.0));
        assert_eq!(profile_bad.trust, 0.3);
        assert!(profile_bad.likely_guessing);
        assert!(profile_bad.bands[0].gain_db < profile_ok.bands[0].gain_db);
    }

    #[test]
    fn preference_peq_bounds_and_clipping_safe_preamp() {
        let outcomes = vec![
            PreferenceRoundOutcome {
                axis: PreferenceAxis::SubBass,
                low_gain_db: -3.0,
                high_gain_db: 3.0,
                low_is_a: true,
                choice: PreferenceChoice::B,
                is_repeat: false,
                repeat_of_index: None,
            },
            PreferenceRoundOutcome {
                axis: PreferenceAxis::Air,
                low_gain_db: -3.0,
                high_gain_db: 3.0,
                low_is_a: true,
                choice: PreferenceChoice::B,
                is_repeat: false,
                repeat_of_index: None,
            },
        ];
        let baseline = vec![(PreferenceAxis::SubBass, 6.0), (PreferenceAxis::Air, 6.0)];
        let profile = solve_sound_profile("Bass + Air", &outcomes, &baseline, 48_000);
        for band in &profile.bands {
            assert!(band.gain_db >= -MAX_BAND_GAIN_DB && band.gain_db <= MAX_BAND_GAIN_DB);
        }
        assert!(profile.preamp_db < 0.0);

        // Peak response + preamp must stay safely at or below 0.1 dB across the band.
        for &hz in &[30.0, 60.0, 200.0, 1_000.0, 5_000.0, 12_000.0, 18_000.0] {
            let net_db = peq_response_db_at(&profile.bands, 48_000, hz) + profile.preamp_db as f64;
            assert!(net_db <= 0.15, "net_db={net_db} at {hz} Hz");
        }

        let apo = format_solved_profile_apo(&profile);
        assert!(apo.starts_with("Preamp: -"));
        assert!(apo.contains("Filter 1: ON LSC"));
        assert!(apo.contains("Filter 2: ON HSC"));
    }

    #[test]
    fn preference_plan_and_equal_loudness_matching_work() {
        let plan = build_preference_plan(PreferenceTestDepth::Standard, 12345);
        assert_eq!(plan.len(), PreferenceTestDepth::Standard.total_rounds());
        let repeats = plan.iter().filter(|x| x.is_none()).count();
        assert_eq!(repeats, PreferenceTestDepth::Standard.checks());

        let base = Vec::new();
        let boost = vec![SolvedProfileBand {
            enabled: true,
            kind: ProfileFilterKind::LowShelf,
            freq_hz: 48.0,
            gain_db: 4.0,
            q: 0.71,
        }];
        let (pa, pb) = ab_profile_equal_loudness_preamps(&boost, &base, &base, 48_000);
        // Boosted preset must receive a lower preamp so both play equally loud.
        assert!(pa < pb, "pa={pa}, pb={pb}");
    }

    #[test]
    fn clip_start_offset_respects_boundaries() {
        assert_eq!(ab_pick_random_clip_start_ms(12_000, 10_000, 99), 0);
        let start = ab_pick_random_clip_start_ms(240_000, 10_000, 99);
        assert!(start >= (240_000.0 * 0.12) as u64);
        assert!(start <= (240_000.0 * 0.85) as u64 - 10_000);
        assert_eq!(start, ab_pick_random_clip_start_ms(240_000, 10_000, 99));
    }
}
