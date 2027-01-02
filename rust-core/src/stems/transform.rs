//! A split is [channel, 1, frame, bin]. Keep phase here, outside ONNX.
use super::{commit_error, invalid, Result};
use crate::api::PlayerError;
use rustfft::{num_complex::Complex32, FftPlanner};

pub(super) const FFT: usize = 4096;
const HOP: usize = 1024;
const PAD: usize = FFT - HOP;
const FRAMES: usize = 512;
const BINS: usize = 1024;
pub(super) const STRIDE: usize = 2 * FRAMES * BINS;
pub(super) const SAMPLES: usize = FRAMES * HOP - PAD;

pub(super) enum Analysis {
    Waveform(usize),
    Spleeter(Vec<Complex32>),
}

fn hann() -> Vec<f32> {
    (0..FFT)
        .map(|i| (std::f32::consts::PI * i as f32 / FFT as f32).sin().powi(2))
        .collect()
}

pub(super) fn forward(pcm: Vec<f32>, n: usize) -> Result<(Analysis, Vec<f32>)> {
    if n == 0 {
        return Ok((Analysis::Waveform(pcm.len()), pcm));
    }
    if n != FFT || pcm.len() != SAMPLES * 2 {
        return Err(invalid());
    }
    let window = hann();
    let fft = FftPlanner::new().plan_fft_forward(FFT);
    let mut buf = vec![Complex32::default(); FFT];
    let mut phase = Vec::with_capacity(2 * FRAMES * (FFT / 2 + 1));
    let mut input = Vec::with_capacity(STRIDE);
    for channel in 0..2 {
        for frame in 0..FRAMES {
            for (i, z) in buf.iter_mut().enumerate() {
                let sample = (frame * HOP + i)
                    .checked_sub(PAD)
                    .and_then(|j| pcm.get(j * 2 + channel))
                    .copied()
                    .unwrap_or_default();
                *z = Complex32::new(sample * window[i], 0.0);
            }
            fft.process(&mut buf);
            phase.extend_from_slice(&buf[..=FFT / 2]);
            input.extend(buf[..BINS].iter().map(|z| z.norm()));
        }
    }
    Ok((Analysis::Spleeter(phase), input))
}

// All four pinned Spleeter graphs end in Conv -> Sigmoid -> Mul -> Transpose -> Cast(fp32),
// so true estimates are non-negative. Allow only tiny sub-zero dips from fast Sigmoid kernels
// (clamped to 0.0 when building masks) and reject gross negatives or overflow.
const MIN_ESTIMATE: f32 = -1e-2;
const MAX_ESTIMATE: f32 = 1e10;

pub(super) fn check_stem_estimates(
    name: &str,
    part: &[f32],
    stride: usize,
    magnitude: bool,
) -> Result<()> {
    if part.len() != stride {
        return Err(commit_error("length", name, part.len() * 4));
    }
    if part
        .iter()
        .any(|&v| !v.is_finite() || magnitude && !(MIN_ESTIMATE..=MAX_ESTIMATE).contains(&v))
    {
        let count = part.iter().filter(|v| !v.is_finite()).count();
        if count != 0 {
            return Err(commit_error("nonfinite", name, count));
        }
        let count = part
            .iter()
            .filter(|&&v| !(MIN_ESTIMATE..=MAX_ESTIMATE).contains(&v))
            .count();
        return Err(commit_error("range", name, count));
    }
    Ok(())
}

fn check_estimates(values: &[f32], stride: usize, stems: &[&str], magnitude: bool) -> Result<()> {
    if values.len() != stride * stems.len() {
        return Err(commit_error("length", "all", values.len() * 4));
    }
    let mut range_error = None;
    for (name, part) in stems.iter().zip(values.chunks_exact(stride)) {
        if let Err(err) = check_stem_estimates(name, part, stride, magnitude) {
            if matches!(&err, PlayerError::Decode { msg } if msg.starts_with("nonfinite ")) {
                return Err(err);
            }
            range_error = Some(err);
        }
    }
    range_error.map_or(Ok(()), Err)
}

impl Analysis {
    pub(super) fn inverse_one(&self, mask: &[f32]) -> Result<Vec<f32>> {
        let phase = match self {
            Self::Spleeter(phase) => phase,
            Self::Waveform(_) => return Err(invalid()),
        };
        if mask.len() != STRIDE {
            return Err(commit_error("length", "all", mask.len() * 4));
        }
        let window = hann();
        let fft = FftPlanner::new().plan_fft_inverse(FFT);
        let mut buf = vec![Complex32::default(); FFT];
        let mut pcm = vec![0.0; SAMPLES * 2];
        for (k, bins) in phase.as_chunks::<{ FFT / 2 + 1 }>().0.iter().enumerate() {
            let slice = &mask[k * BINS..(k + 1) * BINS];
            let high = slice.iter().sum::<f32>() / BINS as f32;
            for (i, z) in bins.iter().enumerate() {
                buf[i] = z * slice.get(i).copied().unwrap_or(high);
                if i > 0 && i < FFT / 2 {
                    buf[FFT - i] = buf[i].conj();
                }
            }
            fft.process(&mut buf);
            let start = (k % FRAMES) * HOP;
            for (i, z) in buf.iter().enumerate() {
                if let Some(j) = (start + i).checked_sub(PAD).filter(|&j| j < SAMPLES) {
                    // Four periodic Hann windows sum to 1.5 when squared, even at
                    // the endpoints because the split has three hops of padding.
                    pcm[2 * j + k / FRAMES] += z.re * window[i] / (FFT as f32 * 1.5);
                }
            }
        }
        Ok(pcm)
    }

    pub(super) fn inverse(self, mut estimates: Vec<f32>) -> Result<Vec<Vec<f32>>> {
        if let Self::Waveform(len) = self {
            check_estimates(&estimates, len, &["vocals", "drums", "bass"], false)?;
            return Ok(estimates.chunks_exact(len).map(<[_]>::to_vec).collect());
        }
        check_estimates(
            &estimates,
            STRIDE,
            &["vocals", "drums", "bass", "other"],
            true,
        )?;
        // Normalize in place. Other participates in every mask but playback derives
        // it from the original, preserving even resampling and quantization residuals.
        for i in 0..STRIDE {
            let mut total = 1e-10;
            for value in estimates[i..].iter_mut().step_by(STRIDE) {
                let clamped = value.max(0.0);
                *value = clamped * clamped;
                total += *value;
            }
            for value in estimates[i..].iter_mut().step_by(STRIDE) {
                *value = (*value + 2.5e-11) / total;
            }
        }
        let mut result = Vec::with_capacity(3);
        for part in estimates.as_chunks::<STRIDE>().0.iter().take(3) {
            result.push(self.inverse_one(part)?);
        }
        Ok(result)
    }
}

#[test]
fn rejects_overflow_without_silencing_the_stem() {
    let values = [-1.0, 2.0, 3.0, 4.0, f32::INFINITY, f32::NAN, 0.0, 1.0];
    let stems = ["vocals", "drums", "bass", "other"];
    let error = check_estimates(&values, 2, &stems, true).unwrap_err();
    assert_eq!(
        error.to_string(),
        "decode error: nonfinite stem=bass count=2"
    );
}

#[test]
fn stereo_round_trip_with_four_ratio_masks_including_edges() {
    let pcm: Vec<_> = (0..SAMPLES * 2)
        .map(|i| (i as f32 * 1.43).cos() * 0.5)
        .collect();
    let (analysis, input) = forward(pcm.clone(), FFT).unwrap();
    assert_eq!(input.len(), STRIDE);
    let estimates = [1.0, 2.0, 3.0, 4.0]
        .into_iter()
        .flat_map(|x| std::iter::repeat_n(x, STRIDE))
        .collect();
    let parts = analysis.inverse(estimates).unwrap();
    for (i, &x) in pcm.iter().enumerate() {
        let mut sum = x * 16.0 / 30.0;
        for (part, ratio) in parts.iter().zip([1.0, 4.0, 9.0]) {
            assert!((part[i] - x * ratio / 30.0).abs() < 1e-5);
            sum += part[i];
        }
        assert!((x - sum).abs() < 1e-5);
    }
}

#[cfg(test)]
mod tests {
    use super::check_estimates;

    #[test]
    fn tiny_sigmoid_undershoot_is_valid_but_gross_negatives_and_overflow_are_not() {
        let check = |v: f32| check_estimates(&[1.0, v], 1, &["vocals", "other"], true);
        assert!(check(-1e-4).is_ok());
        for bad in [-0.25, -2e10, 2e10, f32::NAN, f32::INFINITY] {
            assert!(check(bad).is_err());
        }
    }
}
