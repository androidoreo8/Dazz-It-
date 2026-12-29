//! Linked sample-peak limiter. Feed latency_frames() silent frames to drain at EOF.

#[derive(Debug, Clone, Copy)]
pub struct LookaheadLimiterSettings {
    pub enabled: bool,
    pub ceiling_db: f32,
    pub lookahead_ms: f32,
    pub release_ms: f32,
}

impl Default for LookaheadLimiterSettings {
    fn default() -> Self {
        Self {
            enabled: false,
            ceiling_db: -0.5,
            lookahead_ms: 3.0,
            release_ms: 80.0,
        }
    }
}

pub struct LookaheadLimiter {
    channels: usize,
    ceiling: f64,
    release: f64,
    delay: Vec<f32>,
    gains: Vec<f64>,
    cursor: usize,
    previous_peak: f64,
    current_peak: f64,
    envelope: f64,
    sum: f64,
}

impl LookaheadLimiter {
    /// Construct off the audio thread for the stream format and settings.
    pub fn new(sample_rate: u32, channels: usize, settings: LookaheadLimiterSettings) -> Self {
        assert!(sample_rate > 0 && matches!(channels, 1 | 2));
        let rate = f64::from(sample_rate);
        let finite = |value: f32, fallback: f32| {
            if value.is_finite() {
                value
            } else {
                fallback
            }
        };
        let db = finite(settings.ceiling_db, -0.5).clamp(-6.0, -0.1);
        let ms = finite(settings.lookahead_ms, 3.0).clamp(1.0, 6.0);
        let release_ms = finite(settings.release_ms, 80.0).clamp(20.0, 300.0);
        let frames = if settings.enabled {
            ((rate * f64::from(ms) / 1000.0).round() as usize).max(1)
        } else {
            0
        };
        Self {
            channels,
            ceiling: 10f64.powf(f64::from(db) / 20.0),
            release: 1.0 - (-1000.0 / (rate * f64::from(release_ms))).exp(),
            delay: vec![0.0; frames * channels],
            gains: vec![1.0; frames],
            cursor: 0,
            previous_peak: 0.0,
            current_peak: 0.0,
            envelope: 1.0,
            sum: frames as f64,
        }
    }

    pub fn is_active(&self) -> bool {
        !self.gains.is_empty()
    }

    pub fn latency_frames(&self) -> usize {
        self.gains.len()
    }

    /// Positive dB of attenuation on the most recent output frame.
    pub fn gain_reduction_db(&self) -> f32 {
        if !self.is_active() {
            return 0.0;
        }
        let gain = (self.sum / self.gains.len() as f64).clamp(1e-40, 1.0);
        (-20.0 * gain.log10()) as f32
    }

    pub fn reset(&mut self) {
        self.delay.fill(0.0);
        self.gains.fill(1.0);
        self.cursor = 0;
        self.previous_peak = 0.0;
        self.current_peak = 0.0;
        self.envelope = 1.0;
        self.sum = self.gains.len() as f64;
    }

    pub fn process(&mut self, samples: &mut [f32]) {
        let n = self.latency_frames();
        if n == 0 {
            return;
        }
        for frame in samples.chunks_exact_mut(self.channels) {
            let start = self.cursor * self.channels;
            let mut peak = 0.0_f32;
            for (ch, sample) in frame.iter_mut().enumerate() {
                if !sample.is_finite() {
                    *sample = 0.0;
                }
                peak = peak.max(sample.abs());
                std::mem::swap(sample, &mut self.delay[start + ch]);
            }

            // Two adjacent N-frame blocks cover every peak for at least N
            // frames. This makes every term of the moving average safe for
            // the delayed frame, including during overlapping attacks.
            if self.cursor == 0 {
                self.previous_peak = self.current_peak;
                self.current_peak = 0.0;
            }
            self.current_peak = self.current_peak.max(f64::from(peak));
            let held = self.current_peak.max(self.previous_peak).max(self.ceiling);
            self.envelope += (1.0 - self.envelope) * self.release;
            self.envelope = self.envelope.min(self.ceiling / held);
            // A single new peak ramps the linked gain down over N frames.
            self.sum += self.envelope - self.gains[self.cursor];
            self.gains[self.cursor] = self.envelope;
            self.cursor = (self.cursor + 1) % n;
            let gain = (self.sum / n as f64).clamp(0.0, 1.0);
            for sample in frame {
                // Bound rounding error even for extremely hot float PCM.
                *sample = (f64::from(*sample) * gain).clamp(-self.ceiling, self.ceiling) as f32;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn enabled(channels: usize) -> LookaheadLimiter {
        LookaheadLimiter::new(
            48_000,
            channels,
            LookaheadLimiterSettings {
                enabled: true,
                ..Default::default()
            },
        )
    }

    #[test]
    fn disabled_is_bit_transparent_and_has_no_latency() {
        let mut limiter = LookaheadLimiter::new(48_000, 2, Default::default());
        let mut samples = [-0.0, 2.0, f32::from_bits(0x7fc0_0001), -1.25];
        let bits = samples.map(f32::to_bits);
        limiter.process(&mut samples);
        assert_eq!(samples.map(f32::to_bits), bits);
        assert!(!limiter.is_active());
        assert_eq!(limiter.latency_frames(), 0);
        assert_eq!(limiter.gain_reduction_db(), 0.0);
    }

    #[test]
    fn overlapping_bursts_are_delayed_limited_and_linked_across_blocks() {
        let mut limiter = enabled(2);
        let n = limiter.latency_frames();
        assert_eq!(n, 144);
        let ceiling = 10f32.powf(-0.5 / 20.0);
        let mut samples = vec![0.0; 8 * n];
        for (i, frame) in samples
            .as_chunks_mut::<2>()
            .0
            .iter_mut()
            .take(3 * n)
            .enumerate()
        {
            let peak = if i < n {
                2.0
            } else if i % 17 == 0 {
                -3.0
            } else {
                0.25
            };
            frame.copy_from_slice(&[-0.25 * peak, peak]);
        }
        for block in samples.chunks_mut(62) {
            limiter.process(block);
        }
        assert!(samples[..2 * n].iter().all(|&s| s == 0.0));
        assert!((samples[2 * n + 1] - ceiling).abs() < 1e-6);
        assert!(samples.iter().all(|s| s.is_finite() && s.abs() <= ceiling));
        for frame in samples.as_chunks::<2>().0 {
            assert!((frame[0] + 0.25 * frame[1]).abs() < 1e-6);
        }
        assert!(limiter.gain_reduction_db() > 6.0);
        limiter.reset();
        assert_eq!(limiter.gain_reduction_db(), 0.0);
        samples.fill(0.0);
        limiter.process(&mut samples);
        assert!(samples.iter().all(|&s| s == 0.0));
    }

    #[test]
    fn mono_attack_precedes_peak_and_release_recovers() {
        let mut limiter = enabled(1);
        let n = limiter.latency_frames();
        let mut samples = vec![0.25; 3 * n];
        samples[n] = 2.0;
        limiter.process(&mut samples);
        assert!(samples[n] > samples[n + n / 2]);
        assert!(samples[n + n / 2] > samples[2 * n - 1]);
        assert!(limiter.gain_reduction_db() > 6.0);
        let mut tail = vec![0.0; 48_000];
        tail[0] = f32::NAN;
        tail[1] = f32::INFINITY;
        limiter.process(&mut tail);
        assert!(tail.iter().all(|s| s.is_finite()));
        assert!(limiter.gain_reduction_db() < 0.01);
    }
}
