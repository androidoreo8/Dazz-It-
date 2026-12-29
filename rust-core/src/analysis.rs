//! Pure audio analysis, STFT spectrogram, and delay-matched excerpt alignment.
//!
//! Clean-room Rust implementation using public DSP formulas:
//! - Onset-flux autocorrelation BPM estimator with Gaussian tempo prior
//! - Signed Goertzel 12-pitch-class chroma + Krumhansl-Schmuckler Camelot key detection
//! - Approximate ITU-R BS.1770-4 K-weighted LUFS, RMS, peak, crest factor, and DR estimate
//! - Hann-windowed STFT spectral profile and compact quantized spectrogram (`realfft`)
//! - Normalized FFT cross-correlation delay matcher (`rustfft`)

use std::f32::consts::PI as PI_F32;
use std::f64::consts::PI as PI_F64;

use realfft::RealFftPlanner;
use rustfft::num_complex::Complex;
use rustfft::FftPlanner;
use serde::{Deserialize, Serialize};

const MIN_FLOOR_DB: f32 = -120.0;
const SPECTROGRAM_FLOOR_DB: f32 = -96.0;
const SPECTROGRAM_MIN_FREQ_HZ: f32 = 20.0;
const MAX_SPECTROGRAM_COLUMNS: usize = 256;
const MIN_FFT_SIZE: usize = 512;
const MAX_FFT_SIZE: usize = 2048;

const DELAY_MIN_OVERLAP: usize = 64;
const DELAY_MIN_CORRELATION: f64 = 0.65;
const DELAY_MIN_VARIANCE: f64 = 1e-12;
const DELAY_MAX_WINDOW_SAMPLES: usize = 65_536;

/// Krumhansl-Schmuckler major pitch-class profile (public music-theory constants).
const KS_MAJOR_RAW: [f32; 12] = [
    6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88,
];

/// Krumhansl-Schmuckler minor pitch-class profile (public music-theory constants).
const KS_MINOR_RAW: [f32; 12] = [
    6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17,
];

/// Pitch class (C=0..B=11) -> Camelot wheel number for major (`B`) keys.
const MAJOR_CAMELOT: [u8; 12] = [8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1];

/// Pitch class (C=0..B=11) -> Camelot wheel number for minor (`A`) keys.
const MINOR_CAMELOT: [u8; 12] = [5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10];

/// Normalized band energy ratios and summary frequency statistics.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SpectralProfile {
    /// Energy ratio in 20–60 Hz.
    pub sub_bass_ratio: f32,
    /// Energy ratio in 60–250 Hz.
    pub bass_ratio: f32,
    /// Energy ratio in 250–500 Hz.
    pub low_mid_ratio: f32,
    /// Energy ratio in 500–2000 Hz.
    pub mid_ratio: f32,
    /// Energy ratio in 2000–6000 Hz.
    pub high_mid_ratio: f32,
    /// Energy ratio in 6000 Hz–Nyquist.
    pub air_ratio: f32,
    /// Magnitude-weighted spectral centroid in Hz.
    pub centroid_hz: f32,
    /// Frequency below which 85% of total spectral energy resides, in Hz.
    pub rolloff_85_hz: f32,
}

impl Default for SpectralProfile {
    fn default() -> Self {
        Self {
            sub_bass_ratio: 0.0,
            bass_ratio: 0.0,
            low_mid_ratio: 0.0,
            mid_ratio: 0.0,
            high_mid_ratio: 0.0,
            air_ratio: 0.0,
            centroid_hz: 0.0,
            rolloff_85_hz: 0.0,
        }
    }
}

/// Extracted musical, loudness, dynamic, and spectral features for a PCM window.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PcmAnalysis {
    pub bpm: f32,
    pub first_beat_offset_ms: f32,
    pub bpm_confidence: f32,
    pub camelot_key: Option<String>,
    pub key_confidence: f32,
    pub rms_db: f32,
    pub integrated_lufs: f32,
    pub peak_dbfs: f32,
    pub crest_factor_db: f32,
    pub dynamic_range_estimate: f32,
    pub spectral: SpectralProfile,
}

impl Default for PcmAnalysis {
    fn default() -> Self {
        Self {
            bpm: 0.0,
            first_beat_offset_ms: 0.0,
            bpm_confidence: 0.0,
            camelot_key: None,
            key_confidence: 0.0,
            rms_db: MIN_FLOOR_DB,
            integrated_lufs: MIN_FLOOR_DB,
            peak_dbfs: MIN_FLOOR_DB,
            crest_factor_db: 0.0,
            dynamic_range_estimate: 0.0,
            spectral: SpectralProfile::default(),
        }
    }
}

/// Compact quantized STFT spectrogram (`col * bins + bin`).
///
/// Each byte maps linearly from `[floor_db, 0.0]` dBFS to `[0, 255]`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SpectrogramResult {
    pub columns: usize,
    pub bins: usize,
    pub fft_size: usize,
    pub sample_rate: u32,
    pub min_freq_hz: f32,
    pub max_freq_hz: f32,
    pub floor_db: f32,
    pub linear_bins: bool,
    pub data: Vec<u8>,
}

impl SpectrogramResult {
    /// Returns the quantized value (`0..=255`) at `(col, bin)`, or `0` if out of bounds.
    pub fn get(&self, col: usize, bin: usize) -> u8 {
        if col >= self.columns || bin >= self.bins {
            return 0;
        }
        self.data.get(col * self.bins + bin).copied().unwrap_or(0)
    }

    /// Returns the approximate center frequency in Hz for `bin`.
    pub fn bin_freq_hz(&self, bin: usize) -> f32 {
        if self.bins == 0 {
            return 0.0;
        }
        let clamped = bin.min(self.bins - 1);
        if self.linear_bins {
            return clamped as f32 * self.sample_rate as f32 / self.fft_size.max(1) as f32;
        }
        if self.bins == 1 {
            return self.min_freq_hz;
        }
        let ratio = (self.max_freq_hz / self.min_freq_hz.max(1.0)).max(1.0);
        let frac = clamped as f32 / (self.bins - 1) as f32;
        self.min_freq_hz * ratio.powf(frac)
    }

    /// Converts a quantized byte back to dBFS in `[floor_db, 0.0]`.
    pub fn byte_to_db(&self, value: u8) -> f32 {
        self.floor_db + (value as f32 / 255.0) * (0.0 - self.floor_db)
    }
}

/// Result of cross-correlating two mono excerpts for constant time offset.
///
/// Positive `offset_samples` means `b` is late relative to `a` (skip `start_b`
/// samples from `b`, or `start_a` samples from `a` when negative).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DelayMatchResult {
    pub offset_samples: i32,
    pub delay_ms: f32,
    pub correlation: f32,
    pub reliable: bool,
    pub start_a: usize,
    pub start_b: usize,
}

impl Default for DelayMatchResult {
    fn default() -> Self {
        Self {
            offset_samples: 0,
            delay_ms: 0.0,
            correlation: 0.0,
            reliable: false,
            start_a: 0,
            start_b: 0,
        }
    }
}

/// Two mono excerpts trimmed to their overlapping region without altering sample values.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AlignedExcerpts {
    pub a: Vec<f32>,
    pub b: Vec<f32>,
    pub delay_match: DelayMatchResult,
}

/// Extracts BPM, Camelot key, loudness/dynamics, and spectral profile from interleaved `f32` PCM.
pub fn analyze_pcm_window(samples: &[f32], sample_rate: u32, channels: usize) -> PcmAnalysis {
    if samples.is_empty() || sample_rate == 0 || channels == 0 {
        return PcmAnalysis::default();
    }
    let frames = samples.len() / channels;
    if frames == 0 {
        return PcmAnalysis::default();
    }

    let mono = downmix_to_mono(samples, channels);
    let (rms_db, peak_dbfs, crest_factor_db, dynamic_range_estimate) = compute_dynamics(&mono);
    let integrated_lufs = compute_approx_lufs(samples, sample_rate, channels);
    let (bpm, first_beat_offset_ms, bpm_confidence) = estimate_bpm(&mono, sample_rate);
    let (camelot_key, key_confidence) = detect_camelot_key(&mono, sample_rate);
    let spectral = compute_spectral_profile(&mono, sample_rate);

    PcmAnalysis {
        bpm,
        first_beat_offset_ms,
        bpm_confidence,
        camelot_key,
        key_confidence,
        rms_db,
        integrated_lufs,
        peak_dbfs,
        crest_factor_db,
        dynamic_range_estimate,
        spectral,
    }
}

/// Computes a compact quantized STFT spectrogram using `realfft` with Hann windowing.
///
/// - `fft_size` is clamped to a power of two in `512..=2048`.
/// - `max_columns` is clamped to `1..=256`.
/// - When `freq_bins >= fft_size / 2 + 1`, linear FFT bins are emitted directly;
///   otherwise bins are logarithmically spaced between `20 Hz` and Nyquist.
pub fn compute_spectrogram(
    samples: &[f32],
    sample_rate: u32,
    channels: usize,
    fft_size: usize,
    max_columns: usize,
    freq_bins: usize,
) -> SpectrogramResult {
    let clamped_fft = clamp_fft_size(fft_size);
    let half_bins = clamped_fft / 2 + 1;
    let sr = sample_rate.max(8_000);
    let nyquist = (sr as f32 * 0.5).max(4_000.0);
    let columns = max_columns.clamp(1, MAX_SPECTROGRAM_COLUMNS);
    let bins = freq_bins.clamp(1, half_bins);
    let linear_bins = bins == half_bins;

    if samples.is_empty() || channels == 0 {
        return SpectrogramResult {
            columns: 0,
            bins,
            fft_size: clamped_fft,
            sample_rate: sr,
            min_freq_hz: if linear_bins {
                0.0
            } else {
                SPECTROGRAM_MIN_FREQ_HZ
            },
            max_freq_hz: nyquist,
            floor_db: SPECTROGRAM_FLOOR_DB,
            linear_bins,
            data: Vec::new(),
        };
    }

    let mono = downmix_to_mono(samples, channels);
    if mono.is_empty() {
        return SpectrogramResult {
            columns: 0,
            bins,
            fft_size: clamped_fft,
            sample_rate: sr,
            min_freq_hz: if linear_bins {
                0.0
            } else {
                SPECTROGRAM_MIN_FREQ_HZ
            },
            max_freq_hz: nyquist,
            floor_db: SPECTROGRAM_FLOOR_DB,
            linear_bins,
            data: Vec::new(),
        };
    }

    let window = hann_window(clamped_fft);
    let mut planner = RealFftPlanner::<f32>::new();
    let r2c = planner.plan_fft_forward(clamped_fft);
    let mut input = r2c.make_input_vec();
    let mut spectrum = r2c.make_output_vec();
    let mut scratch = r2c.make_scratch_vec();
    let mut mag_db = vec![SPECTROGRAM_FLOOR_DB; half_bins];
    let mut data = vec![0u8; columns * bins];

    let norm = clamped_fft as f32 * 0.25;
    let max_start = mono.len().saturating_sub(clamped_fft);
    let min_f = SPECTROGRAM_MIN_FREQ_HZ.min(nyquist * 0.5);

    for col in 0..columns {
        let start = if columns == 1 {
            0
        } else {
            ((col as f64 / (columns - 1) as f64) * max_start as f64).round() as usize
        }
        .min(max_start);

        for (i, dst) in input.iter_mut().enumerate() {
            let s = mono.get(start + i).copied().unwrap_or(0.0);
            *dst = s * window[i];
        }

        if r2c
            .process_with_scratch(&mut input, &mut spectrum, &mut scratch)
            .is_err()
        {
            continue;
        }

        for (k, c) in spectrum.iter().enumerate() {
            let mag = c.norm() / norm;
            mag_db[k] = if !mag.is_finite() || mag <= 1e-7 {
                SPECTROGRAM_FLOOR_DB
            } else {
                (20.0 * mag.log10()).clamp(SPECTROGRAM_FLOOR_DB, 0.0)
            };
        }

        let col_offset = col * bins;
        if linear_bins {
            for (b, &db) in mag_db.iter().enumerate() {
                data[col_offset + b] = quantize_db(db, SPECTROGRAM_FLOOR_DB);
            }
        } else {
            map_log_bins_quantized(
                &mag_db,
                sr,
                clamped_fft,
                min_f,
                nyquist,
                bins,
                SPECTROGRAM_FLOOR_DB,
                &mut data[col_offset..col_offset + bins],
            );
        }
    }

    SpectrogramResult {
        columns,
        bins,
        fft_size: clamped_fft,
        sample_rate: sr,
        min_freq_hz: if linear_bins { 0.0 } else { min_f },
        max_freq_hz: nyquist,
        floor_db: SPECTROGRAM_FLOOR_DB,
        linear_bins,
        data,
    }
}

/// Estimates the constant sample offset between two mono excerpts using normalized FFT
/// cross-correlation (`rustfft`).
///
/// Searches `[-lag, +lag]` where `lag` is capped by `max_lag_samples`, half the analysis window,
/// and the requirement that at least half of the shorter excerpt overlaps.
pub fn match_excerpt_delay(
    a: &[f32],
    b: &[f32],
    sample_rate: u32,
    max_lag_samples: usize,
) -> DelayMatchResult {
    let shorter = a.len().min(b.len());
    if sample_rate == 0 || shorter < DELAY_MIN_OVERLAP {
        return DelayMatchResult::default();
    }

    let min_keep = DELAY_MIN_OVERLAP.max(shorter / 2);
    let max_valid_lag = shorter.saturating_sub(min_keep);
    let n = shorter.min(DELAY_MAX_WINDOW_SAMPLES);
    let lag = max_lag_samples.min(max_valid_lag).min(n / 2);

    let size = (n + lag).max(2).next_power_of_two();
    let mut buf_a = vec![Complex::new(0.0f32, 0.0f32); size];
    let mut buf_b = vec![Complex::new(0.0f32, 0.0f32); size];

    for (dst, &s) in buf_a.iter_mut().zip(a.iter().take(n)) {
        dst.re = if s.is_finite() { s } else { 0.0 };
    }
    for (dst, &s) in buf_b.iter_mut().zip(b.iter().take(n)) {
        dst.re = if s.is_finite() { s } else { 0.0 };
    }

    let mut planner = FftPlanner::<f32>::new();
    let fwd = planner.plan_fft_forward(size);
    let inv = planner.plan_fft_inverse(size);

    fwd.process(&mut buf_a);
    fwd.process(&mut buf_b);

    // Cross-power spectrum: conj(A) * B so inverse FFT gives sum_t a[t] * b[t + lag].
    for (ca, cb) in buf_a.iter_mut().zip(buf_b.iter()) {
        *ca = ca.conj() * *cb;
    }
    inv.process(&mut buf_a);

    let inv_size = 1.0f64 / size as f64;
    let mut best_score = 0.0f64;
    let mut best_shift = 0i32;

    for &sign in &[1i32, -1i32] {
        let (x, y) = if sign > 0 { (a, b) } else { (b, a) };
        let mut sx = 0.0f64;
        let mut sy = 0.0f64;
        let mut xx = 0.0f64;
        let mut yy = 0.0f64;

        for i in 0..n {
            let u = finite_f64(x[i]);
            let v = finite_f64(y[i]);
            sx += u;
            sy += v;
            xx += u * u;
            yy += v * v;
        }

        for (offset, &y_off) in y.iter().enumerate().take(lag + 1) {
            let count = n - offset;
            if count == 0 {
                break;
            }
            let count_f = count as f64;
            let vx = xx - sx * sx / count_f;
            let vy = yy - sy * sy / count_f;
            if vx > DELAY_MIN_VARIANCE * count_f && vy > DELAY_MIN_VARIANCE * count_f {
                let idx = if sign > 0 {
                    offset
                } else {
                    (size - offset) & (size - 1)
                };
                let dot = buf_a[idx].re as f64 * inv_size;
                let score = ((dot - sx * sy / count_f) / (vx * vy).sqrt()).clamp(-1.0, 1.0);
                if score.is_finite()
                    && (score > best_score + 1e-6
                        || ((score - best_score).abs() <= 1e-6
                            && (offset as i32) < best_shift.abs()))
                {
                    best_score = score;
                    best_shift = sign * offset as i32;
                }
            }

            if offset < lag {
                let u = finite_f64(x[count - 1]);
                let v = finite_f64(y_off);
                sx -= u;
                sy -= v;
                xx -= u * u;
                yy -= v * v;
            }
        }
    }

    let reliable = best_score.is_finite() && best_score >= DELAY_MIN_CORRELATION;
    let offset_samples = if reliable { best_shift } else { 0 };
    let delay_ms = offset_samples as f32 * 1000.0 / sample_rate as f32;
    let start_a = (-offset_samples).max(0) as usize;
    let start_b = offset_samples.max(0) as usize;

    DelayMatchResult {
        offset_samples,
        delay_ms,
        correlation: if best_score.is_finite() {
            best_score as f32
        } else {
            0.0
        },
        reliable,
        start_a,
        start_b,
    }
}

/// Aligns two mono excerpts by trimming only non-overlapping ends.
///
/// Sample amplitudes and loudness are preserved unmodified.
pub fn align_excerpts(
    a: &[f32],
    b: &[f32],
    sample_rate: u32,
    max_lag_samples: usize,
) -> AlignedExcerpts {
    let delay_match = match_excerpt_delay(a, b, sample_rate, max_lag_samples);
    let len_a = a.len().saturating_sub(delay_match.start_a);
    let len_b = b.len().saturating_sub(delay_match.start_b);
    let len = len_a.min(len_b);

    AlignedExcerpts {
        a: a[delay_match.start_a..delay_match.start_a + len].to_vec(),
        b: b[delay_match.start_b..delay_match.start_b + len].to_vec(),
        delay_match,
    }
}

// ---------------------------------------------------------------------------
// Internal helpers
// ---------------------------------------------------------------------------

fn finite_f64(s: f32) -> f64 {
    if s.is_finite() {
        s as f64
    } else {
        0.0
    }
}

fn downmix_to_mono(samples: &[f32], channels: usize) -> Vec<f32> {
    if channels == 0 {
        return Vec::new();
    }
    if channels == 1 {
        return samples
            .iter()
            .map(|&s| if s.is_finite() { s } else { 0.0 })
            .collect();
    }
    if channels == 2 {
        let (pairs, _) = samples.as_chunks::<2>();
        return pairs
            .iter()
            .map(|&[l, r]| {
                let l = if l.is_finite() { l } else { 0.0 };
                let r = if r.is_finite() { r } else { 0.0 };
                0.5 * (l + r)
            })
            .collect();
    }
    let inv_ch = 1.0 / channels as f32;
    samples
        .chunks_exact(channels)
        .map(|frame| {
            frame
                .iter()
                .map(|&s| if s.is_finite() { s } else { 0.0 })
                .sum::<f32>()
                * inv_ch
        })
        .collect()
}

fn linear_to_db(linear: f64) -> f32 {
    if !linear.is_finite() || linear <= 1e-6 {
        MIN_FLOOR_DB
    } else {
        (20.0 * linear.log10()).clamp(MIN_FLOOR_DB as f64, 12.0) as f32
    }
}

fn compute_dynamics(mono: &[f32]) -> (f32, f32, f32, f32) {
    if mono.is_empty() {
        return (MIN_FLOOR_DB, MIN_FLOOR_DB, 0.0, 0.0);
    }
    let mut sum_sq = 0.0f64;
    let mut peak = 0.0f64;
    for &s in mono {
        let v = finite_f64(s);
        let a = v.abs();
        if a > peak {
            peak = a;
        }
        sum_sq += v * v;
    }
    let rms = (sum_sq / mono.len() as f64).sqrt();
    let rms_db = linear_to_db(rms);
    let peak_dbfs = linear_to_db(peak);
    if peak <= 1e-6 {
        return (MIN_FLOOR_DB, MIN_FLOOR_DB, 0.0, 0.0);
    }
    let crest_db = (peak_dbfs - rms_db).max(0.0);
    let dr_est = (crest_db * 0.72).clamp(1.0, 24.0);
    (rms_db, peak_dbfs, crest_db, dr_est)
}

#[derive(Clone, Copy)]
struct Biquad {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
    z1: f64,
    z2: f64,
}

impl Biquad {
    fn process(&mut self, x: f64) -> f64 {
        let y = self.b0 * x + self.z1;
        self.z1 = self.b1 * x - self.a1 * y + self.z2;
        self.z2 = self.b2 * x - self.a2 * y;
        y
    }
}

/// ITU-R BS.1770-4 K-weighting Stage 1 (pre-filter high-shelf) + Stage 2 (RLB high-pass).
fn make_k_weighting_filters(sample_rate: u32) -> (Biquad, Biquad) {
    let fs = sample_rate.max(8_000) as f64;

    // Stage 1: acoustic head model high-shelf (+3.9998 dB @ ~1681.97 Hz)
    let f0_shelf = 1_681.974_450_955_533;
    let g_db = 3.999_843_853_973_347;
    let q_shelf = 0.707_175_236_955_419_6;
    let k1 = (PI_F64 * f0_shelf / fs).tan();
    let vh = 10.0f64.powf(g_db / 20.0);
    let vb = vh.powf(0.499_666_774_154_541_6);
    let a0_1 = 1.0 + k1 / q_shelf + k1 * k1;
    let shelf = Biquad {
        b0: (vh + vb * k1 / q_shelf + k1 * k1) / a0_1,
        b1: 2.0 * (k1 * k1 - vh) / a0_1,
        b2: (vh - vb * k1 / q_shelf + k1 * k1) / a0_1,
        a1: 2.0 * (k1 * k1 - 1.0) / a0_1,
        a2: (1.0 - k1 / q_shelf + k1 * k1) / a0_1,
        z1: 0.0,
        z2: 0.0,
    };

    // Stage 2: RLB high-pass (~38.135 Hz)
    let f0_hp = 38.135_470_876_024_44;
    let q_hp = 0.500_327_037_323_877_3;
    let k2 = (PI_F64 * f0_hp / fs).tan();
    let a0_2 = 1.0 + k2 / q_hp + k2 * k2;
    let hp = Biquad {
        b0: 1.0 / a0_2,
        b1: -2.0 / a0_2,
        b2: 1.0 / a0_2,
        a1: 2.0 * (k2 * k2 - 1.0) / a0_2,
        a2: (1.0 - k2 / q_hp + k2 * k2) / a0_2,
        z1: 0.0,
        z2: 0.0,
    };

    (shelf, hp)
}

fn compute_approx_lufs(samples: &[f32], sample_rate: u32, channels: usize) -> f32 {
    let frames = samples.len() / channels;
    if frames == 0 || sample_rate == 0 {
        return MIN_FLOOR_DB;
    }

    let (base_shelf, base_hp) = make_k_weighting_filters(sample_rate);
    let mut shelves = vec![base_shelf; channels];
    let mut hps = vec![base_hp; channels];

    // Weight channels per BS.1770 (L/R/C = 1.0, Ls/Rs = 1.41, LFE omitted if > 3 ch).
    let channel_weight = |ch: usize| -> f64 {
        if channels <= 3 {
            1.0
        } else if ch == 3 {
            0.0
        } else if ch == 4 || ch == 5 {
            1.41
        } else {
            1.0
        }
    };

    let mut weighted_energy = vec![0.0f64; frames];
    for (f, frame) in samples.chunks_exact(channels).enumerate() {
        let mut frame_sum = 0.0f64;
        for (ch, &s) in frame.iter().enumerate() {
            let y1 = shelves[ch].process(finite_f64(s));
            let y2 = hps[ch].process(y1);
            frame_sum += channel_weight(ch) * y2 * y2;
        }
        weighted_energy[f] = frame_sum;
    }

    let block_frames = (sample_rate as usize * 4) / 10; // 400 ms
    let hop_frames = (sample_rate as usize) / 10; // 100 ms (75% overlap)

    if frames < block_frames || hop_frames == 0 {
        let mean_sq = weighted_energy.iter().sum::<f64>() / frames as f64;
        return energy_to_lufs(mean_sq);
    }

    // Prefix sums for O(1) sliding 400 ms block mean energy.
    let mut prefix = Vec::with_capacity(frames + 1);
    prefix.push(0.0f64);
    for &e in &weighted_energy {
        prefix.push(prefix.last().copied().unwrap_or(0.0) + e);
    }

    let mut block_energies = Vec::new();
    let mut start = 0usize;
    while start + block_frames <= frames {
        let e = (prefix[start + block_frames] - prefix[start]) / block_frames as f64;
        if energy_to_lufs(e) >= -70.0 {
            block_energies.push(e);
        }
        start += hop_frames;
    }

    if block_energies.is_empty() {
        let mean_sq = weighted_energy.iter().sum::<f64>() / frames as f64;
        return energy_to_lufs(mean_sq);
    }

    let mean_gated = block_energies.iter().sum::<f64>() / block_energies.len() as f64;
    let rel_threshold_lufs = energy_to_lufs(mean_gated) - 10.0;
    let mut rel_sum = 0.0f64;
    let mut rel_count = 0usize;
    for &e in &block_energies {
        if energy_to_lufs(e) >= rel_threshold_lufs {
            rel_sum += e;
            rel_count += 1;
        }
    }
    let final_energy = if rel_count > 0 {
        rel_sum / rel_count as f64
    } else {
        mean_gated
    };
    energy_to_lufs(final_energy)
}

fn energy_to_lufs(mean_sq: f64) -> f32 {
    if !mean_sq.is_finite() || mean_sq <= 1e-12 {
        MIN_FLOOR_DB
    } else {
        (-0.691 + 10.0 * mean_sq.log10()).clamp(MIN_FLOOR_DB as f64, 12.0) as f32
    }
}

fn estimate_bpm(mono: &[f32], sample_rate: u32) -> (f32, f32, f32) {
    let hop_frames = (sample_rate / 100).max(1) as usize; // 10 ms hop -> 100 Hz envelope
    let max_hops = 1_800usize; // up to 18 s
    let available_hops = (mono.len() / hop_frames).min(max_hops);
    if available_hops < 200 {
        return (0.0, 0.0, 0.0);
    }

    let mut env = Vec::with_capacity(available_hops);
    for h in 0..available_hops {
        let start = h * hop_frames;
        let slice = &mono[start..start + hop_frames];
        let sq: f64 = slice.iter().map(|&s| finite_f64(s).powi(2)).sum();
        env.push((sq / hop_frames as f64).sqrt() as f32);
    }

    let mut flux = vec![0.0f32; available_hops];
    for i in 1..available_hops {
        let d = env[i] - env[i - 1];
        if d > 0.0 {
            flux[i] = d;
        }
    }

    let power: f64 =
        flux.iter().map(|&v| (v as f64) * (v as f64)).sum::<f64>() / available_hops as f64;
    if power <= 1e-12 {
        return (0.0, 0.0, 0.0);
    }

    let min_lag = 33usize; // ~182 BPM
    let max_lag = 86usize.min(available_hops.saturating_sub(1)); // ~70 BPM
    if min_lag >= max_lag {
        return (0.0, 0.0, 0.0);
    }

    let mut best_lag = 50usize;
    let mut best_score = -1.0f64;

    for lag in min_lag..=max_lag {
        let count = available_hops - lag;
        let mut sum = 0.0f64;
        for i in 0..count {
            sum += flux[i] as f64 * flux[i + lag] as f64;
        }
        let norm = sum / count.max(1) as f64;
        let bpm_cand = 6_000.0 / lag as f64;
        let diff = bpm_cand - 122.0;
        let prior = 1.0 + 0.12 * (-(diff * diff) / (2.0 * 36.0 * 36.0)).exp();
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
    let rounded_bpm = (bpm * 10.0).round() / 10.0;

    let beat_period_hops = (6_000.0 / rounded_bpm).round().clamp(25.0, 100.0) as usize;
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
    let first_beat_offset_ms = ((best_phase * 10) % (beat_period_hops * 10)) as f32;
    let confidence = (best_score / power.max(1e-10)).clamp(0.0, 1.0) as f32;

    (rounded_bpm, first_beat_offset_ms, confidence)
}

fn detect_camelot_key(mono: &[f32], sample_rate: u32) -> (Option<String>, f32) {
    if mono.len() < (sample_rate / 10).max(64) as usize || sample_rate == 0 {
        return (None, 0.0);
    }

    // Signed Goertzel recurrence over 36 semitones (C3..B5) with phase carried across blocks.
    // Downsample so effective rate stays ~4 kHz (Nyquist ~2 kHz, above B5 = 987.77 Hz).
    const NUM_BINS: usize = 36;
    let stride = (sample_rate / 4_000).max(1) as usize;
    let sr_f = sample_rate as f64;
    let mut coeff = [0.0f64; NUM_BINS];
    for (bin, c) in coeff.iter_mut().enumerate() {
        let hz = 130.8128 * 2.0f64.powf(bin as f64 / 12.0);
        *c = 2.0 * (2.0 * PI_F64 * hz * stride as f64 / sr_f).cos();
    }

    let mut chroma = [0.0f64; 12];
    let mut prev = [0.0f64; NUM_BINS];
    let mut older = [0.0f64; NUM_BINS];
    let mut downsample = 0.0f64;
    let mut decimated_count = 0usize;
    let window_decimated = ((sample_rate as usize / stride) * 3) / 10; // ~300 ms
    let flush_every = window_decimated.max(64);
    let max_samples = mono.len().min(sample_rate as usize * 18);

    for (idx, &s) in mono.iter().take(max_samples).enumerate() {
        downsample += finite_f64(s);
        if (idx + 1) % stride == 0 {
            let x_in = downsample / stride as f64;
            downsample = 0.0;
            for bin in 0..NUM_BINS {
                let next = x_in + coeff[bin] * prev[bin] - older[bin];
                older[bin] = prev[bin];
                prev[bin] = next;
            }
            decimated_count += 1;
            if decimated_count.is_multiple_of(flush_every) {
                for bin in 0..NUM_BINS {
                    let x = prev[bin];
                    let y = older[bin];
                    let p = (x * x + y * y - coeff[bin] * x * y).max(0.0);
                    chroma[bin % 12] += p;
                }
                prev = [0.0; NUM_BINS];
                older = [0.0; NUM_BINS];
            }
        }
    }

    // Flush any remaining partial window so short clips still accumulate chroma energy.
    if !decimated_count.is_multiple_of(flush_every) {
        for bin in 0..NUM_BINS {
            let x = prev[bin];
            let y = older[bin];
            let p = (x * x + y * y - coeff[bin] * x * y).max(0.0);
            chroma[bin % 12] += p;
        }
    }

    ks_correlate_camelot(&chroma)
}

fn center_and_normalize_12(values: [f32; 12]) -> [f32; 12] {
    let mean = values.iter().sum::<f32>() / 12.0;
    let norm = values
        .iter()
        .map(|&v| {
            let d = (v - mean) as f64;
            d * d
        })
        .sum::<f64>()
        .sqrt() as f32;
    if norm < 1e-6 {
        return [0.0; 12];
    }
    let mut out = [0.0f32; 12];
    for (o, &v) in out.iter_mut().zip(values.iter()) {
        *o = (v - mean) / norm;
    }
    out
}

fn ks_correlate_camelot(chroma: &[f64; 12]) -> (Option<String>, f32) {
    let sum: f64 = chroma.iter().sum();
    if !sum.is_finite() || sum <= 1e-6 {
        return (None, 0.0);
    }

    let major = center_and_normalize_12(KS_MAJOR_RAW);
    let minor = center_and_normalize_12(KS_MINOR_RAW);

    let mut raw_c = [0.0f32; 12];
    for (dst, &v) in raw_c.iter_mut().zip(chroma.iter()) {
        *dst = (v / sum) as f32;
    }
    let norm = center_and_normalize_12(raw_c);

    let mut best_score = f32::NEG_INFINITY;
    let mut runner_up = f32::NEG_INFINITY;
    let mut best_key: Option<(u8, char)> = None;

    for root in 0..12 {
        let mut maj = 0.0f32;
        let mut min = 0.0f32;
        for i in 0..12 {
            let c = norm[(root + i) % 12];
            maj += c * major[i];
            min += c * minor[i];
        }
        for (is_minor, score) in [(false, maj), (true, min)] {
            if score > best_score {
                runner_up = best_score;
                best_score = score;
                best_key = Some(if is_minor {
                    (MINOR_CAMELOT[root], 'A')
                } else {
                    (MAJOR_CAMELOT[root], 'B')
                });
            } else if score > runner_up {
                runner_up = score;
            }
        }
    }

    if best_score <= 0.2 || best_score - runner_up <= 1e-5 {
        return (None, 0.0);
    }
    let confidence = ((best_score - runner_up) * 4.0).clamp(0.0, 1.0);
    let key_str = best_key.map(|(num, mode)| format!("{num}{mode}"));
    (key_str, confidence)
}

fn compute_spectral_profile(mono: &[f32], sample_rate: u32) -> SpectralProfile {
    if mono.is_empty() || sample_rate == 0 {
        return SpectralProfile::default();
    }

    let fft_size = if mono.len() >= 2048 {
        2048
    } else if mono.len() >= 1024 {
        1024
    } else if mono.len() >= 512 {
        512
    } else {
        mono.len().next_power_of_two().max(64)
    };
    let half = fft_size / 2 + 1;
    let window = hann_window(fft_size);

    let mut planner = RealFftPlanner::<f32>::new();
    let r2c = planner.plan_fft_forward(fft_size);
    let mut input = r2c.make_input_vec();
    let mut spectrum = r2c.make_output_vec();
    let mut scratch = r2c.make_scratch_vec();

    let mut avg_power = vec![0.0f64; half];
    let mut avg_mag = vec![0.0f64; half];
    let max_start = mono.len().saturating_sub(fft_size);
    let frames = if max_start == 0 { 1 } else { 16 };

    for idx in 0..frames {
        let start = if frames == 1 {
            0
        } else {
            ((idx as f64 / (frames - 1) as f64) * max_start as f64).round() as usize
        }
        .min(max_start);

        for (i, dst) in input.iter_mut().enumerate() {
            let s = mono.get(start + i).copied().unwrap_or(0.0);
            *dst = s * window[i];
        }

        if r2c
            .process_with_scratch(&mut input, &mut spectrum, &mut scratch)
            .is_err()
        {
            continue;
        }

        for (k, c) in spectrum.iter().enumerate() {
            let m = c.norm() as f64;
            avg_mag[k] += m;
            avg_power[k] += m * m;
        }
    }

    let bin_hz = sample_rate as f64 / fft_size as f64;
    let mut sub_bass = 0.0f64;
    let mut bass = 0.0f64;
    let mut low_mid = 0.0f64;
    let mut mid = 0.0f64;
    let mut high_mid = 0.0f64;
    let mut air = 0.0f64;
    let mut total_power = 0.0f64;
    let mut mag_sum = 0.0f64;
    let mut weighted_freq = 0.0f64;

    for (k, (&pow, &mag)) in avg_power.iter().zip(avg_mag.iter()).enumerate() {
        let f = k as f64 * bin_hz;
        if f >= 20.0 {
            total_power += pow;
            mag_sum += mag;
            weighted_freq += f * mag;
        }
        if (20.0..60.0).contains(&f) {
            sub_bass += pow;
        } else if (60.0..250.0).contains(&f) {
            bass += pow;
        } else if (250.0..500.0).contains(&f) {
            low_mid += pow;
        } else if (500.0..2_000.0).contains(&f) {
            mid += pow;
        } else if (2_000.0..6_000.0).contains(&f) {
            high_mid += pow;
        } else if f >= 6_000.0 {
            air += pow;
        }
    }

    if total_power <= 1e-18 {
        return SpectralProfile::default();
    }

    let band_sum = (sub_bass + bass + low_mid + mid + high_mid + air).max(1e-18);
    let centroid_hz = if mag_sum > 1e-18 {
        (weighted_freq / mag_sum) as f32
    } else {
        0.0
    };

    let target = total_power * 0.85;
    let mut cum = 0.0f64;
    let mut rolloff_hz = (sample_rate as f32) * 0.5;
    for (k, &pow) in avg_power.iter().enumerate() {
        let f = k as f64 * bin_hz;
        if f < 20.0 {
            continue;
        }
        cum += pow;
        if cum >= target {
            rolloff_hz = f as f32;
            break;
        }
    }

    SpectralProfile {
        sub_bass_ratio: (sub_bass / band_sum) as f32,
        bass_ratio: (bass / band_sum) as f32,
        low_mid_ratio: (low_mid / band_sum) as f32,
        mid_ratio: (mid / band_sum) as f32,
        high_mid_ratio: (high_mid / band_sum) as f32,
        air_ratio: (air / band_sum) as f32,
        centroid_hz,
        rolloff_85_hz: rolloff_hz,
    }
}

fn clamp_fft_size(requested: usize) -> usize {
    if requested <= MIN_FFT_SIZE {
        MIN_FFT_SIZE
    } else if requested >= MAX_FFT_SIZE {
        MAX_FFT_SIZE
    } else {
        requested
            .next_power_of_two()
            .clamp(MIN_FFT_SIZE, MAX_FFT_SIZE)
    }
}

fn hann_window(size: usize) -> Vec<f32> {
    if size <= 1 {
        return vec![1.0; size];
    }
    let denom = (size - 1) as f32;
    (0..size)
        .map(|i| 0.5 * (1.0 - (2.0 * PI_F32 * i as f32 / denom).cos()))
        .collect()
}

fn quantize_db(db: f32, floor_db: f32) -> u8 {
    let norm = ((db - floor_db) / (0.0 - floor_db)).clamp(0.0, 1.0);
    (norm * 255.0).round() as u8
}

#[allow(clippy::too_many_arguments)]
fn map_log_bins_quantized(
    mag_db: &[f32],
    sample_rate: u32,
    fft_size: usize,
    min_freq_hz: f32,
    max_freq_hz: f32,
    bins: usize,
    floor_db: f32,
    out: &mut [u8],
) {
    let half = mag_db.len().saturating_sub(1);
    let log_ratio = (max_freq_hz / min_freq_hz.max(1.0)).max(1.0).ln();
    let hz_to_bin = fft_size as f32 / sample_rate as f32;

    for (b, dst) in out.iter_mut().enumerate().take(bins) {
        let f0 = min_freq_hz * (log_ratio * (b as f32 / bins as f32)).exp();
        let f1 = min_freq_hz * (log_ratio * ((b + 1) as f32 / bins as f32)).exp();
        let k0 = (f0 * hz_to_bin).floor() as usize;
        let k1 = (f1 * hz_to_bin).ceil() as usize;

        let db = if k1 <= k0 {
            let pos = (f0 * hz_to_bin).clamp(0.0, half as f32);
            let i0 = pos.floor() as usize;
            let i1 = (i0 + 1).min(half);
            let frac = pos - i0 as f32;
            mag_db[i0] * (1.0 - frac) + mag_db[i1] * frac
        } else {
            let lo = k0.min(half);
            let hi = k1.min(half);
            mag_db[lo..=hi].iter().copied().fold(floor_db, f32::max)
        };
        *dst = quantize_db(db, floor_db);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sine_wave(freq_hz: f32, sample_rate: u32, num_samples: usize, amplitude: f32) -> Vec<f32> {
        (0..num_samples)
            .map(|i| amplitude * (2.0 * PI_F32 * freq_hz * i as f32 / sample_rate as f32).sin())
            .collect()
    }

    #[test]
    fn bpm_recovers_120_bpm_click_train() {
        let sr = 44_100u32;
        let duration_secs = 8usize;
        let mut pcm = vec![0.0f32; sr as usize * duration_secs];
        let beat_samples = sr as usize / 2; // 120 BPM = 0.5 s per beat
        let click_len = sr as usize / 50; // 20 ms decaying click

        let mut start = 0usize;
        while start + click_len < pcm.len() {
            for i in 0..click_len {
                let env = (-(i as f32) / (sr as f32 * 0.004)).exp();
                pcm[start + i] = env * 0.9 * (2.0 * PI_F32 * 1_000.0 * i as f32 / sr as f32).sin();
            }
            start += beat_samples;
        }

        let res = analyze_pcm_window(&pcm, sr, 1);
        assert!(
            (res.bpm - 120.0).abs() <= 2.5,
            "expected ~120 BPM, got {}",
            res.bpm
        );
        assert!(
            res.bpm_confidence > 0.1,
            "expected positive BPM confidence, got {}",
            res.bpm_confidence
        );
    }

    #[test]
    fn key_detection_c_major_triad_and_a440() {
        let sr = 48_000u32;
        let n = sr as usize * 3;
        // C4 (261.63), E4 (329.63), G4 (392.00)
        let triad: Vec<f32> = (0..n)
            .map(|i| {
                let t = i as f32 / sr as f32;
                0.3 * ((2.0 * PI_F32 * 261.6256 * t).sin()
                    + (2.0 * PI_F32 * 329.6276 * t).sin()
                    + (2.0 * PI_F32 * 391.9954 * t).sin())
            })
            .collect();
        let res = analyze_pcm_window(&triad, sr, 1);
        assert_eq!(
            res.camelot_key.as_deref(),
            Some("8B"),
            "expected C major (8B), got {:?} (conf={})",
            res.camelot_key,
            res.key_confidence
        );
        assert!(res.key_confidence > 0.1);

        // Pure A440 should map strongly to an A-rooted key (11B = A major or 8A = A minor)
        let a440 = sine_wave(440.0, sr, n, 0.5);
        let a_res = analyze_pcm_window(&a440, sr, 1);
        assert!(
            matches!(a_res.camelot_key.as_deref(), Some("11B") | Some("8A")),
            "expected A440 to detect 11B or 8A, got {:?}",
            a_res.camelot_key
        );
    }

    #[test]
    fn dynamics_match_known_sine_wave() {
        let sr = 48_000u32;
        let amp = 0.5f32;
        let pcm = sine_wave(1_000.0, sr, sr as usize, amp);
        let res = analyze_pcm_window(&pcm, sr, 1);

        let expected_peak = 20.0 * amp.log10(); // -6.0206 dBFS
        let expected_rms = 20.0 * (amp / 2.0f32.sqrt()).log10(); // -9.0309 dBFS
        assert!(
            (res.peak_dbfs - expected_peak).abs() < 0.05,
            "peak={}, expected={}",
            res.peak_dbfs,
            expected_peak
        );
        assert!(
            (res.rms_db - expected_rms).abs() < 0.05,
            "rms={}, expected={}",
            res.rms_db,
            expected_rms
        );
        assert!(
            (res.crest_factor_db - 3.0103).abs() < 0.05,
            "crest={}",
            res.crest_factor_db
        );
        assert!(res.integrated_lufs.is_finite() && res.integrated_lufs > -20.0);
        assert!(res.dynamic_range_estimate >= 1.0 && res.dynamic_range_estimate <= 24.0);
        assert!((res.spectral.centroid_hz - 1_000.0).abs() < 60.0);
        assert!(res.spectral.mid_ratio > 0.9);
    }

    #[test]
    fn spectrogram_peaks_at_1khz() {
        let sr = 48_000u32;
        let pcm = sine_wave(1_000.0, sr, 8_192, 0.8);

        // Linear-bin mode
        let lin = compute_spectrogram(&pcm, sr, 1, 1024, 8, 513);
        assert_eq!(lin.columns, 8);
        assert_eq!(lin.bins, 513);
        assert!(lin.linear_bins);
        let peak_bin = (0..lin.bins)
            .max_by_key(|&b| lin.get(4, b))
            .expect("non-empty bins");
        let peak_hz = lin.bin_freq_hz(peak_bin);
        assert!(
            (peak_hz - 1_000.0).abs() < 60.0,
            "expected linear peak near 1000 Hz, got {} Hz (bin {})",
            peak_hz,
            peak_bin
        );

        // Compact log-bin mode
        let log_spec = compute_spectrogram(&pcm, sr, 1, 1024, 16, 64);
        assert_eq!(log_spec.columns, 16);
        assert_eq!(log_spec.bins, 64);
        assert!(!log_spec.linear_bins);
        let peak_log_bin = (0..log_spec.bins)
            .max_by_key(|&b| log_spec.get(8, b))
            .expect("non-empty bins");
        let peak_log_hz = log_spec.bin_freq_hz(peak_log_bin);
        assert!(
            (peak_log_hz - 1_000.0).abs() < 200.0,
            "expected log peak near 1000 Hz, got {} Hz (bin {})",
            peak_log_hz,
            peak_log_bin
        );
    }

    #[test]
    fn delay_matcher_recovers_exact_offsets_and_rejects_silence() {
        let sr = 48_000u32;
        let len = 8_192usize;
        // Deterministic pseudo-random wideband signal so lag peak is unique.
        let mut state = 0x1234_5678_9abc_def0u64;
        let mut next_sample = || -> f32 {
            state ^= state << 13;
            state ^= state >> 7;
            state ^= state << 17;
            ((state as u32) as f32 / u32::MAX as f32) * 2.0 - 1.0
        };
        let signal: Vec<f32> = (0..len + 128).map(|_| next_sample()).collect();

        for &shift in &[0i32, 23i32, -41i32] {
            let (a, b) = if shift >= 0 {
                let s = shift as usize;
                (&signal[s..s + len], &signal[0..len])
            } else {
                let s = (-shift) as usize;
                (&signal[0..len], &signal[s..s + len])
            };
            let m = match_excerpt_delay(a, b, sr, 256);
            assert!(m.reliable, "shift={shift} should be reliable: {m:?}");
            assert_eq!(m.offset_samples, shift, "mismatch for shift={shift}: {m:?}");
            assert!(m.correlation > 0.99);

            let aligned = align_excerpts(a, b, sr, 256);
            assert_eq!(aligned.a.len(), aligned.b.len());
            assert!(aligned.a.len() >= len - shift.unsigned_abs() as usize);
            let max_diff = aligned
                .a
                .iter()
                .zip(aligned.b.iter())
                .map(|(x, y)| (x - y).abs())
                .fold(0.0f32, f32::max);
            assert!(max_diff < 1e-6, "aligned buffers differed by {max_diff}");
        }

        // Silence rejection
        let silence = vec![0.0f32; 4_096];
        let s_res = match_excerpt_delay(&silence, &silence, sr, 256);
        assert!(!s_res.reliable);
        assert_eq!(s_res.offset_samples, 0);
        assert_eq!(s_res.correlation, 0.0);
    }
}
