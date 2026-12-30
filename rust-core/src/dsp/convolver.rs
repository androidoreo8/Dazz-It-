//! Clean-room stereo uniform-partitioned overlap-save FFT convolver for WAV impulse responses.
//! Uses `realfft` (already in `Cargo.toml`) with all FFT/scratch/history buffers pre-allocated
//! during construction so `process_interleaved()` performs zero heap allocations.

use realfft::num_complex::Complex;
use realfft::{ComplexToReal, RealFftPlanner, RealToComplex};
use std::f64::consts::PI;
use std::fmt;
use std::sync::Arc;

pub const MAX_FILE_BYTES: usize = 32 * 1024 * 1024;
pub const MAX_SECONDS: usize = 3;
const SINC_ZEROS: f64 = 32.0;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ConvolverError {
    FileTooLarge,
    NotAWav,
    DamagedWav,
    UnsupportedChannels,
    UnsupportedSampleRate,
    UnsupportedFormat,
    SilentFile,
    TooLong,
}

impl fmt::Display for ConvolverError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let msg = match self {
            Self::FileTooLarge => "Impulse response file exceeds 32 MB",
            Self::NotAWav => "Choose a WAV file",
            Self::DamagedWav => "This WAV file is damaged",
            Self::UnsupportedChannels => "Use a WAV with 1, 2 or 4 channels",
            Self::UnsupportedSampleRate => "This sample rate isn't supported",
            Self::UnsupportedFormat => "Use a 16, 24 or 32-bit WAV",
            Self::SilentFile => "This file is silent",
            Self::TooLong => "Use a file up to 3 seconds long",
        };
        f.write_str(msg)
    }
}

impl std::error::Error for ConvolverError {}

/// Decoded impulse response:
/// - 1 channel: shared mono filter applied to L and R
/// - 2 channels: independent L and R filters
/// - 4 channels: true-stereo matrix (`LL`, `LR`, `RL`, `RR`)
#[derive(Debug, Clone, PartialEq)]
pub struct ImpulseWave {
    sample_rate: u32,
    channels: Vec<Vec<f32>>,
}

impl ImpulseWave {
    pub fn from_channels(
        sample_rate: u32,
        channels: Vec<Vec<f32>>,
    ) -> Result<Self, ConvolverError> {
        if !(8_000..=768_000).contains(&sample_rate) {
            return Err(ConvolverError::UnsupportedSampleRate);
        }
        if !matches!(channels.len(), 1 | 2 | 4) {
            return Err(ConvolverError::UnsupportedChannels);
        }
        let len = channels[0].len();
        if len == 0 || channels.iter().any(|c| c.len() != len) {
            return Err(ConvolverError::DamagedWav);
        }
        let mut peak = 0.0f32;
        for ch in &channels {
            for &v in ch {
                if !v.is_finite() {
                    return Err(ConvolverError::DamagedWav);
                }
                peak = peak.max(v.abs());
            }
        }
        if peak == 0.0 {
            return Err(ConvolverError::SilentFile);
        }
        let floor = peak * 1e-5;
        let mut end = len;
        while end > 1 && channels.iter().all(|c| c[end - 1].abs() < floor) {
            end -= 1;
        }
        if end > sample_rate as usize * MAX_SECONDS {
            return Err(ConvolverError::TooLong);
        }
        let trimmed = channels
            .into_iter()
            .map(|mut c| {
                c.truncate(end);
                c
            })
            .collect();
        Ok(Self {
            sample_rate,
            channels: trimmed,
        })
    }

    pub fn parse(wav: &[u8]) -> Result<Self, ConvolverError> {
        if wav.len() > MAX_FILE_BYTES {
            return Err(ConvolverError::FileTooLarge);
        }
        if wav.len() < 44 || &wav[0..4] != b"RIFF" || &wav[8..12] != b"WAVE" {
            return Err(ConvolverError::NotAWav);
        }
        let u16_le = |at: usize| u16::from_le_bytes([wav[at], wav[at + 1]]);
        let u32_le =
            |at: usize| u32::from_le_bytes([wav[at], wav[at + 1], wav[at + 2], wav[at + 3]]);

        let mut format = 0u16;
        let mut channel_count = 0usize;
        let mut rate = 0u32;
        let mut bits = 0u16;
        let mut data_at: Option<usize> = None;
        let mut data_size = 0usize;

        let mut at = 12usize;
        while at + 8 <= wav.len() {
            let tag = &wav[at..at + 4];
            let size = u32_le(at + 4) as usize;
            let body = at + 8;
            match tag {
                b"fmt " => {
                    if size < 16 || body.saturating_add(size) > wav.len() {
                        return Err(ConvolverError::DamagedWav);
                    }
                    format = u16_le(body);
                    channel_count = u16_le(body + 2) as usize;
                    rate = u32_le(body + 4);
                    bits = u16_le(body + 14);
                    if format == 0xFFFE && size >= 26 {
                        format = u16_le(body + 24);
                    }
                }
                b"data" if data_at.is_none() => {
                    data_at = Some(body);
                    data_size = size.min(wav.len() - body);
                }
                _ => {}
            }
            let Some(next) = body.checked_add(size).and_then(|n| n.checked_add(size & 1)) else {
                break;
            };
            if next > wav.len() {
                break;
            }
            at = next;
        }

        let data_at = data_at.ok_or(ConvolverError::DamagedWav)?;
        if format == 0 {
            return Err(ConvolverError::DamagedWav);
        }
        if !matches!(channel_count, 1 | 2 | 4) {
            return Err(ConvolverError::UnsupportedChannels);
        }
        if !(8_000..=768_000).contains(&rate) {
            return Err(ConvolverError::UnsupportedSampleRate);
        }
        let is_float = format == 3;
        let supported = (format == 1 && matches!(bits, 16 | 24 | 32)) || (is_float && bits == 32);
        if !supported {
            return Err(ConvolverError::UnsupportedFormat);
        }

        let bytes_per_sample = (bits / 8) as usize;
        let frames = data_size / (bytes_per_sample * channel_count);
        let mut all = vec![Vec::with_capacity(frames); channel_count];
        for n in 0..frames {
            for (ch, ch_buf) in all.iter_mut().enumerate() {
                let p = data_at + (n * channel_count + ch) * bytes_per_sample;
                let sample = if is_float {
                    f32::from_le_bytes([wav[p], wav[p + 1], wav[p + 2], wav[p + 3]])
                } else if bits == 16 {
                    i16::from_le_bytes([wav[p], wav[p + 1]]) as f32 / 32_768.0
                } else if bits == 24 {
                    let v =
                        (wav[p] as i32) | ((wav[p + 1] as i32) << 8) | ((wav[p + 2] as i32) << 16);
                    let signed = if v & 0x0080_0000 != 0 {
                        v | !0x00FF_FFFF
                    } else {
                        v
                    };
                    (signed << 8) as f32 / 2_147_483_648.0
                } else {
                    i32::from_le_bytes([wav[p], wav[p + 1], wav[p + 2], wav[p + 3]]) as f32
                        / 2_147_483_648.0
                };
                ch_buf.push(sample);
            }
        }
        Self::from_channels(rate, all)
    }

    pub fn sample_rate(&self) -> u32 {
        self.sample_rate
    }

    pub fn channels(&self) -> &[Vec<f32>] {
        &self.channels
    }

    pub fn len(&self) -> usize {
        self.channels[0].len()
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
}

/// Blackman-windowed sinc resampler matching `ImpulseResponse.kt`.
pub fn resample_sinc(taps: &[f32], from_rate: u32, to_rate: u32) -> Vec<f32> {
    if from_rate == to_rate || taps.is_empty() {
        return taps.to_vec();
    }
    let step = from_rate as f64 / to_rate as f64;
    let cutoff = 1.0f64.min(1.0 / step);
    let reach = SINC_ZEROS / cutoff;
    let lead = (reach / step).ceil() as isize;
    let size = (lead + (taps.len() as f64 / step).ceil() as isize + lead) as usize;
    let mut out = Vec::with_capacity(size);
    for n in 0..size {
        let centre = (n as isize - lead) as f64 * step;
        let start = (centre - reach).ceil().max(0.0) as usize;
        let end = ((centre + reach) as isize)
            .min(taps.len() as isize - 1)
            .max(-1);
        let mut sum = 0.0f64;
        if end >= start as isize {
            for (k, &tap) in taps[start..=end as usize].iter().enumerate() {
                let x = centre - (start + k) as f64;
                let angle = PI * x * cutoff;
                let sinc = if angle.abs() < 1e-9 {
                    1.0
                } else {
                    angle.sin() / angle
                };
                let phase = PI * x / reach;
                let window = 0.42 + 0.5 * phase.cos() + 0.08 * (2.0 * phase).cos();
                sum += f64::from(tap) * sinc * window;
            }
        }
        out.push((sum * cutoff * step) as f32);
    }
    out
}

fn default_block_size(sample_rate: u32) -> usize {
    if sample_rate <= 50_000 {
        1024
    } else if sample_rate <= 100_000 {
        2048
    } else if sample_rate <= 200_000 {
        4096
    } else {
        8192
    }
}

fn safe_gain(ll: &[f32], lr: &[f32], rl: &[f32], rr: &[f32]) -> f32 {
    let mut size = 1024usize;
    while size < ll.len() {
        size *= 2;
    }
    let mut planner = RealFftPlanner::<f32>::new();
    let r2c = planner.plan_fft_forward(size);
    let mut time = vec![0.0f32; size];
    let mut spec_a = r2c.make_output_vec();
    let mut spec_b = r2c.make_output_vec();
    let mut scratch = r2c.make_scratch_vec();

    let mut loudest = |a: &[f32], b: &[f32]| -> f32 {
        time.fill(0.0);
        time[..a.len()].copy_from_slice(a);
        let _ = r2c.process_with_scratch(&mut time, &mut spec_a, &mut scratch);

        time.fill(0.0);
        time[..b.len()].copy_from_slice(b);
        let _ = r2c.process_with_scratch(&mut time, &mut spec_b, &mut scratch);

        let mut top = 0.0f32;
        for (ca, cb) in spec_a.iter().zip(spec_b.iter()) {
            top = top.max(ca.norm() + cb.norm());
        }
        top
    };

    let peak = loudest(ll, rl).max(loudest(lr, rr));
    1.0 / peak.max(1.0)
}

#[inline]
fn mac_complex(dst: &mut [Complex<f32>], x: &[Complex<f32>], h: &[Complex<f32>]) {
    for ((d, &xv), &hv) in dst.iter_mut().zip(x.iter()).zip(h.iter()) {
        d.re += xv.re * hv.re - xv.im * hv.im;
        d.im += xv.re * hv.im + xv.im * hv.re;
    }
}

struct FftEngine {
    r2c: Arc<dyn RealToComplex<f32>>,
    c2r: Arc<dyn ComplexToReal<f32>>,
    fwd_scratch: Vec<Complex<f32>>,
    inv_scratch: Vec<Complex<f32>>,
}

/// Stereo partitioned FFT convolver.
/// Call `empty()` for a zero-cost inactive placeholder.
pub struct Convolver {
    enabled: bool,
    block: usize,
    ir_len: usize,
    parts: usize,
    true_stereo: bool,
    inv_fft_size: f32,
    fft: Option<FftEngine>,
    ir_ll: Vec<Vec<Complex<f32>>>,
    ir_rr: Vec<Vec<Complex<f32>>>,
    ir_lr: Vec<Vec<Complex<f32>>>,
    ir_rl: Vec<Vec<Complex<f32>>>,
    history_l: Vec<Vec<Complex<f32>>>,
    history_r: Vec<Vec<Complex<f32>>>,
    input_l: Vec<f32>,
    input_r: Vec<f32>,
    time_scratch: Vec<f32>,
    sum_l: Vec<Complex<f32>>,
    sum_r: Vec<Complex<f32>>,
    out_l: Vec<f32>,
    out_r: Vec<f32>,
    newest: usize,
    filled: usize,
}

impl Convolver {
    /// Inactive convolver with zero large allocations.
    pub fn empty() -> Self {
        Self {
            enabled: false,
            block: 0,
            ir_len: 0,
            parts: 0,
            true_stereo: false,
            inv_fft_size: 1.0,
            fft: None,
            ir_ll: Vec::new(),
            ir_rr: Vec::new(),
            ir_lr: Vec::new(),
            ir_rl: Vec::new(),
            history_l: Vec::new(),
            history_r: Vec::new(),
            input_l: Vec::new(),
            input_r: Vec::new(),
            time_scratch: Vec::new(),
            sum_l: Vec::new(),
            sum_r: Vec::new(),
            out_l: Vec::new(),
            out_r: Vec::new(),
            newest: 0,
            filled: 0,
        }
    }

    pub fn from_wav(wav_bytes: &[u8], sample_rate: u32) -> Result<Self, ConvolverError> {
        let wave = ImpulseWave::parse(wav_bytes)?;
        Ok(Self::from_impulse(&wave, sample_rate))
    }

    pub fn from_impulse(wave: &ImpulseWave, sample_rate: u32) -> Self {
        Self::from_wave(wave, sample_rate)
    }

    pub fn from_wave(wave: &ImpulseWave, sample_rate: u32) -> Self {
        Self::from_impulse_with_block(wave, sample_rate, default_block_size(sample_rate))
    }

    pub fn from_impulse_with_block(wave: &ImpulseWave, sample_rate: u32, block: usize) -> Self {
        let block = block.max(16).next_power_of_two();
        let fft_size = block * 2;
        let bins = block + 1;

        let resampled: Vec<Vec<f32>> = wave
            .channels
            .iter()
            .map(|c| resample_sinc(c, wave.sample_rate, sample_rate))
            .collect();
        let ir_len = resampled[0].len();
        let silent = vec![0.0f32; ir_len];

        let ll = &resampled[0];
        let (lr, rl, rr, true_stereo) = match resampled.len() {
            4 => (&resampled[1], &resampled[2], &resampled[3], true),
            2 => (&silent, &silent, &resampled[1], false),
            _ => (&silent, &silent, &resampled[0], false),
        };
        let gain = safe_gain(ll, lr, rl, rr);

        let parts = ir_len.div_ceil(block).max(1);
        let mut planner = RealFftPlanner::<f32>::new();
        let r2c = planner.plan_fft_forward(fft_size);
        let c2r = planner.plan_fft_inverse(fft_size);
        let mut fwd_scratch = r2c.make_scratch_vec();
        let inv_scratch = c2r.make_scratch_vec();
        let mut time_scratch = vec![0.0f32; fft_size];

        let mut partition = |taps: &[f32]| -> Vec<Vec<Complex<f32>>> {
            (0..parts)
                .map(|p| {
                    time_scratch.fill(0.0);
                    let start = p * block;
                    let end = (start + block).min(taps.len());
                    if start < end {
                        for (dst, &src) in time_scratch[..end - start]
                            .iter_mut()
                            .zip(&taps[start..end])
                        {
                            *dst = src * gain;
                        }
                    }
                    let mut spec = vec![Complex::new(0.0, 0.0); bins];
                    let _ =
                        r2c.process_with_scratch(&mut time_scratch, &mut spec, &mut fwd_scratch);
                    spec
                })
                .collect()
        };

        let ir_ll = partition(ll);
        let ir_rr = if resampled.len() == 1 {
            ir_ll.clone()
        } else {
            partition(rr)
        };
        let (ir_lr, ir_rl) = if true_stereo {
            (partition(lr), partition(rl))
        } else {
            (Vec::new(), Vec::new())
        };

        time_scratch.fill(0.0);
        Self {
            enabled: true,
            block,
            ir_len,
            parts,
            true_stereo,
            inv_fft_size: 1.0 / fft_size as f32,
            fft: Some(FftEngine {
                r2c,
                c2r,
                fwd_scratch,
                inv_scratch,
            }),
            ir_ll,
            ir_rr,
            ir_lr,
            ir_rl,
            history_l: vec![vec![Complex::new(0.0, 0.0); bins]; parts],
            history_r: vec![vec![Complex::new(0.0, 0.0); bins]; parts],
            input_l: vec![0.0; fft_size],
            input_r: vec![0.0; fft_size],
            time_scratch,
            sum_l: vec![Complex::new(0.0, 0.0); bins],
            sum_r: vec![Complex::new(0.0, 0.0); bins],
            out_l: vec![0.0; block],
            out_r: vec![0.0; block],
            newest: 0,
            filled: 0,
        }
    }

    pub fn set_enabled(&mut self, enabled: bool) {
        if self.enabled == enabled {
            return;
        }
        self.enabled = enabled;
        if !enabled {
            self.reset();
        }
    }

    #[inline]
    pub fn is_active(&self) -> bool {
        self.enabled && self.parts > 0
    }

    /// Algorithmic latency in stereo frames (`block` when active, `0` when inactive).
    #[inline]
    pub fn delay_frames(&self) -> usize {
        if self.is_active() {
            self.block
        } else {
            0
        }
    }

    /// Total silent frames needed at EOF to flush both latency and IR ring-out tail.
    #[inline]
    pub fn tail_frames(&self) -> usize {
        if self.is_active() {
            self.block + self.ir_len.saturating_sub(1)
        } else {
            0
        }
    }

    pub fn reset(&mut self) {
        for part in &mut self.history_l {
            part.fill(Complex::new(0.0, 0.0));
        }
        for part in &mut self.history_r {
            part.fill(Complex::new(0.0, 0.0));
        }
        self.input_l.fill(0.0);
        self.input_r.fill(0.0);
        self.time_scratch.fill(0.0);
        self.sum_l.fill(Complex::new(0.0, 0.0));
        self.sum_r.fill(Complex::new(0.0, 0.0));
        self.out_l.fill(0.0);
        self.out_r.fill(0.0);
        self.newest = 0;
        self.filled = 0;
    }

    /// Process stereo interleaved samples in place with zero heap allocations.
    /// Exact no-op when inactive.
    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        if !self.is_active() {
            return;
        }
        let block = self.block;
        for frame in samples.as_chunks_mut::<2>().0 {
            let l = if frame[0].is_finite() { frame[0] } else { 0.0 };
            let r = if frame[1].is_finite() { frame[1] } else { 0.0 };
            self.input_l[block + self.filled] = l;
            self.input_r[block + self.filled] = r;
            frame[0] = self.out_l[self.filled];
            frame[1] = self.out_r[self.filled];
            self.filled += 1;
            if self.filled == block {
                self.run_block();
                self.filled = 0;
            }
        }
    }

    fn run_block(&mut self) {
        let Some(fft) = self.fft.as_mut() else {
            return;
        };
        let block = self.block;
        let fft_size = block * 2;
        self.newest = if self.newest == 0 {
            self.parts - 1
        } else {
            self.newest - 1
        };

        self.time_scratch.copy_from_slice(&self.input_l);
        let _ = fft.r2c.process_with_scratch(
            &mut self.time_scratch,
            &mut self.history_l[self.newest],
            &mut fft.fwd_scratch,
        );

        self.time_scratch.copy_from_slice(&self.input_r);
        let _ = fft.r2c.process_with_scratch(
            &mut self.time_scratch,
            &mut self.history_r[self.newest],
            &mut fft.fwd_scratch,
        );

        self.sum_l.fill(Complex::new(0.0, 0.0));
        self.sum_r.fill(Complex::new(0.0, 0.0));
        for p in 0..self.parts {
            let at = (self.newest + p) % self.parts;
            mac_complex(&mut self.sum_l, &self.history_l[at], &self.ir_ll[p]);
            mac_complex(&mut self.sum_r, &self.history_r[at], &self.ir_rr[p]);
            if self.true_stereo {
                mac_complex(&mut self.sum_l, &self.history_r[at], &self.ir_rl[p]);
                mac_complex(&mut self.sum_r, &self.history_l[at], &self.ir_lr[p]);
            }
        }

        // RealFFT inverse requires strictly zero imaginary components at DC and Nyquist.
        self.sum_l[0].im = 0.0;
        self.sum_l[block].im = 0.0;
        self.sum_r[0].im = 0.0;
        self.sum_r[block].im = 0.0;

        let scale = self.inv_fft_size;
        let _ = fft.c2r.process_with_scratch(
            &mut self.sum_l,
            &mut self.time_scratch,
            &mut fft.inv_scratch,
        );
        for (dst, &src) in self
            .out_l
            .iter_mut()
            .zip(&self.time_scratch[block..fft_size])
        {
            *dst = src * scale;
        }

        let _ = fft.c2r.process_with_scratch(
            &mut self.sum_r,
            &mut self.time_scratch,
            &mut fft.inv_scratch,
        );
        for (dst, &src) in self
            .out_r
            .iter_mut()
            .zip(&self.time_scratch[block..fft_size])
        {
            *dst = src * scale;
        }

        self.input_l.copy_within(block..fft_size, 0);
        self.input_r.copy_within(block..fft_size, 0);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn build_wav(format: u16, sample_rate: u32, channels: u16, bits: u16, data: &[u8]) -> Vec<u8> {
        let mut out = Vec::new();
        let byte_rate = sample_rate * channels as u32 * (bits / 8) as u32;
        let block_align = channels * (bits / 8);
        let fmt_size = if format == 0xFFFE { 40u32 } else { 16u32 };
        let riff_size = 4 + (8 + fmt_size) + (8 + data.len() as u32 + (data.len() as u32 & 1));
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&riff_size.to_le_bytes());
        out.extend_from_slice(b"WAVE");
        out.extend_from_slice(b"fmt ");
        out.extend_from_slice(&fmt_size.to_le_bytes());
        out.extend_from_slice(&format.to_le_bytes());
        out.extend_from_slice(&channels.to_le_bytes());
        out.extend_from_slice(&sample_rate.to_le_bytes());
        out.extend_from_slice(&byte_rate.to_le_bytes());
        out.extend_from_slice(&block_align.to_le_bytes());
        out.extend_from_slice(&bits.to_le_bytes());
        if format == 0xFFFE {
            out.extend_from_slice(&22u16.to_le_bytes()); // cbSize
            out.extend_from_slice(&bits.to_le_bytes()); // valid bits
            out.extend_from_slice(&0u32.to_le_bytes()); // channel mask
            out.extend_from_slice(&1u16.to_le_bytes()); // PCM subformat
            out.extend_from_slice(&[0u8; 14]);
        }
        out.extend_from_slice(b"data");
        out.extend_from_slice(&(data.len() as u32).to_le_bytes());
        out.extend_from_slice(data);
        if data.len() & 1 == 1 {
            out.push(0);
        }
        out
    }

    #[test]
    fn empty_convolver_is_bit_transparent() {
        let mut c = Convolver::empty();
        assert!(!c.is_active());
        assert_eq!(c.delay_frames(), 0);
        assert_eq!(c.tail_frames(), 0);
        let mut samples = [-0.0f32, 0.5, f32::from_bits(0x7fc0_0001), -1.0];
        let bits = samples.map(f32::to_bits);
        c.process_interleaved(&mut samples);
        assert_eq!(samples.map(f32::to_bits), bits);
    }

    #[test]
    fn wav_parser_supports_pcm_float_extensible_and_rejects_bad_files() {
        // 16-bit mono impulse + trailing zeros trimmed
        let mut data16 = Vec::new();
        for s in [16384i16, 0, 0, 0] {
            data16.extend_from_slice(&s.to_le_bytes());
        }
        let wav16 = build_wav(1, 48_000, 1, 16, &data16);
        let parsed16 = ImpulseWave::parse(&wav16).unwrap();
        assert_eq!(parsed16.sample_rate(), 48_000);
        assert_eq!(parsed16.channels().len(), 1);
        assert_eq!(parsed16.len(), 1);
        assert!((parsed16.channels()[0][0] - 0.5).abs() < 1e-4);

        // 24-bit stereo
        let mut data24 = Vec::new();
        for s in [0x40_00_00i32, -0x40_00_00i32] {
            data24.extend_from_slice(&s.to_le_bytes()[..3]);
        }
        let wav24 = build_wav(1, 44_100, 2, 24, &data24);
        let parsed24 = ImpulseWave::parse(&wav24).unwrap();
        assert_eq!(parsed24.channels().len(), 2);
        assert!((parsed24.channels()[0][0] - 0.5).abs() < 1e-5);
        assert!((parsed24.channels()[1][0] + 0.5).abs() < 1e-5);

        // 32-bit float
        let mut data_f32 = Vec::new();
        data_f32.extend_from_slice(&0.75f32.to_le_bytes());
        let wav_f32 = build_wav(3, 96_000, 1, 32, &data_f32);
        let parsed_f32 = ImpulseWave::parse(&wav_f32).unwrap();
        assert!((parsed_f32.channels()[0][0] - 0.75).abs() < 1e-6);

        // Extensible 0xFFFE PCM 16-bit
        let wav_ext = build_wav(0xFFFE, 48_000, 1, 16, &data16);
        assert!(ImpulseWave::parse(&wav_ext).is_ok());

        // Errors
        assert_eq!(ImpulseWave::parse(b"nope"), Err(ConvolverError::NotAWav));
        let silent = build_wav(1, 48_000, 1, 16, &[0u8; 16]);
        assert_eq!(ImpulseWave::parse(&silent), Err(ConvolverError::SilentFile));
        let bad_ch = build_wav(1, 48_000, 3, 16, &[1u8; 12]);
        assert_eq!(
            ImpulseWave::parse(&bad_ch),
            Err(ConvolverError::UnsupportedChannels)
        );
        let bad_rate = build_wav(1, 4_000, 1, 16, &[1u8; 4]);
        assert_eq!(
            ImpulseWave::parse(&bad_rate),
            Err(ConvolverError::UnsupportedSampleRate)
        );
        let nan_wav = build_wav(3, 48_000, 1, 32, &f32::NAN.to_le_bytes());
        assert_eq!(
            ImpulseWave::parse(&nan_wav),
            Err(ConvolverError::DamagedWav)
        );
    }

    #[test]
    fn dirac_impulse_identity_and_exact_delay() {
        let wave = ImpulseWave::from_channels(48_000, vec![vec![1.0]]).unwrap();
        let mut c = Convolver::from_impulse_with_block(&wave, 48_000, 32);
        assert!(c.is_active());
        assert_eq!(c.delay_frames(), 32);
        assert_eq!(c.tail_frames(), 32);

        let mut samples = vec![0.0f32; 2 * 128];
        samples[0] = 0.75; // L impulse at frame 0
        samples[1] = -0.25; // R impulse at frame 0
        samples[10] = 0.4; // L impulse at frame 5
                           // Process in irregular chunk sizes to verify buffering invariance.
        for chunk in samples.chunks_mut(14) {
            c.process_interleaved(chunk);
        }
        let frames = samples.as_chunks::<2>().0;
        assert!((frames[32][0] - 0.75).abs() < 1e-6);
        assert!((frames[32][1] + 0.25).abs() < 1e-6);
        assert!((frames[37][0] - 0.4).abs() < 1e-6);
        for (idx, frame) in frames.iter().enumerate() {
            if idx != 32 && idx != 37 {
                assert!(frame[0].abs() < 1e-6, "frame {idx} L={}", frame[0]);
                assert!(frame[1].abs() < 1e-6, "frame {idx} R={}", frame[1]);
            }
        }
    }

    #[test]
    fn multi_partition_delayed_impulse_and_reset() {
        let mut ir = vec![0.0f32; 50];
        ir[49] = 1.0; // delay > block size (32) -> spans 2 partitions
        let wave = ImpulseWave::from_channels(48_000, vec![ir]).unwrap();
        let mut c = Convolver::from_impulse_with_block(&wave, 48_000, 32);
        assert_eq!(c.tail_frames(), 32 + 49);

        let mut samples = vec![0.0f32; 2 * 160];
        samples[0] = 0.8;
        c.process_interleaved(&mut samples);
        let frames = samples.as_chunks::<2>().0;
        assert!((frames[32 + 49][0] - 0.8).abs() < 1e-6);
        assert!(frames[32][0].abs() < 1e-6);

        c.reset();
        let mut silence = vec![0.0f32; 2 * 128];
        c.process_interleaved(&mut silence);
        assert!(silence.iter().all(|&s| s == 0.0));
    }

    #[test]
    fn stereo_independence_and_true_stereo_matrix() {
        // 2-channel IR: L passes unity, R delays by 3 frames
        let ll = vec![1.0, 0.0, 0.0, 0.0];
        let rr = vec![0.0, 0.0, 0.0, 1.0];
        let wave2 = ImpulseWave::from_channels(48_000, vec![ll, rr]).unwrap();
        let mut c2 = Convolver::from_impulse_with_block(&wave2, 48_000, 16);
        let mut buf2 = vec![0.0f32; 2 * 64];
        buf2[0] = 1.0; // L only
        c2.process_interleaved(&mut buf2);
        let f2 = buf2.as_chunks::<2>().0;
        assert!((f2[16][0] - 1.0).abs() < 1e-6);
        assert!(f2.iter().all(|f| f[1].abs() < 1e-6));

        // 4-channel true-stereo IR: LR = 0.5, RL = 0.25, LL = 0.5, RR = 0.5
        let wave4 =
            ImpulseWave::from_channels(48_000, vec![vec![0.5], vec![0.5], vec![0.25], vec![0.5]])
                .unwrap();
        let mut c4 = Convolver::from_impulse_with_block(&wave4, 48_000, 16);
        let mut buf4 = vec![0.0f32; 2 * 64];
        buf4[0] = 1.0; // InL = 1, InR = 0 -> OutL = LL, OutR = LR
        c4.process_interleaved(&mut buf4);
        let f4 = buf4.as_chunks::<2>().0;
        assert!((f4[16][0] - 0.5).abs() < 1e-6);
        assert!((f4[16][1] - 0.5).abs() < 1e-6);

        c4.reset();
        let mut buf4r = vec![0.0f32; 2 * 64];
        buf4r[1] = 1.0; // InL = 0, InR = 1 -> OutL = RL, OutR = RR
        c4.process_interleaved(&mut buf4r);
        let f4r = buf4r.as_chunks::<2>().0;
        assert!((f4r[16][0] - 0.25).abs() < 1e-6);
        assert!((f4r[16][1] - 0.5).abs() < 1e-6);
    }

    #[test]
    fn sinc_resampler_preserves_filter_dc_gain() {
        let ir = vec![1.0f32; 200];
        let ir_sum: f32 = ir.iter().sum();

        let up = resample_sinc(&ir, 44_100, 48_000);
        assert!(up.len() > ir.len());
        let up_sum: f32 = up.iter().sum();
        assert!(
            (up_sum - ir_sum).abs() < 0.5,
            "up_sum={up_sum} expected={ir_sum}"
        );

        let down = resample_sinc(&ir, 48_000, 44_100);
        assert!(down.len() < up.len());
        let down_sum: f32 = down.iter().sum();
        assert!(
            (down_sum - ir_sum).abs() < 0.5,
            "down_sum={down_sum} expected={ir_sum}"
        );
    }
}
