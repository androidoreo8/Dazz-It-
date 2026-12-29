//! ReplayGain normalization and smooth zipper-free sample-ramped gain glide.
//! Clean-room math matching `ReplayGainEngine.kt`.

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum ReplayGainMode {
    #[default]
    Off,
    Track,
    Album,
    Auto,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ReplayGainSettings {
    pub mode: ReplayGainMode,
    pub preamp_db: f32,
    pub fallback_gain_db: f32,
    pub prevent_clipping: bool,
}

impl Default for ReplayGainSettings {
    fn default() -> Self {
        Self {
            mode: ReplayGainMode::Off,
            preamp_db: 0.0,
            fallback_gain_db: 0.0,
            prevent_clipping: true,
        }
    }
}

impl ReplayGainSettings {
    #[inline]
    pub fn is_active(&self) -> bool {
        self.mode != ReplayGainMode::Off
    }

    pub fn clamped(self) -> Self {
        let finite = |v: f32| if v.is_finite() { v } else { 0.0 };
        Self {
            mode: self.mode,
            preamp_db: finite(self.preamp_db).clamp(-12.0, 12.0),
            fallback_gain_db: finite(self.fallback_gain_db).clamp(-12.0, 12.0),
            prevent_clipping: self.prevent_clipping,
        }
    }
}

#[inline]
pub fn db_to_linear(db: f32) -> f32 {
    if db.is_finite() {
        10.0f32.powf(db / 20.0)
    } else {
        1.0
    }
}

/// Resolves effective ReplayGain dB from settings, optional track/album tags, and clip protection.
pub fn resolve_gain_db(
    settings: ReplayGainSettings,
    track_gain_db: Option<f32>,
    track_peak: Option<f32>,
    album_gain_db: Option<f32>,
    album_peak: Option<f32>,
    is_shuffled: bool,
) -> f32 {
    let safe = settings.clamped();
    if !safe.is_active() {
        return 0.0;
    }
    let prefer_album = match safe.mode {
        ReplayGainMode::Album => true,
        ReplayGainMode::Auto => !is_shuffled,
        ReplayGainMode::Track | ReplayGainMode::Off => false,
    };
    let finite_opt = |v: Option<f32>| v.filter(|x| x.is_finite());
    let base_gain = if prefer_album {
        finite_opt(album_gain_db)
            .or_else(|| finite_opt(track_gain_db))
            .unwrap_or(safe.fallback_gain_db)
    } else {
        finite_opt(track_gain_db)
            .or_else(|| finite_opt(album_gain_db))
            .unwrap_or(safe.fallback_gain_db)
    };
    let peak = if prefer_album {
        finite_opt(album_peak).or_else(|| finite_opt(track_peak))
    } else {
        finite_opt(track_peak).or_else(|| finite_opt(album_peak))
    };

    let mut total_db = (base_gain + safe.preamp_db).clamp(-24.0, 18.0);
    if safe.prevent_clipping {
        if let Some(p) = peak {
            if p > 0.0 {
                let linear = db_to_linear(total_db);
                if p * linear > 0.995 {
                    let safe_linear = (0.995 / p).clamp(0.05, 10.0);
                    total_db = 20.0 * safe_linear.log10();
                }
            }
        }
    }
    total_db
}

/// Zero-allocation ReplayGain gain stage with optional zipper-free exponential glide.
///
/// Uses `f64` gain state internally so glides never stall on `f32` rounding noise.
pub struct ReplayGainProcessor {
    channels: usize,
    enabled: bool,
    target: f64,
    current: f64,
    jump: bool,
    glide_coeff: f64,
}

impl ReplayGainProcessor {
    pub fn new(sample_rate: u32, channels: usize) -> Self {
        let rate = sample_rate.max(1) as f64;
        // ~100 ms time constant -> settles within ~0.5 s regardless of sample rate.
        let glide_coeff = 1.0 - (-1.0 / (0.10 * rate)).exp();
        Self {
            channels: channels.max(1),
            enabled: false,
            target: 1.0,
            current: 1.0,
            jump: true,
            glide_coeff,
        }
    }

    /// Configure ReplayGain state. When `glide` is false, level changes take effect immediately.
    pub fn configure(&mut self, enabled: bool, gain_db: f32, glide: bool) {
        let next = if enabled && gain_db.is_finite() {
            10.0f64.powf(f64::from(gain_db) / 20.0)
        } else {
            1.0
        };
        if !glide {
            self.current = next;
            self.jump = true;
        }
        self.target = next;
        self.enabled = enabled && (next != 1.0 || self.current != 1.0);
    }

    /// True whenever applying this stage would alter samples.
    #[inline]
    pub fn is_active(&self) -> bool {
        (self.current - 1.0).abs() > 0.0 || (self.target - 1.0).abs() > 0.0
    }

    pub fn current_gain(&self) -> f32 {
        self.current as f32
    }

    pub fn reset(&mut self) {
        self.current = self.target;
        self.jump = false;
    }

    /// Process interleaved samples in place, preserving headroom for a downstream limiter.
    /// Exact no-op when gain is unity and not gliding.
    pub fn process_in_place(&mut self, samples: &mut [f32]) {
        if !self.is_active() {
            return;
        }
        if self.jump {
            self.jump = false;
            self.current = self.target;
        }
        if self.current == 1.0 && self.target == 1.0 {
            return;
        }
        let target = self.target;
        let coeff = self.glide_coeff;
        let mut g = self.current;
        for frame in samples.chunks_exact_mut(self.channels) {
            if g != target {
                g += (target - g) * coeff;
                if (target - g).abs() <= 1e-6 * target.abs().max(1.0) {
                    g = target;
                }
            }
            for sample in frame.iter_mut() {
                let x = if sample.is_finite() {
                    f64::from(*sample)
                } else {
                    0.0
                };
                *sample = (x * g) as f32;
            }
        }
        self.current = g;
        if self.current == 1.0 && self.target == 1.0 {
            self.enabled = false;
        }
    }

    /// Process interleaved samples in place and clamp output to `[-1.0, 1.0]` for standalone use.
    pub fn process_clamped(&mut self, samples: &mut [f32]) {
        if !self.is_active() {
            return;
        }
        self.process_in_place(samples);
        for s in samples.iter_mut() {
            *s = s.clamp(-1.0, 1.0);
        }
    }
}

/// Zero-allocation sample-ramped smooth output gain stage (linear ramp per frame).
pub struct SmoothGain {
    channels: usize,
    ramp_frames: usize,
    target: f64,
    current: f64,
    step: f64,
    remaining: usize,
}

impl SmoothGain {
    pub const DEFAULT_RAMP_MS: f32 = 15.0;

    pub fn new(sample_rate: u32, channels: usize) -> Self {
        let ramp_frames = ((sample_rate.max(1) as f64) * (Self::DEFAULT_RAMP_MS as f64) / 1000.0)
            .round() as usize;
        Self {
            channels: channels.max(1),
            ramp_frames: ramp_frames.max(1),
            target: 1.0,
            current: 1.0,
            step: 0.0,
            remaining: 0,
        }
    }

    pub fn set_ramp_ms(&mut self, sample_rate: u32, ramp_ms: f32) {
        let ms = if ramp_ms.is_finite() {
            ramp_ms.clamp(0.0, 1_000.0)
        } else {
            Self::DEFAULT_RAMP_MS
        };
        self.ramp_frames = ((sample_rate.max(1) as f64) * f64::from(ms) / 1000.0).round() as usize;
    }

    pub fn set_gain_linear(&mut self, gain: f32) {
        let next = if gain.is_finite() {
            f64::from(gain.max(0.0))
        } else {
            1.0
        };
        if (next - self.target).abs() == 0.0 {
            return;
        }
        self.target = next;
        if self.ramp_frames == 0 || (self.current - next).abs() == 0.0 {
            self.current = next;
            self.step = 0.0;
            self.remaining = 0;
        } else {
            self.remaining = self.ramp_frames;
            self.step = (next - self.current) / self.remaining as f64;
        }
    }

    pub fn set_gain_linear_immediate(&mut self, gain: f32) {
        let next = if gain.is_finite() {
            f64::from(gain.max(0.0))
        } else {
            1.0
        };
        self.target = next;
        self.current = next;
        self.step = 0.0;
        self.remaining = 0;
    }

    pub fn set_gain_db(&mut self, db: f32) {
        if db.is_finite() {
            self.set_gain_linear(db_to_linear(db));
        } else {
            self.set_gain_linear(1.0);
        }
    }

    #[inline]
    pub fn current_gain(&self) -> f32 {
        self.current as f32
    }

    #[inline]
    pub fn target_gain(&self) -> f32 {
        self.target as f32
    }

    #[inline]
    pub fn is_active(&self) -> bool {
        self.remaining > 0 || self.current != 1.0 || self.target != 1.0
    }

    pub fn reset(&mut self) {
        self.current = self.target;
        self.step = 0.0;
        self.remaining = 0;
    }

    /// Process interleaved samples in place. Exact no-op when at unity and idle.
    pub fn process(&mut self, samples: &mut [f32]) {
        if !self.is_active() {
            return;
        }
        let mut g = self.current;
        let step = self.step;
        let mut remaining = self.remaining;
        let target = self.target;
        for frame in samples.chunks_exact_mut(self.channels) {
            if remaining > 0 {
                remaining -= 1;
                g = if remaining == 0 { target } else { g + step };
            }
            for sample in frame.iter_mut() {
                let x = if sample.is_finite() {
                    f64::from(*sample)
                } else {
                    0.0
                };
                *sample = (x * g) as f32;
            }
        }
        self.current = g;
        self.remaining = remaining;
        if remaining == 0 {
            self.step = 0.0;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolve_gain_respects_mode_fallback_and_clip_protection() {
        let off = resolve_gain_db(
            ReplayGainSettings::default(),
            Some(-5.0),
            Some(1.0),
            Some(-3.0),
            Some(1.0),
            false,
        );
        assert_eq!(off, 0.0);

        let track = ReplayGainSettings {
            mode: ReplayGainMode::Track,
            preamp_db: 2.0,
            fallback_gain_db: -4.0,
            prevent_clipping: true,
        };
        assert_eq!(
            resolve_gain_db(track, Some(-6.0), Some(0.5), Some(-3.0), Some(0.5), false),
            -4.0
        );
        assert_eq!(resolve_gain_db(track, None, None, None, None, false), -2.0);

        let auto_album = ReplayGainSettings {
            mode: ReplayGainMode::Auto,
            ..Default::default()
        };
        assert_eq!(
            resolve_gain_db(auto_album, Some(-7.0), None, Some(-3.5), None, false),
            -3.5
        );
        assert_eq!(
            resolve_gain_db(auto_album, Some(-7.0), None, Some(-3.5), None, true),
            -7.0
        );

        let clipped = resolve_gain_db(
            ReplayGainSettings {
                mode: ReplayGainMode::Track,
                preamp_db: 6.0,
                prevent_clipping: true,
                ..Default::default()
            },
            Some(0.0),
            Some(1.0),
            None,
            None,
            false,
        );
        assert!(clipped < 0.0 && (db_to_linear(clipped) - 0.995).abs() < 1e-4);
    }

    #[test]
    fn replay_gain_bypass_is_bit_transparent() {
        let mut rg = ReplayGainProcessor::new(48_000, 2);
        assert!(!rg.is_active());
        rg.configure(true, 0.0, false);
        assert!(!rg.is_active());
        let mut samples = [-0.0f32, 0.5, f32::from_bits(0x7fc0_0001), -1.25];
        let bits = samples.map(f32::to_bits);
        rg.process_in_place(&mut samples);
        assert_eq!(samples.map(f32::to_bits), bits);
    }

    #[test]
    fn replay_gain_glides_smoothly_and_returns_inactive_at_unity() {
        let mut rg = ReplayGainProcessor::new(48_000, 2);
        rg.configure(true, -6.0206, false);
        assert!(rg.is_active());
        let mut buf = vec![1.0f32; 200];
        rg.process_in_place(&mut buf);
        assert!((buf[0] - 0.5).abs() < 1e-3);
        assert!((buf[1] - 0.5).abs() < 1e-3);

        // Glide back to unity over time.
        rg.configure(false, 0.0, true);
        assert!(rg.is_active());
        let mut glide = vec![1.0f32; 2 * 48_000 * 2];
        rg.process_in_place(&mut glide);
        assert!(glide[0] > 0.49 && glide[0] < 0.51);
        assert!((glide[glide.len() - 1] - 1.0).abs() < 1e-5);
        assert!(!rg.is_active());
    }

    #[test]
    fn smooth_gain_ramps_without_jumps_and_keeps_stereo_linked() {
        let mut g = SmoothGain::new(48_000, 2);
        assert!(!g.is_active());
        let mut raw = [-0.0f32, 1.5, -0.25, f32::from_bits(0x7fc0_0001)];
        let bits = raw.map(f32::to_bits);
        g.process(&mut raw);
        assert_eq!(raw.map(f32::to_bits), bits);

        g.set_gain_linear(0.5);
        assert!(g.is_active());
        let mut buf = vec![1.0f32; 2 * 1_000];
        g.process(&mut buf);
        let frames = buf.as_chunks::<2>().0;
        assert!(frames[0][0] < 1.0 && frames[0][0] > 0.99);
        assert_eq!(frames[0][0], frames[0][1]);
        assert!((frames[719][0] - 0.5).abs() < 1e-6);
        assert!((frames[999][0] - 0.5).abs() < 1e-6);

        // Retarget mid-flight back to unity; must remain active until settled.
        g.set_gain_linear(1.0);
        let mut short = vec![1.0f32; 2 * 100];
        g.process(&mut short);
        assert!(g.is_active());
        assert!(short[0] > 0.5 && short[0] < 0.52);

        let mut finish = vec![1.0f32; 2 * 1_000];
        g.process(&mut finish);
        assert!(!g.is_active());
        assert_eq!(finish[finish.len() - 1], 1.0);
    }
}
