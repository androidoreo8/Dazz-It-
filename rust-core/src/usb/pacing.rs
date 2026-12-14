//! How many audio frames go into each USB microframe (125 microseconds).
//!
//! The UAC2_SAMPLE is an *asynchronous* DAC: its own clock decides the true speed and
//! it reports that through a feedback endpoint. Until feedback arrives we send
//! the exact nominal rate using integer arithmetic (no floating point drift).

const MICROFRAMES_PER_SECOND: u64 = 8000;

pub struct PacketSizer {
    mode: Mode,
    acc: u64,
}

enum Mode {
    /// Exact: `rate` frames per 8000 microframes.
    Nominal { rate: u32 },
    /// Frames per microframe in Q16.16 fixed point, as reported by the DAC.
    Feedback { q16: u32 },
}

impl PacketSizer {
    pub fn new(rate: u32) -> Self {
        PacketSizer {
            mode: Mode::Nominal { rate },
            acc: 0,
        }
    }

    /// Feed the DAC's feedback value (UAC2 high speed: Q16.16 frames per microframe).
    /// Zero or absurd values are ignored. Updating repeatedly keeps the fractional
    /// phase, so a steady value never loses accuracy.
    pub fn set_feedback_q16(&mut self, q16: u32) {
        if q16 == 0 || q16 >= (200 << 16) {
            return;
        }
        match self.mode {
            Mode::Nominal { .. } => {
                // convert the pending fraction (units of 1/8000 frame) to Q16
                self.acc = (self.acc << 16) / MICROFRAMES_PER_SECOND;
            }
            Mode::Feedback { .. } => {}
        }
        self.mode = Mode::Feedback { q16 };
    }

    /// Frames to put in the next microframe's packet.
    pub fn next_frames(&mut self) -> u32 {
        match self.mode {
            Mode::Nominal { rate } => {
                self.acc += rate as u64;
                let frames = self.acc / MICROFRAMES_PER_SECOND;
                self.acc %= MICROFRAMES_PER_SECOND;
                frames as u32
            }
            Mode::Feedback { q16 } => {
                self.acc += q16 as u64;
                let frames = self.acc >> 16;
                self.acc &= 0xFFFF;
                frames as u32
            }
        }
    }
}

/// Largest packet (in bytes) we may need, with one frame of headroom for
/// feedback corrections. Must be <= the endpoint's max packet size.
pub fn max_packet_bytes(rate: u32, channels: u8, slot_bytes: u8) -> u32 {
    let frames = rate.div_ceil(MICROFRAMES_PER_SECOND as u32) + 1;
    frames * channels as u32 * slot_bytes as u32
}

/// Convert a feedback endpoint's 4 little-endian bytes into Q16.16.
pub fn parse_feedback(bytes: &[u8]) -> Option<u32> {
    let b: [u8; 4] = bytes.get(..4)?.try_into().ok()?;
    Some(u32::from_le_bytes(b))
}

#[cfg(test)]
mod tests {
    use super::*;

    const RATES: [u32; 10] = [
        44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 352_800, 384_000, 705_600, 768_000,
    ];

    #[test]
    fn nominal_mode_sends_exactly_the_rate_every_second() {
        for rate in RATES {
            let mut p = PacketSizer::new(rate);
            let total: u64 = (0..8000).map(|_| p.next_frames() as u64).sum();
            assert_eq!(total, rate as u64, "rate {rate}");
            // and it stays exact over a minute
            let mut p = PacketSizer::new(rate);
            let total: u64 = (0..8000 * 60).map(|_| p.next_frames() as u64).sum();
            assert_eq!(total, rate as u64 * 60, "rate {rate} over 60 s");
        }
    }

    #[test]
    fn packets_differ_by_at_most_one_frame() {
        for rate in RATES {
            let mut p = PacketSizer::new(rate);
            let sizes: Vec<u32> = (0..8000).map(|_| p.next_frames()).collect();
            let (lo, hi) = (*sizes.iter().min().unwrap(), *sizes.iter().max().unwrap());
            assert!(hi - lo <= 1, "rate {rate}: {lo}..{hi}");
        }
    }

    #[test]
    fn feedback_mode_follows_the_dacs_clock() {
        // DAC says 5.5125 frames per microframe (44.1 kHz exactly)
        let q16 = (5.5125f64 * 65536.0).round() as u32;
        let mut p = PacketSizer::new(48_000);
        p.set_feedback_q16(q16);
        let total: u64 = (0..8000).map(|_| p.next_frames() as u64).sum();
        assert!((total as i64 - 44_100).abs() <= 1, "{total}");
    }

    #[test]
    fn repeated_feedback_updates_do_not_lose_accuracy() {
        // a real DAC repeats its feedback every millisecond (8 microframes)
        let q16 = (5.5125f64 * 65536.0).round() as u32;
        let mut p = PacketSizer::new(44_100);
        let mut total = 0u64;
        for n in 0..8000 {
            if n % 8 == 0 {
                p.set_feedback_q16(q16);
            }
            total += p.next_frames() as u64;
        }
        assert!((total as i64 - 44_100).abs() <= 1, "{total}");
    }

    #[test]
    fn a_slightly_fast_dac_gets_slightly_more_frames() {
        let nominal = (6u64 << 16) as u32; // 6 frames/microframe = 48 kHz
        let fast = nominal + 100; // a little more than 48 kHz
        let mut a = PacketSizer::new(48_000);
        a.set_feedback_q16(nominal);
        let mut b = PacketSizer::new(48_000);
        b.set_feedback_q16(fast);
        let ta: u64 = (0..80_000).map(|_| a.next_frames() as u64).sum();
        let tb: u64 = (0..80_000).map(|_| b.next_frames() as u64).sum();
        assert_eq!(ta, 480_000);
        assert!(tb > ta);
    }

    #[test]
    fn bad_feedback_is_ignored() {
        let mut p = PacketSizer::new(48_000);
        p.set_feedback_q16(0);
        p.set_feedback_q16(u32::MAX);
        let total: u64 = (0..8000).map(|_| p.next_frames() as u64).sum();
        assert_eq!(total, 48_000);
        assert_eq!(parse_feedback(&[0, 0, 6, 0]), Some(6 << 16));
        assert_eq!(parse_feedback(&[1, 2]), None);
    }

    #[test]
    fn every_uac2_format_fits_its_776_byte_packet() {
        // alt 3 (32-bit, 4-byte slots) is the widest PCM format
        for rate in RATES {
            for slot in [2u8, 3, 4] {
                assert!(
                    max_packet_bytes(rate, 2, slot) <= 776,
                    "rate {rate} slot {slot}: {}",
                    max_packet_bytes(rate, 2, slot)
                );
            }
        }
        // 768 kHz with 4-byte slots uses the packet size exactly
        assert_eq!(max_packet_bytes(768_000, 2, 4), 776);
    }
}
