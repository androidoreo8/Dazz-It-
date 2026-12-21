//! Waveform verification, sample-alignment, and loudness matching for Seamless
//! Quality Upgrade (`Pidazz It!`).
//!
//! Pure read-only signal analysis: never alters active output paths or emits
//! `OutputStatus` labels (that remains strictly exclusive to `fidelity.rs`).

/// Result of comparing an active audio window against a candidate higher-quality
/// local or addon copy.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct AlignmentVerification {
    /// True only when normalized cross-correlation clears the strict match gate.
    pub verified: bool,
    /// Offset in samples to apply to the candidate relative to the reference.
    /// Positive means candidate has extra leading audio (skip forward in candidate).
    pub sample_offset: i64,
    /// Offset expressed in milliseconds at the analysis sample rate.
    pub offset_ms: f64,
    /// Peak normalized cross-correlation in `[0.0, 1.0]`.
    pub confidence: f32,
    /// Second-highest distinct peak ratio; higher means less ambiguity.
    pub peak_margin: f32,
    /// Gain adjustment in dB to apply to the candidate so perceived loudness matches.
    pub loudness_gain_db: f32,
    /// Measured RMS of the reference window in dBFS.
    pub reference_rms_dbfs: f32,
    /// Measured RMS of the aligned candidate window in dBFS.
    pub candidate_rms_dbfs: f32,
    /// Human-readable verification summary.
    pub reason: String,
}

/// Minimum correlation required before any automatic swap is permitted.
pub const DEFAULT_MIN_CONFIDENCE: f32 = 0.72;
/// Minimum dominance over competing offset peaks.
pub const DEFAULT_MIN_PEAK_MARGIN: f32 = 0.08;
/// Guard ceiling on loudness adjustment to avoid boosting silence/noise.
const MAX_GAIN_DB: f32 = 12.0;

/// Compute RMS amplitude in linear units for a mono slice.
pub fn compute_rms(samples: &[f32]) -> f32 {
    if samples.is_empty() {
        return 0.0;
    }
    let sum_sq: f64 = samples
        .iter()
        .map(|&s| {
            let v = s as f64;
            v * v
        })
        .sum();
    (sum_sq / samples.len() as f64).sqrt() as f32
}

/// Convert linear amplitude to dBFS, floored at -120 dBFS.
pub fn linear_to_dbfs(amp: f32) -> f32 {
    if amp <= 1e-6 {
        -120.0
    } else {
        (20.0 * amp.log10()).max(-120.0)
    }
}

/// Verify and sample-align a mono candidate waveform against the active mono
/// reference using normalized cross-correlation across `[-max_lag_samples, +max_lag_samples]`.
pub fn verify_and_align_waveforms(
    reference_mono: &[f32],
    candidate_mono: &[f32],
    sample_rate: u32,
    max_lag_samples: u32,
    min_confidence: f32,
) -> AlignmentVerification {
    let sr = sample_rate.max(1) as f64;
    let ref_rms = compute_rms(reference_mono);
    let cand_rms = compute_rms(candidate_mono);

    if reference_mono.len() < 64 || candidate_mono.len() < 64 {
        return AlignmentVerification {
            verified: false,
            sample_offset: 0,
            offset_ms: 0.0,
            confidence: 0.0,
            peak_margin: 0.0,
            loudness_gain_db: 0.0,
            reference_rms_dbfs: linear_to_dbfs(ref_rms),
            candidate_rms_dbfs: linear_to_dbfs(cand_rms),
            reason: "Insufficient audio window for waveform verification.".to_string(),
        };
    }

    if ref_rms < 1e-4 || cand_rms < 1e-4 {
        return AlignmentVerification {
            verified: false,
            sample_offset: 0,
            offset_ms: 0.0,
            confidence: 0.0,
            peak_margin: 0.0,
            loudness_gain_db: 0.0,
            reference_rms_dbfs: linear_to_dbfs(ref_rms),
            candidate_rms_dbfs: linear_to_dbfs(cand_rms),
            reason: "Audio window is nearly silent; retrying later.".to_string(),
        };
    }

    let ref_len = reference_mono.len();
    let cand_len = candidate_mono.len();
    let max_lag = max_lag_samples.min((cand_len / 2) as u32) as i64;
    // Choose a stride for fast coarse search on large buffers, then refine +/- stride.
    let stride = if max_lag > 2048 {
        ((max_lag / 512).max(1)) as i64
    } else {
        1
    };

    let min_overlap = (ref_len / 2).max(32);
    let corr_at = |lag: i64| -> f32 {
        let ref_start = if lag < 0 { (-lag) as usize } else { 0 };
        let cand_start = if lag > 0 { lag as usize } else { 0 };
        if ref_start >= ref_len || cand_start >= cand_len {
            return 0.0;
        }
        let overlap = (ref_len - ref_start).min(cand_len - cand_start);
        if overlap < min_overlap {
            return 0.0;
        }
        let mut dot = 0.0f64;
        let mut e_ref = 0.0f64;
        let mut e_cand = 0.0f64;
        // Downsample step keeps CPU light on mobile even for multi-second windows.
        let step = (overlap / 2048).max(1);
        let mut idx = 0usize;
        while idx < overlap {
            let r = reference_mono[ref_start + idx] as f64;
            let c = candidate_mono[cand_start + idx] as f64;
            dot += r * c;
            e_ref += r * r;
            e_cand += c * c;
            idx += step;
        }
        let denom = (e_ref * e_cand).sqrt();
        if denom <= 1e-12 {
            0.0
        } else {
            (dot / denom).abs() as f32
        }
    };

    let mut best_lag = 0i64;
    let mut best_corr = -1.0f32;
    let mut lag = -max_lag;
    while lag <= max_lag {
        let c = corr_at(lag);
        if c > best_corr {
            best_corr = c;
            best_lag = lag;
        }
        lag += stride;
    }

    // Fine single-sample refinement around the coarse winner.
    if stride > 1 {
        let lo = (best_lag - stride).max(-max_lag);
        let hi = (best_lag + stride).min(max_lag);
        for fine_lag in lo..=hi {
            let c = corr_at(fine_lag);
            if c > best_corr {
                best_corr = c;
                best_lag = fine_lag;
            }
        }
    }

    // Estimate second-best peak away from the main lobe to guard against repeats.
    let guard_zone = (sample_rate / 40).max(16) as i64;
    let mut second_corr = 0.0f32;
    let mut probe_lag = -max_lag;
    let probe_step = stride.max(1);
    while probe_lag <= max_lag {
        if (probe_lag - best_lag).abs() > guard_zone {
            let c = corr_at(probe_lag);
            if c > second_corr {
                second_corr = c;
            }
        }
        probe_lag += probe_step;
    }

    let confidence = best_corr.clamp(0.0, 1.0);
    let peak_margin = (confidence - second_corr).max(0.0);

    // Measure loudness on the aligned overlapping region only.
    let ref_start = if best_lag < 0 {
        (-best_lag) as usize
    } else {
        0
    };
    let cand_start = if best_lag > 0 { best_lag as usize } else { 0 };
    let overlap = (ref_len.saturating_sub(ref_start)).min(cand_len.saturating_sub(cand_start));
    let aligned_ref_rms = if overlap >= 32 {
        compute_rms(&reference_mono[ref_start..ref_start + overlap])
    } else {
        ref_rms
    };
    let aligned_cand_rms = if overlap >= 32 {
        compute_rms(&candidate_mono[cand_start..cand_start + overlap])
    } else {
        cand_rms
    };

    let raw_gain_db = linear_to_dbfs(aligned_ref_rms) - linear_to_dbfs(aligned_cand_rms);
    let loudness_gain_db = raw_gain_db.clamp(-MAX_GAIN_DB, MAX_GAIN_DB);

    let threshold = if min_confidence > 0.0 {
        min_confidence
    } else {
        DEFAULT_MIN_CONFIDENCE
    };
    let margin_ok = peak_margin >= DEFAULT_MIN_PEAK_MARGIN || confidence >= 0.92;
    let verified = confidence >= threshold && margin_ok;

    let reason = if verified {
        format!(
            "Waveform verified (corr {:.2}, offset {:.1} ms, gain {:+.1} dB).",
            confidence,
            (best_lag as f64 * 1000.0) / sr,
            loudness_gain_db
        )
    } else if confidence < threshold {
        format!(
            "Correlation {:.2} below required {:.2}; staying on active source.",
            confidence, threshold
        )
    } else {
        format!(
            "Ambiguous alignment peak (margin {:.2}); staying on active source.",
            peak_margin
        )
    };

    AlignmentVerification {
        verified,
        sample_offset: best_lag,
        offset_ms: (best_lag as f64 * 1000.0) / sr,
        confidence,
        peak_margin,
        loudness_gain_db,
        reference_rms_dbfs: linear_to_dbfs(aligned_ref_rms),
        candidate_rms_dbfs: linear_to_dbfs(aligned_cand_rms),
        reason,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn verifies_exact_shifted_sine_burst() {
        let sr = 16_000u32;
        let len = 4_000usize;
        let shift = 128usize;
        let sig = |i: usize| -> f32 {
            let t = i as f32 / sr as f32;
            (2.0 * std::f32::consts::PI * 220.0 * t).sin() * 0.4
                + (2.0 * std::f32::consts::PI * 554.37 * t).sin() * 0.3
                + (2.0 * std::f32::consts::PI * 1318.5 * t).sin() * 0.2
        };
        let reference: Vec<f32> = (0..len).map(sig).collect();
        let mut candidate = vec![0.0f32; shift];
        candidate.extend((0..len).map(|i| sig(i) * 0.5));
        let res = verify_and_align_waveforms(&reference, &candidate, sr, 512, 0.72);
        assert!(res.verified, "expected verified, got: {}", res.reason);
        assert!((res.sample_offset - shift as i64).abs() <= 2);
        assert!(res.loudness_gain_db > 5.0 && res.loudness_gain_db < 7.0);
    }

    #[test]
    fn rejects_unrelated_signal() {
        let sr = 16_000u32;
        let len = 2_000usize;
        let reference: Vec<f32> = (0..len)
            .map(|i| (2.0 * std::f32::consts::PI * 180.0 * i as f32 / sr as f32).sin())
            .collect();
        let candidate: Vec<f32> = (0..len)
            .map(|i| (2.0 * std::f32::consts::PI * 791.0 * i as f32 / sr as f32).sin())
            .collect();
        let res = verify_and_align_waveforms(&reference, &candidate, sr, 256, 0.72);
        assert!(!res.verified);
    }
}
