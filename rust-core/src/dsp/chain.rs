//! Unified zero-allocation stereo Rust DSP chain.
//!
//! Stage order:
//! `Dual PEQ -> Crossfeed -> ISO 226 Loudness -> Analog Texture/Tube -> Convolver (IR) -> ReplayGain -> Lookahead Limiter -> Smooth Output Gain`
//!
//! When every stage is disabled or flat, `is_active()` returns `false` and
//! `process()` is an exact bit-transparent no-op touching zero samples.

use crate::api::PeqPreset;
use crate::dsp::convolver::Convolver;
use crate::dsp::crossfeed::{CrossfeedLevel, CrossfeedProcessor};
use crate::dsp::gain::{resolve_gain_db, ReplayGainProcessor, ReplayGainSettings, SmoothGain};
use crate::dsp::limiter::{LookaheadLimiter, LookaheadLimiterSettings};
use crate::dsp::loudness::{Iso226Loudness, Iso226LoudnessSettings};
use crate::dsp::peq::{DualChannelPeqConfig, DualChannelPeqProcessor};
use crate::dsp::texture::{Settings as TextureSettings, Texture};

fn limiter_settings_eq(a: LookaheadLimiterSettings, b: LookaheadLimiterSettings) -> bool {
    a.enabled == b.enabled
        && a.ceiling_db.to_bits() == b.ceiling_db.to_bits()
        && a.lookahead_ms.to_bits() == b.lookahead_ms.to_bits()
        && a.release_ms.to_bits() == b.release_ms.to_bits()
}

/// Complete real-time stereo interleaved DSP processor.
/// Configure off the audio thread; `process()` and `drain_tail()` perform zero heap allocations.
pub struct RustDspChain {
    sample_rate: u32,
    peq: DualChannelPeqProcessor,
    crossfeed: CrossfeedProcessor,
    loudness: Iso226Loudness,
    texture_settings: TextureSettings,
    texture: Texture,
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
        let sr = sample_rate.max(8_000);
        let texture_settings = TextureSettings::default();
        let limiter_settings = LookaheadLimiterSettings::default();
        Self {
            sample_rate: sr,
            peq: DualChannelPeqProcessor::flat(),
            crossfeed: CrossfeedProcessor::new(sr, CrossfeedLevel::Off),
            loudness: Iso226Loudness::new(sr, 2, Iso226LoudnessSettings::default()),
            texture_settings,
            texture: Texture::new(texture_settings, sr),
            convolver: Convolver::empty(),
            replay_gain: ReplayGainProcessor::new(sr, 2),
            limiter_settings,
            limiter: LookaheadLimiter::new(sr, 2, limiter_settings),
            output_gain: SmoothGain::new(sr, 2),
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
        self.sample_rate = sr;
        self.peq.configure(peq, sr);
        self.crossfeed = CrossfeedProcessor::new(sr, crossfeed);
        self.loudness = Iso226Loudness::new(sr, 2, loudness);
        self.texture_settings = texture;
        self.texture = Texture::new(texture, sr);
        self.replay_gain = ReplayGainProcessor::new(sr, 2);
        self.limiter_settings = limiter;
        self.limiter = LookaheadLimiter::new(sr, 2, limiter);
        let prev_target = self.output_gain.target_gain();
        self.output_gain = SmoothGain::new(sr, 2);
        self.output_gain.set_gain_linear_immediate(prev_target);
        self.tail_drained_frames = 0;
    }

    pub fn set_peq(&mut self, config: &DualChannelPeqConfig) {
        self.peq.configure(config, self.sample_rate);
    }

    pub fn set_peq_preset(&mut self, preset: &PeqPreset) {
        self.peq.configure(
            &DualChannelPeqConfig::from_mono(preset.clone()),
            self.sample_rate,
        );
    }

    pub fn set_crossfeed(&mut self, level: CrossfeedLevel) {
        self.crossfeed.set_level(level);
    }

    pub fn set_loudness(&mut self, settings: Iso226LoudnessSettings) {
        self.loudness.set_settings(settings);
    }

    pub fn set_texture(&mut self, settings: TextureSettings) {
        if self.texture_settings != settings {
            self.texture_settings = settings;
            self.texture = Texture::new(settings, self.sample_rate);
        }
    }

    pub fn set_convolver(&mut self, convolver: Convolver) {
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
            self.limiter = LookaheadLimiter::new(self.sample_rate, 2, settings);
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
            || self.crossfeed.is_active()
            || self.loudness.is_active()
            || self.texture_settings.enabled()
            || self.convolver.is_active()
            || self.replay_gain.is_active()
            || self.limiter.is_active()
            || self.output_gain.is_active()
    }

    /// Total algorithmic latency in stereo frames.
    #[inline]
    pub fn latency_frames(&self) -> usize {
        self.convolver.delay_frames() + self.limiter.latency_frames()
    }

    /// Total silent stereo frames to feed at EOF to drain convolver and limiter tails.
    #[inline]
    pub fn tail_frames(&self) -> usize {
        self.convolver.tail_frames() + self.limiter.latency_frames()
    }

    /// Clears all delay lines, filter states, and tail drain cursor (call on seek or track change).
    pub fn reset(&mut self) {
        self.peq.reset();
        self.crossfeed.reset();
        self.loudness.reset();
        self.texture = Texture::new(self.texture_settings, self.sample_rate);
        self.convolver.reset();
        self.replay_gain.reset();
        self.limiter.reset();
        self.output_gain.reset();
        self.tail_drained_frames = 0;
    }

    /// Processes stereo interleaved `f32` samples in place with zero heap allocations.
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
        let max_frames = out.len() / 2;
        if max_frames == 0 {
            return 0;
        }
        let to_drain = max_frames.min(total - self.tail_drained_frames);
        let sample_count = to_drain * 2;
        out[..sample_count].fill(0.0);
        self.process_stages(&mut out[..sample_count]);
        self.tail_drained_frames += to_drain;
        sample_count
    }

    #[inline]
    fn process_stages(&mut self, samples: &mut [f32]) {
        if self.peq.is_active() {
            self.peq.process_interleaved(samples);
        }
        if self.crossfeed.is_active() {
            self.crossfeed.process_interleaved(samples);
        }
        if self.loudness.is_active() {
            self.loudness.process(samples);
        }
        if self.texture_settings.enabled() {
            self.texture.process(samples);
        }
        if self.convolver.is_active() {
            self.convolver.process_interleaved(samples);
        }
        if self.replay_gain.is_active() {
            self.replay_gain.process_in_place(samples);
        }
        if self.limiter.is_active() {
            self.limiter.process(samples);
        }
        if self.output_gain.is_active() {
            self.output_gain.process(samples);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::{FilterKind, PeqBand};
    use crate::dsp::convolver::ImpulseWave;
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
