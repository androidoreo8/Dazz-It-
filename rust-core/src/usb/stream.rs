//! Keeps the DAC fed: builds packets for each 125 microsecond microframe and
//! keeps several USB transfers ("URBs") in flight at once.
//!
//! This file never touches real hardware. It talks to a `IsoTransport`, so the
//! scheduling logic is tested here against a simulated DAC; the real transport
//! (Linux usbfs) lives in `usbfs.rs`.

use std::collections::VecDeque;

use crate::api::PlayerError;
use crate::usb::pacing::PacketSizer;
use crate::usb::pcm;
use crate::usb::tone::ToneGen;

/// Source of interleaved MSB-justified `i32` PCM frames for the USB isochronous scheduler.
pub trait PcmFrameSource {
    /// How many frames are currently available (`None` means bounded/unknown).
    fn remaining_frames(&self) -> Option<u64>;
    /// Append up to `frames * channels` interleaved `i32` samples to `out`.
    /// Returns the number of frames actually produced (`0` means end of stream).
    fn read_interleaved_frames(&mut self, frames: usize, channels: u8, out: &mut Vec<i32>) -> usize;
}

impl PcmFrameSource for ToneGen {
    fn remaining_frames(&self) -> Option<u64> {
        Some(self.remaining())
    }

    fn read_interleaved_frames(&mut self, frames: usize, channels: u8, out: &mut Vec<i32>) -> usize {
        let mut produced = 0usize;
        for _ in 0..frames {
            let Some(sample) = self.next_frame() else {
                break;
            };
            for _ in 0..channels {
                out.push(sample);
            }
            produced += 1;
        }
        produced
    }
}

/// Bounded PCM ring-buffer frame source for live decoded audio streams.
pub struct PcmRingBufferSource {
    channels: u8,
    samples: VecDeque<i32>,
    eof: bool,
}

impl PcmRingBufferSource {
    pub fn new(channels: u8, capacity_frames: usize) -> Self {
        let ch = channels.max(1) as usize;
        PcmRingBufferSource {
            channels: channels.max(1),
            samples: VecDeque::with_capacity(capacity_frames * ch),
            eof: false,
        }
    }

    pub fn push_interleaved(&mut self, interleaved: &[i32]) {
        self.samples.extend(interleaved.iter().copied());
    }

    pub fn mark_eof(&mut self) {
        self.eof = true;
    }

    pub fn queued_frames(&self) -> usize {
        self.samples.len() / self.channels as usize
    }
}

impl PcmFrameSource for PcmRingBufferSource {
    fn remaining_frames(&self) -> Option<u64> {
        if self.eof {
            Some(self.queued_frames() as u64)
        } else {
            None
        }
    }

    fn read_interleaved_frames(&mut self, frames: usize, channels: u8, out: &mut Vec<i32>) -> usize {
        let ch = channels.max(1) as usize;
        let available_frames = self.samples.len() / ch;
        let to_read = frames.min(available_frames);
        for _ in 0..(to_read * ch) {
            if let Some(s) = self.samples.pop_front() {
                out.push(s);
            }
        }
        to_read
    }
}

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

/// A gap this long between two transfer completions means we were not
/// scheduled in time (each transfer is 1 ms of audio).
pub const LATE_COMPLETION_US: u64 = 4000;

#[derive(Debug, Default, PartialEq, Eq)]
pub struct StreamStats {
    pub urbs_submitted: u64,
    pub urbs_completed: u64,
    pub frames_sent: u64,
    pub bytes_sent: u64,
    pub packet_errors: u64,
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

/// Build the next transfer, or None when the source is finished.
fn build_urb<S: PcmFrameSource>(
    sizer: &mut PacketSizer,
    src: &mut S,
    p: &StreamParams,
    frames_sent: &mut u64,
) -> Option<(Vec<u32>, Vec<u8>)> {
    let frame_bytes = p.channels as u32 * p.slot_bytes as u32;
    let mut lengths = Vec::with_capacity(p.packets_per_urb);
    let mut data = Vec::new();
    let mut samples: Vec<i32> = Vec::new();
    for _ in 0..p.packets_per_urb {
        if src.remaining_frames() == Some(0) {
            break;
        }
        let max_frames = (p.max_packet / (p.channels as u32 * p.slot_bytes as u32)) as u64;
        let mut target_frames = (sizer.next_frames() as u64).min(max_frames);
        if let Some(rem) = src.remaining_frames() {
            target_frames = target_frames.min(rem);
        }
        if target_frames == 0 {
            break;
        }
        samples.clear();
        let produced = src.read_interleaved_frames(target_frames as usize, p.channels, &mut samples);
        if produced == 0 {
            break;
        }
        pcm::pack(&samples, p.slot_bytes, &mut data);
        lengths.push(produced as u32 * frame_bytes);
        *frames_sent += produced as u64;
    }
    if lengths.is_empty() {
        None
    } else {
        Some((lengths, data))
    }
}

pub fn run_stream<T: IsoTransport, S: PcmFrameSource>(
    t: &mut T,
    p: &StreamParams,
    src: &mut S,
) -> Result<StreamStats, PlayerError> {
    let frame_bytes = p.channels as u32 * p.slot_bytes as u32;
    // Largest possible packet: nominal frames + 1 of headroom.
    let worst = crate::usb::pacing::max_packet_bytes(p.rate, p.channels, p.slot_bytes);
    if worst > p.max_packet || frame_bytes == 0 {
        return Err(err(format!(
            "format needs up to {worst} bytes per packet but the endpoint allows {}",
            p.max_packet
        )));
    }

    let mut sizer = PacketSizer::new(p.rate);
    let mut stats = StreamStats::default();
    let mut inflight = 0usize;

    for slot in 0..p.slots {
        match build_urb(&mut sizer, src, p, &mut stats.frames_sent) {
            Some((lengths, data)) => {
                stats.bytes_sent += data.len() as u64;
                t.submit(slot, &lengths, &data)?;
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
                if let Some(v) = q16 {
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
                if gap > LATE_COMPLETION_US {
                    stats.late_completions += 1;
                }
                inflight -= 1;
                stats.urbs_completed += 1;
                stats.packet_errors += packet_errors as u64;
                if let Some((lengths, data)) = build_urb(&mut sizer, src, p, &mut stats.frames_sent)
                {
                    stats.bytes_sent += data.len() as u64;
                    t.submit(slot, &lengths, &data)?;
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
        // the "DAC" keeps asking for 7 frames per microframe (a 56 kHz-ish pace) at 48 kHz
        let mut gen = ToneGen::new(48_000, 24, 1);
        let total = gen.total_frames();
        let mut m = Mock::new(4);
        m.feedback_every = Some((5, 7 << 16));
        let stats = run_stream(&mut m, &params(48_000, 3, 4), &mut gen).unwrap();
        assert_eq!(stats.frames_sent, total);
        assert!(stats.feedback_count > 10);
        assert_eq!(stats.feedback_last, Some(7 << 16));
        assert_eq!(
            (stats.feedback_min, stats.feedback_max),
            (Some(7 << 16), Some(7 << 16))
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
    fn tiny_streams_with_fewer_urbs_than_slots_still_finish() {
        let mut gen = ToneGen::new(48_000, 16, 0); // just the 2 x 100 ms silence
        let total = gen.total_frames();
        let mut m = Mock::new(64);
        let stats = run_stream(&mut m, &params(48_000, 2, 64), &mut gen).unwrap();
        assert_eq!(stats.frames_sent, total);
    }

    #[test]
    fn ring_buffer_source_streams_arbitrary_interleaved_pcm_frames() {
        let mut ring = PcmRingBufferSource::new(2, 1024);
        let samples: Vec<i32> = (0..1024).flat_map(|i| [i << 8, -(i << 8)]).collect();
        ring.push_interleaved(&samples);
        ring.mark_eof();
        let mut m = Mock::new(8);
        let stats = run_stream(&mut m, &params(48_000, 3, 8), &mut ring).unwrap();
        assert_eq!(stats.frames_sent, 1024);
        assert_eq!(stats.bytes_sent, 1024 * 2 * 3);
    }
}
