//! Rust decoder straight into the USB stream: lossless PCM stays in Rust.
//!
//! A 16 to 24-bit sample is exact in the decoder's `f32`, so widening it to the
//! MSB-justified `i32` of `usb::pcm` changes nothing. Only the app's own volume
//! ever alters a sample. Never decides `OutputStatus`.

use std::collections::VecDeque;

use crate::api::PlayerError;
use crate::decode::DecodedFormat;
use crate::dsp::dither::DitherState;
use crate::engine::playback::{frames_to_ms, ms_to_frames, MeterWindow, TrackSlot};

const BLOCK_FRAMES: usize = 1_024;
const VOLUME_SEED: u64 = 0x5EED_DA22_1701;
const VOLUME_SMOOTHING: f32 = 0.0025;

/// Same rules as the app's Kotlin USB volume: glide, then dither to the DAC's depth.
struct SoftwareVolume {
    step: i64,
    dither: DitherState,
    current: Option<f32>,
}

impl SoftwareVolume {
    fn new(dac_bits: u8) -> Self {
        Self {
            step: 1_i64 << (32 - u32::from(dac_bits.clamp(16, 32))),
            dither: DitherState::new(VOLUME_SEED),
            current: None,
        }
    }

    fn apply(&mut self, samples: &mut [i32], gain: f32) {
        let target = if gain.is_finite() {
            gain.clamp(0.0, 1.0)
        } else {
            0.0
        };
        // The first block starts at the wanted level, never above it.
        let mut current = self.current.unwrap_or(target);
        if current == 1.0 && target == 1.0 {
            self.current = Some(current);
            return;
        }
        if target == 0.0 {
            self.current = Some(0.0);
            samples.fill(0);
            return;
        }
        let step = self.step as f64;
        let max = (i64::from(i32::MAX) / self.step * self.step) as f64;
        for sample in samples {
            current += (target - current) * VOLUME_SMOOTHING;
            let mut scaled = f64::from(*sample) * f64::from(current);
            if self.step > 1 {
                scaled = (scaled / step + self.dither.next_triangular_lsb() + 0.5).floor() * step;
            }
            *sample = scaled.clamp(f64::from(i32::MIN), max) as i32;
        }
        if (target - current).abs() < 0.0005 {
            current = target;
        }
        self.current = Some(current);
    }
}

/// Only integer lossless PCM that `f32` holds exactly.
fn is_exact(slot: &TrackSlot) -> bool {
    matches!(
        slot.session.codec_name(),
        "flac" | "alac" | "pcm_s16le" | "pcm_s16be" | "pcm_s24le" | "pcm_s24be"
    ) && (16..=24).contains(&slot.format.bit_depth)
}

pub(crate) struct UsbFeed {
    current: TrackSlot,
    next: Option<TrackSlot>,
    /// Songs the decoder has left but the DAC has not, with the stream frame where each ends.
    tail: VecDeque<(TrackSlot, u64)>,
    floats: Vec<f32>,
    words: Vec<i32>,
    sent: usize,
    /// Frames accepted by, and completed on, the current USB stream.
    pushed: u64,
    heard: u64,
    /// The stream frame at which the audible song was at frame `origin`.
    base: u64,
    origin: u64,
    transitions: u64,
    dac_bits: u8,
    volume: SoftwareVolume,
    pub(crate) meter: MeterWindow,
}

impl UsbFeed {
    pub(crate) fn new(track: TrackSlot, dac_bits: u8) -> Result<Self, PlayerError> {
        if !is_exact(&track) {
            return Err(PlayerError::Decode {
                msg: "Not 16 to 24-bit lossless PCM".into(),
            });
        }
        let rate = track.format.sample_rate;
        let channels = usize::from(track.format.channels);
        let origin = ms_to_frames(track.session.position_ms(), rate)
            .saturating_sub(ms_to_frames(track.start_ms, rate));
        Ok(Self {
            current: track,
            next: None,
            tail: VecDeque::new(),
            floats: vec![0.0; BLOCK_FRAMES * channels],
            words: Vec::with_capacity(BLOCK_FRAMES * channels),
            sent: 0,
            pushed: 0,
            heard: 0,
            base: 0,
            origin,
            transitions: 0,
            dac_bits,
            volume: SoftwareVolume::new(dac_bits),
            meter: MeterWindow::default(),
        })
    }

    fn audible(&self) -> &TrackSlot {
        self.tail.front().map_or(&self.current, |(track, _)| track)
    }

    pub(crate) fn format(&self) -> (DecodedFormat, u64) {
        let track = self.audible();
        (track.format, track.duration_ms)
    }

    pub(crate) fn queue_next(&mut self, slot: TrackSlot) -> bool {
        let now = self.current.format;
        let follows = is_exact(&slot)
            && slot.format.sample_rate == now.sample_rate
            && slot.format.channels == now.channels
            && slot.format.bit_depth == now.bit_depth;
        self.next = follows.then_some(slot);
        follows
    }

    pub(crate) fn drop_next(&mut self) -> bool {
        self.next.take().is_some()
    }

    fn fill(&mut self, gain: Option<f32>) -> Result<(), PlayerError> {
        self.words.clear();
        self.sent = 0;
        loop {
            let channels = usize::from(self.current.format.channels);
            let frames = self.current.session.read_f32_into(&mut self.floats)?;
            if frames > 0 {
                let block = &self.floats[..frames * channels];
                self.meter.push(block, channels);
                self.words
                    .extend(block.iter().map(|&s| (s * 2_147_483_648.0) as i32));
                if let Some(gain) = gain {
                    self.volume.apply(&mut self.words, gain);
                }
                return Ok(());
            }
            let Some(next) = self.next.take() else {
                return Ok(());
            };
            let done = std::mem::replace(&mut self.current, next);
            self.tail.push_back((done, self.pushed));
        }
    }

    /// `push` returns how many samples it took. Returns the frames queued by this call.
    pub(crate) fn pump(
        &mut self,
        gain: Option<f32>,
        push: impl FnOnce(&[i32]) -> usize,
    ) -> Result<u32, PlayerError> {
        if self.sent == self.words.len() {
            self.fill(gain)?;
        }
        if self.sent == self.words.len() {
            return Ok(0);
        }
        let channels = usize::from(self.current.format.channels);
        let before = self.sent / channels;
        let left = &self.words[self.sent..];
        let taken = push(left).min(left.len());
        self.sent += taken;
        let frames = self.sent / channels - before;
        self.pushed += frames as u64;
        Ok(frames as u32)
    }

    /// Completed frames of the current stream. A closed stream reports zero, so never go back.
    pub(crate) fn heard(&mut self, completed: u64) {
        self.heard = self.heard.max(completed).min(self.pushed);
        while self
            .tail
            .front()
            .is_some_and(|&(_, end)| self.heard >= end)
        {
            if let Some((_, end)) = self.tail.pop_front() {
                self.base = end;
                self.origin = 0;
                self.transitions += 1;
            }
        }
    }

    fn position_ms(&self) -> u64 {
        let track = self.audible();
        let frames = self.origin + self.heard.saturating_sub(self.base);
        let ms = frames_to_ms(frames, track.format.sample_rate);
        if track.duration_ms > 0 {
            ms.min(track.duration_ms)
        } else {
            ms
        }
    }

    /// Seeks the audible song. Audio already queued on the stream still plays first.
    pub(crate) fn seek(&mut self, position_ms: u64) -> Result<(), PlayerError> {
        if let Some((track, _)) = self.tail.pop_front() {
            self.current = track;
            self.tail.clear();
        }
        self.next = None;
        self.words.clear();
        self.sent = 0;
        let track = &mut self.current;
        let relative = if track.duration_ms > 0 {
            position_ms.min(track.duration_ms)
        } else {
            position_ms
        };
        let target = track.start_ms.saturating_add(relative);
        track.seek_absolute(target)?;
        let rate = track.format.sample_rate;
        self.origin = ms_to_frames(target, rate) - ms_to_frames(track.start_ms, rate);
        self.base = self.pushed;
        Ok(())
    }

    pub(crate) fn rewind(&mut self) -> Result<(), PlayerError> {
        self.seek(self.position_ms())?;
        self.pushed = 0;
        self.heard = 0;
        self.base = 0;
        self.volume = SoftwareVolume::new(self.dac_bits);
        Ok(())
    }

    pub(crate) fn handback_ms(&self) -> Option<u64> {
        self.tail.is_empty().then(|| {
            let frames = self.origin + self.pushed.saturating_sub(self.base);
            frames_to_ms(frames, self.current.format.sample_rate)
        })
    }

    fn ended(&self) -> bool {
        self.sent == self.words.len() && self.next.is_none() && self.current.session.is_eof()
    }

    pub(crate) fn step(&self, frames: u32) -> crate::api::UsbFeedStep {
        crate::api::UsbFeedStep {
            frames,
            ended: self.ended(),
            transitions: self.transitions,
            position_ms: self.position_ms(),
            duration_ms: self.audible().duration_ms,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::decode::DecodeSession;
    use crate::engine::playback::open_session_with_range;
    use crate::usb::pcm::{justify, pack, unpack};
    use std::io::Cursor;

    const RATE: u32 = 48_000;

    /// Stereo samples that use every bit of `bits`, including both extremes.
    fn ramp(bits: u16, frames: u32) -> Vec<i32> {
        let max = (1_i64 << (bits - 1)) - 1;
        (0..frames * 2)
            .map(|i| match i {
                0 => max as i32,
                1 => (-max - 1) as i32,
                _ => {
                    let spread = (i64::from(i) * 7_919) % (2 * max + 2);
                    (spread - max - 1) as i32
                }
            })
            .collect()
    }

    fn wav(tag: u16, bits: u16, samples: &[i32]) -> Vec<u8> {
        let bytes = u32::from(bits / 8);
        let data = samples.len() as u32 * bytes;
        let mut out = Vec::new();
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&(36 + data).to_le_bytes());
        out.extend_from_slice(b"WAVEfmt ");
        out.extend_from_slice(&16u32.to_le_bytes());
        out.extend_from_slice(&tag.to_le_bytes());
        out.extend_from_slice(&2u16.to_le_bytes());
        out.extend_from_slice(&RATE.to_le_bytes());
        out.extend_from_slice(&(RATE * bytes * 2).to_le_bytes());
        out.extend_from_slice(&((bits / 8) * 2).to_le_bytes());
        out.extend_from_slice(&bits.to_le_bytes());
        out.extend_from_slice(b"data");
        out.extend_from_slice(&data.to_le_bytes());
        for s in samples {
            out.extend_from_slice(&s.to_le_bytes()[..bytes as usize]);
        }
        out
    }

    fn slot(file: Vec<u8>, start_ms: u64, end_ms: u64) -> TrackSlot {
        let session = DecodeSession::from_source(Box::new(Cursor::new(file)), Some("wav"));
        open_session_with_range(session, start_ms, end_ms).unwrap()
    }

    /// Feeds a ring that takes at most `limit` samples a call.
    fn drain(feed: &mut UsbFeed, gain: Option<f32>, limit: usize) -> Vec<i32> {
        let mut out = Vec::new();
        while !feed.ended() {
            feed.pump(gain, |words| {
                let n = words.len().min(limit);
                out.extend_from_slice(&words[..n]);
                n
            })
            .unwrap();
        }
        out
    }

    fn justified(samples: &[i32], bits: u16) -> Vec<i32> {
        samples.iter().map(|&s| justify(s, bits as u8)).collect()
    }

    #[test]
    fn every_bit_reaches_each_slot_size_with_a_short_last_block() {
        for (bits, slots) in [(16u16, &[2u8, 3, 4][..]), (24, &[3, 4][..])] {
            let source = ramp(bits, 2_500);
            let mut feed = UsbFeed::new(slot(wav(1, bits, &source), 0, 0), 32).unwrap();
            let words = drain(&mut feed, None, 778);
            assert_eq!(words, justified(&source, bits), "{bits}-bit");
            for &size in slots {
                let mut bytes = Vec::new();
                assert!(pack(&words, size, &mut bytes));
                assert_eq!(unpack(&bytes, size).unwrap(), words, "{bits} in {size}");
            }
        }
    }

    #[test]
    fn cue_range_and_seek_keep_exact_frames() {
        for bits in [16u16, 24] {
            let source = ramp(bits, 4_800); // 100 ms
            let want = justified(&source, bits);
            let mut feed = UsbFeed::new(slot(wav(1, bits, &source), 10, 90), 32).unwrap();
            assert_eq!(drain(&mut feed, None, usize::MAX), want[960..8_640]);
            feed.seek(25).unwrap(); // 35 ms into the file
            assert_eq!(drain(&mut feed, None, usize::MAX), want[3_360..8_640]);
        }
    }

    #[test]
    fn a_new_stream_resumes_from_what_was_heard() {
        let source = ramp(24, 4_800);
        let mut feed = UsbFeed::new(slot(wav(1, 24, &source), 0, 0), 32).unwrap();
        feed.pump(None, |words| words.len()).unwrap();
        feed.heard(480); // 10 ms
        feed.rewind().unwrap();
        assert_eq!(
            drain(&mut feed, None, usize::MAX),
            justified(&source, 24)[960..]
        );
    }

    #[test]
    fn gapless_songs_join_exactly_and_count_once_heard() {
        let first = ramp(16, 1_500);
        let second = ramp(16, 700);
        let mut feed = UsbFeed::new(slot(wav(1, 16, &first), 0, 0), 16).unwrap();
        assert!(!feed.queue_next(slot(wav(1, 24, &ramp(24, 100)), 0, 0)));
        assert!(feed.queue_next(slot(wav(1, 16, &second), 0, 0)));
        let mut want = justified(&first, 16);
        want.extend(justified(&second, 16));
        assert_eq!(drain(&mut feed, None, usize::MAX), want);
        assert_eq!(feed.handback_ms(), None);
        feed.heard(1_499);
        assert_eq!(feed.step(0).transitions, 0);
        feed.heard(1_500);
        assert_eq!(feed.step(0).transitions, 1);
        assert!(feed.handback_ms().is_some());
    }

    #[test]
    fn float_and_32_bit_files_are_refused() {
        for (tag, bits) in [(1u16, 32u16), (3, 32)] {
            let file = wav(tag, bits, &[0; 20]);
            assert!(UsbFeed::new(slot(file, 0, 0), 32).is_err());
        }
    }

    #[test]
    fn software_volume_leaves_unity_alone_and_mutes_fully() {
        let original = justified(&ramp(24, 512), 24);
        for (gain, same) in [(1.0, true), (0.0, false), (f32::NAN, false)] {
            let mut block = original.clone();
            SoftwareVolume::new(24).apply(&mut block, gain);
            if same {
                assert_eq!(block, original);
            } else {
                assert!(block.iter().all(|&s| s == 0));
            }
        }
    }

    #[test]
    fn software_volume_scales_to_the_dac_step() {
        for bits in [16u8, 24] {
            let mut block = vec![1 << 30; 256];
            SoftwareVolume::new(bits).apply(&mut block, 0.5);
            let step = 1_i32 << (32 - bits);
            for s in block {
                assert_eq!(s % step, 0, "{bits}");
                assert!((s - (1 << 29)).abs() <= 2 * step, "{bits}: {s}");
            }
        }
    }
}
