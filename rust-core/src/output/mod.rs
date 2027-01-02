//! Native audio output sinks and lock-free SPSC ring buffer.
//!
//! Backends return factual [`GrantedOutputFacts`] read back from the platform
//! stream; only `fidelity.rs` may translate facts into `OutputStatus`.

pub mod aaudio;
pub(crate) mod dual_probe;
pub mod ring;
pub mod usb_sink;

use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;

use crate::api::PlayerError;

pub use aaudio::AaudioSink;
pub use ring::AudioRing;
pub use usb_sink::DirectUsbAudioSink;

/// Identifies which output backend actually opened the stream.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OutputBackendKind {
    Aaudio,
    DirectUsb,
    Mock,
}

/// Requested parameters when opening a native audio output sink.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AudioOutputConfig {
    pub sample_rate: u32,
    pub channels: u8,
    /// Optional Android `AudioDeviceInfo` id (`None` or `<= 0` picks system default).
    pub device_id: Option<i32>,
    /// True on low-power DAPs (e.g. Surfans F20 Pro+): selects power-saving mode
    /// and a larger stream buffer (~190 ms) to prevent microhiccups and save battery.
    pub weak_device: bool,
    /// Request `AAUDIO_SHARING_MODE_EXCLUSIVE` when supported by the device.
    pub prefer_exclusive: bool,
    /// Request 16-bit integer PCM instead of 32-bit float PCM.
    pub prefer_pcm_i16: bool,
    /// Optional override for the producer-to-callback ring buffer duration in ms.
    pub ring_buffer_ms: Option<u32>,
}

impl AudioOutputConfig {
    /// Creates a balanced default output config for normal devices.
    pub fn new(sample_rate: u32, channels: u8) -> Self {
        Self {
            sample_rate,
            channels,
            device_id: None,
            weak_device: false,
            prefer_exclusive: false,
            prefer_pcm_i16: false,
            ring_buffer_ms: None,
        }
    }

    /// Target hardware stream buffer duration in milliseconds.
    pub fn target_buffer_ms(&self) -> u32 {
        if self.weak_device {
            190
        } else {
            100
        }
    }

    /// Desired lock-free ring buffer capacity in frames.
    pub fn ring_capacity_frames(&self) -> usize {
        let default_ms = if self.weak_device { 500 } else { 300 };
        let ms = self.ring_buffer_ms.unwrap_or(default_ms).clamp(40, 4_000);
        let rate = u64::from(self.sample_rate.max(8_000));
        ((rate * u64::from(ms)) / 1_000).max(256) as usize
    }
}

/// Factual properties queried from an opened output stream.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct GrantedOutputFacts {
    pub sample_rate: u32,
    pub channels: u8,
    pub bit_depth: u16,
    pub is_float: bool,
    pub is_exclusive: bool,
    /// Raw backend sharing mode (`0` = exclusive, `1` = shared, `-1` = mock/unknown).
    pub sharing_mode: i32,
    /// Android device id or Direct USB file descriptor (`-1` if unknown).
    pub device_id: i32,
    pub frames_per_burst: u32,
    pub buffer_size_frames: u32,
    pub backend: OutputBackendKind,
}

/// Uniform interface over native Android audio output and host test mocks.
pub trait AudioOutputSink: Send {
    fn start(&mut self) -> Result<(), PlayerError>;
    fn pause(&mut self) -> Result<(), PlayerError>;
    fn resume(&mut self) -> Result<(), PlayerError>;
    fn flush(&mut self) -> Result<(), PlayerError>;
    fn stop(&mut self) -> Result<(), PlayerError>;
    fn ring(&self) -> Arc<AudioRing>;
    fn granted_facts(&self) -> GrantedOutputFacts;
    fn underrun_count(&self) -> u32;
    fn frames_played(&self) -> u64;
    fn is_disconnected(&self) -> bool;
}

/// Host-testable [`AudioOutputSink`] backed by a real [`AudioRing`].
pub struct MockAudioSink {
    ring: Arc<AudioRing>,
    granted: GrantedOutputFacts,
    started: bool,
    paused: bool,
    frames_played: AtomicU64,
    disconnected: AtomicBool,
}

impl MockAudioSink {
    pub fn new(config: AudioOutputConfig) -> Self {
        let rate = config.sample_rate.max(8_000);
        let channels = config.channels.max(1);
        let burst = if config.weak_device { 1_024 } else { 256 };
        let target_frames =
            ((u64::from(rate) * u64::from(config.target_buffer_ms())) / 1_000) as u32;
        let ring = Arc::new(AudioRing::new(
            config.ring_capacity_frames(),
            usize::from(channels),
        ));
        Self {
            ring,
            granted: GrantedOutputFacts {
                sample_rate: rate,
                channels,
                bit_depth: if config.prefer_pcm_i16 { 16 } else { 32 },
                is_float: !config.prefer_pcm_i16,
                is_exclusive: config.prefer_exclusive,
                sharing_mode: if config.prefer_exclusive { 0 } else { 1 },
                device_id: config.device_id.unwrap_or(-1),
                frames_per_burst: burst,
                buffer_size_frames: target_frames.max(burst * 2),
                backend: OutputBackendKind::Mock,
            },
            started: false,
            paused: false,
            frames_played: AtomicU64::new(0),
            disconnected: AtomicBool::new(false),
        }
    }

    /// Simulates an audio device unplug event.
    pub fn set_disconnected(&self, disconnected: bool) {
        self.disconnected.store(disconnected, Ordering::Release);
    }

    #[cfg(test)]
    pub(crate) fn reset_render_clock(&self) {
        self.frames_played.store(0, Ordering::Relaxed);
    }

    /// Simulates the audio hardware callback draining `num_frames` from the ring.
    pub fn render_frames(&self, num_frames: usize) -> Vec<f32> {
        let ch = usize::from(self.granted.channels);
        let mut out = vec![0.0f32; num_frames.saturating_mul(ch)];
        if !self.started || self.paused || num_frames == 0 {
            return out;
        }
        self.ring.pop(&mut out);
        self.frames_played
            .fetch_add(num_frames as u64, Ordering::Relaxed);
        out
    }

    pub fn is_started(&self) -> bool {
        self.started
    }
}

impl AudioOutputSink for MockAudioSink {
    fn start(&mut self) -> Result<(), PlayerError> {
        self.started = true;
        self.paused = false;
        self.ring.set_paused(false);
        Ok(())
    }

    fn pause(&mut self) -> Result<(), PlayerError> {
        self.paused = true;
        self.ring.set_paused(true);
        Ok(())
    }

    fn resume(&mut self) -> Result<(), PlayerError> {
        self.started = true;
        self.paused = false;
        self.ring.set_paused(false);
        Ok(())
    }

    fn flush(&mut self) -> Result<(), PlayerError> {
        self.ring.clear();
        Ok(())
    }

    fn stop(&mut self) -> Result<(), PlayerError> {
        self.started = false;
        self.paused = true;
        self.ring.set_paused(true);
        Ok(())
    }

    fn ring(&self) -> Arc<AudioRing> {
        Arc::clone(&self.ring)
    }

    fn granted_facts(&self) -> GrantedOutputFacts {
        self.granted
    }

    fn underrun_count(&self) -> u32 {
        self.ring.underruns().min(u32::MAX as u64) as u32
    }

    fn frames_played(&self) -> u64 {
        self.frames_played.load(Ordering::Relaxed)
    }

    fn is_disconnected(&self) -> bool {
        self.disconnected.load(Ordering::Acquire)
    }
}

/// Opens the best available native audio output backend for the current platform.
pub fn open_best_output(
    config: AudioOutputConfig,
) -> Result<Box<dyn AudioOutputSink>, PlayerError> {
    let sink = AaudioSink::open(config)?;
    Ok(Box::new(sink))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn weak_device_selects_larger_buffer_than_normal() {
        let normal = AudioOutputConfig::new(48_000, 2);
        let mut weak = AudioOutputConfig::new(48_000, 2);
        weak.weak_device = true;

        assert!(normal.target_buffer_ms() >= 80 && normal.target_buffer_ms() <= 120);
        assert!(weak.target_buffer_ms() >= 180 && weak.target_buffer_ms() <= 200);
        assert!(weak.ring_capacity_frames() > normal.ring_capacity_frames());
    }

    #[test]
    fn mock_sink_lifecycle_tracks_frames_underruns_and_disconnect() {
        let mut cfg = AudioOutputConfig::new(48_000, 2);
        cfg.device_id = Some(42);
        let mut sink = MockAudioSink::new(cfg);

        let facts = sink.granted_facts();
        assert_eq!(facts.sample_rate, 48_000);
        assert_eq!(facts.channels, 2);
        assert_eq!(facts.bit_depth, 32);
        assert!(facts.is_float);
        assert_eq!(facts.device_id, 42);
        assert_eq!(facts.backend, OutputBackendKind::Mock);
        assert!(!sink.is_disconnected());

        let ring = sink.ring();
        assert_eq!(ring.push(&[0.5, -0.5, 0.25, -0.25]), 4);

        sink.start().unwrap();
        let rendered = sink.render_frames(2);
        assert_eq!(rendered, vec![0.5, -0.5, 0.25, -0.25]);
        assert_eq!(sink.frames_played(), 2);
        assert_eq!(sink.underrun_count(), 0);

        // Pausing must not count underruns.
        sink.pause().unwrap();
        let silenced = sink.render_frames(4);
        assert_eq!(silenced, vec![0.0; 8]);
        assert_eq!(sink.underrun_count(), 0);

        // Resuming on an empty ring records an underrun.
        sink.resume().unwrap();
        let empty = sink.render_frames(2);
        assert_eq!(empty, vec![0.0; 4]);
        assert_eq!(sink.underrun_count(), 1);

        // Flush clears queued audio.
        assert_eq!(ring.push(&[0.9, 0.9]), 2);
        assert_eq!(ring.queued_frames(), 1);
        sink.flush().unwrap();
        assert_eq!(ring.queued_frames(), 0);

        sink.set_disconnected(true);
        assert!(sink.is_disconnected());

        sink.stop().unwrap();
        assert!(!sink.is_started());
    }

    #[cfg(not(target_os = "android"))]
    #[test]
    fn open_best_output_reports_aaudio_unavailable_on_host() {
        let res = open_best_output(AudioOutputConfig::new(48_000, 2));
        assert!(res.is_err());
        match res {
            Err(PlayerError::Output { msg }) => {
                assert!(msg.contains("AAudio"), "unexpected error message: {msg}");
            }
            _ => panic!("expected PlayerError::Output"),
        }
    }
}
