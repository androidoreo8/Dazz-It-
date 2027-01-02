//! Tensor layout for the adapter. Waveforms are interleaved stereo. Spectra are
//! [time, channel, non-negative bin, real/imaginary] with centered Hann windows.
use super::{invalid, Result};
use rustfft::{num_complex::Complex32, FftPlanner};

fn window(n: usize) -> Result<Vec<f32>> {
    if !(64..=16384).contains(&n) || !n.is_power_of_two() {
        return Err(invalid());
    }
    Ok((0..n)
        .map(|i| (std::f32::consts::PI * i as f32 / n as f32).sin().powi(2))
        .collect())
}

pub(super) fn forward(pcm: Vec<f32>, n: usize) -> Result<Vec<f32>> {
    if n == 0 {
        return Ok(pcm);
    }
    let weights = window(n)?;
    let fft = FftPlanner::new().plan_fft_forward(n);
    let mut buf = vec![Complex32::default(); n];
    let mut out = Vec::new();
    for center in (0..=pcm.len() / 2).step_by(n / 4) {
        for c in 0..2 {
            for (i, z) in buf.iter_mut().enumerate() {
                let x = (center + i)
                    .checked_sub(n / 2)
                    .and_then(|j| pcm.get(j * 2 + c))
                    .copied()
                    .unwrap_or_default();
                *z = Complex32::new(x * weights[i], 0.0);
            }
            fft.process(&mut buf);
            for z in &buf[..=n / 2] {
                out.extend([z.re, z.im]);
            }
        }
    }
    Ok(out)
}

pub(super) fn inverse(output: Vec<f32>, n: usize, frames: usize) -> Result<Vec<Vec<f32>>> {
    if n == 0 {
        if output.len() != frames * 6 {
            return Err(invalid());
        }
        return Ok(output.chunks_exact(frames * 2).map(<[_]>::to_vec).collect());
    }
    let weights = window(n)?;
    let stride = (frames / (n / 4) + 1) * 2 * (n + 2);
    if output.len() != stride * 3 {
        return Err(invalid());
    }
    let fft = FftPlanner::new().plan_fft_inverse(n);
    let mut buf = vec![Complex32::default(); n];
    let mut result = Vec::new();
    for part in output.chunks_exact(stride) {
        let mut pcm = vec![0.0; frames * 2];
        let mut norm = vec![0.0; frames];
        for (k, bins) in part.chunks_exact(n + 2).enumerate() {
            let center = (k / 2) * (n / 4);
            let c = k % 2;
            for (i, z) in bins.as_chunks::<2>().0.iter().enumerate() {
                buf[i] = Complex32::new(z[0], z[1]);
                if i > 0 && i < n / 2 {
                    buf[n - i] = buf[i].conj();
                }
            }
            fft.process(&mut buf);
            for (i, z) in buf.iter().enumerate() {
                if let Some(j) = (center + i).checked_sub(n / 2).filter(|&j| j < frames) {
                    pcm[2 * j + c] += z.re * weights[i];
                    if c == 0 {
                        norm[j] += weights[i] * weights[i] * n as f32;
                    }
                }
            }
        }
        for (frame, scale) in pcm.as_chunks_mut::<2>().0.iter_mut().zip(norm) {
            frame[0] /= scale;
            frame[1] /= scale;
        }
        result.push(pcm);
    }
    Ok(result)
}

#[test]
fn centered_round_trip_including_edges() {
    let pcm: Vec<_> = (0..998).map(|i| (i as f32 * 0.23).sin()).collect();
    let spectrum = forward(pcm.clone(), 128).unwrap();
    let result = inverse(spectrum.repeat(3), 128, 499).unwrap();
    for part in result {
        for (a, b) in part.iter().zip(&pcm) {
            assert!((a - b).abs() < 1e-5);
        }
    }
}
