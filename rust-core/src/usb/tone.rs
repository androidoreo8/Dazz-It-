//! A safe, quiet test tone: 1 kHz sine at -30 dBFS with slow fades, framed by
//! silence so the DAC can settle. Deliberately conservative: the first real
//! sound this code ever makes should not be a loud one.

use crate::usb::pcm::justify;

pub const TONE_HZ: f64 = 1000.0;
pub const TONE_DBFS: f64 = -30.0;

pub struct ToneGen {
    rate: u32,
    bits: u8,
    silence: u64,
    tone: u64,
    tail: u64,
    repeat_offset: u64,
    fade: u64,
    pos: u64,
    amp: f64,
}

impl ToneGen {
    /// `tone_seconds` of tone, with 100 ms of silence before and after.
    pub fn new(rate: u32, bits: u8, tone_seconds: u32) -> Self {
        let silence = rate as u64 / 10;
        ToneGen {
            rate,
            bits,
            silence,
            tone: rate as u64 * tone_seconds as u64,
            tail: silence,
            repeat_offset: 0,
            fade: rate as u64 / 10,
            pos: 0,
            amp: 10f64.powf(TONE_DBFS / 20.0),
        }
    }

    /// Diagnostic only. Change the synthesized signal before quantization.
    pub fn quieter(mut self) -> Self {
        self.amp = 10f64.powf((TONE_DBFS - 6.0) / 20.0);
        self
    }

    /// Repeat the identical faded signal without stopping the USB stream.
    /// Two seconds of digital silence separate the bursts and follow the last.
    pub fn paired(mut self) -> Self {
        self.tail = u64::from(self.rate) * 2;
        self.repeat_offset = self.tone + self.tail;
        self
    }

    pub fn total_frames(&self) -> u64 {
        self.silence + self.tone + self.tail + self.repeat_offset
    }

    pub fn remaining(&self) -> u64 {
        self.total_frames() - self.pos
    }

    /// Next sample (same value for both channels), MSB-justified. None when finished.
    pub fn next_frame(&mut self) -> Option<i32> {
        if self.pos >= self.total_frames() {
            return None;
        }
        let p = if self.pos >= self.silence + self.repeat_offset {
            self.pos - self.repeat_offset
        } else {
            self.pos
        };
        self.pos += 1;
        if p < self.silence || p >= self.silence + self.tone {
            return Some(0);
        }
        let t = p - self.silence;
        let fade_in = (t as f64 / self.fade as f64).min(1.0);
        let fade_out = ((self.tone - 1 - t) as f64 / self.fade as f64).min(1.0);
        let gain = self.amp * fade_in.min(fade_out);
        let phase = 2.0 * std::f64::consts::PI * TONE_HZ * t as f64 / self.rate as f64;
        let max = ((1i64 << (self.bits - 1)) - 1) as f64;
        let v = (phase.sin() * gain * max).round() as i64;
        Some(justify(v as i32, self.bits))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::usb::pcm::unjustify;

    fn collect(rate: u32, bits: u8, secs: u32) -> Vec<i32> {
        let mut g = ToneGen::new(rate, bits, secs);
        std::iter::from_fn(|| g.next_frame()).collect()
    }

    #[test]
    fn paired_bursts_are_identical_with_continuous_silent_intervals() {
        for (rate, bits) in [(44100, 16), (96000, 24)] {
            let mut g = ToneGen::new(rate, bits, 3).paired();
            let samples: Vec<_> = std::iter::from_fn(|| g.next_frame()).collect();
            let n = rate as usize;
            assert_eq!(samples.len(), n * 10 + n / 10);
            let s = &samples[n / 10..];
            assert!(s[..3 * n].iter().any(|v| *v != 0));
            assert_eq!(&s[..3 * n], &s[5 * n..8 * n]);
            assert!(s[3 * n..5 * n].iter().chain(&s[8 * n..]).all(|v| *v == 0));
        }
    }

    #[test]
    fn quieter_source_matches_six_db_without_changing_duration() {
        let mut g = ToneGen::new(96000, 24, 3).quieter();
        let peak = std::iter::from_fn(|| g.next_frame())
            .map(|s| unjustify(s, 24).abs())
            .max()
            .unwrap();
        assert_eq!(g.total_frames(), 307200);
        let db = 20.0 * (peak as f64 / 8388607.0).log10();
        assert!((db + 36.0).abs() < 0.001);
    }

    #[test]
    fn length_is_silence_tone_silence() {
        for rate in [44_100u32, 96_000, 768_000] {
            let g = ToneGen::new(rate, 24, 3);
            assert_eq!(g.total_frames(), rate as u64 / 10 * 2 + rate as u64 * 3);
        }
        assert_eq!(
            collect(48_000, 16, 2).len() as u64,
            48_000 / 10 * 2 + 96_000
        );
    }

    #[test]
    fn starts_and_ends_silent_and_never_exceeds_minus_30_dbfs() {
        for bits in [16u8, 24, 32] {
            let s = collect(48_000, bits, 1);
            assert!(s[..4800].iter().all(|&v| v == 0));
            assert!(s[s.len() - 4800..].iter().all(|&v| v == 0));
            let max = (1i64 << (bits - 1)) as f64;
            let peak = s
                .iter()
                .map(|&v| (unjustify(v, bits) as i64).unsigned_abs())
                .max()
                .unwrap();
            let limit = max * 10f64.powf(-30.0 / 20.0);
            assert!(
                (peak as f64) <= limit * 1.001,
                "bits {bits}: {peak} > {limit}"
            );
            assert!(
                (peak as f64) >= limit * 0.98,
                "bits {bits}: peak {peak} too low"
            );
        }
    }

    #[test]
    fn fades_are_smooth() {
        let s = collect(48_000, 24, 1);
        // first tone sample is ~0, and the envelope grows during the fade-in
        let tone = &s[4800..4800 + 4800];
        let early = tone[..480]
            .iter()
            .map(|v| unjustify(*v, 24).abs())
            .max()
            .unwrap();
        let late = tone[4320..]
            .iter()
            .map(|v| unjustify(*v, 24).abs())
            .max()
            .unwrap();
        assert!(early < late / 5, "early {early} late {late}");
    }

    #[test]
    fn frequency_is_about_1_khz() {
        let s = collect(96_000, 24, 1);
        let crossings = s.windows(2).filter(|w| w[0] < 0 && w[1] >= 0).count();
        assert!((995..=1005).contains(&crossings), "{crossings}");
    }

    #[test]
    fn stops_after_the_last_frame() {
        let mut g = ToneGen::new(44_100, 16, 1);
        let n = g.total_frames();
        for _ in 0..n {
            assert!(g.next_frame().is_some());
        }
        assert!(g.next_frame().is_none());
        assert_eq!(g.remaining(), 0);
    }
}
