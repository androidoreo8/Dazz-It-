//! THE BOUNDARY between Rust and Kotlin.
//!
//! Rule: change this file first, then regenerate the Kotlin bindings
//! (`scripts/gen-bindings.sh`). Never hand-write JNI.
//!
//! Rule: Kotlin can *report facts* (`report_output_facts`) but can never
//! *set* the fidelity label. Only `fidelity.rs` produces `OutputStatus`.

use std::sync::{
    atomic::{AtomicBool, Ordering},
    Arc, Mutex,
};

use crate::fidelity;

// ---------------------------------------------------------------------
// Basic types
// ---------------------------------------------------------------------

/// A PCM audio format.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct AudioFormat {
    pub sample_rate: u32,
    pub bit_depth: u16,
    pub channels: u8,
}

/// Which codec a local file uses. Only `Flac`, `Wav` and `Alac` are lossless.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum LocalCodec {
    Flac,
    Wav,
    Alac,
    Mp3,
    Aac,
    Ogg,
    Opus,
}

impl LocalCodec {
    pub fn is_lossless(self) -> bool {
        matches!(self, LocalCodec::Flac | LocalCodec::Wav | LocalCodec::Alac)
    }
}

/// Where the audio comes from.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum TrackSource {
    LocalFile { path: String, codec: LocalCodec },
    PeerStream { peer_id: String },
    YouTubeMusic { video_id: String },
}

// ---------------------------------------------------------------------
// Facts that Kotlin observes about the Android output path
// ---------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum OutputDeviceType {
    UsbDac,
    Bluetooth,
    Speaker,
    Headset,
    Other,
}

/// What the platform actually granted us (not what we asked for).
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum MixerBehavior {
    /// Android 14+ system bit-perfect mixer behavior (Tier A).
    BitPerfect,
    /// We talk to the USB device directly, no Android mixer (Tier B).
    ExclusiveDirect,
    /// Normal Android mixer (Tier C).
    Default,
    Unspecified,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum VolumeMode {
    Hardware,
    Software,
    Unknown,
}

/// `Verified` = Kotlin read it back from the platform.
/// `Assumed`  = Kotlin is guessing. Assumed facts can never yield BitPerfect.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum Verification {
    Verified,
    Assumed,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct OutputFacts {
    /// AudioDeviceInfo id, or -1 if unknown.
    pub device_id: i32,
    pub device_type: OutputDeviceType,
    pub mixer_behavior_granted: MixerBehavior,
    /// None if the platform did not report a format.
    pub actual_format: Option<AudioFormat>,
    /// Any AudioEffect active (EQ, bass boost, virtualizer, ...).
    pub effects_active: bool,
    pub volume_mode: VolumeMode,
    pub verification: Verification,
}

// ---------------------------------------------------------------------
// Status and state (Rust -> Kotlin)
// ---------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum OutputMode {
    BitPerfectExclusive,
    ManagedMixer,
}

/// The fidelity label shown in the UI. Computed ONLY in `fidelity.rs`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum OutputStatus {
    BitPerfect,
    Processing,
    Lossy,
    Idle,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum PlaybackState {
    Stopped,
    Buffering,
    RenegotiatingHardware { target_format: AudioFormat },
    Playing { position_ms: u64, duration_ms: u64 },
    Paused { position_ms: u64 },
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum PeerInfo {
    UsbAoa,
    Network { addr: String },
    WifiDirect,
}

// ---------------------------------------------------------------------
// Parametric EQ (software DSP: while active, status is never BitPerfect)
// ---------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FilterKind {
    Peaking,
    LowShelf,
    HighShelf,
    LowPass,
    HighPass,
    Notch,
    BandPass,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct PeqBand {
    pub enabled: bool,
    pub kind: FilterKind,
    pub freq_hz: f32,
    pub gain_db: f32,
    pub q: f32,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PeqPreset {
    pub name: String,
    pub preamp_db: f32,
    pub bands: Vec<PeqBand>,
}

// ---------------------------------------------------------------------
// USB audio (Tier B): what a DAC says about itself
// ---------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum UsbSyncType {
    Async,
    Adaptive,
    Synchronous,
    None,
}

/// One playback "alternate setting" of the DAC: a bit depth / format choice.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UsbAudioAltSetting {
    pub interface_number: u8,
    pub alt_setting: u8,
    pub channels: u8,
    /// Bytes per sample slot on the wire (2, 3 or 4).
    pub subslot_bytes: u8,
    /// Significant bits (16, 24, 32).
    pub bit_resolution: u8,
    pub is_pcm: bool,
    /// Native DSD ("raw data") format.
    pub is_raw_dsd: bool,
    pub endpoint_address: u8,
    pub max_packet_size: u16,
    pub interval: u8,
    pub sync: UsbSyncType,
    pub feedback_endpoint: Option<u8>,
    pub feedback_max_packet: u16,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UsbDacInfo {
    pub vendor_id: u16,
    pub product_id: u16,
    /// 2 for USB Audio Class 2.0 (the only version supported so far).
    pub uac_version: u8,
    pub audio_control_interface: u8,
    pub clock_source_id: Option<u8>,
    /// The host may set the sample rate on the clock source.
    pub clock_rate_writable: bool,
    pub feature_unit_id: Option<u8>,
    /// The DAC has its own hardware volume control on at least one channel.
    pub has_hardware_volume: bool,
    /// Channel numbers that have volume control (0 = master, 1 = left, 2 = right, ...).
    pub volume_channels: Vec<u8>,
    pub has_hardware_mute: bool,
    pub alt_settings: Vec<UsbAudioAltSetting>,
}

/// A USB control transfer for Kotlin to perform on the open connection.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct UsbControlRequest {
    pub request_type: u8,
    pub request: u8,
    pub value: u16,
    pub index: u16,
    pub length: u16,
}

/// One sample-rate range reported by the DAC (min == max means one fixed rate).
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct RateRange {
    pub min_hz: u32,
    pub max_hz: u32,
    pub step_hz: u32,
}

// ---------------------------------------------------------------------
// Errors
// ---------------------------------------------------------------------

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum PlayerError {
    #[error("decode error: {msg}")]
    Decode { msg: String },
    #[error("output error: {msg}")]
    Output { msg: String },
    #[error("usb hardware error: {msg}")]
    UsbHardware { msg: String },
    #[error("network error: {msg}")]
    Network { msg: String },
    #[error("auth error: {msg}")]
    Auth { msg: String },
    #[error("extractor error: {msg}")]
    Extractor { msg: String },
    #[error("io error: {msg}")]
    Io { msg: String },
    #[error("invalid preset: {msg}")]
    InvalidPreset { msg: String },
}

// ---------------------------------------------------------------------
// Callback: the ONE channel from Rust to Kotlin. No polling.
// ---------------------------------------------------------------------

#[uniffi::export(callback_interface)]
pub trait PlaybackObserver: Send + Sync {
    fn on_state_changed(&self, state: PlaybackState);
    fn on_track_ended(&self);
    fn on_output_status_changed(&self, status: OutputStatus);
    fn on_stream_stats(&self, buffer_ms: u32, underruns: u32);
    fn on_error(&self, message: String);
}

// ---------------------------------------------------------------------
// Free functions
// ---------------------------------------------------------------------

/// P0 smoke test: proves Kotlin can call into Rust.
#[uniffi::export]
pub fn hello_from_rust() -> String {
    format!(
        "Hello from Rust! dazzit-core v{}",
        env!("CARGO_PKG_VERSION")
    )
}

/// Parse AutoEq / Equalizer APO style text into a preset.
#[uniffi::export]
pub fn parse_peq_text(name: String, text: String) -> Result<PeqPreset, PlayerError> {
    crate::dsp::peq::parse_text(&name, &text)
}

/// Write a preset as AutoEq / Equalizer APO style text.
#[uniffi::export]
pub fn export_peq_text(preset: PeqPreset) -> String {
    crate::dsp::peq::to_text(&preset)
}

/// Total EQ response (dB) at one frequency, for drawing the curve.
#[uniffi::export]
pub fn peq_response_db(preset: PeqPreset, sample_rate: u32, freq_hz: f32) -> f32 {
    crate::dsp::peq::response_db(&preset, sample_rate, freq_hz)
}

/// Preamp (dB, zero or negative) that keeps the band boosts from clipping.
#[uniffi::export]
pub fn peq_recommended_preamp_db(preset: PeqPreset, sample_rate: u32) -> f32 {
    crate::dsp::peq::recommended_preamp_db(&preset, sample_rate)
}

/// Graphic EQ fixes centre frequency and bandwidth. Only the gain is editable.
#[uniffi::export]
pub fn graphic_eq(gains: Vec<f32>) -> Result<PeqPreset, PlayerError> {
    crate::dsp::peq::graphic(&gains)
}

#[uniffi::export]
pub fn eq_band_limit() -> u32 {
    crate::dsp::peq::MAX_BANDS as u32
}

#[uniffi::export]
pub fn measurement_curve(text: String) -> Result<Vec<f32>, PlayerError> {
    crate::dsp::measurement::curve(&text)
}

#[derive(Clone, uniffi::Record)]
pub struct FitOptions {
    pub advanced: bool,
    pub shelves: bool,
    pub bands: u32,
    pub low_hz: f32,
    pub high_hz: f32,
    pub min_q: f32,
    pub max_q: f32,
    pub cut_db: f32,
    pub boost_db: f32,
    pub strength: f32,
}

#[derive(uniffi::Record)]
pub struct FitResult {
    pub preset: PeqPreset,
    pub before_db: f32,
    pub after_db: f32,
}

#[uniffi::export]
pub fn fit_equalizer(
    measured: Vec<f32>,
    target: Vec<f32>,
    options: FitOptions,
) -> Result<FitResult, PlayerError> {
    crate::dsp::autoeq::fit(&measured, &target, &options)
}

/// Batch preview for the Android editor. First value is guarded preamp,
/// followed by 121 evenly log-spaced response samples from 20 Hz to 20 kHz.
#[uniffi::export]
pub fn eq_preview(mut preset: PeqPreset) -> Vec<f32> {
    let rate = 48000;
    preset.preamp_db = preset
        .preamp_db
        .min(crate::dsp::peq::recommended_preamp_db(&preset, rate));
    let mut points = vec![preset.preamp_db];
    for step in 0..=120 {
        let hz = 20. * 10f32.powf(step as f32 / 40.);
        points.push(crate::dsp::peq::response_db(&preset, rate, hz).clamp(-60., 60.));
    }
    points
}

/// Understand a DAC from the raw USB descriptors Android hands to Kotlin.
#[uniffi::export]
pub fn parse_usb_descriptors(raw: Vec<u8>) -> Result<UsbDacInfo, PlayerError> {
    crate::usb::descriptors::parse(&raw)
}

/// Control request asking the DAC which sample rates it supports.
/// Use `length = 2` first, then `uac2_range_response_length` for the full read.
#[uniffi::export]
pub fn uac2_get_rate_range_request(
    info: UsbDacInfo,
    length: u16,
) -> Result<UsbControlRequest, PlayerError> {
    crate::usb::control::get_rate_range_request(&info, length)
}

#[uniffi::export]
pub fn uac2_get_current_rate_request(info: UsbDacInfo) -> Result<UsbControlRequest, PlayerError> {
    crate::usb::control::get_current_rate_request(&info)
}

#[uniffi::export]
pub fn uac2_range_response_length(first_bytes: Vec<u8>) -> Result<u16, PlayerError> {
    crate::usb::control::range_response_length(&first_bytes)
}

#[uniffi::export]
pub fn uac2_parse_rate_ranges(bytes: Vec<u8>) -> Result<Vec<RateRange>, PlayerError> {
    crate::usb::control::parse_rate_ranges(&bytes)
}

#[uniffi::export]
pub fn uac2_parse_current_rate(bytes: Vec<u8>) -> Result<u32, PlayerError> {
    crate::usb::control::parse_current_rate(&bytes)
}

/// The common rates (44.1 .. 768 kHz) that these ranges allow.
#[uniffi::export]
pub fn standard_rates_in(ranges: Vec<RateRange>) -> Vec<u32> {
    crate::usb::control::standard_rates_in(&ranges)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ToneMode {
    Paired,
    DeepQueue,
    Hardware,
    QuietSource,
    RewriteCurrent,
}

/// Play a short, quiet test tone (1 kHz, -30 dBFS) straight to a USB DAC.
/// Kotlin must already have claimed the DAC's audio interfaces (forcing Android's
/// audio driver off) and passes the connection's file descriptor. Blocking: call
/// it from a background thread. Returns a report.
#[uniffi::export]
pub fn usb_play_test_tone(
    fd: i32,
    raw_descriptors: Vec<u8>,
    sample_rate: u32,
    bit_depth: u8,
    seconds: u8,
    use_feedback: bool,
    mode: ToneMode,
) -> Result<String, PlayerError> {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        crate::usb::usbfs::play_test_tone(
            fd,
            &raw_descriptors,
            sample_rate,
            bit_depth,
            seconds,
            use_feedback,
            mode,
        )
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let _ = (
            fd,
            raw_descriptors,
            sample_rate,
            bit_depth,
            seconds,
            use_feedback,
            mode,
        );
        Err(PlayerError::UsbHardware {
            msg: "direct USB audio needs Linux or Android".into(),
        })
    }
}

// ---------------------------------------------------------------------
// Player handle and shared DSP controls
// ---------------------------------------------------------------------

#[derive(uniffi::Record)]
pub struct PlaybackCursor {
    pub index: u32,
    pub position_ms: u64,
    pub duration_ms: u64,
}

/// One cancellation token per file. A stop during document opening is retained.
#[derive(uniffi::Object, Default)]
pub struct LocalSession {
    pub(crate) mixer_gain: Option<Arc<std::sync::atomic::AtomicU32>>,
    #[cfg_attr(not(any(target_os = "android", test)), allow(dead_code))]
    pub(crate) fade_ms: u32,
    pub(crate) offset: u64,
    pub(crate) frames: std::sync::atomic::AtomicU64,
    pub(crate) timeline: Mutex<(u32, u32, Vec<u64>)>,
    pub(crate) cancelled: Arc<AtomicBool>,
    pub(crate) paused: Arc<AtomicBool>,
    pub(crate) tuned: bool,
}
#[uniffi::export]
impl LocalSession {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self::default()
    }
    #[uniffi::constructor]
    pub fn tuned_session() -> Self {
        Self {
            tuned: true,
            ..Self::default()
        }
    }
    #[uniffi::constructor]
    pub fn at_position(offset_ms: u64, tuned: bool) -> Self {
        Self {
            offset: offset_ms,
            tuned,
            ..Self::default()
        }
    }
    /// Only the UI poller takes this lock. The sink publishes frame counts.
    pub fn cursor(&self) -> PlaybackCursor {
        let timeline = self.timeline.lock().unwrap();
        let (index, rate, lengths) = &*timeline;
        let mut index = *index;
        let mut ms =
            self.frames.load(Ordering::Acquire).saturating_mul(1000) / u64::from((*rate).max(1));
        if index == 0 {
            ms = ms.saturating_add(self.offset);
        }
        for (i, &duration) in lengths.iter().enumerate() {
            if duration == 0 || ms < duration || i + 1 == lengths.len() {
                return PlaybackCursor {
                    index,
                    position_ms: if duration == 0 { ms } else { ms.min(duration) },
                    duration_ms: duration,
                };
            }
            ms -= duration;
            index += 1;
        }
        PlaybackCursor {
            index,
            position_ms: self.offset,
            duration_ms: 0,
        }
    }
    /// The final group's end is the number of documents actually opened.
    /// Only consume this value after the natural completion callback.
    pub fn completed_count(&self) -> u32 {
        if self.cancelled.load(Ordering::Acquire) {
            return 0;
        }
        let (start, _, durations) = &*self.timeline.lock().unwrap();
        start.saturating_add(durations.len() as u32)
    }
    #[uniffi::constructor]
    pub fn mixer_session(offset_ms: u64, gain: f32, fade_ms: u32) -> Self {
        let gain = if gain.is_finite() {
            gain.clamp(0., 1.)
        } else {
            0.
        };
        Self {
            offset: offset_ms,
            mixer_gain: Some(Arc::new(std::sync::atomic::AtomicU32::new(gain.to_bits()))),
            fade_ms: fade_ms.min(10000),
            ..Self::default()
        }
    }
    /// Shared transport for the app's mixer and USB routes. Tuning changes the timeline.
    #[uniffi::constructor]
    pub fn playback_session(offset_ms: u64, gain: f32, fade_ms: u32, tuned: bool) -> Self {
        Self {
            tuned,
            ..Self::mixer_session(offset_ms, gain, fade_ms)
        }
    }
    pub fn set_mixer_gain(&self, gain: f32) {
        if let Some(target) = &self.mixer_gain {
            let gain = if gain.is_finite() {
                gain.clamp(0., 1.)
            } else {
                0.
            };
            target.store(gain.to_bits(), Ordering::Release);
        }
    }

    pub fn is_tuned(&self) -> bool {
        self.tuned
    }
    pub fn set_paused(&self, paused: bool) {
        self.paused.store(paused, Ordering::Release);
    }
    pub fn stop(&self) {
        self.cancelled.store(true, Ordering::Release);
    }
}

#[derive(Default)]
struct Inner {
    session_processing: bool,
    observer: Option<Arc<dyn PlaybackObserver>>,
    source: Option<TrackSource>,
    source_format: Option<AudioFormat>,
    facts: Option<OutputFacts>,
    last_status: Option<OutputStatus>,
    eq: crate::dsp::guard::Controls,
}

#[derive(uniffi::Object)]
pub struct Player {
    inner: Mutex<Inner>,
}

#[uniffi::export]
impl Player {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Player {
            inner: Mutex::new(Inner::default()),
        }
    }

    /// Kotlin registers exactly one observer.
    pub fn set_observer(&self, observer: Box<dyn PlaybackObserver>) {
        self.inner.lock().unwrap().observer = Some(observer.into());
    }

    /// Kotlin reports what Android actually did. Rust recomputes the label.
    pub fn report_output_facts(&self, facts: OutputFacts) {
        let mut inner = self.inner.lock().unwrap();
        inner.facts = Some(facts);
        Self::recompute(&mut inner);
    }

    /// The queue and USB descriptors are borrowed until this blocking call returns.
    pub fn play_direct(
        &self,
        fds: Vec<i32>,
        usb_fd: i32,
        descriptors: Vec<u8>,
        session: Arc<LocalSession>,
    ) -> Result<String, PlayerError> {
        #[cfg(target_os = "android")]
        {
            let (observer, eq) = {
                let inner = self.inner.lock().unwrap();
                (inner.observer.clone(), inner.eq.clone())
            };
            let obs = observer.ok_or_else(|| PlayerError::Output {
                msg: "Missing observer".into(),
            })?;
            obs.on_state_changed(PlaybackState::Buffering);
            let result = crate::usb::music::play(
                fds,
                usb_fd,
                &descriptors,
                &session,
                eq,
                |codec, format, duration_ms, change| {
                    if change {
                        obs.on_state_changed(PlaybackState::RenegotiatingHardware {
                            target_format: format,
                        });
                    }
                    {
                        let mut inner = self.inner.lock().unwrap();
                        inner.facts = None;
                        inner.session_processing = session.tuned || session.mixer_gain.is_some();
                        inner.source = Some(TrackSource::LocalFile {
                            path: "USB document".into(),
                            codec,
                        });
                        inner.source_format = Some(format);
                        Self::recompute(&mut inner);
                    }
                    obs.on_state_changed(PlaybackState::Playing {
                        position_ms: 0,
                        duration_ms,
                    });
                },
            );
            self.clear_source();
            obs.on_state_changed(PlaybackState::Stopped);
            if result.is_ok() && !session.cancelled.load(Ordering::Acquire) {
                obs.on_track_ended();
            }
            result
        }
        #[cfg(not(target_os = "android"))]
        {
            let _ = (fds, usb_fd, descriptors, session);
            Err(PlayerError::Output {
                msg: "USB files require Android".into(),
            })
        }
    }

    /// Blocking on the caller's worker thread. Kotlin keeps the document open.
    pub fn play_local(
        &self,
        fds: Vec<i32>,
        session: Arc<LocalSession>,
    ) -> Result<String, PlayerError> {
        #[cfg(target_os = "android")]
        {
            let (observer, eq) = {
                let inner = self.inner.lock().unwrap();
                (inner.observer.clone(), inner.eq.clone())
            };
            let obs = observer.as_deref().ok_or_else(|| PlayerError::Output {
                msg: "Missing observer".into(),
            })?;
            obs.on_state_changed(PlaybackState::Buffering);
            let result = crate::output::play(fds, &session, obs, &eq, |codec, format, change| {
                if change {
                    obs.on_state_changed(PlaybackState::RenegotiatingHardware {
                        target_format: format,
                    });
                }
                let mut inner = self.inner.lock().unwrap();
                inner.facts = None;
                inner.session_processing = session.tuned || session.mixer_gain.is_some();
                inner.source = Some(TrackSource::LocalFile {
                    path: "Android document".into(),
                    codec,
                });
                inner.source_format = Some(format);
                Self::recompute(&mut inner);
            });
            self.clear_source();
            obs.on_state_changed(PlaybackState::Stopped);
            if result.is_ok() && !session.cancelled.load(Ordering::Acquire) {
                obs.on_track_ended();
            }
            result
        }
        #[cfg(not(target_os = "android"))]
        {
            let _ = (fds, session);
            Err(PlayerError::Output {
                msg: "Tier C needs Android".into(),
            })
        }
    }

    /// Update the source used by the fidelity probe.
    pub fn load_source(&self, source: TrackSource, format: AudioFormat) {
        let mut inner = self.inner.lock().unwrap();
        inner.source = Some(source);
        inner.source_format = Some(format);
        Self::recompute(&mut inner);
    }

    /// Independent of the EQ switch. Both amounts are percentages.
    pub fn set_texture(&self, vinyl: bool, tone: u8, grain: u8) {
        let mut inner = self.inner.lock().unwrap();
        inner.eq.texture(vinyl, tone, grain);
        Self::recompute(&mut inner);
    }

    /// Turn the parametric EQ on (Some) or off (None). While it changes the
    /// audio, the label can never be BitPerfect.
    pub fn set_stereo_eq(&self, left: PeqPreset, right: PeqPreset) {
        let mut inner = self.inner.lock().unwrap();
        inner.eq.stereo(left, right);
        Self::recompute(&mut inner);
    }
    pub fn set_eq(&self, preset: Option<PeqPreset>) {
        let mut inner = self.inner.lock().unwrap();
        inner.eq.set(preset);
        Self::recompute(&mut inner);
    }

    pub fn clear_source(&self) {
        let mut inner = self.inner.lock().unwrap();
        inner.session_processing = false;
        inner.source = None;
        inner.source_format = None;
        Self::recompute(&mut inner);
    }

    /// The current label (also pushed through the observer on change).
    pub fn current_status(&self) -> OutputStatus {
        let inner = self.inner.lock().unwrap();
        fidelity::compute(
            inner.source.as_ref(),
            inner.source_format.as_ref(),
            inner.facts.as_ref(),
            Self::dsp_active(&inner),
        )
    }

    /// P0 smoke test: makes Rust call back into Kotlin.
    pub fn emit_test_events(&self) {
        let inner = self.inner.lock().unwrap();
        if let Some(obs) = inner.observer.as_ref() {
            obs.on_state_changed(PlaybackState::Stopped);
            obs.on_output_status_changed(OutputStatus::Idle);
        }
    }
}

impl Player {
    /// True if any of OUR software is altering the samples.
    fn dsp_active(inner: &Inner) -> bool {
        inner.session_processing || inner.eq.enabled()
    }

    fn recompute(inner: &mut Inner) {
        let status = fidelity::compute(
            inner.source.as_ref(),
            inner.source_format.as_ref(),
            inner.facts.as_ref(),
            Self::dsp_active(inner),
        );
        if inner.last_status != Some(status) {
            inner.last_status = Some(status);
            if let Some(obs) = inner.observer.as_ref() {
                obs.on_output_status_changed(status);
            }
        }
    }
}

impl Default for Player {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::{Arc, Mutex as StdMutex};

    struct Recorder(Arc<StdMutex<Vec<OutputStatus>>>);
    impl PlaybackObserver for Recorder {
        fn on_state_changed(&self, _: PlaybackState) {}
        fn on_track_ended(&self) {}
        fn on_output_status_changed(&self, s: OutputStatus) {
            self.0.lock().unwrap().push(s);
        }
        fn on_stream_stats(&self, _: u32, _: u32) {}
        fn on_error(&self, _: String) {}
    }

    fn fmt() -> AudioFormat {
        AudioFormat {
            sample_rate: 96_000,
            bit_depth: 24,
            channels: 2,
        }
    }

    fn good_facts() -> OutputFacts {
        OutputFacts {
            device_id: 1,
            device_type: OutputDeviceType::UsbDac,
            mixer_behavior_granted: MixerBehavior::BitPerfect,
            actual_format: Some(fmt()),
            effects_active: false,
            volume_mode: VolumeMode::Hardware,
            verification: Verification::Verified,
        }
    }

    fn preset() -> PeqPreset {
        crate::dsp::peq::parse_text("t", "Filter 1: ON PK Fc 1000 Hz Gain 3 dB Q 1\n").unwrap()
    }

    #[test]
    fn enabling_eq_demotes_bit_perfect_and_disabling_restores_it() {
        let log = Arc::new(StdMutex::new(Vec::new()));
        let p = Player::new();
        p.set_observer(Box::new(Recorder(log.clone())));
        p.load_source(
            TrackSource::LocalFile {
                path: "a.flac".into(),
                codec: LocalCodec::Flac,
            },
            fmt(),
        );
        p.report_output_facts(good_facts());
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);

        p.set_eq(Some(preset()));
        assert_eq!(p.current_status(), OutputStatus::Processing);

        p.set_eq(None);
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);

        assert_eq!(
            *log.lock().unwrap(),
            vec![
                OutputStatus::Processing, // source loaded, no facts yet
                OutputStatus::BitPerfect, // verified facts arrive
                OutputStatus::Processing, // EQ switched on
                OutputStatus::BitPerfect, // EQ switched off
            ]
        );
    }

    #[test]
    fn a_flat_eq_does_not_demote() {
        let p = Player::new();
        p.load_source(
            TrackSource::LocalFile {
                path: "a.flac".into(),
                codec: LocalCodec::Flac,
            },
            fmt(),
        );
        p.report_output_facts(good_facts());
        let flat =
            crate::dsp::peq::parse_text("t", "Filter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1\n").unwrap();
        p.set_eq(Some(flat));
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);
    }

    #[test]
    fn parse_export_round_trip_through_api() {
        let preset = parse_peq_text(
            "n".into(),
            "Preamp: -3 dB\nFilter 1: ON PK Fc 500 Hz Gain 2 dB Q 1\n".into(),
        )
        .unwrap();
        let text = export_peq_text(preset.clone());
        assert_eq!(parse_peq_text("n".into(), text).unwrap(), preset);
        assert!(matches!(
            parse_peq_text("n".into(), "garbage".into()),
            Err(PlayerError::InvalidPreset { .. })
        ));
    }
}

#[derive(uniffi::Record)]
pub struct TrackTags {
    pub lyrics: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub seconds: u64,
    pub sample_rate: u32,
    pub bits: u8,
}

/// Caller keeps the freshly opened document descriptor alive until return.
#[uniffi::export]
pub fn inspect_music(fd: i32) -> Option<TrackTags> {
    #[cfg(unix)]
    {
        use std::os::fd::FromRawFd;
        let copy = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 0) };
        if copy < 0 {
            return None;
        }
        // SAFETY: fcntl returned a new owned descriptor.
        let file = unsafe { std::fs::File::from_raw_fd(copy) };
        crate::library::read(file)
    }
    #[cfg(not(unix))]
    {
        let _ = fd;
        None
    }
}

#[derive(uniffi::Record)]
pub struct TagEdit {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub cover: Option<Vec<u8>>,
}

/// Only pass a private, disposable copy. Never write the user's source.
#[uniffi::export]
pub fn tag_copy(path: String, edit: TagEdit) -> Result<(), PlayerError> {
    crate::library::write_copy(&path, edit).map_err(|msg| PlayerError::Io { msg })
}

#[derive(uniffi::Record, Debug, PartialEq)]
pub struct LyricLine {
    pub ms: u64,
    pub text: String,
}
#[uniffi::export]
pub fn parse_lrc(text: String) -> Vec<LyricLine> {
    crate::library::parse_lrc(&text)
}

#[derive(Debug, serde::Deserialize, uniffi::Record)]
#[serde(deny_unknown_fields)]
pub struct SourceTrack {
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album: String,
    pub url: String,
}

#[derive(Debug, serde::Deserialize, uniffi::Record)]
#[serde(deny_unknown_fields)]
pub struct SourceCatalog {
    pub version: u32,
    pub name: String,
    pub tracks: Vec<SourceTrack>,
}

#[uniffi::export]
pub fn parse_source_catalog(text: String) -> Result<SourceCatalog, PlayerError> {
    crate::byos::parse(&text).map_err(|msg| PlayerError::Network { msg: msg.into() })
}

/// Probe a dedicated descriptor. The caller reopens it for playback.
#[uniffi::export]
pub fn supports_local_document(fd: i32) -> bool {
    #[cfg(any(target_os = "android", all(test, unix)))]
    {
        use std::os::fd::FromRawFd;
        // SAFETY: own the duplicate, never the ContentResolver descriptor.
        let copy = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 0) };
        if copy < 0 {
            return false;
        }
        // SAFETY: copy is a newly allocated file descriptor.
        let file = unsafe { std::fs::File::from_raw_fd(copy) };
        crate::local::Track::<f32>::open(Box::new(file)).is_ok()
    }
    #[cfg(not(any(target_os = "android", all(test, unix))))]
    {
        let _ = fd;
        false
    }
}
