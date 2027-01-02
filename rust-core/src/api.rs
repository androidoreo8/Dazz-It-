//! THE BOUNDARY between Rust and Kotlin.
//!
//! Rule: change this file first, then regenerate the Kotlin bindings
//! (`scripts/gen-bindings.sh`). Never hand-write JNI.
//!
//! Rule: Kotlin can *report facts* (`report_output_facts`) but can never
//! *set* the fidelity label. Only `fidelity.rs` produces `OutputStatus`.

use std::sync::Mutex;

use crate::engine::cue_preview::{
    CuePlaybackState, CuePreviewEngine, CuePreviewError, CueRouteCombo, CueRouteTarget,
};
use crate::fidelity;

/// Only the per-opt-in random ID crosses this boundary, never account credentials.
#[derive(uniffi::Object)]
pub struct YoutubeLikeQueue(Mutex<crate::like_sync::Queue>);

#[derive(uniffi::Record, Clone)]
pub struct YoutubeLikeWrite {
    pub video_id: String,
    pub liked: bool,
    pub wait_ms: i64,
}

#[uniffi::export]
impl YoutubeLikeQueue {
    #[uniffi::constructor]
    pub fn new(owner: String, saved: String) -> Self {
        Self(Mutex::new(crate::like_sync::Queue::restore(owner, &saved)))
    }

    pub fn tap(&self, track_id: String, video_id: String, liked: bool, now_ms: i64) {
        self.0
            .lock()
            .unwrap()
            .tap(&track_id, video_id, liked, now_ms);
    }

    pub fn snapshot(&self) -> String {
        self.0.lock().unwrap().snapshot()
    }

    /// One writer at a time. Persist the reservation before starting HTTP.
    pub fn reserve(&self, now_ms: i64) -> Option<YoutubeLikeWrite> {
        self.0.lock().unwrap().reserve(now_ms)
    }

    pub fn complete(&self, video_id: String, retry: bool, auth_failed: bool) {
        self.0
            .lock()
            .unwrap()
            .complete(&video_id, retry, auth_failed);
    }

    pub fn paused(&self) -> bool {
        self.0.lock().unwrap().paused
    }
}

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

/// Which codec a local file uses. `Flac`, `Wav`, `Alac`, `Dsf`, and `Dff` are lossless.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum LocalCodec {
    Flac,
    Wav,
    Alac,
    Dsf,
    Dff,
    Mp3,
    Aac,
    Ogg,
    Opus,
}

impl LocalCodec {
    pub fn is_lossless(self) -> bool {
        matches!(
            self,
            LocalCodec::Flac
                | LocalCodec::Wav
                | LocalCodec::Alac
                | LocalCodec::Dsf
                | LocalCodec::Dff
        )
    }

    pub fn is_dsd(self) -> bool {
        matches!(self, LocalCodec::Dsf | LocalCodec::Dff)
    }
}

/// Preferred transport strategy for 1-bit DSD playback.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DsdOutputMode {
    AutoDop,
    NativeRaw,
    PcmDecimated,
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

/// Hardware volume range reported by a UAC2 Feature Unit (1/256 dB fixed-point units).
#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct VolumeRange {
    pub min_raw: i16,
    pub max_raw: i16,
    pub step_raw: u16,
    pub min_db: f32,
    pub max_db: f32,
    pub step_db: f32,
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
        );
        Err(PlayerError::UsbHardware {
            msg: "direct USB audio needs Linux or Android".into(),
        })
    }
}

#[uniffi::export]
pub fn uac2_get_volume_range_request(
    info: UsbDacInfo,
    channel: u8,
    length: u16,
) -> Result<UsbControlRequest, PlayerError> {
    crate::usb::control::get_volume_range_request(&info, channel, length)
}

#[uniffi::export]
pub fn uac2_get_volume_request(
    info: UsbDacInfo,
    channel: u8,
) -> Result<UsbControlRequest, PlayerError> {
    crate::usb::control::get_volume_request(&info, channel)
}

#[uniffi::export]
pub fn uac2_volume_range_response_length(first_bytes: Vec<u8>) -> Result<u16, PlayerError> {
    crate::usb::control::volume_range_response_length(&first_bytes)
}

#[uniffi::export]
pub fn uac2_parse_volume_ranges(bytes: Vec<u8>) -> Result<Vec<VolumeRange>, PlayerError> {
    crate::usb::control::parse_volume_ranges(&bytes)
}

#[uniffi::export]
pub fn uac2_parse_volume_db(bytes: Vec<u8>) -> Result<f32, PlayerError> {
    crate::usb::control::parse_volume_db(&bytes)
}

#[uniffi::export]
pub fn uac2_db_to_raw_q8(gain_db: f32) -> i16 {
    crate::usb::control::db_to_raw_q8(gain_db)
}

#[uniffi::export]
pub fn reattach_usb_driver(fd: i32, interface_number: u8) -> bool {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        crate::usb::usbfs::reattach_kernel_driver(fd, interface_number)
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let _ = (fd, interface_number);
        false
    }
}

/// Readback for the selected playback Feature Unit, never a requested level.
#[derive(Clone, Debug, uniffi::Record)]
pub struct UsbPcmLevel {
    pub range: VolumeRange,
    pub current_raw: i16,
    pub fraction: f32,
    pub muted: bool,
}

/// Only the playback worker calls this, while it owns both USB interfaces.
/// None means no safe control was found before writing. A failed write stops playback.
#[uniffi::export]
pub fn usb_pcm_level(
    fd: i32,
    raw: Vec<u8>,
    interface: u8,
    alternate: u8,
    fraction: f32,
    raise_from: Option<i16>,
) -> Result<Option<UsbPcmLevel>, PlayerError> {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        crate::usb::level::apply(
            &raw,
            interface,
            alternate,
            fraction,
            raise_from,
            |request, data| crate::usb::usbfs::control_transfer(fd, request, data),
        )
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let _ = (fd, raw, interface, alternate, fraction, raise_from);
        Ok(None)
    }
}

#[uniffi::export]
pub fn usb_set_hardware_volume(
    fd: i32,
    raw_descriptors: Vec<u8>,
    gain_db: f32,
) -> Result<(), PlayerError> {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        crate::usb::usbfs::set_hardware_volume(fd, &raw_descriptors, gain_db)
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let _ = (fd, raw_descriptors, gain_db);
        Err(PlayerError::UsbHardware {
            msg: "direct USB audio needs Linux or Android".into(),
        })
    }
}

#[uniffi::export]
pub fn usb_set_hardware_mute(
    fd: i32,
    raw_descriptors: Vec<u8>,
    muted: bool,
) -> Result<(), PlayerError> {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        crate::usb::usbfs::set_hardware_mute(fd, &raw_descriptors, muted)
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let _ = (fd, raw_descriptors, muted);
        Err(PlayerError::UsbHardware {
            msg: "direct USB audio needs Linux or Android".into(),
        })
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct UsbStreamStats {
    pub urbs_submitted: u64,
    pub urbs_completed: u64,
    pub frames_sent: u64,
    pub bytes_sent: u64,
    pub packet_errors: u64,
    pub feedback_count: u64,
    pub feedback_last: Option<u32>,
    pub max_gap_us: u64,
    pub late_completions: u64,
    pub underruns: u32,
}

#[derive(uniffi::Object)]
pub struct UsbPcmStream {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    inner: Mutex<Option<crate::usb::usbfs::UsbPcmStreamHandle>>,
}

#[uniffi::export]
pub fn start_usb_pcm_stream(
    fd: i32,
    raw_descriptors: Vec<u8>,
    sample_rate: u32,
    bit_depth: u8,
    channels: u8,
    use_feedback: bool,
) -> Result<std::sync::Arc<UsbPcmStream>, PlayerError> {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        let handle = crate::usb::usbfs::start_pcm_stream(
            fd,
            &raw_descriptors,
            sample_rate,
            bit_depth,
            channels,
            use_feedback,
        )?;
        Ok(std::sync::Arc::new(UsbPcmStream {
            inner: Mutex::new(Some(handle)),
        }))
    }
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let _ = (
            fd,
            raw_descriptors,
            sample_rate,
            bit_depth,
            channels,
            use_feedback,
        );
        Err(PlayerError::UsbHardware {
            msg: "direct USB audio needs Linux or Android".into(),
        })
    }
}

#[uniffi::export]
impl UsbPcmStream {
    /// Real source frames in successful OUT completions, excluding underrun padding.
    pub fn completed_frames(&self) -> u64 {
        #[cfg(any(target_os = "linux", target_os = "android"))]
        if let Some(h) = self.inner.lock().unwrap().as_ref() {
            return h.completed_frames();
        }
        0
    }

    pub fn push_pcm_i32(&self, interleaved_msb_i32: Vec<i32>) -> u32 {
        self.push_slice(&interleaved_msb_i32) as u32
    }

    pub fn mark_eof(&self) {
        #[cfg(any(target_os = "linux", target_os = "android"))]
        if let Some(h) = self.inner.lock().unwrap().as_ref() {
            h.mark_eof();
        }
    }

    pub fn stop(&self) {
        #[cfg(any(target_os = "linux", target_os = "android"))]
        if let Some(h) = self.inner.lock().unwrap().as_ref() {
            h.stop();
        }
    }

    pub fn buffered_ms(&self) -> u32 {
        #[cfg(any(target_os = "linux", target_os = "android"))]
        {
            if let Some(h) = self.inner.lock().unwrap().as_ref() {
                return h.buffered_ms();
            }
        }
        0
    }

    pub fn underruns(&self) -> u32 {
        #[cfg(any(target_os = "linux", target_os = "android"))]
        {
            if let Some(h) = self.inner.lock().unwrap().as_ref() {
                return h.underruns();
            }
        }
        0
    }

    pub fn finish_stats(&self) -> Result<UsbStreamStats, PlayerError> {
        #[cfg(any(target_os = "linux", target_os = "android"))]
        {
            let handle = self.inner.lock().unwrap().take();
            match handle {
                Some(h) => {
                    let (stats, underruns) = h.finish()?;
                    Ok(UsbStreamStats {
                        urbs_submitted: stats.urbs_submitted,
                        urbs_completed: stats.urbs_completed,
                        frames_sent: stats.frames_sent,
                        bytes_sent: stats.bytes_sent,
                        packet_errors: stats.packet_errors,
                        feedback_count: stats.feedback_count,
                        feedback_last: stats.feedback_last,
                        max_gap_us: stats.max_gap_us,
                        late_completions: stats.late_completions,
                        underruns,
                    })
                }
                None => Ok(UsbStreamStats::default()),
            }
        }
        #[cfg(not(any(target_os = "linux", target_os = "android")))]
        Ok(UsbStreamStats::default())
    }
}

impl UsbPcmStream {
    /// Returns the number of samples the ring accepted.
    fn push_slice(&self, samples: &[i32]) -> usize {
        #[cfg(any(target_os = "linux", target_os = "android"))]
        {
            if let Some(h) = self.inner.lock().unwrap().as_ref() {
                return h.push_pcm_i32(samples);
            }
        }
        #[cfg(not(any(target_os = "linux", target_os = "android")))]
        let _ = samples;
        0
    }
}

/// Where a Rust-fed USB stream stands. `transitions` counts gapless songs the DAC has reached.
#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct UsbFeedStep {
    pub frames: u32,
    pub ended: bool,
    pub transitions: u64,
    pub position_ms: u64,
    pub duration_ms: u64,
}

/// Lossless local PCM decoded and handed to the USB stream without leaving Rust.
#[derive(uniffi::Object)]
pub struct UsbDecodeFeed {
    inner: Mutex<crate::usb::feed::UsbFeed>,
}

impl UsbDecodeFeed {
    fn feed(&self) -> std::sync::MutexGuard<'_, crate::usb::feed::UsbFeed> {
        self.inner.lock().unwrap_or_else(|e| e.into_inner())
    }

    fn open_slot(
        input_fd: i32,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<crate::engine::playback::TrackSlot, PlayerError> {
        crate::engine::playback::open_session_with_range(
            crate::decode::DecodeSession::open_fd(input_fd, None),
            start_ms,
            end_ms,
        )
    }
}

#[uniffi::export]
impl UsbDecodeFeed {
    /// Takes ownership of `input_fd`. Fails for anything but 16 to 24-bit lossless PCM.
    #[uniffi::constructor]
    pub fn open_fd(
        input_fd: i32,
        start_ms: u64,
        end_ms: u64,
        dac_bits: u8,
    ) -> Result<Self, PlayerError> {
        let slot = Self::open_slot(input_fd, start_ms, end_ms)?;
        Ok(Self {
            inner: Mutex::new(crate::usb::feed::UsbFeed::new(slot, dac_bits)?),
        })
    }

    pub fn format(&self) -> DecodedTrackFormat {
        let (format, duration_ms) = self.feed().format();
        DecodedTrackFormat {
            sample_rate: format.sample_rate,
            channels: format.channels,
            bit_depth: format.bit_depth,
            duration_ms,
        }
    }

    /// False when the next song can't follow on this stream exactly.
    pub fn queue_next_fd(
        &self,
        input_fd: i32,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<bool, PlayerError> {
        let slot = Self::open_slot(input_fd, start_ms, end_ms)?;
        Ok(self.feed().queue_next(slot))
    }

    pub fn drop_next(&self) -> bool {
        self.feed().drop_next()
    }

    /// Decodes if needed and queues what the ring will take. `gain` is None at unity.
    pub fn pump(
        &self,
        stream: std::sync::Arc<UsbPcmStream>,
        gain: Option<f32>,
    ) -> Result<UsbFeedStep, PlayerError> {
        let mut feed = self.feed();
        feed.heard(stream.completed_frames());
        let frames = feed.pump(gain, |words| stream.push_slice(words))?;
        feed.heard(stream.completed_frames());
        Ok(feed.step(frames))
    }

    pub fn seek_ms(
        &self,
        stream: std::sync::Arc<UsbPcmStream>,
        position_ms: u64,
    ) -> Result<UsbFeedStep, PlayerError> {
        let mut feed = self.feed();
        feed.heard(stream.completed_frames());
        feed.seek(position_ms)?;
        Ok(feed.step(0))
    }

    /// The USB stream was replaced, so queued audio is gone. Decode again from what was heard.
    pub fn rewind(&self) -> Result<(), PlayerError> {
        self.feed().rewind()
    }

    /// Where another decoder should carry on, once the queued audio is all one song.
    pub fn handback_ms(&self) -> Option<u64> {
        self.feed().handback_ms()
    }

    pub fn poll_meter_pcm(&self, watching: bool) -> Vec<u8> {
        self.feed().meter.poll(watching)
    }
}

// ---------------------------------------------------------------------
// Player handle (P0: only the fidelity plumbing is real)
// ---------------------------------------------------------------------

#[derive(Default)]
struct Inner {
    observer: Option<Box<dyn PlaybackObserver>>,
    source: Option<TrackSource>,
    source_format: Option<AudioFormat>,
    facts: Option<OutputFacts>,
    last_status: Option<OutputStatus>,
    eq: Option<PeqPreset>,
    dither_active: bool,
    dsd_decimating: bool,
    automix_active: bool,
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
        self.inner.lock().unwrap().observer = Some(observer);
    }

    /// Kotlin reports what Android actually did. Rust recomputes the label.
    pub fn report_output_facts(&self, facts: OutputFacts) {
        let mut inner = self.inner.lock().unwrap();
        inner.facts = Some(facts);
        Self::recompute(&mut inner);
    }

    /// Tell the engine what is about to play (P0: no audio yet).
    pub fn load_source(&self, source: TrackSource, format: AudioFormat) {
        let mut inner = self.inner.lock().unwrap();
        inner.source = Some(source);
        inner.source_format = Some(format);
        Self::recompute(&mut inner);
    }

    /// Turn the parametric EQ on (Some) or off (None). While it changes the
    /// audio, the label can never be BitPerfect.
    pub fn set_eq(&self, preset: Option<PeqPreset>) {
        let mut inner = self.inner.lock().unwrap();
        inner.eq = preset;
        Self::recompute(&mut inner);
    }

    /// Mark software TPDF dither active (forces Processing).
    pub fn set_dither_active(&self, active: bool) {
        let mut inner = self.inner.lock().unwrap();
        inner.dither_active = active;
        Self::recompute(&mut inner);
    }

    /// Mark software DSD-to-PCM decimation active (forces Processing).
    pub fn set_dsd_decimating(&self, active: bool) {
        let mut inner = self.inner.lock().unwrap();
        inner.dsd_decimating = active;
        Self::recompute(&mut inner);
    }

    /// Mark dual-deck MixxIt! summing/resampling active (forces Processing in `fidelity.rs`).
    pub fn set_automix_active(&self, active: bool) {
        let mut inner = self.inner.lock().unwrap();
        inner.automix_active = active;
        Self::recompute(&mut inner);
    }

    pub fn clear_source(&self) {
        let mut inner = self.inner.lock().unwrap();
        inner.source = None;
        inner.source_format = None;
        inner.dsd_decimating = false;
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
        inner.dither_active
            || inner.dsd_decimating
            || inner.automix_active
            || inner
                .eq
                .as_ref()
                .is_some_and(crate::dsp::peq::changes_audio)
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

    #[test]
    fn snippet_contract_handles_errors_and_keeps_pcm_for_fallback() {
        let player = RustSnippetPlayer::new();
        let status = || serde_json::from_str::<serde_json::Value>(&player.status_json()).unwrap();
        assert_eq!(status()["ready"], false);
        assert!(player.play_slice(0, 10).is_err());
        let path = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/audio/tiny.wav");
        let info: serde_json::Value =
            serde_json::from_str(&player.prepare_file(path.into(), 0, 30_000, false).unwrap())
                .unwrap();
        assert_eq!(
            info,
            serde_json::json!({
                "sample_rate": 44100, "channels": 2, "loaded_ms": 20,
                "audible_offset_ms": 0, "track_duration_ms": 20,
            })
        );
        assert_eq!(status()["ready"], true);
        assert_eq!(status()["loaded_ms"], 20);
        for (start, end) in [(5, 5), (10, 0), (10, 21), (0, u64::MAX)] {
            assert!(player.play_slice(start, end).is_err());
            assert!(player.slice_pcm16_bytes(start, end).is_err());
        }
        #[cfg(not(target_os = "android"))]
        assert!(matches!(
            player.play_slice(0, 10),
            Err(PlayerError::Output { .. })
        ));
        assert!(status()["last_error"].is_string());
        player.stop();
        let pcm = player.slice_pcm16_bytes(10, 20).unwrap();
        assert_eq!(pcm.len(), (441 + 2205) * 4);
        assert!(pcm[..441 * 4].iter().any(|&b| b != 0));
        assert!(pcm[441 * 4..].iter().all(|&b| b == 0));
        assert!(player.prepare_file(path.into(), 100, 10, true).is_err());
        assert_eq!(status()["ready"], false);
        player.clear();
        assert!(status()["last_error"].is_null());
        assert!(player.slice_pcm16_bytes(0, 10).is_err());
    }

    #[cfg(any(target_os = "linux", target_os = "android"))]
    #[test]
    fn snippet_proc_fd_does_not_take_ownership() {
        use std::os::fd::AsRawFd;
        let file =
            std::fs::File::open(concat!(env!("CARGO_MANIFEST_DIR"), "/tests/audio/tiny.wav"))
                .unwrap();
        let player = RustSnippetPlayer::new();
        player
            .prepare_file(format!("/proc/self/fd/{}", file.as_raw_fd()), 0, 10, false)
            .unwrap();
        assert_eq!(player.slice_pcm16_bytes(0, 10).unwrap().len(), 2646 * 4);
        player.clear();
        assert!(file.metadata().is_ok());
    }

    #[test]
    fn cue_preview_parses_android_ids_and_usb_topology() {
        assert_eq!(
            cue_route_target("aaudio", 17, 1, 2).unwrap(),
            CueRouteTarget::Aaudio { device_id: 17 }
        );
        assert_eq!(
            cue_route_target("direct_usb", 42, 3, 9).unwrap(),
            CueRouteTarget::DirectUsb {
                usb_fd: 42,
                bus: 3,
                address: 9,
            }
        );
    }

    #[test]
    fn cue_preview_rejects_matching_devices_and_unknown_kinds_before_decode() {
        let engine = RustCuePreviewEngine::new();
        for (main, cue, id, reason) in [
            ("aaudio", "aaudio", 7, "same output device"),
            ("direct_usb", "direct_usb", 8, "same output device"),
            ("unknown", "aaudio", 8, "unknown"),
            ("aaudio", "unknown", 8, "unknown"),
        ] {
            let result = engine.load(
                String::new(),
                main.into(),
                7,
                1,
                2,
                cue.into(),
                id,
                1,
                2,
                vec![],
            );
            assert!(matches!(result, Err(PlayerError::Output { msg }) if msg.contains(reason)));
        }
        let kind = "aaudio";
        let result = engine.load(
            String::new(),
            kind.into(),
            7,
            0,
            0,
            kind.into(),
            8,
            0,
            0,
            vec![],
        );
        assert!(matches!(result, Err(PlayerError::Decode { .. })));
    }

    #[test]
    fn cue_preview_status_and_load_share_route_names() {
        let engine = RustCuePreviewEngine {
            inner: CuePreviewEngine::new(Arc::new(|route, cfg, descriptors| {
                if matches!(route, CueRouteTarget::Aaudio { .. }) {
                    assert_eq!(descriptors, None);
                    return Ok(Box::new(crate::output::MockAudioSink::new(cfg)));
                }
                assert_eq!(descriptors, Some([1, 2, 3].as_slice()));
                Err(PlayerError::UsbHardware {
                    msg: "DAC disconnected".into(),
                })
            })),
        };
        engine.set_volume(0.25);
        let status = || serde_json::from_str::<serde_json::Value>(&engine.status_json()).unwrap();
        assert_eq!(
            status(),
            serde_json::json!({
                "state": "Stopped", "route_combo": null, "position_ms": 0,
                "duration_ms": 0, "volume": 0.25, "underruns": 0, "last_error": null,
            })
        );

        let path = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/audio/tiny.wav");
        for (main, cue, expected) in [
            ("direct_usb", "aaudio", "DirectUsbMainAndAaudioCue"),
            ("aaudio", "direct_usb", "AaudioMainAndDirectUsbCue"),
            ("aaudio", "aaudio", "DualAaudio"),
            ("direct_usb", "direct_usb", "DualDirectUsb"),
        ] {
            let combo = engine
                .load(
                    path.into(),
                    main.into(),
                    7,
                    1,
                    2,
                    cue.into(),
                    8,
                    1,
                    3,
                    if cue == "direct_usb" {
                        vec![1, 2, 3]
                    } else {
                        vec![]
                    },
                )
                .unwrap();
            assert_eq!(combo, expected);
            assert_eq!(status()["route_combo"], expected);
            if cue == "direct_usb" {
                assert!(matches!(
                    engine.play(),
                    Err(PlayerError::UsbHardware { .. })
                ));
                assert!(status()["last_error"].is_string());
            } else {
                engine.play().unwrap();
                assert_eq!(status()["state"], "Playing");
            }
        }
    }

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

    #[test]
    fn dsd_decimating_demotes_bit_perfect_to_processing() {
        let p = Player::new();
        let dsd_src = AudioFormat {
            sample_rate: 2_822_400,
            bit_depth: 1,
            channels: 2,
        };
        let dop_actual = AudioFormat {
            sample_rate: 176_400,
            bit_depth: 24,
            channels: 2,
        };
        p.load_source(
            TrackSource::LocalFile {
                path: "sacd.dsf".into(),
                codec: LocalCodec::Dsf,
            },
            dsd_src,
        );
        let mut facts = good_facts();
        facts.actual_format = Some(dop_actual);
        p.report_output_facts(facts);
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);

        p.set_dsd_decimating(true);
        assert_eq!(p.current_status(), OutputStatus::Processing);

        p.set_dsd_decimating(false);
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);
    }

    #[test]
    fn dither_active_demotes_bit_perfect_and_disabling_restores_it() {
        let p = Player::new();
        p.load_source(
            TrackSource::LocalFile {
                path: "a.flac".into(),
                codec: LocalCodec::Flac,
            },
            fmt(),
        );
        p.report_output_facts(good_facts());
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);

        p.set_dither_active(true);
        assert_eq!(p.current_status(), OutputStatus::Processing);

        p.set_dither_active(false);
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);
    }

    #[test]
    fn automix_active_demotes_bit_perfect_and_handoff_restores_it() {
        let p = Player::new();
        p.load_source(
            TrackSource::LocalFile {
                path: "a.flac".into(),
                codec: LocalCodec::Flac,
            },
            fmt(),
        );
        p.report_output_facts(good_facts());
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);

        p.set_automix_active(true);
        assert_eq!(p.current_status(), OutputStatus::Processing);

        // Same-rate handoff or STRICT_NATIVE_RELOCK clears automix flag.
        p.set_automix_active(false);
        assert_eq!(p.current_status(), OutputStatus::BitPerfect);

        // Lossy sources stay Lossy regardless of automix flag.
        p.load_source(
            TrackSource::LocalFile {
                path: "b.mp3".into(),
                codec: LocalCodec::Mp3,
            },
            fmt(),
        );
        p.set_automix_active(true);
        assert_eq!(p.current_status(), OutputStatus::Lossy);
    }

    #[test]
    fn bpa1_session_decodes_and_buffers_exact_pcm() {
        let fmt = AudioFormat {
            sample_rate: 48_000,
            bit_depth: 16,
            channels: 2,
        };
        let session = Bpa1StreamSession::new(fmt, 100, 300);
        let samples: Vec<i32> = (0..5760)
            .map(|i| crate::usb::pcm::justify((i % 200) - 100, 16))
            .collect();
        let mut payload = Vec::new();
        assert!(crate::usb::pcm::pack(&samples, 2, &mut payload));
        let hdr = crate::stream::bpa1::Bpa1Header {
            sample_rate: 48_000,
            bit_depth: 16,
            channels: 2,
            payload_bytes: payload.len() as u16,
            sequence: 1,
        };
        let mut frame = Vec::from(hdr.encode().unwrap());
        frame.extend_from_slice(&payload);

        let decoded = bpa1_decode_audio_frame(frame.clone()).unwrap();
        assert_eq!(decoded.header.sequence, 1);
        assert_eq!(decoded.samples_msb_i32, samples);

        let accepted = session.push_frame_bytes(frame).unwrap();
        assert_eq!(accepted as usize, samples.len());
        assert!(session.is_primed());
        let stats = session.buffer_stats();
        assert_eq!(stats.buffered_ms, 60);
        assert_eq!(stats.target_ms, session.target_ms());
        assert_eq!(stats.underruns, 0);
        assert_eq!(stats.free_bytes, session.free_bytes());
        let bytes = session.drain_pcm_bytes(5760);
        assert_eq!(crate::usb::pcm::unpack(&bytes, 4).unwrap(), samples);
    }
}

/// Decoded 16-byte locked BPA1 v1 frame header exposed over UniFFI.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct Bpa1FrameHeader {
    pub sample_rate: u32,
    pub bit_depth: u8,
    pub channels: u8,
    pub payload_bytes: u16,
    pub sequence: u32,
}

/// Validated BPA1 audio frame unpacked to MSB-justified `i32` interleaved PCM samples.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Bpa1DecodedFrame {
    pub header: Bpa1FrameHeader,
    pub samples_msb_i32: Vec<i32>,
}

/// Decode and validate one complete BPA1 v1 frame (`[16B header][LE PCM payload]`).
#[uniffi::export]
pub fn bpa1_decode_audio_frame(frame_bytes: Vec<u8>) -> Result<Bpa1DecodedFrame, PlayerError> {
    let (hdr, samples) = crate::stream::bpa1::decode_audio_frame(&frame_bytes)
        .map_err(|msg| PlayerError::Decode { msg: msg.into() })?;
    Ok(Bpa1DecodedFrame {
        header: Bpa1FrameHeader {
            sample_rate: hdr.sample_rate,
            bit_depth: hdr.bit_depth,
            channels: hdr.channels,
            payload_bytes: hdr.payload_bytes,
            sequence: hdr.sequence,
        },
        samples_msb_i32: samples,
    })
}

/// Pull one native, frame-aligned BPA1 packet at a time from a borrowed local descriptor.
#[derive(uniffi::Object)]
pub struct Bpa1FileSource {
    inner: Mutex<crate::local::PacketSource>,
}

#[uniffi::export]
impl Bpa1FileSource {
    #[uniffi::constructor]
    pub fn new(input_fd: i32) -> Result<Self, PlayerError> {
        Ok(Self {
            inner: Mutex::new(crate::local::PacketSource::open(input_fd)?),
        })
    }
    pub fn format(&self) -> AudioFormat {
        self.inner.lock().unwrap().format()
    }
    pub fn skip_frames(&self, frames: u64) -> Result<u64, PlayerError> {
        self.inner.lock().unwrap().skip_frames(frames)
    }
    pub fn next_packet(&self, max_bytes: u32) -> Result<Option<Vec<u8>>, PlayerError> {
        self.inner.lock().unwrap().next_packet(max_bytes)
    }
}

/// One coherent receiver report per UniFFI call, even while output drains.
#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct ReceiverBufferStats {
    pub buffered_ms: u32,
    pub target_ms: u32,
    pub underruns: u32,
    pub free_bytes: u32,
}

/// Receiver-clock-mastered BPA1 ring buffer session backed by `stream::bpa1::ReceiverRingBuffer`.
#[derive(uniffi::Object)]
pub struct Bpa1StreamSession {
    inner: Mutex<crate::stream::bpa1::ReceiverRingBuffer>,
}

#[uniffi::export]
impl Bpa1StreamSession {
    #[uniffi::constructor]
    pub fn new(format: AudioFormat, target_ms: u32, capacity_ms: u32) -> Self {
        Self {
            inner: Mutex::new(crate::stream::bpa1::ReceiverRingBuffer::new(
                format,
                target_ms,
                capacity_ms,
            )),
        }
    }

    pub fn push_frame_bytes(&self, frame_bytes: Vec<u8>) -> Result<u32, PlayerError> {
        let (hdr, samples) = crate::stream::bpa1::decode_audio_frame(&frame_bytes)
            .map_err(|msg| PlayerError::Decode { msg: msg.into() })?;
        let mut ring = self.inner.lock().unwrap();
        let accepted = ring
            .push_frame(&hdr, &samples)
            .map_err(|msg| PlayerError::Decode { msg: msg.into() })?;
        Ok(accepted as u32)
    }

    pub fn finish_input(&self) {
        self.inner.lock().unwrap().finish_input();
    }

    /// UniFFI lowers bytes as one buffer, avoiding a boxed Kotlin integer per sample.
    pub fn drain_pcm_bytes(&self, max_samples: u32) -> Vec<u8> {
        let samples = self.drain_samples(max_samples);
        let mut bytes = Vec::with_capacity(samples.len() * 4);
        crate::usb::pcm::pack(&samples, 4, &mut bytes);
        bytes
    }

    pub fn drain_samples(&self, max_samples: u32) -> Vec<i32> {
        self.inner
            .lock()
            .unwrap()
            .drain_samples(max_samples as usize)
    }

    pub fn buffered_ms(&self) -> u32 {
        self.inner.lock().unwrap().buffered_ms()
    }

    pub fn target_ms(&self) -> u32 {
        self.inner.lock().unwrap().target_ms()
    }

    pub fn buffer_stats(&self) -> ReceiverBufferStats {
        let ring = self.inner.lock().unwrap();
        ReceiverBufferStats {
            buffered_ms: ring.buffered_ms(),
            target_ms: ring.target_ms(),
            underruns: ring.underruns(),
            free_bytes: ring.free_bytes(),
        }
    }

    pub fn free_bytes(&self) -> u32 {
        self.inner.lock().unwrap().free_bytes()
    }

    pub fn underruns(&self) -> u32 {
        self.inner.lock().unwrap().underruns()
    }

    pub fn sequence_gaps(&self) -> u32 {
        self.inner.lock().unwrap().sequence_gaps()
    }

    pub fn is_primed(&self) -> bool {
        self.inner.lock().unwrap().is_primed()
    }

    pub fn reset(&self, starting_sequence: Option<u32>) {
        self.inner.lock().unwrap().reset(starting_sequence);
    }
}

/// One cancellable playback session owned by the hardware probe.
#[derive(uniffi::Object, Default)]
pub struct LocalCheck {
    pub(crate) stop: std::sync::atomic::AtomicBool,
}
#[uniffi::export]
impl LocalCheck {
    #[uniffi::constructor]
    pub fn new() -> std::sync::Arc<Self> {
        std::sync::Arc::new(Self::default())
    }
    pub fn cancel(&self) {
        self.stop.store(true, std::sync::atomic::Ordering::Release);
    }
    /// Caller keeps the input descriptor and claimed USB connection open until this returns.
    pub fn play_file(
        &self,
        input_fd: i32,
        fd: i32,
        descriptors: Vec<u8>,
    ) -> Result<String, PlayerError> {
        crate::local::play(self, input_fd, fd, descriptors)
    }
}

#[cfg(any(target_os = "linux", target_os = "android"))]
mod direct_dsd;

mod dsd_filter;
#[cfg(any(unix, test))]
pub(crate) mod lyric_audio;

/// Takes ownership of one newly opened local descriptor. Never touches playback.
#[uniffi::export]
pub fn lyric_clip_pcm(
    input_fd: i32,
    start_ms: u64,
    duration_ms: u64,
    fade_out_ms: u64,
) -> Result<Vec<u8>, PlayerError> {
    #[cfg(unix)]
    {
        use std::os::fd::FromRawFd;
        if input_fd >= 0 {
            let file = unsafe { std::fs::File::from_raw_fd(input_fd) };
            return lyric_audio::read_clip(file, start_ms, duration_ms, fade_out_ms);
        }
    }
    let _ = (input_fd, start_ms, duration_ms, fade_out_ms);
    Err(PlayerError::Io {
        msg: "Invalid audio descriptor".into(),
    })
}

// ---------------------------------------------------------------------
// Web Module Sandbox & URL Guard (deterministic across Rust & Kotlin)
// ---------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ModuleBlockCode {
    None,
    InvalidUrl,
    UnsupportedScheme,
    HttpsRequired,
    HttpsDowngrade,
    SsrfBlocked,
    HostNotAllowlisted,
    CrossOriginBodyRefused,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WebModuleResourcesParsed {
    pub search: Option<String>,
    pub stream: Option<String>,
    pub lyrics: Option<String>,
    pub metadata: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WebModuleManifestParsed {
    pub id: String,
    pub name: String,
    pub version: String,
    pub origin_host: String,
    pub resources: WebModuleResourcesParsed,
    pub has_declared_domains: bool,
    pub domains: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ModuleSandboxPolicy {
    pub origin_host: String,
    pub has_declared_domains: bool,
    pub declared_domains: Vec<String>,
    pub user_approved_hosts: Vec<String>,
    pub allow_local_http: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ModuleUrlDecision {
    pub allowed: bool,
    pub scheme: String,
    pub host: String,
    pub path: String,
    pub effective_port: u16,
    pub block_code: ModuleBlockCode,
    pub reason: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ModuleRedirectRequest {
    pub policy: ModuleSandboxPolicy,
    pub original_url: String,
    pub status_code: u16,
    pub location_header: String,
    pub original_method: String,
    pub has_request_body: bool,
    pub header_names: Vec<String>,
    pub resolved_target_ips: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ModuleRedirectDecision {
    pub allowed: bool,
    pub resolved_url: String,
    pub host: String,
    pub path: String,
    pub cross_origin: bool,
    pub next_method: String,
    pub drop_request_body: bool,
    pub retained_headers: Vec<String>,
    pub block_code: ModuleBlockCode,
    pub reason: String,
}

#[uniffi::export]
pub fn validate_module_declared_domain(domain: String) -> Result<String, PlayerError> {
    crate::module_sandbox::validate_declared_domain(&domain)
        .map_err(|msg| PlayerError::Extractor { msg })
}

#[uniffi::export]
pub fn parse_web_module_manifest(
    manifest_json: String,
    origin_url: String,
) -> Result<WebModuleManifestParsed, PlayerError> {
    crate::module_sandbox::parse_and_validate_manifest(&manifest_json, &origin_url)
        .map_err(|msg| PlayerError::Extractor { msg })
}

#[uniffi::export]
pub fn evaluate_module_url_guard(
    policy: ModuleSandboxPolicy,
    target_url: String,
    resolved_ips: Vec<String>,
    is_redirect_from_https: bool,
) -> ModuleUrlDecision {
    crate::module_sandbox::evaluate_module_url(
        &policy,
        &target_url,
        &resolved_ips,
        is_redirect_from_https,
    )
}

#[uniffi::export]
pub fn evaluate_module_redirect_guard(req: ModuleRedirectRequest) -> ModuleRedirectDecision {
    crate::module_sandbox::evaluate_redirect(&req)
}

/// FLAC tags describing the source. This says nothing about decoding or output.
#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct MqaSource {
    pub original_sample_rate: Option<u32>,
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
    pub mqa: Option<MqaSource>,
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

/// Independently decodable stereo IMA blocks for the paired RFCOMM link.
#[uniffi::export]
pub fn bt_pack(pcm: Vec<u8>, bits: u16, divisor: u8) -> Result<Vec<u8>, PlayerError> {
    crate::bt::pack(&pcm, bits, divisor)
}

#[uniffi::export]
pub fn bt_unpack(block: Vec<u8>) -> Result<Vec<u8>, PlayerError> {
    crate::bt::unpack(&block)
}

/// Adapt Android decoder output for the player-only remote PCM route.
#[uniffi::export]
pub fn player_stereo(pcm: Vec<u8>, width: u8, channels: u8) -> Result<Vec<u8>, PlayerError> {
    crate::remote::stereo(&pcm, width, channels)
}

/// A per-track rate converter and optional Opus encoder for remote playback.
#[derive(uniffi::Object)]
pub struct LinkEncoder(Mutex<crate::link::Encoder>);

#[uniffi::export]
impl LinkEncoder {
    #[uniffi::constructor]
    pub fn new(input: u32, bits: u16, output: u32, kbps: u32) -> Result<Self, PlayerError> {
        Ok(Self(Mutex::new(crate::link::Encoder::new(
            input, bits, output, kbps,
        )?)))
    }

    pub fn push(&self, bytes: Vec<u8>, end: bool) -> Result<Vec<Vec<u8>>, PlayerError> {
        self.0.lock().unwrap().push(&bytes, end)
    }
}

#[derive(uniffi::Object)]
pub struct LinkDecoder(Mutex<opus::Decoder>);

#[uniffi::export]
impl LinkDecoder {
    #[uniffi::constructor]
    pub fn new() -> Result<Self, PlayerError> {
        Ok(Self(Mutex::new(crate::link::decoder()?)))
    }

    pub fn decode(&self, packet: Vec<u8>) -> Result<Vec<u8>, PlayerError> {
        crate::link::decode(&mut self.0.lock().unwrap(), &packet)
    }
}

// ---------------------------------------------------------------------
// Authentic deterministic osu!-style beatmap generator & auto-play simulation
// (Strictly read-only analysis; never modifies PCM/DSD output or fidelity.rs)
// ---------------------------------------------------------------------

#[derive(uniffi::Object)]
pub struct BeatmapEngine(crate::beatmap::CompiledBeatmap);

#[uniffi::export]
impl BeatmapEngine {
    #[uniffi::constructor]
    #[allow(clippy::too_many_arguments)]
    pub fn from_pcm(
        track_key: String,
        samples_mono: Vec<f32>,
        sample_rate: u32,
        fallback_bpm: f32,
        duration_ms: u64,
        approach_rate: f32,
        circle_size: f32,
        density_scale: f32,
    ) -> Self {
        let profile =
            crate::beatmap::analyze_audio(&samples_mono, sample_rate, fallback_bpm, duration_ms);
        let fingerprint = samples_mono
            .iter()
            .step_by((samples_mono.len() / 64).max(1))
            .fold(0u64, |acc, s| {
                acc.wrapping_mul(31).wrapping_add(s.to_bits() as u64)
            });
        Self(crate::beatmap::generate_beatmap(
            &track_key,
            &profile,
            fingerprint,
            approach_rate,
            circle_size,
            density_scale,
        ))
    }

    pub fn compiled(&self) -> crate::beatmap::CompiledBeatmap {
        self.0.clone()
    }

    pub fn frame_state(
        &self,
        playback_position_ms: u64,
        visual_offset_ms: i32,
    ) -> crate::beatmap::BeatmapFrameState {
        crate::beatmap::evaluate_frame_state(&self.0, playback_position_ms, visual_offset_ms)
    }
}

#[uniffi::export]
pub fn analyze_beatmap_audio(
    samples_mono: Vec<f32>,
    sample_rate: u32,
    fallback_bpm: f32,
    duration_ms: u64,
) -> crate::beatmap::AudioAnalysisProfile {
    crate::beatmap::analyze_audio(&samples_mono, sample_rate, fallback_bpm, duration_ms)
}

#[uniffi::export]
pub fn generate_compiled_beatmap(
    track_key: String,
    analysis: crate::beatmap::AudioAnalysisProfile,
    audio_fingerprint: u64,
    approach_rate: f32,
    circle_size: f32,
    density_scale: f32,
) -> crate::beatmap::CompiledBeatmap {
    crate::beatmap::generate_beatmap(
        &track_key,
        &analysis,
        audio_fingerprint,
        approach_rate,
        circle_size,
        density_scale,
    )
}

// ---------------------------------------------------------------------
// Seamless Quality Upgrade / Pidazz It! waveform verification & alignment
// (Strictly read-only analysis; never modifies PCM/DSD output or fidelity.rs)
// ---------------------------------------------------------------------

#[uniffi::export]
pub fn verify_quality_upgrade_alignment(
    reference_mono: Vec<f32>,
    candidate_mono: Vec<f32>,
    sample_rate: u32,
    max_lag_samples: u32,
    min_confidence: f32,
) -> crate::quality_upgrade::AlignmentVerification {
    crate::quality_upgrade::verify_and_align_waveforms(
        &reference_mono,
        &candidate_mono,
        sample_rate,
        max_lag_samples,
        min_confidence,
    )
}

// ---------------------------------------------------------------------
// On-device multi-language Smart Lyric Sync (16 kHz mono f32 isolated path)
// ---------------------------------------------------------------------

#[uniffi::export]
pub fn smart_lyric_model_catalog() -> Vec<crate::lyric_sync::LyricModelSpec> {
    crate::lyric_sync::model_catalog()
}

#[uniffi::export]
pub fn smart_lyric_required_models(selected_model_ids: Vec<String>) -> Vec<String> {
    crate::lyric_sync::resolve_required_models(&selected_model_ids)
}

#[uniffi::export]
pub fn smart_lyric_route_line(
    line: String,
    installed_model_ids: Vec<String>,
) -> crate::lyric_sync::RouteDecision {
    crate::lyric_sync::route_lyric_line(&line, &installed_model_ids)
}

#[uniffi::export]
pub fn smart_lyric_segment_vocals(pcm_16k_mono: Vec<f32>) -> Vec<crate::lyric_sync::VocalSegment> {
    crate::lyric_sync::segment_vocals_16k(&pcm_16k_mono)
}

#[uniffi::export]
pub fn smart_lyric_format_timestamp(ms: u64) -> String {
    crate::lyric_sync::format_lrc_timestamp(ms)
}

#[uniffi::export]
pub fn smart_lyric_backends_status() -> String {
    crate::lyric_sync::native_backends_status()
}

#[uniffi::export]
pub fn smart_lyric_align_plain_lyrics(
    plain_lines: Vec<String>,
    pcm_16k_mono: Vec<f32>,
    installed_model_ids: Vec<String>,
    callback: Box<dyn crate::lyric_sync::LyricProgressCallback>,
) -> Vec<crate::lyric_sync::SyncedLyricLine> {
    let segments = crate::lyric_sync::segment_vocals_16k(&pcm_16k_mono);
    let mut pool = crate::lyric_sync::LruSessionPool::new(2);
    let mut results = Vec::with_capacity(plain_lines.len());
    let total = plain_lines.len().max(1) as f32;
    for (idx, line) in plain_lines.into_iter().enumerate() {
        let decision = crate::lyric_sync::route_lyric_line(&line, &installed_model_ids);
        let _ = pool.acquire(&decision.model_id);
        let ts_ms = if let Some(seg) = segments.get(idx) {
            seg.start_ms
        } else if let Some(last) = segments.last() {
            let extra = (idx.saturating_sub(segments.len() - 1) as u64) * 2_800;
            last.start_ms.saturating_add(extra)
        } else {
            (idx as u64) * 3_000
        };
        let stamp = crate::lyric_sync::format_lrc_timestamp(ts_ms);
        let lrc_line = format!("{stamp}{line}");
        callback.on_progress(ts_ms, lrc_line, (idx + 1) as f32 / total);
        results.push(crate::lyric_sync::SyncedLyricLine {
            timestamp_ms: ts_ms,
            text: line,
            language_pack: decision.language_pack,
            model_id: decision.model_id,
        });
    }
    results
}

/// Immutable visual data. Send a single score over FFI instead of allocating
/// a list of visible objects for every display refresh.
#[derive(Clone, Debug, uniffi::Record)]
pub struct VisualNote {
    pub time_ms: i64,
    pub end_ms: i64,
    pub period_ms: i64,
    pub phrase: u32,
    pub energy: f32,
    pub kind: u8,
    pub repeats: u8,
    pub combo: u32,
    pub color: u8,
    pub points: Vec<f32>,
    pub accents: Vec<f32>,
}

#[derive(uniffi::Object)]
pub struct VisualScan {
    inner: Mutex<crate::visual_scan::Scanner>,
}

#[uniffi::export]
impl VisualScan {
    #[uniffi::constructor]
    pub fn new(input_fd: i32) -> Result<Self, PlayerError> {
        Ok(Self {
            inner: Mutex::new(crate::visual_scan::Scanner::open(input_fd)?),
        })
    }

    pub fn scan_batch(&self) -> Result<bool, PlayerError> {
        self.inner.lock().unwrap().batch()
    }

    pub fn compile_score(&self, density: f32) -> Vec<VisualNote> {
        self.inner.lock().unwrap().compile(density)
    }
}

#[uniffi::export]
pub fn live_visual_score(samples: Vec<f32>, density: f32) -> Vec<VisualNote> {
    crate::visual_scan::live(&samples, density)
}

/// Inspect an import (no destination) or expand a verified Basic graph to FP32.
/// Returns true when the original graph used half precision.
#[uniffi::export]
pub fn prepare_stem_graph(
    source: String,
    destination: Option<String>,
) -> Result<bool, PlayerError> {
    crate::stems::precision::prepare(&source, destination.as_deref())
        .map_err(|_| crate::stems::invalid())
}

/// Input facts and the approved model's fixed window dimensions.
#[derive(Clone, uniffi::Record)]
pub struct StemRequest {
    pub root: String,
    pub key: String,
    pub model_rate: u32,
    pub window: u32,
    pub overlap: u32,
    /// 4096 selects Spleeter stereo magnitudes, 0 selects interleaved waveform.
    pub fft: u32,
    pub delay: u32,
    pub padding: u32,
    pub start_ms: u64,
    pub end_ms: u64,
    pub duration_ms: u64,
}

#[derive(uniffi::Object)]
pub struct StemPreparation {
    job: Mutex<crate::stems::Preparation>,
}

#[uniffi::export]
impl StemPreparation {
    #[uniffi::constructor]
    pub fn new(input_fd: i32, request: StemRequest) -> Result<Self, PlayerError> {
        let source = crate::decode::DecodeSession::open_fd(input_fd, None)?;
        let job = crate::stems::Preparation::open(source, request)?;
        Ok(Self {
            job: Mutex::new(job),
        })
    }

    pub fn reserve(&self, limit: u64, free: u64, playing: String) -> Result<(), PlayerError> {
        self.job.lock().unwrap().reserve(limit, free, &playing)
    }

    pub fn progress(&self) -> u32 {
        self.job.lock().unwrap().progress()
    }

    /// Skip in bounded steps so even a long resume is interruptible.
    pub fn aligned(&self) -> Result<bool, PlayerError> {
        self.job.lock().unwrap().aligned()
    }

    pub fn input(&self) -> Result<Vec<u8>, PlayerError> {
        let pcm = self.job.lock().unwrap().input()?;
        Ok(pcm.into_iter().flat_map(f32::to_le_bytes).collect())
    }

    /// Spleeter estimates are little-endian f32 in vocals, drums, bass, other order.
    pub fn commit(&self, output: Vec<u8>) -> Result<(), PlayerError> {
        if !output.len().is_multiple_of(4) {
            return Err(crate::stems::commit_error("length", "all", output.len()));
        }
        self.job.lock().unwrap().commit(bytes_to_f32_le(&output))
    }

    /// Stream one Spleeter stem estimate (0=vocals, 1=drums, 2=bass, 3=other).
    /// Returns true once all four stems are received and the window is committed.
    pub fn commit_stem(&self, stem: u8, output: Vec<u8>) -> Result<bool, PlayerError> {
        if !output.len().is_multiple_of(4) {
            return Err(crate::stems::commit_error("length", "all", output.len()));
        }
        self.job
            .lock()
            .unwrap()
            .commit_stem(stem, bytes_to_f32_le(&output))
    }
}

#[derive(uniffi::Object)]
pub struct StemPlayback {
    reader: crate::stems::Playback,
}

#[uniffi::export]
impl StemPlayback {
    #[uniffi::constructor]
    pub fn new(root: String, key: String) -> Result<Self, PlayerError> {
        Ok(Self {
            reader: crate::stems::Playback::open(&root, &key)?,
        })
    }

    /// Disk reads belong to a background worker, never the audio callback.
    pub fn prefetch(&self) {
        self.reader.prefetch();
    }

    pub fn progress(&self) -> u32 {
        self.reader.progress()
    }

    pub fn mix(
        &self,
        pcm: Vec<u8>,
        pts_us: i64,
        rate: u32,
        channels: u8,
        levels: Vec<f32>,
    ) -> Option<Vec<u8>> {
        if levels == [1.0; 4] || !pcm.len().is_multiple_of(4) {
            return None;
        }
        let mut samples = bytes_to_f32_le(&pcm);
        self.reader
            .mix(
                &mut samples,
                pts_us,
                rate,
                channels,
                levels.try_into().ok()?,
            )
            .then(|| samples.into_iter().flat_map(f32::to_le_bytes).collect())
    }
}

/// Decoded stream metadata returned by `RustDecoder`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct DecodedTrackFormat {
    pub sample_rate: u32,
    pub channels: u8,
    pub bit_depth: u16,
    pub duration_ms: u64,
}

/// Unified Rust Symphonia PCM decoder for Tier C (managed mixer) local playback.
#[derive(uniffi::Object)]
pub struct RustDecoder {
    inner: Mutex<crate::decode::DecodeSession>,
}

#[uniffi::export]
impl RustDecoder {
    #[uniffi::constructor]
    pub fn open_fd(input_fd: i32, hint_ext: String) -> Result<Self, PlayerError> {
        let ext = if hint_ext.is_empty() {
            None
        } else {
            Some(hint_ext.as_str())
        };
        Ok(Self {
            inner: Mutex::new(crate::decode::DecodeSession::open_fd(input_fd, ext)?),
        })
    }

    pub fn format(&self) -> DecodedTrackFormat {
        let f = self.inner.lock().unwrap().format();
        DecodedTrackFormat {
            sample_rate: f.sample_rate,
            channels: f.channels,
            bit_depth: f.bit_depth,
            duration_ms: f.duration_ms.unwrap_or(0),
        }
    }

    /// Interleaved little-endian `f32`. A list of floats would reach Kotlin as one object per sample.
    pub fn read_f32_bytes(&self, max_frames: u32) -> Result<Vec<u8>, PlayerError> {
        let samples = self.inner.lock().unwrap().read_f32(max_frames as usize)?;
        Ok(samples.into_iter().flat_map(f32::to_le_bytes).collect())
    }

    pub fn seek_ms(&self, position_ms: u64) -> Result<u64, PlayerError> {
        self.inner.lock().unwrap().seek_ms(position_ms)
    }

    pub fn position_ms(&self) -> u64 {
        self.inner.lock().unwrap().position_ms()
    }

    pub fn is_eof(&self) -> bool {
        self.inner.lock().unwrap().is_eof()
    }
}

// ---------------------------------------------------------------------
// MixxIt! dual-deck automix, rate policy, WSOLA v2 & phrase snapping
// (Never sets OutputStatus; `fidelity.rs` remains the sole authority.)
// ---------------------------------------------------------------------

#[uniffi::export]
pub fn automix_decide_rate_policy(
    policy: crate::automix::AutoMixRateMismatchPolicy,
    deck_a: AudioFormat,
    deck_b: AudioFormat,
    exclusive_hardware_sink: bool,
) -> crate::automix::MixRateDecision {
    crate::automix::decide_mix_rate_policy(policy, deck_a, deck_b, exclusive_hardware_sink)
}

#[uniffi::export]
pub fn automix_snap_to_phrase_ms(
    target_ms: u64,
    duration_ms: u64,
    bpm: f32,
    first_beat_offset_ms: u64,
    phrase_bars: u8,
) -> u64 {
    crate::automix::snap_outro_to_phrase_ms(
        target_ms,
        duration_ms,
        bpm,
        first_beat_offset_ms,
        phrase_bars,
    )
}

#[derive(uniffi::Object)]
pub struct AutomixWsola {
    inner: Mutex<crate::automix::WsolaStretcher>,
}

#[uniffi::export]
impl AutomixWsola {
    #[uniffi::constructor]
    pub fn new(sample_rate: u32, channels: u8) -> Self {
        Self {
            inner: Mutex::new(crate::automix::WsolaStretcher::new(sample_rate, channels)),
        }
    }

    pub fn push_and_stretch(
        &self,
        input: Vec<u8>,
        output_frames: u32,
        tempo_ratio: f32,
    ) -> Vec<u8> {
        let samples: Vec<f32> = input
            .as_chunks::<4>()
            .0
            .iter()
            .copied()
            .map(f32::from_le_bytes)
            .collect();
        self.inner
            .lock()
            .unwrap()
            .push_and_stretch(&samples, output_frames as usize, tempo_ratio)
            .into_iter()
            .flat_map(f32::to_le_bytes)
            .collect()
    }

    pub fn recommended_input_frames(&self, output_frames: u32, tempo_ratio: f32) -> u32 {
        self.inner
            .lock()
            .unwrap()
            .recommended_input_frames(output_frames as usize, tempo_ratio) as u32
    }

    pub fn consumed_source_frames(&self) -> u64 {
        self.inner.lock().unwrap().consumed_source_frames()
    }

    pub fn reset(&self) {
        self.inner.lock().unwrap().reset();
    }
}

#[derive(uniffi::Object)]
pub struct AutomixDualDeck {
    inner: Mutex<crate::automix::DualDeckMixer>,
}

#[uniffi::export]
impl AutomixDualDeck {
    #[uniffi::constructor]
    pub fn new(sample_rate: u32, channels: u8) -> Self {
        Self {
            inner: Mutex::new(crate::automix::DualDeckMixer::new(sample_rate, channels)),
        }
    }

    pub fn phase(&self) -> crate::automix::AutoMixPhase {
        self.inner.lock().unwrap().phase()
    }

    pub fn set_phase(&self, phase: crate::automix::AutoMixPhase) {
        self.inner.lock().unwrap().set_phase(phase);
    }

    pub fn is_forcing_processing(&self) -> bool {
        self.inner.lock().unwrap().is_forcing_processing()
    }

    pub fn mix_block(
        &self,
        deck_a: Vec<f32>,
        deck_b: Vec<f32>,
        progress: f32,
        bass_swap: bool,
    ) -> Vec<f32> {
        self.inner
            .lock()
            .unwrap()
            .mix_block(&deck_a, &deck_b, progress, bass_swap)
    }

    pub fn reset(&self) {
        self.inner.lock().unwrap().reset();
    }
}

/// One continuous PCM stream at the DAC's existing clock. Keep interpolation
/// history across the unread portion of deck B and subsequent decoder blocks.
#[derive(uniffi::Object)]
pub struct MixUsbConverter {
    inner: Mutex<(crate::automix::DualDeckResampler, u32)>,
    bits: u16,
}

#[uniffi::export]
impl MixUsbConverter {
    #[uniffi::constructor]
    pub fn new(source: AudioFormat, output: AudioFormat) -> Self {
        Self {
            inner: Mutex::new((
                crate::automix::DualDeckResampler::new(
                    source.sample_rate,
                    output.sample_rate,
                    source.channels,
                    output.channels,
                    true,
                ),
                0x9E37_79B9,
            )),
            bits: output.bit_depth,
        }
    }

    /// Little-endian float PCM in, MSB-aligned signed 32-bit PCM out.
    pub fn convert(&self, pcm: Vec<u8>, finish: bool) -> Vec<u8> {
        let mut inner = self.inner.lock().unwrap();
        let (deck, seed) = &mut *inner;
        deck.usb_pcm(&pcm, finish, self.bits, seed)
    }
}

/// One transition, one decoder producer and one playback worker. PCM crosses
/// UniFFI as little-endian floats in bulk, never as a boxed sequence of samples.
#[derive(uniffi::Object)]
pub struct MixTransition {
    queue: crate::automix::DeckQueue,
    playback: Mutex<crate::automix::DeckPlayback>,
}

#[uniffi::export]
impl MixTransition {
    #[uniffi::constructor]
    pub fn new(source: AudioFormat, output: AudioFormat, light: bool) -> Self {
        Self {
            queue: crate::automix::DeckQueue::new(source),
            playback: Mutex::new(crate::automix::DeckPlayback::new(source, output, light)),
        }
    }

    /// All or nothing. On backpressure the producer keeps the complete block.
    pub fn offer(&self, pcm: Vec<u8>) -> bool {
        self.queue.offer(&pcm)
    }

    pub fn queued_frames(&self) -> u32 {
        self.queue.queued_frames() as u32
    }

    pub fn incoming(&self, frames: u32, tempo: f32) -> Vec<u8> {
        self.playback
            .lock()
            .unwrap()
            .incoming(&self.queue, frames as usize, tempo)
    }

    pub fn blend(
        &self,
        mut outgoing: Vec<u8>,
        incoming: Vec<u8>,
        envelope: crate::automix::MixEnvelope,
    ) -> Vec<u8> {
        self.playback
            .lock()
            .unwrap()
            .blend(&mut outgoing, &incoming, envelope);
        outgoing
    }

    #[allow(clippy::too_many_arguments)]
    pub fn blend_with_fx(
        &self,
        mut outgoing: Vec<u8>,
        incoming: Vec<u8>,
        envelope: crate::automix::MixEnvelope,
        fx_a: crate::automix::MixDeckFxParams,
        fx_b: crate::automix::MixDeckFxParams,
        vocal_duck: f32,
        echo_bpm: f32,
        echo_wet: f32,
    ) -> Vec<u8> {
        self.playback.lock().unwrap().blend_with_fx(
            &mut outgoing,
            &incoming,
            envelope,
            fx_a,
            fx_b,
            vocal_duck,
            echo_bpm,
            echo_wet,
        );
        outgoing
    }

    pub fn phase(&self) -> crate::automix::AutoMixPhase {
        self.playback.lock().unwrap().phase()
    }

    pub fn played_frames(&self) -> u64 {
        self.playback.lock().unwrap().played_frames()
    }

    /// Call only after stopping the decoder. Returns the unplayed native PCM.
    pub fn handoff(&self) -> Vec<u8> {
        self.playback.lock().unwrap().handoff(&self.queue)
    }
}

/// Scan intro and outro composition on the analysis worker. Rust closes the descriptor.
#[uniffi::export]
pub fn analyze_mix_edges(fd: i32) -> Option<crate::mix_cues::MixEdges> {
    crate::mix_cues::analyze_mix_edges(fd)
}

#[uniffi::export]
pub fn analyze_stream_intro(bytes: Vec<u8>) -> Option<u64> {
    crate::mix_cues::stream_intro(bytes)
}

// Separate, read-only analysis. Times are media times, before display offsets.
#[derive(uniffi::Record)]
pub struct TimingSourceLine {
    pub text: String,
    pub start_ms: Option<i64>,
    pub end_ms: Option<i64>,
    pub word_starts: Vec<i64>,
}

#[derive(uniffi::Record)]
pub struct TimingSource {
    pub lines: Vec<TimingSourceLine>,
    pub online: bool,
}

#[derive(uniffi::Record, Debug)]
pub struct EstimatedWord {
    pub text: String,
    pub start_ms: i64,
    pub end_ms: i64,
}

#[derive(uniffi::Record, Debug)]
pub struct LineEstimate {
    pub index: i32,
    pub start_ms: i64,
    pub end_ms: i64,
    pub confidence: f32,
    pub words: Vec<EstimatedWord>,
    pub word_confidence: f32,
}

#[derive(uniffi::Record, Debug, Default)]
pub struct SongTiming {
    pub candidate: i32,
    pub lines: Vec<LineEstimate>,
    pub offset_ms: i32,
    pub drift_ppm: i32,
    pub suggest_only: bool,
    pub wrong_version: bool,
}

#[uniffi::export(callback_interface)]
pub trait TimingBudget: Send + Sync {
    fn can_continue(&self) -> bool;
}

/// Consumes the detached descriptor even on early exit.
#[uniffi::export]
pub fn analyze_lyric_timing(
    fd: i32,
    sources: Vec<TimingSource>,
    budget: Box<dyn TimingBudget>,
) -> Option<SongTiming> {
    crate::lyric_sync::timing::analyze(fd, &sources, budget.as_ref())
}

/// Analysis-only stream for Android's software codecs. Holds feature frames,
/// never the entire decoded song. Dropping an unfinished scan discards it.
#[derive(uniffi::Object)]
pub struct LyricPcmScan {
    sources: Vec<TimingSource>,
    inner: Mutex<Option<crate::lyric_sync::timing::Scanner>>,
}

#[uniffi::export]
impl LyricPcmScan {
    #[uniffi::constructor]
    pub fn new(sources: Vec<TimingSource>) -> Self {
        Self {
            sources,
            inner: Mutex::new(Some(crate::lyric_sync::timing::Scanner::new())),
        }
    }

    /// Interleaved stereo S16LE, 8 kHz. Reject partial frames and oversized blocks.
    pub fn push_pcm(&self, pcm: Vec<u8>) -> bool {
        let mut inner = self.inner.lock().unwrap();
        if inner.as_mut().is_some_and(|s| s.push_stereo_bytes(&pcm)) {
            return true;
        }
        *inner = None;
        false
    }

    pub fn finish(&self, budget: Box<dyn TimingBudget>) -> Option<SongTiming> {
        let scanner = self.inner.lock().unwrap().take()?;
        crate::lyric_sync::timing::finish(scanner, &self.sources, budget.as_ref())
    }
}

// ---------------------------------------------------------------------
// Unified Rust playback engine, standalone DSP, DSD modulator, telemetry
// (Never fabricates OutputStatus; `fidelity.rs` remains the sole authority.)
// ---------------------------------------------------------------------

fn bytes_to_f32_le(bytes: &[u8]) -> Vec<f32> {
    bytes
        .as_chunks::<4>()
        .0
        .iter()
        .copied()
        .map(f32::from_le_bytes)
        .collect()
}

fn map_crossfeed_level(level: u8) -> crate::dsp::crossfeed::CrossfeedLevel {
    match level {
        1 => crate::dsp::crossfeed::CrossfeedLevel::Light,
        2 => crate::dsp::crossfeed::CrossfeedLevel::Medium,
        3 => crate::dsp::crossfeed::CrossfeedLevel::Strong,
        _ => crate::dsp::crossfeed::CrossfeedLevel::Off,
    }
}

/// The fidelity summary is not a playback preset: keep the ears independent.
#[derive(uniffi::Record)]
pub struct PlaybackEq {
    pub left: PeqPreset,
    pub right: PeqPreset,
    pub left_trim_db: f32,
    pub right_trim_db: f32,
}

fn playback_eq(eq: Option<PlaybackEq>) -> crate::dsp::peq::DualChannelPeqConfig {
    eq.map(|eq| {
        crate::dsp::peq::DualChannelPeqConfig::from_dual(
            eq.left,
            eq.right,
            eq.left_trim_db,
            eq.right_trim_db,
        )
    })
    .unwrap_or_default()
}

/// Factual properties read back from the native audio output stream.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct NativeOutputFacts {
    pub sample_rate: u32,
    pub channels: u8,
    pub bit_depth: u16,
    pub is_float: bool,
    pub is_exclusive: bool,
    pub sharing_mode: i32,
    pub device_id: i32,
    pub frames_per_burst: u32,
    pub buffer_size_frames: u32,
    pub is_aaudio: bool,
}

/// In-memory, managed-output previews. Slice times are relative to the loaded window.
#[derive(uniffi::Object, Default)]
pub struct RustSnippetPlayer {
    inner: Mutex<crate::engine::snippet_player::SnippetPlayer>,
}

#[uniffi::export]
impl RustSnippetPlayer {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self::default()
    }

    pub fn prepare_file(
        &self,
        path: String,
        search_start_ms: u64,
        max_window_ms: u64,
        skip_leading_silence: bool,
    ) -> Result<String, PlayerError> {
        crate::engine::snippet_player::SnippetPlayer::prepare_file(
            &self.inner,
            &path,
            search_start_ms,
            max_window_ms,
            skip_leading_silence,
        )
    }

    pub fn play_slice(&self, start_ms: u64, end_ms: u64) -> Result<(), PlayerError> {
        self.inner.lock().unwrap().play_slice(start_ms, end_ms)
    }

    pub fn stop(&self) {
        self.inner.lock().unwrap().stop();
    }

    pub fn clear(&self) {
        self.inner.lock().unwrap().clear();
    }

    pub fn status_json(&self) -> String {
        self.inner.lock().unwrap().status_json()
    }

    pub fn slice_pcm16_bytes(&self, start_ms: u64, end_ms: u64) -> Result<Vec<u8>, PlayerError> {
        self.inner
            .lock()
            .unwrap()
            .slice_pcm16_bytes(start_ms, end_ms)
    }
}

#[derive(uniffi::Object)]
pub struct RustPlaybackEngine {
    inner: crate::engine::playback::PlaybackEngine,
}

#[uniffi::export]
impl RustPlaybackEngine {
    #[uniffi::constructor]
    pub fn new_native(weak_device: bool, device_id: Option<i32>) -> Self {
        Self {
            inner: crate::engine::playback::PlaybackEngine::new_native(weak_device, device_id),
        }
    }

    pub fn open_fd(
        &self,
        input_fd: i32,
        hint_ext: String,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<DecodedTrackFormat, PlayerError> {
        let ext = (!hint_ext.is_empty()).then_some(hint_ext.as_str());
        let f = self.inner.open_fd(input_fd, ext, start_ms, end_ms)?;
        Ok(DecodedTrackFormat {
            sample_rate: f.sample_rate,
            channels: f.channels,
            bit_depth: f.bit_depth,
            duration_ms: f.duration_ms.unwrap_or(0),
        })
    }

    pub fn queue_next_fd(
        &self,
        input_fd: i32,
        hint_ext: String,
        start_ms: u64,
        end_ms: u64,
    ) -> Result<bool, PlayerError> {
        let ext = (!hint_ext.is_empty()).then_some(hint_ext.as_str());
        self.inner.queue_next_fd(input_fd, ext, start_ms, end_ms)
    }

    pub fn play(&self) -> Result<(), PlayerError> {
        self.inner.play()
    }

    pub fn pause(&self) {
        self.inner.pause();
    }

    pub fn resume(&self) {
        self.inner.resume();
    }

    pub fn stop(&self) {
        self.inner.stop();
    }

    pub fn seek_ms(&self, position_ms: u64) -> Result<u64, PlayerError> {
        self.inner.seek_ms(position_ms)
    }

    pub fn set_dsp_peq(&self, preset: Option<PlaybackEq>) {
        self.inner.set_playback_eq(playback_eq(preset));
    }

    pub fn set_dsp_dazzhhh(&self, session: Option<std::sync::Arc<DazzhhhSession>>) {
        self.inner.set_dsp_dazzhhh(session.map(|s| s.link.clone()));
    }

    pub fn set_dsp_dazzmosphere(
        &self,
        enabled: bool,
        angle: f32,
        distance: f32,
        room: f32,
        head: f32,
        shadow: f32,
    ) {
        use crate::dsp::dazzmosphere::Settings;
        let settings = Settings::new(enabled, angle, distance, room, head, shadow);
        self.inner.set_dsp_dazzmosphere(settings);
    }

    pub fn set_dsp_crossfeed(&self, level: u8) {
        self.inner.set_dsp_crossfeed(map_crossfeed_level(level));
    }

    pub fn set_dsp_loudness(
        &self,
        enabled: bool,
        volume_db: f32,
        strength: f32,
        reference_db: f32,
    ) {
        self.inner
            .set_dsp_loudness(crate::dsp::loudness::Iso226LoudnessSettings {
                enabled,
                attenuation_db: volume_db,
                strength,
                reference_db,
            });
    }

    pub fn set_dsp_limiter(
        &self,
        enabled: bool,
        ceiling_db: f32,
        lookahead_ms: f32,
        release_ms: f32,
    ) {
        self.inner
            .set_dsp_limiter(crate::dsp::limiter::LookaheadLimiterSettings {
                enabled,
                ceiling_db,
                lookahead_ms,
                release_ms,
            });
    }

    pub fn set_dsp_replay_gain(&self, enabled: bool, gain_db: f32, glide: bool) {
        self.inner
            .set_dsp_replay_gain(enabled, gain_db, enabled && glide);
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
        self.inner.set_dsp_tube_amp(
            enabled,
            topology,
            drive,
            bias_asymmetry,
            transformer_warmth,
            wet_mix,
        );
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
        self.inner.set_dsp_r2r_dac(
            enabled,
            topology,
            ladder_texture,
            nos_rolloff,
            analog_warmth,
            wet_mix,
        );
    }

    pub fn set_dsp_dynamics(&self, compressor_mode: u8, soft_limiter: bool, channel_balance: f32) {
        self.inner
            .set_dsp_dynamics(compressor_mode, soft_limiter, channel_balance);
    }

    /// Planar little-endian f32 impulse channels. Invalid or empty data clears the filter.
    pub fn set_dsp_impulse_pcm(
        &self,
        enabled: bool,
        sample_rate: u32,
        channels: u8,
        pcm_le_bytes: Vec<u8>,
    ) {
        self.inner
            .set_dsp_impulse_pcm(enabled, sample_rate, channels, pcm_le_bytes);
    }

    pub fn gapless_transition_count(&self) -> u64 {
        self.inner.gapless_transition_count()
    }

    /// Post-DSP f32 little-endian, in the opened stream format, at most one FFT window.
    pub fn poll_meter_pcm(&self, watching: bool) -> Vec<u8> {
        self.inner.poll_meter_pcm(watching)
    }

    pub fn set_volume_linear(&self, gain: f32) {
        self.inner.set_volume_linear(gain);
    }

    pub fn position_ms(&self) -> u64 {
        self.inner.position_ms()
    }

    pub fn duration_ms(&self) -> u64 {
        self.inner.duration_ms()
    }

    pub fn is_playing(&self) -> bool {
        self.inner.is_playing()
    }

    pub fn is_eof(&self) -> bool {
        self.inner.is_eof()
    }

    pub fn is_dsp_active(&self) -> bool {
        self.inner.is_dsp_active()
    }

    pub fn underrun_count(&self) -> u32 {
        self.inner.underrun_count()
    }

    pub fn granted_output_facts(&self) -> Option<NativeOutputFacts> {
        self.inner.granted_facts().map(|facts| NativeOutputFacts {
            sample_rate: facts.sample_rate,
            channels: facts.channels,
            bit_depth: facts.bit_depth,
            is_float: facts.is_float,
            is_exclusive: facts.is_exclusive,
            sharing_mode: facts.sharing_mode,
            device_id: facts.device_id,
            frames_per_burst: facts.frames_per_burst,
            buffer_size_frames: facts.buffer_size_frames,
            is_aaudio: matches!(facts.backend, crate::output::OutputBackendKind::Aaudio),
        })
    }
}

fn cue_route_target(
    kind: &str,
    device_id: i32,
    bus: u8,
    address: u8,
) -> Result<CueRouteTarget, PlayerError> {
    match kind {
        "aaudio" => Ok(CueRouteTarget::Aaudio { device_id }),
        "direct_usb" => Ok(CueRouteTarget::DirectUsb {
            usb_fd: device_id,
            bus,
            address,
        }),
        _ => Err(PlayerError::Output {
            msg: format!("unknown cue preview route kind: {kind}"),
        }),
    }
}

fn cue_combo_name(combo: CueRouteCombo) -> &'static str {
    match combo {
        CueRouteCombo::DirectUsbMainAndAaudioCue => "DirectUsbMainAndAaudioCue",
        CueRouteCombo::AaudioMainAndDirectUsbCue => "AaudioMainAndDirectUsbCue",
        CueRouteCombo::DualAaudio => "DualAaudio",
        CueRouteCombo::DualDirectUsb => "DualDirectUsb",
    }
}

#[derive(uniffi::Object)]
pub struct RustCuePreviewEngine {
    inner: CuePreviewEngine,
}

impl Default for RustCuePreviewEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl RustCuePreviewEngine {
    fn player_error(&self, error: CuePreviewError) -> PlayerError {
        match error {
            CuePreviewError::Decode { msg } => PlayerError::Decode { msg },
            // The engine wraps both backends' sink errors in OutputOpenFailed.
            CuePreviewError::OutputOpenFailed { msg }
                if matches!(
                    self.inner.status().cue_route,
                    Some(CueRouteTarget::DirectUsb { .. })
                ) =>
            {
                PlayerError::UsbHardware { msg }
            }
            _ => PlayerError::Output {
                msg: error.to_string(),
            },
        }
    }
}

#[uniffi::export]
impl RustCuePreviewEngine {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self {
            inner: CuePreviewEngine::new(CuePreviewEngine::default_sink_factory()),
        }
    }

    #[allow(clippy::too_many_arguments)]
    pub fn load(
        &self,
        path: String,
        main_kind: String,
        main_device_id: i32,
        main_usb_bus: u8,
        main_usb_addr: u8,
        cue_kind: String,
        cue_device_id: i32,
        cue_usb_bus: u8,
        cue_usb_addr: u8,
        cue_usb_descriptors: Vec<u8>,
    ) -> Result<String, PlayerError> {
        // Even an unknown route kind must silence the previous preview.
        let main = cue_route_target(&main_kind, main_device_id, main_usb_bus, main_usb_addr)
            .inspect_err(|_| self.inner.stop())?;
        let cue = cue_route_target(&cue_kind, cue_device_id, cue_usb_bus, cue_usb_addr)
            .inspect_err(|_| self.inner.stop())?;
        let combo = self
            .inner
            .load_with_usb_descriptors(
                path,
                main,
                cue,
                if cue_usb_descriptors.is_empty() {
                    None
                } else {
                    Some(cue_usb_descriptors)
                },
            )
            .map_err(|e| self.player_error(e))?;
        Ok(cue_combo_name(combo).into())
    }

    pub fn play(&self) -> Result<(), PlayerError> {
        self.inner.play().map_err(|e| self.player_error(e))
    }

    pub fn pause(&self) {
        self.inner.pause();
    }

    pub fn seek_ms(&self, position_ms: u64) -> Result<u64, PlayerError> {
        self.inner
            .seek_ms(position_ms)
            .map_err(|e| self.player_error(e))
    }

    pub fn set_volume(&self, volume: f32) {
        self.inner.set_volume(volume);
    }

    pub fn stop(&self) {
        self.inner.stop();
    }

    pub fn status_json(&self) -> String {
        let status = self.inner.status();
        let state = match status.state {
            CuePlaybackState::Stopped => "Stopped",
            CuePlaybackState::Playing => "Playing",
            CuePlaybackState::Paused => "Paused",
        };
        serde_json::json!({
            "state": state,
            "route_combo": status.route_combo.map(cue_combo_name),
            "position_ms": status.position_ms,
            "duration_ms": status.duration_ms,
            "volume": status.volume_linear,
            "underruns": status.underruns,
            "last_error": status.last_error,
        })
        .to_string()
    }
}

/// Prepared on the IR worker. Transfer the FFT state once, without holding
/// the live chain's lock during file conversion, resampling or FFT planning.
#[derive(uniffi::Object)]
pub struct RustDspImpulse {
    convolver: Mutex<Option<crate::dsp::convolver::Convolver>>,
}

#[uniffi::export]
impl RustDspImpulse {
    #[uniffi::constructor]
    pub fn new(rate: u32, channels: u8, pcm: Vec<u8>, output_rate: u32) -> Self {
        let wave = crate::engine::playback::planar_impulse(rate, channels, &pcm);
        let convolver = wave
            .filter(|_| (8_000..=768_000).contains(&output_rate))
            .map(|w| crate::dsp::convolver::Convolver::from_wave(&w, output_rate));
        Self {
            convolver: Mutex::new(convolver),
        }
    }
}

/// One foreground listening interval. The playback thread only sees band levels.
#[derive(Default, uniffi::Object)]
pub struct DazzhhhSession {
    listener: Mutex<crate::dsp::dazzhhh::Listener>,
    link: std::sync::Arc<crate::dsp::dazzhhh::Link>,
}

#[derive(uniffi::Record)]
pub struct DazzhhhReading {
    pub noise_db: Vec<f32>,
    pub help_db: Vec<f32>,
    pub leakage: bool,
}

#[uniffi::export]
impl DazzhhhSession {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self::default()
    }

    pub fn playing(&self) -> bool {
        self.link.playing()
    }

    pub fn listen(
        &self,
        mut pcm: Vec<u8>,
        strength: f32,
        isolation_db: f32,
        shadow: f32,
        volume: f32,
    ) -> DazzhhhReading {
        let reading = self.listener.lock().unwrap().listen(
            &self.link,
            &pcm,
            strength,
            isolation_db,
            shadow,
            volume,
        );
        pcm.fill(0);
        reading
    }

    pub fn stop(&self) {
        self.link.stop();
    }
}

#[derive(uniffi::Object)]
pub struct RustDspChainHandle {
    inner: Mutex<crate::dsp::chain::RustDspChain>,
    channels: usize,
    // Never resize or replace this allocation while the handle is live.
    block: Mutex<Vec<f32>>,
}

#[uniffi::export]
impl RustDspChainHandle {
    #[uniffi::constructor]
    pub fn new(sample_rate: u32, channels: u8) -> Self {
        let channels = usize::from(channels.clamp(1, 2));
        let sample_rate = sample_rate.clamp(8_000, 768_000);
        let chain = crate::dsp::chain::RustDspChain::with_channels(sample_rate, channels);
        Self {
            inner: Mutex::new(chain),
            channels,
            block: Mutex::new(vec![0.0; 8192 * channels]),
        }
    }

    pub fn set_peq(&self, preset: Option<PlaybackEq>) {
        self.inner.lock().unwrap().set_peq(&playback_eq(preset));
    }

    pub fn set_dazzhhh(&self, session: Option<std::sync::Arc<DazzhhhSession>>) {
        self.inner
            .lock()
            .unwrap()
            .set_dazzhhh(session.map(|s| s.link.clone()));
    }

    pub fn set_dazzmosphere(
        &self,
        enabled: bool,
        angle: f32,
        distance: f32,
        room: f32,
        head: f32,
        shadow: f32,
    ) {
        use crate::dsp::dazzmosphere::Settings;
        let settings = Settings::new(enabled, angle, distance, room, head, shadow);
        self.inner.lock().unwrap().set_dazzmosphere(settings);
    }

    pub fn set_crossfeed(&self, level: u8) {
        self.inner
            .lock()
            .unwrap()
            .set_crossfeed(map_crossfeed_level(level));
    }

    pub fn set_loudness(&self, enabled: bool, volume_db: f32, strength: f32, reference_db: f32) {
        self.inner
            .lock()
            .unwrap()
            .set_loudness(crate::dsp::loudness::Iso226LoudnessSettings {
                enabled,
                attenuation_db: volume_db,
                strength,
                reference_db,
            });
    }

    pub fn set_limiter(&self, enabled: bool, ceiling_db: f32, lookahead_ms: f32, release_ms: f32) {
        self.inner
            .lock()
            .unwrap()
            .set_limiter(crate::dsp::limiter::LookaheadLimiterSettings {
                enabled,
                ceiling_db,
                lookahead_ms,
                release_ms,
            });
    }

    pub fn set_replay_gain(&self, enabled: bool, gain_db: f32, glide: bool) {
        self.inner
            .lock()
            .unwrap()
            .set_replay_gain(enabled, gain_db, enabled && glide);
    }

    pub fn set_tube_amp(
        &self,
        enabled: bool,
        topology: u8,
        drive: f32,
        bias: f32,
        warmth: f32,
        wet: f32,
    ) {
        let settings =
            crate::dsp::tube_amp::TubeAmpSettings::new(enabled, topology, drive, bias, warmth, wet);
        self.inner.lock().unwrap().set_tube_amp(settings);
    }

    pub fn set_r2r_dac(
        &self,
        enabled: bool,
        topology: u8,
        texture: f32,
        rolloff: f32,
        warmth: f32,
        wet: f32,
    ) {
        let settings = crate::dsp::r2r_dac::R2rDacSettings::new(
            enabled, topology, texture, rolloff, warmth, wet,
        );
        self.inner.lock().unwrap().set_r2r_dac(settings);
    }

    pub fn set_dynamics(&self, mode: u8, soft_limiter: bool, balance: f32) {
        let settings = crate::dsp::chain::DynamicsSettings::new(mode, soft_limiter, balance);
        self.inner.lock().unwrap().set_dynamics(settings);
    }

    pub fn set_impulse(&self, impulse: Option<std::sync::Arc<RustDspImpulse>>) {
        let convolver = impulse
            .and_then(|ir| ir.convolver.lock().unwrap().take())
            .unwrap_or_else(crate::dsp::convolver::Convolver::empty);
        self.inner.lock().unwrap().set_convolver(convolver);
    }

    pub fn is_active(&self) -> bool {
        self.inner.lock().unwrap().is_active()
    }

    /// Borrowed native-endian f32 storage. One owning PCM thread only:
    /// write -> process -> read, never access during a call or after close.
    /// No foreign address is accepted or dereferenced by Rust.
    pub fn block_address(&self) -> u64 {
        self.block.lock().unwrap().as_mut_ptr() as usize as u64
    }

    pub fn block_samples(&self) -> u32 {
        self.block.lock().unwrap().len() as u32
    }

    pub fn process_block(&self, count: u32) -> bool {
        let mut block = self.block.lock().unwrap();
        let count = count as usize;
        if count > block.len() || !count.is_multiple_of(self.channels) {
            return false;
        }
        self.inner.lock().unwrap().process(&mut block[..count]);
        true
    }

    pub fn reset_dazzmosphere(&self) {
        self.inner.lock().unwrap().reset_dazzmosphere();
    }

    pub fn drain_block(&self) -> u32 {
        let mut block = self.block.lock().unwrap();
        self.inner.lock().unwrap().drain_tail(&mut block) as u32
    }

    pub fn reset(&self) {
        self.inner.lock().unwrap().reset();
    }
}

#[test]
fn pcm_handle_bounds_bypass_reuse_and_reset() {
    let handle = RustDspChainHandle::new(48_000, 2);
    let address = handle.block_address();
    let capacity = handle.block_samples();
    assert_eq!(capacity, 16_384);
    assert!(!handle.process_block(capacity + 2));
    assert!(!handle.process_block(1));
    let input = [-0.0, f32::from_bits(1), 0.5, -0.5];
    handle.block.lock().unwrap()[..4].copy_from_slice(&input);
    assert!(handle.process_block(4));
    let read = || {
        let block = handle.block.lock().unwrap();
        [block[0], block[1], block[2], block[3]]
    };
    assert_eq!(read().map(f32::to_bits), input.map(f32::to_bits));
    handle.set_dynamics(0, false, 0.5);
    assert!(handle.process_block(4));
    assert_eq!(read(), [0.0, 0.0, 0.25, -0.5]);
    handle.set_limiter(true, -1.0, 2.0, 100.0);
    assert!(handle.process_block(4));
    handle.reset();
    assert_eq!(handle.drain_block(), 192);
    assert!(handle.block.lock().unwrap()[..192]
        .iter()
        .all(|&x| x == 0.0));
    assert_eq!(handle.drain_block(), 0);
    assert_eq!(handle.block_address(), address);
}

#[derive(uniffi::Object)]
pub struct RustDsdModulator {
    inner: Mutex<crate::dsd_modulator::PcmToDsdModulator>,
}

#[uniffi::export]
impl RustDsdModulator {
    #[uniffi::constructor]
    pub fn new(input_rate: u32, dsd_multiplier: u16, dop_mode: bool) -> Result<Self, PlayerError> {
        let target = match dsd_multiplier {
            64 => crate::dsd_modulator::DsdTargetRate::Dsd64,
            128 => crate::dsd_modulator::DsdTargetRate::Dsd128,
            256 => crate::dsd_modulator::DsdTargetRate::Dsd256,
            512 => crate::dsd_modulator::DsdTargetRate::Dsd512,
            other => {
                return Err(PlayerError::Decode {
                    msg: format!("unsupported DSD multiplier: {other}"),
                });
            }
        };
        let output_format = if dop_mode {
            crate::dsd_modulator::DsdOutputFormat::Dop24In32
        } else {
            crate::dsd_modulator::DsdOutputFormat::RawUac2I32
        };
        let cfg = crate::dsd_modulator::DsdModulatorConfig::new(input_rate, target)
            .with_output_format(output_format);
        let modulator = crate::dsd_modulator::PcmToDsdModulator::new(cfg)
            .map_err(|e| PlayerError::Decode { msg: e.to_string() })?;
        Ok(Self {
            inner: Mutex::new(modulator),
        })
    }

    pub fn process_f32_to_i32_words(&self, pcm_f32_bytes: Vec<u8>) -> Vec<i32> {
        let mut samples = bytes_to_f32_le(&pcm_f32_bytes);
        if samples.len() % 2 != 0 {
            samples.pop();
        }
        if samples.is_empty() {
            return Vec::new();
        }
        let frames = samples.len() / 2;
        let mut modulator = self.inner.lock().unwrap();
        let cap = match modulator.config().output_format {
            crate::dsd_modulator::DsdOutputFormat::Dop24In32 => modulator.max_dop_words(frames),
            _ => modulator.max_raw_uac2_words(frames),
        };
        let mut out = vec![0i32; cap];
        match modulator.process_into(&samples, &mut out) {
            Ok(written) => {
                out.truncate(written);
                out
            }
            Err(_) => Vec::new(),
        }
    }

    pub fn reset(&self) {
        self.inner.lock().unwrap().reset();
    }
}

#[derive(uniffi::Object)]
pub struct RustTelemetryBus {
    inner: Mutex<crate::telemetry::TelemetryEngine>,
    epoch: std::time::Instant,
}

impl Default for RustTelemetryBus {
    fn default() -> Self {
        Self::new()
    }
}

#[uniffi::export]
impl RustTelemetryBus {
    #[uniffi::constructor]
    pub fn new() -> Self {
        let mut engine = crate::telemetry::TelemetryEngine::new();
        engine.set_active_readers(true);
        Self {
            inner: Mutex::new(engine),
            epoch: std::time::Instant::now(),
        }
    }

    pub fn push_f32_bytes(&self, pcm: Vec<u8>, sample_rate: u32, channels: u8) {
        let samples = bytes_to_f32_le(&pcm);
        self.inner.lock().unwrap().push_interleaved_f32(
            &samples,
            sample_rate,
            usize::from(channels),
        );
    }

    pub fn snapshot_json(&self, bin_count: u32) -> String {
        let now_ms = self.epoch.elapsed().as_millis().min(u64::MAX as u128) as u64;
        let snap = self
            .inner
            .lock()
            .unwrap()
            .compute_snapshot(bin_count as usize, now_ms, 0);
        serde_json::json!({
            "is_active": snap.is_active,
            "sample_rate_hz": snap.sample_rate_hz,
            "left_peak_db": snap.left_peak_db,
            "right_peak_db": snap.right_peak_db,
            "left_rms_db": snap.left_rms_db,
            "right_rms_db": snap.right_rms_db,
            "left_vu": snap.left_vu,
            "right_vu": snap.right_vu,
            "left_clipped": snap.left_clipped,
            "right_clipped": snap.right_clipped,
            "bins": snap.bins,
            "waveform": snap.waveform.as_slice(),
            "min_freq_hz": snap.min_freq_hz,
            "max_freq_hz": snap.max_freq_hz,
            "estimated_cutoff_hz": snap.estimated_cutoff_hz,
            "computed_at_ms": snap.computed_at_ms,
        })
        .to_string()
    }

    pub fn reset(&self) {
        let mut engine = self.inner.lock().unwrap();
        engine.reset();
        engine.set_active_readers(true);
    }
}

// ---------------------------------------------------------------------
// Unified JSON/pure-math helpers across planner, analysis, EQ, playlists,
// social recap, YouTube Music InnerTube resolver, and rhythm beatmaps.
// ---------------------------------------------------------------------

fn parse_camelot_key_value(val: &serde_json::Value) -> Option<crate::mix_planner::CamelotKey> {
    if let Some(s) = val.as_str() {
        let trimmed = s.trim();
        if trimmed.len() < 2 {
            return None;
        }
        let (num_part, mode_part) = trimmed.split_at(trimmed.len() - 1);
        let number = num_part.parse::<u8>().ok()?;
        let is_major = match mode_part.to_ascii_uppercase().as_str() {
            "B" => true,
            "A" => false,
            _ => return None,
        };
        return crate::mix_planner::CamelotKey::new(number, is_major);
    }
    let obj = val.as_object()?;
    let number = obj.get("number")?.as_u64()? as u8;
    let is_major = obj.get("is_major")?.as_bool()?;
    crate::mix_planner::CamelotKey::new(number, is_major)
}

fn parse_mix_style_name(raw: &str) -> Option<crate::mix_planner::MixStyle> {
    use crate::mix_planner::MixStyle;
    let normalized = raw.trim().to_ascii_lowercase().replace(['-', '_', ' '], "");
    match normalized.as_str() {
        "smoothblend" => Some(MixStyle::SmoothBlend),
        "clubbassswap" => Some(MixStyle::ClubBassSwap),
        "echodrop" => Some(MixStyle::EchoDrop),
        "filterride" => Some(MixStyle::FilterRide),
        "cleanhandoff" => Some(MixStyle::CleanHandoff),
        "tailglide" => Some(MixStyle::TailGlide),
        "harmonicblend" => Some(MixStyle::HarmonicBlend),
        "energylift" => Some(MixStyle::EnergyLift),
        "vocalpocket" => Some(MixStyle::VocalPocket),
        "custom" => Some(MixStyle::Custom),
        _ => None,
    }
}

fn mix_style_name(style: crate::mix_planner::MixStyle) -> &'static str {
    use crate::mix_planner::MixStyle;
    match style {
        MixStyle::SmoothBlend => "SmoothBlend",
        MixStyle::ClubBassSwap => "ClubBassSwap",
        MixStyle::EchoDrop => "EchoDrop",
        MixStyle::FilterRide => "FilterRide",
        MixStyle::CleanHandoff => "CleanHandoff",
        MixStyle::TailGlide => "TailGlide",
        MixStyle::HarmonicBlend => "HarmonicBlend",
        MixStyle::EnergyLift => "EnergyLift",
        MixStyle::VocalPocket => "VocalPocket",
        MixStyle::Custom => "Custom",
    }
}

fn tempo_mode_name(mode: crate::mix_planner::TempoMode) -> &'static str {
    use crate::mix_planner::TempoMode;
    match mode {
        TempoMode::BlendBoth => "BlendBoth",
        TempoMode::LockSong1 => "LockSong1",
        TempoMode::LockSong2 => "LockSong2",
        TempoMode::Original => "Original",
    }
}

fn parse_track_mix_features(
    json: &str,
) -> Result<crate::mix_planner::TrackMixFeatures, PlayerError> {
    let val: serde_json::Value =
        serde_json::from_str(json).map_err(|e| PlayerError::Decode { msg: e.to_string() })?;
    let mut f = crate::mix_planner::TrackMixFeatures::default();
    if let Some(obj) = val.as_object() {
        let get_u64 = |k: &str, d: u64| obj.get(k).and_then(|v| v.as_u64()).unwrap_or(d);
        let get_f32 = |k: &str, d: f32| {
            obj.get(k)
                .and_then(|v| v.as_f64())
                .map(|x| x as f32)
                .unwrap_or(d)
        };
        let get_bool = |k: &str, d: bool| obj.get(k).and_then(|v| v.as_bool()).unwrap_or(d);

        f.duration_ms = get_u64("duration_ms", f.duration_ms);
        f.bpm = get_f32("bpm", f.bpm);
        f.bpm_confidence = get_f32("bpm_confidence", f.bpm_confidence);
        if let Some(k) = obj.get("key") {
            f.key = parse_camelot_key_value(k);
        }
        f.key_confidence = get_f32("key_confidence", f.key_confidence);
        f.rms_db = get_f32("rms_db", f.rms_db);
        f.first_beat_offset_ms = get_u64("first_beat_offset_ms", f.first_beat_offset_ms);
        f.trim_start_ms = get_u64("trim_start_ms", f.trim_start_ms);
        f.trim_end_ms = get_u64("trim_end_ms", f.trim_end_ms);
        f.intro_silence_verified = get_bool("intro_silence_verified", f.intro_silence_verified);
        f.intro_immediate = get_bool("intro_immediate", f.intro_immediate);
        f.intro_attack_sharpness = get_f32("intro_attack_sharpness", f.intro_attack_sharpness);
        f.intro_bass_ratio = get_f32("intro_bass_ratio", f.intro_bass_ratio);
        f.outro_bass_ratio = get_f32("outro_bass_ratio", f.outro_bass_ratio);
        f.intro_vocal_density = get_f32("intro_vocal_density", f.intro_vocal_density);
        f.outro_vocal_density = get_f32("outro_vocal_density", f.outro_vocal_density);
        f.intro_rhythm_density = get_f32("intro_rhythm_density", f.intro_rhythm_density);
        f.outro_rhythm_density = get_f32("outro_rhythm_density", f.outro_rhythm_density);
        f.intro_brightness = get_f32("intro_brightness", f.intro_brightness);
        f.outro_brightness = get_f32("outro_brightness", f.outro_brightness);
        f.outro_fade_slope = get_f32("outro_fade_slope", f.outro_fade_slope);
        f.intro_rms_db = get_f32("intro_rms_db", f.intro_rms_db);
        f.outro_rms_db = get_f32("outro_rms_db", f.outro_rms_db);
        f.intro_sustained = get_bool("intro_sustained", f.intro_sustained);
    }
    Ok(f)
}

#[uniffi::export]
pub fn rust_choose_mix_style_json(
    profile_a_json: String,
    profile_b_json: String,
    history_json: String,
) -> Result<String, PlayerError> {
    let song1 = parse_track_mix_features(&profile_a_json)?;
    let song2 = parse_track_mix_features(&profile_b_json)?;
    let recent_styles: Vec<crate::mix_planner::MixStyle> = if history_json.trim().is_empty() {
        Vec::new()
    } else {
        let arr: Vec<String> = serde_json::from_str(&history_json)
            .map_err(|e| PlayerError::Decode { msg: e.to_string() })?;
        arr.iter().filter_map(|s| parse_mix_style_name(s)).collect()
    };
    let scored = crate::mix_planner::score_styles(&song1, &song2, &recent_styles, false);
    let opts = crate::mix_planner::PlanOptions {
        recent_styles: &recent_styles,
        ..Default::default()
    };
    let plan = crate::mix_planner::plan_transition(&song1, &song2, &opts);
    let scores_json: Vec<serde_json::Value> = scored
        .into_iter()
        .map(|(style, score)| {
            serde_json::json!({
                "style": mix_style_name(style),
                "score": score,
            })
        })
        .collect();
    Ok(serde_json::json!({
        "style": mix_style_name(plan.style),
        "tempo_mode": tempo_mode_name(plan.tempo_mode),
        "mix_start_ms": plan.mix_start_ms,
        "mix_end_ms": plan.mix_end_ms,
        "song2_entry_offset_ms": plan.song2_entry_offset_ms,
        "song1_bpm": plan.song1_bpm,
        "song2_bpm": plan.song2_bpm,
        "match_half_time": plan.match_half_time,
        "gradual_intro": plan.gradual_intro,
        "protected_intro": plan.protected_intro,
        "intro_entry_gain": plan.intro_entry_gain,
        "intro_ramp_ms": plan.intro_ramp_ms,
        "loudness_match_gain": plan.loudness_match_gain,
        "key_compatibility": plan.key_compatibility,
        "bpm_ratio_diff": plan.bpm_ratio_diff,
        "scores": scores_json,
    })
    .to_string())
}

// Offline analysis. PCM and dense matrices use little-endian floats to avoid
// boxing millions of values on Android. A handle belongs to one analysis job.
use crate::analysis::{MixEstimate, SampledReport, TrackSpectrum};

#[derive(uniffi::Object)]
pub struct MixPcmScan {
    inner: Mutex<crate::analysis::MixScan>,
}

#[uniffi::export]
impl MixPcmScan {
    #[uniffi::constructor]
    pub fn new(start_ms: i64) -> Self {
        Self {
            inner: Mutex::new(crate::analysis::MixScan::new(start_ms)),
        }
    }

    /// False stops the decoder. Only a full window or a clean EOF may finish.
    pub fn push(&self, pcm: Vec<u8>, frames: i32, rate: i32, channels: i32) -> bool {
        self.inner
            .lock()
            .unwrap()
            .push(&pcm, frames, rate, channels)
    }

    pub fn finish(&self, clean_end: bool) -> Option<MixEstimate> {
        self.inner.lock().unwrap().finish(clean_end)
    }
}

#[derive(uniffi::Object)]
pub struct SpectrumScan {
    inner: Mutex<Option<crate::analysis::SpectrumScan>>,
}

#[uniffi::export]
impl SpectrumScan {
    #[uniffi::constructor]
    pub fn new(columns: i32, bins: i32, detailed: bool) -> Self {
        Self {
            inner: Mutex::new(crate::analysis::SpectrumScan::new(columns, bins, detailed)),
        }
    }

    /// Push one seek window, including a zero frame count for a missing slice.
    pub fn push(&self, pcm: Vec<u8>, frames: i32, rate: i32, channels: i32) -> bool {
        self.inner
            .lock()
            .unwrap()
            .as_mut()
            .is_some_and(|scan| scan.push(&pcm, frames, rate, channels))
    }

    pub fn finish_spectrum(&self) -> Option<TrackSpectrum> {
        self.inner.lock().unwrap().take()?.finish_spectrum()
    }

    /// Run a bounded batch of detail columns between coroutine cancellation checks.
    pub fn step(&self, duration_ms: i64) -> bool {
        self.inner
            .lock()
            .unwrap()
            .as_mut()
            .is_some_and(|scan| scan.step(duration_ms))
    }

    pub fn finish_report(
        &self,
        duration_ms: i64,
        tag_gain_db: Option<f32>,
    ) -> Option<SampledReport> {
        self.inner
            .lock()
            .unwrap()
            .take()?
            .finish_report(duration_ms, tag_gain_db)
    }
}

#[uniffi::export]
pub fn rust_solve_geq_to_peq(gains_db: Vec<f32>) -> Result<PeqPreset, PlayerError> {
    if gains_db.len() != 10 {
        return Err(PlayerError::InvalidPreset {
            msg: format!("expected 10 GEQ gains, got {}", gains_db.len()),
        });
    }
    let mut arr = [0.0f32; 10];
    arr.copy_from_slice(&gains_db);
    let solved = crate::eq_solver::geq_to_peq(&arr);
    let bands = solved
        .bands
        .into_iter()
        .map(|b| PeqBand {
            enabled: true,
            kind: match b.kind {
                crate::eq_solver::SolverFilterKind::Peaking => FilterKind::Peaking,
                crate::eq_solver::SolverFilterKind::LowShelf => FilterKind::LowShelf,
                crate::eq_solver::SolverFilterKind::HighShelf => FilterKind::HighShelf,
            },
            freq_hz: b.freq_hz,
            gain_db: b.gain_db,
            q: b.q,
        })
        .collect();
    Ok(PeqPreset {
        name: "Graphic EQ".to_string(),
        preamp_db: solved.preamp_db,
        bands,
    })
}

#[uniffi::export]
pub fn rust_parse_playlist_text(format_hint: String, text: String) -> Result<String, PlayerError> {
    let fmt = format_hint.trim().to_ascii_lowercase();
    match fmt.as_str() {
        "m3u" | "m3u8" => {
            let entries = crate::playlists::parse_m3u(&text);
            serde_json::to_string(&entries).map_err(|e| PlayerError::Decode { msg: e.to_string() })
        }
        "pls" => {
            let entries = crate::playlists::parse_pls(&text);
            serde_json::to_string(&entries).map_err(|e| PlayerError::Decode { msg: e.to_string() })
        }
        "xspf" => {
            let entries = crate::playlists::parse_xspf(&text);
            serde_json::to_string(&entries).map_err(|e| PlayerError::Decode { msg: e.to_string() })
        }
        "jspf" => {
            let entries =
                crate::playlists::parse_jspf(&text).map_err(|msg| PlayerError::Decode { msg })?;
            serde_json::to_string(&entries).map_err(|e| PlayerError::Decode { msg: e.to_string() })
        }
        "cue" => {
            let tracks = crate::playlists::parse_cue(&text);
            serde_json::to_string(&tracks).map_err(|e| PlayerError::Decode { msg: e.to_string() })
        }
        other => Err(PlayerError::Decode {
            msg: format!("unsupported playlist format: {other}"),
        }),
    }
}

#[uniffi::export]
pub fn rust_export_recap_code(payload_json: String) -> Result<String, PlayerError> {
    let payload: crate::social_recap::RecapCodePayload = serde_json::from_str(&payload_json)
        .map_err(|e| PlayerError::Decode { msg: e.to_string() })?;
    crate::social_recap::encode_recap_code(&payload)
        .map_err(|e| PlayerError::Decode { msg: e.to_string() })
}

#[uniffi::export]
pub fn rust_decode_recap_code(code: String) -> Result<String, PlayerError> {
    let payload = crate::social_recap::decode_recap_code(&code)
        .map_err(|e| PlayerError::Decode { msg: e.to_string() })?;
    serde_json::to_string(&payload).map_err(|e| PlayerError::Decode { msg: e.to_string() })
}

#[uniffi::export]
pub fn rust_yt_build_player_request(
    video_id: String,
    client: String,
    visitor_data: Option<String>,
) -> Result<String, PlayerError> {
    let parsed_client = crate::yt_resolver::InnerTubeClient::from_str_lossy(&client);
    let spec = crate::yt_resolver::build_player_request(
        &video_id,
        parsed_client,
        visitor_data.as_deref(),
        None,
        None,
    )
    .map_err(|e| PlayerError::Network { msg: e.to_string() })?;
    serde_json::to_string(&spec).map_err(|e| PlayerError::Network { msg: e.to_string() })
}

#[uniffi::export]
pub fn rust_yt_build_visitor_request() -> Result<String, PlayerError> {
    serde_json::to_string(&crate::yt_resolver::build_visitor_request())
        .map_err(|e| PlayerError::Network { msg: e.to_string() })
}

#[uniffi::export]
pub fn rust_yt_parse_visitor(response_json: String) -> Option<String> {
    crate::yt_resolver::parse_visitor(&response_json)
}

/// A guest player response stays on the phone. Only the selected bytes reach the speaker.
#[uniffi::export]
pub fn rust_yt_cast_stream(
    response_json: String,
    video_id: String,
    allow_webm: bool,
    required_itag: u32,
    max_bitrate_bps: u32,
    now_epoch_s: u64,
) -> Option<String> {
    let stream = crate::yt_resolver::cast_stream(
        &response_json,
        &video_id,
        allow_webm,
        required_itag,
        max_bitrate_bps,
        now_epoch_s,
    )?;
    serde_json::to_string(&stream).ok()
}

#[uniffi::export]
pub fn rust_yt_parse_player_streams(
    response_json: String,
    prefer_opus: bool,
    max_bitrate_bps: u32,
) -> Result<String, PlayerError> {
    let parsed = crate::yt_resolver::parse_player_response(&response_json)
        .map_err(|e| PlayerError::Extractor { msg: e.to_string() })?;
    let policy = crate::yt_resolver::StreamSelectionPolicy {
        prefer_opus,
        max_bitrate_bps,
        now_epoch_s: None,
    };
    let best = crate::yt_resolver::select_best_audio_stream(&parsed.streams, &policy).ok();
    Ok(serde_json::json!({
        "video_id": parsed.video_id,
        "title": parsed.title,
        "author": parsed.author,
        "duration_ms": parsed.duration_ms,
        "has_cipher_only_streams": parsed.has_cipher_only_streams,
        "selected_stream": best,
        "streams": parsed.streams,
    })
    .to_string())
}

#[uniffi::export]
pub fn rust_parse_osu_beatmap_json(raw_osu: String) -> Result<String, PlayerError> {
    let beatmap = crate::rhythm_engine::parse_osu_beatmap(&raw_osu);
    serde_json::to_string(&beatmap).map_err(|e| PlayerError::Decode { msg: e.to_string() })
}

/// Control-only messages. There is deliberately no media, path, volume or stream command.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum RemoteSignal {
    Pause,
    Resume,
    Playing,
    Paused,
    Idle,
}

/// A single authenticated connection's message policy, never a playback dispatcher.
#[derive(uniffi::Object)]
pub struct RemotePolicy {
    session: Mutex<Option<crate::stream::control::Session>>,
}

#[uniffi::export]
impl RemotePolicy {
    #[uniffi::constructor]
    pub fn new(controller: bool, local_nonce: Vec<u8>, peer_nonce: Vec<u8>, now_ms: u64) -> Self {
        Self {
            session: Mutex::new(crate::stream::control::Session::new(
                controller,
                &local_nonce,
                &peer_nonce,
                now_ms,
            )),
        }
    }

    pub fn encode(&self, signal: RemoteSignal, now_ms: u64) -> Option<Vec<u8>> {
        self.apply(|session| session.encode(signal, now_ms))
    }

    pub fn accept(&self, frame: Vec<u8>, now_ms: u64) -> Option<RemoteSignal> {
        self.apply(|session| session.accept(&frame, now_ms))
    }

    pub fn revoke(&self) {
        if let Ok(mut session) = self.session.lock() {
            *session = None;
        }
    }
}

impl RemotePolicy {
    // A malformed, expired or out-of-order message permanently ends this policy.
    fn apply<T>(
        &self,
        f: impl FnOnce(&mut crate::stream::control::Session) -> Option<T>,
    ) -> Option<T> {
        let mut guard = self.session.lock().ok()?;
        let result = f(guard.as_mut()?);
        if result.is_none() {
            *guard = None;
        }
        result
    }
}

/// A single silent route trial. No media source, volume control or fidelity state.
#[derive(uniffi::Object)]
pub struct DualDazzProbe {
    pub(crate) trial: Mutex<Option<crate::output::dual_probe::Trial>>,
}

#[derive(uniffi::Enum, PartialEq, Debug, Clone, Copy)]
pub enum DualDazzResult {
    Checking,
    Unavailable,
    Unstable,
    SilentProgress,
}

#[uniffi::export]
impl DualDazzProbe {
    #[uniffi::constructor]
    pub fn new(wired_id: i32, bluetooth_id: i32) -> Self {
        Self {
            trial: Mutex::new(crate::output::dual_probe::Trial::open(
                wired_id,
                bluetooth_id,
            )),
        }
    }

    /// Called on a worker. Drop both streams immediately on any terminal result.
    pub fn sample(&self) -> DualDazzResult {
        let Ok(mut trial) = self.trial.lock() else {
            return DualDazzResult::Unavailable;
        };
        let Some(pair) = trial.as_mut() else {
            return DualDazzResult::Unavailable;
        };
        let result = pair.sample();
        if result != DualDazzResult::Checking {
            *trial = None;
        }
        result
    }
}

/// A one-use preview of a personal song. Handles belong to the caller's
/// private snapshot. Never send track IDs, paths or names through this API.
#[derive(uniffi::Object)]
pub struct PersonalSongPreview {
    pending: Mutex<Option<crate::dazz_draw::Preview>>,
}

#[uniffi::export]
pub fn reveal_personal_song(
    eligible: Vec<u32>,
    position: u32,
) -> Option<std::sync::Arc<PersonalSongPreview>> {
    let preview = crate::dazz_draw::reveal_local_song(eligible, position)?;
    Some(std::sync::Arc::new(PersonalSongPreview {
        pending: Mutex::new(Some(preview)),
    }))
}

/// One source flag per eligible item. The index plus one is its opaque handle.
#[uniffi::export]
pub fn reveal_draw_song(
    origins: Vec<u8>,
    online_first: bool,
    slot: u32,
    random: u32,
) -> Option<std::sync::Arc<PersonalSongPreview>> {
    let preview = crate::dazz_draw::reveal_mix(&origins, online_first, slot, random)?;
    Some(std::sync::Arc::new(PersonalSongPreview {
        pending: Mutex::new(Some(preview)),
    }))
}

#[uniffi::export]
impl PersonalSongPreview {
    pub fn handle(&self) -> Option<u32> {
        let pending = self.pending.lock().ok()?;
        u32::try_from(pending.as_ref()?.reference().id.get()).ok()
    }

    /// The caller must first resolve the preview against its live allowlist.
    /// A stale, mismatched or revoked handle consumes the preview as well.
    pub fn accept(&self, live_handle: u32) -> Option<u32> {
        let preview = self.pending.lock().ok()?.take()?;
        crate::dazz_draw::accept_song(preview, live_handle, false)
    }

    pub fn accept_online(&self, live_handle: u32) -> Option<u32> {
        let preview = self.pending.lock().ok()?.take()?;
        crate::dazz_draw::accept_song(preview, live_handle, true)
    }

    pub fn cancel(&self) {
        if let Some(preview) = self.pending.lock().ok().and_then(|mut p| p.take()) {
            preview.cancel();
        }
    }
}

/// Profile journals and local library facts contain no paths or account data.
#[uniffi::export]
pub fn sync_merge(local: String, incoming: String) -> Option<String> {
    crate::sync::merge(&local, &incoming)
}

/// History-only backup. Never export pins, device keys, or unrelated edits.
#[uniffi::export]
pub fn sync_history(profile: String) -> Option<String> {
    crate::sync::history(&profile)
}

/// Undo an import without losing plays recorded locally since then.
#[uniffi::export]
pub fn sync_undo(previous: String, current: String, writer: String) -> Option<String> {
    crate::sync::undo(&previous, &current, &writer)
}

/// The journal with this phone's latest edits, and its playlist links.
#[derive(Debug, Clone, uniffi::Record)]
pub struct SyncUpdate {
    pub profile: String,
    pub links: std::collections::HashMap<String, String>,
}

impl SyncUpdate {
    fn pack((profile, links): (String, crate::sync::update::Links)) -> Self {
        Self {
            profile,
            links: links.into_iter().collect(),
        }
    }
}

/// Add what changed here since `base`, the facts saved after the last sync.
#[uniffi::export]
pub fn sync_update(
    profile: String,
    device: String,
    base: Option<String>,
    facts: String,
    links: std::collections::HashMap<String, String>,
) -> Option<SyncUpdate> {
    let links = links.into_iter().collect();
    crate::sync::update::update(&profile, &device, base.as_deref(), &facts, links)
        .map(SyncUpdate::pack)
}

/// Join identical playlists that two phones restored from one backup.
#[uniffi::export]
pub fn sync_collapse(
    profile: String,
    device: String,
    links: std::collections::HashMap<String, String>,
) -> Option<SyncUpdate> {
    let links = links.into_iter().collect();
    crate::sync::update::collapse(&profile, &device, links).map(SyncUpdate::pack)
}

#[uniffi::export]
pub fn sync_view(profile: String, library: String) -> Option<String> {
    crate::sync::view(&profile, &library)
}

/// Wrap the returned bytes immediately with the platform keystore.
#[uniffi::export]
pub fn sync_identity() -> Option<Vec<u8>> {
    crate::sync::transport::identity()
}

#[derive(uniffi::Object)]
pub struct ProfileLink {
    endpoint: crate::sync::transport::Endpoint,
}

#[uniffi::export]
pub fn sync_listen(
    identity: Vec<u8>,
    local: String,
    peer: Option<Vec<u8>>,
) -> Option<std::sync::Arc<ProfileLink>> {
    let endpoint = crate::sync::transport::listen(identity, &local, peer)?;
    Some(std::sync::Arc::new(ProfileLink { endpoint }))
}

#[uniffi::export]
pub fn sync_connect(
    identity: Vec<u8>,
    local: String,
    address: String,
    port: u16,
    peer: Option<Vec<u8>>,
    invitation: Option<String>,
) -> Option<std::sync::Arc<ProfileLink>> {
    let endpoint =
        crate::sync::transport::connect(identity, &local, &address, port, peer, invitation)?;
    Some(std::sync::Arc::new(ProfileLink { endpoint }))
}

#[uniffi::export]
impl ProfileLink {
    pub fn port(&self) -> u16 {
        self.endpoint.port()
    }

    pub fn invitation(&self) -> Option<String> {
        self.endpoint.invitation()
    }

    pub fn authenticate(&self) -> Option<String> {
        self.endpoint.authenticate()
    }

    pub fn confirm(&self) -> Option<Vec<u8>> {
        self.endpoint.confirm()
    }

    /// Exchange validated journals. The caller merges the returned peer journal for review.
    pub fn exchange(&self, profile: String) -> Option<String> {
        self.endpoint.exchange(&profile)
    }

    pub fn cancel(&self) {
        self.endpoint.cancel();
    }
}

#[uniffi::export]
pub fn sync_portable_setting(key: String, value: String) -> bool {
    crate::sync::portable(&key, &value)
}

#[cfg(test)]
mod personal_draw_tests {
    use super::reveal_personal_song;

    #[test]
    fn one_use_local_draw_rejects_ambiguous_or_stale_handles() {
        assert!(reveal_personal_song(vec![], 0).is_none());
        assert!(reveal_personal_song(vec![0, 1], 1).is_none());
        assert!(reveal_personal_song(vec![4, 4], 0).is_none());
        assert!(reveal_personal_song(vec![4, 9], 2).is_none());
        let reveal = || reveal_personal_song(vec![4, 9], 1).unwrap();
        let cancelled = reveal();
        cancelled.cancel();
        assert_eq!(cancelled.handle(), None);
        assert_eq!(cancelled.accept(9), None);
        for wrong in [0, 4] {
            let changed = reveal();
            assert_eq!(changed.accept(wrong), None);
            assert_eq!(changed.accept(9), None);
        }
        let preview = reveal();
        assert_eq!(preview.handle(), Some(9));
        assert_eq!(preview.accept(9), Some(9));
        assert_eq!(preview.accept(9), None);
    }
}
