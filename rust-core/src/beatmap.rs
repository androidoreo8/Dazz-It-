//! Deterministic authentic osu!-style beatmap analyzer, generator, and auto-play simulator.
//!
//! Strictly read-only: accepts decoded mono PCM samples (or track metadata fallback when PCM
//! is unavailable) and NEVER touches or modifies audio playback or `fidelity.rs`.

use rand_chacha::rand_core::{RngCore, SeedableRng};
use rand_chacha::ChaCha8Rng;
use realfft::RealFftPlanner;
use std::f32::consts::PI;

pub const PLAYFIELD_WIDTH: f32 = 512.0;
pub const PLAYFIELD_HEIGHT: f32 = 384.0;
pub const SAFE_MIN_X: f32 = 48.0;
pub const SAFE_MAX_X: f32 = 464.0;
pub const SAFE_MIN_Y: f32 = 48.0;
pub const SAFE_MAX_Y: f32 = 336.0;
pub const STACK_OFFSET_PX: f32 = -3.0;
pub const COMBO_COLOR_COUNT: u8 = 4;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum BeatmapObjectKind {
    Circle,
    Slider,
    Spinner,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum BeatmapSliderKind {
    Linear,
    PerfectCircle,
    Bezier,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum BeatmapPatternKind {
    Flow,
    Jump,
    Burst,
    Stream,
    Kickslider,
    SustainSlider,
    Stack,
    Spinner,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum PhraseMode {
    MelodicCalm,
    Balanced,
    PercussiveFlow,
    Climax,
}

#[derive(Default)]
struct PhraseStats {
    count: usize,
    sum_energy: f32,
    sum_sub: f32,
    sum_mid: f32,
    sum_high: f32,
    sum_sustain_ratio: f32,
    fast_count: usize,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct BeatmapPoint {
    pub x: f32,
    pub y: f32,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct AudioOnset {
    pub time_ms: u64,
    pub subdivision: u8, // 1, 2, 3, 4, 6
    pub sub_bass_strength: f32,
    pub mid_strength: f32,
    pub high_strength: f32,
    pub sustain_ms: u32,
    pub energy_norm: f32,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct AudioAnalysisProfile {
    pub bpm: f32,
    pub beat_offset_ms: u64,
    pub duration_ms: u64,
    pub energy_windows: Vec<f32>,
    pub onsets: Vec<AudioOnset>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct CompiledHitObject {
    pub id: u32,
    pub kind: BeatmapObjectKind,
    pub slider_kind: BeatmapSliderKind,
    pub pattern_kind: BeatmapPatternKind,
    pub time_ms: u64,
    pub end_time_ms: u64,
    pub x: f32,
    pub y: f32,
    pub end_x: f32,
    pub end_y: f32,
    pub repeats: u8,
    pub stack_depth: u8,
    pub combo_number: u16,
    pub combo_color_index: u8,
    pub new_combo: bool,
    pub slider_points: Vec<BeatmapPoint>,
    pub pixel_length: f32,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct CursorKeyframe {
    pub time_ms: u64,
    pub x: f32,
    pub y: f32,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct CompiledBeatmap {
    pub seed_hash: u64,
    pub bpm: f32,
    pub approach_rate: f32,
    pub circle_size: f32,
    pub circle_radius_px: f32,
    pub preempt_ms: u64,
    pub fade_in_ms: u64,
    pub duration_ms: u64,
    pub objects: Vec<CompiledHitObject>,
    pub cursor_keyframes: Vec<CursorKeyframe>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct VisibleHitObjectState {
    pub id: u32,
    pub kind: BeatmapObjectKind,
    pub pattern_kind: BeatmapPatternKind,
    pub x: f32,
    pub y: f32,
    pub end_x: f32,
    pub end_y: f32,
    pub repeats: u8,
    pub combo_number: u16,
    pub combo_color_index: u8,
    pub approach_progress: f32, // 1.0 (far) -> 0.0 (at hit)
    pub opacity: f32,
    pub hit_progress: f32, // 0.0 before hit, 0..1 while active/slider
    pub slider_ball: Option<BeatmapPoint>,
    pub slider_active: bool,
    pub show_reverse_end: bool,
    pub slider_points: Vec<BeatmapPoint>,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct HitRippleState {
    pub x: f32,
    pub y: f32,
    pub combo_color_index: u8,
    pub age: f32, // 0..1
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct BeatmapFrameState {
    pub effective_time_ms: i64,
    pub circle_radius_px: f32,
    pub cursor_x: f32,
    pub cursor_y: f32,
    pub cursor_trail: Vec<BeatmapPoint>,
    pub visible_objects: Vec<VisibleHitObjectState>,
    pub ripples: Vec<HitRippleState>,
    pub combo_count: u32,
}

#[inline]
pub fn circle_radius_for_cs(cs: f32) -> f32 {
    (54.4 - 4.48 * cs.clamp(0.0, 10.0)).clamp(12.0, 44.0)
}

#[inline]
pub fn preempt_ms_for_ar(ar: f32) -> u64 {
    let clamped = ar.clamp(0.0, 11.0);
    let ms = if clamped < 5.0 {
        1200.0 + 600.0 * (5.0 - clamped) / 5.0
    } else if clamped > 5.0 {
        1200.0 - 750.0 * (clamped - 5.0) / 5.0
    } else {
        1200.0
    };
    ms.round().max(300.0) as u64
}

#[inline]
pub fn fade_in_ms_for_ar(ar: f32) -> u64 {
    let clamped = ar.clamp(0.0, 11.0);
    let ms = if clamped < 5.0 {
        800.0 + 400.0 * (5.0 - clamped) / 5.0
    } else if clamped > 5.0 {
        800.0 - 500.0 * (clamped - 5.0) / 5.0
    } else {
        800.0
    };
    ms.round().clamp(180.0, preempt_ms_for_ar(ar) as f32) as u64
}

/// Stable FNV-1a 64-bit hash used to deterministically seed ChaCha8 per track.
pub fn compute_seed_hash(track_key: &str, duration_ms: u64, audio_fingerprint: u64) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for b in track_key.as_bytes() {
        hash ^= *b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash ^= duration_ms;
    hash = hash.wrapping_mul(0x100000001b3);
    hash ^= audio_fingerprint;
    hash = hash.wrapping_mul(0x100000001b3);
    hash
}

fn rng_f32(rng: &mut ChaCha8Rng) -> f32 {
    (rng.next_u32() as f64 / u32::MAX as f64) as f32
}

fn clamp_playfield(x: f32, y: f32, radius: f32) -> (f32, f32) {
    let pad = (radius * 0.55).clamp(8.0, 30.0);
    let min_x = (SAFE_MIN_X + pad * 0.25).min(PLAYFIELD_WIDTH * 0.45);
    let max_x = (SAFE_MAX_X - pad * 0.25).max(PLAYFIELD_WIDTH * 0.55);
    let min_y = (SAFE_MIN_Y + pad * 0.25).min(PLAYFIELD_HEIGHT * 0.45);
    let max_y = (SAFE_MAX_Y - pad * 0.25).max(PLAYFIELD_HEIGHT * 0.55);
    (x.clamp(min_x, max_x), y.clamp(min_y, max_y))
}

/// Multi-band FFT spectral flux audio analysis pipeline (`realfft` / `rustfft`).
pub fn analyze_audio(
    samples_mono: &[f32],
    sample_rate: u32,
    fallback_bpm: f32,
    duration_ms: u64,
) -> AudioAnalysisProfile {
    let sr = sample_rate.max(8_000) as f32;
    let total_ms = if duration_ms > 0 {
        duration_ms
    } else {
        ((samples_mono.len() as f64 / sr as f64) * 1000.0).round() as u64
    };
    let safe_duration = total_ms.clamp(10_000, 3_600_000);

    if samples_mono.len() < 2048 {
        return synthesize_fallback_analysis(fallback_bpm.clamp(50.0, 200.0), safe_duration);
    }

    let fft_size = if sr >= 64_000.0 { 2048 } else { 1024 };
    let hop = fft_size / 4;
    let mut planner = RealFftPlanner::<f32>::new();
    let r2c = planner.plan_fft_forward(fft_size);
    let mut input = r2c.make_input_vec();
    let mut spectrum = r2c.make_output_vec();

    let window: Vec<f32> = (0..fft_size)
        .map(|i| 0.5 * (1.0 - (2.0 * PI * i as f32 / (fft_size - 1) as f32).cos()))
        .collect();

    let bin_hz = sr / fft_size as f32;
    let sub_lo = ((20.0 / bin_hz).floor() as usize).max(1);
    let sub_hi = ((150.0 / bin_hz).round() as usize).clamp(sub_lo + 1, spectrum.len() - 4);
    let body_hi = ((400.0 / bin_hz).round() as usize).clamp(sub_hi + 1, spectrum.len() - 3);
    let mid_hi = ((2_500.0 / bin_hz).round() as usize).clamp(body_hi + 1, spectrum.len() - 2);
    let crack_hi = ((6_000.0 / bin_hz).round() as usize).clamp(mid_hi + 1, spectrum.len() - 1);
    let high_hi = ((16_000.0 / bin_hz).round() as usize).clamp(crack_hi + 1, spectrum.len());

    let frame_count = (samples_mono.len() - fft_size) / hop + 1;
    let mut prev_mag = vec![0.0f32; spectrum.len()];
    let mut flux_sub = Vec::with_capacity(frame_count);
    let mut flux_body = Vec::with_capacity(frame_count);
    let mut flux_mid = Vec::with_capacity(frame_count);
    let mut flux_crack = Vec::with_capacity(frame_count);
    let mut flux_air = Vec::with_capacity(frame_count);
    let mut frame_flatness = Vec::with_capacity(frame_count);
    let mut frame_rms = Vec::with_capacity(frame_count);

    for f in 0..frame_count {
        let start = f * hop;
        let mut sq = 0.0f32;
        for i in 0..fft_size {
            let s = samples_mono[start + i];
            sq += s * s;
            input[i] = s * window[i];
        }
        frame_rms.push((sq / fft_size as f32).sqrt());

        if r2c.process(&mut input, &mut spectrum).is_err() {
            flux_sub.push(0.0);
            flux_body.push(0.0);
            flux_mid.push(0.0);
            flux_crack.push(0.0);
            flux_air.push(0.0);
            frame_flatness.push(0.5);
            continue;
        }

        let mut fs = 0.0f32;
        let mut fb = 0.0f32;
        let mut fm = 0.0f32;
        let mut fc = 0.0f32;
        let mut fa = 0.0f32;
        let mut sum_log = 0.0f32;
        let mut sum_mag = 0.0f32;
        let mut count_bins = 0usize;
        for (bin, c) in spectrum.iter().enumerate() {
            let mag = (c.re * c.re + c.im * c.im).sqrt();
            let diff = (mag - prev_mag[bin]).max(0.0);
            prev_mag[bin] = mag;
            if bin >= sub_lo && bin < high_hi {
                sum_log += (mag + 1e-9).ln();
                sum_mag += mag;
                count_bins += 1;
            }
            if bin >= sub_lo && bin < sub_hi {
                fs += diff;
            } else if bin >= sub_hi && bin < body_hi {
                fb += diff;
            } else if bin >= body_hi && bin < mid_hi {
                fm += diff;
            } else if bin >= mid_hi && bin < crack_hi {
                fc += diff;
            } else if bin >= crack_hi && bin < high_hi {
                fa += diff;
            }
        }
        let flatness = if count_bins > 0 {
            let geo = (sum_log / count_bins as f32).exp();
            let arith = sum_mag / count_bins as f32 + 1e-9;
            (geo / arith).clamp(0.0, 1.0)
        } else {
            0.5
        };
        flux_sub.push(fs);
        flux_body.push(fb);
        flux_mid.push(fm);
        flux_crack.push(fc);
        flux_air.push(fa);
        frame_flatness.push(flatness);
    }

    normalize_vec(&mut flux_sub);
    normalize_vec(&mut flux_body);
    normalize_vec(&mut flux_mid);
    normalize_vec(&mut flux_crack);
    normalize_vec(&mut flux_air);
    normalize_vec(&mut frame_rms);

    let hop_ms = (hop as f32 / sr) * 1000.0;
    let combined_flux: Vec<f32> = (0..frame_count)
        .map(|i| {
            let mid_comb = flux_body[i] * 0.35 + flux_mid[i] * 0.65;
            let high_comb = flux_crack[i] * 0.60 + flux_air[i] * 0.40;
            let perc_boost = 0.85 + 0.30 * frame_flatness[i];
            (flux_sub[i] * 0.45 + mid_comb * 0.35 + high_comb * 0.20) * perc_boost
        })
        .collect();

    let bpm = estimate_bpm_autocorr(&combined_flux, hop_ms, fallback_bpm.clamp(50.0, 200.0));
    let beat_ms = 60_000.0 / bpm;
    let (beat_offset_ms, allow_ternary) =
        estimate_beat_offset_and_meter(&combined_flux, &flux_sub, hop_ms, beat_ms);

    // 4-bar energy segmentation windows with Foote checkerboard novelty sharpening
    let bar_ms = beat_ms * 4.0;
    let seg_frames = ((bar_ms * 4.0) / hop_ms).round().max(1.0) as usize;
    let mut energy_windows = Vec::new();
    let mut win_features: Vec<[f32; 4]> = Vec::new();
    let mut idx = 0usize;
    while idx < frame_rms.len() {
        let end = (idx + seg_frames).min(frame_rms.len());
        let len = (end - idx).max(1) as f32;
        let avg_rms = frame_rms[idx..end].iter().sum::<f32>() / len;
        let avg_sub = flux_sub[idx..end].iter().sum::<f32>() / len;
        let avg_mid = flux_mid[idx..end].iter().sum::<f32>() / len;
        let avg_flat = frame_flatness[idx..end].iter().sum::<f32>() / len;
        energy_windows.push(avg_rms.clamp(0.0, 1.0));
        win_features.push([avg_rms, avg_sub, avg_mid, avg_flat]);
        idx = end;
    }
    if energy_windows.is_empty() {
        energy_windows.push(0.5);
    } else if win_features.len() >= 4 {
        let novelty = compute_section_novelty(&win_features);
        for (i, &nov) in novelty.iter().enumerate() {
            if nov > 0.35 {
                let prev_e = if i > 0 {
                    energy_windows[i - 1]
                } else {
                    energy_windows[i]
                };
                let delta = energy_windows[i] - prev_e;
                energy_windows[i] = (energy_windows[i] + delta * nov * 0.25).clamp(0.0, 1.0);
            }
        }
    }

    // Peak picking with adaptive threshold & phase-aligned gated subdivision snapping
    let mut onsets = Vec::new();
    let min_gap_frames = ((beat_ms / 6.0) / hop_ms).round().max(2.0) as usize;
    let mut last_pick = 0usize;
    for i in 2..frame_count.saturating_sub(2) {
        if i < last_pick + min_gap_frames {
            continue;
        }
        let local_lo = i.saturating_sub(16);
        let local_hi = (i + 16).min(frame_count);
        let local_mean =
            combined_flux[local_lo..local_hi].iter().sum::<f32>() / (local_hi - local_lo) as f32;
        let val = combined_flux[i];
        let is_peak = val > combined_flux[i - 1]
            && val >= combined_flux[i + 1]
            && val > (local_mean * 1.42 + 0.08);
        if !is_peak {
            continue;
        }
        last_pick = i;
        let raw_ms = i as f32 * hop_ms;
        let (snapped_ms, sub) =
            snap_to_subdivision_gated(raw_ms, beat_offset_ms, beat_ms, allow_ternary);

        // Estimate sustain length while energy remains >= 38% of onset peak
        let peak_rms = frame_rms[i].max(0.05);
        let thresh = peak_rms * 0.38;
        let mut sustain_frames = 1usize;
        while i + sustain_frames < frame_rms.len()
            && sustain_frames < ((beat_ms * 4.0) / hop_ms) as usize
            && frame_rms[i + sustain_frames] >= thresh
        {
            sustain_frames += 1;
        }
        let sustain_ms = (sustain_frames as f32 * hop_ms).round() as u32;
        let win_idx = (i / seg_frames).min(energy_windows.len() - 1);
        let mid_strength = (flux_body[i] * 0.35 + flux_mid[i] * 0.65).clamp(0.0, 1.0);
        let high_strength = (flux_crack[i] * 0.60 + flux_air[i] * 0.40).clamp(0.0, 1.0);

        onsets.push(AudioOnset {
            time_ms: snapped_ms,
            subdivision: sub,
            sub_bass_strength: flux_sub[i],
            mid_strength,
            high_strength,
            sustain_ms,
            energy_norm: energy_windows[win_idx],
        });
    }

    if onsets.len() < 4 {
        return synthesize_fallback_analysis(bpm, safe_duration);
    }

    AudioAnalysisProfile {
        bpm,
        beat_offset_ms,
        duration_ms: safe_duration,
        energy_windows,
        onsets,
    }
}

fn normalize_vec(v: &mut [f32]) {
    let max_val = v.iter().copied().fold(0.0f32, f32::max);
    if max_val > 1e-6 {
        for x in v.iter_mut() {
            *x = (*x / max_val).clamp(0.0, 1.0);
        }
    }
}

fn estimate_bpm_autocorr(flux: &[f32], hop_ms: f32, fallback_bpm: f32) -> f32 {
    if flux.len() < 32 || hop_ms <= 0.1 {
        return fallback_bpm;
    }
    let min_lag = (166.7 / hop_ms).round().max(1.0) as usize; // 360 BPM
    let max_lag = (1333.3 / hop_ms).round().min((flux.len() / 2) as f32) as usize; // 45 BPM
    if min_lag >= max_lag {
        return fallback_bpm;
    }
    let mut best_lag = min_lag;
    let mut best_score = -1.0f32;
    let mut best_raw = 0.0f32;
    for lag in min_lag..=max_lag {
        let mut sum = 0.0f32;
        let len = flux.len() - lag;
        for i in 0..len {
            sum += flux[i] * flux[i + lag];
        }
        let raw = sum / len.max(1) as f32;
        let cand_bpm = 60_000.0 / (lag as f32 * hop_ms);
        // Gentle log-Gaussian prior around fallback BPM without crushing 200-360 BPM genres.
        let oct_diff = (cand_bpm.max(1.0) / fallback_bpm.max(1.0)).log2();
        let prior = (-0.5 * (oct_diff / 0.95).powi(2)).exp();
        let score = raw * (0.65 + 0.35 * prior);
        if score > best_score {
            best_score = score;
            best_lag = lag;
            best_raw = raw;
        }
    }
    // Anti-half-time octave verification: promote 2x BPM across DnB, Hardcore, Metal, and Speedcore.
    let half_lag = best_lag / 2;
    if half_lag >= min_lag {
        let double_bpm = 60_000.0 / (half_lag as f32 * hop_ms);
        if (96.0..=340.0).contains(&double_bpm) {
            let mut sum = 0.0f32;
            let len = flux.len() - half_lag;
            for i in 0..len {
                sum += flux[i] * flux[i + half_lag];
            }
            let half_raw = sum / len.max(1) as f32;
            if half_raw >= best_raw * 0.64 {
                best_lag = half_lag;
            }
        }
    }
    (60_000.0 / (best_lag as f32 * hop_ms)).clamp(45.0, 360.0)
}

fn estimate_beat_offset_and_meter(
    combined_flux: &[f32],
    flux_sub: &[f32],
    hop_ms: f32,
    beat_ms: f32,
) -> (u64, bool) {
    if combined_flux.is_empty() || beat_ms <= 10.0 || hop_ms <= 0.1 {
        return (0, false);
    }
    const BINS: usize = 64;
    let mut hist = [0.0f32; BINS];
    for (i, &val) in combined_flux.iter().enumerate() {
        let t_ms = i as f32 * hop_ms;
        let phase = (t_ms / beat_ms).fract();
        let bin = ((phase * BINS as f32).floor() as usize).min(BINS - 1);
        hist[bin] += val;
    }
    let mut best_bin = 0usize;
    let mut best_val = -1.0f32;
    for (b, &v) in hist.iter().enumerate() {
        // Light 3-tap smoothing to avoid single-bin noise spikes.
        let left = hist[(b + BINS - 1) % BINS];
        let right = hist[(b + 1) % BINS];
        let score = left * 0.25 + v * 0.5 + right * 0.25;
        if score > best_val {
            best_val = score;
            best_bin = b;
        }
    }
    let phase_ms = (best_bin as f32 / BINS as f32) * beat_ms;

    // Score 4 possible bar downbeat shifts using sub-bass flux energy.
    let mut downbeat_scores = [0.0f32; 4];
    for (i, &sub_v) in flux_sub.iter().enumerate() {
        let t_ms = i as f32 * hop_ms;
        let rel_beats = (t_ms - phase_ms) / beat_ms;
        if rel_beats < -0.15 {
            continue;
        }
        let nearest = rel_beats.round();
        if (rel_beats - nearest).abs() <= 0.18 {
            let b_idx = (nearest.max(0.0) as usize) % 4;
            downbeat_scores[b_idx] += sub_v;
        }
    }
    let mut best_downbeat = 0usize;
    let mut best_db_score = -1.0f32;
    for (k, &s) in downbeat_scores.iter().enumerate() {
        if s > best_db_score {
            best_db_score = s;
            best_downbeat = k;
        }
    }
    let beat_offset_ms = (phase_ms + best_downbeat as f32 * beat_ms).round().max(0.0) as u64;

    // Ternary meter gate: compare 1/3 & 2/3 energy against 1/2 energy relative to peak phase.
    let bin_half = (best_bin + BINS / 2) % BINS;
    let bin_third = (best_bin + BINS / 3) % BINS;
    let bin_two_third = (best_bin + (2 * BINS) / 3) % BINS;
    let e_bin = hist[bin_half] + hist[(bin_half + 1) % BINS] + hist[(bin_half + BINS - 1) % BINS];
    let e_tri = 0.5
        * (hist[bin_third]
            + hist[(bin_third + 1) % BINS]
            + hist[(bin_third + BINS - 1) % BINS]
            + hist[bin_two_third]
            + hist[(bin_two_third + 1) % BINS]
            + hist[(bin_two_third + BINS - 1) % BINS]);
    let allow_ternary = e_tri > 1.18 * e_bin.max(1e-6);
    (beat_offset_ms, allow_ternary)
}

fn compute_section_novelty(features: &[[f32; 4]]) -> Vec<f32> {
    let n = features.len();
    let mut novelty = vec![0.0f32; n];
    if n < 4 {
        return novelty;
    }
    let sim = |a: [f32; 4], b: [f32; 4]| -> f32 {
        let dot: f32 = (0..4).map(|k| a[k] * b[k]).sum();
        let na = (0..4).map(|k| a[k] * a[k]).sum::<f32>().sqrt();
        let nb = (0..4).map(|k| b[k] * b[k]).sum::<f32>().sqrt();
        if na < 1e-6 || nb < 1e-6 {
            1.0
        } else {
            (dot / (na * nb)).clamp(0.0, 1.0)
        }
    };
    // 2x2 Foote checkerboard kernel along the diagonal.
    for i in 2..(n - 1) {
        let same_prev = sim(features[i - 2], features[i - 1]);
        let same_next = sim(features[i], features[i + 1]);
        let cross =
            0.5 * (sim(features[i - 1], features[i]) + sim(features[i - 2], features[i + 1]));
        novelty[i] = ((same_prev + same_next) * 0.5 - cross).clamp(0.0, 1.0);
    }
    normalize_vec(&mut novelty);
    novelty
}

fn snap_to_subdivision_gated(
    raw_ms: f32,
    beat_offset_ms: u64,
    beat_ms: f32,
    allow_ternary: bool,
) -> (u64, u8) {
    let offset = beat_offset_ms as f32 % beat_ms.max(1.0);
    let subs: &[u8] = if allow_ternary {
        &[1, 2, 3, 4, 6]
    } else {
        &[1, 2, 4]
    };
    let mut best_ms = raw_ms.round() as u64;
    let mut best_sub = 2u8;
    let mut best_err = f32::MAX;
    for &sub in subs {
        let step = beat_ms / sub as f32;
        let shifted = raw_ms - offset;
        let snapped = (shifted / step).round() * step + offset;
        let penalty = match sub {
            1 => 0.0,
            2 => 2.5,
            4 => 6.0,
            3 => 8.0,
            _ => 12.0,
        };
        let err = (raw_ms - snapped).abs() + penalty;
        if err < best_err {
            best_err = err;
            best_sub = sub;
            best_ms = snapped.round().max(0.0) as u64;
        }
    }
    (best_ms, best_sub)
}

fn synthesize_fallback_analysis(bpm: f32, duration_ms: u64) -> AudioAnalysisProfile {
    let beat_ms = 60_000.0 / bpm.clamp(50.0, 200.0);
    let mut onsets = Vec::new();
    let mut energy_windows = Vec::new();
    let total_beats = (duration_ms as f32 / beat_ms) as usize;
    let bars = (total_beats / 4).max(1);
    for b in 0..bars {
        let phase = (b as f32 / bars as f32) * PI * 2.0;
        energy_windows.push((0.45 + 0.42 * (phase.sin() * 0.5 + 0.5)).clamp(0.2, 0.96));
    }
    let is_melodic_slow = bpm < 96.0;
    let intro_beats = if is_melodic_slow { 8 } else { 4 };
    for beat in intro_beats..total_beats.saturating_sub(2) {
        let bar = (beat / 4).min(energy_windows.len() - 1);
        let energy = energy_windows[bar];
        let t_ms = (beat as f32 * beat_ms).round() as u64;
        let downbeat = beat.is_multiple_of(4);
        let calm_hold = is_melodic_slow && downbeat && bar % 8 == 6;
        let wants_sustain = calm_hold
            || (is_melodic_slow && (downbeat || beat.is_multiple_of(2)))
            || (!downbeat && energy < 0.62 && !beat.is_multiple_of(2));
        let sustain_ms = if calm_hold {
            (beat_ms * 2.25).round() as u32
        } else if is_melodic_slow && wants_sustain {
            (beat_ms * 1.12).round() as u32
        } else if wants_sustain {
            (beat_ms * 0.9).round() as u32
        } else {
            120
        };
        let sub_bass_strength = if is_melodic_slow && downbeat {
            0.42
        } else if is_melodic_slow {
            0.24
        } else if downbeat {
            0.88
        } else {
            0.55
        };
        let mid_strength = if is_melodic_slow {
            0.78
        } else if energy > 0.65 {
            0.7
        } else {
            0.45
        };
        let high_strength = if is_melodic_slow {
            0.16
        } else if energy > 0.72 {
            0.82
        } else {
            0.3
        };
        let energy_norm = if is_melodic_slow {
            (energy * 0.76).clamp(0.18, 0.72)
        } else {
            energy
        };
        onsets.push(AudioOnset {
            time_ms: t_ms,
            subdivision: 1,
            sub_bass_strength,
            mid_strength,
            high_strength,
            sustain_ms,
            energy_norm,
        });
        if energy > 0.55 && (!is_melodic_slow || (energy > 0.66 && !beat.is_multiple_of(2))) {
            let half_ms = ((beat as f32 + 0.5) * beat_ms).round() as u64;
            onsets.push(AudioOnset {
                time_ms: half_ms,
                subdivision: 2,
                sub_bass_strength: if is_melodic_slow { 0.18 } else { 0.35 },
                mid_strength: if is_melodic_slow { 0.72 } else { 0.68 },
                high_strength: if is_melodic_slow { 0.18 } else { 0.62 },
                sustain_ms: if is_melodic_slow {
                    (beat_ms * 0.78).round() as u32
                } else {
                    95
                },
                energy_norm: if is_melodic_slow {
                    (energy * 0.74).clamp(0.18, 0.70)
                } else {
                    energy
                },
            });
        }
        if energy > 0.80 && !is_melodic_slow && !beat.is_multiple_of(2) {
            for q in [1u32, 3u32] {
                let q_ms = ((beat as f32 + q as f32 * 0.25) * beat_ms).round() as u64;
                onsets.push(AudioOnset {
                    time_ms: q_ms,
                    subdivision: 4,
                    sub_bass_strength: 0.2,
                    mid_strength: 0.5,
                    high_strength: 0.9,
                    sustain_ms: 60,
                    energy_norm: energy,
                });
            }
        }
    }
    onsets.sort_by_key(|o| o.time_ms);
    AudioAnalysisProfile {
        bpm: bpm.clamp(50.0, 200.0),
        beat_offset_ms: 0,
        duration_ms,
        energy_windows,
        onsets,
    }
}

/// Generates a deterministic `512 × 384` osu!-style beatmap + Catmull-Rom auto-cursor path.
pub fn generate_beatmap(
    track_key: &str,
    analysis: &AudioAnalysisProfile,
    audio_fingerprint: u64,
    approach_rate: f32,
    circle_size: f32,
    density_scale: f32,
) -> CompiledBeatmap {
    let seed = compute_seed_hash(track_key, analysis.duration_ms, audio_fingerprint);
    let mut rng = ChaCha8Rng::seed_from_u64(seed);
    let ar = approach_rate.clamp(4.0, 11.0);
    let cs = circle_size.clamp(2.0, 7.0);
    let radius = circle_radius_for_cs(cs);
    let preempt_ms = preempt_ms_for_ar(ar);
    let fade_in_ms = fade_in_ms_for_ar(ar);
    let beat_ms = (60_000.0 / analysis.bpm.clamp(45.0, 360.0)).max(166.7);
    let sv_px_per_ms = (0.34 + 0.18 * density_scale.clamp(0.4, 2.2)).clamp(0.24, 0.96);
    let phrase_modes = classify_phrase_modes(&analysis.onsets, beat_ms, analysis.bpm);

    let mut objects: Vec<CompiledHitObject> = Vec::with_capacity(analysis.onsets.len());
    let golden_anchors = [
        (PLAYFIELD_WIDTH * 0.382, PLAYFIELD_HEIGHT * 0.382),
        (PLAYFIELD_WIDTH * 0.618, PLAYFIELD_HEIGHT * 0.382),
        (PLAYFIELD_WIDTH * 0.618, PLAYFIELD_HEIGHT * 0.618),
        (PLAYFIELD_WIDTH * 0.382, PLAYFIELD_HEIGHT * 0.618),
    ];
    let anchor = golden_anchors[(rng.next_u32() as usize) % golden_anchors.len()];
    let mut cur_x = anchor.0;
    let mut cur_y = anchor.1;
    let mut flow_angle = rng_f32(&mut rng) * 2.0 * PI;
    let mut spin_sign = if rng_f32(&mut rng) < 0.5 {
        1.0f32
    } else {
        -1.0f32
    };
    let mut combo_num = 1u16;
    let mut combo_color = 0u8;
    let mut last_end_ms = 0u64;
    let mut last_beat_bucket = 0u64;
    let mut stack_depth = 0u8;
    let mut consecutive_fast = 0usize;
    let mut id_counter = 0u32;

    for (idx, onset) in analysis.onsets.iter().enumerate() {
        let min_gap = if onset.subdivision >= 4 {
            if density_scale >= 1.6 {
                25
            } else {
                38
            }
        } else {
            50
        };
        if onset.time_ms < last_end_ms + min_gap && !objects.is_empty() {
            continue;
        }
        let dt_ms = if let Some(prev) = objects.last() {
            onset.time_ms.saturating_sub(prev.end_time_ms).max(30)
        } else {
            beat_ms.round() as u64
        };
        let beat_bucket = (onset.time_ms as f32 / (beat_ms * 4.0)) as u64;
        let is_new_phrase = idx == 0 || beat_bucket != last_beat_bucket;
        if is_new_phrase {
            last_beat_bucket = beat_bucket;
            if idx > 0 {
                combo_num = 1;
                combo_color = (combo_color + 1) % COMBO_COLOR_COUNT;
                // Mirror/flip rotational flow on phrase boundaries for balanced geometry
                if beat_bucket.is_multiple_of(2) {
                    spin_sign = -spin_sign;
                }
            }
        }

        let is_fast = dt_ms as f32 <= beat_ms * 0.34 || onset.subdivision >= 4;
        consecutive_fast = if is_fast { consecutive_fast + 1 } else { 0 };

        let phrase_mode = phrase_modes
            .get(&beat_bucket)
            .copied()
            .unwrap_or(PhraseMode::Balanced);

        // Peak climax spinner or serene calm break spinner
        let last_spinner_end = objects
            .iter()
            .rev()
            .find(|o| o.kind == BeatmapObjectKind::Spinner)
            .map(|o| o.end_time_ms);
        let allow_peak_spinner = last_spinner_end
            .map(|end| onset.time_ms > end + 24_000)
            .unwrap_or(onset.time_ms > 20_000);
        let allow_calm_spinner = last_spinner_end
            .map(|end| onset.time_ms > end + 22_000)
            .unwrap_or(onset.time_ms > 18_000);
        let wants_peak_spinner = allow_peak_spinner
            && onset.energy_norm > 0.86
            && onset.sustain_ms as f32 >= beat_ms * 1.8
            && onset.time_ms + (beat_ms * 3.0) as u64 <= analysis.duration_ms;
        let wants_calm_spinner = allow_calm_spinner
            && phrase_mode == PhraseMode::MelodicCalm
            && onset.energy_norm < 0.68
            && onset.mid_strength >= 0.42
            && onset.sustain_ms as f32 >= beat_ms * 2.0
            && onset.time_ms + (beat_ms * 2.6) as u64 <= analysis.duration_ms;
        if wants_peak_spinner || wants_calm_spinner {
            let dur = (beat_ms * 2.5).clamp(1100.0, 2200.0) as u64;
            objects.push(CompiledHitObject {
                id: id_counter,
                kind: BeatmapObjectKind::Spinner,
                slider_kind: BeatmapSliderKind::Linear,
                pattern_kind: BeatmapPatternKind::Spinner,
                time_ms: onset.time_ms,
                end_time_ms: onset.time_ms + dur,
                x: PLAYFIELD_WIDTH * 0.5,
                y: PLAYFIELD_HEIGHT * 0.5,
                end_x: PLAYFIELD_WIDTH * 0.5,
                end_y: PLAYFIELD_HEIGHT * 0.5,
                repeats: 1,
                stack_depth: 0,
                combo_number: 1,
                combo_color_index: combo_color,
                new_combo: true,
                slider_points: Vec::new(),
                pixel_length: 0.0,
            });
            id_counter += 1;
            last_end_ms = onset.time_ms + dur;
            cur_x = PLAYFIELD_WIDTH * 0.5;
            cur_y = PLAYFIELD_HEIGHT * 0.5;
            combo_num = 1;
            combo_color = (combo_color + 1) % COMBO_COLOR_COUNT;
            continue;
        }

        // Stack detection when same subdivision repeats softly on quiet non-melodic phrase
        let prev_pattern = objects.last().map(|o| o.pattern_kind);
        let is_stack = phrase_mode != PhraseMode::MelodicCalm
            && onset.subdivision <= 2
            && onset.energy_norm < 0.58
            && dt_ms as f32 >= beat_ms * 0.45
            && dt_ms as f32 <= beat_ms * 0.65
            && rng_f32(&mut rng) < 0.22
            && stack_depth < 4
            && prev_pattern == Some(BeatmapPatternKind::Flow);

        let mode_spacing = match phrase_mode {
            PhraseMode::MelodicCalm => 0.86,
            PhraseMode::Balanced => 1.0,
            PhraseMode::PercussiveFlow => 1.08,
            PhraseMode::Climax => 1.22,
        };
        let spacing_mult =
            (0.16 + onset.energy_norm * 0.26) * density_scale.clamp(0.5, 1.5) * mode_spacing;
        let mut next_x;
        let mut next_y;
        let pattern_kind;

        if is_stack {
            stack_depth += 1;
            next_x = cur_x + STACK_OFFSET_PX;
            next_y = cur_y + STACK_OFFSET_PX;
            pattern_kind = BeatmapPatternKind::Stack;
        } else {
            stack_depth = 0;
            let allow_jump = phrase_mode != PhraseMode::MelodicCalm
                && ((phrase_mode == PhraseMode::Climax
                    && onset.energy_norm > 0.66
                    && dt_ms as f32 >= beat_ms * 0.38)
                    || (phrase_mode == PhraseMode::PercussiveFlow
                        && onset.energy_norm > 0.60
                        && onset.sub_bass_strength > 0.42
                        && dt_ms as f32 >= beat_ms * 0.40)
                    || (onset.energy_norm > 0.70
                        && dt_ms as f32 >= beat_ms * 0.42
                        && onset.sub_bass_strength > 0.48));
            let (dist, angle_delta, pkind) =
                if consecutive_fast >= 6 && phrase_mode != PhraseMode::MelodicCalm {
                    // Continuous flow or spaced stream scaled by density & energy (velocity-safe).
                    let max_stream_d = (dt_ms as f32 * 0.92).clamp(22.0, 68.0);
                    let raw_d = (20.0 + onset.energy_norm * 24.0 * density_scale.clamp(0.8, 1.9))
                        .clamp(16.0, max_stream_d);
                    (raw_d, spin_sign * 0.26, BeatmapPatternKind::Stream)
                } else if consecutive_fast >= 3 && phrase_mode != PhraseMode::MelodicCalm {
                    let max_burst_d = (dt_ms as f32 * 0.88).clamp(20.0, 56.0);
                    let raw_d = (18.0 + onset.energy_norm * 18.0 * density_scale.clamp(0.8, 1.8))
                        .clamp(15.0, max_burst_d);
                    (raw_d, spin_sign * 0.16, BeatmapPatternKind::Burst)
                } else if allow_jump {
                    // Wide acute jump (120°–172° reversal) up to 340 px for Expert+ climax.
                    let jump_boost = if phrase_mode == PhraseMode::Climax {
                        if density_scale >= 1.6 {
                            1.85
                        } else {
                            1.35
                        }
                    } else if density_scale >= 1.6 {
                        1.55
                    } else {
                        1.18
                    };
                    let rev = (120.0 + rng_f32(&mut rng) * 52.0).to_radians() * spin_sign;
                    let max_jump = (dt_ms as f32 * 2.35).clamp(140.0, 340.0);
                    let d = (dt_ms as f32 * spacing_mult * jump_boost).clamp(95.0, max_jump);
                    (d, rev, BeatmapPatternKind::Jump)
                } else if phrase_mode == PhraseMode::MelodicCalm {
                    let d = (dt_ms as f32 * spacing_mult).clamp(28.0, 128.0);
                    (
                        d,
                        spin_sign * (0.28 + rng_f32(&mut rng) * 0.34),
                        BeatmapPatternKind::Flow,
                    )
                } else {
                    let d = (dt_ms as f32 * spacing_mult).clamp(32.0, 185.0);
                    (
                        d,
                        spin_sign * (0.35 + rng_f32(&mut rng) * 0.48),
                        BeatmapPatternKind::Flow,
                    )
                };
            pattern_kind = pkind;
            flow_angle += angle_delta;
            next_x = cur_x + flow_angle.cos() * dist;
            next_y = cur_y + flow_angle.sin() * dist;
            if next_x < SAFE_MIN_X || next_x > SAFE_MAX_X {
                flow_angle = PI - flow_angle;
                next_x = cur_x + flow_angle.cos() * dist;
            }
            if next_y < SAFE_MIN_Y || next_y > SAFE_MAX_Y {
                flow_angle = -flow_angle;
                next_y = cur_y + flow_angle.sin() * dist;
            }
            let clamped = clamp_playfield(next_x, next_y, radius);
            next_x = clamped.0;
            next_y = clamped.1;
        }

        // Active vs. passive mapping contrast driven by PhraseMode
        let prev_was_slider = objects
            .last()
            .map(|o| o.kind == BeatmapObjectKind::Slider)
            .unwrap_or(false);
        let wants_kickslider = match phrase_mode {
            PhraseMode::MelodicCalm => false,
            PhraseMode::Balanced => {
                onset.sub_bass_strength > 0.65
                    && onset.subdivision <= 2
                    && onset.energy_norm > 0.55
                    && rng_f32(&mut rng) < 0.24
                    && consecutive_fast < 3
            }
            PhraseMode::PercussiveFlow | PhraseMode::Climax => {
                onset.sub_bass_strength > 0.70
                    && onset.subdivision <= 2
                    && onset.energy_norm > 0.60
                    && !prev_was_slider
                    && rng_f32(&mut rng) < 0.20
                    && consecutive_fast < 3
            }
        };
        let wants_sustain_slider = match phrase_mode {
            PhraseMode::MelodicCalm => {
                consecutive_fast < 3
                    && ((onset.sustain_ms as f32 >= beat_ms * 0.42 && onset.mid_strength > 0.24)
                        || (onset.subdivision == 1
                            && onset.sustain_ms as f32 >= beat_ms * 0.30
                            && rng_f32(&mut rng) < 0.65))
            }
            PhraseMode::Balanced => {
                onset.sustain_ms as f32 >= beat_ms * 0.52
                    && onset.mid_strength > 0.36
                    && consecutive_fast < 3
                    && (!prev_was_slider || onset.sustain_ms as f32 >= beat_ms * 0.85)
            }
            PhraseMode::PercussiveFlow => {
                onset.sustain_ms as f32 >= beat_ms * 0.78
                    && onset.mid_strength > 0.55
                    && consecutive_fast < 2
                    && !prev_was_slider
            }
            PhraseMode::Climax => {
                onset.sustain_ms as f32 >= beat_ms * 0.88
                    && onset.mid_strength > 0.58
                    && consecutive_fast < 2
                    && !prev_was_slider
            }
        };

        if wants_kickslider || wants_sustain_slider {
            let slider_dur = if wants_kickslider {
                (beat_ms * 0.42).clamp(145.0, 250.0) as u64
            } else {
                let max_beat_mult = if phrase_mode == PhraseMode::MelodicCalm {
                    1.65
                } else {
                    1.4
                };
                (onset.sustain_ms as f32).clamp(beat_ms * 0.5, beat_ms * max_beat_mult) as u64
            };
            let repeat_chance = if phrase_mode == PhraseMode::MelodicCalm
                && onset.sustain_ms as f32 >= beat_ms * 0.85
            {
                0.28
            } else {
                0.18
            };
            let repeats: u8 = if !wants_kickslider && rng_f32(&mut rng) < repeat_chance {
                2
            } else {
                1
            };
            let target_len =
                ((slider_dur / repeats as u64) as f32 * sv_px_per_ms).clamp(36.0, 175.0);
            let slider_kind = if phrase_mode == PhraseMode::MelodicCalm {
                let r = rng_f32(&mut rng);
                if r < 0.42 {
                    BeatmapSliderKind::PerfectCircle
                } else if r < 0.78 {
                    BeatmapSliderKind::Bezier
                } else {
                    BeatmapSliderKind::Linear
                }
            } else if wants_kickslider {
                BeatmapSliderKind::Linear
            } else {
                match (rng.next_u32() % 3) as u8 {
                    0 => BeatmapSliderKind::Linear,
                    1 => BeatmapSliderKind::PerfectCircle,
                    _ => BeatmapSliderKind::Bezier,
                }
            };
            let (points, exit_angle) = build_slider_polyline(
                next_x,
                next_y,
                flow_angle,
                spin_sign,
                target_len,
                slider_kind,
                radius,
            );
            let tail = *points.last().unwrap_or(&BeatmapPoint {
                x: next_x,
                y: next_y,
            });
            let px_len = polyline_length(&points);
            objects.push(CompiledHitObject {
                id: id_counter,
                kind: BeatmapObjectKind::Slider,
                slider_kind,
                pattern_kind: if wants_kickslider {
                    BeatmapPatternKind::Kickslider
                } else {
                    BeatmapPatternKind::SustainSlider
                },
                time_ms: onset.time_ms,
                end_time_ms: onset.time_ms + slider_dur,
                x: next_x,
                y: next_y,
                end_x: tail.x,
                end_y: tail.y,
                repeats,
                stack_depth: 0,
                combo_number: combo_num,
                combo_color_index: combo_color,
                new_combo: is_new_phrase,
                slider_points: points,
                pixel_length: px_len,
            });
            // Cursor exits at tail (or back at head if even repeat count)
            if repeats.is_multiple_of(2) {
                cur_x = next_x;
                cur_y = next_y;
                flow_angle = exit_angle + PI;
            } else {
                cur_x = tail.x;
                cur_y = tail.y;
                flow_angle = exit_angle;
            }
            last_end_ms = onset.time_ms + slider_dur;
        } else {
            objects.push(CompiledHitObject {
                id: id_counter,
                kind: BeatmapObjectKind::Circle,
                slider_kind: BeatmapSliderKind::Linear,
                pattern_kind,
                time_ms: onset.time_ms,
                end_time_ms: onset.time_ms,
                x: next_x,
                y: next_y,
                end_x: next_x,
                end_y: next_y,
                repeats: 1,
                stack_depth,
                combo_number: combo_num,
                combo_color_index: combo_color,
                new_combo: is_new_phrase,
                slider_points: Vec::new(),
                pixel_length: 0.0,
            });
            cur_x = next_x;
            cur_y = next_y;
            last_end_ms = onset.time_ms;
        }

        combo_num = combo_num.saturating_add(1);
        id_counter += 1;
    }

    apply_stack_leniency(&mut objects, preempt_ms);
    let cursor_keyframes = build_cursor_keyframes(&objects);
    CompiledBeatmap {
        seed_hash: seed,
        bpm: analysis.bpm,
        approach_rate: ar,
        circle_size: cs,
        circle_radius_px: radius,
        preempt_ms,
        fade_in_ms,
        duration_ms: analysis.duration_ms,
        objects,
        cursor_keyframes,
    }
}

fn classify_phrase_modes(
    onsets: &[AudioOnset],
    beat_ms: f32,
    bpm: f32,
) -> std::collections::HashMap<u64, PhraseMode> {
    let mut buckets: std::collections::HashMap<u64, PhraseStats> = std::collections::HashMap::new();
    let safe_beat = beat_ms.max(1.0);
    for o in onsets {
        let key = (o.time_ms as f32 / (safe_beat * 4.0)) as u64;
        let stats = buckets.entry(key).or_default();
        stats.count += 1;
        stats.sum_energy += o.energy_norm;
        stats.sum_sub += o.sub_bass_strength;
        stats.sum_mid += o.mid_strength;
        stats.sum_high += o.high_strength;
        stats.sum_sustain_ratio += o.sustain_ms as f32 / safe_beat;
        if o.subdivision >= 4 {
            stats.fast_count += 1;
        }
    }
    buckets
        .into_iter()
        .map(|(k, s)| {
            let n = s.count.max(1) as f32;
            let avg_energy = s.sum_energy / n;
            let avg_sub = s.sum_sub / n;
            let avg_mid = s.sum_mid / n;
            let avg_high = s.sum_high / n;
            let avg_sustain_ratio = s.sum_sustain_ratio / n;
            let percussive_ratio = (avg_sub * 0.55 + avg_high * 0.45) / (avg_mid + 0.08);
            let mode = if avg_energy >= 0.78
                && (percussive_ratio >= 0.92 || s.fast_count >= 2 || avg_sub >= 0.62)
            {
                PhraseMode::Climax
            } else if (bpm < 96.0 && avg_energy < 0.68)
                || (percussive_ratio < 0.88 && avg_sustain_ratio >= 0.45 && s.fast_count == 0)
                || (avg_energy < 0.50 && s.fast_count == 0)
            {
                PhraseMode::MelodicCalm
            } else if percussive_ratio >= 1.15
                || s.fast_count >= 2
                || (bpm >= 126.0 && avg_energy >= 0.64)
            {
                PhraseMode::PercussiveFlow
            } else {
                PhraseMode::Balanced
            };
            (k, mode)
        })
        .collect()
}

fn sample_perfect_circle_arc(
    p0: BeatmapPoint,
    p1: BeatmapPoint,
    p2: BeatmapPoint,
    samples: usize,
) -> Vec<BeatmapPoint> {
    let n = samples.max(2);
    let det = 2.0 * (p0.x * (p1.y - p2.y) + p1.x * (p2.y - p0.y) + p2.x * (p0.y - p1.y));
    if det.abs() < 1e-3 {
        return (0..n)
            .map(|i| {
                let t = i as f32 / (n - 1) as f32;
                BeatmapPoint {
                    x: p0.x + (p2.x - p0.x) * t,
                    y: p0.y + (p2.y - p0.y) * t,
                }
            })
            .collect();
    }
    let p0_sq = p0.x * p0.x + p0.y * p0.y;
    let p1_sq = p1.x * p1.x + p1.y * p1.y;
    let p2_sq = p2.x * p2.x + p2.y * p2.y;
    let cx = (p0_sq * (p1.y - p2.y) + p1_sq * (p2.y - p0.y) + p2_sq * (p0.y - p1.y)) / det;
    let cy = (p0_sq * (p2.x - p1.x) + p1_sq * (p0.x - p2.x) + p2_sq * (p1.x - p0.x)) / det;
    let r = ((p0.x - cx).powi(2) + (p0.y - cy).powi(2)).sqrt();
    if !r.is_finite() || r > 4_000.0 {
        return (0..n)
            .map(|i| {
                let t = i as f32 / (n - 1) as f32;
                BeatmapPoint {
                    x: p0.x + (p2.x - p0.x) * t,
                    y: p0.y + (p2.y - p0.y) * t,
                }
            })
            .collect();
    }

    let a0 = (p0.y - cy).atan2(p0.x - cx);
    let a1 = (p1.y - cy).atan2(p1.x - cx);
    let a2 = (p2.y - cy).atan2(p2.x - cx);
    let two_pi = 2.0 * PI;
    let norm = |a: f32| a.rem_euclid(two_pi);
    let mut sweep = norm(a2 - a0);
    let mid_rel = norm(a1 - a0);
    if mid_rel > sweep {
        sweep -= two_pi;
    }

    (0..n)
        .map(|i| {
            let t = i as f32 / (n - 1) as f32;
            let ang = a0 + sweep * t;
            BeatmapPoint {
                x: cx + ang.cos() * r,
                y: cy + ang.sin() * r,
            }
        })
        .collect()
}

fn de_casteljau(ctrl: &[BeatmapPoint], t: f32) -> BeatmapPoint {
    let mut buf: Vec<BeatmapPoint> = ctrl.to_vec();
    let mut len = buf.len();
    while len > 1 {
        for i in 0..(len - 1) {
            buf[i] = BeatmapPoint {
                x: buf[i].x + (buf[i + 1].x - buf[i].x) * t,
                y: buf[i].y + (buf[i + 1].y - buf[i].y) * t,
            };
        }
        len -= 1;
    }
    buf[0]
}

fn sample_segmented_bezier(anchors: &[BeatmapPoint], samples: usize) -> Vec<BeatmapPoint> {
    if anchors.is_empty() {
        return Vec::new();
    }
    if anchors.len() == 1 {
        return vec![anchors[0]];
    }
    // Split at consecutive identical red-anchor points.
    let mut segments: Vec<&[BeatmapPoint]> = Vec::new();
    let mut seg_start = 0usize;
    for i in 1..anchors.len() {
        let prev = anchors[i - 1];
        let curr = anchors[i];
        if (curr.x - prev.x).abs() < 1e-3 && (curr.y - prev.y).abs() < 1e-3 {
            if i > seg_start {
                segments.push(&anchors[seg_start..i]);
            }
            seg_start = i;
        }
    }
    if seg_start < anchors.len() {
        segments.push(&anchors[seg_start..]);
    }
    let seg_count = segments.len().max(1);
    let per_seg = (samples / seg_count).max(8);
    let mut out = Vec::with_capacity(per_seg * seg_count + 1);
    for (s_idx, seg) in segments.iter().enumerate() {
        if seg.len() < 2 {
            continue;
        }
        let start_i = if s_idx == 0 { 0 } else { 1 };
        for i in start_i..=per_seg {
            let t = i as f32 / per_seg as f32;
            out.push(de_casteljau(seg, t));
        }
    }
    out
}

fn resample_arc_length(raw_pts: &[BeatmapPoint], steps: usize) -> Vec<BeatmapPoint> {
    if raw_pts.len() < 2 || steps == 0 {
        return raw_pts.to_vec();
    }
    let mut cum = Vec::with_capacity(raw_pts.len());
    cum.push(0.0f32);
    for w in raw_pts.windows(2) {
        let seg = ((w[1].x - w[0].x).powi(2) + (w[1].y - w[0].y).powi(2)).sqrt();
        cum.push(cum.last().copied().unwrap_or(0.0) + seg);
    }
    let total = *cum.last().unwrap_or(&0.0);
    if total < 1e-4 {
        return vec![raw_pts[0]; steps + 1];
    }
    let mut out = Vec::with_capacity(steps + 1);
    let mut j = 0usize;
    for i in 0..=steps {
        let target = total * (i as f32 / steps as f32);
        while j + 1 < cum.len() - 1 && cum[j + 1] < target {
            j += 1;
        }
        let seg_len = (cum[j + 1] - cum[j]).max(1e-5);
        let frac = ((target - cum[j]) / seg_len).clamp(0.0, 1.0);
        out.push(BeatmapPoint {
            x: raw_pts[j].x + (raw_pts[j + 1].x - raw_pts[j].x) * frac,
            y: raw_pts[j].y + (raw_pts[j + 1].y - raw_pts[j].y) * frac,
        });
    }
    out
}

fn apply_stack_leniency(objects: &mut [CompiledHitObject], preempt_ms: u64) {
    let stack_threshold_ms = (preempt_ms as f32 * 0.7) as u64;
    let n = objects.len();
    for i in (0..n).rev() {
        if objects[i].kind != BeatmapObjectKind::Circle {
            continue;
        }
        let mut depth = objects[i].stack_depth;
        let base_x = objects[i].x;
        let base_y = objects[i].y;
        let mut ref_time = objects[i].time_ms;
        for j in (0..i).rev() {
            if objects[j].kind != BeatmapObjectKind::Circle {
                continue;
            }
            if ref_time.saturating_sub(objects[j].end_time_ms) > stack_threshold_ms {
                break;
            }
            let dist = ((objects[j].x - base_x).powi(2) + (objects[j].y - base_y).powi(2)).sqrt();
            if dist <= 3.0 && depth < 6 {
                depth += 1;
                objects[j].stack_depth = depth;
                ref_time = objects[j].time_ms;
            }
        }
    }
    for obj in objects.iter_mut() {
        if obj.kind == BeatmapObjectKind::Circle && obj.stack_depth > 0 {
            let off = STACK_OFFSET_PX * obj.stack_depth as f32;
            let (sx, sy) = clamp_playfield(obj.x + off, obj.y + off, 20.0);
            obj.x = sx;
            obj.y = sy;
            obj.end_x = sx;
            obj.end_y = sy;
        }
    }
}

fn build_slider_polyline(
    sx: f32,
    sy: f32,
    angle: f32,
    spin_sign: f32,
    length: f32,
    kind: BeatmapSliderKind,
    radius: f32,
) -> (Vec<BeatmapPoint>, f32) {
    let mut dir = angle;
    let mut ex = sx + dir.cos() * length;
    let mut ey = sy + dir.sin() * length;
    if ex < SAFE_MIN_X || ex > SAFE_MAX_X {
        dir = PI - dir;
        ex = sx + dir.cos() * length;
    }
    if ey < SAFE_MIN_Y || ey > SAFE_MAX_Y {
        dir = -dir;
        ey = sy + dir.sin() * length;
    }
    let (cex, cey) = clamp_playfield(ex, ey, radius);
    ex = cex;
    ey = cey;

    let perp_x = -dir.sin() * spin_sign;
    let perp_y = dir.cos() * spin_sign;
    let p0 = BeatmapPoint { x: sx, y: sy };
    let p2 = BeatmapPoint { x: ex, y: ey };
    let raw_pts = match kind {
        BeatmapSliderKind::Linear => vec![p0, p2],
        BeatmapSliderKind::PerfectCircle => {
            let (mx, my) = clamp_playfield(
                (sx + ex) * 0.5 + perp_x * (length * 0.28),
                (sy + ey) * 0.5 + perp_y * (length * 0.28),
                radius,
            );
            sample_perfect_circle_arc(p0, BeatmapPoint { x: mx, y: my }, p2, 65)
        }
        BeatmapSliderKind::Bezier => {
            let (c1x, c1y) = clamp_playfield(
                sx + (ex - sx) * 0.33 + perp_x * (length * 0.36),
                sy + (ey - sy) * 0.33 + perp_y * (length * 0.36),
                radius,
            );
            let (c2x, c2y) = clamp_playfield(
                sx + (ex - sx) * 0.66 - perp_x * (length * 0.18),
                sy + (ey - sy) * 0.66 - perp_y * (length * 0.18),
                radius,
            );
            sample_segmented_bezier(
                &[
                    p0,
                    BeatmapPoint { x: c1x, y: c1y },
                    BeatmapPoint { x: c2x, y: c2y },
                    p2,
                ],
                64,
            )
        }
    };
    let clamped_raw: Vec<BeatmapPoint> = raw_pts
        .into_iter()
        .map(|p| {
            let (px, py) = clamp_playfield(p.x, p.y, radius);
            BeatmapPoint { x: px, y: py }
        })
        .collect();
    let pts = resample_arc_length(&clamped_raw, 64);
    let exit_angle = if pts.len() >= 2 {
        let a = pts[pts.len() - 2];
        let b = pts[pts.len() - 1];
        (b.y - a.y).atan2(b.x - a.x)
    } else {
        dir
    };
    (pts, exit_angle)
}

fn polyline_length(pts: &[BeatmapPoint]) -> f32 {
    pts.windows(2)
        .map(|w| ((w[1].x - w[0].x).powi(2) + (w[1].y - w[0].y).powi(2)).sqrt())
        .sum()
}

fn sample_polyline(pts: &[BeatmapPoint], u: f32) -> BeatmapPoint {
    if pts.is_empty() {
        return BeatmapPoint {
            x: PLAYFIELD_WIDTH * 0.5,
            y: PLAYFIELD_HEIGHT * 0.5,
        };
    }
    if pts.len() == 1 {
        return pts[0];
    }
    let f = u.clamp(0.0, 1.0) * (pts.len() - 1) as f32;
    let i = (f.floor() as usize).min(pts.len() - 2);
    let frac = f - i as f32;
    BeatmapPoint {
        x: pts[i].x + (pts[i + 1].x - pts[i].x) * frac,
        y: pts[i].y + (pts[i + 1].y - pts[i].y) * frac,
    }
}

fn build_cursor_keyframes(objects: &[CompiledHitObject]) -> Vec<CursorKeyframe> {
    let mut kfs = Vec::with_capacity(objects.len() * 3 + 2);
    kfs.push(CursorKeyframe {
        time_ms: 0,
        x: PLAYFIELD_WIDTH * 0.5,
        y: PLAYFIELD_HEIGHT * 0.5,
    });
    for obj in objects {
        kfs.push(CursorKeyframe {
            time_ms: obj.time_ms,
            x: obj.x,
            y: obj.y,
        });
        if obj.kind == BeatmapObjectKind::Spinner && obj.end_time_ms > obj.time_ms {
            // Emit explicit exit keyframe at spinner end so the cursor never teleports afterward.
            kfs.push(CursorKeyframe {
                time_ms: obj.end_time_ms,
                x: PLAYFIELD_WIDTH * 0.5,
                y: PLAYFIELD_HEIGHT * 0.5,
            });
        } else if obj.kind == BeatmapObjectKind::Slider && obj.end_time_ms > obj.time_ms {
            let mid = obj.time_ms + (obj.end_time_ms - obj.time_ms) / 2;
            let p_mid = sample_polyline(
                &obj.slider_points,
                if obj.repeats.is_multiple_of(2) {
                    1.0
                } else {
                    0.5
                },
            );
            kfs.push(CursorKeyframe {
                time_ms: mid,
                x: p_mid.x,
                y: p_mid.y,
            });
            let (ex, ey) = if obj.repeats.is_multiple_of(2) {
                (obj.x, obj.y)
            } else {
                (obj.end_x, obj.end_y)
            };
            kfs.push(CursorKeyframe {
                time_ms: obj.end_time_ms,
                x: ex,
                y: ey,
            });
        }
    }
    kfs.sort_by_key(|k| k.time_ms);
    kfs.dedup_by_key(|k| k.time_ms);
    kfs
}

fn catmull_rom(p0: f32, p1: f32, p2: f32, p3: f32, t: f32) -> f32 {
    let t2 = t * t;
    let t3 = t2 * t;
    0.5 * ((2.0 * p1)
        + (-p0 + p2) * t
        + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2
        + (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3)
}

fn sample_cursor_pos(map: &CompiledBeatmap, now_ms: i64) -> BeatmapPoint {
    if now_ms <= 0 || map.cursor_keyframes.is_empty() {
        return BeatmapPoint {
            x: PLAYFIELD_WIDTH * 0.5,
            y: PLAYFIELD_HEIGHT * 0.5,
        };
    }
    let t = now_ms as u64;
    // Active slider or spinner exact override for crisp tracking
    let obj_idx = map.objects.partition_point(|o| o.end_time_ms < t);
    if let Some(obj) = map.objects.get(obj_idx) {
        if t >= obj.time_ms && t <= obj.end_time_ms {
            if obj.kind == BeatmapObjectKind::Slider {
                let raw = (t - obj.time_ms) as f32 / (obj.end_time_ms - obj.time_ms).max(1) as f32;
                let u = slider_u(raw, obj.repeats);
                return sample_polyline(&obj.slider_points, u);
            } else if obj.kind == BeatmapObjectKind::Spinner {
                let raw = (t - obj.time_ms) as f32 / (obj.end_time_ms - obj.time_ms).max(1) as f32;
                let ang = raw * raw * (3.0 - 2.0 * raw) * 6.0 * PI;
                let r = (raw * PI).sin() * 68.0;
                return BeatmapPoint {
                    x: PLAYFIELD_WIDTH * 0.5 + ang.cos() * r,
                    y: PLAYFIELD_HEIGHT * 0.5 + ang.sin() * r,
                };
            }
        }
    }

    let kfs = &map.cursor_keyframes;
    let hi = kfs.partition_point(|k| k.time_ms < t);
    if hi == 0 {
        return BeatmapPoint {
            x: kfs[0].x,
            y: kfs[0].y,
        };
    }
    if hi >= kfs.len() {
        let last = kfs[kfs.len() - 1];
        return BeatmapPoint {
            x: last.x,
            y: last.y,
        };
    }
    let k1 = kfs[hi - 1];
    let k2 = kfs[hi];
    let k0 = if hi >= 2 { kfs[hi - 2] } else { k1 };
    let k3 = if hi + 1 < kfs.len() { kfs[hi + 1] } else { k2 };
    let span = (k2.time_ms.saturating_sub(k1.time_ms)).max(1) as f32;
    let raw_u = ((t.saturating_sub(k1.time_ms)) as f32 / span).clamp(0.0, 1.0);
    // Subtle deceleration ease into each hit circle
    let u = 1.0 - (1.0 - raw_u).powf(1.35);
    BeatmapPoint {
        x: catmull_rom(k0.x, k1.x, k2.x, k3.x, u).clamp(8.0, PLAYFIELD_WIDTH - 8.0),
        y: catmull_rom(k0.y, k1.y, k2.y, k3.y, u).clamp(8.0, PLAYFIELD_HEIGHT - 8.0),
    }
}

fn slider_u(raw: f32, repeats: u8) -> f32 {
    let reps = repeats.max(1) as f32;
    let scaled = raw.clamp(0.0, 1.0) * reps;
    let leg = scaled.floor() as u32;
    let frac = scaled - leg as f32;
    if leg % 2 == 1 {
        1.0 - frac
    } else {
        frac
    }
}

/// Evaluates lightweight per-frame state from a compiled beatmap with hardware latency offset.
pub fn evaluate_frame_state(
    map: &CompiledBeatmap,
    playback_position_ms: u64,
    visual_offset_ms: i32,
) -> BeatmapFrameState {
    let effective_time_ms = playback_position_ms as i64 + visual_offset_ms.clamp(-150, 150) as i64;
    let t_clamped = effective_time_ms.max(0) as u64;
    let preempt = map.preempt_ms as i64;
    let fade_in = map.fade_in_ms.max(1) as f32;

    let first = map
        .objects
        .partition_point(|o| (o.end_time_ms as i64) < effective_time_ms - 260);
    let end = map
        .objects
        .partition_point(|o| (o.time_ms as i64) <= effective_time_ms + preempt);

    let mut visible_objects = Vec::with_capacity(end.saturating_sub(first));
    let mut ripples = Vec::new();
    for obj in &map.objects[first..end] {
        let time_to_hit = obj.time_ms as i64 - effective_time_ms;
        let approach_progress = (time_to_hit as f32 / preempt.max(1) as f32).clamp(0.0, 1.0);
        let pre_opacity = ((preempt - time_to_hit) as f32 / fade_in).clamp(0.0, 1.0);
        let post_opacity = if effective_time_ms > obj.end_time_ms as i64 {
            (1.0 - (effective_time_ms - obj.end_time_ms as i64) as f32 / 240.0).clamp(0.0, 1.0)
        } else {
            1.0
        };
        let opacity = (pre_opacity * post_opacity).clamp(0.0, 1.0);
        if opacity <= 0.01 {
            continue;
        }
        let dur = (obj.end_time_ms.saturating_sub(obj.time_ms)).max(1) as f32;
        let hit_progress = ((effective_time_ms - obj.time_ms as i64) as f32 / dur).clamp(0.0, 1.0);
        let slider_active = obj.kind == BeatmapObjectKind::Slider
            && effective_time_ms >= obj.time_ms as i64
            && effective_time_ms <= obj.end_time_ms as i64;
        let slider_ball = if slider_active {
            Some(sample_polyline(
                &obj.slider_points,
                slider_u(hit_progress, obj.repeats),
            ))
        } else {
            None
        };
        let current_leg =
            ((hit_progress * obj.repeats as f32).floor() as u8).min(obj.repeats.saturating_sub(1));
        visible_objects.push(VisibleHitObjectState {
            id: obj.id,
            kind: obj.kind,
            pattern_kind: obj.pattern_kind,
            x: obj.x,
            y: obj.y,
            end_x: obj.end_x,
            end_y: obj.end_y,
            repeats: obj.repeats,
            combo_number: obj.combo_number,
            combo_color_index: obj.combo_color_index,
            approach_progress,
            opacity,
            hit_progress,
            slider_ball,
            slider_active,
            show_reverse_end: obj.repeats > 1 && current_leg < obj.repeats.saturating_sub(1),
            slider_points: obj.slider_points.clone(),
        });

        let since_hit = effective_time_ms - obj.time_ms as i64;
        if (0..=420).contains(&since_hit) && obj.kind != BeatmapObjectKind::Spinner {
            ripples.push(HitRippleState {
                x: obj.x,
                y: obj.y,
                combo_color_index: obj.combo_color_index,
                age: since_hit as f32 / 420.0,
            });
        }
    }

    let cursor = sample_cursor_pos(map, effective_time_ms);
    let mut cursor_trail = Vec::with_capacity(14);
    for step in (1..=14).rev() {
        cursor_trail.push(sample_cursor_pos(map, effective_time_ms - step * 14));
    }
    let combo_count = map.objects.partition_point(|o| o.time_ms <= t_clamped) as u32;

    BeatmapFrameState {
        effective_time_ms,
        circle_radius_px: map.circle_radius_px,
        cursor_x: cursor.x,
        cursor_y: cursor.y,
        cursor_trail,
        visible_objects,
        ripples,
        combo_count,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn beatmap_is_deterministic_and_stays_in_safe_margins() {
        let profile = synthesize_fallback_analysis(132.0, 90_000);
        let a = generate_beatmap("track-001", &profile, 12345, 9.0, 4.0, 1.0);
        let b = generate_beatmap("track-001", &profile, 12345, 9.0, 4.0, 1.0);
        assert_eq!(a.seed_hash, b.seed_hash);
        assert_eq!(a.objects, b.objects);
        assert_eq!(a.preempt_ms, 600);
        assert_eq!(a.fade_in_ms, 400);
        for o in &a.objects {
            assert!(o.x >= SAFE_MIN_X - 1.0 && o.x <= SAFE_MAX_X + 1.0);
            assert!(o.y >= SAFE_MIN_Y - 1.0 && o.y <= SAFE_MAX_Y + 1.0);
            if o.kind == BeatmapObjectKind::Slider {
                assert!(o.slider_points.len() >= 2);
                assert!(o.pixel_length > 20.0);
            }
        }
    }

    #[test]
    fn fft_analyzer_detects_synthetic_120_bpm_pulses() {
        let sr = 44_100u32;
        let secs = 10usize;
        let mut pcm = vec![0.0f32; sr as usize * secs];
        let beat_samples = (sr as f32 * 0.5) as usize; // 120 BPM
        for b in 0..(secs * 2) {
            let start = b * beat_samples;
            for i in 0..(sr as usize / 18).min(pcm.len() - start) {
                let t = i as f32 / sr as f32;
                let env = (-t * 45.0).exp();
                pcm[start + i] = (2.0 * PI * 90.0 * t).sin() * env * 0.9;
            }
        }
        let analysis = analyze_audio(&pcm, sr, 120.0, (secs * 1000) as u64);
        assert!(
            (analysis.bpm - 120.0).abs() < 15.0,
            "got bpm {}",
            analysis.bpm
        );
        assert!(analysis.onsets.len() >= 6);
    }

    #[test]
    fn frame_state_applies_visual_offset_and_produces_cursor_trail() {
        let profile = synthesize_fallback_analysis(124.0, 60_000);
        let map = generate_beatmap("offset-test", &profile, 7, 9.0, 4.0, 1.0);
        let f0 = evaluate_frame_state(&map, 5_000, 0);
        let f_pos = evaluate_frame_state(&map, 5_000, 120);
        assert_eq!(f_pos.effective_time_ms - f0.effective_time_ms, 120);
        assert_eq!(f0.cursor_trail.len(), 14);
    }

    #[test]
    fn perfect_circle_slider_has_uniform_arc_length() {
        let (pts, _) = build_slider_polyline(
            140.0,
            180.0,
            0.0,
            1.0,
            150.0,
            BeatmapSliderKind::PerfectCircle,
            32.0,
        );
        assert_eq!(pts.len(), 65);
        let seg_lens: Vec<f32> = pts
            .windows(2)
            .map(|w| ((w[1].x - w[0].x).powi(2) + (w[1].y - w[0].y).powi(2)).sqrt())
            .collect();
        let mean = seg_lens.iter().sum::<f32>() / seg_lens.len() as f32;
        for d in seg_lens {
            assert!(
                (d - mean).abs() < 0.25,
                "non-uniform seg {d} vs mean {mean}"
            );
        }
    }

    #[test]
    fn stack_leniency_offsets_colocated_circles() {
        let mk = |id: u32, t: u64| CompiledHitObject {
            id,
            kind: BeatmapObjectKind::Circle,
            slider_kind: BeatmapSliderKind::Linear,
            pattern_kind: BeatmapPatternKind::Flow,
            time_ms: t,
            end_time_ms: t + 30,
            x: 200.0,
            y: 180.0,
            end_x: 200.0,
            end_y: 180.0,
            repeats: 1,
            stack_depth: 0,
            combo_number: 1,
            combo_color_index: 0,
            new_combo: false,
            slider_points: Vec::new(),
            pixel_length: 0.0,
        };
        let mut objs = vec![mk(0, 1000), mk(1, 1250), mk(2, 1500)];
        apply_stack_leniency(&mut objs, 600);
        assert!(objs[0].stack_depth > objs[1].stack_depth);
        assert!(objs[0].x < objs[2].x);
        assert!(objs[0].y < objs[2].y);
    }

    #[test]
    fn phase_alignment_recovers_nonzero_beat_offset() {
        let hop_ms = 10.0f32;
        let beat_ms = 500.0f32;
        let mut flux = vec![0.05f32; 800];
        let mut sub = vec![0.05f32; 800];
        for k in 0..15 {
            let idx = ((200.0 + k as f32 * beat_ms) / hop_ms).round() as usize;
            if idx < flux.len() {
                flux[idx] = 1.0;
                if k % 4 == 0 {
                    sub[idx] = 1.0;
                }
            }
        }
        let (offset_ms, allow_tri) = estimate_beat_offset_and_meter(&flux, &sub, hop_ms, beat_ms);
        assert!(!allow_tri);
        assert!((offset_ms as f32 - 200.0).abs() <= 20.0, "got {offset_ms}");
    }
}
