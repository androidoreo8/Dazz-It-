//! Unified mono/stereo Rust DSP chain.
//!
//! Stage order:
//! `Dual PEQ -> Convolver -> Texture -> Tube -> R-2R -> ReplayGain -> Dazzmosphere or Crossfeed
//! -> Compressor -> Soft limiter -> ISO 226 -> Dazzhhh -> Lookahead limiter -> Balance -> Output gain`
//!
//! When every stage is disabled or flat, `is_active()` returns `false` and
//! `process()` is an exact bit-transparent no-op touching zero samples.

use crate::api::PeqPreset;
use crate::dsp::convolver::{Convolver, ImpulseWave};
use crate::dsp::crossfeed::{CrossfeedLevel, CrossfeedProcessor};
use crate::dsp::dazzhhh::{Compensator, Link};
use crate::dsp::dazzmosphere::{Room, Settings as RoomSettings};
use crate::dsp::gain::{resolve_gain_db, ReplayGainProcessor, ReplayGainSettings, SmoothGain};
use crate::dsp::limiter::{LookaheadLimiter, LookaheadLimiterSettings};
use crate::dsp::loudness::{Iso226Loudness, Iso226LoudnessSettings};
use crate::dsp::peq::{DualChannelPeqConfig, DualChannelPeqProcessor};
use crate::dsp::r2r_dac::{R2rDacProcessor, R2rDacSettings};
use crate::dsp::texture::{Settings as TextureSettings, Texture};
use crate::dsp::tube_amp::{TubeAmpProcessor, TubeAmpSettings};

fn limiter_settings_eq(a: LookaheadLimiterSettings, b: LookaheadLimiterSettings) -> bool {
    a.enabled == b.enabled
        && a.ceiling_db.to_bits() == b.ceiling_db.to_bits()
        && a.lookahead_ms.to_bits() == b.lookahead_ms.to_bits()
        && a.release_ms.to_bits() == b.release_ms.to_bits()
}

#[derive(Clone, Copy, Default, PartialEq)]
pub struct DynamicsSettings {
    mode: u8,
    soft_limiter: bool,
    balance: f32,
}

impl DynamicsSettings {
    pub fn new(mode: u8, soft_limiter: bool, balance: f32) -> Self {
        Self {
            mode: if mode <= 2 { mode } else { 0 },
            soft_limiter,
            balance: if balance.abs() > 0.005 {
                balance.clamp(-1.0, 1.0)
            } else {
                0.0
            },
        }
    }

    pub fn is_active(self) -> bool {
        self.mode != 0 || self.soft_limiter || self.balance != 0.0
    }

    fn apply_balance(self, samples: &mut [f32]) {
        if self.balance != 0.0 {
            let left = 1.0 - self.balance.max(0.0);
            let right = 1.0 + self.balance.min(0.0);
            for frame in samples.as_chunks_mut::<2>().0 {
                frame[0] *= left;
                frame[1] *= right;
            }
        }
    }
}

/// One envelope for both channels keeps the stereo image stable.
struct Compressor {
    threshold: f32,
    exponent: f32,
    attack: f32,
    release: f32,
    makeup: f32,
}

impl Compressor {
    fn new(mode: u8, rate: u32) -> Option<Self> {
        let (threshold, ratio, attack, release, makeup) = match mode {
            1 => (-14.0, 2.5, 12.0, 180.0, 1.5), // Light
            2 => (-22.0, 4.0, 6.0, 260.0, 3.0),  // Night
            _ => return None,
        };
        let coeff = |ms: f64| (-1.0 / (ms * 0.001 * f64::from(rate))).exp() as f32;
        Some(Self {
            threshold: 10.0_f64.powf(threshold / 20.0) as f32,
            exponent: 1.0 - 1.0 / ratio,
            attack: coeff(attack),
            release: coeff(release),
            makeup: 10.0_f64.powf(makeup / 20.0) as f32,
        })
    }

    fn process(&self, samples: &mut [f32], channels: usize, envelope: &mut f32) {
        for frame in samples.chunks_exact_mut(channels) {
            let mut peak = 0.0_f32;
            for x in &mut *frame {
                if !x.is_finite() {
                    *x = 0.0;
                }
                peak = peak.max(x.abs());
            }
            let coeff = if peak > *envelope {
                self.attack
            } else {
                self.release
            };
            *envelope = coeff * *envelope + (1.0 - coeff) * peak;
            let gain = if *envelope > self.threshold {
                (self.threshold / *envelope).powf(self.exponent)
            } else {
                1.0
            } * self.makeup;
            for x in frame {
                *x *= gain;
            }
        }
    }
}

fn soft_limit(samples: &mut [f32]) {
    for x in samples {
        if x.abs() > 0.92 {
            *x = (0.92 + 0.08 * ((x.abs() - 0.92) / 0.08).tanh()).copysign(*x);
        }
    }
}

/// Complete real-time interleaved DSP processor.
/// Configure off the audio thread; `process()` and `drain_tail()` perform zero heap allocations.
pub struct RustDspChain {
    sample_rate: u32,
    channels: usize,
    peq_config: DualChannelPeqConfig,
    peq: DualChannelPeqProcessor,
    crossfeed: CrossfeedProcessor,
    room: Room,
    noise: Option<Box<Compensator>>,
    loudness_settings: Iso226LoudnessSettings,
    loudness: Iso226Loudness,
    texture_settings: TextureSettings,
    texture: Texture,
    tube: TubeAmpProcessor,
    dac: R2rDacProcessor,
    dynamics: DynamicsSettings,
    compressor: Option<Compressor>,
    envelope: f32,
    impulse_revision: Option<u64>,
    convolver: Convolver,
    replay_gain: ReplayGainProcessor,
    limiter_settings: LookaheadLimiterSettings,
    limiter: LookaheadLimiter,
    output_gain: SmoothGain,
    tail_drained_frames: usize,
}

impl RustDspChain {
    /// Creates a new all-bypassed stereo DSP chain for `sample_rate`.
    pub fn new(sample_rate: u32) -> Self {
        Self::with_channels(sample_rate, 2)
    }

    pub fn with_channels(sample_rate: u32, channels: usize) -> Self {
        assert!(matches!(channels, 1 | 2));
        let sr = sample_rate.max(8_000);
        let texture_settings = TextureSettings::default();
        let limiter_settings = LookaheadLimiterSettings::default();
        Self {
            sample_rate: sr,
            channels,
            peq_config: DualChannelPeqConfig::default(),
            peq: DualChannelPeqProcessor::flat(),
            crossfeed: CrossfeedProcessor::new(sr, CrossfeedLevel::Off),
            room: Room::new(sr),
            noise: None,
            loudness_settings: Iso226LoudnessSettings::default(),
            loudness: Iso226Loudness::new(sr, channels, Iso226LoudnessSettings::default()),
            texture_settings,
            texture: Texture::new(texture_settings, sr),
            tube: TubeAmpProcessor::new(TubeAmpSettings::default(), sr),
            dac: R2rDacProcessor::new(R2rDacSettings::default(), sr),
            dynamics: DynamicsSettings::default(),
            compressor: None,
            envelope: 0.0,
            impulse_revision: None,
            convolver: Convolver::empty(),
            replay_gain: ReplayGainProcessor::new(sr, channels),
            limiter_settings,
            limiter: LookaheadLimiter::new(sr, channels, limiter_settings),
            output_gain: SmoothGain::new(sr, channels),
            tail_drained_frames: 0,
        }
    }

    #[inline]
    pub fn sample_rate(&self) -> u32 {
        self.sample_rate
    }

    /// Re-initializes rate-dependent stages for a new stream sample rate (off the hot path).
    /// Note: any loaded `Convolver` should be re-created for the new rate and passed via `set_convolver`.
    pub fn configure_sample_rate(
        &mut self,
        sample_rate: u32,
        peq: &DualChannelPeqConfig,
        crossfeed: CrossfeedLevel,
        loudness: Iso226LoudnessSettings,
        texture: TextureSettings,
        limiter: LookaheadLimiterSettings,
    ) {
        let sr = sample_rate.max(8_000);
        if sr != self.sample_rate {
            self.set_convolver(Convolver::empty());
        } else {
            self.convolver.reset();
        }
        self.sample_rate = sr;
        self.tube = TubeAmpProcessor::new(self.tube.settings, sr);
        self.dac = R2rDacProcessor::new(self.dac.settings, sr);
        self.compressor = Compressor::new(self.dynamics.mode, sr);
        self.envelope = 0.0;
        self.peq_config.clone_from(peq);
        self.peq.configure(peq, sr);
        self.crossfeed = CrossfeedProcessor::new(sr, crossfeed);
        self.room = Room::new(sr);
        self.noise = None;
        self.loudness_settings = loudness;
        self.loudness = Iso226Loudness::new(sr, self.channels, loudness);
        self.texture_settings = texture;
        self.texture = Texture::new(texture, sr);
        self.replay_gain = ReplayGainProcessor::new(sr, self.channels);
        self.limiter_settings = limiter;
        self.limiter = LookaheadLimiter::new(sr, self.channels, limiter);
        let prev_target = self.output_gain.target_gain();
        self.output_gain = SmoothGain::new(sr, self.channels);
        self.output_gain.set_gain_linear_immediate(prev_target);
        self.tail_drained_frames = 0;
    }

    pub fn set_peq(&mut self, config: &DualChannelPeqConfig) {
        if self.peq_config != *config {
            self.peq_config.clone_from(config);
            self.peq.configure(config, self.sample_rate);
        }
    }

    pub fn set_peq_preset(&mut self, preset: &PeqPreset) {
        self.set_peq(&DualChannelPeqConfig::from_mono(preset.clone()));
    }

    pub fn reset_dazzmosphere(&mut self) {
        self.room.reset();
    }

    pub fn set_dazzhhh(&mut self, link: Option<std::sync::Arc<Link>>) {
        if let (Some(stage), Some(next)) = (&self.noise, &link) {
            if std::sync::Arc::ptr_eq(&stage.link, next) {
                return;
            }
        }
        self.noise = link.map(|link| Box::new(Compensator::new(self.sample_rate, link)));
    }

    pub fn set_dazzmosphere(&mut self, settings: RoomSettings) {
        if self.room.active() != settings.enabled {
            self.crossfeed.reset();
            self.tail_drained_frames = 0;
        }
        self.room.configure(settings);
    }

    pub fn set_crossfeed(&mut self, level: CrossfeedLevel) {
        self.crossfeed.set_level(level);
    }

    pub fn set_loudness(&mut self, settings: Iso226LoudnessSettings) {
        if self.loudness_settings != settings {
            self.loudness_settings = settings;
            self.loudness.set_settings(settings);
        }
    }

    pub fn set_texture(&mut self, settings: TextureSettings) {
        if self.texture_settings != settings {
            self.texture_settings = settings;
            self.texture = Texture::new(settings, self.sample_rate);
        }
    }

    pub fn set_tube_amp(&mut self, settings: TubeAmpSettings) {
        if settings != self.tube.settings {
            self.tube = TubeAmpProcessor::new(settings, self.sample_rate);
        }
    }

    pub fn set_r2r_dac(&mut self, settings: R2rDacSettings) {
        if settings != self.dac.settings {
            self.dac = R2rDacProcessor::new(settings, self.sample_rate);
        }
    }

    pub fn set_dynamics(&mut self, settings: DynamicsSettings) {
        let mut settings = settings;
        if self.channels == 1 {
            settings.balance = 0.0;
        }
        if settings.mode != self.dynamics.mode {
            self.compressor = Compressor::new(settings.mode, self.sample_rate);
        }
        self.dynamics = settings;
    }

    /// Called from playback configuration only. Preserve the FFT history on unrelated updates.
    pub(crate) fn set_impulse(&mut self, revision: u64, wave: Option<&ImpulseWave>) {
        if self.channels == 2 && self.impulse_revision != Some(revision) {
            let convolver = wave.map_or_else(Convolver::empty, |wave| {
                Convolver::from_wave(wave, self.sample_rate)
            });
            self.set_convolver(convolver);
            self.impulse_revision = Some(revision);
        }
    }

    pub fn set_convolver(&mut self, convolver: Convolver) {
        if self.channels == 1 {
            return;
        }
        self.impulse_revision = None;
        self.convolver = convolver;
        self.tail_drained_frames = 0;
    }

    pub fn set_convolver_enabled(&mut self, enabled: bool) {
        self.convolver.set_enabled(enabled);
        self.tail_drained_frames = 0;
    }

    pub fn set_replay_gain(&mut self, enabled: bool, gain_db: f32, glide: bool) {
        self.replay_gain.configure(enabled, gain_db, glide);
    }

    #[allow(clippy::too_many_arguments)]
    pub fn set_replay_gain_from_settings(
        &mut self,
        settings: ReplayGainSettings,
        track_gain_db: Option<f32>,
        track_peak: Option<f32>,
        album_gain_db: Option<f32>,
        album_peak: Option<f32>,
        is_shuffled: bool,
        glide: bool,
    ) {
        let gain_db = resolve_gain_db(
            settings,
            track_gain_db,
            track_peak,
            album_gain_db,
            album_peak,
            is_shuffled,
        );
        self.replay_gain
            .configure(settings.is_active(), gain_db, glide);
    }

    pub fn set_limiter(&mut self, settings: LookaheadLimiterSettings) {
        if !limiter_settings_eq(self.limiter_settings, settings) {
            self.limiter_settings = settings;
            self.limiter = LookaheadLimiter::new(self.sample_rate, self.channels, settings);
            self.tail_drained_frames = 0;
        }
    }

    pub fn set_output_gain_linear(&mut self, gain: f32) {
        self.output_gain.set_gain_linear(gain);
    }

    pub fn set_output_gain_linear_immediate(&mut self, gain: f32) {
        self.output_gain.set_gain_linear_immediate(gain);
    }

    pub fn set_output_gain_db(&mut self, db: f32) {
        self.output_gain.set_gain_db(db);
    }

    #[inline]
    pub fn limiter_gain_reduction_db(&self) -> f32 {
        self.limiter.gain_reduction_db()
    }

    /// True if any stage would modify incoming audio samples.
    #[inline]
    pub fn is_active(&self) -> bool {
        self.peq.is_active()
            || self.room.active()
            || self.noise.is_some()
            || (self.channels == 2 && self.crossfeed.is_active())
            || self.loudness.is_active()
            || (self.channels == 2 && self.texture_settings.enabled())
            || self.tube.settings.is_active()
            || self.dac.settings.is_active()
            || self.dynamics.is_active()
            || (self.channels == 2 && self.convolver.is_active())
            || self.replay_gain.is_active()
            || self.limiter.is_active()
            || self.output_gain.is_active()
    }

    /// Total algorithmic latency in frames.
    #[inline]
    pub fn latency_frames(&self) -> usize {
        self.convolver.delay_frames() + self.limiter.latency_frames()
    }

    /// Total silent frames to feed at EOF to drain convolver and limiter tails.
    #[inline]
    pub fn tail_frames(&self) -> usize {
        self.convolver.tail_frames() + self.room.tail_frames() + self.limiter.latency_frames()
    }

    /// Clears all delay lines, filter states, and tail drain cursor (call on seek or track change).
    pub fn reset(&mut self) {
        self.peq.reset();
        self.crossfeed.reset();
        self.room.reset();
        if let Some(stage) = &mut self.noise {
            stage.reset();
        }
        self.loudness.reset();
        self.texture = Texture::new(self.texture_settings, self.sample_rate);
        self.tube = TubeAmpProcessor::new(self.tube.settings, self.sample_rate);
        self.dac = R2rDacProcessor::new(self.dac.settings, self.sample_rate);
        self.envelope = 0.0;
        self.convolver.reset();
        self.replay_gain.reset();
        self.limiter.reset();
        self.output_gain.reset();
        self.tail_drained_frames = 0;
    }

    /// Processes interleaved `f32` samples in place with zero heap allocations.
    /// Exact bit-transparent no-op when `!is_active()`.
    pub fn process(&mut self, samples: &mut [f32]) {
        if !self.is_active() || samples.is_empty() {
            return;
        }
        self.tail_drained_frames = 0;
        self.process_stages(samples);
    }

    /// Flushes convolver and limiter tails at EOF by feeding silence into `out`.
    /// Returns the number of interleaved `f32` samples written (`0` when completely drained).
    pub fn drain_tail(&mut self, out: &mut [f32]) -> usize {
        if !self.is_active() {
            return 0;
        }
        let total = self.tail_frames();
        if self.tail_drained_frames >= total {
            return 0;
        }
        let max_frames = out.len() / self.channels;
        if max_frames == 0 {
            return 0;
        }
        let to_drain = max_frames.min(total - self.tail_drained_frames);
        let sample_count = to_drain * self.channels;
        out[..sample_count].fill(0.0);
        self.process_stages(&mut out[..sample_count]);
        self.tail_drained_frames += to_drain;
        sample_count
    }

    #[inline]
    fn process_stages(&mut self, samples: &mut [f32]) {
        // A bad sample must never poison an IIR or a linked envelope. This
        // pass is deliberately behind the all-off, bit-transparent return.
        let usable = samples.len() / self.channels * self.channels;
        let samples = &mut samples[..usable];
        for x in &mut *samples {
            if !x.is_finite() || x.is_subnormal() {
                *x = 0.0;
            }
        }
        if self.peq.is_active() {
            self.peq.process_channels(samples, self.channels);
        }
        if self.channels == 2 && self.convolver.is_active() {
            self.convolver.process_interleaved(samples);
        }
        if self.channels == 2 && self.texture_settings.enabled() {
            self.texture.process(samples);
        }
        self.tube.process_channels(samples, self.channels);
        self.dac.process_channels(samples, self.channels);
        if self.replay_gain.is_active() {
            if self.limiter.is_active() {
                self.replay_gain.process_in_place(samples);
            } else {
                self.replay_gain.process_clamped(samples);
            }
        }
        if self.room.active() {
            self.room.process(samples, self.channels);
        } else if self.channels == 2 && self.crossfeed.is_active() {
            self.crossfeed.process_interleaved(samples);
        }
        if let Some(compressor) = &self.compressor {
            compressor.process(samples, self.channels, &mut self.envelope);
        }
        if self.dynamics.soft_limiter && (!self.room.active() || self.limiter.is_active()) {
            soft_limit(samples);
        }
        if self.loudness.is_active() {
            self.loudness.process(samples);
        }
        if let Some(stage) = &mut self.noise {
            stage.process(samples, self.channels);
        }
        if self.limiter.is_active() {
            self.limiter.process(samples);
        } else if self.room.active() || self.noise.is_some() {
            // Keep the existing zero-latency safety knee when lookahead is off.
            soft_limit(samples);
        }
        if self.channels == 2 {
            self.dynamics.apply_balance(samples);
        }
        if self.output_gain.is_active() {
            self.output_gain.process(samples);
        }
    }
}

#[cfg(test)]
mod kotlin_reference;

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::{FilterKind, PeqBand};
    use std::f64::consts::TAU;

    fn flat_preset() -> PeqPreset {
        PeqPreset {
            name: "Flat".into(),
            preamp_db: 0.0,
            bands: vec![PeqBand {
                enabled: true,
                kind: FilterKind::Peaking,
                freq_hz: 1_000.0,
                gain_db: 0.0,
                q: 1.0,
            }],
        }
    }

    #[test]
    fn default_chain_is_bit_transparent() {
        let mut chain = RustDspChain::new(48_000);
        assert!(!chain.is_active());
        assert_eq!(chain.latency_frames(), 0);
        assert_eq!(chain.tail_frames(), 0);
        let mut samples = [-0.0f32, 1.5, -2.0, f32::from_bits(0x7fc0_0001)];
        let bits = samples.map(f32::to_bits);
        chain.process(&mut samples);
        assert_eq!(samples.map(f32::to_bits), bits);

        let mut tail = [1.0f32; 16];
        assert_eq!(chain.drain_tail(&mut tail), 0);
    }

    #[test]
    fn every_stage_toggles_is_active_accurately() {
        let mut chain = RustDspChain::new(48_000);

        // Flat PEQ + 0 dB trims stays inactive
        chain.set_peq(&DualChannelPeqConfig::from_dual(
            flat_preset(),
            flat_preset(),
            0.0,
            0.0,
        ));
        assert!(!chain.is_active());

        // Right trim activates chain
        chain.set_peq(&DualChannelPeqConfig::from_dual(
            flat_preset(),
            flat_preset(),
            0.0,
            1.5,
        ));
        assert!(chain.is_active());
        chain.set_peq(&DualChannelPeqConfig::default());
        assert!(!chain.is_active());

        // Crossfeed
        chain.set_crossfeed(CrossfeedLevel::Light);
        assert!(chain.is_active());
        chain.set_crossfeed(CrossfeedLevel::Off);
        assert!(!chain.is_active());

        // ISO 226 loudness: enabled at 0 dB attenuation is inactive
        chain.set_loudness(Iso226LoudnessSettings {
            enabled: true,
            attenuation_db: 0.0,
            ..Default::default()
        });
        assert!(!chain.is_active());
        chain.set_loudness(Iso226LoudnessSettings {
            enabled: true,
            attenuation_db: -12.0,
            ..Default::default()
        });
        assert!(chain.is_active());
        chain.set_loudness(Iso226LoudnessSettings::default());
        assert!(!chain.is_active());

        // Analog texture
        chain.set_texture(TextureSettings {
            vinyl: false,
            tone: 25,
            grain: 0,
        });
        assert!(chain.is_active());
        chain.set_texture(TextureSettings::default());
        assert!(!chain.is_active());

        // Convolver
        let wave = ImpulseWave::from_channels(48_000, vec![vec![1.0]]).unwrap();
        chain.set_convolver(Convolver::from_impulse_with_block(&wave, 48_000, 16));
        assert!(chain.is_active());
        chain.set_convolver_enabled(false);
        assert!(!chain.is_active());

        // ReplayGain: enabled at 0 dB is inactive
        chain.set_replay_gain(true, 0.0, false);
        assert!(!chain.is_active());
        chain.set_replay_gain(true, -3.0, false);
        assert!(chain.is_active());
        chain.set_replay_gain(false, 0.0, false);
        assert!(!chain.is_active());

        // Limiter
        chain.set_limiter(LookaheadLimiterSettings {
            enabled: true,
            ..Default::default()
        });
        assert!(chain.is_active());
        chain.set_limiter(LookaheadLimiterSettings::default());
        assert!(!chain.is_active());

        // Output gain
        chain.set_output_gain_linear_immediate(0.5);
        assert!(chain.is_active());
        chain.set_output_gain_linear_immediate(1.0);
        assert!(!chain.is_active());
    }

    #[test]
    fn dynamics_match_kotlin_attack_makeup_and_release() {
        // PcmEffects.kt reference at 48 kHz, including the first sample of a new stream.
        for (mode, expected) in [
            (0, [0.8, 0.8, 0.8, -0.2, 0.01]),
            (
                1,
                [0.9508018, 0.7643809, 0.42051703, -0.10512926, 0.0054442417],
            ),
            (
                2,
                [1.13003, 0.29733658, 0.20000516, -0.05000129, 0.0025771898],
            ),
        ] {
            let mut chain = RustDspChain::new(48_000);
            chain.set_dynamics(DynamicsSettings::new(mode, false, 0.0));
            let mut x = [0.8, -0.2].repeat(2048);
            chain.process(&mut x[..512]);
            chain.process(&mut x[512..]);
            let mut quiet = [0.01; 1024];
            chain.process(&mut quiet);
            let actual = [x[0], x[510], x[4094], x[4095], quiet[1023]];
            for (a, b) in actual.into_iter().zip(expected) {
                assert!((a - b).abs() < 1e-6, "mode={mode} actual={a} expected={b}");
            }
            chain.reset();
            let mut first = [0.8, -0.2];
            chain.process(&mut first);
            assert_eq!(first[0], x[0]);
        }
    }

    #[test]
    fn dynamics_soft_knee_precedes_clamped_balance() {
        let mut chain = RustDspChain::new(48_000);
        chain.set_dynamics(DynamicsSettings::new(255, true, 0.5));
        let mut x = [0.92, -0.92, 1.0, -1.0];
        chain.process(&mut x);
        assert_eq!(&x[..2], &[0.46, -0.92]);
        let peak = 0.92 + 0.08 * 1.0_f32.tanh();
        assert!((x[2] - peak * 0.5).abs() < 1e-6);
        assert!((x[3] + peak).abs() < 1e-6);
        for (balance, expected) in [(-2.0, [0.5, 0.0]), (2.0, [0.0, 0.5])] {
            chain.set_dynamics(DynamicsSettings::new(0, false, balance));
            let mut frame = [0.5, 0.5];
            chain.process(&mut frame);
            assert_eq!(frame, expected);
        }
    }

    #[test]
    fn analog_and_dynamics_flat_controls_bypass_and_rate_change_resets_history() {
        let mut chain = RustDspChain::new(48_000);
        chain.set_tube_amp(TubeAmpSettings::new(true, 0, 1.0, 0.8, 0.7, 0.005));
        chain.set_r2r_dac(R2rDacSettings::new(true, 1, 0.5, 0.2, 0.3, -1.0));
        chain.set_dynamics(DynamicsSettings::new(55, false, -0.005));
        assert!(!chain.is_active());
        let mut untouched = [f32::NAN, -0.0, 1.5, -1.5];
        let bits = untouched.map(f32::to_bits);
        chain.process(&mut untouched);
        assert_eq!(untouched.map(f32::to_bits), bits);

        let enable = |c: &mut RustDspChain| {
            c.set_tube_amp(TubeAmpSettings::new(true, 2, 0.5, 0.4, 0.3, 0.7));
            c.set_r2r_dac(R2rDacSettings::new(true, 0, 0.5, 0.2, 0.3, 0.6));
            c.set_dynamics(DynamicsSettings::new(2, true, 0.1));
        };
        enable(&mut chain);
        let signal = [0.6, -0.4].repeat(1024);
        let mut first = signal.clone();
        chain.process(&mut first);
        assert_ne!(first, signal);
        chain.reset();
        let mut reset = signal.clone();
        chain.process(&mut reset);
        assert_eq!(first, reset);
        chain.configure_sample_rate(
            96_000,
            &DualChannelPeqConfig::default(),
            CrossfeedLevel::Off,
            Iso226LoudnessSettings::default(),
            TextureSettings::default(),
            LookaheadLimiterSettings::default(),
        );
        let mut fresh = RustDspChain::new(96_000);
        enable(&mut fresh);
        let mut expected = signal.clone();
        fresh.process(&mut expected);
        let mut actual = signal;
        chain.process(&mut actual);
        assert_ne!(actual, first);
        assert_eq!(actual, expected);
    }

    #[test]
    fn full_chain_limits_peaks_with_zero_nan_or_inf() {
        let mut chain = RustDspChain::new(48_000);
        let boost = PeqPreset {
            name: "Boost".into(),
            preamp_db: 6.0,
            bands: vec![PeqBand {
                enabled: true,
                kind: FilterKind::Peaking,
                freq_hz: 1_000.0,
                gain_db: 6.0,
                q: 1.0,
            }],
        };
        chain.set_peq(&DualChannelPeqConfig::from_dual(
            boost,
            flat_preset(),
            3.0,
            -2.0,
        ));
        chain.set_crossfeed(CrossfeedLevel::Medium);
        chain.set_loudness(Iso226LoudnessSettings {
            enabled: true,
            reference_db: 80.0,
            attenuation_db: -18.0,
            strength: 1.0,
        });
        chain.set_texture(TextureSettings {
            vinyl: false,
            tone: 40,
            grain: 15,
        });
        let wave = ImpulseWave::from_channels(48_000, vec![vec![1.0, 0.2, 0.05]]).unwrap();
        chain.set_convolver(Convolver::from_impulse_with_block(&wave, 48_000, 32));
        chain.set_replay_gain(true, 9.0, false);
        let ceiling_db = -0.5f32;
        chain.set_limiter(LookaheadLimiterSettings {
            enabled: true,
            ceiling_db,
            lookahead_ms: 3.0,
            release_ms: 60.0,
        });
        chain.set_output_gain_linear_immediate(1.0);

        let mut samples: Vec<f32> = (0..4_096)
            .flat_map(|i| {
                let s = (TAU * 1_000.0 * i as f64 / 48_000.0).sin() as f32 * 0.9;
                [s, -s * 0.8]
            })
            .collect();
        samples[20] = f32::NAN;
        samples[21] = f32::INFINITY;
        chain.process(&mut samples);

        let ceiling = 10.0f32.powf(ceiling_db / 20.0) + 1e-6;
        assert!(samples.iter().all(|s| s.is_finite()));
        assert!(samples.iter().all(|s| s.abs() <= ceiling));
        assert!(chain.limiter_gain_reduction_db() > 1.0);

        // Drain tail in chunks until empty
        let expected_tail_samples = chain.tail_frames() * 2;
        assert!(expected_tail_samples > 0);
        let mut drained = 0usize;
        let mut tail_buf = [0.0f32; 128];
        loop {
            let n = chain.drain_tail(&mut tail_buf);
            if n == 0 {
                break;
            }
            assert!(tail_buf[..n]
                .iter()
                .all(|s| s.is_finite() && s.abs() <= ceiling));
            drained += n;
        }
        assert_eq!(drained, expected_tail_samples);
    }

    #[test]
    fn output_gain_applies_after_limiter_and_drain_flushes_impulse() {
        let mut chain = RustDspChain::new(48_000);
        let wave = ImpulseWave::from_channels(48_000, vec![vec![1.0]]).unwrap();
        chain.set_convolver(Convolver::from_impulse_with_block(&wave, 48_000, 32));
        chain.set_replay_gain(true, 12.0, false);
        chain.set_limiter(LookaheadLimiterSettings {
            enabled: true,
            ceiling_db: -1.0,
            lookahead_ms: 1.0,
            release_ms: 20.0,
        });
        chain.set_output_gain_linear_immediate(0.5);

        let mut samples = vec![0.0f32; 2 * 16];
        samples[0] = 0.9; // impulse held inside convolver delay until drain_tail!
        chain.process(&mut samples);

        let mut tail = vec![0.0f32; chain.tail_frames() * 2];
        let n = chain.drain_tail(&mut tail);
        assert_eq!(n, tail.len());
        let peak = tail.iter().fold(0.0f32, |m, &s| m.max(s.abs()));
        let expected_peak = 10.0f32.powf(-1.0 / 20.0) * 0.5;
        assert!(
            peak > 0.2 && peak <= expected_peak + 1e-5,
            "peak={peak} expected<={expected_peak}"
        );
        assert_eq!(chain.drain_tail(&mut tail), 0);

        chain.reset();
        let mut after_reset = vec![0.0f32; 2 * 128];
        chain.process(&mut after_reset);
        assert!(after_reset.iter().all(|&s| s == 0.0));
    }
}
