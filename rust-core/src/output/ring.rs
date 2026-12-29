//! Lock-free single-producer single-consumer (SPSC) `f32` audio ring buffer.
//!
//! Designed for real-time audio callbacks: `push` and `pop` perform zero locks,
//! zero blocking syscalls, and zero heap allocations. Samples are stored as
//! `AtomicU32` bit-patterns with `Ordering::Relaxed` so concurrent control-thread
//! flushes cannot cause Rust data races or undefined behavior while compiling to
//! plain scalar loads/stores on ARM and x86.

use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, AtomicUsize, Ordering};

/// Lock-free SPSC ring buffer holding interleaved `f32` PCM samples.
pub struct AudioRing {
    /// Sample storage; length is always a power of two.
    storage: Box<[AtomicU32]>,
    /// Bitmask equal to `storage.len() - 1`.
    mask: usize,
    /// Number of interleaved channels per frame (always >= 1).
    channels: usize,
    /// Monotonically increasing producer cursor (sample units, wrapping).
    write_pos: AtomicUsize,
    /// Monotonically increasing consumer cursor (sample units, wrapping).
    read_pos: AtomicUsize,
    /// Count of real-time callback underruns (excluding paused and EOF states).
    underruns: AtomicU64,
    /// When true, `pop` zero-fills output without advancing or counting underruns.
    paused: AtomicBool,
    /// When true, draining past the end zero-fills without counting underruns.
    eof: AtomicBool,
    /// Incremented on every `clear()` so an in-flight `pop` discards stale reads.
    flush_gen: AtomicU64,
}

impl AudioRing {
    /// Creates a new ring buffer able to hold at least `min_frames` frames of
    /// `channels`-wide interleaved `f32` PCM. Internal sample capacity is rounded
    /// up to the next power of two (minimum 2 samples).
    pub fn new(min_frames: usize, channels: usize) -> Self {
        let ch = channels.max(1);
        let min_samples = min_frames.max(1).saturating_mul(ch).max(2);
        let cap_samples = min_samples.next_power_of_two();
        let mut vec = Vec::with_capacity(cap_samples);
        vec.resize_with(cap_samples, || AtomicU32::new(0));
        Self {
            storage: vec.into_boxed_slice(),
            mask: cap_samples - 1,
            channels: ch,
            write_pos: AtomicUsize::new(0),
            read_pos: AtomicUsize::new(0),
            underruns: AtomicU64::new(0),
            paused: AtomicBool::new(false),
            eof: AtomicBool::new(false),
            flush_gen: AtomicU64::new(0),
        }
    }

    /// Number of interleaved channels per audio frame.
    #[inline]
    pub fn channels(&self) -> usize {
        self.channels
    }

    /// Total ring capacity in samples (always a power of two).
    #[inline]
    pub fn capacity_samples(&self) -> usize {
        self.storage.len()
    }

    /// Total ring capacity in whole interleaved frames.
    #[inline]
    pub fn capacity_frames(&self) -> usize {
        self.storage.len() / self.channels
    }

    /// Approximate number of whole frames currently queued for reading.
    #[inline]
    pub fn queued_frames(&self) -> usize {
        self.queued_samples() / self.channels
    }

    /// Approximate number of samples currently queued for reading.
    #[inline]
    pub fn queued_samples(&self) -> usize {
        let w = self.write_pos.load(Ordering::Acquire);
        let r = self.read_pos.load(Ordering::Acquire);
        w.wrapping_sub(r).min(self.storage.len())
    }

    /// Approximate number of whole frames free for writing.
    #[inline]
    pub fn free_frames(&self) -> usize {
        let used = self.queued_samples();
        self.storage.len().saturating_sub(used) / self.channels
    }

    /// Total number of underruns observed while unpaused and not at EOF.
    #[inline]
    pub fn underruns(&self) -> u64 {
        self.underruns.load(Ordering::Relaxed)
    }

    /// Resets the underrun counter to zero.
    #[inline]
    pub fn reset_underruns(&self) {
        self.underruns.store(0, Ordering::Relaxed);
    }

    /// Returns whether the consumer side is currently paused.
    #[inline]
    pub fn is_paused(&self) -> bool {
        self.paused.load(Ordering::Acquire)
    }

    /// Pauses or resumes draining. While paused, `pop` outputs silence without
    /// advancing `read_pos` or incrementing `underruns`.
    #[inline]
    pub fn set_paused(&self, paused: bool) {
        self.paused.store(paused, Ordering::Release);
    }

    /// Returns whether the producer has marked end-of-stream.
    #[inline]
    pub fn is_eof(&self) -> bool {
        self.eof.load(Ordering::Acquire)
    }

    /// Marks end-of-stream so draining silence at the tail does not count as an underrun.
    #[inline]
    pub fn set_eof(&self, eof: bool) {
        self.eof.store(eof, Ordering::Release);
    }

    /// Returns the monotonic flush generation counter.
    #[inline]
    pub fn flush_gen(&self) -> u64 {
        self.flush_gen.load(Ordering::Acquire)
    }

    /// Drops all queued samples and resets EOF state without locking or allocating.
    ///
    /// Safe to invoke alongside an active real-time `pop`: bumping `flush_gen`
    /// causes any overlapping `pop` to zero-fill its output and skip advancing
    /// `read_pos` past the cleared position.
    pub fn clear(&self) {
        self.flush_gen.fetch_add(1, Ordering::AcqRel);
        let w = self.write_pos.load(Ordering::Acquire);
        self.read_pos.store(w, Ordering::Release);
        self.eof.store(false, Ordering::Release);
    }

    /// Pushes as many whole interleaved frames as fit from `samples`.
    ///
    /// Trailing partial-frame samples (when `samples.len()` is not a multiple of
    /// `channels`) are ignored so the buffer never stores torn frames.
    /// Returns the number of **samples** actually written.
    pub fn push(&self, samples: &[f32]) -> usize {
        let aligned_len = (samples.len() / self.channels) * self.channels;
        if aligned_len == 0 {
            return 0;
        }

        let w = self.write_pos.load(Ordering::Relaxed);
        let r = self.read_pos.load(Ordering::Acquire);
        let cap = self.storage.len();
        let used = w.wrapping_sub(r).min(cap);
        let free_aligned = ((cap - used) / self.channels) * self.channels;
        let to_write = aligned_len.min(free_aligned);
        if to_write == 0 {
            return 0;
        }

        let start = w & self.mask;
        let first = to_write.min(cap - start);
        let second = to_write - first;

        for (slot, &val) in self.storage[start..start + first]
            .iter()
            .zip(&samples[..first])
        {
            slot.store(val.to_bits(), Ordering::Relaxed);
        }
        if second > 0 {
            for (slot, &val) in self.storage[..second].iter().zip(&samples[first..to_write]) {
                slot.store(val.to_bits(), Ordering::Relaxed);
            }
        }

        self.write_pos
            .store(w.wrapping_add(to_write), Ordering::Release);
        to_write
    }

    /// Pops up to `out.len()` samples into `out`, zero-filling any remainder.
    ///
    /// - When paused: fills `out` with `0.0`, does not advance `read_pos`, does
    ///   not record an underrun, and returns `0`.
    /// - When fewer samples than `out.len()` are available: copies what exists,
    ///   zero-fills the tail, and increments `underruns` **only** if not at EOF
    ///   and not concurrently flushed.
    /// - Returns the number of real samples copied from the ring.
    pub fn pop(&self, out: &mut [f32]) -> usize {
        if out.is_empty() {
            return 0;
        }
        if self.paused.load(Ordering::Acquire) {
            out.fill(0.0);
            return 0;
        }

        let gen_before = self.flush_gen.load(Ordering::Acquire);
        let r = self.read_pos.load(Ordering::Acquire);
        let w = self.write_pos.load(Ordering::Acquire);
        let cap = self.storage.len();
        let avail = w.wrapping_sub(r).min(cap);
        let to_read = out.len().min(avail);

        if to_read > 0 {
            let start = r & self.mask;
            let first = to_read.min(cap - start);
            let second = to_read - first;

            for (dst, slot) in out[..first]
                .iter_mut()
                .zip(&self.storage[start..start + first])
            {
                *dst = f32::from_bits(slot.load(Ordering::Relaxed));
            }
            if second > 0 {
                for (dst, slot) in out[first..to_read].iter_mut().zip(&self.storage[..second]) {
                    *dst = f32::from_bits(slot.load(Ordering::Relaxed));
                }
            }
        }

        // If `clear()` ran concurrently, discard copied samples cleanly.
        if self.flush_gen.load(Ordering::Acquire) != gen_before {
            out.fill(0.0);
            return 0;
        }

        if to_read > 0
            && self
                .read_pos
                .compare_exchange(
                    r,
                    r.wrapping_add(to_read),
                    Ordering::Release,
                    Ordering::Relaxed,
                )
                .is_err()
        {
            out.fill(0.0);
            return 0;
        }

        if to_read < out.len() {
            out[to_read..].fill(0.0);
            if !self.paused.load(Ordering::Acquire) && !self.eof.load(Ordering::Acquire) {
                self.underruns.fetch_add(1, Ordering::Relaxed);
            }
        }

        to_read
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Arc;
    use std::thread;

    #[test]
    fn capacity_samples_is_power_of_two() {
        let ring = AudioRing::new(500, 2);
        assert!(ring.capacity_samples().is_power_of_two());
        assert_eq!(ring.capacity_samples(), 1024);
        assert_eq!(ring.capacity_frames(), 512);
        assert_eq!(ring.queued_frames(), 0);
        assert_eq!(ring.free_frames(), 512);
    }

    #[test]
    fn push_pop_wraparound_and_partial_frame_guard() {
        let ring = AudioRing::new(4, 2); // 8 samples (4 stereo frames)
        assert_eq!(ring.capacity_samples(), 8);

        // Trailing partial-frame sample (7th value) must be ignored.
        let written = ring.push(&[1.0, -1.0, 2.0, -2.0, 3.0, -3.0, 99.0]);
        assert_eq!(written, 6);
        assert_eq!(ring.queued_frames(), 3);
        assert_eq!(ring.free_frames(), 1);

        let mut out = [0.0f32; 4];
        assert_eq!(ring.pop(&mut out), 4);
        assert_eq!(out, [1.0, -1.0, 2.0, -2.0]);
        assert_eq!(ring.queued_frames(), 1);

        // Push across the wrap boundary; only 3 frames fit.
        let written = ring.push(&[4.0, -4.0, 5.0, -5.0, 6.0, -6.0, 7.0, -7.0]);
        assert_eq!(written, 6);
        assert_eq!(ring.queued_frames(), 4);
        assert_eq!(ring.free_frames(), 0);

        let mut all = [0.0f32; 8];
        assert_eq!(ring.pop(&mut all), 8);
        assert_eq!(all, [3.0, -3.0, 4.0, -4.0, 5.0, -5.0, 6.0, -6.0]);
        assert_eq!(ring.underruns(), 0);
    }

    #[test]
    fn pause_zero_fills_without_underrun_and_preserves_data() {
        let ring = AudioRing::new(8, 2);
        assert_eq!(ring.push(&[0.25, -0.25, 0.5, -0.5]), 4);

        ring.set_paused(true);
        let mut out = [1.0f32; 6];
        assert_eq!(ring.pop(&mut out), 0);
        assert_eq!(out, [0.0; 6]);
        assert_eq!(ring.underruns(), 0);
        assert_eq!(ring.queued_frames(), 2);

        ring.set_paused(false);
        let mut out2 = [0.0f32; 4];
        assert_eq!(ring.pop(&mut out2), 4);
        assert_eq!(out2, [0.25, -0.25, 0.5, -0.5]);
        assert_eq!(ring.underruns(), 0);
    }

    #[test]
    fn partial_pop_records_underrun_only_when_not_eof() {
        let ring = AudioRing::new(8, 2);
        assert_eq!(ring.push(&[0.1, 0.2]), 2);

        let mut out = [9.0f32; 6];
        assert_eq!(ring.pop(&mut out), 2);
        assert_eq!(out, [0.1, 0.2, 0.0, 0.0, 0.0, 0.0]);
        assert_eq!(ring.underruns(), 1);

        // At EOF, tail zero-fill must NOT count as an underrun.
        assert_eq!(ring.push(&[0.3, 0.4]), 2);
        ring.set_eof(true);
        let mut out2 = [9.0f32; 6];
        assert_eq!(ring.pop(&mut out2), 2);
        assert_eq!(out2, [0.3, 0.4, 0.0, 0.0, 0.0, 0.0]);
        assert_eq!(ring.underruns(), 1);

        ring.clear();
        assert!(!ring.is_eof());
        assert_eq!(ring.queued_frames(), 0);
        assert_eq!(ring.free_frames(), ring.capacity_frames());
    }

    #[test]
    fn non_power_of_two_channels_never_tear_frames() {
        let ring = AudioRing::new(5, 3); // 15 -> 16 samples -> 5 whole 3ch frames
        assert_eq!(ring.capacity_samples(), 16);
        assert_eq!(ring.capacity_frames(), 5);

        let input: Vec<f32> = (0..18).map(|i| i as f32).collect();
        assert_eq!(ring.push(&input), 15);
        assert_eq!(ring.queued_frames(), 5);
        assert_eq!(ring.free_frames(), 0);

        let mut out = [0.0f32; 9];
        assert_eq!(ring.pop(&mut out), 9);
        assert_eq!(out, [0.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0]);

        assert_eq!(ring.push(&[15.0, 16.0, 17.0, 18.0, 19.0, 20.0]), 6);
        let mut tail = [0.0f32; 12];
        assert_eq!(ring.pop(&mut tail), 12);
        assert_eq!(
            tail,
            [9.0, 10.0, 11.0, 12.0, 13.0, 14.0, 15.0, 16.0, 17.0, 18.0, 19.0, 20.0]
        );
    }

    #[test]
    fn multithreaded_spsc_preserves_every_sample_in_order() {
        let ring = Arc::new(AudioRing::new(1_024, 2));
        let total_frames: usize = 200_000;
        let total_samples = total_frames * 2;

        let producer_ring = Arc::clone(&ring);
        let producer = thread::spawn(move || {
            let mut next = 0usize;
            let mut batch = Vec::with_capacity(256);
            while next < total_samples {
                let n = (total_samples - next).min(194); // odd frame count (97 frames)
                batch.clear();
                for i in 0..n {
                    batch.push((next + i) as f32);
                }
                let pushed = producer_ring.push(&batch);
                next += pushed;
                if pushed == 0 {
                    thread::yield_now();
                }
            }
            producer_ring.set_eof(true);
        });

        let mut received = 0usize;
        let chunk_sizes = [74usize, 128, 256, 314, 62]; // even (stereo-aligned)
        let mut step = 0usize;
        let mut buf = vec![0.0f32; 512];
        while received < total_samples {
            let want = chunk_sizes[step % chunk_sizes.len()].min(total_samples - received);
            step += 1;
            let got = ring.pop(&mut buf[..want]);
            for (i, &sample) in buf[..got].iter().enumerate() {
                assert_eq!(
                    sample,
                    (received + i) as f32,
                    "sample mismatch at index {}",
                    received + i
                );
            }
            received += got;
            if got == 0 {
                thread::yield_now();
            }
        }

        producer.join().unwrap();
        assert_eq!(received, total_samples);
        assert_eq!(ring.queued_frames(), 0);
    }
}
