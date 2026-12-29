//! Lightweight dual-output headphone pre-listen (cue) engine.
//!
//! Runs an independent `DecodeSession` -> `AudioRing` -> `AudioOutputSink`
//! pipeline with only simple inline linear gain scaling (no heavy DSP chain)
//! to keep CPU and battery usage low on constrained DAPs such as the Surfans F20 Pro+.
//!
//! This module never imports or modifies `rust-core/src/fidelity.rs` and never
//! produces a fidelity classification for cue preview output.

use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

use crate::api::PlayerError;
use crate::decode::{DecodeSession, DecodedFormat};
use crate::output::{
    open_best_output, AudioOutputConfig, AudioOutputSink, DirectUsbAudioSink, GrantedOutputFacts,
    OutputBackendKind,
};

const CUE_BLOCK_FRAMES: usize = 1_024;
const CUE_RING_BUFFER_MS: u32 = 400;
const PRODUCER_WAIT_MS: u64 = 10;

fn lock_unpoison<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|e| e.into_inner())
}

fn frames_to_ms(frames: u64, sample_rate: u32) -> u64 {
    let sr = u128::from(sample_rate.max(1));
    ((u128::from(frames) * 1_000) / sr) as u64
}

fn clamp_volume(linear: f32) -> f32 {
    if linear.is_finite() {
        linear.clamp(0.0, 1.0)
    } else {
        0.0
    }
}

/// Output backend family for either main playback or cue pre-listen.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CueRouteKind {
    Aaudio,
    DirectUsb,
}

/// Concrete physical/logical output route target.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CueRouteTarget {
    /// Android audio output (Bluetooth, wired headset, speaker, or USB via Android audio).
    Aaudio { device_id: i32 },
    /// Exclusive direct USB DAC output identified by `usbfs` fd and bus/address topology.
    DirectUsb { usb_fd: i32, bus: u8, address: u8 },
}

impl CueRouteTarget {
    /// Returns the backend kind of this route target.
    pub fn kind(&self) -> CueRouteKind {
        match self {
            Self::Aaudio { .. } => CueRouteKind::Aaudio,
            Self::DirectUsb { .. } => CueRouteKind::DirectUsb,
        }
    }

    /// Returns `true` when both targets resolve to the same physical/logical device.
    ///
    /// - For `Aaudio`: matches when both have the same `device_id > 0`.
    /// - For `DirectUsb`: matches when both share the same non-zero `(bus, address)`
    ///   pair or the same non-negative `usb_fd`.
    pub fn is_same_device(&self, other: &Self) -> bool {
        match (self, other) {
            (Self::Aaudio { device_id: a }, Self::Aaudio { device_id: b }) => *a > 0 && *a == *b,
            (
                Self::DirectUsb {
                    usb_fd: fd_a,
                    bus: bus_a,
                    address: addr_a,
                },
                Self::DirectUsb {
                    usb_fd: fd_b,
                    bus: bus_b,
                    address: addr_b,
                },
            ) => {
                let same_topology =
                    *bus_a == *bus_b && *addr_a == *addr_b && (*bus_a != 0 || *addr_a != 0);
                let same_fd = *fd_a >= 0 && *fd_a == *fd_b;
                same_topology || same_fd
            }
            _ => false,
        }
    }
}

/// All four main + cue output routing combinations.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CueRouteCombo {
    DirectUsbMainAndAaudioCue,
    AaudioMainAndDirectUsbCue,
    DualAaudio,
    DualDirectUsb,
}

impl CueRouteCombo {
    /// Classifies the pairing of `main` and `cue` route targets.
    pub fn classify(main: &CueRouteTarget, cue: &CueRouteTarget) -> Self {
        match (main.kind(), cue.kind()) {
            (CueRouteKind::DirectUsb, CueRouteKind::Aaudio) => Self::DirectUsbMainAndAaudioCue,
            (CueRouteKind::Aaudio, CueRouteKind::DirectUsb) => Self::AaudioMainAndDirectUsbCue,
            (CueRouteKind::Aaudio, CueRouteKind::Aaudio) => Self::DualAaudio,
            (CueRouteKind::DirectUsb, CueRouteKind::DirectUsb) => Self::DualDirectUsb,
        }
    }
}

/// Structured error type for cue preview validation, decode, and output opening.
#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum CuePreviewError {
    #[error("cue preview cannot use the same output device as main playback: {msg}")]
    SameDevice { msg: String },
    #[error("cue preview decode error: {msg}")]
    Decode { msg: String },
    #[error("cue preview output open failed: {msg}")]
    OutputOpenFailed { msg: String },
    #[error("cue preview output error: {msg}")]
    Output { msg: String },
    #[error("cue preview has no loaded track")]
    NotLoaded,
}

/// Validates that `main` and `cue` do not target the same output device and
/// returns the resulting [`CueRouteCombo`].
pub fn validate_cue_routes(
    main: &CueRouteTarget,
    cue: &CueRouteTarget,
) -> Result<CueRouteCombo, CuePreviewError> {
    if main.is_same_device(cue) {
        let msg = match (main, cue) {
            (CueRouteTarget::Aaudio { device_id }, _) => {
                format!("both main and cue target AAudio device_id={device_id}")
            }
            (
                CueRouteTarget::DirectUsb {
                    usb_fd: fd_a,
                    bus: bus_a,
                    address: addr_a,
                },
                CueRouteTarget::DirectUsb {
                    usb_fd: fd_b,
                    bus: bus_b,
                    address: addr_b,
                },
            ) => {
                if *bus_a == *bus_b && *addr_a == *addr_b && (*bus_a != 0 || *addr_a != 0) {
                    format!("both main and cue target DirectUSB bus={bus_a} address={addr_a}")
                } else {
                    format!("both main and cue target DirectUSB fd={fd_a} (cue fd={fd_b})")
                }
            }
            _ => "main and cue targets match".into(),
        };
        return Err(CuePreviewError::SameDevice { msg });
    }
    Ok(CueRouteCombo::classify(main, cue))
}

/// Transport state of [`CuePreviewEngine`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CuePlaybackState {
    Stopped,
    Playing,
    Paused,
}

/// Factual runtime snapshot for the cue pre-listen controller.
#[derive(Debug, Clone, PartialEq)]
pub struct CuePreviewStatus {
    pub state: CuePlaybackState,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub volume_linear: f32,
    pub main_route: Option<CueRouteTarget>,
    pub cue_route: Option<CueRouteTarget>,
    pub route_combo: Option<CueRouteCombo>,
    pub granted_facts: Option<GrantedOutputFacts>,
    pub last_error: Option<String>,
    pub is_eof: bool,
    pub underruns: u32,
}

/// Injectable sink factory so Android `AAudio` (with `device_id`) and `DirectUsb`
/// backends can plug into [`CuePreviewEngine`] while host tests use `MockAudioSink`.
pub type CueSinkFactory = Arc<
    dyn Fn(
            &CueRouteTarget,
            AudioOutputConfig,
            Option<&[u8]>,
        ) -> Result<Box<dyn AudioOutputSink>, PlayerError>
        + Send
        + Sync,
>;

/// Builds a lightweight output config tailored for headphone cue pre-listen.
pub fn build_cue_output_config(
    format: DecodedFormat,
    cue_route: &CueRouteTarget,
) -> AudioOutputConfig {
    let mut cfg = AudioOutputConfig::new(format.sample_rate, format.channels);
    cfg.weak_device = true;
    cfg.prefer_exclusive = false;
    cfg.prefer_pcm_i16 = false;
    cfg.ring_buffer_ms = Some(CUE_RING_BUFFER_MS);
    cfg.device_id = match cue_route {
        CueRouteTarget::Aaudio { device_id } if *device_id > 0 => Some(*device_id),
        _ => None,
    };
    cfg
}

struct LoadedTrack {
    cue_usb_descriptors: Option<Vec<u8>>,
    session: DecodeSession,
    format: DecodedFormat,
    duration_ms: u64,
}

struct SeekRequest {
    seq: u64,
    target_ms: u64,
}

struct Mailbox {
    state: CuePlaybackState,
    running: bool,
    paused: bool,
    pending_track: Option<LoadedTrack>,
    main_route: Option<CueRouteTarget>,
    cue_route: Option<CueRouteTarget>,
    route_combo: Option<CueRouteCombo>,
    duration_ms: u64,
    granted_facts: Option<GrantedOutputFacts>,
    last_error: Option<String>,
    pending_seek: Option<SeekRequest>,
    next_seek_seq: u64,
    seek_completed_seq: u64,
    seek_result: Result<u64, CuePreviewError>,
}

struct Shared {
    mailbox: Mutex<Mailbox>,
    cv: Condvar,
    position_ms: AtomicU64,
    volume_bits: AtomicU32,
    is_eof: AtomicBool,
    underruns: AtomicU32,
}

impl Shared {
    fn new() -> Self {
        Self {
            mailbox: Mutex::new(Mailbox {
                state: CuePlaybackState::Stopped,
                running: false,
                paused: true,
                pending_track: None,
                main_route: None,
                cue_route: None,
                route_combo: None,
                duration_ms: 0,
                granted_facts: None,
                last_error: None,
                pending_seek: None,
                next_seek_seq: 1,
                seek_completed_seq: 0,
                seek_result: Ok(0),
            }),
            cv: Condvar::new(),
            position_ms: AtomicU64::new(0),
            volume_bits: AtomicU32::new(1.0f32.to_bits()),
            is_eof: AtomicBool::new(false),
            underruns: AtomicU32::new(0),
        }
    }

    #[inline]
    fn volume_linear(&self) -> f32 {
        f32::from_bits(self.volume_bits.load(Ordering::Relaxed))
    }
}

struct ProducerContext {
    shared: Arc<Shared>,
    track: LoadedTrack,
    sink: Box<dyn AudioOutputSink>,
    decode_buf: Vec<f32>,
    pending_offset: usize,
    pending_len: usize,
    decoder_eof: bool,
    paused_applied: bool,
    seek_base_ms: u64,
    base_sink_frame: u64,
}

impl ProducerContext {
    fn new(
        shared: Arc<Shared>,
        track: LoadedTrack,
        sink: Box<dyn AudioOutputSink>,
        initial_pos_ms: u64,
    ) -> Self {
        let ch = usize::from(track.format.channels.max(1));
        let decoder_eof = track.session.is_eof();
        let base_sink_frame = sink.frames_played();
        Self {
            shared,
            track,
            sink,
            decode_buf: vec![0.0; CUE_BLOCK_FRAMES * ch],
            pending_offset: 0,
            pending_len: 0,
            decoder_eof,
            paused_applied: false,
            seek_base_ms: initial_pos_ms,
            base_sink_frame,
        }
    }

    fn run(mut self, cue_route: CueRouteTarget) {
        let ring = self.sink.ring();
        let android = matches!(cue_route, CueRouteTarget::Aaudio { .. });
        let mut tail = None;
        let wait_dur = Duration::from_millis(PRODUCER_WAIT_MS);
        let ch = usize::from(self.track.format.channels.max(1));
        let needed = CUE_BLOCK_FRAMES * ch;
        if self.decode_buf.len() < needed {
            self.decode_buf.resize(needed, 0.0);
        }

        loop {
            let (should_stop, paused, seek_req) = {
                let mut mb = lock_unpoison(&self.shared.mailbox);
                if !mb.running {
                    (true, true, None)
                } else {
                    (false, mb.paused, mb.pending_seek.take())
                }
            };

            if should_stop {
                break;
            }

            // Recheck before feeding or resuming an Android sink, even if the
            // stream never disconnected. A mirrored route is also unknown.
            if let CueRouteTarget::Aaudio { device_id } = cue_route {
                if self.sink.granted_facts().device_id != device_id {
                    ring.set_paused(true);
                    let _ = self.sink.pause();
                    let _ = self.sink.flush();
                    let mut mb = lock_unpoison(&self.shared.mailbox);
                    mb.last_error = Some("Cue output changed or unavailable".into());
                    break;
                }
            }

            if let Some(req) = seek_req {
                if android && !self.paused_applied {
                    if let Err(e) = self.sink.pause() {
                        lock_unpoison(&self.shared.mailbox).last_error = Some(e.to_string());
                        break;
                    }
                    self.paused_applied = true;
                }
                self.handle_seek(req, &ring);
                tail = None;
                // Recheck the live route and mailbox before resuming.
                continue;
            }

            if paused != self.paused_applied {
                self.paused_applied = paused;
                if paused {
                    tail = None;
                    if let Err(e) = self.sink.pause() {
                        let mut mb = lock_unpoison(&self.shared.mailbox);
                        mb.last_error = Some(e.to_string());
                        break;
                    }
                } else if let Err(e) = self.sink.resume() {
                    let mut mb = lock_unpoison(&self.shared.mailbox);
                    mb.last_error = Some(e.to_string());
                    break;
                }
            }

            if self.sink.is_disconnected() {
                if android || !self.decoder_eof {
                    lock_unpoison(&self.shared.mailbox).last_error =
                        Some("cue output device disconnected".into());
                }
                break;
            }

            if paused {
                let mb = lock_unpoison(&self.shared.mailbox);
                if mb.running && mb.paused && mb.pending_seek.is_none() {
                    let _ = self.shared.cv.wait_timeout(mb, wait_dur);
                }
                continue;
            }

            if self.pending_offset < self.pending_len {
                let pushed = ring.push(&self.decode_buf[self.pending_offset..self.pending_len]);
                self.pending_offset += pushed;
                if self.pending_offset >= self.pending_len {
                    self.pending_offset = 0;
                    self.pending_len = 0;
                } else {
                    self.update_stats();
                    self.wait_briefly(wait_dur);
                    continue;
                }
            }

            if self.decoder_eof {
                ring.set_eof(true);
                self.update_stats();
                // USB signals completion through its bridge after the final
                // transfers retire. An empty ring alone cannot end that stream.
                if android && ring.queued_samples() == 0 {
                    let played = self.sink.frames_played();
                    let (target, started) = *tail.get_or_insert_with(|| {
                        let facts = self.sink.granted_facts();
                        // The last pop may still be in the callback. Let the
                        // endpoint consume one full granted buffer plus a burst.
                        let remaining = if facts.backend == OutputBackendKind::Aaudio {
                            u64::from(facts.buffer_size_frames) + u64::from(facts.frames_per_burst)
                        } else {
                            0 // A mock has no hardware queue.
                        };
                        (played.saturating_add(remaining), Instant::now())
                    });
                    if played >= target || started.elapsed() >= Duration::from_secs(2) {
                        let mut mb = lock_unpoison(&self.shared.mailbox);
                        if mb.paused || mb.pending_seek.is_some() {
                            continue;
                        }
                        // Atomically close the window for new seeks before cleanup.
                        mb.running = false;
                        if played < target {
                            mb.last_error = Some("Cue output stalled at track end".into());
                        } else if mb.last_error.is_none() && self.track.duration_ms > 0 {
                            self.shared
                                .position_ms
                                .store(self.track.duration_ms, Ordering::Release);
                        }
                        break;
                    }
                }
                self.wait_briefly(wait_dur);
                continue;
            }

            if ring.free_frames() == 0 {
                self.update_stats();
                self.wait_briefly(wait_dur);
                continue;
            }

            match self
                .track
                .session
                .read_f32_into(&mut self.decode_buf[..needed])
            {
                Ok(0) => {
                    self.decoder_eof = true;
                    ring.set_eof(true);
                }
                Ok(frames_read) => {
                    let sample_count = frames_read * ch;
                    let gain = self.shared.volume_linear();
                    if (gain - 1.0).abs() > f32::EPSILON {
                        for sample in &mut self.decode_buf[..sample_count] {
                            *sample *= gain;
                        }
                    }
                    let pushed = ring.push(&self.decode_buf[..sample_count]);
                    if pushed < sample_count {
                        self.pending_offset = pushed;
                        self.pending_len = sample_count;
                    }
                }
                Err(e) => {
                    let mut mb = lock_unpoison(&self.shared.mailbox);
                    mb.last_error = Some(e.to_string());
                    self.decoder_eof = true;
                    ring.set_eof(true);
                }
            }

            self.update_stats();
        }

        let stop_error = self.sink.stop().err();
        drop(self.sink);
        drop(self.track);
        let mut mb = lock_unpoison(&self.shared.mailbox);
        if let Some(error) = stop_error {
            mb.last_error.get_or_insert_with(|| error.to_string());
        }
        self.shared.is_eof.store(
            self.decoder_eof && mb.last_error.is_none(),
            Ordering::Release,
        );
        mb.running = false;
        mb.paused = true;
        mb.state = CuePlaybackState::Stopped;
        mb.granted_facts = None;
        self.shared.cv.notify_all();
    }

    fn handle_seek(&mut self, req: SeekRequest, ring: &crate::output::AudioRing) {
        let clamped = if self.track.duration_ms > 0 {
            req.target_ms.min(self.track.duration_ms)
        } else {
            req.target_ms
        };
        let result = self
            .track
            .session
            .seek_ms(clamped)
            .map_err(|e| CuePreviewError::Decode { msg: e.to_string() })
            .and_then(|pos_ms| {
                self.sink
                    .flush()
                    .map_err(|e| CuePreviewError::Output { msg: e.to_string() })?;
                ring.clear();
                self.pending_offset = 0;
                self.pending_len = 0;
                self.decoder_eof = self.track.session.is_eof();
                ring.set_eof(self.decoder_eof);
                self.seek_base_ms = pos_ms;
                self.base_sink_frame = self.sink.frames_played();
                self.shared.position_ms.store(pos_ms, Ordering::Release);
                self.shared.is_eof.store(false, Ordering::Release);
                Ok(pos_ms)
            });

        let mut mb = lock_unpoison(&self.shared.mailbox);
        if let Err(CuePreviewError::Output { msg }) = &result {
            mb.last_error = Some(msg.clone());
            mb.running = false;
        }
        mb.seek_result = result;
        mb.seek_completed_seq = req.seq;
        self.shared.cv.notify_all();
    }

    fn update_stats(&self) {
        let played_since_seek = self
            .sink
            .frames_played()
            .saturating_sub(self.base_sink_frame);
        let raw_pos = self.seek_base_ms.saturating_add(frames_to_ms(
            played_since_seek,
            self.track.format.sample_rate,
        ));
        let pos = if self.track.duration_ms > 0 {
            raw_pos.min(self.track.duration_ms)
        } else {
            raw_pos
        };
        self.shared.position_ms.store(pos, Ordering::Release);
        self.shared
            .underruns
            .store(self.sink.underrun_count(), Ordering::Release);
    }

    fn wait_briefly(&self, dur: Duration) {
        let mb = lock_unpoison(&self.shared.mailbox);
        if mb.running && !mb.paused && mb.pending_seek.is_none() {
            let _ = self.shared.cv.wait_timeout(mb, dur);
        }
    }
}

/// Independent lightweight headphone pre-listen controller.
pub struct CuePreviewEngine {
    sink_factory: CueSinkFactory,
    shared: Arc<Shared>,
    worker: Mutex<Option<JoinHandle<()>>>,
}

impl CuePreviewEngine {
    /// Creates a cue preview engine using a custom output sink factory.
    pub fn new(sink_factory: CueSinkFactory) -> Self {
        Self {
            sink_factory,
            shared: Arc::new(Shared::new()),
            worker: Mutex::new(None),
        }
    }

    /// Creates a cue preview engine backed by [`crate::output::MockAudioSink`] for host testing.
    pub fn new_mock() -> Self {
        Self::new(Arc::new(|_route, cfg, _| {
            Ok(Box::new(crate::output::MockAudioSink::new(cfg)))
        }))
    }

    /// Open the requested backend only. Falling back could leak cue audio to Main.
    pub fn default_sink_factory() -> CueSinkFactory {
        Arc::new(|route, cfg, descriptors| match route {
            CueRouteTarget::Aaudio { .. } => open_best_output(cfg),
            CueRouteTarget::DirectUsb { usb_fd, .. } => {
                let sink = DirectUsbAudioSink::open(*usb_fd, descriptors.unwrap_or_default(), cfg)?;
                Ok(Box::new(sink))
            }
        })
    }

    /// Validates `main_route` vs `cue_route`, opens `path` for decoding, and stages
    /// the cue preview track without modifying main playback state.
    pub fn load(
        &self,
        path: impl AsRef<Path>,
        main_route: CueRouteTarget,
        cue_route: CueRouteTarget,
    ) -> Result<CueRouteCombo, CuePreviewError> {
        self.load_with_usb_descriptors(path, main_route, cue_route, None)
    }

    /// Stages descriptors with their track so retries use the same claimed DAC.
    pub fn load_with_usb_descriptors(
        &self,
        path: impl AsRef<Path>,
        main_route: CueRouteTarget,
        cue_route: CueRouteTarget,
        cue_usb_descriptors: Option<Vec<u8>>,
    ) -> Result<CueRouteCombo, CuePreviewError> {
        // Silence the previous cue even if the replacement fails validation or decode.
        self.stop();

        let combo = match validate_cue_routes(&main_route, &cue_route) {
            Ok(c) => c,
            Err(e) => {
                lock_unpoison(&self.shared.mailbox).last_error = Some(e.to_string());
                return Err(e);
            }
        };
        let session = match DecodeSession::open_path(path) {
            Ok(s) => s,
            Err(e) => {
                let err = CuePreviewError::Decode { msg: e.to_string() };
                lock_unpoison(&self.shared.mailbox).last_error = Some(err.to_string());
                return Err(err);
            }
        };
        let format = session.format();
        let duration_ms = format.duration_ms.unwrap_or(0);
        let is_eof = session.is_eof();

        let mut mb = lock_unpoison(&self.shared.mailbox);
        mb.pending_track = Some(LoadedTrack {
            cue_usb_descriptors,
            session,
            format,
            duration_ms,
        });
        mb.main_route = Some(main_route);
        mb.cue_route = Some(cue_route);
        mb.route_combo = Some(combo);
        mb.duration_ms = duration_ms;
        mb.state = CuePlaybackState::Stopped;
        mb.running = false;
        mb.paused = true;
        mb.granted_facts = None;
        mb.last_error = None;
        self.shared.position_ms.store(0, Ordering::Release);
        self.shared.is_eof.store(is_eof, Ordering::Release);
        self.shared.underruns.store(0, Ordering::Release);
        Ok(combo)
    }

    /// Starts or resumes cue preview playback.
    ///
    /// If opening or starting the cue output sink fails, returns
    /// [`CuePreviewError::OutputOpenFailed`], records `last_error`, keeps
    /// `state == CuePlaybackState::Stopped`, and leaves main playback untouched.
    pub fn play(&self) -> Result<(), CuePreviewError> {
        // Fast path: resume/continue an already-active worker.
        {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            if mb.running {
                mb.paused = false;
                mb.state = CuePlaybackState::Playing;
                mb.last_error = None;
                self.shared.cv.notify_all();
                return Ok(());
            }
        }

        // Clean up any exited worker handle before spawning a new one.
        self.join_worker_only();

        let (track, cue_route, initial_pos_ms) = {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            let Some(track) = mb.pending_track.take() else {
                return Err(CuePreviewError::NotLoaded);
            };
            let Some(cue_route) = mb.cue_route else {
                mb.pending_track = Some(track);
                return Err(CuePreviewError::NotLoaded);
            };
            let pos = self.shared.position_ms.load(Ordering::Acquire);
            (track, cue_route, pos)
        };

        let cfg = build_cue_output_config(track.format, &cue_route);
        let mut sink =
            match (self.sink_factory)(&cue_route, cfg, track.cue_usb_descriptors.as_deref()) {
                Ok(s) => s,
                Err(e) => {
                    let msg = e.to_string();
                    let mut mb = lock_unpoison(&self.shared.mailbox);
                    mb.pending_track = Some(track);
                    mb.state = CuePlaybackState::Stopped;
                    mb.running = false;
                    mb.paused = true;
                    mb.granted_facts = None;
                    mb.last_error = Some(msg.clone());
                    return Err(CuePreviewError::OutputOpenFailed { msg });
                }
            };

        let facts = sink.granted_facts();
        // Only the selected Android port has passed the physical route checks.
        // A fallback to any other port (including an unknown ID) is unsafe.
        if let CueRouteTarget::Aaudio { device_id } = cue_route {
            if device_id <= 0 || facts.device_id != device_id {
                let _ = sink.stop();
                let msg = format!(
                    "platform granted device {} instead of {device_id}, blocked to prevent cue leak", facts.device_id
                );
                let mut mb = lock_unpoison(&self.shared.mailbox);
                mb.pending_track = Some(track);
                mb.state = CuePlaybackState::Stopped;
                mb.running = false;
                mb.paused = true;
                mb.granted_facts = None;
                mb.last_error = Some(msg.clone());
                return Err(CuePreviewError::OutputOpenFailed { msg });
            }
        }

        if let Err(e) = sink.start() {
            let _ = sink.stop();
            let msg = e.to_string();
            let mut mb = lock_unpoison(&self.shared.mailbox);
            mb.pending_track = Some(track);
            mb.state = CuePlaybackState::Stopped;
            mb.running = false;
            mb.paused = true;
            mb.granted_facts = None;
            mb.last_error = Some(msg.clone());
            return Err(CuePreviewError::OutputOpenFailed { msg });
        }

        let eof = track.session.is_eof();
        {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            mb.running = true;
            mb.paused = false;
            mb.state = CuePlaybackState::Playing;
            mb.granted_facts = Some(facts);
            mb.last_error = None;
        }
        self.shared.is_eof.store(eof, Ordering::Release);
        self.shared.underruns.store(0, Ordering::Release);

        let ctx = ProducerContext::new(Arc::clone(&self.shared), track, sink, initial_pos_ms);
        match thread::Builder::new()
            .name("dazzit-cue-preview".into())
            .spawn(move || ctx.run(cue_route))
        {
            Ok(handle) => {
                *lock_unpoison(&self.worker) = Some(handle);
                Ok(())
            }
            Err(e) => {
                let msg = format!("failed to spawn cue preview thread: {e}");
                let mut mb = lock_unpoison(&self.shared.mailbox);
                mb.running = false;
                mb.paused = true;
                mb.state = CuePlaybackState::Stopped;
                mb.granted_facts = None;
                mb.last_error = Some(msg.clone());
                Err(CuePreviewError::Output { msg })
            }
        }
    }

    /// Pauses cue preview without closing the cue sink or losing position.
    pub fn pause(&self) {
        let mut mb = lock_unpoison(&self.shared.mailbox);
        if !mb.running {
            return;
        }
        mb.paused = true;
        mb.state = CuePlaybackState::Paused;
        drop(mb);
        self.shared.cv.notify_all();
    }

    /// Seeks the cue preview stream to `ms` (clamped to track duration when known).
    pub fn seek_ms(&self, ms: u64) -> Result<u64, CuePreviewError> {
        let mut mb = lock_unpoison(&self.shared.mailbox);
        if !mb.running {
            let Some(track) = mb.pending_track.as_mut() else {
                return Err(CuePreviewError::NotLoaded);
            };
            let clamped = if track.duration_ms > 0 {
                ms.min(track.duration_ms)
            } else {
                ms
            };
            let pos = track
                .session
                .seek_ms(clamped)
                .map_err(|e| CuePreviewError::Decode { msg: e.to_string() })?;
            self.shared.position_ms.store(pos, Ordering::Release);
            self.shared
                .is_eof
                .store(track.session.is_eof(), Ordering::Release);
            return Ok(pos);
        }

        let seq = mb.next_seek_seq;
        mb.next_seek_seq = mb.next_seek_seq.wrapping_add(1).max(1);
        mb.pending_seek = Some(SeekRequest { seq, target_ms: ms });
        self.shared.cv.notify_all();

        loop {
            if mb.seek_completed_seq >= seq {
                return mb.seek_result.clone();
            }
            if !mb.running {
                return Err(CuePreviewError::Output {
                    msg: "cue preview stopped during seek".into(),
                });
            }
            mb = self.shared.cv.wait(mb).unwrap_or_else(|e| e.into_inner());
        }
    }

    /// Sets cue preview linear gain in `0.0..=1.0` (clamped; non-finite values become `0.0`).
    pub fn set_volume(&self, linear_0_to_1: f32) {
        self.shared
            .volume_bits
            .store(clamp_volume(linear_0_to_1).to_bits(), Ordering::Relaxed);
    }

    /// Stops cue preview playback, releases the cue output sink, and resets position to `0`.
    pub fn stop(&self) {
        self.stop_worker();
        let mut mb = lock_unpoison(&self.shared.mailbox);
        mb.running = false;
        mb.paused = true;
        mb.state = CuePlaybackState::Stopped;
        mb.granted_facts = None;
        mb.pending_seek = None;
        mb.pending_track = None;
        self.shared.position_ms.store(0, Ordering::Release);
        self.shared.is_eof.store(false, Ordering::Release);
        self.shared.underruns.store(0, Ordering::Release);
    }

    /// Returns a factual snapshot of cue preview status.
    pub fn status(&self) -> CuePreviewStatus {
        let mb = lock_unpoison(&self.shared.mailbox);
        CuePreviewStatus {
            state: mb.state,
            position_ms: self.shared.position_ms.load(Ordering::Acquire),
            duration_ms: mb.duration_ms,
            volume_linear: self.shared.volume_linear(),
            main_route: mb.main_route,
            cue_route: mb.cue_route,
            route_combo: mb.route_combo,
            granted_facts: mb.granted_facts,
            last_error: mb.last_error.clone(),
            is_eof: self.shared.is_eof.load(Ordering::Acquire),
            underruns: self.shared.underruns.load(Ordering::Acquire),
        }
    }

    fn stop_worker(&self) {
        let handle = lock_unpoison(&self.worker).take();
        {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            mb.running = false;
            mb.paused = true;
        }
        self.shared.cv.notify_all();
        if let Some(h) = handle {
            let _ = h.join();
        }
    }

    fn join_worker_only(&self) {
        if let Some(h) = lock_unpoison(&self.worker).take() {
            let _ = h.join();
        }
    }
}

impl Drop for CuePreviewEngine {
    fn drop(&mut self) {
        self.stop();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::output::{AudioRing, MockAudioSink, OutputBackendKind};
    use std::f32::consts::TAU;
    use std::fs;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicI32, AtomicUsize};

    static TEMP_SEQ: AtomicUsize = AtomicUsize::new(0);

    struct TempWav {
        path: PathBuf,
    }

    impl TempWav {
        fn new(name: &str, sample_rate: u32, channels: u16, frames: u32, freq_hz: f32) -> Self {
            let id = TEMP_SEQ.fetch_add(1, Ordering::Relaxed);
            let pid = std::process::id();
            let path = std::env::temp_dir().join(format!("dazzit_cue_{pid}_{id}_{name}.wav"));
            let block_align = channels * 2;
            let data_len = frames * u32::from(block_align);
            let mut buf = Vec::with_capacity(44 + data_len as usize);
            buf.extend_from_slice(b"RIFF");
            buf.extend_from_slice(&(36 + data_len).to_le_bytes());
            buf.extend_from_slice(b"WAVE");
            buf.extend_from_slice(b"fmt ");
            buf.extend_from_slice(&16u32.to_le_bytes());
            buf.extend_from_slice(&1u16.to_le_bytes());
            buf.extend_from_slice(&channels.to_le_bytes());
            buf.extend_from_slice(&sample_rate.to_le_bytes());
            buf.extend_from_slice(&(sample_rate * u32::from(block_align)).to_le_bytes());
            buf.extend_from_slice(&block_align.to_le_bytes());
            buf.extend_from_slice(&16u16.to_le_bytes());
            buf.extend_from_slice(b"data");
            buf.extend_from_slice(&data_len.to_le_bytes());
            for n in 0..frames {
                let t = n as f32 / sample_rate as f32;
                let s = ((t * freq_hz * TAU).sin() * 0.8 * i16::MAX as f32) as i16;
                for _ in 0..channels {
                    buf.extend_from_slice(&s.to_le_bytes());
                }
            }
            fs::write(&path, buf).expect("write temp wav");
            Self { path }
        }
    }

    impl Drop for TempWav {
        fn drop(&mut self) {
            let _ = fs::remove_file(&self.path);
        }
    }

    fn wait_until(timeout_ms: u64, mut cond: impl FnMut() -> bool) -> bool {
        let deadline = std::time::Instant::now() + Duration::from_millis(timeout_ms);
        while std::time::Instant::now() < deadline {
            if cond() {
                return true;
            }
            thread::sleep(Duration::from_millis(5));
        }
        cond()
    }

    #[test]
    fn route_validation_classifies_all_four_combos() {
        let usb_a = CueRouteTarget::DirectUsb {
            usb_fd: 10,
            bus: 1,
            address: 2,
        };
        let usb_b = CueRouteTarget::DirectUsb {
            usb_fd: 11,
            bus: 1,
            address: 3,
        };
        let aa_a = CueRouteTarget::Aaudio { device_id: 42 };
        let aa_b = CueRouteTarget::Aaudio { device_id: 99 };

        assert_eq!(
            validate_cue_routes(&usb_a, &aa_a).unwrap(),
            CueRouteCombo::DirectUsbMainAndAaudioCue
        );
        assert_eq!(
            validate_cue_routes(&aa_a, &usb_a).unwrap(),
            CueRouteCombo::AaudioMainAndDirectUsbCue
        );
        assert_eq!(
            validate_cue_routes(&aa_a, &aa_b).unwrap(),
            CueRouteCombo::DualAaudio
        );
        assert_eq!(
            validate_cue_routes(&usb_a, &usb_b).unwrap(),
            CueRouteCombo::DualDirectUsb
        );
    }

    #[test]
    fn same_device_guard_rejects_identical_routes() {
        let aa = CueRouteTarget::Aaudio { device_id: 7 };
        let err = validate_cue_routes(&aa, &aa).unwrap_err();
        assert!(matches!(err, CuePreviewError::SameDevice { .. }));
        assert!(err.to_string().contains("device_id=7"));

        // Non-positive AAudio device_id is treated as unspecified, not identical.
        let aa_default = CueRouteTarget::Aaudio { device_id: -1 };
        assert_eq!(
            validate_cue_routes(&aa_default, &aa_default).unwrap(),
            CueRouteCombo::DualAaudio
        );

        let usb_1 = CueRouteTarget::DirectUsb {
            usb_fd: 12,
            bus: 2,
            address: 5,
        };
        let usb_same_topology = CueRouteTarget::DirectUsb {
            usb_fd: 99,
            bus: 2,
            address: 5,
        };
        let err_topo = validate_cue_routes(&usb_1, &usb_same_topology).unwrap_err();
        assert!(matches!(err_topo, CuePreviewError::SameDevice { .. }));
        assert!(err_topo.to_string().contains("bus=2"));

        let usb_same_fd = CueRouteTarget::DirectUsb {
            usb_fd: 12,
            bus: 3,
            address: 6,
        };
        let err_fd = validate_cue_routes(&usb_1, &usb_same_fd).unwrap_err();
        assert!(matches!(err_fd, CuePreviewError::SameDevice { .. }));
        assert!(err_fd.to_string().contains("fd=12"));
    }

    #[test]
    fn lifecycle_load_play_pause_seek_volume_stop_with_mock_sink() {
        let wav = TempWav::new("lifecycle", 48_000, 2, 48_000, 440.0);
        let captured_ring: Arc<Mutex<Option<Arc<AudioRing>>>> = Arc::new(Mutex::new(None));
        let ring_slot = Arc::clone(&captured_ring);

        let factory: CueSinkFactory = Arc::new(move |_route, cfg, _| {
            let sink = MockAudioSink::new(cfg);
            *lock_unpoison(&ring_slot) = Some(sink.ring());
            Ok(Box::new(sink))
        });
        let engine = CuePreviewEngine::new(factory);

        let main_route = CueRouteTarget::DirectUsb {
            usb_fd: 20,
            bus: 1,
            address: 4,
        };
        let cue_route = CueRouteTarget::Aaudio { device_id: 55 };

        let combo = engine.load(&wav.path, main_route, cue_route).unwrap();
        assert_eq!(combo, CueRouteCombo::DirectUsbMainAndAaudioCue);
        let st = engine.status();
        assert_eq!(st.state, CuePlaybackState::Stopped);
        assert_eq!(
            st.route_combo,
            Some(CueRouteCombo::DirectUsbMainAndAaudioCue)
        );
        assert_eq!(st.main_route, Some(main_route));
        assert_eq!(st.cue_route, Some(cue_route));
        assert!(st.duration_ms >= 990);
        assert!(st.last_error.is_none());

        engine.set_volume(0.25);
        assert!((engine.status().volume_linear - 0.25).abs() < f32::EPSILON);

        // Clamp out-of-range volume safely.
        engine.set_volume(2.5);
        assert!((engine.status().volume_linear - 1.0).abs() < f32::EPSILON);
        engine.set_volume(f32::NAN);
        assert!((engine.status().volume_linear - 0.0).abs() < f32::EPSILON);
        engine.set_volume(0.5);

        engine.play().unwrap();
        let st = engine.status();
        assert_eq!(st.state, CuePlaybackState::Playing);
        let facts = st.granted_facts.expect("mock facts");
        assert_eq!(facts.backend, OutputBackendKind::Mock);
        assert_eq!(facts.device_id, 55);
        assert_eq!(facts.sample_rate, 48_000);

        assert!(wait_until(500, || {
            lock_unpoison(&captured_ring)
                .as_ref()
                .is_some_and(|r| r.queued_frames() > 0)
        }));

        // Verify volume scaling applied to decoded samples (source amplitude ~0.8, gain 0.5 -> <=0.41).
        let ring = lock_unpoison(&captured_ring).clone().unwrap();
        let mut samples = vec![0.0f32; 512];
        let popped = ring.pop(&mut samples);
        assert!(popped > 0);
        let peak = samples[..popped]
            .iter()
            .fold(0.0f32, |acc, s| acc.max(s.abs()));
        assert!(peak > 0.1 && peak <= 0.42, "unexpected scaled peak: {peak}");

        engine.pause();
        assert_eq!(engine.status().state, CuePlaybackState::Paused);

        let sought = engine.seek_ms(400).unwrap();
        assert!(
            (350..=450).contains(&sought),
            "unexpected seek pos: {sought}"
        );
        assert_eq!(engine.status().position_ms, sought);

        engine.play().unwrap();
        assert_eq!(engine.status().state, CuePlaybackState::Playing);

        engine.stop();
        let stopped = engine.status();
        assert_eq!(stopped.state, CuePlaybackState::Stopped);
        assert_eq!(stopped.position_ms, 0);
        assert!(stopped.granted_facts.is_none());
        assert!(!stopped.is_eof);
    }

    #[test]
    fn connected_cue_drains_last_sample_releases_and_replays() {
        let wav = TempWav::new("end", 48_000, 2, 4_800, 440.0);
        let main = CueRouteTarget::Aaudio { device_id: 10 };
        let cue = CueRouteTarget::Aaudio { device_id: 22 };
        let slot = Arc::new(Mutex::new(None));
        let capture = Arc::clone(&slot);
        let engine = CuePreviewEngine::new(Arc::new(move |_, cfg, _| {
            let sink = MockAudioSink::new(cfg);
            *lock_unpoison(&capture) = Some(sink.ring());
            Ok(Box::new(sink))
        }));

        // The controller reopens the selected source on replay.
        for _ in 0..2 {
            engine.load(&wav.path, main, cue).unwrap();
            assert!(!engine.status().is_eof);
            engine.play().unwrap();
            let ring = lock_unpoison(&slot).take().unwrap();
            assert!(wait_until(500, || ring.is_eof()));
            assert_eq!(ring.pop(&mut [0.0; 9_598]), 9_598);
            assert_eq!(engine.status().state, CuePlaybackState::Playing);
            assert!(!engine.status().is_eof);
            assert_eq!(ring.pop(&mut [0.0; 2]), 2);
            assert!(wait_until(350, || engine.status().state == CuePlaybackState::Stopped));
            let end = engine.status();
            assert!(end.is_eof && end.last_error.is_none());
            assert_eq!(end.position_ms, 100);
            assert!(end.granted_facts.is_none() && ring.is_paused());
            assert_eq!(engine.play(), Err(CuePreviewError::NotLoaded));
        }
    }

    // Keep endpoint progress independent of the callback emptying the ring.
    struct TestEndpoint {
        sink: MockAudioSink,
        port: Arc<AtomicI32>,
        played: Arc<AtomicU64>,
        polls: Arc<AtomicUsize>,
    }

    impl AudioOutputSink for TestEndpoint {
        fn start(&mut self) -> Result<(), PlayerError> {
            self.sink.start()
        }
        fn pause(&mut self) -> Result<(), PlayerError> {
            self.sink.pause()
        }
        fn resume(&mut self) -> Result<(), PlayerError> {
            self.sink.resume()
        }
        fn flush(&mut self) -> Result<(), PlayerError> {
            assert!(self.sink.ring().is_paused());
            self.sink.flush()
        }
        fn stop(&mut self) -> Result<(), PlayerError> {
            self.sink.stop()
        }
        fn ring(&self) -> Arc<AudioRing> {
            self.sink.ring()
        }
        fn granted_facts(&self) -> GrantedOutputFacts {
            self.polls.fetch_add(1, Ordering::Relaxed);
            GrantedOutputFacts {
                device_id: self.port.load(Ordering::Acquire),
                backend: OutputBackendKind::Aaudio,
                ..self.sink.granted_facts()
            }
        }
        fn underrun_count(&self) -> u32 {
            self.sink.underrun_count()
        }
        fn frames_played(&self) -> u64 {
            self.played.load(Ordering::Acquire)
        }
        fn is_disconnected(&self) -> bool {
            false
        }
    }

    #[test]
    fn seek_during_hardware_tail_restarts_drain_and_live_port_changes_stop_cue() {
        let wav = TempWav::new("tail", 48_000, 2, 4_800, 440.0);
        let main = CueRouteTarget::Aaudio { device_id: 10 };
        let cue = CueRouteTarget::Aaudio { device_id: 22 };
        let slot = Arc::new(Mutex::new(None));
        let capture = Arc::clone(&slot);
        let engine = CuePreviewEngine::new(Arc::new(move |_, cfg, _| {
            let sink = TestEndpoint {
                sink: MockAudioSink::new(cfg),
                port: Arc::new(AtomicI32::new(22)),
                played: Arc::new(AtomicU64::new(0)),
                polls: Arc::new(AtomicUsize::new(0)),
            };
            *lock_unpoison(&capture) = Some((
                sink.ring(),
                sink.port.clone(),
                sink.played.clone(),
                sink.polls.clone(),
            ));
            Ok(Box::new(sink))
        }));
        for next in [22, 10, -1] {
            engine.load(&wav.path, main, cue).unwrap();
            engine.play().unwrap();
            let (ring, port, played, polls) = lock_unpoison(&slot).take().unwrap();
            let drain = || {
                assert!(wait_until(500, || ring.is_eof()));
                assert!(ring.pop(&mut [0.0; 9_600]) > 0);
                let before = polls.load(Ordering::Relaxed);
                assert!(wait_until(500, || polls.load(Ordering::Relaxed) >= before + 3));
                assert_eq!(engine.status().state, CuePlaybackState::Playing);
            };
            drain();
            if next == 22 {
                played.store(5_000, Ordering::Release);
                engine.seek_ms(80).unwrap();
                drain();
                engine.pause();
                assert!(wait_until(500, || ring.is_paused()));
                played.store(20_000, Ordering::Release);
                engine.seek_ms(60).unwrap();
                assert!(!ring.is_eof());
                engine.play().unwrap();
                drain();
                played.store(40_000, Ordering::Release);
            } else {
                if next == -1 {
                    engine.pause();
                    assert!(wait_until(500, || ring.is_paused()));
                }
                port.store(next, Ordering::Release);
            }
            assert!(wait_until(500, || engine.status().state == CuePlaybackState::Stopped));
            let end = engine.status();
            assert_eq!(end.last_error.is_some(), next != 22);
            assert_eq!(end.is_eof, next == 22);
            assert!(end.granted_facts.is_none() && ring.is_paused());
        }
    }

    #[test]
    fn default_usb_factory_rejects_missing_connection_facts() {
        let wav = TempWav::new("usb_validation", 48_000, 2, 1024, 440.0);
        let engine = CuePreviewEngine::new(CuePreviewEngine::default_sink_factory());
        let main = CueRouteTarget::Aaudio { device_id: 7 };
        for (usb_fd, descriptors, reason) in [
            (-1, Some(vec![1]), "fd"),
            (8, None, "descriptors"),
            (8, Some(vec![]), "descriptors"),
        ] {
            let cue = CueRouteTarget::DirectUsb {
                usb_fd,
                bus: 1,
                address: 3,
            };
            engine
                .load_with_usb_descriptors(&wav.path, main, cue, descriptors)
                .unwrap();
            assert!(
                matches!(engine.play(), Err(CuePreviewError::OutputOpenFailed { msg }) if msg.contains(reason))
            );
            assert_eq!(engine.status().state, CuePlaybackState::Stopped);
            assert!(engine.status().granted_facts.is_none());
        }
    }

    #[test]
    fn usb_factory_receives_track_descriptors_and_replacement_stops_before_validation() {
        let wav = TempWav::new("usb_dispatch", 48_000, 2, 1024, 440.0);
        let cue = CueRouteTarget::DirectUsb {
            usb_fd: 7,
            bus: 1,
            address: 3,
        };
        let ring_slot = Arc::new(Mutex::new(None));
        let capture = Arc::clone(&ring_slot);
        let engine = CuePreviewEngine::new(Arc::new(move |route, mut cfg, descriptors| {
            assert_eq!(*route, cue);
            assert_eq!(descriptors, Some([4, 5, 6].as_slice()));
            assert_eq!((cfg.sample_rate, cfg.channels), (48_000, 2));
            cfg.device_id = Some(7); // USB fd can equal an unrelated Android device ID.
            let sink = MockAudioSink::new(cfg);
            *lock_unpoison(&capture) = Some(sink.ring());
            Ok(Box::new(sink))
        }));
        for main in [
            CueRouteTarget::Aaudio { device_id: 7 },
            CueRouteTarget::DirectUsb {
                usb_fd: 8,
                bus: 1,
                address: 2,
            },
        ] {
            engine
                .load_with_usb_descriptors(&wav.path, main, cue, Some(vec![4, 5, 6]))
                .unwrap();
            engine.play().unwrap();
            assert_eq!(engine.status().state, CuePlaybackState::Playing);
            let ring = lock_unpoison(&ring_slot).take().unwrap();
            assert!(!ring.is_paused());
            let err = engine
                .load_with_usb_descriptors(&wav.path, cue, cue, Some(vec![9]))
                .unwrap_err();
            assert!(matches!(err, CuePreviewError::SameDevice { .. }));
            assert!(ring.is_paused());
            assert_eq!(engine.play().unwrap_err(), CuePreviewError::NotLoaded);
        }
    }

    #[test]
    fn graceful_open_failure_leaves_status_stopped_with_error() {
        let wav = TempWav::new("open_fail", 44_100, 2, 22_050, 220.0);
        let failing_factory: CueSinkFactory = Arc::new(|_route, _cfg, _| {
            Err(PlayerError::UsbHardware {
                msg: "firmware blocks simultaneous output".into(),
            })
        });
        let engine = CuePreviewEngine::new(failing_factory);

        let main_route = CueRouteTarget::Aaudio { device_id: 10 };
        let cue_route = CueRouteTarget::DirectUsb {
            usb_fd: -1,
            bus: 2,
            address: 8,
        };
        engine.load(&wav.path, main_route, cue_route).unwrap();

        let err = engine.play().unwrap_err();
        assert!(matches!(err, CuePreviewError::OutputOpenFailed { .. }));
        assert!(err
            .to_string()
            .contains("firmware blocks simultaneous output"));

        let st = engine.status();
        assert_eq!(st.state, CuePlaybackState::Stopped);
        assert!(st.granted_facts.is_none());
        assert!(st
            .last_error
            .as_deref()
            .is_some_and(|m| m.contains("firmware blocks simultaneous output")));
    }

    #[test]
    fn load_rejects_same_device_before_opening_file() {
        let engine = CuePreviewEngine::new_mock();
        let same = CueRouteTarget::Aaudio { device_id: 3 };
        let err = engine.load("/nonexistent/cue.wav", same, same).unwrap_err();
        assert!(matches!(err, CuePreviewError::SameDevice { .. }));
        assert_eq!(engine.status().state, CuePlaybackState::Stopped);
    }

    #[test]
    fn play_rejects_when_platform_routes_back_to_main_aaudio_device() {
        let wav = TempWav::new("reroute_leak", 44_100, 2, 22_050, 220.0);
        let hijacked_factory: CueSinkFactory = Arc::new(|_route, mut cfg, _| {
            cfg.device_id = Some(10);
            Ok(Box::new(crate::output::MockAudioSink::new(cfg)))
        });
        let engine = CuePreviewEngine::new(hijacked_factory);

        let main_route = CueRouteTarget::Aaudio { device_id: 10 };
        let cue_route = CueRouteTarget::Aaudio { device_id: 22 };
        engine.load(&wav.path, main_route, cue_route).unwrap();

        let err = engine.play().unwrap_err();
        assert!(matches!(err, CuePreviewError::OutputOpenFailed { .. }));
        assert!(err.to_string().contains("blocked to prevent cue leak"));
        assert_eq!(engine.status().state, CuePlaybackState::Stopped);

        // A Direct USB Main must not bypass the check for a rerouted Android cue.
        let usb = CueRouteTarget::DirectUsb {
            usb_fd: -1,
            bus: 1,
            address: 2,
        };
        engine.load(&wav.path, usb, cue_route).unwrap();
        assert!(engine
            .play()
            .unwrap_err()
            .to_string()
            .contains("blocked to prevent cue leak"));
    }
}
