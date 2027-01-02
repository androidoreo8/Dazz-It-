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
    fn submitted(&mut self, _slot: usize) {}
    fn completed(&mut self, _slot: usize, _errors: u32) -> Result<(), PlayerError> {
        Ok(())
    }

    /// Unlike EOF, cancellation abandons queued transfers immediately.
    fn cancelled(&self) -> bool {
        false
    }

    /// How many frames are currently available (`None` means bounded/unknown).
    fn remaining_frames(&self) -> Option<u64>;
    /// Append up to `frames * channels` interleaved `i32` samples to `out`.
    /// Returns the number of frames actually produced (`0` means end of stream).
    fn read_interleaved_frames(&mut self, frames: usize, channels: u8, out: &mut Vec<i32>)
        -> usize;
}

impl PcmFrameSource for ToneGen {
    fn remaining_frames(&self) -> Option<u64> {
        Some(self.remaining())
    }

    fn read_interleaved_frames(
        &mut self,
        frames: usize,
        channels: u8,
        out: &mut Vec<i32>,
    ) -> usize {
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

    fn read_interleaved_frames(
        &mut self,
        frames: usize,
        channels: u8,
        out: &mut Vec<i32>,
    ) -> usize {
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

use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

struct SharedRingInner {
    completed_frames: u64,
    samples: VecDeque<i32>,
    capacity_samples: usize,
    eof: bool,
    stopped: bool,
    underruns: u32,
}

/// Thread-safe producer/consumer ring buffer feeding `UsbFsTransport` from decoded PCM.
pub struct SharedPcmRingBuffer {
    channels: u8,
    sample_rate: u32,
    state: Mutex<SharedRingInner>,
    cv: Condvar,
}

impl SharedPcmRingBuffer {
    pub fn completed_frames(&self) -> u64 {
        self.state.lock().unwrap().completed_frames
    }

    pub fn new(channels: u8, sample_rate: u32, capacity_frames: usize) -> Arc<Self> {
        let ch = channels.max(1) as usize;
        Arc::new(Self {
            channels: channels.max(1),
            sample_rate: sample_rate.max(1),
            state: Mutex::new(SharedRingInner {
                completed_frames: 0,
                samples: VecDeque::with_capacity(capacity_frames * ch),
                capacity_samples: capacity_frames * ch,
                eof: false,
                stopped: false,
                underruns: 0,
            }),
            cv: Condvar::new(),
        })
    }

    /// Push interleaved MSB-justified `i32` samples into the ring buffer.
    /// Returns the number of samples accepted (drops none unless stopped).
    pub fn push_interleaved(&self, interleaved: &[i32]) -> usize {
        let mut guard = self.state.lock().unwrap();
        if guard.stopped || guard.eof {
            return 0;
        }
        let room = guard.capacity_samples.saturating_sub(guard.samples.len());
        let accept = interleaved.len().min(room);
        guard.samples.extend(interleaved[..accept].iter().copied());
        self.cv.notify_all();
        accept
    }

    pub fn mark_eof(&self) {
        let mut guard = self.state.lock().unwrap();
        guard.eof = true;
        self.cv.notify_all();
    }

    pub fn stop(&self) {
        let mut guard = self.state.lock().unwrap();
        guard.stopped = true;
        guard.samples.clear();
        self.cv.notify_all();
    }

    pub(super) fn stopped(&self) -> bool {
        self.state.lock().unwrap().stopped
    }

    pub fn queued_frames(&self) -> usize {
        let guard = self.state.lock().unwrap();
        guard.samples.len() / self.channels as usize
    }

    pub fn buffered_ms(&self) -> u32 {
        let frames = self.queued_frames() as u64;
        ((frames * 1000) / self.sample_rate as u64) as u32
    }

    pub fn underruns(&self) -> u32 {
        self.state.lock().unwrap().underruns
    }

    /// Wait briefly until at least `target_frames` are queued or EOF/stop arrives.
    pub fn wait_for_cushion(&self, target_frames: usize, max_wait: Duration) {
        let ch = self.channels as usize;
        let target_samples = target_frames * ch;
        let deadline = Instant::now() + max_wait;
        let mut guard = self.state.lock().unwrap();
        while !guard.stopped && !guard.eof && guard.samples.len() < target_samples {
            let now = Instant::now();
            if now >= deadline {
                break;
            }
            let (g, _) = self.cv.wait_timeout(guard, deadline - now).unwrap();
            guard = g;
        }
    }
}

pub struct SharedPcmRingConsumer {
    building: u64,
    submitted: Vec<u64>,
    pub(crate) stop_on_underrun: bool,
    ring: Arc<SharedPcmRingBuffer>,
}

impl SharedPcmRingConsumer {
    pub fn new(ring: Arc<SharedPcmRingBuffer>) -> Self {
        Self {
            ring,
            building: 0,
            submitted: Vec::new(),
            stop_on_underrun: false,
        }
    }
}

impl PcmFrameSource for SharedPcmRingConsumer {
    fn submitted(&mut self, slot: usize) {
        if self.submitted.len() <= slot {
            self.submitted.resize(slot + 1, 0);
        }
        self.submitted[slot] = std::mem::take(&mut self.building);
    }

    fn completed(&mut self, slot: usize, errors: u32) -> Result<(), PlayerError> {
        if errors != 0 {
            return Err(err("USB packet error"));
        }
        self.ring.state.lock().unwrap().completed_frames +=
            std::mem::take(&mut self.submitted[slot]);
        Ok(())
    }

    fn cancelled(&self) -> bool {
        self.ring.stopped()
    }

    fn remaining_frames(&self) -> Option<u64> {
        let guard = self.ring.state.lock().unwrap();
        if guard.stopped {
            Some(0)
        } else if guard.eof {
            Some((guard.samples.len() / self.ring.channels as usize) as u64)
        } else {
            None
        }
    }

    fn read_interleaved_frames(
        &mut self,
        frames: usize,
        channels: u8,
        out: &mut Vec<i32>,
    ) -> usize {
        let ch = channels.max(1) as usize;
        let mut guard = self.ring.state.lock().unwrap();
        if guard.stopped {
            return 0;
        }
        let available_frames = guard.samples.len() / ch;
        if available_frames < frames && !guard.eof {
            guard.underruns = guard.underruns.saturating_add(1);
            // PCM zeros are unsafe in a one-bit stream. Drain submitted
            // transfers, reject further writes and report the underrun.
            if self.stop_on_underrun {
                guard.samples.clear();
                guard.eof = true;
                return 0;
            }
        }
        let to_read = frames.min(available_frames);
        self.building += to_read as u64;
        for _ in 0..(to_read * ch) {
            if let Some(s) = guard.samples.pop_front() {
                out.push(s);
            }
        }
        if to_read < frames && !guard.eof {
            // A synchronous endpoint consumes a full microframe even when
            // we run short partway through it. Count only real PCM above.
            out.resize(out.len() + (frames - to_read) * ch, 0);
            return frames;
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
    /// Wait at most `timeout` for a completion. None lets the scheduler check stop.
    fn reap(&mut self, timeout: Duration) -> Result<Option<Completion>, PlayerError>;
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

// A healthy stream completes a data transfer every millisecond. Allow long
// scheduling hiccups, but check for stop even when the DAC is completely silent.
const STOP_POLL_INTERVAL: Duration = Duration::from_millis(10);
const DATA_TIMEOUT: Duration = Duration::from_millis(500);

#[derive(Debug, Default, PartialEq, Eq)]
pub struct StreamStats {
    pub pcm_crc: u32,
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
        let produced =
            src.read_interleaved_frames(target_frames as usize, p.channels, &mut samples);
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
    let mut crc = crc32fast::Hasher::new();
    let mut inflight = 0usize;

    for slot in 0..p.slots {
        if src.cancelled() {
            break;
        }
        match build_urb(&mut sizer, src, p, &mut stats.frames_sent) {
            Some((lengths, data)) => {
                stats.bytes_sent += data.len() as u64;
                crc.update(&data);
                t.submit(slot, &lengths, &data)?;
                src.submitted(slot);
                stats.urbs_submitted += 1;
                inflight += 1;
            }
            None => break,
        }
    }

    let mut last_data = Instant::now();
    while inflight > 0 && !src.cancelled() {
        // Feedback can continue indefinitely after the OUT endpoint stalls.
        let remaining = DATA_TIMEOUT.saturating_sub(last_data.elapsed());
        if remaining.is_zero() {
            return Err(PlayerError::UsbHardware {
                msg: "USB audio data transfer timed out".into(),
            });
        }
        let Some(completion) = t.reap(STOP_POLL_INTERVAL.min(remaining))? else {
            continue;
        };
        match completion {
            Completion::Feedback { q16 } => {
                if let Some(v) = q16.filter(|&v| sizer.set_feedback_q16(v)) {
                    stats.note_feedback(v);
                }
            }
            Completion::Data {
                slot,
                packet_errors,
            } => {
                let now = Instant::now();
                let gap = now.duration_since(last_data).as_micros() as u64;
                last_data = now;
                sizer.expire_at(now);
                stats.max_gap_us = stats.max_gap_us.max(gap);
                if gap > LATE_COMPLETION_US {
                    stats.late_completions += 1;
                }
                inflight -= 1;
                stats.urbs_completed += 1;
                src.completed(slot, packet_errors)?;
                stats.packet_errors += packet_errors as u64;
                if let Some((lengths, data)) = build_urb(&mut sizer, src, p, &mut stats.frames_sent)
                {
                    stats.bytes_sent += data.len() as u64;
                    crc.update(&data);
                    t.submit(slot, &lengths, &data)?;
                    src.submitted(slot);
                    stats.urbs_submitted += 1;
                    inflight += 1;
                }
            }
        }
    }
    stats.pcm_crc = crc.finalize();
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
        capture: Option<Vec<u8>>,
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
                capture: None,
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
            if let Some(capture) = &mut self.capture {
                capture.extend_from_slice(data);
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
        fn reap(&mut self, timeout: Duration) -> Result<Option<Completion>, PlayerError> {
            self.reaps += 1;
            if let Some((every, q16)) = self.feedback_every {
                if every == 0 {
                    assert!(self.reaps <= 100, "feedback kept a stalled stream alive");
                    std::thread::sleep(timeout);
                }
                if self.reaps.is_multiple_of(every + 1) {
                    return Ok(Some(Completion::Feedback { q16: Some(q16) }));
                }
            }
            let (slot, packet_errors) = self
                .queue
                .pop_front()
                .ok_or_else(|| err("nothing in flight"))?;
            self.busy[slot] = false;
            Ok(Some(Completion::Data {
                slot,
                packet_errors,
            }))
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
    fn partial_starvation_keeps_the_clock_but_counts_only_source_frames() {
        let ring = SharedPcmRingBuffer::new(2, 192000, 64);
        ring.push_interleaved(&[7; 32]);
        let mut src = SharedPcmRingConsumer::new(ring.clone());
        let mut data = Vec::new();
        assert_eq!(src.read_interleaved_frames(24, 2, &mut data), 24);
        assert_eq!(&data[..32], &[7; 32]);
        assert_eq!(&data[32..], &[0; 16]);
        src.submitted(0);
        src.completed(0, 0).unwrap();
        assert_eq!(ring.completed_frames(), 16);
    }

    #[test]
    fn synchronous_composite_dac_receives_exact_packets_and_signed_stereo() {
        use crate::api::{AudioFormat, MixUsbConverter, StemPlayback, UsbSyncType};
        use crate::dsp::gain::ReplayGainProcessor;
        use crate::usb::{descriptors, format};
        use std::fs;

        let info = descriptors::parse_hex(include_str!("fixtures/odo.hex")).unwrap();
        assert_eq!((info.vendor_id, info.product_id), (0x31b2, 0x2003));
        assert_eq!(info.clock_source_id, Some(6));
        assert_eq!(info.feature_unit_id, Some(7));
        assert_eq!(info.alt_settings.len(), 3);
        let root = std::env::temp_dir().join(format!("usb-unity-{}", std::process::id()));
        let key = "b".repeat(64);
        let dir = root.join(&key);
        fs::create_dir_all(&dir).unwrap();
        for (rate, bits, max_packet) in [
            (44100, 16, 196),
            (48000, 24, 294),
            (96000, 24, 294),
            (192000, 24, 294),
            (384000, 32, 392),
        ] {
            let alt = format::select_pcm_alt(&info, bits, 2).unwrap();
            assert_eq!(alt.interface_number, 2);
            assert_eq!(alt.alt_setting, bits / 8 - 1);
            assert_eq!(alt.subslot_bytes, bits / 8);
            assert_eq!(alt.endpoint_address, 4);
            assert_eq!(alt.sync, UsbSyncType::Synchronous);
            assert_eq!(alt.feedback_endpoint, None);
            assert_eq!(u32::from(alt.max_packet_size), max_packet);
            let mut p = params(rate, alt.subslot_bytes, 48);
            p.max_packet = max_packet;
            let output = AudioFormat {
                sample_rate: rate,
                bit_depth: bits.into(),
                channels: 2,
            };
            let frames = rate / 10;
            let index = serde_json::json!({
                "rate": rate, "channels": 2, "start": 0, "total": frames,
                "hop": frames, "overlap": 0
            });
            fs::write(dir.join("index"), index.to_string()).unwrap();
            let stems =
                StemPlayback::new(root.to_string_lossy().into_owned(), key.clone()).unwrap();
            let original: Vec<f32> = (0..frames)
                .flat_map(|i| {
                    let x = (i % 1024) as f32 / 1024.0 - 0.5;
                    [x, -0.5 * x]
                })
                .collect();
            let bytes = |x: &[f32]| x.iter().flat_map(|v| v.to_le_bytes()).collect::<Vec<_>>();
            for processed in [false, true] {
                let pcm = bytes(&original);
                assert!(stems.mix(pcm, 0, rate, 2, vec![1.0; 4]).is_none());
                let words: Vec<i32> = if processed {
                    let mut gain = ReplayGainProcessor::new(rate, 2);
                    gain.configure(true, -0.125, false);
                    let mut samples = original.clone();
                    gain.process_in_place(&mut samples);
                    let input = AudioFormat {
                        bit_depth: 32,
                        ..output
                    };
                    let converter = MixUsbConverter::new(input, output);
                    let data = converter.convert(bytes(&samples), false);
                    assert!(converter.convert(vec![], true).is_empty());
                    data.as_chunks::<4>()
                        .0
                        .iter()
                        .copied()
                        .map(i32::from_le_bytes)
                        .collect()
                } else {
                    original.iter().map(|x| (x * 2147483648.0) as i32).collect()
                };
                let ring = SharedPcmRingBuffer::new(2, rate, frames as usize);
                assert_eq!(ring.push_interleaved(&words), words.len());
                ring.mark_eof();
                let mut consumer = SharedPcmRingConsumer::new(ring.clone());
                let mut dac = Mock::new(48);
                dac.capture = Some(vec![]);
                let stats = run_stream(&mut dac, &p, &mut consumer).unwrap();
                assert_eq!(stats.frames_sent, u64::from(frames));
                assert_eq!(ring.underruns(), 0);
                assert_eq!(dac.packet_lengths.len(), 800);
                for (i, &length) in dac.packet_lengths.iter().enumerate() {
                    let n = i as u32;
                    let count = (n + 1) * rate / 8000 - n * rate / 8000;
                    assert_eq!(length, count * u32::from(bits) / 4);
                }
                let wire = dac.capture.unwrap();
                let width = usize::from(alt.subslot_bytes);
                assert_eq!(wire.len(), original.len() * width);
                let gain = if processed {
                    10f64.powf(-0.125 / 20.0) as f32
                } else {
                    1.0
                };
                for (b, x) in wire.chunks_exact(width).zip(&original) {
                    let expected = (x * gain * 2147483648.0) as i32;
                    if processed && bits == 16 {
                        let value = i16::from_le_bytes(b.try_into().unwrap());
                        assert!(
                            i32::from(value).abs_diff((expected as f64 / 65536.0).round() as i32)
                                <= 1
                        );
                    } else {
                        assert_eq!(b, &expected.to_le_bytes()[4 - width..]);
                    }
                }
            }
        }
        fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn only_successful_source_frames_count_as_delivery() {
        for rate in [44100, 48000, 96000, 192000] {
            let ring = SharedPcmRingBuffer::new(2, rate, 4096);
            ring.push_interleaved(&[0; 4096]);
            ring.mark_eof();
            let mut consumer = SharedPcmRingConsumer::new(ring.clone());
            let mut mock = Mock::new(8);
            assert_eq!(ring.completed_frames(), 0);
            let stats = run_stream(&mut mock, &params(rate, 4, 8), &mut consumer).unwrap();
            assert_eq!(stats.frames_sent, 2048);
            assert_eq!(ring.completed_frames(), 2048);
        }
        let ring = SharedPcmRingBuffer::new(2, 48000, 4096);
        let mut consumer = SharedPcmRingConsumer::new(ring.clone());
        consumer.read_interleaved_frames(48, 2, &mut vec![]);
        consumer.submitted(0);
        consumer.completed(0, 0).unwrap();
        assert_eq!(ring.completed_frames(), 0);
        ring.push_interleaved(&[0; 96]);
        ring.mark_eof();
        let mut mock = Mock::new(8);
        mock.errors_every = Some(1);
        assert!(run_stream(&mut mock, &params(48000, 4, 8), &mut consumer).is_err());
        assert_eq!(ring.completed_frames(), 0);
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
        // A small positive correction occasionally adds a seventh frame.
        let fast = (6 << 16) + 100;
        let mut gen = ToneGen::new(48_000, 24, 1);
        let total = gen.total_frames();
        let mut m = Mock::new(4);
        m.feedback_every = Some((5, fast));
        let stats = run_stream(&mut m, &params(48_000, 3, 4), &mut gen).unwrap();
        assert_eq!(stats.frames_sent, total);
        assert!(stats.feedback_count > 10);
        assert_eq!(stats.feedback_last, Some(fast));
        assert_eq!(
            (stats.feedback_min, stats.feedback_max),
            (Some(fast), Some(fast))
        );
        // later packets carry 7 frames (42 bytes), earlier ones about 6 (36 bytes)
        assert!(m.packet_lengths.contains(&42));
        assert!(m.packet_lengths.iter().take(8).all(|&l| l <= 36));
    }

    #[test]
    fn invalid_feedback_never_truncates_a_silent_stream() {
        for rate in [44_100, 48_000, 96_000, 192_000] {
            for bad in [1, 0, 3 << 16, 150 << 16, u32::MAX] {
                let mut src = PcmRingBufferSource::new(2, 4096);
                src.push_interleaved(&[0; 8192]);
                src.mark_eof();
                let mut m = Mock::new(2);
                m.feedback_every = Some((2, bad));
                let stats = run_stream(&mut m, &params(rate, 4, 2), &mut src).unwrap();
                assert_eq!(stats.frames_sent, 4096, "rate {rate}, feedback {bad}");
                assert_eq!(stats.feedback_count, 0, "rate {rate}, feedback {bad}");
                assert!(m
                    .packet_lengths
                    .iter()
                    .all(|&n| n > 0 && n <= rate.div_ceil(8000) * 8));
            }
        }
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
    fn continuous_feedback_cannot_hide_a_stalled_data_endpoint() {
        let mut gen = ToneGen::new(48_000, 16, 1);
        let mut m = Mock::new(4);
        m.feedback_every = Some((0, 6 << 16));
        let result = run_stream(&mut m, &params(48_000, 2, 4), &mut gen);
        assert!(
            matches!(result, Err(PlayerError::UsbHardware { msg }) if msg.contains("timed out"))
        );
        assert!(m.reaps > 1);
        assert_eq!(m.submits, 4);
    }

    #[test]
    fn eof_drains_every_submitted_transfer_including_the_partial_tail() {
        let ring = SharedPcmRingBuffer::new(2, 48_000, 256);
        assert_eq!(ring.push_interleaved(&[0; 2 * 145]), 2 * 145);
        ring.mark_eof();
        let mut consumer = SharedPcmRingConsumer::new(ring);
        let mut m = Mock::new(2);
        m.feedback_every = Some((1, 6 << 16));
        let stats = run_stream(&mut m, &params(48_000, 2, 2), &mut consumer).unwrap();
        assert_eq!(stats.frames_sent, 145);
        assert_eq!(stats.urbs_submitted, 4);
        assert_eq!(stats.urbs_completed, 4);
        assert!(m.queue.is_empty());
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

    #[test]
    fn dsd_starvation_never_injects_pcm_zeroes() {
        let ring = SharedPcmRingBuffer::new(2, 88200, 128);
        let mut consumer = SharedPcmRingConsumer::new(ring.clone());
        consumer.stop_on_underrun = true;
        let mut data = vec![];
        assert_eq!(consumer.read_interleaved_frames(11, 2, &mut data), 0);
        assert!(data.is_empty());
        assert_eq!(ring.underruns(), 1);
        assert_eq!(consumer.remaining_frames(), Some(0));
        assert!(!consumer.cancelled());
        assert_eq!(ring.push_interleaved(&[0; 2]), 0);
    }

    #[test]
    fn shared_ring_buffer_streams_across_threads_and_tracks_underruns() {
        let ring = SharedPcmRingBuffer::new(2, 48_000, 4096);
        let producer = Arc::clone(&ring);
        let handle = std::thread::spawn(move || {
            let chunk: Vec<i32> = (0..512).flat_map(|i| [i << 8, -(i << 8)]).collect();
            let accepted = producer.push_interleaved(&chunk);
            assert_eq!(accepted, 1024);
            assert!(producer.buffered_ms() >= 10);
            producer.mark_eof();
        });
        ring.wait_for_cushion(256, Duration::from_millis(200));
        handle.join().unwrap();

        let mut consumer = SharedPcmRingConsumer::new(Arc::clone(&ring));
        let mut m = Mock::new(4);
        let stats = run_stream(&mut m, &params(48_000, 3, 4), &mut consumer).unwrap();
        assert_eq!(stats.frames_sent, 512);
        assert_eq!(ring.underruns(), 0);

        // Now verify underrun counting and stop() cancellation when empty before EOF.
        let empty = SharedPcmRingBuffer::new(2, 48_000, 256);
        let mut c2 = SharedPcmRingConsumer::new(Arc::clone(&empty));
        let mut silence_out = Vec::new();
        let produced = c2.read_interleaved_frames(48, 2, &mut silence_out);
        assert_eq!(produced, 48);
        assert_eq!(empty.underruns(), 1);
        empty.stop();
        assert_eq!(c2.remaining_frames(), Some(0));
    }
}
