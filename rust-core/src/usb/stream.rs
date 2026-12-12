//! Keeps the DAC fed: builds packets for each 125 microsecond microframe and
//! keeps several USB transfers ("URBs") in flight at once.
//!
//! This file never touches real hardware. It talks to a `IsoTransport`, so the
//! scheduling logic is tested here against a simulated DAC; the real transport
//! (Linux usbfs) lives in `usbfs.rs`.

use crate::api::PlayerError;
use crate::usb::pacing::PacketSizer;
use crate::usb::pcm;
use crate::usb::tone::ToneGen;

pub enum Completion {
    /// A data transfer finished. `packet_errors` = packets that reported an error.
    Data { slot: usize, packet_errors: u32 },
    /// The DAC's feedback endpoint delivered a value (Q16.16 frames per microframe).
    Feedback { q16: Option<u32> },
}

pub trait IsoTransport {
    /// Start sending one transfer made of `packet_lengths.len()` packets.
    fn submit(
        &mut self,
        slot: usize,
        packet_lengths: &[u32],
        data: &[u8],
    ) -> Result<(), PlayerError>;
    /// Wait for one transfer to finish.
    fn reap(&mut self) -> Result<Completion, PlayerError>;
}

pub struct StreamParams {
    pub rate: u32,
    pub channels: u8,
    pub slot_bytes: u8,
    /// How many transfers are kept in flight.
    pub slots: usize,
    /// Packets (microframes) per transfer; 8 packets = 1 ms.
    pub packets_per_urb: usize,
    /// The endpoint's maximum packet size.
    pub max_packet: u32,
}

/// Diagnostic threshold only. A late completion need not imply a lost packet.
pub const LATE_COMPLETION_US: u64 = 8000;

#[derive(Debug, Default, PartialEq, Eq)]
pub struct StreamStats {
    pub urbs_submitted: u64,
    pub urbs_completed: u64,
    pub frames_sent: u64,
    pub bytes_sent: u64,
    pub packet_errors: u64,
    pub rejected: u64,
    pub missing: u64,
    pub raw_min: Option<u32>,
    pub raw_max: Option<u32>,
    pub outside_one_percent: u64,
    pub queue_gaps: u64,
    pub scaled: u64,
    pub feedback_count: u64,
    pub feedback_min: Option<u32>,
    pub feedback_max: Option<u32>,
    pub feedback_last: Option<u32>,
    /// Longest wait between two data completions, in microseconds.
    pub max_gap_us: u64,
    /// Completions that arrived more than LATE_COMPLETION_US after the previous one.
    pub late_completions: u64,
}

impl StreamStats {
    fn note_feedback(&mut self, v: u32) {
        self.feedback_count += 1;
        self.feedback_min = Some(self.feedback_min.map_or(v, |m| m.min(v)));
        self.feedback_max = Some(self.feedback_max.map_or(v, |m| m.max(v)));
        self.feedback_last = Some(v);
    }
}

fn err(msg: impl Into<String>) -> PlayerError {
    PlayerError::Output { msg: msg.into() }
}

// Adapted from Flick IsoPacketScheduler (MIT, docs/Flick-MIT.txt).
// Accept Q16.16 per microframe or per millisecond only near the selected clock.
// Keep extra precision so rounding the exponential average cannot accumulate bias.
#[derive(Default)]
struct Filter(Option<f64>);
impl Filter {
    fn update(&mut self, raw: u32, rate: u32, stats: &mut StreamStats) -> Option<u32> {
        let nominal = (u64::from(rate) << 16) / 8000;
        stats.raw_min = Some(stats.raw_min.map_or(raw, |x| x.min(raw)));
        stats.raw_max = Some(stats.raw_max.map_or(raw, |x| x.max(raw)));
        // Keep plausible FIFO corrections that the old 1% gate discarded.
        // Bound them to 5% and at most one extra frame per microframe.
        let valid =
            |x: u32| u64::from(x).abs_diff(nominal) <= (nominal / 20).min(1 << 16) && x != 0;
        let sample = if valid(raw) {
            raw
        } else if valid(raw / 8) {
            stats.scaled += 1;
            raw / 8
        } else {
            stats.rejected += 1;
            return None;
        };
        if u64::from(sample).abs_diff(nominal) * 100 > nominal {
            stats.outside_one_percent += 1;
        }
        let value = self
            .0
            .map_or(sample as f64, |prev| prev * 0.8 + sample as f64 * 0.2);
        self.0 = Some(value);
        Some(value.round() as u32)
    }
}

pub trait StereoSource {
    fn next_stereo(&mut self) -> Option<[i32; 2]>;
}
impl StereoSource for ToneGen {
    fn next_stereo(&mut self) -> Option<[i32; 2]> {
        self.next_frame().map(|s| [s, s])
    }
}

struct Scratch {
    lengths: Vec<u32>,
    data: Vec<u8>,
    samples: Vec<i32>,
}

/// Build the next transfer, or None when the tone is finished.
fn build_urb<'a>(
    buf: &'a mut Scratch,
    sizer: &mut PacketSizer,
    gen: &mut dyn StereoSource,
    p: &StreamParams,
    frames_sent: &mut u64,
) -> Option<(&'a [u32], &'a [u8])> {
    let frame_bytes = p.channels as u32 * p.slot_bytes as u32;
    let Scratch {
        lengths,
        data,
        samples,
    } = buf;
    lengths.clear();
    data.clear();
    for _ in 0..p.packets_per_urb {
        let max_frames = p.max_packet / frame_bytes;
        let requested = sizer.next_frames().min(max_frames);
        samples.clear();
        for _ in 0..requested {
            let Some([left, right]) = gen.next_stereo() else {
                break;
            };
            samples.extend_from_slice(&[left, right]);
        }
        let frames = (samples.len() / 2) as u64;
        if frames == 0 {
            break;
        }
        pcm::pack(samples, p.slot_bytes, data);
        lengths.push(frames as u32 * frame_bytes);
        *frames_sent += frames;
    }
    if lengths.is_empty() {
        None
    } else {
        Some((lengths, data))
    }
}

pub fn run_stream<T: IsoTransport>(
    t: &mut T,
    p: &StreamParams,
    gen: &mut dyn StereoSource,
) -> Result<StreamStats, PlayerError> {
    // Largest possible packet: nominal frames + 1 of headroom.
    let worst = crate::usb::pacing::max_packet_bytes(p.rate, p.channels, p.slot_bytes);
    if worst > p.max_packet || p.channels != 2 || !(2..=4).contains(&p.slot_bytes) {
        return Err(err(format!(
            "format needs up to {worst} bytes per packet but the endpoint allows {}",
            p.max_packet
        )));
    }

    let mut scratch = Scratch {
        lengths: Vec::with_capacity(p.packets_per_urb),
        data: Vec::with_capacity(p.packets_per_urb * p.max_packet as usize),
        samples: Vec::with_capacity(p.max_packet as usize),
    };
    let mut filter = Filter::default();

    let mut sizer = PacketSizer::new(p.rate);
    let mut stats = StreamStats::default();
    let mut inflight = 0usize;

    for slot in 0..p.slots {
        match build_urb(&mut scratch, &mut sizer, gen, p, &mut stats.frames_sent) {
            Some((lengths, data)) => {
                stats.bytes_sent += data.len() as u64;
                t.submit(slot, lengths, data)?;
                stats.urbs_submitted += 1;
                inflight += 1;
            }
            None => break,
        }
    }

    let mut last_data = std::time::Instant::now();
    while inflight > 0 {
        match t.reap()? {
            Completion::Feedback { q16 } => {
                if last_data.elapsed().as_secs() >= 1 {
                    return Err(err("No audio completions for one second"));
                }
                if q16.is_none() {
                    stats.missing += 1;
                }
                if let Some(v) = q16.and_then(|raw| filter.update(raw, p.rate, &mut stats)) {
                    sizer.set_feedback_q16(v);
                    stats.note_feedback(v);
                }
            }
            Completion::Data {
                slot,
                packet_errors,
            } => {
                let now = std::time::Instant::now();
                let gap = now.duration_since(last_data).as_micros() as u64;
                last_data = now;
                stats.max_gap_us = stats.max_gap_us.max(gap);
                if gap >= (p.slots * p.packets_per_urb) as u64 * 125 {
                    stats.queue_gaps += 1;
                }
                if gap > LATE_COMPLETION_US {
                    stats.late_completions += 1;
                }
                inflight -= 1;
                stats.urbs_completed += 1;
                stats.packet_errors += packet_errors as u64;
                if let Some((lengths, data)) =
                    build_urb(&mut scratch, &mut sizer, gen, p, &mut stats.frames_sent)
                {
                    stats.bytes_sent += data.len() as u64;
                    t.submit(slot, lengths, data)?;
                    stats.urbs_submitted += 1;
                    inflight += 1;
                }
            }
        }
    }
    Ok(stats)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::VecDeque;

    /// A pretend DAC: completes transfers in the order they were submitted.
    struct Mock {
        queue: VecDeque<(usize, u32)>,
        max_inflight_seen: usize,
        slots: usize,
        packet_lengths: Vec<u32>,
        captured: Option<Vec<u8>>,
        bytes: u64,
        errors_every: Option<usize>,
        submits: usize,
        fail_submit_at: Option<usize>,
        busy: Vec<bool>,
        feedback_every: Option<(usize, u32)>,
        reaps: usize,
    }

    impl Mock {
        fn new(slots: usize) -> Self {
            Mock {
                queue: VecDeque::new(),
                max_inflight_seen: 0,
                slots,
                packet_lengths: vec![],
                captured: None,
                bytes: 0,
                errors_every: None,
                submits: 0,
                fail_submit_at: None,
                busy: vec![false; slots],
                feedback_every: None,
                reaps: 0,
            }
        }
    }

    impl IsoTransport for Mock {
        fn submit(&mut self, slot: usize, lengths: &[u32], data: &[u8]) -> Result<(), PlayerError> {
            assert!(slot < self.slots);
            assert!(!self.busy[slot], "slot {slot} reused while still in flight");
            assert_eq!(lengths.iter().sum::<u32>() as usize, data.len());
            self.submits += 1;
            if self.fail_submit_at == Some(self.submits) {
                return Err(err("simulated failure"));
            }
            self.busy[slot] = true;
            self.packet_lengths.extend_from_slice(lengths);
            if let Some(bytes) = &mut self.captured {
                bytes.extend_from_slice(data);
            }
            self.bytes += data.len() as u64;
            let errs = match self.errors_every {
                Some(n) if self.submits.is_multiple_of(n) => 1,
                _ => 0,
            };
            self.queue.push_back((slot, errs));
            self.max_inflight_seen = self.max_inflight_seen.max(self.queue.len());
            Ok(())
        }
        fn reap(&mut self) -> Result<Completion, PlayerError> {
            self.reaps += 1;
            if let Some((every, q16)) = self.feedback_every {
                if self.reaps.is_multiple_of(every + 1) {
                    return Ok(Completion::Feedback { q16: Some(q16) });
                }
            }
            let (slot, packet_errors) = self
                .queue
                .pop_front()
                .ok_or_else(|| err("nothing in flight"))?;
            self.busy[slot] = false;
            Ok(Completion::Data {
                slot,
                packet_errors,
            })
        }
    }

    fn params(rate: u32, slot_bytes: u8, slots: usize) -> StreamParams {
        StreamParams {
            rate,
            channels: 2,
            slot_bytes,
            slots,
            packets_per_urb: 8,
            max_packet: 776,
        }
    }

    #[test]
    fn every_frame_is_sent_exactly_once() {
        for (rate, bits, slot) in [(44_100u32, 16u8, 2u8), (96_000, 24, 3), (768_000, 32, 4)] {
            let mut gen = ToneGen::new(rate, bits, 1);
            let total = gen.total_frames();
            let mut m = Mock::new(8);
            let stats = run_stream(&mut m, &params(rate, slot, 8), &mut gen).unwrap();
            assert_eq!(stats.frames_sent, total, "rate {rate}");
            assert_eq!(stats.bytes_sent, total * 2 * slot as u64);
            assert_eq!(m.bytes, stats.bytes_sent);
            assert_eq!(stats.urbs_submitted, stats.urbs_completed);
            assert_eq!(stats.packet_errors, 0);
            assert!(m.max_inflight_seen <= 8);
            assert!(
                m.max_inflight_seen >= 2,
                "should pipeline several transfers"
            );
        }
    }

    #[test]
    fn no_packet_exceeds_the_endpoint_limit_and_none_is_empty() {
        let mut gen = ToneGen::new(768_000, 32, 1);
        let mut m = Mock::new(4);
        run_stream(&mut m, &params(768_000, 4, 4), &mut gen).unwrap();
        assert!(m.packet_lengths.iter().all(|&l| l > 0 && l <= 776));
        // frames per packet stay within one frame of nominal (96)
        assert!(m.packet_lengths.iter().all(|&l| l / 8 <= 97));
    }

    #[test]
    fn packet_errors_are_counted() {
        let mut gen = ToneGen::new(48_000, 24, 1);
        let mut m = Mock::new(4);
        m.errors_every = Some(10);
        let stats = run_stream(&mut m, &params(48_000, 3, 4), &mut gen).unwrap();
        assert!(stats.packet_errors > 0);
        assert_eq!(stats.packet_errors as usize, m.submits / 10);
    }

    #[test]
    fn feedback_changes_packet_sizes_but_not_the_total() {
        // the "DAC" keeps asking for a slightly faster clock at 48 kHz
        let mut gen = ToneGen::new(48_000, 24, 1);
        let total = gen.total_frames();
        let mut m = Mock::new(4);
        m.feedback_every = Some((5, (6 << 16) + 1024));
        let stats = run_stream(&mut m, &params(48_000, 3, 4), &mut gen).unwrap();
        assert_eq!(stats.frames_sent, total);
        assert!(stats.feedback_count > 10);
        assert_eq!(stats.feedback_last, Some((6 << 16) + 1024));
        assert_eq!(
            (stats.feedback_min, stats.feedback_max),
            (Some((6 << 16) + 1024), Some((6 << 16) + 1024))
        );
        // later packets carry 7 frames (42 bytes), earlier ones about 6 (36 bytes)
        assert!(m.packet_lengths.contains(&42));
        assert!(m.packet_lengths.iter().take(8).all(|&l| l <= 36));
    }

    #[test]
    fn feedback_cannot_push_a_packet_past_the_endpoint_limit() {
        let mut gen = ToneGen::new(768_000, 32, 1);
        let mut m = Mock::new(4);
        m.feedback_every = Some((3, 150 << 16)); // absurd request: 150 frames per microframe
        run_stream(&mut m, &params(768_000, 4, 4), &mut gen).unwrap();
        assert!(m.packet_lengths.iter().all(|&l| l <= 776));
    }

    #[test]
    fn tp65_three_seconds_preserve_every_pcm_byte_across_reused_slots() {
        for (rate, width, slots) in [(44100, 2, 12), (96000, 3, 12), (96000, 3, 32)] {
            let mut p = params(rate, width, slots);
            p.packets_per_urb = 8;
            let mut m = Mock::new(p.slots);
            m.captured = Some(Vec::new());
            let nominal = ((u64::from(rate) << 16) / 8000) as u32;
            m.feedback_every = Some((2, nominal + 35));
            let mut tone = ToneGen::new(rate, width * 8, 3);
            let stats = run_stream(&mut m, &p, &mut tone).unwrap();
            assert_eq!(stats.frames_sent, u64::from(rate) * 32 / 10);
            assert_eq!(stats.urbs_completed, stats.urbs_submitted);
            assert_eq!(m.max_inflight_seen, slots);
            assert!(stats.feedback_count > 300);
            let mut reference = ToneGen::new(rate, width * 8, 3);
            let bytes = m.captured.unwrap();
            assert_eq!(bytes.len(), stats.frames_sent as usize * 2 * width as usize);
            for (i, frame) in bytes.chunks_exact(2 * width as usize).enumerate() {
                let sample = reference.next_frame().unwrap().to_le_bytes();
                for channel in frame.chunks_exact(width as usize) {
                    assert_eq!(channel, &sample[4 - width as usize..], "frame {i}");
                }
            }
        }
    }

    #[test]
    fn extended_tones_drain_with_a_full_silent_tail() {
        for (rate, width, slots) in [(96000, 3, 12), (96000, 3, 32), (44100, 2, 12)] {
            let p = params(rate, width, slots);
            let mut m = Mock::new(slots);
            m.captured = Some(Vec::new());
            let mut gen = ToneGen::new(rate, width * 8, 10);
            let stats = run_stream(&mut m, &p, &mut gen).unwrap();
            assert_eq!(stats.frames_sent, u64::from(rate) * 102 / 10);
            assert_eq!(stats.urbs_completed, stats.urbs_submitted);
            assert!(m.queue.is_empty() && !m.busy.iter().any(|&b| b));
            let bytes = m.captured.unwrap();
            let tail = rate as usize / 10 * 2 * width as usize;
            assert!(bytes[bytes.len() - tail..].iter().all(|&b| b == 0));
        }
    }
    #[test]
    fn tp65_feedback_units_outliers_and_smoothing() {
        let mut f = Filter::default();
        let mut stats = StreamStats::default();
        assert_eq!(f.update(96 << 16, 96000, &mut stats), Some(12 << 16));
        assert_eq!(f.update(0, 96000, &mut stats), None);
        assert_eq!(f.update(6 << 16, 96000, &mut stats), None);
        assert_eq!(
            f.update((12 << 16) + 500, 96000, &mut stats),
            Some((12 << 16) + 100)
        );
        assert_eq!((stats.scaled, stats.rejected), (1, 2));
    }
    #[test]
    fn feedback_retains_both_sides_of_fifo_correction() {
        let mut stats = StreamStats::default();
        let mut f = Filter::default();
        let center = 12 << 16;
        for raw in [center - 16000, center + 16000] {
            assert!(f.update(raw, 96000, &mut stats).is_some());
        }
        assert!(f.update(center + 45000, 96000, &mut stats).is_none());
        assert_eq!(stats.outside_one_percent, 2);
        assert_eq!(stats.rejected, 1);
        assert_eq!(stats.raw_min, Some(center - 16000));
        assert_eq!(stats.raw_max, Some(center + 45000));
    }
    #[test]
    fn timing_statistics_are_recorded() {
        let mut gen = ToneGen::new(48_000, 24, 1);
        let mut m = Mock::new(4);
        let stats = run_stream(&mut m, &params(48_000, 3, 4), &mut gen).unwrap();
        // a simulated DAC answers instantly, so nothing can be "late"
        assert_eq!(stats.late_completions, 0);
        assert!(stats.max_gap_us < LATE_COMPLETION_US);
    }

    #[test]
    fn a_failing_submit_stops_the_stream_with_an_error() {
        let mut gen = ToneGen::new(48_000, 24, 1);
        let mut m = Mock::new(4);
        m.fail_submit_at = Some(20);
        assert!(run_stream(&mut m, &params(48_000, 3, 4), &mut gen).is_err());
    }

    #[test]
    fn formats_that_cannot_fit_a_packet_are_refused_up_front() {
        let mut gen = ToneGen::new(768_000, 32, 1);
        let mut m = Mock::new(4);
        let mut p = params(768_000, 4, 4);
        p.max_packet = 512;
        assert!(run_stream(&mut m, &p, &mut gen).is_err());
        assert_eq!(m.submits, 0);
    }

    #[test]
    fn stereo_tail_survives_partial_microframe() {
        struct Source(u8);
        impl StereoSource for Source {
            fn next_stereo(&mut self) -> Option<[i32; 2]> {
                self.0 = self.0.checked_sub(1)?;
                Some([0x12345600, -256])
            }
        }
        let mut m = Mock::new(12);
        m.captured = Some(vec![]);
        let stats = run_stream(&mut m, &params(96000, 3, 12), &mut Source(13)).unwrap();
        assert_eq!(stats.frames_sent, 13);
        assert_eq!(m.packet_lengths, [72, 6]);
        assert_eq!(
            m.captured.unwrap(),
            [0x56, 0x34, 0x12, 255, 255, 255].repeat(13)
        );
    }
    #[test]
    fn tiny_streams_with_fewer_urbs_than_slots_still_finish() {
        let mut gen = ToneGen::new(48_000, 16, 0); // just the 2 x 100 ms silence
        let total = gen.total_frames();
        let mut m = Mock::new(64);
        let stats = run_stream(&mut m, &params(48_000, 2, 64), &mut gen).unwrap();
        assert_eq!(stats.frames_sent, total);
    }
}
