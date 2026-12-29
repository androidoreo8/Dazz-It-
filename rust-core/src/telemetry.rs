//! Zero-allocation live audio telemetry, stereo VU/peak/RMS meters,
//! 2048-point real FFT logarithmic spectrum analyzer, and 64-point
//! oscilloscope decimator.
//!
//! Clean-room Rust replacement for the hot DSP loop in `LiveAudioTelemetryBus.kt`.
//! Uses only `std` and `realfft`.

use std::f32::consts::PI;
use std::sync::Arc;

use realfft::num_complex::Complex;
use realfft::{RealFftPlanner, RealToComplex};

/// Fixed 2048-sample FFT window size (must remain a power of two).
pub const FFT_SIZE: usize = 2048;
/// Single-sided FFT bin count (DC..=Nyquist).
pub const FFT_HALF: usize = FFT_SIZE / 2;
/// Ring buffer mask for wrapping power-of-two indices.
const RING_MASK: usize = FFT_SIZE - 1;
/// Compact oscilloscope trace length returned in each snapshot.
pub const WAVEFORM_POINTS: usize = 64;
/// Default logarithmic spectrum bin count (matches `LiveAudioTelemetrySnapshot`).
pub const DEFAULT_BIN_COUNT: usize = 48;
/// Upper guard on requested spectrum bin count.
pub const MAX_BIN_COUNT: usize = 256;
/// Floor in dBFS for peak/RMS meters.
pub const MIN_DB: f32 = -60.0;
/// Floor in dBFS for FFT spectrum normalization.
pub const MIN_SPECTRUM_DB: f32 = -72.0;
/// Lower frequency bound for logarithmic binning (Hz).
pub const MIN_FREQ_HZ: f32 = 25.0;
/// Upper frequency cap for logarithmic binning (Hz), further capped to Nyquist.
pub const MAX_FREQ_HZ: f32 = 20_000.0;
/// Clipping indicator latch threshold (linear full-scale amplitude).
const CLIP_THRESHOLD: f32 = 0.998;
/// Minimum valid sample rate guard (Hz).
const MIN_SAMPLE_RATE_HZ: u32 = 8_000;
/// Ballistic smoothing coefficients for stereo VU meters.
const VU_ATTACK: f32 = 0.55;
const VU_DECAY: f32 = 0.16;
/// Ballistic smoothing coefficients for spectrum bins (`0.0..=1.0`).
const SPECTRUM_ATTACK: f32 = 0.65;
const SPECTRUM_DECAY: f32 = 0.22;
/// Snap smoothed values strictly below this threshold to exact `0.0`.
const SILENCE_EPSILON: f32 = 1e-4;

/// Immutable telemetry snapshot delivered to UI meters, spectrum analyzers,
/// and compact oscilloscope views.
#[derive(Debug, Clone, PartialEq)]
pub struct TelemetrySnapshot {
    pub is_active: bool,
    pub sample_rate_hz: u32,
    pub left_peak_db: f32,
    pub right_peak_db: f32,
    pub left_rms_db: f32,
    pub right_rms_db: f32,
    pub left_vu: f32,
    pub right_vu: f32,
    pub left_clipped: bool,
    pub right_clipped: bool,
    /// Log-spaced frequency bins smoothed with attack/decay ballistics in `0.0..=1.0`.
    pub bins: Vec<f32>,
    /// Compact 64-point mono oscilloscope waveform decimated from the latest window.
    pub waveform: [f32; WAVEFORM_POINTS],
    pub min_freq_hz: f32,
    pub max_freq_hz: f32,
    pub estimated_cutoff_hz: Option<f32>,
    /// Timestamp (`now_ms`) when this snapshot's FFT was computed.
    pub computed_at_ms: u64,
}

impl Default for TelemetrySnapshot {
    fn default() -> Self {
        Self {
            is_active: false,
            sample_rate_hz: 48_000,
            left_peak_db: MIN_DB,
            right_peak_db: MIN_DB,
            left_rms_db: MIN_DB,
            right_rms_db: MIN_DB,
            left_vu: 0.0,
            right_vu: 0.0,
            left_clipped: false,
            right_clipped: false,
            bins: vec![0.0; DEFAULT_BIN_COUNT],
            waveform: [0.0; WAVEFORM_POINTS],
            min_freq_hz: MIN_FREQ_HZ,
            max_freq_hz: MAX_FREQ_HZ,
            estimated_cutoff_hz: None,
            computed_at_ms: 0,
        }
    }
}

/// Real-time audio telemetry engine with zero-allocation audio-thread ingestion
/// and cached, rate-throttled FFT snapshot generation.
pub struct TelemetryEngine {
    /// When `false` (screen off / hidden / no visualizer subscribed),
    /// [`Self::push_interleaved_f32`] returns immediately doing zero work.
    active_readers: bool,
    /// Whether live audio samples have been pushed since creation or [`Self::mark_idle`].
    has_samples: bool,
    sample_rate_hz: u32,

    /// Pre-allocated circular mono mix buffer for FFT and oscilloscope reads.
    ring: Box<[f32; FFT_SIZE]>,
    write_index: usize,

    /// Latest instantaneous stereo meters (linear amplitude `0.0..`).
    peak_left: f32,
    peak_right: f32,
    rms_left: f32,
    rms_right: f32,
    /// Smoothed ballistic VU meters (`0.0..=1.0`).
    vu_left: f32,
    vu_right: f32,
    /// Latched clip indicators.
    left_clipped: bool,
    right_clipped: bool,

    /// Pre-allocated Hann window weights.
    hann_window: Box<[f32; FFT_SIZE]>,
    /// Reusable `realfft` forward plan and scratch/I/O buffers.
    r2c: Arc<dyn RealToComplex<f32>>,
    fft_input: Vec<f32>,
    fft_output: Vec<Complex<f32>>,
    fft_scratch: Vec<Complex<f32>>,
    mag_db: Box<[f32; FFT_HALF + 1]>,

    /// Precomputed logarithmic bin edges for `(cached_bin_count, cached_sample_rate)`.
    bin_edges: Vec<f32>,
    smoothed_bins: Vec<f32>,
    cached_bin_count: usize,
    cached_sample_rate: u32,

    /// Rate-throttle cache metadata.
    last_fft_ms: Option<u64>,
    cached_snapshot: Option<TelemetrySnapshot>,
    fft_run_count: u64,
}

impl Default for TelemetryEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl TelemetryEngine {
    /// Creates a new telemetry engine with all DSP buffers pre-allocated.
    ///
    /// Starts with `active_readers == false` so playback incurs zero overhead
    /// until a UI reader subscribes via [`Self::set_active_readers`].
    pub fn new() -> Self {
        let mut planner = RealFftPlanner::<f32>::new();
        let r2c = planner.plan_fft_forward(FFT_SIZE);
        let fft_input = r2c.make_input_vec();
        let fft_output = r2c.make_output_vec();
        let fft_scratch = r2c.make_scratch_vec();

        let mut hann_window = Box::new([0.0f32; FFT_SIZE]);
        let denom = (FFT_SIZE - 1) as f32;
        for (i, w) in hann_window.iter_mut().enumerate() {
            *w = 0.5 * (1.0 - (2.0 * PI * i as f32 / denom).cos());
        }

        let mut bin_edges = Vec::with_capacity(MAX_BIN_COUNT + 1);
        build_log_bin_edges(&mut bin_edges, DEFAULT_BIN_COUNT, 48_000);

        Self {
            active_readers: false,
            has_samples: false,
            sample_rate_hz: 48_000,
            ring: Box::new([0.0f32; FFT_SIZE]),
            write_index: 0,
            peak_left: 0.0,
            peak_right: 0.0,
            rms_left: 0.0,
            rms_right: 0.0,
            vu_left: 0.0,
            vu_right: 0.0,
            left_clipped: false,
            right_clipped: false,
            hann_window,
            r2c,
            fft_input,
            fft_output,
            fft_scratch,
            mag_db: Box::new([MIN_SPECTRUM_DB; FFT_HALF + 1]),
            bin_edges,
            smoothed_bins: vec![0.0; DEFAULT_BIN_COUNT],
            cached_bin_count: DEFAULT_BIN_COUNT,
            cached_sample_rate: 48_000,
            last_fft_ms: None,
            cached_snapshot: None,
            fft_run_count: 0,
        }
    }

    /// Enables or disables hot-path telemetry collection.
    pub fn set_active_readers(&mut self, active: bool) {
        self.active_readers = active;
    }

    /// Returns whether telemetry ingestion is currently active.
    pub fn has_active_readers(&self) -> bool {
        self.active_readers
    }

    /// Returns the total number of FFT transforms executed (useful for diagnostics/tests).
    pub fn fft_run_count(&self) -> u64 {
        self.fft_run_count
    }

    /// Returns the current ring buffer write cursor.
    pub fn write_index(&self) -> usize {
        self.write_index
    }

    /// Returns the latest cached snapshot without triggering an FFT.
    pub fn cached_snapshot(&self) -> Option<&TelemetrySnapshot> {
        self.cached_snapshot.as_ref()
    }

    /// Marks playback idle so meters and spectrum decay cleanly toward silence.
    pub fn mark_idle(&mut self) {
        self.has_samples = false;
        self.peak_left = 0.0;
        self.peak_right = 0.0;
        self.rms_left = 0.0;
        self.rms_right = 0.0;
    }

    /// Clears the latched left/right clipping indicators.
    pub fn reset_clips(&mut self) {
        self.left_clipped = false;
        self.right_clipped = false;
    }

    /// Resets all ring buffers, meters, smoothing states, and caches.
    pub fn reset(&mut self) {
        self.has_samples = false;
        self.sample_rate_hz = 48_000;
        self.ring.fill(0.0);
        self.write_index = 0;
        self.peak_left = 0.0;
        self.peak_right = 0.0;
        self.rms_left = 0.0;
        self.rms_right = 0.0;
        self.vu_left = 0.0;
        self.vu_right = 0.0;
        self.left_clipped = false;
        self.right_clipped = false;
        self.mag_db.fill(MIN_SPECTRUM_DB);
        self.smoothed_bins.fill(0.0);
        self.last_fft_ms = None;
        self.cached_snapshot = None;
        self.fft_run_count = 0;
    }

    /// Zero-allocation audio-thread tap for interleaved `f32` PCM (`-1.0..=+1.0`).
    ///
    /// Returns immediately with zero work when `active_readers == false`,
    /// `samples` is empty, or `channels == 0`.
    pub fn push_interleaved_f32(&mut self, samples: &[f32], sample_rate: u32, channels: usize) {
        if !self.active_readers || samples.is_empty() || channels == 0 {
            return;
        }

        let frames = samples.len() / channels;
        if frames == 0 {
            return;
        }

        let mut peak_l = 0.0f32;
        let mut peak_r = 0.0f32;
        let mut sum_sq_l = 0.0f64;
        let mut sum_sq_r = 0.0f64;
        let mut idx = self.write_index;

        for frame in samples.chunks_exact(channels) {
            let l = sanitize_sample(frame[0]);
            let r = if channels >= 2 {
                sanitize_sample(frame[1])
            } else {
                l
            };

            let abs_l = l.abs();
            let abs_r = r.abs();
            if abs_l > peak_l {
                peak_l = abs_l;
            }
            if abs_r > peak_r {
                peak_r = abs_r;
            }

            sum_sq_l += f64::from(l) * f64::from(l);
            sum_sq_r += f64::from(r) * f64::from(r);

            self.ring[idx & RING_MASK] = 0.5 * (l + r);
            idx = idx.wrapping_add(1);
        }

        let inv_frames = 1.0 / frames as f64;
        let rms_l = (sum_sq_l * inv_frames).sqrt() as f32;
        let rms_r = (sum_sq_r * inv_frames).sqrt() as f32;

        self.write_index = idx;
        if sample_rate > 0 {
            self.sample_rate_hz = sample_rate.max(MIN_SAMPLE_RATE_HZ);
        }

        self.peak_left = peak_l;
        self.peak_right = peak_r;
        self.rms_left = rms_l;
        self.rms_right = rms_r;
        self.vu_left = smooth_ballistic(self.vu_left, rms_l.clamp(0.0, 1.0), VU_ATTACK, VU_DECAY);
        self.vu_right = smooth_ballistic(self.vu_right, rms_r.clamp(0.0, 1.0), VU_ATTACK, VU_DECAY);

        if peak_l >= CLIP_THRESHOLD {
            self.left_clipped = true;
        }
        if peak_r >= CLIP_THRESHOLD {
            self.right_clipped = true;
        }
        self.has_samples = true;
    }

    /// Computes a cached, rate-throttled [`TelemetrySnapshot`].
    ///
    /// If called within `min_interval_ms` of the last FFT for the same `bin_count`
    /// and sample rate, returns the cached snapshot immediately without re-running
    /// the 2048-point FFT.
    pub fn compute_snapshot(
        &mut self,
        bin_count: usize,
        now_ms: u64,
        min_interval_ms: u64,
    ) -> TelemetrySnapshot {
        let bins = bin_count.clamp(1, MAX_BIN_COUNT);
        let sr = self.sample_rate_hz.max(MIN_SAMPLE_RATE_HZ);

        if let Some(last_ms) = self.last_fft_ms {
            let within_interval = now_ms.saturating_sub(last_ms) < min_interval_ms;
            if within_interval && self.cached_bin_count == bins && self.cached_sample_rate == sr {
                if let Some(cached) = self.cached_snapshot.as_ref() {
                    return cached.clone();
                }
            }
        }

        if self.cached_bin_count != bins || self.cached_sample_rate != sr {
            build_log_bin_edges(&mut self.bin_edges, bins, sr);
            self.smoothed_bins.resize(bins, 0.0);
            if self.cached_bin_count != bins {
                self.smoothed_bins.fill(0.0);
            }
            self.cached_bin_count = bins;
            self.cached_sample_rate = sr;
        }

        let max_freq_hz = (sr as f32 * 0.5).clamp(MIN_FREQ_HZ * 2.0, MAX_FREQ_HZ);
        let mut waveform = [0.0f32; WAVEFORM_POINTS];
        let mut cutoff = None;

        if self.has_samples {
            self.run_fft_and_smooth(sr);
            self.decimate_waveform(&mut waveform);
            cutoff = estimate_high_frequency_cutoff(&self.mag_db, sr);
        } else {
            self.vu_left = smooth_ballistic(self.vu_left, 0.0, VU_ATTACK, VU_DECAY);
            self.vu_right = smooth_ballistic(self.vu_right, 0.0, VU_ATTACK, VU_DECAY);
            for value in &mut self.smoothed_bins {
                *value = smooth_ballistic(*value, 0.0, SPECTRUM_ATTACK, SPECTRUM_DECAY);
            }
        }

        let snapshot = TelemetrySnapshot {
            is_active: self.has_samples && self.active_readers,
            sample_rate_hz: sr,
            left_peak_db: if self.has_samples {
                linear_to_db(self.peak_left, MIN_DB)
            } else {
                MIN_DB
            },
            right_peak_db: if self.has_samples {
                linear_to_db(self.peak_right, MIN_DB)
            } else {
                MIN_DB
            },
            left_rms_db: if self.has_samples {
                linear_to_db(self.rms_left, MIN_DB)
            } else {
                MIN_DB
            },
            right_rms_db: if self.has_samples {
                linear_to_db(self.rms_right, MIN_DB)
            } else {
                MIN_DB
            },
            left_vu: self.vu_left,
            right_vu: self.vu_right,
            left_clipped: self.left_clipped,
            right_clipped: self.right_clipped,
            bins: self.smoothed_bins.clone(),
            waveform,
            min_freq_hz: MIN_FREQ_HZ,
            max_freq_hz,
            estimated_cutoff_hz: cutoff,
            computed_at_ms: now_ms,
        };

        self.last_fft_ms = Some(now_ms);
        self.cached_snapshot = Some(snapshot.clone());
        snapshot
    }

    fn run_fft_and_smooth(&mut self, _sample_rate_hz: u32) {
        let end = self.write_index;
        for (i, dst) in self.fft_input.iter_mut().enumerate() {
            let pos = end.wrapping_sub(FFT_SIZE).wrapping_add(i) & RING_MASK;
            *dst = self.ring[pos] * self.hann_window[i];
        }

        if self
            .r2c
            .process_with_scratch(
                &mut self.fft_input,
                &mut self.fft_output,
                &mut self.fft_scratch,
            )
            .is_err()
        {
            for value in &mut self.smoothed_bins {
                *value = smooth_ballistic(*value, 0.0, SPECTRUM_ATTACK, SPECTRUM_DECAY);
            }
            return;
        }
        self.fft_run_count = self.fft_run_count.wrapping_add(1);

        // Hann coherent gain (0.5) * single-sided FFT factor (0.5) = 0.25 * N.
        let norm = FFT_SIZE as f32 * 0.25;
        for (mag_slot, c) in self.mag_db.iter_mut().zip(self.fft_output.iter()) {
            let mag = (c.re * c.re + c.im * c.im).sqrt() / norm;
            *mag_slot = linear_to_db(mag, MIN_SPECTRUM_DB);
        }

        let inv_span = 1.0 / (-MIN_SPECTRUM_DB);
        for (b, smoothed) in self.smoothed_bins.iter_mut().enumerate() {
            let k0 = self.bin_edges[b];
            let k1 = self.bin_edges[b + 1];
            let db = if k1 - k0 < 1.15 {
                let k_mid = ((k0 + k1) * 0.5).clamp(1.0, FFT_HALF as f32);
                let lo = (k_mid as usize).clamp(1, FFT_HALF);
                let hi = (lo + 1).min(FFT_HALF);
                let frac = (k_mid - lo as f32).clamp(0.0, 1.0);
                self.mag_db[lo] * (1.0 - frac) + self.mag_db[hi] * frac
            } else {
                let k_start = (k0 as usize).clamp(1, FFT_HALF);
                let k_end = (k1.ceil() as usize).clamp(k_start, FFT_HALF);
                let mut best = MIN_SPECTRUM_DB;
                for &val in &self.mag_db[k_start..=k_end] {
                    if val > best {
                        best = val;
                    }
                }
                best
            };

            let target = ((db - MIN_SPECTRUM_DB) * inv_span).clamp(0.0, 1.0);
            *smoothed = smooth_ballistic(*smoothed, target, SPECTRUM_ATTACK, SPECTRUM_DECAY);
        }
    }

    fn decimate_waveform(&self, out: &mut [f32; WAVEFORM_POINTS]) {
        let step = FFT_SIZE / WAVEFORM_POINTS;
        let start = self.write_index.wrapping_sub(FFT_SIZE);
        for (i, dst) in out.iter_mut().enumerate() {
            let pos = start.wrapping_add(i * step) & RING_MASK;
            *dst = self.ring[pos].clamp(-1.0, 1.0);
        }
    }
}

#[inline]
fn sanitize_sample(sample: f32) -> f32 {
    if sample.is_finite() {
        sample
    } else {
        0.0
    }
}

#[inline]
fn smooth_ballistic(current: f32, target: f32, attack: f32, decay: f32) -> f32 {
    let coeff = if target > current { attack } else { decay };
    let next = current + (target - current) * coeff;
    if next < SILENCE_EPSILON {
        0.0
    } else {
        next.clamp(0.0, 1.0)
    }
}

/// Converts a linear amplitude (`>= 0.0`) to decibels relative to full scale (dBFS).
pub fn linear_to_db(amplitude: f32, floor_db: f32) -> f32 {
    if !amplitude.is_finite() || amplitude <= 1e-7 {
        return floor_db;
    }
    let db = 20.0 * amplitude.log10();
    db.clamp(floor_db, 0.0)
}

fn build_log_bin_edges(out: &mut Vec<f32>, bin_count: usize, sample_rate_hz: u32) {
    out.clear();
    let sr = sample_rate_hz.max(MIN_SAMPLE_RATE_HZ) as f32;
    let max_freq = (sr * 0.5).clamp(MIN_FREQ_HZ * 2.0, MAX_FREQ_HZ);
    let start = f64::from(MIN_FREQ_HZ).ln();
    let span = f64::from(max_freq).ln() - start;
    let hz_per_bin = sr / FFT_SIZE as f32;

    for edge in 0..=bin_count {
        let frac = edge as f64 / bin_count as f64;
        let hz = (start + span * frac).exp() as f32;
        out.push((hz / hz_per_bin).clamp(1.0, FFT_HALF as f32));
    }
}

fn estimate_high_frequency_cutoff(
    mag_db: &[f32; FFT_HALF + 1],
    sample_rate_hz: u32,
) -> Option<f32> {
    let freq_per_bin = sample_rate_hz as f32 / FFT_SIZE as f32;
    if freq_per_bin <= 0.0 {
        return None;
    }

    let mut overall_peak = MIN_SPECTRUM_DB;
    for &db in &mag_db[1..=FFT_HALF] {
        if db > overall_peak {
            overall_peak = db;
        }
    }
    if overall_peak < -64.0 {
        return None;
    }

    let threshold = (MIN_SPECTRUM_DB + 8.0).max(overall_peak - 36.0);
    for k in (1..=FFT_HALF).rev() {
        if mag_db[k] >= threshold {
            return Some(k as f32 * freq_per_bin);
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    fn generate_sine_interleaved(
        freq_hz: f32,
        sample_rate: u32,
        frames: usize,
        channels: usize,
        amplitude: f32,
    ) -> Vec<f32> {
        let mut out = Vec::with_capacity(frames * channels);
        for i in 0..frames {
            let s = amplitude * (2.0 * PI * freq_hz * i as f32 / sample_rate as f32).sin();
            for _ in 0..channels {
                out.push(s);
            }
        }
        out
    }

    fn expected_log_bin(freq_hz: f32, bin_count: usize, sample_rate: u32) -> usize {
        let max_freq = (sample_rate as f32 * 0.5).clamp(MIN_FREQ_HZ * 2.0, MAX_FREQ_HZ);
        let start = f64::from(MIN_FREQ_HZ).ln();
        let span = f64::from(max_freq).ln() - start;
        let frac = (f64::from(freq_hz).ln() - start) / span;
        (frac * bin_count as f64)
            .floor()
            .clamp(0.0, (bin_count - 1) as f64) as usize
    }

    #[test]
    fn inactive_fast_path_does_zero_work() {
        let mut engine = TelemetryEngine::new();
        assert!(!engine.has_active_readers());

        let sine = generate_sine_interleaved(1_000.0, 48_000, FFT_SIZE, 2, 0.8);
        engine.push_interleaved_f32(&sine, 48_000, 2);

        assert_eq!(engine.write_index(), 0);
        assert_eq!(engine.fft_run_count(), 0);

        let snap = engine.compute_snapshot(DEFAULT_BIN_COUNT, 100, 33);
        assert!(!snap.is_active);
        assert_eq!(snap.left_peak_db, MIN_DB);
        assert_eq!(snap.right_peak_db, MIN_DB);
        assert!(snap.bins.iter().all(|&b| b == 0.0));
        assert!(snap.waveform.iter().all(|&w| w == 0.0));
    }

    #[test]
    fn sine_1khz_peaks_in_expected_log_bin() {
        let mut engine = TelemetryEngine::new();
        engine.set_active_readers(true);

        let sr = 48_000;
        let bins = 48;
        let sine = generate_sine_interleaved(1_000.0, sr, FFT_SIZE, 2, 0.9);
        engine.push_interleaved_f32(&sine, sr, 2);

        let snap = engine.compute_snapshot(bins, 100, 33);
        assert!(snap.is_active);
        assert_eq!(snap.bins.len(), bins);

        let (peak_bin, &peak_val) = snap
            .bins
            .iter()
            .enumerate()
            .max_by(|a, b| a.1.total_cmp(b.1))
            .expect("non-empty bins");
        let expected = expected_log_bin(1_000.0, bins, sr);

        assert!(
            peak_bin.abs_diff(expected) <= 1,
            "expected 1 kHz peak near bin {expected}, got bin {peak_bin} (val={peak_val})"
        );
        assert!(peak_val > 0.5, "expected strong 1 kHz peak, got {peak_val}");
        assert!(snap.left_peak_db > -2.0);
        assert!(snap.right_peak_db > -2.0);
        assert!(snap.left_rms_db > -6.0);
        assert!(snap.left_vu > 0.2);
        assert!(snap.waveform.iter().any(|&w| w.abs() > 0.5));
    }

    #[test]
    fn silence_decays_cleanly_to_zero() {
        let mut engine = TelemetryEngine::new();
        engine.set_active_readers(true);

        let sine = generate_sine_interleaved(1_000.0, 48_000, FFT_SIZE, 2, 0.8);
        engine.push_interleaved_f32(&sine, 48_000, 2);
        let loud = engine.compute_snapshot(48, 0, 16);
        assert!(loud.bins.iter().any(|&b| b > 0.4));

        let silence = vec![0.0f32; FFT_SIZE * 2];
        engine.push_interleaved_f32(&silence, 48_000, 2);

        let mut now = 50u64;
        let mut last = loud;
        for _ in 0..64 {
            last = engine.compute_snapshot(48, now, 16);
            now += 20;
        }

        assert!(
            last.bins.iter().all(|&b| b == 0.0),
            "expected all bins to decay to 0.0, max={}",
            last.bins.iter().copied().fold(0.0f32, f32::max)
        );
        assert_eq!(last.left_peak_db, MIN_DB);
        assert_eq!(last.right_peak_db, MIN_DB);
        assert_eq!(last.left_rms_db, MIN_DB);
        assert_eq!(last.right_rms_db, MIN_DB);
        assert!(last.waveform.iter().all(|&w| w == 0.0));
    }

    #[test]
    fn rate_throttling_returns_cached_snapshot() {
        let mut engine = TelemetryEngine::new();
        engine.set_active_readers(true);

        let sine = generate_sine_interleaved(1_000.0, 48_000, FFT_SIZE, 2, 0.8);
        engine.push_interleaved_f32(&sine, 48_000, 2);

        let first = engine.compute_snapshot(48, 1_000, 33);
        assert_eq!(engine.fft_run_count(), 1);

        // Push a different signal within the throttle interval.
        let high_sine = generate_sine_interleaved(8_000.0, 48_000, FFT_SIZE, 2, 0.8);
        engine.push_interleaved_f32(&high_sine, 48_000, 2);

        let cached = engine.compute_snapshot(48, 1_020, 33);
        assert_eq!(engine.fft_run_count(), 1);
        assert_eq!(cached, first);

        // Once min_interval_ms elapses, FFT runs again.
        let updated = engine.compute_snapshot(48, 1_033, 33);
        assert_eq!(engine.fft_run_count(), 2);
        assert_eq!(updated.computed_at_ms, 1_033);
    }

    #[test]
    fn mono_and_stereo_inputs_are_finite_and_safe() {
        let mut engine = TelemetryEngine::new();
        engine.set_active_readers(true);

        let mono = generate_sine_interleaved(440.0, 44_100, FFT_SIZE, 1, 0.7);
        engine.push_interleaved_f32(&mono, 44_100, 1);
        let mono_snap = engine.compute_snapshot(32, 100, 16);
        assert!(mono_snap.is_active);
        assert_eq!(mono_snap.left_peak_db, mono_snap.right_peak_db);
        assert_eq!(mono_snap.left_rms_db, mono_snap.right_rms_db);
        assert!(mono_snap
            .bins
            .iter()
            .all(|b| b.is_finite() && (0.0..=1.0).contains(b)));
        assert!(mono_snap
            .waveform
            .iter()
            .all(|w| w.is_finite() && (-1.0..=1.0).contains(w)));

        // Mix NaN/Inf samples and zero channels to verify panic-free sanitization.
        let bad = [f32::NAN, f32::INFINITY, f32::NEG_INFINITY, 0.5];
        engine.push_interleaved_f32(&bad, 48_000, 0);
        engine.push_interleaved_f32(&bad, 48_000, 2);
        let stereo_snap = engine.compute_snapshot(32, 200, 16);
        assert!(stereo_snap.left_peak_db.is_finite());
        assert!(stereo_snap.right_peak_db.is_finite());
        assert!(stereo_snap
            .bins
            .iter()
            .all(|b| b.is_finite() && (0.0..=1.0).contains(b)));
        assert!(stereo_snap
            .waveform
            .iter()
            .all(|w| w.is_finite() && (-1.0..=1.0).contains(w)));
    }
}
