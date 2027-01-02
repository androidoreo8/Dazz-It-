//! MixxIt! dual-deck automix core: rate-mismatch policy, phase state machine,
//! equal-power crossfade with 120 Hz bass-swap high-pass, stateful cross-buffer
//! WSOLA v2 time-stretching, 4/8-bar phrase snapping, and streaming resampler.
//!
//! Fidelity rule: this module NEVER produces `OutputStatus`. It only reports
//! whether mixing/processing is active; `fidelity.rs` remains the sole authority.

use std::collections::VecDeque;
use std::f32::consts::{FRAC_PI_2, PI};
use std::f64::consts::FRAC_1_SQRT_2;
use std::sync::atomic::{AtomicU32, AtomicUsize, Ordering};

use crate::api::{AudioFormat, FilterKind};
use crate::dsp::biquad::{Biquad, BiquadState};

/// Cutoff frequency (Hz) for the optional high-pass bass-swap during crossfades.
pub const BASS_SWAP_HPF_HZ: f64 = 120.0;

/// Skip WSOLA processing when tempo ratio is within this tolerance of unity.
pub const WSOLA_UNITY_EPS: f32 = 0.015;

/// Policy when Track A and Track B have different audio formats during MixxIt!.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AutoMixRateMismatchPolicy {
    /// Keep the output locked at Track A's clock rate and resample Track B.
    /// Forces `OutputStatus::Processing` until natural boundary / relock.
    SeamlessResample,
    /// On exclusive hardware sinks, skip crossfading on format mismatch, tear
    /// down and relock natively at 0:00, and return to `BitPerfect` immediately.
    StrictNativeRelock,
}

/// Lifecycle phase of the dual-deck MixxIt! state machine.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AutoMixPhase {
    SoloBitPerfect,
    BufferingMix,
    PreCueing,
    Crossfading,
    PostMixHandoff,
    MixSkippedNativeRate,
}

/// Pure policy decision for transitioning from `deck_a` to `deck_b`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct MixRateDecision {
    pub allow_crossfade: bool,
    pub needs_resample: bool,
    pub skip_for_native_rate: bool,
    pub force_processing: bool,
    pub phase: AutoMixPhase,
}

/// Evaluates whether two tracks may be crossfaded on the current sink.
pub fn decide_mix_rate_policy(
    policy: AutoMixRateMismatchPolicy,
    deck_a: AudioFormat,
    deck_b: AudioFormat,
    exclusive_hardware_sink: bool,
) -> MixRateDecision {
    // 1-bit DSD streams cannot be summed in PCM without decimation.
    if deck_a.bit_depth == 1 || deck_b.bit_depth == 1 {
        let skipped = exclusive_hardware_sink;
        return MixRateDecision {
            allow_crossfade: false,
            needs_resample: false,
            skip_for_native_rate: skipped,
            force_processing: false,
            phase: if skipped {
                AutoMixPhase::MixSkippedNativeRate
            } else {
                AutoMixPhase::SoloBitPerfect
            },
        };
    }

    let format_differs = deck_a.sample_rate != deck_b.sample_rate
        || deck_a.bit_depth != deck_b.bit_depth
        || deck_a.channels != deck_b.channels;
    let needs_resample =
        deck_a.sample_rate != deck_b.sample_rate || deck_a.channels != deck_b.channels;

    if policy == AutoMixRateMismatchPolicy::StrictNativeRelock
        && exclusive_hardware_sink
        && format_differs
    {
        return MixRateDecision {
            allow_crossfade: false,
            needs_resample: false,
            skip_for_native_rate: true,
            force_processing: false,
            phase: AutoMixPhase::MixSkippedNativeRate,
        };
    }

    MixRateDecision {
        allow_crossfade: true,
        needs_resample,
        skip_for_native_rate: false,
        force_processing: true,
        phase: AutoMixPhase::Crossfading,
    }
}

/// Equal-power crossfade gains `(gain_a, gain_b)` = `(cos(t*PI/2), sin(t*PI/2))`.
#[inline]
pub fn equal_power_gains(progress: f32) -> (f32, f32) {
    let t = progress.clamp(0.0, 1.0) * FRAC_PI_2;
    (t.cos(), t.sin())
}

/// Snaps `target_ms` to the nearest 4-bar or 8-bar musical phrase boundary (4/4 time).
/// Falls back from 8-bar -> 4-bar -> single beat when the track is too short to hold
/// a full phrase before the end of the track.
pub fn snap_outro_to_phrase_ms(
    target_ms: u64,
    duration_ms: u64,
    bpm: f32,
    first_beat_offset_ms: u64,
    phrase_bars: u8,
) -> u64 {
    let clamped_bpm = if bpm.is_finite() {
        bpm.clamp(60.0, 190.0)
    } else {
        120.0
    };
    let beat_ms = 60_000.0 / clamped_bpm as f64;
    let offset = first_beat_offset_ms.min(duration_ms.saturating_sub(250));
    let min_tail_ms = (beat_ms.round() as u64).max(1_000).min(duration_ms / 4);
    let max_cue = duration_ms.saturating_sub(min_tail_ms).max(offset);

    if max_cue <= offset {
        return target_ms.min(duration_ms);
    }

    let requested_bars = if phrase_bars >= 8 { 8u64 } else { 4u64 };
    let candidates: [u64; 3] = if requested_bars == 8 {
        [32, 16, 1]
    } else {
        [16, 1, 1]
    };

    let target = target_ms.clamp(offset, max_cue);
    for beats_per_step in candidates {
        let step_ms = beat_ms * beats_per_step as f64;
        if step_ms < 1.0 {
            continue;
        }
        let span = max_cue.saturating_sub(offset) as f64;
        if span < step_ms {
            continue;
        }
        let rel = target.saturating_sub(offset) as f64;
        let idx_floor = (rel / step_ms).floor() as u64;
        let idx_ceil = (rel / step_ms).ceil() as u64;

        let mut best: Option<u64> = None;
        let mut best_dist = u64::MAX;
        for idx in [idx_floor, idx_ceil] {
            let cand = offset.saturating_add((idx as f64 * step_ms).round() as u64);
            if cand >= offset && cand <= max_cue {
                let dist = cand.abs_diff(target);
                if dist < best_dist {
                    best_dist = dist;
                    best = Some(cand);
                }
            }
        }
        if let Some(snapped) = best {
            return snapped;
        }
    }
    target
}

/// Stateful cross-buffer WSOLA v2 pitch-preserving time-stretcher.
///
/// Uses a periodic Hann window at 50% overlap (exact COLA = 1.0), persistent
/// input history and overlap-add tail across buffer calls, and normalized
/// cross-correlation search around the nominal analysis hop to eliminate
/// periodic clicks and pitch flutter.
pub struct WsolaStretcher {
    pruned_frames: u64,
    continuation: u64,
    channels: usize,
    window_frames: usize,
    synthesis_hop: usize,
    search_radius: usize,
    hann: Vec<f32>,
    /// Unconsumed interleaved input frames retained across calls.
    in_buf: Vec<f32>,
    /// Nominal fractional analysis read cursor inside `in_buf` (in frames).
    in_cursor: f64,
    /// Natural continuation template following the previous grain's hop (interleaved).
    natural_tail: Vec<f32>,
    /// Second half of the previous Hann-windowed synthesis grain (interleaved).
    ola_tail: Vec<f32>,
    /// Pending output samples ready to be drained (interleaved).
    out_fifo: VecDeque<f32>,
    has_prev: bool,
    active: bool,
    last_sample: [f32; 2],
    consumed_source_frames: u64,
}

impl WsolaStretcher {
    pub fn new(sample_rate: u32, channels: u8) -> Self {
        let sr = sample_rate.clamp(8_000, 768_000) as usize;
        let ch = (channels as usize).clamp(1, 2);
        let mut window_frames = (sr * 44 / 1000).clamp(512, 4_096);
        if !window_frames.is_multiple_of(2) {
            window_frames += 1;
        }
        let synthesis_hop = window_frames / 2;
        let search_radius = (sr * 12 / 1000).clamp(64, synthesis_hop);

        // Periodic Hann satisfies hann[i] + hann[i + N/2] == 1.0 exactly.
        let hann: Vec<f32> = (0..window_frames)
            .map(|i| 0.5 * (1.0 - (2.0 * PI * i as f32 / window_frames as f32).cos()))
            .collect();

        Self {
            pruned_frames: 0,
            continuation: 0,
            channels: ch,
            window_frames,
            synthesis_hop,
            search_radius,
            hann,
            in_buf: Vec::new(),
            in_cursor: 0.0,
            natural_tail: vec![0.0; synthesis_hop * ch],
            ola_tail: vec![0.0; synthesis_hop * ch],
            out_fifo: VecDeque::new(),
            has_prev: false,
            active: false,
            last_sample: [0.0; 2],
            consumed_source_frames: 0,
        }
    }

    pub fn reset(&mut self) {
        self.pruned_frames = 0;
        self.continuation = 0;
        self.in_buf.clear();
        self.in_cursor = 0.0;
        self.natural_tail.fill(0.0);
        self.ola_tail.fill(0.0);
        self.out_fifo.clear();
        self.has_prev = false;
        self.active = false;
        self.last_sample = [0.0; 2];
        self.consumed_source_frames = 0;
    }

    /// Returns how many new interleaved input frames should be pushed to produce
    /// `output_frames` without starving the overlap-add lookahead window.
    pub fn recommended_input_frames(&self, output_frames: usize, tempo_ratio: f32) -> usize {
        if output_frames == 0 {
            return 0;
        }
        let ratio = if tempo_ratio.is_finite() {
            tempo_ratio.clamp(0.75, 1.35)
        } else {
            1.0
        };
        if (ratio - 1.0).abs() < WSOLA_UNITY_EPS && !self.active && self.out_fifo.is_empty() {
            return output_frames;
        }
        let have_out = self.out_fifo.len() / self.channels;
        let need_out = output_frames.saturating_sub(have_out);
        let grains = need_out.div_ceil(self.synthesis_hop);
        let analysis_hop = self.synthesis_hop as f64 * ratio as f64;
        let target_end = (self.in_cursor + grains as f64 * analysis_hop).ceil() as usize
            + self.window_frames
            + self.synthesis_hop
            + self.search_radius;
        let have_in = self.in_buf.len() / self.channels;
        target_end.saturating_sub(have_in)
    }

    pub fn consumed_source_frames(&self) -> u64 {
        self.consumed_source_frames
    }

    /// Pushes interleaved `input` frames and returns exactly `output_frames * channels`
    /// time-stretched interleaved frames at `tempo_ratio` (> 1.0 speeds up).
    pub fn push_and_stretch(
        &mut self,
        input: &[f32],
        output_frames: usize,
        tempo_ratio: f32,
    ) -> Vec<f32> {
        let ch = self.channels;
        let target_samples = output_frames.saturating_mul(ch);
        if target_samples == 0 {
            return Vec::new();
        }

        let ratio = if tempo_ratio.is_finite() {
            tempo_ratio.clamp(0.75, 1.35)
        } else {
            1.0
        };

        // Bypass cleanly when near unity and no stretch grain is already in flight.
        if (ratio - 1.0).abs() < WSOLA_UNITY_EPS && !self.active && self.out_fifo.is_empty() {
            let aligned = (input.len() / ch) * ch;
            self.consumed_source_frames += (aligned / ch) as u64;
            self.pruned_frames = self.consumed_source_frames;
            self.continuation = self.pruned_frames;
            let mut out = Vec::with_capacity(target_samples);
            let copy_len = aligned.min(target_samples);
            out.extend_from_slice(&input[..copy_len]);
            out.resize(target_samples, 0.0);
            return out;
        }

        self.active = true;
        let aligned_in = (input.len() / ch) * ch;
        self.in_buf.extend_from_slice(&input[..aligned_in]);

        let analysis_hop = (self.synthesis_hop as f64) * ratio as f64;
        while self.out_fifo.len() < target_samples {
            if !self.synthesize_next_grain(analysis_hop) {
                break;
            }
        }

        let mut out = Vec::with_capacity(target_samples);
        let avail = target_samples.min(self.out_fifo.len());
        out.extend(self.out_fifo.drain(..avail));
        if avail >= ch {
            for c in 0..ch {
                self.last_sample[c] = out[avail - ch + c];
            }
        }
        // Smooth decay on underrun prevents hard-step clicks if input starves.
        let mut rem_frames = (target_samples - avail) / ch;
        while rem_frames > 0 {
            for sample in self.last_sample.iter_mut().take(ch) {
                *sample *= 0.85;
                out.push(*sample);
            }
            rem_frames -= 1;
        }
        out
    }

    fn synthesize_next_grain(&mut self, analysis_hop: f64) -> bool {
        let ch = self.channels;
        let win = self.window_frames;
        let hop = self.synthesis_hop;
        let total_frames = self.in_buf.len() / ch;

        let nominal = self.in_cursor.round().max(0.0) as usize;
        let need_end = nominal.saturating_add(win).saturating_add(hop);
        if total_frames < need_end {
            return false;
        }
        let max_start = total_frames.saturating_sub(win + hop);

        let best_start = if !self.has_prev {
            nominal.min(max_start)
        } else {
            let min_s = nominal.saturating_sub(self.search_radius);
            let max_s = (nominal + self.search_radius).min(max_start);
            self.find_best_offset(min_s, max_s)
        };

        // Overlap-add first half with previous grain's tail (exact COLA = 1.0).
        for w in 0..hop {
            let gain = self.hann[w];
            let in_off = (best_start + w) * ch;
            let tail_off = w * ch;
            for c in 0..ch {
                let s = self.ola_tail[tail_off + c] + self.in_buf[in_off + c] * gain;
                self.out_fifo.push_back(s);
            }
        }

        // Store second half windowed into ola_tail for the next synthesis hop.
        for w in 0..hop {
            let gain = self.hann[hop + w];
            let in_off = (best_start + hop + w) * ch;
            let tail_off = w * ch;
            for c in 0..ch {
                self.ola_tail[tail_off + c] = self.in_buf[in_off + c] * gain;
            }
        }

        // Capture natural continuation directly following this grain's first hop.
        let tail_start = (best_start + hop) * ch;
        let tail_end = tail_start + hop * ch;
        self.natural_tail
            .copy_from_slice(&self.in_buf[tail_start..tail_end]);
        self.has_prev = true;
        self.continuation = self.pruned_frames + (best_start + hop) as u64;

        self.in_cursor += analysis_hop;
        self.consumed_source_frames += analysis_hop.round().max(0.0) as u64;

        // Safely prune frames strictly before the next search window minimum.
        let next_nominal = self.in_cursor.floor().max(0.0) as usize;
        let prune = next_nominal.saturating_sub(self.search_radius + 2);
        if prune > 0 {
            let prune_samples = (prune * ch).min(self.in_buf.len());
            self.pruned_frames += (prune_samples / ch) as u64;
            self.in_buf.drain(..prune_samples);
            self.in_cursor = (self.in_cursor - prune as f64).max(0.0);
        }
        true
    }

    fn find_best_offset(&self, min_s: usize, max_s: usize) -> usize {
        if min_s >= max_s {
            return min_s;
        }
        let ch = self.channels;
        let hop = self.synthesis_hop;
        // Subsample long windows for deterministic low CPU while preserving phase lock.
        let step = (hop / 256).max(1);
        let mut best_pos = min_s;
        let mut best_score = f32::NEG_INFINITY;

        let mut cand = min_s;
        while cand <= max_s {
            let mut dot = 0.0f32;
            let mut energy = 1e-9f32;
            let base = cand * ch;
            let mut w = 0;
            while w < hop {
                let s_off = base + w * ch;
                let t_off = w * ch;
                for c in 0..ch {
                    let a = self.in_buf[s_off + c];
                    let b = self.natural_tail[t_off + c];
                    dot += a * b;
                    energy += a * a;
                }
                w += step;
            }
            let score = dot / energy.sqrt();
            if score > best_score {
                best_score = score;
                best_pos = cand;
            }
            cand += 1;
        }
        best_pos
    }
}

/// Phase-continuous streaming resampler (4-point cubic Hermite or linear).
/// Retains tail frames across chunk boundaries so cross-rate overlaps stay smooth.
pub struct DualDeckResampler {
    src_sr: u32,
    dst_sr: u32,
    src_ch: usize,
    dst_ch: usize,
    cubic: bool,
    step: f64,
    phase: f64,
    history: Vec<f32>,
    consumed_src_frames: u64,
    clock: Option<ClockConverter>,
}

/// Band-limited rate conversion for a song that stays on another song's clock.
/// The short cubic one above is fine under a blend, but a whole song needs
/// treble without images and hi-res without fold-back.
pub(crate) struct ClockConverter {
    channels: usize,
    step: f64,
    half: usize,
    /// One windowed sinc per fractional position, each `2 * half` long.
    table: Vec<f32>,
    position: f64,
    history: Vec<f32>,
}

impl ClockConverter {
    const PHASES: usize = 512;

    pub(crate) fn new(src_sr: u32, dst_sr: u32, channels: usize) -> Self {
        use std::f64::consts::PI;
        let step = src_sr as f64 / dst_sr as f64;
        let cutoff = 0.95 * (1.0 / step).min(1.0);
        let half = (32.0 / cutoff).ceil() as usize;
        let mut table = Vec::with_capacity((Self::PHASES + 1) * 2 * half);
        for phase in 0..=Self::PHASES {
            let frac = phase as f64 / Self::PHASES as f64;
            let row: Vec<f64> = (0..2 * half)
                .map(|k| {
                    let x = k as f64 - (half - 1) as f64 - frac;
                    let angle = PI * x * cutoff;
                    let sinc = if angle.abs() < 1e-9 {
                        1.0
                    } else {
                        angle.sin() / angle
                    };
                    let w = PI * (x / half as f64).clamp(-1.0, 1.0);
                    sinc * (0.42 + 0.5 * w.cos() + 0.08 * (2.0 * w).cos())
                })
                .collect();
            let sum: f64 = row.iter().sum();
            table.extend(row.iter().map(|x| (x / sum) as f32));
        }
        Self {
            channels,
            step,
            half,
            table,
            position: 0.0,
            history: Vec::new(),
        }
    }

    pub(crate) fn process(&mut self, input: &[f32], finish: bool) -> Vec<f32> {
        let ch = self.channels;
        let input = &input[..input.len() / ch * ch];
        if self.history.is_empty() {
            if input.is_empty() {
                return Vec::new();
            }
            // Hold the first and last frames instead of ringing against silence.
            self.history = input[..ch].repeat(self.half - 1);
        }
        self.history.extend_from_slice(input);
        if finish {
            let last = self.history[self.history.len() - ch..].to_vec();
            self.history.extend(last.repeat(self.half));
        }
        let taps = 2 * self.half;
        let frames = self.history.len() / ch;
        let mut out = Vec::with_capacity((frames as f64 / self.step) as usize * ch + ch);
        loop {
            let base = self.position as usize;
            if base + taps > frames {
                break;
            }
            let place = (self.position - base as f64) * Self::PHASES as f64;
            let row = place as usize;
            let t = (place - row as f64) as f32;
            let near = &self.table[row * taps..(row + 1) * taps];
            let next = &self.table[(row + 1) * taps..(row + 2) * taps];
            let window = &self.history[base * ch..(base + taps) * ch];
            for c in 0..ch {
                let mut sum = 0.0f32;
                for ((frame, a), b) in window.chunks_exact(ch).zip(near).zip(next) {
                    sum += frame[c] * (a + (b - a) * t);
                }
                out.push(sum);
            }
            self.position += self.step;
        }
        let done = (self.position as usize).min(frames);
        self.history.drain(..done * ch);
        self.position -= done as f64;
        out
    }
}

impl DualDeckResampler {
    pub fn new(src_sr: u32, dst_sr: u32, src_ch: u8, dst_ch: u8, cubic: bool) -> Self {
        let s_sr = src_sr.max(8_000);
        let d_sr = dst_sr.max(8_000);
        Self {
            src_sr: s_sr,
            dst_sr: d_sr,
            src_ch: (src_ch as usize).max(1),
            dst_ch: (dst_ch as usize).clamp(1, 2),
            cubic,
            step: s_sr as f64 / d_sr as f64,
            phase: 0.0,
            history: Vec::new(),
            consumed_src_frames: 0,
            clock: None,
        }
    }

    pub fn needs_resample(&self) -> bool {
        self.src_sr != self.dst_sr || self.src_ch != self.dst_ch
    }

    pub fn consumed_src_frames(&self) -> u64 {
        self.consumed_src_frames
    }

    /// Mix blocks already use the output clock. After handoff only the
    /// incoming deck needs conversion, including the decoder's unread tail.
    pub(crate) fn usb_pcm(
        &mut self,
        pcm: &[u8],
        finish: bool,
        bits: u16,
        seed: &mut u32,
    ) -> Vec<u8> {
        let mut input: Vec<_> = pcm
            .as_chunks::<4>()
            .0
            .iter()
            .copied()
            .map(f32::from_le_bytes)
            .collect();
        if self.src_sr != self.dst_sr {
            let (src, dst, channels) = (self.src_sr, self.dst_sr, self.src_ch);
            input = self
                .clock
                .get_or_insert_with(|| ClockConverter::new(src, dst, channels))
                .process(&input, finish);
        }
        if finish {
            self.reset();
        }
        // A mix has more precision than a 16-bit DAC format. TPDF dither keeps
        // the fade tail from turning into truncation distortion.
        let step = if bits < 24 {
            (1u64 << (32 - bits.max(8))) as f64
        } else {
            0.0
        };
        input
            .into_iter()
            .flat_map(|x| {
                let mut value = x as f64 * 2_147_483_648.0;
                if step > 0.0 {
                    value += (unit_noise(seed) + unit_noise(seed) - 1.0) * step;
                    value = (value / step).round() * step;
                    value = value.min(2_147_483_648.0 - step);
                }
                (value.round() as i32).to_le_bytes()
            })
            .collect()
    }

    pub fn reset(&mut self) {
        self.phase = 0.0;
        self.history.clear();
        self.consumed_src_frames = 0;
        self.clock = None;
    }

    pub fn process(&mut self, input: &[f32], max_dst_frames: usize) -> Vec<f32> {
        let s_ch = self.src_ch;
        let d_ch = self.dst_ch;
        let aligned = (input.len() / s_ch) * s_ch;
        self.history.extend_from_slice(&input[..aligned]);

        let avail_frames = self.history.len() / s_ch;
        if avail_frames == 0 || max_dst_frames == 0 {
            return Vec::new();
        }

        if !self.needs_resample() {
            let take_frames = avail_frames.min(max_dst_frames);
            let take_samples = take_frames * d_ch;
            let out: Vec<f32> = self.history.drain(..take_samples).collect();
            self.consumed_src_frames += take_frames as u64;
            return out;
        }

        let min_tail = if self.cubic { 3 } else { 1 };
        let mut out = Vec::with_capacity(max_dst_frames * d_ch);
        let mut produced = 0usize;

        while produced < max_dst_frames {
            let idx = self.phase.floor() as usize;
            if idx + min_tail >= avail_frames {
                break;
            }
            let frac = (self.phase - idx as f64) as f32;
            for c in 0..d_ch {
                let sc = if c < s_ch { c } else { 0 };
                let sample = if self.cubic && idx >= 1 {
                    let y0 = self.history[(idx - 1) * s_ch + sc];
                    let y1 = self.history[idx * s_ch + sc];
                    let y2 = self.history[(idx + 1) * s_ch + sc];
                    let y3 = self.history[(idx + 2) * s_ch + sc];
                    hermite(y0, y1, y2, y3, frac)
                } else {
                    let y1 = self.history[idx * s_ch + sc];
                    let y2 = self.history[(idx + 1).min(avail_frames - 1) * s_ch + sc];
                    y1 + (y2 - y1) * frac
                };
                out.push(sample);
            }
            produced += 1;
            self.phase += self.step;
        }

        let drop_frames = if self.cubic {
            (self.phase.floor() as usize).saturating_sub(1)
        } else {
            self.phase.floor() as usize
        }
        .min(avail_frames);

        if drop_frames > 0 {
            self.history.drain(..drop_frames * s_ch);
            self.phase -= drop_frames as f64;
            self.consumed_src_frames += drop_frames as u64;
        }
        out
    }
}

/// Uniform noise in 0..1 from a xorshift generator.
fn unit_noise(seed: &mut u32) -> f64 {
    *seed ^= *seed << 13;
    *seed ^= *seed >> 17;
    *seed ^= *seed << 5;
    *seed as f64 / 4_294_967_296.0
}

#[inline]
fn hermite(y0: f32, y1: f32, y2: f32, y3: f32, t: f32) -> f32 {
    let c0 = y1;
    let c1 = 0.5 * (y2 - y0);
    let c2 = y0 - 2.5 * y1 + 2.0 * y2 - 0.5 * y3;
    let c3 = 0.5 * (y3 - y0) + 1.5 * (y1 - y2);
    ((c3 * t + c2) * t + c1) * t + c0
}

// Unity slope through the knee, asymptotically approaching full scale.
// Narrow the knee at either endpoint to meet the untouched solo signal.
fn overlap_limit(sample: f32, progress: f32) -> f32 {
    let width = 0.08 * (progress.min(1.0 - progress) * 10.0).clamp(0.0, 1.0);
    let excess = sample.abs() - (1.0 - width);
    if excess <= 0.0 {
        sample
    } else {
        sample.signum() * (1.0 - width + width * excess / (width + excess))
    }
}

/// Dual-deck MixxIt! DSP engine & phase tracker.
/// Reuses `crate::dsp::biquad::Biquad` for the 120 Hz high-pass bass swap.
pub struct DualDeckMixer {
    channels: usize,
    phase: AutoMixPhase,
    hpf: Biquad,
    state_a: [BiquadState; 2],
    state_b: [BiquadState; 2],
}

impl DualDeckMixer {
    pub fn new(sample_rate: u32, channels: u8) -> Self {
        let fs = sample_rate.max(8_000) as f64;
        let hpf = Biquad::design(
            FilterKind::HighPass,
            fs,
            BASS_SWAP_HPF_HZ.min(fs * 0.25),
            0.0,
            FRAC_1_SQRT_2,
        )
        .expect("valid 120 Hz high-pass biquad");
        Self {
            channels: (channels as usize).clamp(1, 2),
            phase: AutoMixPhase::SoloBitPerfect,
            hpf,
            state_a: [BiquadState::default(); 2],
            state_b: [BiquadState::default(); 2],
        }
    }

    pub fn phase(&self) -> AutoMixPhase {
        self.phase
    }

    pub fn set_phase(&mut self, phase: AutoMixPhase) {
        if phase != AutoMixPhase::Crossfading {
            self.state_a = [BiquadState::default(); 2];
            self.state_b = [BiquadState::default(); 2];
        }
        self.phase = phase;
    }

    /// True only while dual-deck summing modifies audio samples.
    pub fn is_forcing_processing(&self) -> bool {
        self.phase == AutoMixPhase::Crossfading
    }

    pub fn reset(&mut self) {
        self.phase = AutoMixPhase::SoloBitPerfect;
        self.state_a = [BiquadState::default(); 2];
        self.state_b = [BiquadState::default(); 2];
    }

    /// Mixes interleaved `deck_a` and `deck_b` blocks using equal-power gains and
    /// a complementary, continuous low-frequency trade around the midpoint.
    pub fn mix_block(
        &mut self,
        deck_a: &[f32],
        deck_b: &[f32],
        progress: f32,
        bass_swap: bool,
    ) -> Vec<f32> {
        let p = progress.clamp(0.0, 1.0);
        if p <= 0.0 || deck_b.is_empty() {
            return deck_a.to_vec();
        }
        if p >= 1.0 {
            self.set_phase(AutoMixPhase::PostMixHandoff);
            return deck_b.to_vec();
        }

        self.phase = AutoMixPhase::Crossfading;
        let (gain_a, gain_b) = equal_power_gains(p);
        let trade = ((p - 0.3) / 0.4).clamp(0.0, 1.0);
        let trade = trade * trade * (3.0 - 2.0 * trade);
        let ch = self.channels;
        let len = deck_a.len();
        let mut out = Vec::with_capacity(len);

        for (i, &sa_raw) in deck_a.iter().enumerate() {
            let c = i % ch;
            let sb_raw = deck_b.get(i).copied().unwrap_or(0.0);
            let (mut sa, mut sb) = (sa_raw, sb_raw);
            if bass_swap {
                sa += (self.state_a[c].process(&self.hpf, sa_raw) - sa_raw) * trade;
                sb += (self.state_b[c].process(&self.hpf, sb_raw) - sb_raw) * (1.0 - trade);
            }
            out.push(overlap_limit(sa * gain_a + sb * gain_b, p));
        }
        out
    }
}

/// Single producer and single consumer. Publishing a block releases its samples
/// together. The decoder never acquires the playback worker's UniFFI mutex.
pub struct DeckQueue {
    samples: Vec<AtomicU32>,
    channels: usize,
    read: AtomicUsize,
    written: AtomicUsize,
}

impl DeckQueue {
    pub fn new(format: AudioFormat) -> Self {
        let channels = usize::from(format.channels.clamp(1, 2));
        let capacity = (format.sample_rate as usize / 2)
            .clamp(32768, 262144)
            .next_power_of_two();
        Self {
            samples: (0..capacity * channels)
                .map(|_| AtomicU32::new(0))
                .collect(),
            channels,
            read: AtomicUsize::new(0),
            written: AtomicUsize::new(0),
        }
    }

    pub fn queued_frames(&self) -> usize {
        let read = self.read.load(Ordering::Acquire);
        self.written
            .load(Ordering::Acquire)
            .wrapping_sub(read)
            .min(self.samples.len())
            / self.channels
    }

    pub fn offer(&self, pcm: &[u8]) -> bool {
        let len = pcm.len() / 4;
        let start = self.written.load(Ordering::Relaxed);
        let occupied = start.wrapping_sub(self.read.load(Ordering::Acquire));
        if !pcm.len().is_multiple_of(4 * self.channels)
            || len > self.samples.len().saturating_sub(occupied)
        {
            return false;
        }
        for (i, bytes) in pcm.as_chunks::<4>().0.iter().enumerate() {
            let slot = start.wrapping_add(i) & (self.samples.len() - 1);
            self.samples[slot].store(u32::from_le_bytes(*bytes), Ordering::Relaxed);
        }
        self.written
            .store(start.wrapping_add(len), Ordering::Release);
        true
    }

    fn peek(&self, offset: usize, frames: usize) -> impl Iterator<Item = f32> + '_ {
        let start = self
            .read
            .load(Ordering::Relaxed)
            .wrapping_add(offset * self.channels);
        (0..frames * self.channels).map(move |i| {
            let slot = start.wrapping_add(i) & (self.samples.len() - 1);
            f32::from_bits(self.samples[slot].load(Ordering::Relaxed))
        })
    }

    fn retire(&self, frames: usize) {
        self.read
            .fetch_add(frames * self.channels, Ordering::Release);
    }
}

#[derive(Clone, Copy, uniffi::Record)]
pub struct MixEnvelope {
    pub progress: f32,
    pub end_progress: f32,
    pub gain_a: f32,
    pub gain_b: f32,
    pub end_gain_a: f32,
    pub end_gain_b: f32,
    pub equal_power: bool,
    pub match_gain: f32,
}

/// Live per-deck MixxIt! EQ, filter, band-mute, and wet/dry parameters.
#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct MixDeckFxParams {
    pub lp_cutoff_hz: f32,
    pub hp_cutoff_hz: f32,
    pub low_shelf_db: f32,
    pub mid_db: f32,
    pub high_shelf_db: f32,
    pub mute_lows: bool,
    pub mute_mids: bool,
    pub mute_highs: bool,
    pub wet: f32,
}

impl Default for MixDeckFxParams {
    fn default() -> Self {
        Self {
            lp_cutoff_hz: 20_000.0,
            hp_cutoff_hz: 0.0,
            low_shelf_db: 0.0,
            mid_db: 0.0,
            high_shelf_db: 0.0,
            mute_lows: false,
            mute_mids: false,
            mute_highs: false,
            wet: 1.0,
        }
    }
}

impl MixDeckFxParams {
    /// Returns true when all EQ, filter, mute, and wet controls are neutral.
    #[inline]
    pub fn is_bypass(&self) -> bool {
        let wet = if self.wet.is_finite() {
            self.wet.clamp(0.0, 1.0)
        } else {
            0.0
        };
        if wet <= 0.001 {
            return true;
        }
        let lp_off = !self.lp_cutoff_hz.is_finite() || self.lp_cutoff_hz >= 19_500.0;
        let hp_off = !self.hp_cutoff_hz.is_finite() || self.hp_cutoff_hz <= 20.0;
        let low_off = !self.low_shelf_db.is_finite() || self.low_shelf_db.abs() <= 0.01;
        let mid_off = !self.mid_db.is_finite() || self.mid_db.abs() <= 0.01;
        let high_off = !self.high_shelf_db.is_finite() || self.high_shelf_db.abs() <= 0.01;
        lp_off
            && hp_off
            && low_off
            && mid_off
            && high_off
            && !self.mute_lows
            && !self.mute_mids
            && !self.mute_highs
    }
}

/// Zero-allocation per-deck live EQ, HP/LP sweep filter, and 3-band kill processor.
/// Smoothly glides all gains and cutoffs per sample to eliminate zipper noise and clicks.
pub struct MixDeckFilter {
    fs: f64,
    channels: usize,
    max_lp_hz: f64,
    smooth_alpha: f64,
    recompute_countdown: u8,

    // Precomputed 3-band kill filters.
    kill_hpf: Biquad,
    kill_mid: Biquad,
    kill_lpf: Biquad,
    kill_hpf_state: [BiquadState; 2],
    kill_mid_state: [BiquadState; 2],
    kill_lpf_state: [BiquadState; 2],

    // Dynamic EQ & sweep biquads.
    low_biquad: Biquad,
    mid_biquad: Biquad,
    high_biquad: Biquad,
    lp_biquad: Biquad,
    hp_biquad: Biquad,
    low_state: [BiquadState; 2],
    mid_state: [BiquadState; 2],
    high_state: [BiquadState; 2],
    lp_state: [BiquadState; 2],
    hp_state: [BiquadState; 2],

    // Smoothed parameter state.
    cur_low_db: f64,
    cur_mid_db: f64,
    cur_high_db: f64,
    designed_low_db: f64,
    designed_mid_db: f64,
    designed_high_db: f64,

    cur_lp_log_hz: f64,
    cur_hp_log_hz: f64,
    designed_lp_log_hz: f64,
    designed_hp_log_hz: f64,
    cur_lp_mix: f64,
    cur_hp_mix: f64,

    cur_kill_low: f64,
    cur_kill_mid: f64,
    cur_kill_high: f64,
    cur_all_mute: f64,
    cur_wet: f64,
}

impl MixDeckFilter {
    const LOW_SHELF_HZ: f64 = 200.0;
    const MID_PEAK_HZ: f64 = 1_000.0;
    const HIGH_SHELF_HZ: f64 = 4_500.0;
    const KILL_LOW_HZ: f64 = 250.0;
    const KILL_HIGH_HZ: f64 = 3_000.0;
    const MIN_CUTOFF_HZ: f64 = 20.0;
    const EPS_DB: f64 = 0.005;
    const EPS_MIX: f64 = 1e-5;
    const EPS_LOG_HZ: f64 = 0.002;

    pub fn new(sample_rate: u32, channels: u8) -> Self {
        let fs = sample_rate.max(8_000) as f64;
        let max_lp_hz = (fs * 0.45).min(20_000.0);
        let smooth_alpha = 1.0 - (-1.0 / (fs * 0.012)).exp();
        let low_hz = Self::LOW_SHELF_HZ.min(max_lp_hz);
        let mid_hz = Self::MID_PEAK_HZ.min(max_lp_hz);
        let high_hz = Self::HIGH_SHELF_HZ.min(max_lp_hz);
        let kill_low_hz = Self::KILL_LOW_HZ.min(max_lp_hz);
        let kill_high_hz = Self::KILL_HIGH_HZ.min(max_lp_hz);
        let lp_log = max_lp_hz.ln();
        let hp_log = Self::MIN_CUTOFF_HZ.ln();

        Self {
            fs,
            channels: (channels as usize).clamp(1, 2),
            max_lp_hz,
            smooth_alpha,
            recompute_countdown: 0,
            kill_hpf: Biquad::design(FilterKind::HighPass, fs, kill_low_hz, 0.0, FRAC_1_SQRT_2)
                .expect("valid low-kill HPF"),
            kill_mid: Biquad::design(FilterKind::Peaking, fs, mid_hz, -30.0, 0.9)
                .expect("valid mid-kill peaking filter"),
            kill_lpf: Biquad::design(FilterKind::LowPass, fs, kill_high_hz, 0.0, FRAC_1_SQRT_2)
                .expect("valid high-kill LPF"),
            kill_hpf_state: [BiquadState::default(); 2],
            kill_mid_state: [BiquadState::default(); 2],
            kill_lpf_state: [BiquadState::default(); 2],
            low_biquad: Biquad::design(FilterKind::LowShelf, fs, low_hz, 0.0, FRAC_1_SQRT_2)
                .expect("valid low-shelf biquad"),
            mid_biquad: Biquad::design(FilterKind::Peaking, fs, mid_hz, 0.0, 1.0)
                .expect("valid mid peaking biquad"),
            high_biquad: Biquad::design(FilterKind::HighShelf, fs, high_hz, 0.0, FRAC_1_SQRT_2)
                .expect("valid high-shelf biquad"),
            lp_biquad: Biquad::design(FilterKind::LowPass, fs, max_lp_hz, 0.0, FRAC_1_SQRT_2)
                .expect("valid LP biquad"),
            hp_biquad: Biquad::design(
                FilterKind::HighPass,
                fs,
                Self::MIN_CUTOFF_HZ,
                0.0,
                FRAC_1_SQRT_2,
            )
            .expect("valid HP biquad"),
            low_state: [BiquadState::default(); 2],
            mid_state: [BiquadState::default(); 2],
            high_state: [BiquadState::default(); 2],
            lp_state: [BiquadState::default(); 2],
            hp_state: [BiquadState::default(); 2],
            cur_low_db: 0.0,
            cur_mid_db: 0.0,
            cur_high_db: 0.0,
            designed_low_db: 0.0,
            designed_mid_db: 0.0,
            designed_high_db: 0.0,
            cur_lp_log_hz: lp_log,
            cur_hp_log_hz: hp_log,
            designed_lp_log_hz: lp_log,
            designed_hp_log_hz: hp_log,
            cur_lp_mix: 0.0,
            cur_hp_mix: 0.0,
            cur_kill_low: 0.0,
            cur_kill_mid: 0.0,
            cur_kill_high: 0.0,
            cur_all_mute: 0.0,
            cur_wet: 1.0,
        }
    }

    #[inline]
    fn is_neutral_settled(&self) -> bool {
        self.cur_low_db == 0.0
            && self.cur_mid_db == 0.0
            && self.cur_high_db == 0.0
            && self.cur_lp_mix == 0.0
            && self.cur_hp_mix == 0.0
            && self.cur_kill_low == 0.0
            && self.cur_kill_mid == 0.0
            && self.cur_kill_high == 0.0
            && self.cur_all_mute == 0.0
    }

    #[inline]
    pub fn is_bypassed(&self, params: MixDeckFxParams) -> bool {
        let target_wet = if params.wet.is_finite() {
            params.wet.clamp(0.0, 1.0) as f64
        } else {
            0.0
        };
        if target_wet <= 0.001 && self.cur_wet == 0.0 {
            return true;
        }
        params.is_bypass() && self.is_neutral_settled()
    }

    #[inline]
    fn clear_all_states(&mut self) {
        self.low_state = [BiquadState::default(); 2];
        self.mid_state = [BiquadState::default(); 2];
        self.high_state = [BiquadState::default(); 2];
        self.lp_state = [BiquadState::default(); 2];
        self.hp_state = [BiquadState::default(); 2];
        self.kill_hpf_state = [BiquadState::default(); 2];
        self.kill_mid_state = [BiquadState::default(); 2];
        self.kill_lpf_state = [BiquadState::default(); 2];
    }

    #[inline]
    fn process_frame(&mut self, frame: &mut [f32], params: MixDeckFxParams) {
        let target_wet = if params.wet.is_finite() {
            params.wet.clamp(0.0, 1.0) as f64
        } else {
            0.0
        };
        let a = self.smooth_alpha;

        self.cur_wet += (target_wet - self.cur_wet) * a;
        if target_wet <= 0.001 && self.cur_wet <= Self::EPS_MIX {
            self.cur_wet = 0.0;
            self.clear_all_states();
            return;
        }
        if (target_wet - self.cur_wet).abs() <= Self::EPS_MIX {
            self.cur_wet = target_wet;
        }

        let target_low_db = if params.low_shelf_db.is_finite() {
            params.low_shelf_db.clamp(-36.0, 24.0) as f64
        } else {
            0.0
        };
        let target_mid_db = if params.mid_db.is_finite() {
            params.mid_db.clamp(-36.0, 24.0) as f64
        } else {
            0.0
        };
        let target_high_db = if params.high_shelf_db.is_finite() {
            params.high_shelf_db.clamp(-36.0, 24.0) as f64
        } else {
            0.0
        };

        let lp_active = params.lp_cutoff_hz.is_finite() && params.lp_cutoff_hz < 19_500.0;
        let hp_active = params.hp_cutoff_hz.is_finite() && params.hp_cutoff_hz > 20.0;
        let target_lp_hz = if lp_active {
            (params.lp_cutoff_hz as f64).clamp(Self::MIN_CUTOFF_HZ, self.max_lp_hz)
        } else {
            self.max_lp_hz
        };
        let target_hp_hz = if hp_active {
            (params.hp_cutoff_hz as f64).clamp(Self::MIN_CUTOFF_HZ, self.max_lp_hz)
        } else {
            Self::MIN_CUTOFF_HZ
        };
        let target_lp_log = target_lp_hz.ln();
        let target_hp_log = target_hp_hz.ln();
        let target_lp_mix = if lp_active { 1.0 } else { 0.0 };
        let target_hp_mix = if hp_active { 1.0 } else { 0.0 };

        let target_kill_low = if params.mute_lows { 1.0 } else { 0.0 };
        let target_kill_mid = if params.mute_mids { 1.0 } else { 0.0 };
        let target_kill_high = if params.mute_highs { 1.0 } else { 0.0 };
        let target_all_mute = if params.mute_lows && params.mute_mids && params.mute_highs {
            1.0
        } else {
            0.0
        };

        let mut force_recompute = false;
        if lp_active && self.cur_lp_mix == 0.0 {
            self.cur_lp_log_hz = target_lp_log;
            self.designed_lp_log_hz = target_lp_log - 1.0;
            self.lp_state = [BiquadState::default(); 2];
            force_recompute = true;
        }
        if hp_active && self.cur_hp_mix == 0.0 {
            self.cur_hp_log_hz = target_hp_log;
            self.designed_hp_log_hz = target_hp_log + 1.0;
            self.hp_state = [BiquadState::default(); 2];
            force_recompute = true;
        }

        // Smooth gains and log-cutoffs per sample.
        self.cur_low_db += (target_low_db - self.cur_low_db) * a;
        if (target_low_db - self.cur_low_db).abs() <= Self::EPS_DB {
            self.cur_low_db = if target_low_db.abs() <= 0.01 {
                0.0
            } else {
                target_low_db
            };
        }
        self.cur_mid_db += (target_mid_db - self.cur_mid_db) * a;
        if (target_mid_db - self.cur_mid_db).abs() <= Self::EPS_DB {
            self.cur_mid_db = if target_mid_db.abs() <= 0.01 {
                0.0
            } else {
                target_mid_db
            };
        }
        self.cur_high_db += (target_high_db - self.cur_high_db) * a;
        if (target_high_db - self.cur_high_db).abs() <= Self::EPS_DB {
            self.cur_high_db = if target_high_db.abs() <= 0.01 {
                0.0
            } else {
                target_high_db
            };
        }

        self.cur_lp_log_hz += (target_lp_log - self.cur_lp_log_hz) * a;
        if (target_lp_log - self.cur_lp_log_hz).abs() <= Self::EPS_LOG_HZ * 0.25 {
            self.cur_lp_log_hz = target_lp_log;
        }
        self.cur_hp_log_hz += (target_hp_log - self.cur_hp_log_hz) * a;
        if (target_hp_log - self.cur_hp_log_hz).abs() <= Self::EPS_LOG_HZ * 0.25 {
            self.cur_hp_log_hz = target_hp_log;
        }

        self.cur_lp_mix += (target_lp_mix - self.cur_lp_mix) * a;
        if (target_lp_mix - self.cur_lp_mix).abs() <= Self::EPS_MIX {
            self.cur_lp_mix = target_lp_mix;
            if self.cur_lp_mix == 0.0 {
                self.lp_state = [BiquadState::default(); 2];
            }
        }
        self.cur_hp_mix += (target_hp_mix - self.cur_hp_mix) * a;
        if (target_hp_mix - self.cur_hp_mix).abs() <= Self::EPS_MIX {
            self.cur_hp_mix = target_hp_mix;
            if self.cur_hp_mix == 0.0 {
                self.hp_state = [BiquadState::default(); 2];
            }
        }

        self.cur_kill_low += (target_kill_low - self.cur_kill_low) * a;
        if (target_kill_low - self.cur_kill_low).abs() <= Self::EPS_MIX {
            self.cur_kill_low = target_kill_low;
            if self.cur_kill_low == 0.0 {
                self.kill_hpf_state = [BiquadState::default(); 2];
            }
        }
        self.cur_kill_mid += (target_kill_mid - self.cur_kill_mid) * a;
        if (target_kill_mid - self.cur_kill_mid).abs() <= Self::EPS_MIX {
            self.cur_kill_mid = target_kill_mid;
            if self.cur_kill_mid == 0.0 {
                self.kill_mid_state = [BiquadState::default(); 2];
            }
        }
        self.cur_kill_high += (target_kill_high - self.cur_kill_high) * a;
        if (target_kill_high - self.cur_kill_high).abs() <= Self::EPS_MIX {
            self.cur_kill_high = target_kill_high;
            if self.cur_kill_high == 0.0 {
                self.kill_lpf_state = [BiquadState::default(); 2];
            }
        }
        self.cur_all_mute += (target_all_mute - self.cur_all_mute) * a;
        if (target_all_mute - self.cur_all_mute).abs() <= Self::EPS_MIX {
            self.cur_all_mute = target_all_mute;
        }

        if self.cur_low_db == 0.0 && target_low_db.abs() <= 0.01 {
            self.low_state = [BiquadState::default(); 2];
        }
        if self.cur_mid_db == 0.0 && target_mid_db.abs() <= 0.01 {
            self.mid_state = [BiquadState::default(); 2];
        }
        if self.cur_high_db == 0.0 && target_high_db.abs() <= 0.01 {
            self.high_state = [BiquadState::default(); 2];
        }

        if force_recompute || self.recompute_countdown == 0 {
            let mut updated = false;
            if (self.cur_low_db - self.designed_low_db).abs() >= Self::EPS_DB {
                if let Some(f) = Biquad::design(
                    FilterKind::LowShelf,
                    self.fs,
                    Self::LOW_SHELF_HZ.min(self.max_lp_hz),
                    self.cur_low_db,
                    FRAC_1_SQRT_2,
                ) {
                    self.low_biquad = f;
                    self.designed_low_db = self.cur_low_db;
                    updated = true;
                }
            }
            if (self.cur_mid_db - self.designed_mid_db).abs() >= Self::EPS_DB {
                if let Some(f) = Biquad::design(
                    FilterKind::Peaking,
                    self.fs,
                    Self::MID_PEAK_HZ.min(self.max_lp_hz),
                    self.cur_mid_db,
                    1.0,
                ) {
                    self.mid_biquad = f;
                    self.designed_mid_db = self.cur_mid_db;
                    updated = true;
                }
            }
            if (self.cur_high_db - self.designed_high_db).abs() >= Self::EPS_DB {
                if let Some(f) = Biquad::design(
                    FilterKind::HighShelf,
                    self.fs,
                    Self::HIGH_SHELF_HZ.min(self.max_lp_hz),
                    self.cur_high_db,
                    FRAC_1_SQRT_2,
                ) {
                    self.high_biquad = f;
                    self.designed_high_db = self.cur_high_db;
                    updated = true;
                }
            }
            if self.cur_lp_mix > 0.0
                && (self.cur_lp_log_hz - self.designed_lp_log_hz).abs() >= Self::EPS_LOG_HZ
            {
                let hz = self
                    .cur_lp_log_hz
                    .exp()
                    .clamp(Self::MIN_CUTOFF_HZ, self.max_lp_hz);
                if let Some(f) =
                    Biquad::design(FilterKind::LowPass, self.fs, hz, 0.0, FRAC_1_SQRT_2)
                {
                    self.lp_biquad = f;
                    self.designed_lp_log_hz = self.cur_lp_log_hz;
                    updated = true;
                }
            }
            if self.cur_hp_mix > 0.0
                && (self.cur_hp_log_hz - self.designed_hp_log_hz).abs() >= Self::EPS_LOG_HZ
            {
                let hz = self
                    .cur_hp_log_hz
                    .exp()
                    .clamp(Self::MIN_CUTOFF_HZ, self.max_lp_hz);
                if let Some(f) =
                    Biquad::design(FilterKind::HighPass, self.fs, hz, 0.0, FRAC_1_SQRT_2)
                {
                    self.hp_biquad = f;
                    self.designed_hp_log_hz = self.cur_hp_log_hz;
                    updated = true;
                }
            }
            if updated {
                self.recompute_countdown = 15;
            }
        } else {
            self.recompute_countdown -= 1;
        }

        if self.is_neutral_settled() {
            return;
        }

        let low_eq_on = self.cur_low_db != 0.0;
        let mid_eq_on = self.cur_mid_db != 0.0;
        let high_eq_on = self.cur_high_db != 0.0;
        let lp_mix = self.cur_lp_mix as f32;
        let hp_mix = self.cur_hp_mix as f32;
        let kill_low = self.cur_kill_low as f32;
        let kill_mid = self.cur_kill_mid as f32;
        let kill_high = self.cur_kill_high as f32;
        let all_mute_gain = (1.0 - self.cur_all_mute) as f32;
        let wet = self.cur_wet as f32;

        let ch = frame.len().min(self.channels);
        for (c, slot) in frame.iter_mut().take(ch).enumerate() {
            let dry = *slot;
            let mut s = dry;
            if low_eq_on {
                s = self.low_state[c].process(&self.low_biquad, s);
            }
            if mid_eq_on {
                s = self.mid_state[c].process(&self.mid_biquad, s);
            }
            if high_eq_on {
                s = self.high_state[c].process(&self.high_biquad, s);
            }
            if hp_mix > 0.0 {
                let hp = self.hp_state[c].process(&self.hp_biquad, s);
                s += (hp - s) * hp_mix;
            }
            if lp_mix > 0.0 {
                let lp = self.lp_state[c].process(&self.lp_biquad, s);
                s += (lp - s) * lp_mix;
            }
            if kill_low > 0.0 {
                let kh = self.kill_hpf_state[c].process(&self.kill_hpf, s);
                s += (kh - s) * kill_low;
            }
            if kill_mid > 0.0 {
                let km = self.kill_mid_state[c].process(&self.kill_mid, s);
                s += (km - s) * kill_mid;
            }
            if kill_high > 0.0 {
                let kl = self.kill_lpf_state[c].process(&self.kill_lpf, s);
                s += (kl - s) * kill_high;
            }
            if all_mute_gain < 1.0 {
                s *= all_mute_gain;
            }
            *slot = if wet >= 1.0 { s } else { dry + (s - dry) * wet };
        }
    }

    /// Processes interleaved float PCM in place with zero heap allocations.
    pub fn process_in_place(&mut self, interleaved: &mut [f32], params: MixDeckFxParams) {
        if interleaved.is_empty() || self.is_bypassed(params) {
            return;
        }
        let ch = self.channels;
        for frame in interleaved.chunks_exact_mut(ch) {
            self.process_frame(frame, params);
        }
    }
}

/// Zero-allocation mid/side vocal pocket ducker (~300–3500 Hz on center Mid).
/// Preserves stereo Side (`L - R`) content completely untouched; falls back to
/// direct band attenuation on mono signals.
pub struct VocalPocketDucker {
    channels: usize,
    smooth_alpha: f64,
    bp: Biquad,
    bp_state: BiquadState,
    cur_amount: f64,
}

impl VocalPocketDucker {
    const CENTER_HZ: f64 = 1_025.0;
    const BAND_Q: f64 = 0.35;
    const MAX_ATTEN: f32 = 0.95;
    const EPS_AMOUNT: f64 = 1e-5;

    pub fn new(sample_rate: u32, channels: u8) -> Self {
        let fs = sample_rate.max(8_000) as f64;
        let center_hz = Self::CENTER_HZ.min(fs * 0.25);
        Self {
            channels: (channels as usize).clamp(1, 2),
            smooth_alpha: 1.0 - (-1.0 / (fs * 0.012)).exp(),
            bp: Biquad::design(FilterKind::BandPass, fs, center_hz, 0.0, Self::BAND_Q)
                .expect("valid vocal pocket bandpass"),
            bp_state: BiquadState::default(),
            cur_amount: 0.0,
        }
    }

    #[inline]
    pub fn is_bypassed(&self, amount: f32) -> bool {
        let target = if amount.is_finite() {
            amount.clamp(0.0, 1.0)
        } else {
            0.0
        };
        target <= 0.001 && self.cur_amount == 0.0
    }

    #[inline]
    fn process_frame(&mut self, frame: &mut [f32], amount: f32) {
        let target = if amount.is_finite() {
            amount.clamp(0.0, 1.0) as f64
        } else {
            0.0
        };
        self.cur_amount += (target - self.cur_amount) * self.smooth_alpha;
        if target <= 0.001 && self.cur_amount <= Self::EPS_AMOUNT {
            self.cur_amount = 0.0;
            self.bp_state = BiquadState::default();
            return;
        }
        if (target - self.cur_amount).abs() <= Self::EPS_AMOUNT {
            self.cur_amount = target;
        }

        let k = self.cur_amount as f32 * Self::MAX_ATTEN;
        if frame.len() >= 2 && self.channels >= 2 {
            let mid = 0.5 * (frame[0] + frame[1]);
            let duck = self.bp_state.process(&self.bp, mid) * k;
            frame[0] -= duck;
            frame[1] -= duck;
        } else if let Some(s) = frame.first_mut() {
            let duck = self.bp_state.process(&self.bp, *s) * k;
            *s -= duck;
        }
    }

    /// Processes interleaved float PCM in place with zero heap allocations.
    pub fn process_in_place(&mut self, interleaved: &mut [f32], amount: f32) {
        if interleaved.is_empty() || self.is_bypassed(amount) {
            return;
        }
        let ch = self.channels;
        for frame in interleaved.chunks_exact_mut(ch) {
            self.process_frame(frame, amount);
        }
    }
}

/// Zero-allocation BPM-synced stereo feedback delay ring buffer (dotted-eighth)
/// with high-cut damped feedback and smooth wet/dry blending.
pub struct BeatEchoTail {
    fs: f64,
    channels: usize,
    max_frames: usize,
    buf: Vec<f32>,
    write_pos: usize,
    damp_state: [f32; 2],
    damp_alpha: f32,
    smooth_alpha: f64,
    delay_alpha: f64,
    cur_delay_frames: f64,
    cur_wet: f64,
    cur_send: f64,
    quiet_frames: usize,
    tail_active: bool,
}

impl BeatEchoTail {
    const FEEDBACK: f32 = 0.45;
    const DAMP_HZ: f64 = 3_500.0;
    const EPS_WET: f64 = 1e-5;
    const TAIL_FLOOR: f32 = 1e-6;

    pub fn new(sample_rate: u32, channels: u8) -> Self {
        let fs = sample_rate.max(8_000) as f64;
        let ch = (channels as usize).clamp(1, 2);
        let max_frames = ((fs * 1.5).round() as usize).clamp(1, 576_000);
        let default_delay = (0.75 * 60.0 / 120.0 * fs).clamp(1.0, (max_frames - 1).max(1) as f64);
        let damp_alpha = (1.0 - (-2.0 * std::f64::consts::PI * Self::DAMP_HZ / fs).exp()) as f32;
        Self {
            fs,
            channels: ch,
            max_frames,
            buf: vec![0.0; max_frames * ch],
            write_pos: 0,
            damp_state: [0.0; 2],
            damp_alpha: damp_alpha.clamp(0.01, 1.0),
            smooth_alpha: 1.0 - (-1.0 / (fs * 0.012)).exp(),
            delay_alpha: 1.0 - (-1.0 / (fs * 0.030)).exp(),
            cur_delay_frames: default_delay,
            cur_wet: 0.0,
            cur_send: 0.0,
            quiet_frames: max_frames,
            tail_active: false,
        }
    }

    #[inline]
    pub fn is_bypassed(&self, wet: f32) -> bool {
        let target_wet = if wet.is_finite() {
            wet.clamp(0.0, 1.0)
        } else {
            0.0
        };
        target_wet <= 0.001 && self.cur_wet == 0.0 && !self.tail_active
    }

    #[inline]
    fn target_delay_frames(&self, bpm: f32) -> f64 {
        let clamped_bpm = if bpm.is_finite() {
            bpm.clamp(60.0, 200.0) as f64
        } else {
            120.0
        };
        let sec = 0.75 * 60.0 / clamped_bpm;
        let max_d = self.max_frames.saturating_sub(1).max(1) as f64;
        (sec * self.fs).clamp(1.0, max_d)
    }

    #[inline]
    fn process_frame(&mut self, frame: &mut [f32], bpm: f32, wet: f32) {
        let target_wet = if wet.is_finite() {
            wet.clamp(0.0, 1.0) as f64
        } else {
            0.0
        };
        let target_send = if target_wet > 0.001 { 1.0 } else { 0.0 };
        let target_delay = self.target_delay_frames(bpm);

        if self.cur_wet == 0.0 && !self.tail_active {
            if target_wet <= 0.001 {
                return;
            }
            self.cur_delay_frames = target_delay;
        }

        self.cur_wet += (target_wet - self.cur_wet) * self.smooth_alpha;
        if target_wet <= 0.001 && self.cur_wet <= Self::EPS_WET {
            self.cur_wet = 0.0;
        } else if (target_wet - self.cur_wet).abs() <= Self::EPS_WET {
            self.cur_wet = target_wet;
        }

        self.cur_send += (target_send - self.cur_send) * self.smooth_alpha;
        if (target_send - self.cur_send).abs() <= Self::EPS_WET {
            self.cur_send = target_send;
        }

        self.cur_delay_frames += (target_delay - self.cur_delay_frames) * self.delay_alpha;
        if (target_delay - self.cur_delay_frames).abs() < 0.05 {
            self.cur_delay_frames = target_delay;
        }

        let max_f = self.max_frames;
        let max_d = max_f.saturating_sub(1).max(1) as f64;
        let delay = self.cur_delay_frames.clamp(1.0, max_d);
        let d_floor = delay.floor() as usize;
        let frac = (delay - d_floor as f64) as f32;
        let idx0 = (self.write_pos + max_f - d_floor) % max_f;
        let idx1 = if idx0 == 0 { max_f - 1 } else { idx0 - 1 };

        let ch = frame.len().min(self.channels);
        let wet_f = self.cur_wet as f32;
        let send_f = self.cur_send as f32;
        let mut frame_peak = 0.0f32;

        for (c, slot) in frame.iter_mut().take(ch).enumerate() {
            let dry = *slot;
            let s0 = self.buf[idx0 * self.channels + c];
            let s1 = self.buf[idx1 * self.channels + c];
            let delayed = s0 + (s1 - s0) * frac;

            let damped = self.damp_state[c] + (delayed - self.damp_state[c]) * self.damp_alpha;
            self.damp_state[c] = if damped.abs() < Self::TAIL_FLOOR {
                0.0
            } else {
                damped
            };
            let fb = (self.damp_state[c] * Self::FEEDBACK + dry * send_f).clamp(-4.0, 4.0);
            let write_val = if fb.abs() < Self::TAIL_FLOOR { 0.0 } else { fb };
            self.buf[self.write_pos * self.channels + c] = write_val;
            frame_peak = frame_peak.max(delayed.abs()).max(write_val.abs());

            if wet_f > 0.0 {
                *slot = dry + delayed * wet_f;
            }
        }

        self.write_pos += 1;
        if self.write_pos == max_f {
            self.write_pos = 0;
        }

        if frame_peak > Self::TAIL_FLOOR {
            self.quiet_frames = 0;
            self.tail_active = true;
        } else {
            self.quiet_frames = self.quiet_frames.saturating_add(1);
            if self.quiet_frames >= max_f {
                self.tail_active = false;
                self.damp_state = [0.0; 2];
            }
        }
    }

    /// Processes interleaved float PCM in place with zero heap allocations.
    pub fn process_in_place(&mut self, interleaved: &mut [f32], bpm: f32, wet: f32) {
        if interleaved.is_empty() || self.is_bypassed(wet) {
            return;
        }
        let ch = self.channels;
        for frame in interleaved.chunks_exact_mut(ch) {
            self.process_frame(frame, bpm, wet);
        }
    }
}

pub struct DeckPlayback {
    resampler: DualDeckResampler,
    stretch: WsolaStretcher,
    light: bool,
    phase: AutoMixPhase,
    played: u64,
    fed: u64,
    fx_a: MixDeckFilter,
    fx_b: MixDeckFilter,
    vocal: VocalPocketDucker,
    echo: BeatEchoTail,
}

impl DeckPlayback {
    pub fn new(source: AudioFormat, output: AudioFormat, light: bool) -> Self {
        Self {
            resampler: DualDeckResampler::new(
                source.sample_rate,
                output.sample_rate,
                source.channels.clamp(1, 2),
                output.channels,
                !light,
            ),
            stretch: WsolaStretcher::new(output.sample_rate, output.channels),
            light,
            phase: AutoMixPhase::PreCueing,
            played: 0,
            fed: 0,
            fx_a: MixDeckFilter::new(output.sample_rate, output.channels),
            fx_b: MixDeckFilter::new(output.sample_rate, output.channels),
            vocal: VocalPocketDucker::new(output.sample_rate, output.channels),
            echo: BeatEchoTail::new(output.sample_rate, output.channels),
        }
    }

    pub fn phase(&self) -> AutoMixPhase {
        self.phase
    }

    pub fn played_frames(&self) -> u64 {
        self.played
    }

    /// Keep interpolation and WSOLA lookahead in the ring until heard. A slow
    /// stream must never advance either cursor or replace part of A with zeros.
    pub fn incoming(&mut self, queue: &DeckQueue, frames: usize, tempo: f32) -> Vec<u8> {
        if !(1..=65536).contains(&frames) || self.phase == AutoMixPhase::PostMixHandoff {
            return Vec::new();
        }
        let tempo = if self.light { 1.0 } else { tempo };
        let need = self.stretch.recommended_input_frames(frames, tempo);
        let r = &mut self.resampler;
        let want = if r.needs_resample() && need > 0 {
            (r.phase + need as f64 * r.step).ceil() as usize + if r.cubic { 4 } else { 2 }
        } else {
            need
        };
        let fresh = want.saturating_sub(r.history.len() / r.src_ch);
        let ahead = (self.fed - self.played) as usize;
        if queue.queued_frames() < ahead + fresh {
            self.phase = AutoMixPhase::BufferingMix;
            return Vec::new();
        }
        // A light deck never changes tempo. With the same format we can emit the
        // required UniFFI return buffer directly, without staging two PCM vectors.
        if self.light && !r.needs_resample() {
            let mut bytes = Vec::with_capacity(frames * r.src_ch * 4);
            for sample in queue.peek(0, frames) {
                bytes.extend_from_slice(&sample.to_le_bytes());
            }
            queue.retire(frames);
            self.played += frames as u64;
            self.fed = self.played;
            self.phase = AutoMixPhase::Crossfading;
            return bytes;
        }
        let input: Vec<_> = queue.peek(ahead, fresh).collect();
        self.fed += fresh as u64;
        let converted = if r.needs_resample() {
            r.process(&input, need)
        } else {
            input
        };
        let audio = self.stretch.push_and_stretch(&converted, frames, tempo);
        // The best correlation offset can differ from the nominal tempo clock.
        // Use the actual emitted grain and subtract any pending synthesis FIFO.
        let pending = self.stretch.out_fifo.len() / self.stretch.channels;
        let next = self.stretch.continuation.saturating_sub(pending as u64);
        let consumed = ((next as f64 * r.step).round() as u64).clamp(self.played, self.fed);
        queue.retire((consumed - self.played) as usize);
        self.played = consumed;
        self.phase = AutoMixPhase::Crossfading;
        audio.into_iter().flat_map(f32::to_le_bytes).collect()
    }

    /// Interpolate inside codec blocks. Smooth/manual transitions use analytical
    /// equal power, while saved custom curves keep their own control points.
    pub fn blend(&mut self, a: &mut [u8], b: &[u8], env: MixEnvelope) {
        let stride = self.stretch.channels * 4;
        if a.is_empty() || a.len() != b.len() || !a.len().is_multiple_of(stride) {
            return;
        }
        let last = (a.len() / stride).saturating_sub(1).max(1);
        for (i, (left, right)) in a
            .chunks_exact_mut(stride)
            .zip(b.chunks_exact(stride))
            .enumerate()
        {
            let t = i as f32 / last as f32;
            let lerp = |x: f32, y: f32| x + (y - x) * t;
            let p = lerp(env.progress, env.end_progress).clamp(0.0, 1.0);
            let (ga, gb) = if env.equal_power {
                equal_power_gains(p)
            } else {
                (
                    lerp(env.gain_a, env.end_gain_a),
                    lerp(env.gain_b, env.end_gain_b),
                )
            };
            // Release loudness matching before the native-rate bypass.
            let gain = 1.0 + (env.match_gain - 1.0) * ((1.0 - p) * 10.0).min(1.0);
            for (x, y) in left
                .as_chunks_mut::<4>()
                .0
                .iter_mut()
                .zip(right.as_chunks::<4>().0)
            {
                if p >= 1.0 {
                    *x = *y;
                } else if p > 0.0 {
                    let sum = f32::from_le_bytes(*x) * ga + f32::from_le_bytes(*y) * gb * gain;
                    *x = overlap_limit(sum, p).to_le_bytes();
                }
            }
        }
        if env.end_progress >= 1.0 {
            self.phase = AutoMixPhase::PostMixHandoff;
        }
    }

    pub fn handoff(&mut self, queue: &DeckQueue) -> Vec<u8> {
        self.phase = AutoMixPhase::PostMixHandoff;
        let frames = queue.queued_frames();
        let tail = queue.peek(0, frames).flat_map(f32::to_le_bytes).collect();
        queue.retire(frames);
        tail
    }

    /// Runs live Deck A FX, vocal pocket ducker (A), echo tail (A), Deck B FX,
    /// and equal-power/custom blending + `overlap_limit` in a single allocation-free pass.
    #[allow(clippy::too_many_arguments)]
    pub fn blend_with_fx(
        &mut self,
        a: &mut [u8],
        b: &[u8],
        env: MixEnvelope,
        fx_a: MixDeckFxParams,
        fx_b: MixDeckFxParams,
        vocal_duck: f32,
        echo_bpm: f32,
        echo_wet: f32,
    ) {
        let ch = self.stretch.channels;
        let stride = ch * 4;
        if a.is_empty() || a.len() != b.len() || !a.len().is_multiple_of(stride) {
            return;
        }
        let frames = a.len() / stride;
        let last = frames.saturating_sub(1).max(1);
        let bypass_a = self.fx_a.is_bypassed(fx_a);
        let bypass_b = self.fx_b.is_bypassed(fx_b);
        let bypass_vocal = self.vocal.is_bypassed(vocal_duck);
        let bypass_echo = self.echo.is_bypassed(echo_wet);

        for (i, (left, right)) in a
            .chunks_exact_mut(stride)
            .zip(b.chunks_exact(stride))
            .enumerate()
        {
            let t = i as f32 / last as f32;
            let lerp = |x: f32, y: f32| x + (y - x) * t;
            let p = lerp(env.progress, env.end_progress).clamp(0.0, 1.0);

            if p <= 0.0 && bypass_a && bypass_vocal && bypass_echo {
                continue;
            }
            if p >= 1.0 && bypass_b {
                left.copy_from_slice(right);
                continue;
            }

            let mut sa = [0.0f32; 2];
            let mut sb = [0.0f32; 2];
            for c in 0..ch {
                sa[c] = f32::from_le_bytes(left[c * 4..(c + 1) * 4].try_into().unwrap());
                sb[c] = f32::from_le_bytes(right[c * 4..(c + 1) * 4].try_into().unwrap());
            }
            if !bypass_a {
                self.fx_a.process_frame(&mut sa[..ch], fx_a);
            }
            if !bypass_vocal {
                self.vocal.process_frame(&mut sa[..ch], vocal_duck);
            }
            if !bypass_echo {
                self.echo.process_frame(&mut sa[..ch], echo_bpm, echo_wet);
            }
            if !bypass_b {
                self.fx_b.process_frame(&mut sb[..ch], fx_b);
            }

            let (ga, gb) = if env.equal_power {
                equal_power_gains(p)
            } else {
                (
                    lerp(env.gain_a, env.end_gain_a),
                    lerp(env.gain_b, env.end_gain_b),
                )
            };
            // Release loudness matching before the native-rate bypass.
            let gain = 1.0 + (env.match_gain - 1.0) * ((1.0 - p) * 10.0).min(1.0);
            for c in 0..ch {
                let out_s = if p >= 1.0 {
                    sb[c]
                } else if p <= 0.0 {
                    sa[c]
                } else {
                    overlap_limit(sa[c] * ga + sb[c] * gb * gain, p)
                };
                left[c * 4..(c + 1) * 4].copy_from_slice(&out_s.to_le_bytes());
            }
        }
        if env.end_progress >= 1.0 {
            self.phase = AutoMixPhase::PostMixHandoff;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn usb_samples(bytes: &[u8]) -> Vec<i32> {
        bytes
            .as_chunks::<4>()
            .0
            .iter()
            .copied()
            .map(i32::from_le_bytes)
            .collect()
    }

    fn float_bytes(samples: &[f32]) -> Vec<u8> {
        samples.iter().flat_map(|x| x.to_le_bytes()).collect()
    }

    #[test]
    fn usb_same_rate_mix_keeps_every_24_bit_sample() {
        let source = [0, 256, -256, 0x7FFF_FF00, i32::MIN, 0x1234_5600];
        let floats: Vec<f32> = source
            .iter()
            .map(|x| (*x as f64 / 2_147_483_648.0) as f32)
            .collect();
        let mut deck = DualDeckResampler::new(48_000, 48_000, 2, 2, true);
        let out = deck.usb_pcm(&float_bytes(&floats), false, 24, &mut 1);
        assert_eq!(usb_samples(&out), source);
        assert!(deck.usb_pcm(&[], true, 24, &mut 1).is_empty());
    }

    #[test]
    fn usb_held_clock_is_seamless_across_blocks_and_flushes_the_tail() {
        let tone: Vec<f32> = (0..9_600)
            .flat_map(|i| {
                let x = (i as f32 * 0.03).sin() * 0.5;
                [x, -x]
            })
            .collect();
        let mut whole = DualDeckResampler::new(48_000, 44_100, 2, 2, true);
        let expected = whole.usb_pcm(&float_bytes(&tone), true, 24, &mut 1);
        let mut parts = DualDeckResampler::new(48_000, 44_100, 2, 2, true);
        let mut actual = Vec::new();
        for block in tone.chunks(1_154) {
            actual.extend(parts.usb_pcm(&float_bytes(block), false, 24, &mut 1));
        }
        actual.extend(parts.usb_pcm(&[], true, 24, &mut 1));
        let (expected, actual) = (usb_samples(&expected), usb_samples(&actual));
        assert!((actual.len() / 2).abs_diff(8_820) <= 1);
        assert!(actual.len().abs_diff(expected.len()) <= 2);
        for (a, b) in actual.iter().zip(&expected) {
            assert!((*a as i64 - *b as i64).abs() < 1 << 12);
        }
    }

    #[test]
    fn a_held_clock_keeps_treble_clean_and_ultrasound_out() {
        use std::f64::consts::PI;
        let convert = |from: u32, to: u32, hz: f64| -> Vec<f64> {
            let tone: Vec<f32> = (0..from / 2)
                .map(|i| (0.5 * (2.0 * PI * hz * i as f64 / from as f64).sin()) as f32)
                .collect();
            let mut deck = DualDeckResampler::new(from, to, 1, 1, true);
            let mut out = deck.usb_pcm(&float_bytes(&tone), false, 24, &mut 1);
            out.extend(deck.usb_pcm(&[], true, 24, &mut 1));
            usb_samples(&out)
                .iter()
                .map(|x| *x as f64 / 2_147_483_648.0)
                .collect()
        };
        for (from, to) in [(44_100, 48_000), (48_000, 44_100), (96_000, 44_100)] {
            let hz = 15_000.0;
            let out = convert(from, to, hz);
            assert!(out.len().abs_diff(to as usize / 2) <= 1);
            for (i, x) in out.iter().enumerate().skip(1_000).take(20_000) {
                let want = 0.5 * (2.0 * PI * hz * i as f64 / to as f64).sin();
                assert!((x - want).abs() < 1e-3, "{from}->{to} {i}: {x} {want}");
            }
        }
        let hidden = convert(96_000, 44_100, 30_000.0);
        assert!(hidden[1_000..20_000].iter().all(|x| x.abs() < 1e-3));
    }

    #[test]
    fn usb_16_bit_mix_is_dithered_onto_the_dac_grid_without_wrapping() {
        let quiet = vec![0.3f32 / 32_768.0; 20_000];
        let mut deck = DualDeckResampler::new(44_100, 44_100, 2, 2, true);
        let out = usb_samples(&deck.usb_pcm(&float_bytes(&quiet), false, 16, &mut 7));
        assert!(out.iter().all(|x| x & 0xFFFF == 0));
        let mean = out.iter().map(|x| (*x >> 16) as f64).sum::<f64>() / out.len() as f64;
        assert!((mean - 0.3).abs() < 0.05, "{mean}");
        let loud = usb_samples(&deck.usb_pcm(&float_bytes(&[1.0, -1.0]), false, 16, &mut 7));
        assert!(loud[0] > 0 && loud[1] < 0);
    }

    fn pcm(rate: u32, bits: u16, ch: u8) -> AudioFormat {
        AudioFormat {
            sample_rate: rate,
            bit_depth: bits,
            channels: ch,
        }
    }

    fn ramp(start: usize, frames: usize) -> Vec<u8> {
        (start..start + frames)
            .flat_map(|i| (i as f32).to_le_bytes())
            .collect()
    }

    #[test]
    fn streamed_blocks_wrap_without_dropping_or_repeating_pcm() {
        let format = pcm(44100, 16, 1);
        let transition = crate::api::MixTransition::new(format, format, false);
        assert_eq!(transition.phase(), AutoMixPhase::PreCueing);
        assert!(!transition.offer(vec![0; 5]));
        assert!(transition.offer(ramp(0, 32768)));
        assert!(!transition.offer(ramp(32768, 1)));
        assert_eq!(transition.incoming(31000, 1.0), ramp(0, 31000));
        assert_eq!(transition.phase(), AutoMixPhase::Crossfading);
        assert!(transition.offer(ramp(32768, 1731)));
        assert!(transition.incoming(3500, 1.0).is_empty());
        assert_eq!(transition.phase(), AutoMixPhase::BufferingMix);
        assert_eq!(transition.played_frames(), 31000);
        assert_eq!(transition.queued_frames(), 3499);
        assert!(transition.offer(ramp(34499, 11)));
        assert_eq!(transition.incoming(3500, 1.0), ramp(31000, 3500));
        assert_eq!(transition.handoff(), ramp(34500, 10));
        assert!(transition.handoff().is_empty());
        assert_eq!(transition.phase(), AutoMixPhase::PostMixHandoff);
    }

    #[test]
    fn light_deck_keeps_the_first_transient_and_exact_native_clock() {
        let format = pcm(48000, 32, 2);
        let deck = crate::api::MixTransition::new(format, format, true);
        let samples = [0.85, -0.75, 0.25, 0.5, 0.2, -0.4];
        assert!(deck.offer(float_bytes(&samples)));
        assert!(deck.incoming(4, 1.25).is_empty());
        assert_eq!(deck.played_frames(), 0);
        assert_eq!(deck.incoming(1, 1.25), float_bytes(&samples[..2]));
        assert_eq!(deck.incoming(1, 0.75), float_bytes(&samples[2..4]));
        assert_eq!(deck.played_frames(), 2);
        assert_eq!(deck.handoff(), float_bytes(&samples[4..]));
    }

    #[test]
    fn overlap_knee_is_monotone_and_continuous() {
        for sign in [-1.0, 1.0] {
            let mut previous = 0.0;
            for i in 1..=2000 {
                let x = i as f32 / 1000.0;
                let y = overlap_limit(sign * x, 0.5) * sign;
                assert!(y >= previous && y - previous <= 0.00101 && y < 1.0);
                previous = y;
            }
        }
        assert_eq!(overlap_limit(0.9, 0.5), 0.9);
        assert!(overlap_limit(1.0, 0.99999) > 0.9999);
    }

    #[test]
    fn manual_fade_has_exact_endpoints_and_no_gain_steps_inside_a_block() {
        let format = pcm(48000, 24, 2);
        let transition = crate::api::MixTransition::new(format, format, false);
        let a = [0.5_f32, 0.0]
            .repeat(9)
            .into_iter()
            .flat_map(f32::to_le_bytes)
            .collect();
        let b = [0.0_f32, 0.5]
            .repeat(9)
            .into_iter()
            .flat_map(f32::to_le_bytes)
            .collect();
        let mixed = transition.blend(
            a,
            b,
            MixEnvelope {
                progress: 0.0,
                end_progress: 1.0,
                gain_a: 1.0,
                gain_b: 0.0,
                end_gain_a: 0.0,
                end_gain_b: 1.0,
                equal_power: true,
                match_gain: 1.0,
            },
        );
        let samples: Vec<_> = mixed
            .as_chunks::<4>()
            .0
            .iter()
            .copied()
            .map(f32::from_le_bytes)
            .collect();
        assert_eq!(&samples[..2], &[0.5, 0.0]);
        assert_eq!(&samples[16..], &[0.0, 0.5]);
        for pair in samples.as_chunks::<2>().0 {
            assert!((pair[0].powi(2) + pair[1].powi(2) - 0.25).abs() < 1e-6);
        }
        assert_eq!(transition.phase(), AutoMixPhase::PostMixHandoff);
    }

    #[test]
    fn cross_rate_handoff_keeps_unheard_native_samples() {
        for light in [true, false] {
            let deck = crate::api::MixTransition::new(pcm(44100, 16, 1), pcm(48000, 24, 2), light);
            assert!(deck.offer(ramp(0, 8000)));
            for _ in 0..10 {
                let block = deck.incoming(480, 1.0);
                assert_eq!(block.len(), 480 * 2 * 4);
            }
            assert_eq!(deck.played_frames(), 4410);
            assert_eq!(deck.handoff(), ramp(4410, 3590));
        }
    }

    #[test]
    fn tempo_lock_and_unity_return_preserve_the_lookahead_on_handoff() {
        let format = pcm(44100, 16, 1);
        let deck = crate::api::MixTransition::new(format, format, false);
        let input: Vec<u8> = (0..24000)
            .flat_map(|i| ((i as f32 * 0.065).sin()).to_le_bytes())
            .collect();
        assert!(deck.offer(input.clone()));
        let mut last = 0.0;
        for i in 0..20 {
            let ratio = if i < 16 { 122.0 / 128.0 } else { 1.0 };
            let out = deck.incoming(731, ratio);
            assert_eq!(out.len(), 731 * 4);
            last = f32::from_le_bytes(out[out.len() - 4..].try_into().unwrap());
        }
        let next = deck.played_frames() as usize;
        assert!(next.abs_diff(14072) < 600, "source position {next}");
        let tail = deck.handoff();
        assert_eq!(tail, input[next * 4..]);
        let first = f32::from_le_bytes(tail[..4].try_into().unwrap());
        assert!(
            (first - last).abs() < 0.09,
            "discontinuity {last} -> {first}"
        );
    }

    #[test]
    fn rate_policy_enforces_seamless_vs_strict_native_relock() {
        let f44 = pcm(44_100, 16, 2);
        let f96 = pcm(96_000, 24, 2);
        let dsd64 = pcm(2_822_400, 1, 2);

        // Same format always allows crossfade (still marks processing while summed).
        let same = decide_mix_rate_policy(
            AutoMixRateMismatchPolicy::StrictNativeRelock,
            f44,
            f44,
            true,
        );
        assert!(same.allow_crossfade);
        assert!(!same.needs_resample);
        assert!(!same.skip_for_native_rate);
        assert!(same.force_processing);
        assert_eq!(same.phase, AutoMixPhase::Crossfading);

        // SEAMLESS_RESAMPLE keeps crossfading and resamples Deck B.
        let seamless =
            decide_mix_rate_policy(AutoMixRateMismatchPolicy::SeamlessResample, f44, f96, true);
        assert!(seamless.allow_crossfade);
        assert!(seamless.needs_resample);
        assert!(!seamless.skip_for_native_rate);
        assert!(seamless.force_processing);
        assert_eq!(seamless.phase, AutoMixPhase::Crossfading);

        // STRICT_NATIVE_RELOCK skips crossfade on exclusive hardware sink with mismatch.
        let strict = decide_mix_rate_policy(
            AutoMixRateMismatchPolicy::StrictNativeRelock,
            f44,
            f96,
            true,
        );
        assert!(!strict.allow_crossfade);
        assert!(!strict.needs_resample);
        assert!(strict.skip_for_native_rate);
        assert!(!strict.force_processing);
        assert_eq!(strict.phase, AutoMixPhase::MixSkippedNativeRate);

        // Non-exclusive sink still allows crossfade even if toggle is on.
        let non_excl = decide_mix_rate_policy(
            AutoMixRateMismatchPolicy::StrictNativeRelock,
            f44,
            f96,
            false,
        );
        assert!(non_excl.allow_crossfade);
        assert!(non_excl.needs_resample);
        assert!(!non_excl.skip_for_native_rate);

        // Bit depth mismatch alone triggers strict relock on exclusive sink.
        let depth_diff = decide_mix_rate_policy(
            AutoMixRateMismatchPolicy::StrictNativeRelock,
            pcm(44_100, 16, 2),
            pcm(44_100, 24, 2),
            true,
        );
        assert!(depth_diff.skip_for_native_rate);
        assert_eq!(depth_diff.phase, AutoMixPhase::MixSkippedNativeRate);

        // DSD never PCM-crossfades.
        let dsd_mix = decide_mix_rate_policy(
            AutoMixRateMismatchPolicy::SeamlessResample,
            dsd64,
            f44,
            true,
        );
        assert!(!dsd_mix.allow_crossfade);
        assert!(dsd_mix.skip_for_native_rate);
    }

    #[test]
    fn equal_power_gains_preserve_power() {
        for i in 0..=100 {
            let p = i as f32 / 100.0;
            let (ga, gb) = equal_power_gains(p);
            let power = ga * ga + gb * gb;
            assert!((power - 1.0).abs() < 1e-5, "p={p} power={power}");
        }
    }

    #[test]
    fn phrase_snapping_aligns_to_4_and_8_bar_boundaries() {
        // 120 BPM => 500 ms/beat => 4 bars = 8_000 ms, 8 bars = 16_000 ms.
        let s4 = snap_outro_to_phrase_ms(165_200, 180_000, 120.0, 0, 4);
        assert_eq!(s4 % 8_000, 0);
        assert_eq!(s4, 168_000);

        let s8 = snap_outro_to_phrase_ms(163_000, 180_000, 120.0, 0, 8);
        assert_eq!(s8 % 16_000, 0);
        assert_eq!(s8, 160_000);

        // Respects downbeat offset.
        let offset = 250;
        let so = snap_outro_to_phrase_ms(165_200, 180_000, 120.0, offset, 4);
        assert_eq!((so - offset) % 8_000, 0);

        // Short track falls back gracefully without exceeding duration.
        let short = snap_outro_to_phrase_ms(5_500, 6_000, 120.0, 0, 8);
        assert!(short <= 6_000);
        assert!(short < 5_500 || (short - 5_500) <= 500);
    }

    #[test]
    fn dual_deck_mixer_transitions_and_120hz_bass_swap() {
        let sr = 48_000u32;
        let mut mixer = DualDeckMixer::new(sr, 2);
        assert_eq!(mixer.phase(), AutoMixPhase::SoloBitPerfect);
        assert!(!mixer.is_forcing_processing());

        mixer.set_phase(AutoMixPhase::BufferingMix);
        assert!(!mixer.is_forcing_processing());
        mixer.set_phase(AutoMixPhase::PreCueing);
        assert!(!mixer.is_forcing_processing());

        // 50 Hz bass sine on Deck A, silence on Deck B.
        let frames = 24_000usize;
        let mut low_a = Vec::with_capacity(frames * 2);
        for n in 0..frames {
            let s = (2.0 * std::f32::consts::PI * 50.0 * n as f32 / sr as f32).sin() * 0.5;
            low_a.push(s);
            low_a.push(s);
        }
        let silence = vec![0.0f32; frames * 2];

        // At progress=0.0, Deck A passes through unchanged.
        let solo_out = mixer.mix_block(&low_a, &silence, 0.0, true);
        assert_eq!(solo_out, low_a);

        // At progress=0.75 with bass_swap=true, 120 Hz HPF strongly attenuates 50 Hz on Deck A.
        let mixed_cut = mixer.mix_block(&low_a, &silence, 0.75, true);
        assert_eq!(mixer.phase(), AutoMixPhase::Crossfading);
        assert!(mixer.is_forcing_processing());
        let (ga_cut, _) = equal_power_gains(0.75);
        let tail_peak = mixed_cut[mixed_cut.len() / 2..]
            .iter()
            .fold(0.0f32, |m, v| m.max(v.abs()));
        let uncut_peak = 0.5 * ga_cut;
        assert!(
            tail_peak < uncut_peak * 0.35,
            "expected 50 Hz attenuation: tail_peak={tail_peak}, uncut_peak={uncut_peak}"
        );

        // At progress=1.0, PostMixHandoff returns Deck B cleanly and stops forcing Processing.
        let handoff = mixer.mix_block(&low_a, &silence, 1.0, true);
        assert_eq!(handoff, silence);
        assert_eq!(mixer.phase(), AutoMixPhase::PostMixHandoff);
        assert!(!mixer.is_forcing_processing());

        mixer.reset();
        assert_eq!(mixer.phase(), AutoMixPhase::SoloBitPerfect);
    }

    #[test]
    fn wsola_v2_streams_without_clicks_and_preserves_pitch() {
        let sr = 44_100u32;
        let ch = 2u8;
        let freq = 440.0f32;
        let ratio = 128.0f32 / 122.0f32; // ~1.049 (122 -> 128 BPM)
        let mut wsola = WsolaStretcher::new(sr, ch);

        let total_out_frames = 44_100usize; // 1.0 s output
        let out_chunk_frames = 1_024usize;

        let mut in_frame = 0usize;
        let mut out_all = Vec::new();
        while out_all.len() / (ch as usize) < total_out_frames {
            let need_in = wsola.recommended_input_frames(out_chunk_frames, ratio);
            let mut in_chunk = Vec::with_capacity(need_in * 2);
            for _ in 0..need_in {
                let s = (2.0 * PI * freq * in_frame as f32 / sr as f32).sin() * 0.5;
                in_chunk.push(s);
                in_chunk.push(s);
                in_frame += 1;
            }
            let chunk = wsola.push_and_stretch(&in_chunk, out_chunk_frames, ratio);
            out_all.extend(chunk);
        }

        // Skip initial warm-up silence before first full grain emits.
        let start = out_all
            .iter()
            .position(|&s| s.abs() > 0.05)
            .expect("wsola produced audio");
        let steady_start = start + 4_000 * 2;
        let steady = &out_all[steady_start..steady_start + 30_000 * 2];

        let mut max_step = 0.0f32;
        let mut max_amp = 0.0f32;
        let mut zero_crossings = 0usize;
        for f in 1..(steady.len() / 2) {
            let prev = steady[(f - 1) * 2];
            let curr = steady[f * 2];
            assert!(curr.is_finite());
            max_amp = max_amp.max(curr.abs());
            max_step = max_step.max((curr - prev).abs());
            if prev < 0.0 && curr >= 0.0 {
                zero_crossings += 1;
            }
        }

        // Theoretical max sample step for 440 Hz @ 0.5 amp @ 44.1 kHz is ~0.0314.
        assert!(max_amp <= 0.65, "unexpected peak amp {max_amp}");
        assert!(
            max_step < 0.09,
            "detected click/discontinuity max_step={max_step}"
        );
        let dur_sec = 30_000.0 / sr as f32;
        let est_hz = zero_crossings as f32 / dur_sec;
        assert!(
            (est_hz - freq).abs() < 20.0,
            "pitch drifted: est_hz={est_hz}, expected={freq}"
        );
    }

    #[test]
    fn wsola_unity_bypass_passes_samples_unchanged() {
        let mut wsola = WsolaStretcher::new(48_000, 2);
        let input: Vec<f32> = (0..256).map(|i| (i as f32 * 0.01).sin()).collect();
        let out = wsola.push_and_stretch(&input, 128, 1.005);
        assert_eq!(out, input);
    }

    #[test]
    fn resampler_matches_44100_to_48000_ratio() {
        let mut r = DualDeckResampler::new(44_100, 48_000, 2, 2, true);
        let in_frames = 4_410usize;
        let mut src = Vec::with_capacity(in_frames * 2);
        for n in 0..in_frames {
            let s = (2.0 * PI * 1_000.0 * n as f32 / 44_100.0).sin() * 0.5;
            src.push(s);
            src.push(s);
        }
        let out = r.process(&src, 5_000);
        let out_frames = out.len() / 2;
        assert!(
            (out_frames as i64 - 4_800).abs() <= 16,
            "expected ~4800 frames, got {out_frames}"
        );
        assert!(r.consumed_src_frames() > 4_390);
    }

    #[test]
    fn mix_deck_filter_sweeps_smoothly_without_clicks() {
        let sr = 48_000u32;
        let mut filter = MixDeckFilter::new(sr, 2);
        let mut params = MixDeckFxParams::default();
        assert!(params.is_bypass());

        // Continuous rich tone: 100 Hz bass + 1 kHz mid + 6 kHz treble.
        let total_frames = 24_000usize;
        let block_frames = 256usize;
        let mut buf = Vec::with_capacity(total_frames * 2);
        for n in 0..total_frames {
            let t = n as f32 / sr as f32;
            let s = 0.2 * (2.0 * PI * 100.0 * t).sin()
                + 0.2 * (2.0 * PI * 1_000.0 * t).sin()
                + 0.1 * (2.0 * PI * 6_000.0 * t).sin();
            buf.push(s);
            buf.push(s);
        }

        // Measure baseline max sample-to-sample step before FX.
        let raw_max_step = buf
            .as_chunks::<2>()
            .0
            .windows(2)
            .map(|w| (w[1][0] - w[0][0]).abs())
            .fold(0.0f32, f32::max);

        // Sweep low shelf, mid, high shelf, HP, LP, and mutes across blocks.
        for (idx, block) in buf.chunks_exact_mut(block_frames * 2).enumerate() {
            let p = idx as f32 / (total_frames / block_frames) as f32;
            params.low_shelf_db = if p < 0.35 { -12.0 * (p / 0.35) } else { 6.0 };
            params.mid_db = if p > 0.25 && p < 0.7 { -9.0 } else { 0.0 };
            params.high_shelf_db = if p > 0.5 { 6.0 } else { -6.0 };
            params.lp_cutoff_hz = 18_000.0 - p * 17_200.0; // 18 kHz -> 800 Hz
            params.hp_cutoff_hz = 25.0 + p * 600.0; // 25 Hz -> 625 Hz
            params.mute_lows = p > 0.45 && p < 0.6;
            params.mute_mids = p > 0.6 && p < 0.75;
            params.mute_highs = p > 0.75 && p < 0.9;
            filter.process_in_place(block, params);
        }

        let mut max_step = 0.0f32;
        for w in buf.windows(4).step_by(2) {
            assert!(w[0].is_finite() && w[1].is_finite());
            max_step = max_step.max((w[2] - w[0]).abs());
        }
        assert!(
            max_step < raw_max_step * 2.5 + 0.05,
            "detected click during sweep: max_step={max_step}, raw_max_step={raw_max_step}"
        );
    }

    #[test]
    fn vocal_pocket_ducker_attenuates_center_and_preserves_side() {
        let sr = 48_000u32;
        let frames = 16_000usize;
        let freq = 1_000.0f32;

        // 1. Center mono vocal (L == R): must be strongly attenuated.
        let mut ducker_center = VocalPocketDucker::new(sr, 2);
        let mut center = Vec::with_capacity(frames * 2);
        for n in 0..frames {
            let s = (2.0 * PI * freq * n as f32 / sr as f32).sin() * 0.5;
            center.push(s);
            center.push(s);
        }
        ducker_center.process_in_place(&mut center, 1.0);
        let center_peak = center[center.len() / 2..]
            .iter()
            .fold(0.0f32, |m, &v| m.max(v.abs()));
        assert!(
            center_peak < 0.06,
            "expected strong center 1 kHz attenuation, got peak={center_peak}"
        );

        // 2. Pure stereo side (L = -R): must be preserved identically.
        let mut ducker_side = VocalPocketDucker::new(sr, 2);
        let mut side = Vec::with_capacity(frames * 2);
        for n in 0..frames {
            let s = (2.0 * PI * freq * n as f32 / sr as f32).sin() * 0.5;
            side.push(s);
            side.push(-s);
        }
        let side_ref = side.clone();
        ducker_side.process_in_place(&mut side, 1.0);
        for (a, b) in side.iter().zip(&side_ref) {
            assert!((a - b).abs() < 1e-6, "stereo side altered: {a} vs {b}");
        }

        // 3. Mono fallback attenuates directly.
        let mut ducker_mono = VocalPocketDucker::new(sr, 1);
        let mut mono: Vec<f32> = (0..frames)
            .map(|n| (2.0 * PI * freq * n as f32 / sr as f32).sin() * 0.5)
            .collect();
        ducker_mono.process_in_place(&mut mono, 1.0);
        let mono_peak = mono[mono.len() / 2..]
            .iter()
            .fold(0.0f32, |m, &v| m.max(v.abs()));
        assert!(
            mono_peak < 0.06,
            "expected strong mono 1 kHz attenuation, got peak={mono_peak}"
        );
    }

    #[test]
    fn beat_echo_tail_emits_bpm_synced_decaying_echoes_and_silences() {
        let sr = 48_000u32;
        let bpm = 120.0f32;
        // Dotted eighth at 120 BPM = 0.75 * 60 / 120 = 0.375 s = 18_000 frames.
        let expected_delay = 18_000usize;
        let mut echo = BeatEchoTail::new(sr, 2);

        let frames = 90_000usize; // ~1.875 s
        let mut buf = vec![0.0f32; frames * 2];
        // Short impulse burst so damp filter passes cleanly with visible peak.
        for i in 0..8 {
            buf[i * 2] = 0.8;
            buf[i * 2 + 1] = 0.8;
        }
        // Ramp wet in briefly first, then process burst + tail.
        let mut warmup = vec![0.0f32; 4_800 * 2];
        echo.process_in_place(&mut warmup, bpm, 0.5);
        echo.process_in_place(&mut buf, bpm, 0.5);

        let peak_in = |start: usize, end: usize| -> f32 {
            buf[start * 2..end * 2]
                .iter()
                .step_by(2)
                .fold(0.0f32, |m, &v| m.max(v.abs()))
        };
        let dry_peak = peak_in(0, 64);
        let gap_peak = peak_in(500, expected_delay - 200);
        let echo1_peak = peak_in(expected_delay - 50, expected_delay + 200);
        let echo2_peak = peak_in(expected_delay * 2 - 50, expected_delay * 2 + 200);
        let echo3_peak = peak_in(expected_delay * 3 - 50, expected_delay * 3 + 200);

        assert!(dry_peak > 0.7, "dry impulse missing: {dry_peak}");
        assert!(gap_peak < 1e-4, "unexpected energy before echo: {gap_peak}");
        assert!(echo1_peak > 0.1, "first echo missing: {echo1_peak}");
        assert!(
            echo2_peak > 0.02 && echo2_peak < echo1_peak,
            "second echo did not decay properly: e1={echo1_peak}, e2={echo2_peak}"
        );
        assert!(
            echo3_peak < echo2_peak,
            "third echo did not decay properly: e2={echo2_peak}, e3={echo3_peak}"
        );

        // Bypass settles cleanly back to exact silence / untouched audio.
        let mut drain = vec![0.0f32; sr as usize * 2];
        echo.process_in_place(&mut drain, bpm, 0.0);
        let mut bypass_test = vec![0.25f32; 512 * 2];
        let bypass_ref = bypass_test.clone();
        echo.process_in_place(&mut bypass_test, bpm, 0.0);
        assert_eq!(bypass_test, bypass_ref);
    }

    #[test]
    fn blend_with_fx_default_params_is_bit_transparent() {
        let format = pcm(48_000, 32, 2);
        let mut deck = DeckPlayback::new(format, format, false);
        let a_samples: Vec<f32> = (0..512).map(|i| (i as f32 * 0.07).sin() * 0.6).collect();
        let b_samples: Vec<f32> = (0..512).map(|i| (i as f32 * 0.11).cos() * 0.4).collect();
        let a_orig = float_bytes(&a_samples);
        let b_orig = float_bytes(&b_samples);
        let fx = MixDeckFxParams::default();
        assert!(fx.is_bypass());

        // Solo Deck A (progress = 0.0) must be bit-identical.
        let mut a_solo = a_orig.clone();
        deck.blend_with_fx(
            &mut a_solo,
            &b_orig,
            MixEnvelope {
                progress: 0.0,
                end_progress: 0.0,
                gain_a: 1.0,
                gain_b: 0.0,
                end_gain_a: 1.0,
                end_gain_b: 0.0,
                equal_power: true,
                match_gain: 1.0,
            },
            fx,
            fx,
            0.0,
            120.0,
            0.0,
        );
        assert_eq!(a_solo, a_orig);

        // Crossfade with default bypassed FX must match DeckPlayback::blend bit-for-bit.
        let env = MixEnvelope {
            progress: 0.1,
            end_progress: 0.9,
            gain_a: 1.0,
            gain_b: 0.0,
            end_gain_a: 0.0,
            end_gain_b: 1.0,
            equal_power: true,
            match_gain: 1.0,
        };
        let mut a_ref = a_orig.clone();
        let mut deck_ref = DeckPlayback::new(format, format, false);
        deck_ref.blend(&mut a_ref, &b_orig, env);

        let mut a_fx = a_orig.clone();
        deck.blend_with_fx(&mut a_fx, &b_orig, env, fx, fx, 0.0, 120.0, 0.0);
        assert_eq!(a_fx, a_ref);

        // Full Deck B (progress = 1.0) must be bit-identical and set PostMixHandoff.
        let mut a_end = a_orig;
        deck.blend_with_fx(
            &mut a_end,
            &b_orig,
            MixEnvelope {
                progress: 1.0,
                end_progress: 1.0,
                gain_a: 0.0,
                gain_b: 1.0,
                end_gain_a: 0.0,
                end_gain_b: 1.0,
                equal_power: true,
                match_gain: 1.0,
            },
            fx,
            fx,
            0.0,
            120.0,
            0.0,
        );
        assert_eq!(a_end, b_orig);
        assert_eq!(deck.phase(), AutoMixPhase::PostMixHandoff);
    }
}
