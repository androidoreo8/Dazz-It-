//! Native Rust playback engine wiring `DecodeSession` -> `RustDspChain` -> `AudioOutputSink`.
//!
//! Strictly playback transport only: never imports `fidelity.rs`, never produces
//! `OutputStatus`, and returns only factual [`GrantedOutputFacts`] and DSP active state.

use std::collections::VecDeque;
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

use crate::api::{PeqPreset, PlayerError};
use crate::decode::{DecodeSession, DecodedFormat};
use crate::dsp::chain::{DynamicsSettings, RustDspChain};
use crate::dsp::convolver::{ImpulseWave, MAX_FILE_BYTES};
use crate::dsp::crossfeed::CrossfeedLevel;
use crate::dsp::limiter::LookaheadLimiterSettings;
use crate::dsp::loudness::Iso226LoudnessSettings;
use crate::dsp::peq::{changes_audio as peq_changes_audio, DualChannelPeqConfig};
use crate::dsp::r2r_dac::R2rDacSettings;
use crate::dsp::texture::Settings as TextureSettings;
use crate::dsp::tube_amp::TubeAmpSettings;
use crate::output::ring::AudioRing;
#[cfg(target_os = "android")]
use crate::output::AaudioSink;
use crate::output::{AudioOutputConfig, AudioOutputSink, GrantedOutputFacts, MockAudioSink};
use crate::telemetry::{TelemetryEngine, TelemetrySnapshot};

const NORMAL_BLOCK_FRAMES: usize = 1_024;
const WEAK_DEVICE_BLOCK_FRAMES: usize = 2_048;
const PRODUCER_WAIT_MS: u64 = 10;
const MOCK_TICK_MAX_FRAMES_MS: u64 = 50;
const TELEMETRY_MIN_INTERVAL_MS: u64 = 16;

fn lock_unpoison<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|e| e.into_inner())
}

pub(crate) fn frames_to_ms(frames: u64, sample_rate: u32) -> u64 {
    let sr = u128::from(sample_rate.max(1));
    ((u128::from(frames) * 1_000) / sr) as u64
}

pub(crate) fn ms_to_frames(ms: u64, sample_rate: u32) -> u64 {
    ((u128::from(ms) * u128::from(sample_rate)) / 1_000) as u64
}

fn effective_duration_ms(format: DecodedFormat, start_ms: u64, end_ms: Option<u64>) -> u64 {
    match end_ms {
        Some(end) if end >= start_ms => format
            .duration_ms
            .map_or(end, |dur| dur.min(end))
            .saturating_sub(start_ms),
        Some(_) => 0,
        None => format
            .duration_ms
            .map_or(0, |dur| dur.saturating_sub(start_ms)),
    }
}

pub(crate) fn open_session_with_range(
    session: Result<DecodeSession, PlayerError>,
    start_ms: u64,
    end_ms: u64,
) -> Result<TrackSlot, PlayerError> {
    let mut session = session?;
    let end_opt = (end_ms > 0).then_some(end_ms);
    if start_ms > 0 || end_opt.is_some() {
        session.set_range_ms(start_ms, end_opt)?;
    }
    let format = session.format();
    let duration_ms = effective_duration_ms(format, start_ms, end_opt);
    Ok(TrackSlot {
        session,
        format,
        start_ms,
        end_ms: end_opt,
        duration_ms,
    })
}

pub(crate) struct TrackSlot {
    pub(crate) session: DecodeSession,
    pub(crate) format: DecodedFormat,
    pub(crate) start_ms: u64,
    pub(crate) end_ms: Option<u64>,
    pub(crate) duration_ms: u64,
}

impl TrackSlot {
    pub(crate) fn seek_absolute(&mut self, target_ms: u64) -> Result<u64, PlayerError> {
        // A codec seek can land at the preceding packet. Discard its leading
        // frames so seeking to zero never plays the preceding CUE track.
        self.session.set_range_ms(target_ms, self.end_ms)?;
        Ok(self.session.position_ms())
    }
}

struct PendingBoundary {
    // The producer can already be decoding the next file when the listener seeks.
    audible_track: TrackSlot,
    /// Consumer frame index at which this track ends and the next begins.
    end_sink_frame: u64,
    /// Duration of the *next* track in ms.
    next_duration_ms: u64,
}

fn planar_impulse(rate: u32, channels: u8, bytes: &[u8]) -> Option<ImpulseWave> {
    if !matches!(channels, 1 | 2 | 4)
        || bytes.is_empty()
        || bytes.len() > MAX_FILE_BYTES
        || !bytes.len().is_multiple_of(4 * usize::from(channels))
    {
        return None;
    }
    let planes = bytes
        .chunks_exact(bytes.len() / usize::from(channels))
        .map(|plane| {
            plane
                .as_chunks::<4>()
                .0
                .iter()
                .copied()
                .map(f32::from_le_bytes)
                .collect()
        })
        .collect();
    ImpulseWave::from_channels(rate, planes).ok()
}

#[derive(Clone)]
struct DspConfig {
    peq: Option<PeqPreset>,
    crossfeed: CrossfeedLevel,
    loudness: Iso226LoudnessSettings,
    limiter: LookaheadLimiterSettings,
    texture: TextureSettings,
    tube: TubeAmpSettings,
    dac: R2rDacSettings,
    dynamics: DynamicsSettings,
    impulse: Option<Arc<ImpulseWave>>,
    impulse_enabled: bool,
    impulse_revision: u64,
    replay_gain_enabled: bool,
    replay_gain_db: f32,
    replay_gain_glide: bool,
    volume_linear: f32,
}

impl Default for DspConfig {
    fn default() -> Self {
        Self {
            peq: None,
            crossfeed: CrossfeedLevel::Off,
            loudness: Iso226LoudnessSettings::default(),
            limiter: LookaheadLimiterSettings::default(),
            texture: TextureSettings::default(),
            tube: TubeAmpSettings::default(),
            dac: R2rDacSettings::default(),
            dynamics: DynamicsSettings::default(),
            impulse: None,
            impulse_enabled: false,
            impulse_revision: 0,
            replay_gain_enabled: false,
            replay_gain_db: 0.0,
            replay_gain_glide: false,
            volume_linear: 1.0,
        }
    }
}

impl DspConfig {
    fn is_active(&self) -> bool {
        let peq_active = self.peq.as_ref().is_some_and(peq_changes_audio);
        let loudness_active = self.loudness.enabled
            && self.loudness.reference_db.is_finite()
            && self.loudness.attenuation_db.is_finite()
            && self.loudness.attenuation_db < -0.5
            && self.loudness.strength.is_finite()
            && self.loudness.strength > 0.0;
        let rg_active = self.replay_gain_enabled
            && self.replay_gain_db.is_finite()
            && self.replay_gain_db != 0.0;
        let vol_active =
            self.volume_linear.is_finite() && (self.volume_linear.max(0.0) - 1.0).abs() > 0.0;

        peq_active
            || self.crossfeed.is_active()
            || loudness_active
            || self.texture.enabled()
            || self.tube.is_active()
            || self.dac.is_active()
            || self.dynamics.is_active()
            || (self.impulse_enabled && self.impulse.is_some())
            || rg_active
            || self.limiter.enabled
            || vol_active
    }

    fn dual_peq_config(&self) -> DualChannelPeqConfig {
        match &self.peq {
            Some(preset) => DualChannelPeqConfig::from_mono(preset.clone()),
            None => DualChannelPeqConfig::default(),
        }
    }

    // Executed at setup or on the producer, never from the sink's audio callback.
    fn apply_effects(&self, chain: &mut RustDspChain) {
        chain.set_tube_amp(self.tube);
        chain.set_r2r_dac(self.dac);
        chain.set_dynamics(self.dynamics);
        chain.set_impulse(
            self.impulse_revision,
            self.impulse.as_deref().filter(|_| self.impulse_enabled),
        );
    }

    fn apply_to(&self, chain: &mut RustDspChain) {
        self.apply_effects(chain);
        chain.set_peq(&self.dual_peq_config());
        chain.set_crossfeed(self.crossfeed);
        chain.set_loudness(self.loudness);
        chain.set_texture(self.texture);
        chain.set_replay_gain(
            self.replay_gain_enabled,
            self.replay_gain_db,
            self.replay_gain_glide,
        );
        chain.set_limiter(self.limiter);
        chain.set_output_gain_linear(self.volume_linear);
    }

    fn configure_for_rate(&self, chain: &mut RustDspChain, sample_rate: u32) {
        chain.configure_sample_rate(
            sample_rate,
            &self.dual_peq_config(),
            self.crossfeed,
            self.loudness,
            self.texture,
            self.limiter,
        );
        self.apply_effects(chain);
        chain.set_replay_gain(self.replay_gain_enabled, self.replay_gain_db, false);
        chain.set_output_gain_linear_immediate(self.volume_linear);
    }
}

struct SeekRequest {
    seq: u64,
    target_rel_ms: u64,
}

struct Mailbox {
    running: bool,
    paused: bool,
    pending_primary: Option<TrackSlot>,
    next_track: Option<TrackSlot>,
    active_format: Option<DecodedFormat>,
    pending_seek: Option<SeekRequest>,
    next_seek_seq: u64,
    seek_completed_seq: u64,
    seek_result: Result<u64, PlayerError>,
    dsp_config: DspConfig,
    granted_facts: Option<GrantedOutputFacts>,
}

impl Default for Mailbox {
    fn default() -> Self {
        Self {
            running: false,
            paused: false,
            pending_primary: None,
            next_track: None,
            active_format: None,
            pending_seek: None,
            next_seek_seq: 1,
            seek_completed_seq: 0,
            seek_result: Ok(0),
            dsp_config: DspConfig::default(),
            granted_facts: None,
        }
    }
}

/// Android's existing stereo/FFT displays share one tap. Only the polling
/// thread allocates or waits. A busy display loses a block, never playback.
#[derive(Default)]
pub(crate) struct MeterWindow {
    watching: AtomicBool,
    samples: Mutex<VecDeque<f32>>,
}

impl MeterWindow {
    pub(crate) fn push(&self, block: &[f32], channels: usize) {
        if !self.watching.load(Ordering::Acquire) || !(1..=2).contains(&channels) {
            return;
        }
        let Ok(mut samples) = self.samples.try_lock() else {
            return;
        };
        if !self.watching.load(Ordering::Relaxed) {
            return;
        }
        let limit = crate::telemetry::FFT_SIZE * channels;
        let block = &block[block.len().saturating_sub(limit)..];
        let discard = (samples.len() + block.len()).saturating_sub(limit);
        samples.drain(..discard);
        samples.extend(block.iter().copied());
    }

    pub(crate) fn poll(&self, watching: bool) -> Vec<u8> {
        let mut samples = lock_unpoison(&self.samples);
        if !watching {
            self.watching.store(false, Ordering::Release);
            samples.clear();
            return Vec::new();
        }
        if !self.watching.load(Ordering::Relaxed) {
            samples.reserve(crate::telemetry::FFT_SIZE * 2);
            self.watching.store(true, Ordering::Release);
        }
        let mut pcm = Vec::with_capacity(samples.len() * 4);
        for sample in samples.drain(..) {
            pcm.extend_from_slice(&sample.to_le_bytes());
        }
        pcm
    }
}

struct EngineShared {
    meter: MeterWindow,
    epoch: Instant,
    position_ms: AtomicU64,
    duration_ms: AtomicU64,
    gapless_transition_count: AtomicU64,
    is_playing: AtomicBool,
    is_eof: AtomicBool,
    is_dsp_active: AtomicBool,
    underrun_count: AtomicU32,
    telemetry_enabled: AtomicBool,
    dsp_gen: AtomicU64,
    mailbox: Mutex<Mailbox>,
    cv: Condvar,
    telemetry: Mutex<TelemetryEngine>,
}

impl EngineShared {
    fn new() -> Self {
        Self {
            meter: MeterWindow::default(),
            epoch: Instant::now(),
            position_ms: AtomicU64::new(0),
            duration_ms: AtomicU64::new(0),
            gapless_transition_count: AtomicU64::new(0),
            is_playing: AtomicBool::new(false),
            is_eof: AtomicBool::new(false),
            is_dsp_active: AtomicBool::new(false),
            underrun_count: AtomicU32::new(0),
            telemetry_enabled: AtomicBool::new(false),
            dsp_gen: AtomicU64::new(0),
            mailbox: Mutex::new(Mailbox::default()),
            cv: Condvar::new(),
            telemetry: Mutex::new(TelemetryEngine::new()),
        }
    }

    fn elapsed_ms(&self) -> u64 {
        self.epoch.elapsed().as_millis().min(u64::MAX as u128) as u64
    }

    fn update_dsp(&self, f: impl FnOnce(&mut DspConfig)) {
        let mut mb = lock_unpoison(&self.mailbox);
        f(&mut mb.dsp_config);
        let active = mb.dsp_config.is_active();
        self.is_dsp_active.store(active, Ordering::Release);
        self.dsp_gen.fetch_add(1, Ordering::Release);
        drop(mb);
        self.cv.notify_all();
    }
}

enum ActiveSink {
    #[cfg(target_os = "android")]
    Native(Box<dyn AudioOutputSink>),
    Mock(MockAudioSink),
}

#[derive(Clone, Copy)]
struct SinkOptions {
    weak_device: bool,
    device_id: Option<i32>,
    use_mock: bool,
}

impl ActiveSink {
    fn open(format: DecodedFormat, opts: SinkOptions) -> Result<Self, PlayerError> {
        let mut cfg = AudioOutputConfig::new(format.sample_rate, format.channels);
        cfg.weak_device = opts.weak_device;
        cfg.device_id = opts.device_id;

        #[cfg(target_os = "android")]
        {
            if !opts.use_mock {
                let sink = AaudioSink::open(cfg)?;
                return Ok(Self::Native(Box::new(sink)));
            }
        }
        #[cfg(not(target_os = "android"))]
        let _ = opts.use_mock;

        Ok(Self::Mock(MockAudioSink::new(cfg)))
    }

    fn start(&mut self) -> Result<(), PlayerError> {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.start(),
            Self::Mock(s) => s.start(),
        }
    }

    fn pause(&mut self) -> Result<(), PlayerError> {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.pause(),
            Self::Mock(s) => s.pause(),
        }
    }

    fn resume(&mut self) -> Result<(), PlayerError> {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.resume(),
            Self::Mock(s) => s.resume(),
        }
    }

    fn flush(&mut self) -> Result<(), PlayerError> {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.flush(),
            Self::Mock(s) => s.flush(),
        }
    }

    fn stop(&mut self) -> Result<(), PlayerError> {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.stop(),
            Self::Mock(s) => s.stop(),
        }
    }

    fn ring(&self) -> Arc<AudioRing> {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.ring(),
            Self::Mock(s) => s.ring(),
        }
    }

    fn granted_facts(&self) -> GrantedOutputFacts {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.granted_facts(),
            Self::Mock(s) => s.granted_facts(),
        }
    }

    fn is_disconnected(&self) -> bool {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.is_disconnected(),
            Self::Mock(s) => s.is_disconnected(),
        }
    }

    fn underrun_count(&self) -> u32 {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.underrun_count(),
            Self::Mock(s) => s.underrun_count(),
        }
    }

    fn frames_played(&self) -> u64 {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(s) => s.frames_played(),
            Self::Mock(s) => s.frames_played(),
        }
    }

    /// Simulates real-time hardware drain for `MockAudioSink` only.
    /// Does nothing for native `AaudioSink`, whose OS callback drains the ring.
    fn maybe_drain_mock(&self, sample_rate: u32, last_tick: &mut Option<Instant>) {
        match self {
            #[cfg(target_os = "android")]
            Self::Native(_) => {}
            Self::Mock(mock) => {
                let now = Instant::now();
                let Some(prev) = *last_tick else {
                    *last_tick = Some(now);
                    return;
                };
                let elapsed = now.saturating_duration_since(prev);
                let max_elapsed = Duration::from_millis(MOCK_TICK_MAX_FRAMES_MS);
                let clamped = elapsed.min(max_elapsed);
                let due_frames =
                    ((u128::from(sample_rate) * clamped.as_nanos()) / 1_000_000_000) as usize;
                if due_frames == 0 {
                    return;
                }
                let queued = mock.ring().queued_frames();
                let to_drain = due_frames.min(queued);
                if to_drain > 0 {
                    let _ = mock.render_frames(to_drain);
                }
                *last_tick = Some(now);
            }
        }
    }
}

struct ProducerContext {
    shared: Arc<EngineShared>,
    sink_opts: SinkOptions,
    block_frames: usize,
    track: TrackSlot,
    sink: ActiveSink,
    ring: Arc<AudioRing>,
    dsp: RustDspChain,
    applied_dsp_gen: u64,
    decode_buf: Vec<f32>,
    stereo_scratch: Vec<f32>,
    pending_push_offset: usize,
    pending_push_len: usize,
    sink_base_frame: u64,
    last_sink_read: u64,
    render_clock: u64,
    track_seek_base_frames: u64,
    track_pushed_frames: u64,
    active_duration_ms: u64,
    boundaries: VecDeque<PendingBoundary>,
    decoder_eof: bool,
    tail_drained: bool,
    paused_applied: bool,
    last_mock_tick: Option<Instant>,
}

impl ProducerContext {
    fn new(
        shared: Arc<EngineShared>,
        sink_opts: SinkOptions,
        track: TrackSlot,
        sink: ActiveSink,
        dsp_config: &DspConfig,
        initial_dsp_gen: u64,
    ) -> Self {
        let block_frames = if sink_opts.weak_device {
            WEAK_DEVICE_BLOCK_FRAMES
        } else {
            NORMAL_BLOCK_FRAMES
        };
        let ring = sink.ring();
        let sr = track.format.sample_rate;
        let ch = usize::from(track.format.channels.max(1));
        let mut dsp = RustDspChain::new(sr);
        dsp_config.configure_for_rate(&mut dsp, sr);
        let initial_seek_frames = ms_to_frames(
            track.session.position_ms().saturating_sub(track.start_ms),
            sr,
        );
        let decoder_eof = track.session.is_eof();
        let sink_base_frame = sink.frames_played();
        let active_duration_ms = track.duration_ms;
        shared
            .duration_ms
            .store(active_duration_ms, Ordering::Release);
        shared
            .is_dsp_active
            .store(dsp.is_active() || dsp_config.is_active(), Ordering::Release);

        Self {
            shared,
            sink_opts,
            block_frames,
            track,
            sink,
            ring,
            dsp,
            applied_dsp_gen: initial_dsp_gen,
            decode_buf: vec![0.0f32; block_frames * ch],
            stereo_scratch: vec![0.0f32; block_frames * 2],
            pending_push_offset: 0,
            pending_push_len: 0,
            sink_base_frame,
            last_sink_read: sink_base_frame,
            render_clock: sink_base_frame,
            track_seek_base_frames: initial_seek_frames,
            track_pushed_frames: 0,
            active_duration_ms,
            boundaries: VecDeque::new(),
            decoder_eof,
            tail_drained: false,
            paused_applied: false,
            last_mock_tick: Some(Instant::now()),
        }
    }

    fn run(mut self) {
        let wait_dur = Duration::from_millis(PRODUCER_WAIT_MS);
        let route_interval = Duration::from_millis(100);
        let mut next_route_check = Instant::now();
        loop {
            // 1. Poll mailbox for stop, pause/resume, track replacement, seek, and DSP updates.
            let (should_stop, paused, new_primary, seek_req, dsp_update) = {
                let mut mb = lock_unpoison(&self.shared.mailbox);
                if !mb.running {
                    (true, true, None, None, None)
                } else {
                    let cur_gen = self.shared.dsp_gen.load(Ordering::Acquire);
                    let dsp_update = if cur_gen != self.applied_dsp_gen {
                        Some((cur_gen, mb.dsp_config.clone()))
                    } else {
                        None
                    };
                    let primary = mb.pending_primary.take();
                    let seek = mb.pending_seek.take();
                    (false, mb.paused, primary, seek, dsp_update)
                }
            };

            if should_stop {
                break;
            }

            if let Some((gen, cfg)) = dsp_update {
                cfg.apply_to(&mut self.dsp);
                self.applied_dsp_gen = gen;
                self.shared
                    .is_dsp_active
                    .store(self.dsp.is_active() || cfg.is_active(), Ordering::Release);
            }

            if let Some(track) = new_primary {
                if self.replace_track(track, paused).is_err() {
                    break;
                }
            }

            if let Some(req) = seek_req {
                self.handle_seek(req);
            }

            let pause_changed = paused != self.paused_applied;
            if pause_changed {
                self.paused_applied = paused;
                if paused {
                    if self.sink.pause().is_err() {
                        break;
                    }
                    self.last_mock_tick = None;
                    self.shared.is_playing.store(false, Ordering::Release);
                } else {
                    if self.sink.resume().is_err() {
                        break;
                    }
                    self.last_mock_tick = Some(Instant::now());
                    if !self.shared.is_eof.load(Ordering::Acquire) {
                        self.shared.is_playing.store(true, Ordering::Release);
                    }
                }
            }

            // The port can change without reopening the stream. Query it on the
            // producer only, outside the mailbox lock and never on the audio callback.
            if pause_changed || Instant::now() >= next_route_check {
                if self.sink.is_disconnected() {
                    break;
                }
                let live = self.sink.granted_facts();
                let mut mb = lock_unpoison(&self.shared.mailbox);
                if mb.running && mb.granted_facts.is_some() {
                    mb.granted_facts = Some(live);
                }
                next_route_check = Instant::now() + route_interval;
            }

            if paused {
                let mb = lock_unpoison(&self.shared.mailbox);
                if mb.running
                    && mb.paused
                    && mb.pending_primary.is_none()
                    && mb.pending_seek.is_none()
                    && self.shared.dsp_gen.load(Ordering::Acquire) == self.applied_dsp_gen
                {
                    let _ = self.shared.cv.wait_timeout(mb, route_interval);
                }
                continue;
            }

            // 2. Drain MockAudioSink at real-time pace when running on mock output.
            self.sink
                .maybe_drain_mock(self.track.format.sample_rate, &mut self.last_mock_tick);

            // 3. Flush any partially pushed block from the previous iteration.
            if !self.flush_pending_push() {
                self.update_telemetry_position();
                self.wait_briefly(wait_dur);
                continue;
            }

            // 4. Decode/DSP/push the next block if not yet at EOF.
            if !self.decoder_eof {
                let ch = usize::from(self.track.format.channels.max(1));
                if self.ring.free_frames() < self.block_frames {
                    self.update_telemetry_position();
                    self.wait_briefly(wait_dur);
                    continue;
                }
                let needed_samples = self.block_frames * ch;
                if self.decode_buf.len() < needed_samples {
                    self.decode_buf.resize(needed_samples, 0.0);
                }

                match self
                    .track
                    .session
                    .read_f32_into(&mut self.decode_buf[..needed_samples])
                {
                    Ok(0) => {
                        self.handle_track_eof();
                    }
                    Ok(frames) => {
                        let sample_count = frames * ch;
                        self.process_dsp_block(frames, ch);
                        self.tap_telemetry(&self.decode_buf[..sample_count], ch);
                        self.track_pushed_frames =
                            self.track_pushed_frames.saturating_add(frames as u64);
                        self.queue_push(sample_count);
                    }
                    Err(_) => {
                        self.decoder_eof = true;
                    }
                }
            } else if !self.tail_drained {
                // Check if a gapless next track was queued right before draining tail.
                if self.try_gapless_handoff() {
                    continue;
                }
                if self.ring.free_frames() < self.block_frames {
                    self.update_telemetry_position();
                    self.wait_briefly(wait_dur);
                    continue;
                }
                let drained = self.drain_dsp_tail();
                if drained == 0 {
                    self.tail_drained = true;
                    self.ring.set_eof(true);
                }
            } else {
                // If a matching next track arrives before ring empties, hand off immediately.
                if self.try_gapless_handoff() {
                    continue;
                }
                self.update_telemetry_position();
                if self.ring.queued_frames() == 0 {
                    if self.active_duration_ms > 0 {
                        self.shared
                            .position_ms
                            .store(self.active_duration_ms, Ordering::Release);
                    }
                    self.shared.is_eof.store(true, Ordering::Release);
                    self.shared.is_playing.store(false, Ordering::Release);
                    self.wait_briefly(wait_dur);
                } else {
                    self.wait_briefly(wait_dur);
                }
            }

            self.update_telemetry_position();
        }

        // Output loss is not EOF. Invalidate the route and wake seek waiters
        // before closing the device, even if the hardware takes time to stop.
        {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            mb.running = false;
            mb.granted_facts = None;
            mb.pending_seek = None;
            self.shared.is_playing.store(false, Ordering::Release);
        }
        self.shared.cv.notify_all();
        let _ = self.sink.stop();
    }

    fn wait_briefly(&self, dur: Duration) {
        let mb = lock_unpoison(&self.shared.mailbox);
        if mb.running
            && !mb.paused
            && mb.pending_primary.is_none()
            && mb.pending_seek.is_none()
            && self.shared.dsp_gen.load(Ordering::Acquire) == self.applied_dsp_gen
        {
            let _ = self.shared.cv.wait_timeout(mb, dur);
        }
    }

    fn replace_track(&mut self, new_track: TrackSlot, paused: bool) -> Result<(), PlayerError> {
        let format_changed = new_track.format.sample_rate != self.track.format.sample_rate
            || new_track.format.channels != self.track.format.channels;

        self.pending_push_offset = 0;
        self.pending_push_len = 0;
        self.boundaries.clear();

        if format_changed {
            lock_unpoison(&self.shared.mailbox).granted_facts = None;
            let _ = self.sink.stop();
            let mut new_sink = ActiveSink::open(new_track.format, self.sink_opts)?;
            if !paused {
                new_sink.start()?;
            }
            self.paused_applied = paused;
            self.ring = new_sink.ring();
            self.sink = new_sink;
            let facts = self.sink.granted_facts();
            lock_unpoison(&self.shared.mailbox).granted_facts = Some(facts);
            let cfg = {
                let mb = lock_unpoison(&self.shared.mailbox);
                self.applied_dsp_gen = self.shared.dsp_gen.load(Ordering::Acquire);
                mb.dsp_config.clone()
            };
            cfg.configure_for_rate(&mut self.dsp, new_track.format.sample_rate);
        } else {
            let _ = self.sink.flush();
            self.dsp.reset();
        }

        let ch = usize::from(new_track.format.channels.max(1));
        self.decode_buf.resize(self.block_frames * ch, 0.0);
        self.active_duration_ms = new_track.duration_ms;
        let rel_pos_ms = new_track
            .session
            .position_ms()
            .saturating_sub(new_track.start_ms);
        self.track_seek_base_frames = ms_to_frames(rel_pos_ms, new_track.format.sample_rate);
        self.track_pushed_frames = 0;
        self.reset_render_clock();
        self.decoder_eof = new_track.session.is_eof();
        self.tail_drained = false;
        self.track = new_track;
        self.ring.set_eof(false);
        self.shared
            .duration_ms
            .store(self.active_duration_ms, Ordering::Release);
        self.shared.position_ms.store(rel_pos_ms, Ordering::Release);
        self.shared
            .is_eof
            .store(self.decoder_eof, Ordering::Release);
        if !paused && !self.decoder_eof {
            self.shared.is_playing.store(true, Ordering::Release);
        }
        if self.shared.telemetry_enabled.load(Ordering::Acquire) {
            lock_unpoison(&self.shared.telemetry).reset();
        }
        Ok(())
    }

    fn handle_seek(&mut self, req: SeekRequest) {
        let clamped_rel = if self.active_duration_ms > 0 {
            req.target_rel_ms.min(self.active_duration_ms)
        } else {
            req.target_rel_ms
        };
        let audible = self
            .boundaries
            .front_mut()
            .map_or(&mut self.track, |boundary| &mut boundary.audible_track);
        let target_abs = audible.start_ms.saturating_add(clamped_rel);
        let result = audible.seek_absolute(target_abs).map(|abs_pos| {
            if let Some(boundary) = self.boundaries.pop_front() {
                self.track = boundary.audible_track;
            }
            let rel_pos = abs_pos.saturating_sub(self.track.start_ms);
            let _ = self.sink.flush();
            self.ring.set_eof(false);
            self.dsp.reset();
            self.pending_push_offset = 0;
            self.pending_push_len = 0;
            self.boundaries.clear();
            self.reset_render_clock();
            self.track_seek_base_frames = ms_to_frames(rel_pos, self.track.format.sample_rate);
            self.track_pushed_frames = 0;
            self.decoder_eof = self.track.session.is_eof();
            self.tail_drained = false;
            self.shared.position_ms.store(rel_pos, Ordering::Release);
            self.shared
                .is_eof
                .store(self.decoder_eof, Ordering::Release);
            if !self.paused_applied && !self.decoder_eof {
                self.shared.is_playing.store(true, Ordering::Release);
            }
            rel_pos
        });

        let mut mb = lock_unpoison(&self.shared.mailbox);
        // Drop any preload on a successful seek. Kotlin rechecks the current queue.
        if result.is_ok() && mb.pending_primary.is_none() {
            mb.next_track = None;
            mb.active_format = Some(self.track.format);
        }
        mb.seek_result = result;
        mb.seek_completed_seq = req.seq;
        self.shared.cv.notify_all();
    }

    fn handle_track_eof(&mut self) {
        if !self.try_gapless_handoff() {
            self.decoder_eof = true;
        }
    }

    fn try_gapless_handoff(&mut self) -> bool {
        let candidate = {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            if mb.pending_primary.is_some() {
                return false;
            }
            match mb.next_track.as_ref() {
                Some(next)
                    if next.format.sample_rate == self.track.format.sample_rate
                        && next.format.channels == self.track.format.channels
                        && next.format.bit_depth == self.track.format.bit_depth =>
                {
                    mb.next_track.take()
                }
                _ => None,
            }
        };
        let Some(next) = candidate else {
            return false;
        };

        let end_sink_frame = self
            .sink_base_frame
            .saturating_add(self.track_pushed_frames);
        let next_format = next.format;
        let next_eof = next.session.is_eof();
        let next_duration_ms = next.duration_ms;
        self.boundaries.push_back(PendingBoundary {
            audible_track: std::mem::replace(&mut self.track, next),
            end_sink_frame,
            next_duration_ms,
        });
        self.decoder_eof = next_eof;
        self.tail_drained = false;
        self.ring.set_eof(false);

        let mut mb = lock_unpoison(&self.shared.mailbox);
        mb.active_format = Some(next_format);
        true
    }

    fn process_dsp_block(&mut self, frames: usize, ch: usize) {
        if !self.dsp.is_active() {
            return;
        }
        if ch == 2 {
            self.dsp.process(&mut self.decode_buf[..frames * 2]);
        } else if ch == 1 {
            // Upmix mono -> stereo scratch, run stereo DSP chain, fold back to mono.
            let needed = frames * 2;
            if self.stereo_scratch.len() < needed {
                self.stereo_scratch.resize(needed, 0.0);
            }
            for i in 0..frames {
                let s = self.decode_buf[i];
                self.stereo_scratch[i * 2] = s;
                self.stereo_scratch[i * 2 + 1] = s;
            }
            self.dsp.process(&mut self.stereo_scratch[..needed]);
            for i in 0..frames {
                self.decode_buf[i] =
                    0.5 * (self.stereo_scratch[i * 2] + self.stereo_scratch[i * 2 + 1]);
            }
        }
    }

    fn drain_dsp_tail(&mut self) -> usize {
        if !self.dsp.is_active() {
            return 0;
        }
        let ch = usize::from(self.track.format.channels.max(1));
        if ch == 2 {
            let max_samples = self.block_frames * 2;
            if self.decode_buf.len() < max_samples {
                self.decode_buf.resize(max_samples, 0.0);
            }
            let n = self.dsp.drain_tail(&mut self.decode_buf[..max_samples]);
            if n > 0 {
                self.tap_telemetry(&self.decode_buf[..n], 2);
                let frames = n / 2;
                self.track_pushed_frames = self.track_pushed_frames.saturating_add(frames as u64);
                self.queue_push(n);
            }
            n
        } else if ch == 1 {
            let max_samples = self.block_frames * 2;
            if self.stereo_scratch.len() < max_samples {
                self.stereo_scratch.resize(max_samples, 0.0);
            }
            let n = self.dsp.drain_tail(&mut self.stereo_scratch[..max_samples]);
            if n > 0 {
                let frames = n / 2;
                for i in 0..frames {
                    self.decode_buf[i] =
                        0.5 * (self.stereo_scratch[i * 2] + self.stereo_scratch[i * 2 + 1]);
                }
                self.tap_telemetry(&self.decode_buf[..frames], 1);
                self.track_pushed_frames = self.track_pushed_frames.saturating_add(frames as u64);
                self.queue_push(frames);
            }
            n
        } else {
            0
        }
    }

    fn queue_push(&mut self, sample_count: usize) {
        let pushed = self.ring.push(&self.decode_buf[..sample_count]);
        if pushed < sample_count {
            self.pending_push_offset = pushed;
            self.pending_push_len = sample_count;
        } else {
            self.pending_push_offset = 0;
            self.pending_push_len = 0;
        }
    }

    fn flush_pending_push(&mut self) -> bool {
        if self.pending_push_offset >= self.pending_push_len {
            return true;
        }
        let pushed = self
            .ring
            .push(&self.decode_buf[self.pending_push_offset..self.pending_push_len]);
        self.pending_push_offset += pushed;
        if self.pending_push_offset >= self.pending_push_len {
            self.pending_push_offset = 0;
            self.pending_push_len = 0;
            true
        } else {
            false
        }
    }

    fn tap_telemetry(&self, samples: &[f32], ch: usize) {
        self.shared.meter.push(samples, ch);
        if !self.shared.telemetry_enabled.load(Ordering::Acquire) {
            return;
        }
        let mut engine = lock_unpoison(&self.shared.telemetry);
        engine.push_interleaved_f32(samples, self.track.format.sample_rate, ch);
    }

    fn reset_render_clock(&mut self) {
        self.sink_base_frame = self.sink.frames_played();
        self.last_sink_read = self.sink_base_frame;
        self.render_clock = self.sink_base_frame;
    }

    fn update_telemetry_position(&mut self) {
        // A backwards HAL read cannot undo played frames. Resume counting from
        // the new reading without moving queued boundaries or guessing lost time.
        let read = self.sink.frames_played();
        self.render_clock = self
            .render_clock
            .saturating_add(read.saturating_sub(self.last_sink_read));
        self.last_sink_read = read;

        // The device clock includes silence supplied on callback starvation.
        // Bound it by actual PCM removed from the ring, while still respecting
        // a slower device clock. Partially submitted blocks also count as queued.
        let pending = self
            .pending_push_len
            .saturating_sub(self.pending_push_offset)
            / self.ring.channels();
        let queued = self.ring.queued_frames().saturating_add(pending);
        let consumed = self.track_pushed_frames.saturating_sub(queued as u64);
        let played_total = self
            .render_clock
            .min(self.sink_base_frame.saturating_add(consumed));

        // Advance past any gapless track boundaries that have played out of the ring.
        while let Some(front) = self.boundaries.front() {
            if played_total >= front.end_sink_frame {
                // Serialize rollover with a new open, which invalidates old boundaries.
                let mb = lock_unpoison(&self.shared.mailbox);
                if mb.pending_primary.is_some() || !mb.running {
                    return;
                }
                let front = self.boundaries.pop_front().unwrap();
                let prev_base = self.sink_base_frame;
                self.sink_base_frame = front.end_sink_frame;
                self.track_seek_base_frames = 0;
                self.track_pushed_frames = self
                    .track_pushed_frames
                    .saturating_sub(front.end_sink_frame.saturating_sub(prev_base));
                self.active_duration_ms = front.next_duration_ms;
                self.shared
                    .duration_ms
                    .store(self.active_duration_ms, Ordering::Release);
                self.shared.position_ms.store(0, Ordering::Release);
                self.shared
                    .gapless_transition_count
                    .fetch_add(1, Ordering::Release);
            } else {
                break;
            }
        }

        let sr = self.track.format.sample_rate;
        let consumed_in_track = played_total.saturating_sub(self.sink_base_frame);
        let rel_frames = self
            .track_seek_base_frames
            .saturating_add(consumed_in_track);
        let mut pos_ms = frames_to_ms(rel_frames, sr);
        if self.active_duration_ms > 0 {
            pos_ms = pos_ms.min(self.active_duration_ms);
        }
        self.shared.position_ms.store(pos_ms, Ordering::Release);
        self.shared
            .underrun_count
            .store(self.sink.underrun_count(), Ordering::Release);
    }
}

/// Thread-safe Rust audio playback engine driving `DecodeSession` -> `RustDspChain` -> `AudioOutputSink`.
///
/// Only reports factual [`GrantedOutputFacts`] and DSP active state; never computes `OutputStatus`.
pub struct PlaybackEngine {
    shared: Arc<EngineShared>,
    weak_device: bool,
    device_id: Option<i32>,
    use_mock: bool,
    worker: Mutex<Option<JoinHandle<()>>>,
}

impl PlaybackEngine {
    /// Creates an engine using `AaudioSink` on Android and `MockAudioSink` on host platforms.
    pub fn new_native(weak_device: bool, device_id: Option<i32>) -> Self {
        Self::new_with_config(weak_device, device_id, cfg!(not(target_os = "android")))
    }

    /// Creates an engine with explicit mock selection (useful for host and on-device tests).
    pub fn new_with_config(weak_device: bool, device_id: Option<i32>, use_mock: bool) -> Self {
        Self {
            shared: Arc::new(EngineShared::new()),
            weak_device,
            device_id,
            use_mock,
            worker: Mutex::new(None),
        }
    }

    /// Opens an audio file descriptor with optional CUE sub-track bounds (`end_ms == 0` means EOF).
    pub fn open_fd(
        &self,
        input_fd: i32,
        hint_ext: Option<&str>,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<DecodedFormat, PlayerError> {
        let slot =
            open_session_with_range(DecodeSession::open_fd(input_fd, hint_ext), start_ms, end_ms)?;
        Ok(self.install_primary(slot))
    }

    /// Opens a local audio file path with optional CUE sub-track bounds (`end_ms == 0` means EOF).
    pub fn open_path(
        &self,
        path: &Path,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<DecodedFormat, PlayerError> {
        let slot = open_session_with_range(DecodeSession::open_path(path), start_ms, end_ms)?;
        Ok(self.install_primary(slot))
    }

    fn install_primary(&self, slot: TrackSlot) -> DecodedFormat {
        let format = slot.format;
        let duration_ms = slot.duration_ms;
        let eof = slot.session.is_eof();
        let mut mb = lock_unpoison(&self.shared.mailbox);
        mb.pending_primary = Some(slot);
        self.shared
            .gapless_transition_count
            .store(0, Ordering::Release);
        mb.next_track = None;
        mb.active_format = Some(format);
        self.shared
            .duration_ms
            .store(duration_ms, Ordering::Release);
        self.shared.position_ms.store(0, Ordering::Release);
        self.shared.is_eof.store(eof, Ordering::Release);
        drop(mb);
        self.shared.cv.notify_all();
        format
    }

    /// Pre-opens the next track from an fd for gapless handoff.
    /// Returns `Ok(true)` if `(sample_rate, channels)` matches the current track, `Ok(false)` otherwise.
    pub fn queue_next_fd(
        &self,
        input_fd: i32,
        hint_ext: Option<&str>,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<bool, PlayerError> {
        let slot =
            open_session_with_range(DecodeSession::open_fd(input_fd, hint_ext), start_ms, end_ms)?;
        Ok(self.try_install_next(slot))
    }

    /// Pre-opens the next track from a path for gapless handoff.
    /// Returns `Ok(true)` if `(sample_rate, channels)` matches the current track, `Ok(false)` otherwise.
    pub fn queue_next_path(
        &self,
        path: &Path,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<bool, PlayerError> {
        let slot = open_session_with_range(DecodeSession::open_path(path), start_ms, end_ms)?;
        Ok(self.try_install_next(slot))
    }

    fn try_install_next(&self, slot: TrackSlot) -> bool {
        let mut mb = lock_unpoison(&self.shared.mailbox);
        let matches = mb.active_format.is_some_and(|cur| {
            cur.sample_rate == slot.format.sample_rate
                && cur.channels == slot.format.channels
                && cur.bit_depth == slot.format.bit_depth
        });
        if matches {
            mb.next_track = Some(slot);
            drop(mb);
            self.shared.cv.notify_all();
            true
        } else {
            mb.next_track = None;
            false
        }
    }

    /// Starts playback on a dedicated background producer thread.
    pub fn play(&self) -> Result<(), PlayerError> {
        // Ensure any previous thread has fully exited before starting a new one.
        let prev = lock_unpoison(&self.worker).take();
        if let Some(handle) = prev {
            {
                let mut mb = lock_unpoison(&self.shared.mailbox);
                mb.running = false;
                mb.paused = true;
            }
            self.shared.cv.notify_all();
            let _ = handle.join();
        }

        let (track, dsp_cfg, dsp_gen) = {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            let Some(track) = mb.pending_primary.take() else {
                return Err(PlayerError::Decode {
                    msg: "No track opened".into(),
                });
            };
            mb.active_format = Some(track.format);
            let cfg = mb.dsp_config.clone();
            let gen = self.shared.dsp_gen.load(Ordering::Acquire);
            (track, cfg, gen)
        };

        let opts = SinkOptions {
            weak_device: self.weak_device,
            device_id: self.device_id,
            use_mock: self.use_mock,
        };
        let mut sink = match ActiveSink::open(track.format, opts) {
            Ok(s) => s,
            Err(e) => {
                // Restore pending track so callers can retry or inspect state.
                let mut mb = lock_unpoison(&self.shared.mailbox);
                mb.pending_primary = Some(track);
                return Err(e);
            }
        };

        if let Err(e) = sink.start() {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            mb.pending_primary = Some(track);
            return Err(e);
        }

        let facts = sink.granted_facts();
        let eof = track.session.is_eof();
        {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            mb.running = true;
            mb.paused = false;
            mb.granted_facts = Some(facts);
        }
        self.shared.is_eof.store(eof, Ordering::Release);
        self.shared.is_playing.store(!eof, Ordering::Release);
        self.shared.underrun_count.store(0, Ordering::Release);

        let ctx = ProducerContext::new(
            Arc::clone(&self.shared),
            opts,
            track,
            sink,
            &dsp_cfg,
            dsp_gen,
        );

        let handle = thread::Builder::new()
            .name("dazzit-playback".into())
            .spawn(move || ctx.run())
            .map_err(|e| PlayerError::Output {
                msg: format!("Failed to spawn playback thread: {e}"),
            })?;

        *lock_unpoison(&self.worker) = Some(handle);
        Ok(())
    }

    pub fn pause(&self) {
        let mut mb = lock_unpoison(&self.shared.mailbox);
        if !mb.running {
            return;
        }
        mb.paused = true;
        drop(mb);
        self.shared.is_playing.store(false, Ordering::Release);
        self.shared.cv.notify_all();
    }

    pub fn resume(&self) {
        let mut mb = lock_unpoison(&self.shared.mailbox);
        if !mb.running {
            return;
        }
        mb.paused = false;
        if !self.shared.is_eof.load(Ordering::Acquire) {
            self.shared.is_playing.store(true, Ordering::Release);
        }
        drop(mb);
        self.shared.cv.notify_all();
    }

    /// Seeks relative to the current track's start offset (`0..=duration_ms`).
    pub fn seek_ms(&self, position_ms: u64) -> Result<u64, PlayerError> {
        let mut mb = lock_unpoison(&self.shared.mailbox);
        if !mb.running {
            let Some(slot) = mb.pending_primary.as_mut() else {
                return Err(PlayerError::Decode {
                    msg: "No active track to seek".into(),
                });
            };
            let clamped = if slot.duration_ms > 0 {
                position_ms.min(slot.duration_ms)
            } else {
                position_ms
            };
            let target_abs = slot.start_ms.saturating_add(clamped);
            let abs_pos = slot.seek_absolute(target_abs)?;
            let rel_pos = abs_pos.saturating_sub(slot.start_ms);
            self.shared.position_ms.store(rel_pos, Ordering::Release);
            self.shared
                .is_eof
                .store(slot.session.is_eof(), Ordering::Release);
            return Ok(rel_pos);
        }

        let seq = mb.next_seek_seq;
        mb.next_seek_seq = mb.next_seek_seq.wrapping_add(1).max(1);
        mb.pending_seek = Some(SeekRequest {
            seq,
            target_rel_ms: position_ms,
        });
        self.shared.cv.notify_all();

        loop {
            if mb.seek_completed_seq >= seq {
                return std::mem::replace(&mut mb.seek_result, Ok(0));
            }
            if !mb.running {
                return Err(PlayerError::Decode {
                    msg: "Playback stopped during seek".into(),
                });
            }
            mb = self.shared.cv.wait(mb).unwrap_or_else(|e| e.into_inner());
        }
    }

    /// Stops playback cleanly and joins the background producer thread.
    pub fn stop(&self) {
        let handle = lock_unpoison(&self.worker).take();
        {
            let mut mb = lock_unpoison(&self.shared.mailbox);
            mb.running = false;
            mb.paused = true;
            mb.pending_seek = None;
            mb.pending_primary = None;
            mb.next_track = None;
            mb.active_format = None;
            mb.granted_facts = None;
        }
        self.shared.is_playing.store(false, Ordering::Release);
        self.shared.cv.notify_all();
        if let Some(h) = handle {
            let _ = h.join();
        }
        self.shared.meter.poll(false);
        if self.shared.telemetry_enabled.load(Ordering::Acquire) {
            lock_unpoison(&self.shared.telemetry).mark_idle();
        }
    }

    pub fn set_dsp_peq(&self, preset: Option<PeqPreset>) {
        self.shared.update_dsp(|cfg| cfg.peq = preset);
    }

    pub fn set_dsp_crossfeed(&self, level: CrossfeedLevel) {
        self.shared.update_dsp(|cfg| cfg.crossfeed = level);
    }

    pub fn set_dsp_loudness(&self, settings: Iso226LoudnessSettings) {
        self.shared.update_dsp(|cfg| cfg.loudness = settings);
    }

    pub fn set_dsp_limiter(&self, settings: LookaheadLimiterSettings) {
        self.shared.update_dsp(|cfg| cfg.limiter = settings);
    }

    pub fn set_dsp_texture(&self, settings: TextureSettings) {
        self.shared.update_dsp(|cfg| cfg.texture = settings);
    }

    pub fn set_dsp_replay_gain(&self, enabled: bool, gain_db: f32, glide: bool) {
        self.shared.update_dsp(|cfg| {
            cfg.replay_gain_enabled = enabled;
            cfg.replay_gain_db = gain_db;
            cfg.replay_gain_glide = glide;
        });
    }

    pub fn set_dsp_tube_amp(
        &self,
        enabled: bool,
        topology: u8,
        drive: f32,
        bias_asymmetry: f32,
        transformer_warmth: f32,
        wet_mix: f32,
    ) {
        self.shared.update_dsp(|cfg| {
            cfg.tube = TubeAmpSettings::new(
                enabled,
                topology,
                drive,
                bias_asymmetry,
                transformer_warmth,
                wet_mix,
            );
        });
    }

    pub fn set_dsp_r2r_dac(
        &self,
        enabled: bool,
        topology: u8,
        ladder_texture: f32,
        nos_rolloff: f32,
        analog_warmth: f32,
        wet_mix: f32,
    ) {
        self.shared.update_dsp(|cfg| {
            cfg.dac = R2rDacSettings::new(
                enabled,
                topology,
                ladder_texture,
                nos_rolloff,
                analog_warmth,
                wet_mix,
            );
        });
    }

    pub fn set_dsp_dynamics(&self, compressor_mode: u8, soft_limiter: bool, channel_balance: f32) {
        self.shared.update_dsp(|cfg| {
            cfg.dynamics = DynamicsSettings::new(compressor_mode, soft_limiter, channel_balance);
        });
    }

    pub fn set_dsp_impulse_pcm(
        &self,
        enabled: bool,
        sample_rate: u32,
        channels: u8,
        pcm_le_bytes: Vec<u8>,
    ) {
        // Validate and unpack the planes before locking the producer mailbox.
        let wave = if enabled {
            planar_impulse(sample_rate, channels, &pcm_le_bytes).map(Arc::new)
        } else {
            None
        };
        self.shared.update_dsp(|cfg| {
            cfg.impulse_enabled = wave.is_some();
            cfg.impulse = wave;
            cfg.impulse_revision = cfg.impulse_revision.wrapping_add(1);
        });
    }

    pub fn set_volume_linear(&self, gain: f32) {
        self.shared.update_dsp(|cfg| {
            cfg.volume_linear = if gain.is_finite() { gain.max(0.0) } else { 1.0 };
        });
    }

    pub fn poll_meter_pcm(&self, watching: bool) -> Vec<u8> {
        self.shared.meter.poll(watching)
    }

    pub fn set_telemetry_enabled(&self, enabled: bool) {
        self.shared
            .telemetry_enabled
            .store(enabled, Ordering::Release);
        let mut engine = lock_unpoison(&self.shared.telemetry);
        engine.set_active_readers(enabled);
        if !enabled {
            engine.mark_idle();
        }
    }

    pub fn position_ms(&self) -> u64 {
        self.shared.position_ms.load(Ordering::Acquire)
    }

    pub fn duration_ms(&self) -> u64 {
        self.shared.duration_ms.load(Ordering::Acquire)
    }

    pub fn is_playing(&self) -> bool {
        self.shared.is_playing.load(Ordering::Acquire)
    }

    pub fn is_eof(&self) -> bool {
        self.shared.is_eof.load(Ordering::Acquire)
    }

    pub fn is_dsp_active(&self) -> bool {
        self.shared.is_dsp_active.load(Ordering::Acquire)
    }

    /// Number of queued track boundaries consumed by the sink since the last open.
    pub fn gapless_transition_count(&self) -> u64 {
        self.shared.gapless_transition_count.load(Ordering::Acquire)
    }

    pub fn underrun_count(&self) -> u32 {
        self.shared.underrun_count.load(Ordering::Acquire)
    }

    pub fn granted_facts(&self) -> Option<GrantedOutputFacts> {
        lock_unpoison(&self.shared.mailbox).granted_facts
    }

    pub fn take_telemetry_snapshot(&self, bin_count: usize) -> Option<TelemetrySnapshot> {
        if !self.shared.telemetry_enabled.load(Ordering::Acquire) {
            return None;
        }
        let now_ms = self.shared.elapsed_ms();
        let mut engine = lock_unpoison(&self.shared.telemetry);
        Some(engine.compute_snapshot(bin_count, now_ms, TELEMETRY_MIN_INTERVAL_MS))
    }
}

impl Drop for PlaybackEngine {
    fn drop(&mut self) {
        self.stop();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::{FilterKind, PeqBand};
    use crate::output::OutputBackendKind;
    use std::f32::consts::TAU;
    use std::fs;
    use std::path::PathBuf;
    use std::sync::atomic::AtomicUsize;

    static TEMP_SEQ: AtomicUsize = AtomicUsize::new(0);

    struct TempWav {
        path: PathBuf,
    }

    impl TempWav {
        fn new(name: &str, sample_rate: u32, channels: u16, frames: u32, freq_hz: f32) -> Self {
            let id = TEMP_SEQ.fetch_add(1, Ordering::Relaxed);
            let pid = std::process::id();
            let path = std::env::temp_dir().join(format!("dazzit_pb_{pid}_{id}_{name}.wav"));
            let bytes = build_wav_s16(sample_rate, channels, frames, freq_hz, 0.7);
            fs::write(&path, bytes).expect("write temp wav");
            Self { path }
        }
    }

    impl Drop for TempWav {
        fn drop(&mut self) {
            let _ = fs::remove_file(&self.path);
        }
    }

    fn build_wav_s16(
        sample_rate: u32,
        channels: u16,
        frames: u32,
        freq_hz: f32,
        amplitude: f32,
    ) -> Vec<u8> {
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
            let s = ((t * freq_hz * TAU).sin() * amplitude * i16::MAX as f32) as i16;
            for _ in 0..channels {
                buf.extend_from_slice(&s.to_le_bytes());
            }
        }
        buf
    }

    #[test]
    fn stereo_bass_and_transients_survive_native_decode_and_output() {
        for (rate, weak_device) in [(44_100, true), (48_000, false)] {
            let frames = 6_123;
            let wav = TempWav::new("bass", rate, 2, frames, 0.0);
            let mut data = fs::read(&wav.path).unwrap();
            let mut expected = Vec::new();
            for n in 0..frames {
                let phase = n as f32 * TAU / rate as f32;
                let bass = ((phase * 31.0).sin() * 1024.0) as i16;
                let pair = match n {
                    0..=1499 => [bass, 0],
                    1500..=2999 => [0, bass],
                    3000..=4499 => [bass, bass],
                    4500 => [-30_000, 30_000],
                    _ => [bass, ((phase * 47.0).sin() * 512.0) as i16],
                };
                expected.extend(pair);
            }
            for (bytes, sample) in data[44..].as_chunks_mut::<2>().0.iter_mut().zip(&expected) {
                bytes.copy_from_slice(&sample.to_le_bytes());
            }
            fs::write(&wav.path, data).unwrap();
            let engine = PlaybackEngine::new_with_config(weak_device, None, true);
            engine.open_path(&wav.path, 0, 0).unwrap();
            let track = lock_unpoison(&engine.shared.mailbox)
                .pending_primary
                .take()
                .unwrap();
            let opts = SinkOptions {
                weak_device,
                device_id: None,
                use_mock: true,
            };
            let mut sink = ActiveSink::open(track.format, opts).unwrap();
            sink.start().unwrap();
            let mut ctx = ProducerContext::new(
                engine.shared.clone(),
                opts,
                track,
                sink,
                &DspConfig::default(),
                0,
            );
            assert!(!ctx.dsp.is_active());
            let mut cursor = 0;
            loop {
                let n = ctx
                    .track
                    .session
                    .read_f32_into(&mut ctx.decode_buf)
                    .unwrap();
                if n == 0 {
                    break;
                }
                ctx.process_dsp_block(n, 2);
                ctx.queue_push(n * 2);
                let mut out = vec![0; n * 2];
                crate::output::aaudio::render_i16(&ctx.ring, &mut out);
                for (index, &sample) in out.iter().enumerate() {
                    let target = expected[cursor + index];
                    assert_eq!(ctx.decode_buf[index], f32::from(target) / 32768.0);
                    assert_eq!(sample, target);
                }
                cursor += n * 2;
            }
            assert_eq!(cursor, expected.len());
        }
    }

    fn wait_until(timeout_ms: u64, mut cond: impl FnMut() -> bool) -> bool {
        let start = Instant::now();
        let limit = Duration::from_millis(timeout_ms);
        while start.elapsed() < limit {
            if cond() {
                return true;
            }
            thread::sleep(Duration::from_millis(10));
        }
        cond()
    }

    fn sample_peq_boost() -> PeqPreset {
        PeqPreset {
            name: "Boost".into(),
            preamp_db: 0.0,
            bands: vec![PeqBand {
                enabled: true,
                kind: FilterKind::Peaking,
                freq_hz: 1_000.0,
                gain_db: 4.0,
                q: 1.0,
            }],
        }
    }

    #[test]
    fn engine_is_send_and_sync() {
        fn assert_send_sync<T: Send + Sync>() {}
        assert_send_sync::<PlaybackEngine>();
    }

    #[test]
    fn open_path_with_cue_range_plays_to_end_and_reports_facts() {
        let wav = TempWav::new("cue", 48_000, 2, 48_000, 440.0); // 1000 ms
        let engine = PlaybackEngine::new_with_config(false, Some(7), true);
        let fmt = engine.open_path(&wav.path, 200, 380).expect("open cue");
        assert_eq!(fmt.sample_rate, 48_000);
        assert_eq!(fmt.channels, 2);
        assert_eq!(engine.duration_ms(), 180);

        engine.play().expect("play");
        let facts = engine.granted_facts().expect("facts");
        assert_eq!(facts.backend, OutputBackendKind::Mock);
        assert_eq!(facts.sample_rate, 48_000);
        assert_eq!(facts.channels, 2);
        assert_eq!(facts.device_id, 7);

        assert!(
            wait_until(2_500, || engine.is_eof()),
            "cue did not reach EOF"
        );
        assert!(!engine.is_playing());
        assert!(
            (170..=180).contains(&engine.position_ms()),
            "unexpected cue end pos={}",
            engine.position_ms()
        );
        assert_eq!(engine.underrun_count(), 0);
        engine.stop();
        assert!(engine.granted_facts().is_none());
    }

    #[test]
    fn disconnect_retires_main_without_completing_track_or_allowing_resume() {
        for paused in [false, true] {
            let wav = TempWav::new("disconnected", 48_000, 2, 48_000, 440.0);
            let engine = PlaybackEngine::new_with_config(false, Some(7), true);
            engine.open_path(&wav.path, 0, 0).unwrap();
            let mut sink = MockAudioSink::new(AudioOutputConfig::new(48_000, 2));
            sink.start().unwrap();
            sink.set_disconnected(true);
            let mut mb = lock_unpoison(&engine.shared.mailbox);
            mb.running = true;
            mb.paused = paused;
            mb.granted_facts = Some(sink.granted_facts());
            let track = mb.pending_primary.take().unwrap();
            let cfg = mb.dsp_config.clone();
            drop(mb);
            engine.shared.is_playing.store(true, Ordering::Release);
            let ctx = ProducerContext::new(
                engine.shared.clone(),
                SinkOptions {
                    weak_device: false,
                    device_id: Some(7),
                    use_mock: true,
                },
                track,
                ActiveSink::Mock(sink),
                &cfg,
                0,
            );
            *lock_unpoison(&engine.worker) = Some(thread::spawn(move || ctx.run()));
            assert!(wait_until(800, || engine.granted_facts().is_none()));
            engine.resume();
            assert!(!engine.is_playing());
            assert!(!engine.is_eof());
            assert!(engine.seek_ms(20).is_err());
            engine.stop();
        }
    }

    #[test]
    fn worker_refreshes_stale_route_during_playback_and_pause() {
        let wav = TempWav::new("route", 48_000, 2, 96_000, 440.0);
        let engine = PlaybackEngine::new_with_config(false, Some(7), true);
        engine.open_path(&wav.path, 0, 0).unwrap();
        engine.play().unwrap();
        for paused in [false, true, false] {
            if paused {
                engine.pause();
            } else {
                engine.resume();
            }
            let mut mb = lock_unpoison(&engine.shared.mailbox);
            mb.granted_facts.as_mut().unwrap().device_id = 99;
            drop(mb);
            assert!(wait_until(800, || engine
                .granted_facts()
                .is_some_and(|f| f.device_id == 7)));
        }
        engine.stop();
        assert!(engine.granted_facts().is_none());
    }

    #[test]
    fn play_pause_resume_seek_eof_lifecycle() {
        let wav = TempWav::new("lifecycle", 48_000, 2, 36_000, 1_000.0); // 750 ms
        let engine = PlaybackEngine::new_with_config(false, None, true);
        engine.open_path(&wav.path, 0, 0).expect("open");
        assert_eq!(engine.duration_ms(), 750);

        engine.play().expect("play");
        assert!(engine.is_playing());
        assert!(wait_until(1_500, || engine.position_ms() >= 80));

        engine.pause();
        assert!(!engine.is_playing());
        let paused_pos = engine.position_ms();
        thread::sleep(Duration::from_millis(80));
        let still_paused = engine.position_ms();
        assert!(
            still_paused.abs_diff(paused_pos) <= 15,
            "position drifted while paused: {paused_pos} -> {still_paused}"
        );

        let seeked = engine.seek_ms(600).expect("seek");
        assert!((580..=620).contains(&seeked), "unexpected seeked={seeked}");

        engine.resume();
        assert!(engine.is_playing());
        assert!(
            wait_until(2_000, || engine.is_eof()),
            "did not reach EOF after resume"
        );
        assert!(!engine.is_playing());
        assert_eq!(engine.position_ms(), 750);
    }

    #[test]
    fn gapless_queue_matches_and_rejects_mismatched_formats() {
        let t1 = TempWav::new("gap1", 48_000, 2, 7_200, 440.0); // 150 ms
        let t2 = TempWav::new("gap2", 48_000, 2, 7_200, 880.0); // 150 ms
        let bad_rate = TempWav::new("bad_rate", 44_100, 2, 4_410, 440.0);
        let bad_ch = TempWav::new("bad_ch", 48_000, 1, 4_800, 440.0);

        let engine = PlaybackEngine::new_with_config(false, None, true);
        engine.open_path(&t1.path, 0, 0).expect("open t1");

        assert!(!engine
            .queue_next_path(&bad_rate.path, 0, 0)
            .expect("queue bad rate"));
        assert!(!engine
            .queue_next_path(&bad_ch.path, 0, 0)
            .expect("queue bad ch"));
        let mut bad_depth =
            open_session_with_range(DecodeSession::open_path(&t2.path), 0, 0).unwrap();
        bad_depth.format.bit_depth = 24;
        assert!(!engine.try_install_next(bad_depth));
        assert!(engine.queue_next_path(&t2.path, 0, 0).expect("queue t2"));

        engine.play().expect("play");
        assert!(
            wait_until(3_000, || engine.is_eof()),
            "gapless pair did not finish"
        );
        assert!(!engine.is_playing());
        assert_eq!(engine.underrun_count(), 0);
        assert_eq!(engine.gapless_transition_count(), 1);
        engine.open_path(&t1.path, 0, 0).unwrap();
        assert_eq!(engine.gapless_transition_count(), 0);
    }

    #[cfg(unix)]
    #[test]
    fn fd_cue_ranges_stop_exactly_and_count_only_consumed_boundaries() {
        check_fd_boundary(CallbackCase::Normal);
    }

    #[cfg(unix)]
    #[test]
    fn gapless_boundary_excludes_callback_starvation_silence() {
        check_fd_boundary(CallbackCase::Starved);
    }

    #[cfg(unix)]
    #[test]
    fn gapless_boundary_survives_render_clock_reset() {
        check_fd_boundary(CallbackCase::Reset);
    }

    #[cfg(unix)]
    #[test]
    fn partial_callback_underrun_does_not_skip_the_rest_of_a_cue() {
        check_fd_boundary(CallbackCase::Partial);
    }

    #[cfg(unix)]
    enum CallbackCase {
        Normal,
        Starved,
        Reset,
        Partial,
    }

    #[cfg(unix)]
    fn check_fd_boundary(case: CallbackCase) {
        use std::os::fd::IntoRawFd;
        let wav = TempWav::new("cue_fd", 48_000, 2, 48_000, 440.0);
        // Each stereo frame has a unique marker across the two cue ranges.
        let mut data = build_wav_s16(48_000, 2, 48_000, 0.0, 0.0);
        for frame in 4800..7200 {
            let offset = 44 + frame * 4;
            let value = frame as i16;
            data[offset..offset + 2].copy_from_slice(&value.to_le_bytes());
            data[offset + 2..offset + 4].copy_from_slice(&(-value).to_le_bytes());
        }
        fs::write(&wav.path, data).unwrap();
        let markers = |first: usize, count: usize| -> Vec<f32> {
            (first..first + count)
                .flat_map(|frame| {
                    let x = frame as f32 / 32768.0;
                    [x, -x]
                })
                .collect()
        };
        let partial = matches!(case, CallbackCase::Partial);
        let reset_clock = matches!(case, CallbackCase::Reset);
        let startup_padding = if matches!(case, CallbackCase::Starved | CallbackCase::Reset) {
            480
        } else {
            0
        };
        let fd = || fs::File::open(&wav.path).unwrap().into_raw_fd();
        let engine = PlaybackEngine::new_with_config(false, None, true);
        engine.open_fd(fd(), Some("wav"), 100, 120).unwrap();
        assert!(engine.queue_next_fd(fd(), Some("wav"), 120, 150).unwrap());
        assert_eq!(engine.duration_ms(), 20);
        assert_eq!(engine.gapless_transition_count(), 0);

        // Step the mock device explicitly so decode-ahead and playback cannot race the test.
        let mut mb = lock_unpoison(&engine.shared.mailbox);
        mb.running = true;
        let track = mb.pending_primary.take().unwrap();
        drop(mb);
        let opts = SinkOptions {
            weak_device: startup_padding > 0,
            device_id: None,
            use_mock: true,
        };
        let mut sink = ActiveSink::open(track.format, opts).unwrap();
        sink.start().unwrap();
        let mut ctx = ProducerContext::new(
            engine.shared.clone(),
            opts,
            track,
            sink,
            &DspConfig::default(),
            0,
        );
        let render = |sink: &ActiveSink, frames| match sink {
            ActiveSink::Mock(mock) => mock.render_frames(frames),
            #[cfg(target_os = "android")]
            ActiveSink::Native(_) => unreachable!(),
        };
        if startup_padding > 0 {
            assert_eq!(
                render(&ctx.sink, startup_padding),
                vec![0.0; startup_padding * 2]
            );
        }
        for expected in [960, 1440] {
            let mut frames = 0;
            loop {
                let first_block = partial && expected == 960 && frames == 0;
                let buffer = if first_block {
                    &mut ctx.decode_buf[..960]
                } else {
                    &mut ctx.decode_buf[..]
                };
                let n = ctx.track.session.read_f32_into(buffer).unwrap();
                if n == 0 {
                    break;
                }
                frames += n;
                ctx.track_pushed_frames += n as u64;
                ctx.queue_push(n * 2);
                if first_block {
                    assert_eq!(n, 480);
                    let mut first = markers(4800, 480);
                    first.resize(960 * 2, 0.0);
                    assert_eq!(render(&ctx.sink, 960), first);
                    ctx.update_telemetry_position();
                    assert_eq!(engine.position_ms(), 10);
                    assert_eq!(engine.gapless_transition_count(), 0);
                }
            }
            assert_eq!(frames, expected);
            ctx.handle_track_eof();
        }
        assert!(ctx.decoder_eof);
        let mut next_frame = if partial { 5280 } else { 4800 };
        assert_eq!(ctx.ring.queued_frames(), 7200 - next_frame);
        let steps = [(480, 0, 20), (479, 0, 20), (1, 1, 30), (1440, 1, 30)];
        for (frames, count, duration) in steps.into_iter().skip(usize::from(partial)) {
            assert_eq!(render(&ctx.sink, frames), markers(next_frame, frames));
            next_frame += frames;
            ctx.update_telemetry_position();
            assert_eq!(
                engine.gapless_transition_count(),
                count,
                "queued frames: {}",
                ctx.ring.queued_frames()
            );
            if frames == 480 {
                assert_eq!(engine.position_ms(), 10);
                if reset_clock {
                    match &ctx.sink {
                        ActiveSink::Mock(mock) => mock.reset_render_clock(),
                        #[cfg(target_os = "android")]
                        ActiveSink::Native(_) => unreachable!(),
                    }
                    ctx.update_telemetry_position();
                    assert_eq!(engine.position_ms(), 10);
                    assert_eq!(engine.gapless_transition_count(), 0);
                }
            }
            if frames == 1 {
                assert_eq!(engine.position_ms(), 0);
            }
            assert_eq!(engine.duration_ms(), duration);
        }
        assert_eq!(engine.position_ms(), 30);
        assert_eq!(
            engine.underrun_count(),
            u32::from(startup_padding > 0 || partial)
        );
        engine.open_fd(fd(), Some("wav"), 200, 250).unwrap();
        assert_eq!(engine.gapless_transition_count(), 0);
    }

    #[test]
    fn seek_during_decode_ahead_returns_to_the_audible_cue() {
        let wav = TempWav::new("cue_seek", 48_000, 2, 48_000, 440.0);
        let engine = PlaybackEngine::new_with_config(false, None, true);
        engine.open_path(&wav.path, 100, 300).unwrap();
        assert!(engine.queue_next_path(&wav.path, 300, 600).unwrap());
        let track = lock_unpoison(&engine.shared.mailbox)
            .pending_primary
            .take()
            .unwrap();
        let opts = SinkOptions {
            weak_device: false,
            device_id: None,
            use_mock: true,
        };
        let sink = ActiveSink::open(track.format, opts).unwrap();
        let mut ctx = ProducerContext::new(
            engine.shared.clone(),
            opts,
            track,
            sink,
            &DspConfig::default(),
            0,
        );
        ctx.track_pushed_frames = 9600;
        assert!(ctx.try_gapless_handoff());
        assert_eq!(ctx.track.start_ms, 300);
        ctx.handle_seek(SeekRequest {
            seq: 1,
            target_rel_ms: 50,
        });
        assert_eq!(ctx.track.start_ms, 100);
        assert_eq!(ctx.track.session.position_ms(), 150);
        assert!(ctx.boundaries.is_empty());
        assert_eq!(engine.gapless_transition_count(), 0);
        assert_eq!(engine.duration_ms(), 200);
        assert_eq!(engine.position_ms(), 50);
    }

    fn pcm(values: &[f32]) -> Vec<u8> {
        values.iter().flat_map(|v| v.to_le_bytes()).collect()
    }

    #[test]
    fn impulse_preserves_planes_and_history_until_revision_or_rate_changes() {
        let engine = PlaybackEngine::new_with_config(false, None, true);
        let config = || lock_unpoison(&engine.shared.mailbox).dsp_config.clone();
        let mut chain = RustDspChain::new(48_000);
        engine.set_dsp_impulse_pcm(true, 48_000, 2, pcm(&[1.0, 0.0, 0.0, 0.5]));
        assert!(engine.is_dsp_active());
        config().configure_for_rate(&mut chain, 48_000);
        let delay = chain.latency_frames();
        assert!(delay > 0);
        let mut impulse = [1.0, 1.0];
        chain.process(&mut impulse);
        assert_eq!(impulse, [0.0; 2]);
        // Changing balance must leave the pending impulse inside the FFT.
        engine.set_dsp_dynamics(0, false, 0.25);
        config().apply_to(&mut chain);
        let mut tail = vec![0.0; chain.tail_frames() * 2];
        assert_eq!(chain.drain_tail(&mut tail), tail.len());
        let response = &tail[(delay - 1) * 2..];
        for (actual, expected) in response.iter().zip([0.75, 0.0, 0.0, 0.5]) {
            assert!((actual - expected).abs() < 1e-5);
        }
        config().configure_for_rate(&mut chain, 96_000);
        assert!(chain.latency_frames() > delay);
        assert!(chain.tail_frames() > chain.latency_frames() + 1);
        engine.set_dsp_impulse_pcm(true, 96_000, 1, pcm(&[0.5]));
        config().apply_to(&mut chain);
        assert_eq!(chain.tail_frames(), chain.latency_frames());
        engine.set_dsp_impulse_pcm(false, 96_000, 1, pcm(&[0.5]));
        config().apply_to(&mut chain);
        assert_eq!(chain.tail_frames(), 0);
    }

    #[test]
    fn malformed_impulse_clears_live_filter_and_tail() {
        let engine = PlaybackEngine::new_with_config(false, None, true);
        let mut chain = RustDspChain::new(48_000);
        for (rate, channels, bytes) in [
            (48_000, 1, vec![]),
            (48_000, 1, vec![1, 2, 3]),
            (48_000, 0, pcm(&[1.0])),
            (48_000, 2, pcm(&[1.0])),
            (48_000, 3, pcm(&[1.0; 3])),
            (48_000, 1, pcm(&[f32::NAN])),
            (48_000, 1, pcm(&[0.0])),
            (0, 1, pcm(&[1.0])),
            (8_000, 1, pcm(&vec![1.0; 24_001])),
        ] {
            engine.set_dsp_impulse_pcm(true, 48_000, 4, pcm(&[1.0, 0.0, 0.0, 1.0]));
            lock_unpoison(&engine.shared.mailbox)
                .dsp_config
                .clone()
                .apply_to(&mut chain);
            assert!(chain.is_active());
            engine.set_dsp_impulse_pcm(true, rate, channels, bytes);
            lock_unpoison(&engine.shared.mailbox)
                .dsp_config
                .clone()
                .apply_to(&mut chain);
            assert!(!engine.is_dsp_active());
            assert!(!chain.is_active());
            assert_eq!(chain.drain_tail(&mut [0.0; 8]), 0);
        }
    }

    #[test]
    fn meter_observes_only_new_frames_without_blocking_or_changing_pcm() {
        let meter = MeterWindow::default();
        let stereo = [0.25_f32, -0.125, 0.0, 0.75];
        meter.push(&stereo, 2);
        assert!(meter.poll(true).is_empty());
        let busy = meter.samples.lock().unwrap();
        meter.push(&stereo, 2);
        drop(busy);
        assert!(meter.poll(true).is_empty());
        meter.push(&vec![0.0; 4800], 2);
        meter.push(&stereo, 2);
        let data = meter.poll(true);
        assert_eq!(data.len(), 2048 * 8);
        assert_eq!(&data[data.len() - 16..], pcm(&stereo));
        assert!(meter.poll(true).is_empty());
        meter.push(&stereo, 2);
        assert!(meter.poll(false).is_empty());
        assert!(meter.poll(true).is_empty());
        meter.push(&stereo, 1);
        assert_eq!(meter.poll(true), pcm(&stereo));
    }

    #[test]
    fn managed_playback_feeds_visible_meter_and_stops_on_unsubscribe() {
        let wav = TempWav::new("meter_tap", 48_000, 2, 96_000, 440.0);
        let engine = PlaybackEngine::new_with_config(false, None, true);
        engine.open_path(&wav.path, 0, 0).unwrap();
        engine.play().unwrap();
        assert!(engine.poll_meter_pcm(true).is_empty());
        assert!(wait_until(800, || engine
            .poll_meter_pcm(true)
            .iter()
            .any(|b| *b != 0)));
        engine.poll_meter_pcm(false);
        assert!(!engine.shared.meter.watching.load(Ordering::Acquire));
        engine.stop();
        assert!(engine.poll_meter_pcm(true).is_empty());
    }

    #[test]
    fn live_effect_updates_reach_producer_and_return_to_bypass() {
        let wav = TempWav::new("live_dsp", 48_000, 2, 144_000, 440.0);
        let engine = PlaybackEngine::new_with_config(false, None, true);
        engine.set_telemetry_enabled(true);
        engine.open_path(&wav.path, 0, 0).unwrap();
        engine.play().unwrap();
        let audible = || {
            engine
                .take_telemetry_snapshot(16)
                .is_some_and(|s| s.left_rms_db > -12.0 && s.right_rms_db > -12.0)
        };
        assert!(wait_until(800, audible));
        engine.set_dsp_tube_amp(true, 0, 0.35, 0.4, 0.45, 0.7);
        engine.set_dsp_r2r_dac(true, 1, 0.45, 0.55, 0.45, 0.75);
        engine.set_dsp_impulse_pcm(true, 48_000, 1, pcm(&[1.0]));
        engine.set_dsp_dynamics(1, true, 1.0);
        assert!(wait_until(800, || engine
            .take_telemetry_snapshot(16)
            .is_some_and(
                |s| s.left_rms_db < -55.0 && s.right_rms_db > -30.0
            )));
        assert!(engine.is_dsp_active());
        engine.set_dsp_tube_amp(false, 0, 0.35, 0.4, 0.45, 0.7);
        engine.set_dsp_r2r_dac(false, 1, 0.45, 0.55, 0.45, 0.75);
        engine.set_dsp_impulse_pcm(false, 0, 0, vec![]);
        engine.set_dsp_dynamics(0, false, 0.0);
        assert!(wait_until(800, audible));
        assert!(!engine.is_dsp_active());
        engine.stop();
    }

    #[test]
    fn dsp_active_flag_reflects_each_stage() {
        let engine = PlaybackEngine::new_with_config(false, None, true);
        assert!(!engine.is_dsp_active());

        engine.set_dsp_tube_amp(true, 255, 0.35, 0.4, 0.45, 0.7);
        assert!(engine.is_dsp_active());
        engine.set_dsp_tube_amp(true, 0, 0.35, 0.4, 0.45, 0.005);
        assert!(!engine.is_dsp_active());
        engine.set_dsp_r2r_dac(true, 255, 0.45, 0.55, 0.45, 0.75);
        assert!(engine.is_dsp_active());
        engine.set_dsp_r2r_dac(false, 1, 0.45, 0.55, 0.45, 0.75);
        assert!(!engine.is_dsp_active());
        for (mode, limiter, balance) in [
            (1, false, 0.0),
            (2, false, 0.0),
            (0, true, 0.0),
            (0, false, -1.0),
        ] {
            engine.set_dsp_dynamics(mode, limiter, balance);
            assert!(engine.is_dsp_active());
            engine.set_dsp_dynamics(255, false, 0.005);
            assert!(!engine.is_dsp_active());
        }

        engine.set_dsp_peq(Some(sample_peq_boost()));
        assert!(engine.is_dsp_active());
        engine.set_dsp_peq(None);
        assert!(!engine.is_dsp_active());

        engine.set_dsp_crossfeed(CrossfeedLevel::Light);
        assert!(engine.is_dsp_active());
        engine.set_dsp_crossfeed(CrossfeedLevel::Off);
        assert!(!engine.is_dsp_active());

        engine.set_dsp_limiter(LookaheadLimiterSettings {
            enabled: true,
            ..Default::default()
        });
        assert!(engine.is_dsp_active());
        engine.set_dsp_limiter(LookaheadLimiterSettings::default());
        assert!(!engine.is_dsp_active());

        engine.set_dsp_loudness(Iso226LoudnessSettings {
            enabled: true,
            attenuation_db: -12.0,
            ..Default::default()
        });
        assert!(engine.is_dsp_active());
        engine.set_dsp_loudness(Iso226LoudnessSettings::default());
        assert!(!engine.is_dsp_active());

        engine.set_dsp_texture(TextureSettings {
            vinyl: false,
            tone: 30,
            grain: 0,
        });
        assert!(engine.is_dsp_active());
        engine.set_dsp_texture(TextureSettings::default());
        assert!(!engine.is_dsp_active());

        engine.set_dsp_replay_gain(true, -3.0, false);
        assert!(engine.is_dsp_active());
        engine.set_dsp_replay_gain(false, 0.0, false);
        assert!(!engine.is_dsp_active());

        engine.set_volume_linear(0.5);
        assert!(engine.is_dsp_active());
        engine.set_volume_linear(1.0);
        assert!(!engine.is_dsp_active());
    }

    #[test]
    fn volume_glide_and_telemetry_snapshot() {
        let wav = TempWav::new("vol_tel", 48_000, 2, 48_000, 1_000.0); // 1000 ms
        let engine = PlaybackEngine::new_with_config(false, None, true);
        assert!(engine.take_telemetry_snapshot(32).is_none());

        engine.set_telemetry_enabled(true);
        engine.open_path(&wav.path, 0, 0).expect("open");
        engine.play().expect("play");

        let loud = wait_until(1_500, || {
            engine
                .take_telemetry_snapshot(32)
                .is_some_and(|s| s.is_active && s.left_rms_db > -12.0)
        });
        assert!(loud, "expected active loud telemetry snapshot");
        let full_snap = engine.take_telemetry_snapshot(32).expect("full snap");
        assert_eq!(full_snap.bins.len(), 32);
        assert!(full_snap.left_rms_db > -12.0);
        assert!(full_snap.waveform.iter().any(|&w| w.abs() > 0.2));

        engine.set_volume_linear(0.25);
        assert!(engine.is_dsp_active());
        thread::sleep(Duration::from_millis(120));
        let quiet_snap = engine.take_telemetry_snapshot(32).expect("quiet snap");
        assert!(
            quiet_snap.left_rms_db < full_snap.left_rms_db - 8.0,
            "expected ~12 dB drop: full={} quiet={}",
            full_snap.left_rms_db,
            quiet_snap.left_rms_db
        );

        engine.set_telemetry_enabled(false);
        assert!(engine.take_telemetry_snapshot(32).is_none());
        engine.stop();
    }

    #[test]
    fn mono_playback_with_active_dsp_runs_without_panic() {
        let wav = TempWav::new("mono", 48_000, 1, 9_600, 440.0); // 200 ms mono
        let engine = PlaybackEngine::new_with_config(true, None, true);
        engine.set_telemetry_enabled(true);
        engine.set_dsp_peq(Some(sample_peq_boost()));
        engine.set_dsp_crossfeed(CrossfeedLevel::Medium);
        engine.set_dsp_limiter(LookaheadLimiterSettings {
            enabled: true,
            ..Default::default()
        });
        engine.set_volume_linear(0.8);

        let fmt = engine.open_path(&wav.path, 0, 0).expect("open mono");
        assert_eq!(fmt.channels, 1);
        engine.play().expect("play mono");
        assert!(
            wait_until(2_500, || engine.is_eof()),
            "mono track did not finish"
        );

        let snap = engine.take_telemetry_snapshot(16).expect("mono snap");
        assert_eq!(snap.left_peak_db, snap.right_peak_db);
        engine.stop();
    }

    #[test]
    fn stop_and_reopen_and_drop_leave_no_hung_threads() {
        let wav = TempWav::new("restart", 48_000, 2, 48_000, 440.0);
        let engine = PlaybackEngine::new_with_config(false, None, true);

        engine.open_path(&wav.path, 0, 0).expect("open 1");
        engine.play().expect("play 1");
        assert!(wait_until(1_000, || engine.is_playing()));
        engine.stop();
        assert!(!engine.is_playing());

        engine.open_path(&wav.path, 0, 0).expect("open 2");
        engine.play().expect("play 2");
        assert!(wait_until(1_000, || engine.is_playing()));
        drop(engine);
    }
}
