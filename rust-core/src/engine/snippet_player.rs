//! Short managed-output previews. Decode once, then feed a bounded ring from RAM.
//! The worker owns the sink until it pauses and flushes it for the next slice.

use crate::api::PlayerError;
use crate::decode::DecodeSession;
use crate::output::{open_best_output, AudioOutputConfig, AudioOutputSink, AudioRing};
use serde_json::json;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::{self, JoinHandle};
use std::time::Duration;

type Sink = Box<dyn AudioOutputSink>;
type Factory = Arc<dyn Fn(AudioOutputConfig) -> Result<Sink, PlayerError> + Send + Sync>;
type Stereo = [f32; 2];

fn invalid(msg: &str) -> PlayerError {
    PlayerError::Decode { msg: msg.into() }
}

fn frames(ms: u64, rate: u32) -> usize {
    (ms * u64::from(rate) / 1000) as usize
}

fn stereo(frame: &[f32]) -> Stereo {
    match frame {
        [mono] => [*mono; 2],
        [l, r] => [*l, *r],
        // Keep front-channel separation and mix the remaining channels into
        // both sides. Normalize so correlated channels cannot clip.
        [l, r, rest @ ..] => {
            let center = rest.iter().sum::<f32>() * 0.5;
            let weight = 1.0 + rest.len() as f32 * 0.5;
            [(l + center) / weight, (r + center) / weight]
        }
        [] => unreachable!(),
    }
}

struct Window {
    rate: u32,
    pcm: Arc<Vec<Stereo>>,
    offset_ms: u64,
    duration_ms: u64,
}

impl Window {
    fn decode(
        mut session: DecodeSession,
        start_ms: u64,
        window_ms: u64,
        skip: bool,
    ) -> Result<Self, PlayerError> {
        let format = session.format();
        let rate = format.sample_rate;
        let channels = usize::from(format.channels);
        // Also bound allocations on malformed input and 32-bit devices.
        if rate == 0 || rate > 768_000 || channels == 0 || window_ms == 0 {
            return Err(invalid("Invalid snippet format or duration"));
        }
        if start_ms > 0 {
            session.set_range_ms(start_ms, None)?;
        }
        let limit = frames(window_ms.min(35_000), rate);
        let scan = if skip { frames(12_000, rate) } else { 0 };
        let mut pcm = Vec::new();
        pcm.try_reserve_exact(limit)
            .map_err(|_| invalid("Snippet is too large for memory"))?;
        let mut buf = vec![0.0; 2048 * channels];
        let mut scanned = 0;
        let mut offset = 0;
        // Retain the original window if the entire scan is below threshold.
        'decode: loop {
            let n = session.read_f32_into(&mut buf)?;
            if n == 0 {
                break;
            }
            for frame in buf[..n * channels].chunks_exact(channels) {
                let sample = stereo(frame);
                if scanned < scan {
                    if sample.iter().any(|s| s.abs() >= 0.015) {
                        offset = scanned;
                        pcm.clear();
                        scanned = scan;
                    } else {
                        scanned += 1;
                    }
                }
                if pcm.len() < limit {
                    pcm.push(sample);
                }
                if scanned >= scan && pcm.len() == limit {
                    break 'decode;
                }
            }
        }
        if pcm.is_empty() {
            return Err(invalid("No audio at the requested start"));
        }
        Ok(Self {
            rate,
            pcm: Arc::new(pcm),
            offset_ms: start_ms.saturating_add(offset as u64 * 1000 / u64::from(rate)),
            duration_ms: format.duration_ms.unwrap_or_default(),
        })
    }

    fn loaded_ms(&self) -> u64 {
        (self.pcm.len() as u64 * 1000).div_ceil(u64::from(self.rate))
    }

    fn slice(&self, start: u64, end: u64) -> Result<Slice, PlayerError> {
        if start >= end || end > self.loaded_ms() {
            return Err(invalid("Slice outside the loaded window"));
        }
        let first = frames(start, self.rate);
        let last = frames(end, self.rate).min(self.pcm.len());
        if first >= last {
            return Err(invalid("Empty snippet"));
        }
        let length = last - first;
        let fade_ms = if end - start <= 100 { 2 } else { 5 };
        Ok(Slice {
            pcm: self.pcm.clone(),
            first,
            length,
            fade: frames(fade_ms, self.rate).min(length / 2),
            rate: self.rate,
        })
    }
}

struct Slice {
    pcm: Arc<Vec<Stereo>>,
    first: usize,
    length: usize,
    fade: usize,
    rate: u32,
}

impl Slice {
    fn sample(&self, i: usize) -> Stereo {
        if i >= self.length {
            return [0.0; 2];
        }
        let frame = self.pcm[self.first + i];
        let edge = i.min(self.length - 1 - i);
        if edge < self.fade {
            let gain = edge as f32 / self.fade as f32;
            frame.map(|v| v * gain)
        } else {
            frame
        }
    }

    fn pcm16(&self) -> Vec<u8> {
        let size = (self.length + frames(50, self.rate)) * 4;
        let mut bytes = Vec::with_capacity(size);
        for i in 0..self.length {
            for value in self.sample(i) {
                let word = (value * 32768.0).round() as i16;
                bytes.extend_from_slice(&word.to_le_bytes());
            }
        }
        bytes.resize(size, 0);
        bytes
    }

    fn total(&self) -> usize {
        self.length + frames(60, self.rate)
    }

    fn feed(&self, ring: &AudioRing, offset: usize) -> usize {
        let mut block = [0.0; 4096];
        let count = ring
            .free_frames()
            .min(self.total() - offset)
            .min(block.len() / 2);
        for (i, frame) in block[..count * 2]
            .as_chunks_mut::<2>()
            .0
            .iter_mut()
            .enumerate()
        {
            frame.copy_from_slice(&self.sample(offset + i));
        }
        let sent = offset + ring.push(&block[..count * 2]) / 2;
        if sent == self.total() {
            ring.set_eof(true);
        }
        sent
    }

    fn render(
        self,
        mut sink: Sink,
        base: u64,
        mut sent: usize,
        progress: Arc<Progress>,
    ) -> Result<Sink, PlayerError> {
        let ring = sink.ring();
        while !progress.cancel.load(Ordering::Acquire) {
            if sink.is_disconnected() {
                let _ = sink.stop();
                return Err(PlayerError::Output {
                    msg: "Snippet output disconnected".into(),
                });
            }
            if sent < self.total() && ring.free_frames() > 0 {
                sent = self.feed(&ring, sent);
            }
            // AAudio also counts underrun silence. Require the final block to
            // leave the ring as well as the full frame delta, including padding.
            let played = sink.frames_played().saturating_sub(base);
            let consumed = sent.saturating_sub(ring.queued_frames()) as u64;
            let heard = played.min(consumed);
            progress.frames.store(heard, Ordering::Release);
            if heard >= self.total() as u64 {
                break;
            }
            if sent == self.total() || ring.free_frames() == 0 {
                thread::park_timeout(Duration::from_millis(2));
            }
        }
        sink.pause()?;
        sink.flush()?;
        Ok(sink)
    }
}

#[derive(Default)]
struct Progress {
    cancel: AtomicBool,
    frames: AtomicU64,
}

pub(crate) struct SnippetPlayer {
    factory: Factory,
    generation: u64,
    window: Option<Window>,
    idle: Option<Sink>,
    worker: Option<JoinHandle<Result<Sink, PlayerError>>>,
    progress: Arc<Progress>,
    start: u64,
    end: u64,
    error: Option<String>,
}

impl Default for SnippetPlayer {
    fn default() -> Self {
        Self {
            factory: Arc::new(open_best_output),
            generation: 0,
            window: None,
            idle: None,
            worker: None,
            progress: Arc::default(),
            start: 0,
            end: 0,
            error: None,
        }
    }
}

impl SnippetPlayer {
    fn open(factory: &Factory, rate: u32) -> Result<Sink, PlayerError> {
        let sink = factory(AudioOutputConfig::new(rate, 2))?;
        let facts = sink.granted_facts();
        if facts.sample_rate != rate || facts.channels != 2 {
            return Err(PlayerError::Output {
                msg: "Incompatible snippet output format".into(),
            });
        }
        Ok(sink)
    }

    pub fn prepare_file(
        player: &Mutex<Self>,
        path: &str,
        start_ms: u64,
        window_ms: u64,
        skip: bool,
    ) -> Result<String, PlayerError> {
        Self::prepare(player, || {
            Window::decode(DecodeSession::open_path(path)?, start_ms, window_ms, skip)
        })
    }

    fn prepare(
        player: &Mutex<Self>,
        decode: impl FnOnce() -> Result<Window, PlayerError>,
    ) -> Result<String, PlayerError> {
        let (generation, factory) = {
            let mut state = player.lock().unwrap();
            state.generation = state.generation.wrapping_add(1);
            (state.generation, state.factory.clone())
        };
        // File I/O, decoding and device setup must leave stop/status available.
        let prepared = decode().map(|window| {
            let info = json!({
                "sample_rate": window.rate,
                "channels": 2u16,
                "loaded_ms": window.loaded_ms(),
                "audible_offset_ms": window.offset_ms,
                "track_duration_ms": window.duration_ms,
            })
            .to_string();
            // Keep PCM for fallback even if warming the output fails.
            let idle = Self::open(&factory, window.rate).ok();
            (window, idle, info)
        });
        let mut state = player.lock().unwrap();
        if state.generation != generation {
            return Err(invalid("Snippet preparation superseded"));
        }
        state.clear();
        let (window, idle, info) = prepared.inspect_err(|e| state.error = Some(e.to_string()))?;
        state.idle = idle;
        state.window = Some(window);
        Ok(info)
    }

    fn slice(&self, start: u64, end: u64) -> Result<Slice, PlayerError> {
        self.window
            .as_ref()
            .ok_or_else(|| invalid("No snippet prepared"))?
            .slice(start, end)
    }

    pub fn slice_pcm16_bytes(&mut self, start: u64, end: u64) -> Result<Vec<u8>, PlayerError> {
        self.slice(start, end)
            .map(|s| s.pcm16())
            .inspect_err(|e| self.error = Some(e.to_string()))
    }

    pub fn play_slice(&mut self, start: u64, end: u64) -> Result<(), PlayerError> {
        self.stop();
        self.error = None;
        self.start_slice(start, end)
            .inspect_err(|e| self.error = Some(e.to_string()))
    }

    fn start_slice(&mut self, start: u64, end: u64) -> Result<(), PlayerError> {
        let slice = self.slice(start, end)?;
        let mut sink = match self.idle.take() {
            Some(s) if !s.is_disconnected() => s,
            _ => Self::open(&self.factory, slice.rate)?,
        };
        let ring = sink.ring();
        ring.clear();
        // Prime before requesting callbacks. Even a delayed worker start
        // cannot introduce a gap in a short clip or its silence padding.
        let mut sent = 0;
        while sent < slice.total() && ring.free_frames() > 0 {
            sent = slice.feed(&ring, sent);
        }
        let base = sink.frames_played();
        sink.start()?;
        let progress = Arc::new(Progress::default());
        let worker_progress = progress.clone();
        let worker = thread::Builder::new()
            .name("dazzit-snippet".into())
            .spawn(move || slice.render(sink, base, sent, worker_progress))
            .map_err(|e| PlayerError::Output { msg: e.to_string() })?;
        self.start = start;
        self.end = end;
        self.progress = progress;
        self.worker = Some(worker);
        Ok(())
    }

    pub fn stop(&mut self) {
        if let Some(worker) = self.worker.take() {
            self.progress.cancel.store(true, Ordering::Release);
            worker.thread().unpark();
            match worker.join() {
                Ok(Ok(sink)) => self.idle = Some(sink),
                Ok(Err(e)) => self.error = Some(e.to_string()),
                Err(_) => self.error = Some("Snippet worker failed".into()),
            }
        }
    }

    pub fn clear(&mut self) {
        self.generation = self.generation.wrapping_add(1);
        self.stop();
        if let Some(mut sink) = self.idle.take() {
            let _ = sink.stop();
        }
        self.window = None;
        self.start = 0;
        self.end = 0;
        self.error = None;
        self.progress = Arc::default();
    }

    pub fn status_json(&mut self) -> String {
        if self.worker.as_ref().is_some_and(JoinHandle::is_finished) {
            self.stop();
        }
        let mut position = self.start;
        if let Some(w) = &self.window {
            position += self.progress.frames.load(Ordering::Acquire) * 1000 / u64::from(w.rate);
        }
        json!({
            "playing": self.worker.is_some(),
            "ready": self.window.is_some(),
            "position_ms": position.min(self.end),
            "slice_start_ms": self.start,
            "slice_end_ms": self.end,
            "loaded_ms": self.window.as_ref().map_or(0, Window::loaded_ms),
            "last_error": self.error,
        })
        .to_string()
    }
}

impl Drop for SnippetPlayer {
    fn drop(&mut self) {
        self.clear();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::output::{GrantedOutputFacts, MockAudioSink};
    use std::io::Cursor;
    use std::sync::atomic::AtomicUsize;
    use std::time::Instant;

    fn mono(silent: usize, audible: usize) -> DecodeSession {
        let rate = 16_000u32;
        let size = ((silent + audible) * 2) as u32;
        let mut wav = b"RIFF".to_vec();
        wav.extend((36 + size).to_le_bytes());
        wav.extend(b"WAVEfmt \x10\0\0\0\x01\0\x01\0");
        wav.extend(rate.to_le_bytes());
        wav.extend((rate * 2).to_le_bytes());
        wav.extend(b"\x02\0\x10\0data");
        wav.extend(size.to_le_bytes());
        wav.resize(44 + silent * 2, 0);
        for _ in 0..audible {
            wav.extend(16384i16.to_le_bytes());
        }
        DecodeSession::from_source(Box::new(Cursor::new(wav)), Some("wav")).unwrap()
    }

    #[test]
    fn preparation_leaves_controls_available_and_respects_newer_requests() {
        let player = Mutex::new(SnippetPlayer::default());
        let decode = || Window::decode(mono(0, 1600), 0, 100, false);
        let stale = SnippetPlayer::prepare(&player, || {
            let mut state = player.try_lock().expect("decode must not hold the lock");
            state.stop();
            state.clear();
            drop(state);
            decode()
        });
        assert!(stale.is_err());
        assert!(player.lock().unwrap().window.is_none());

        let stale = SnippetPlayer::prepare(&player, || {
            SnippetPlayer::prepare(&player, decode)?;
            Err(invalid("stale failure"))
        });
        assert!(stale.is_err());
        let state = player.lock().unwrap();
        assert_eq!(state.window.as_ref().unwrap().loaded_ms(), 100);
        assert!(state.error.is_none());
    }

    #[test]
    fn scan_is_relative_sample_accurate_and_bounded() {
        let audio = Window::decode(mono(3201, 1600), 100, 100, true).unwrap();
        assert_eq!(audio.offset_ms, 200);
        assert_eq!(audio.pcm.len(), 1600);
        assert!(audio.pcm.iter().all(|&s| s == [0.5; 2]));
        let raw = Window::decode(mono(3201, 1600), 100, 100, false).unwrap();
        assert_eq!(raw.offset_ms, 100);
        assert_eq!(raw.pcm[0], [0.0; 2]);
        let quiet = Window::decode(mono(192_000, 1600), 0, 10, true).unwrap();
        assert_eq!(quiet.offset_ms, 0);
        assert_eq!(quiet.pcm.len(), 160);
        assert_eq!(quiet.pcm[0], [0.0; 2]);
        let capped = Window::decode(mono(0, 600_000), 0, u64::MAX, false).unwrap();
        assert_eq!(capped.loaded_ms(), 35_000);
        assert_eq!(stereo(&[0.0, 0.0, 1.0, 0.0]), [0.25, 0.25]);
    }

    // The test independently advances callback consumption and hardware playback.
    struct ManualSink {
        mock: MockAudioSink,
        clock: Arc<AtomicU64>,
        unplugged: Arc<AtomicBool>,
    }

    impl AudioOutputSink for ManualSink {
        fn start(&mut self) -> Result<(), PlayerError> {
            self.mock.start()
        }
        fn pause(&mut self) -> Result<(), PlayerError> {
            self.mock.pause()
        }
        fn resume(&mut self) -> Result<(), PlayerError> {
            self.mock.resume()
        }
        fn flush(&mut self) -> Result<(), PlayerError> {
            self.mock.flush()
        }
        fn stop(&mut self) -> Result<(), PlayerError> {
            self.mock.stop()
        }
        fn ring(&self) -> Arc<AudioRing> {
            self.mock.ring()
        }
        fn granted_facts(&self) -> GrantedOutputFacts {
            self.mock.granted_facts()
        }
        fn underrun_count(&self) -> u32 {
            self.mock.underrun_count()
        }
        fn frames_played(&self) -> u64 {
            self.clock.load(Ordering::Acquire)
        }
        fn is_disconnected(&self) -> bool {
            self.unplugged.load(Ordering::Acquire)
        }
    }

    fn finished(player: &mut SnippetPlayer) -> serde_json::Value {
        let deadline = Instant::now() + Duration::from_secs(2);
        loop {
            let state: serde_json::Value = serde_json::from_str(&player.status_json()).unwrap();
            if state["playing"] == false {
                return state;
            }
            assert!(Instant::now() < deadline);
            thread::sleep(Duration::from_millis(1));
        }
    }

    #[test]
    fn exact_lengths_wait_for_rendered_tail_and_reuse_sink() {
        let clock = Arc::new(AtomicU64::new(400));
        let unplugged = Arc::new(AtomicBool::new(false));
        let opens = Arc::new(AtomicUsize::new(0));
        let mut player = SnippetPlayer::default();
        let (tx, rx) = std::sync::mpsc::channel();
        player.factory = Arc::new({
            let clock = clock.clone();
            let opens = opens.clone();
            let unplugged = unplugged.clone();
            move |cfg| {
                opens.fetch_add(1, Ordering::Relaxed);
                let mock = MockAudioSink::new(cfg);
                tx.send(mock.ring()).unwrap();
                Ok(Box::new(ManualSink {
                    mock,
                    clock: clock.clone(),
                    unplugged: unplugged.clone(),
                }))
            }
        });
        player.window = Some(Window {
            rate: 48_000,
            pcm: Arc::new(vec![[0.5, -0.5]; 48_000 * 31]),
            offset_ms: 0,
            duration_ms: 31_000,
        });
        player.play_slice(0, 30_000).unwrap();
        let ring = rx.recv().unwrap();
        player.stop();
        assert_eq!(ring.queued_frames(), 0);
        player.play_slice(0, 30_000).unwrap();
        player.play_slice(0, 10).unwrap();
        assert!(ring.is_eof());
        assert_eq!(ring.queued_frames(), 480 + 2880);
        player.stop();
        for duration in [10, 100, 1_000, 15_000, 20_000, 30_000] {
            let len = duration as usize * 48;
            let total = len + 2880;
            let base = clock.load(Ordering::Acquire);
            player.play_slice(100, 100 + duration).unwrap();
            let mut rendered = Vec::new();
            let deadline = Instant::now() + Duration::from_secs(5);
            while !ring.is_eof() || ring.queued_frames() > 0 {
                assert!(Instant::now() < deadline);
                let n = ring.queued_samples();
                if n == 0 {
                    thread::sleep(Duration::from_millis(1));
                    continue;
                }
                let offset = rendered.len();
                rendered.resize(offset + n, 0.0);
                assert_eq!(ring.pop(&mut rendered[offset..]), n);
            }
            assert_eq!(rendered.len(), total * 2);
            assert_eq!(rendered[0], 0.0);
            assert_eq!(rendered[len * 2 - 1], 0.0);
            assert!(rendered[len * 2..].iter().all(|&s| s == 0.0));
            assert_eq!(rendered[len], 0.5);
            let fade = if duration <= 100 { 96 } else { 240 };
            assert_eq!(rendered[fade * 2], 0.5);
            assert!(rendered[fade * 2 - 2] < 0.5);
            clock.store(base + total as u64 - 1, Ordering::Release);
            thread::sleep(Duration::from_millis(if duration == 10 { 90 } else { 5 }));
            assert!(player.status_json().contains("\"playing\":true"));
            clock.fetch_add(1, Ordering::Release);
            let end = finished(&mut player);
            assert_eq!(end["position_ms"], 100 + duration);
            assert_eq!(end["slice_start_ms"], 100);
            assert_eq!(end["slice_end_ms"], 100 + duration);
            assert!(end["last_error"].is_null());
            let pcm = player.slice_pcm16_bytes(100, 100 + duration).unwrap();
            assert_eq!(pcm.len(), (len + 2400) * 4);
            assert_eq!(&pcm[len * 2..len * 2 + 4], &[0, 64, 0, 192]);
            assert!(pcm[len * 4..].iter().all(|&v| v == 0));
        }
        assert_eq!(opens.load(Ordering::Relaxed), 1);
        player.play_slice(0, 10).unwrap();
        unplugged.store(true, Ordering::Release);
        assert!(finished(&mut player)["last_error"]
            .as_str()
            .unwrap()
            .contains("disconnected"));
        unplugged.store(false, Ordering::Release);
        player.play_slice(0, 1000).unwrap();
        assert_eq!(opens.load(Ordering::Relaxed), 2);
        player.clear();
        assert!(player.window.is_none());
        assert!(player.idle.is_none());
        assert!(player.worker.is_none());
    }
}
