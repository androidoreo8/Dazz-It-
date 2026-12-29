//! Direct USB cue output. Android owns the claimed connection and must keep its
//! file descriptor open until the sink has stopped both workers.

use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::Arc;
use std::thread::JoinHandle;

use super::{AudioOutputConfig, AudioOutputSink, AudioRing, GrantedOutputFacts};
use crate::api::{PlayerError, UsbDacInfo};
#[cfg(any(target_os = "linux", target_os = "android"))]
use crate::usb::usbfs::{self, UsbPcmStreamHandle};
use crate::usb::{descriptors, format, pacing, pcm};

fn usb_error(msg: impl Into<String>) -> PlayerError {
    PlayerError::UsbHardware { msg: msg.into() }
}

/// Convert normalized cue samples to the signed, left-aligned words consumed
/// by usb::pcm::pack. Positive full scale saturates one LSB below +1.
pub fn f32_to_msb_i32_block(src: &[f32], dst: &mut [i32], bit_depth: u8) {
    let bits = bit_depth.clamp(1, 32);
    let scale = 1_i64 << (bits - 1);
    let max = (scale - 1) as i32;
    for (&sample, word) in src.iter().zip(dst) {
        // The float-to-int cast saturates at i32::MAX and maps NaN to silence.
        let quantized = (sample.clamp(-1.0, 1.0) * scale as f32).round() as i32;
        *word = pcm::justify(quantized.min(max), bits);
    }
}

fn select_depth(info: &UsbDacInfo, rate: u32, channels: u8) -> Result<u8, PlayerError> {
    // usbfs verifies the clock separately. Reject formats that would fail the
    // stream's packet budget before making any changes to the DAC.
    if rate < 8_000 || channels == 0 {
        return Err(usb_error("invalid Direct USB cue rate or channel count"));
    }
    for bits in [24, 16, 32] {
        if let Some(alt) = format::select_pcm_alt(info, bits, channels) {
            // The selector may widen a source. Try exact depths in cue order.
            if alt.bit_resolution == bits
                && (bits / 8..=4).contains(&alt.subslot_bytes)
                && pacing::max_packet_bytes(rate, channels, alt.subslot_bytes)
                    <= u32::from(alt.max_packet_size)
            {
                return Ok(bits);
            }
        }
    }
    Err(usb_error(format!(
        "no compatible Direct USB cue PCM format for {rate} Hz, {channels} channels"
    )))
}

struct Bridge {
    ring: Arc<AudioRing>,
    stopping: AtomicBool,
    frames: AtomicU64,
    underruns: AtomicU32,
}

#[cfg(any(target_os = "linux", target_os = "android"))]
impl Bridge {
    fn run(&self, handle: &UsbPcmStreamHandle, bits: u8) {
        use std::time::Duration;

        let channels = self.ring.channels();
        let mut floats = vec![0.0; 1024 * channels];
        let mut words = vec![0; floats.len()];
        let mut pending = 0..0;
        let mut generation = self.ring.flush_gen();
        let mut last_underruns = None;
        while !self.stopping.load(Ordering::Acquire) && !handle.finished() {
            // The USB worker keeps sending silence while paused.
            // Only count its actual starvation during active playback.
            if self.ring.is_paused() {
                last_underruns = None;
                std::thread::park_timeout(Duration::from_millis(25));
                continue;
            }
            if self.ring.is_eof() {
                last_underruns = None;
            } else {
                let current = handle.underruns();
                if let Some(previous) = last_underruns.replace(current) {
                    self.underruns
                        .fetch_add(current.saturating_sub(previous), Ordering::Relaxed);
                }
            }

            // usbfs queues 48 ms of transfers on startup. Keep a short cushion
            // instead of filling its entire second of PCM ahead of a pause/seek.
            if handle.buffered_ms() >= 50 {
                std::thread::sleep(Duration::from_millis(2));
                continue;
            }
            let now = self.ring.flush_gen();
            if now != generation {
                pending = 0..0;
                generation = now;
            }
            if pending.is_empty() {
                let available = self.ring.queued_samples().min(floats.len());
                let n = self.ring.pop(&mut floats[..available]);
                f32_to_msb_i32_block(&floats[..n], &mut words[..n], bits);
                pending = 0..n;
            }
            // Let usbfs drain the final transfers before the producer releases the DAC.
            if pending.is_empty()
                && self.ring.is_eof()
                && self.ring.queued_samples() == 0
                && self.ring.flush_gen() == generation
            {
                handle.mark_eof();
                while !handle.finished() && !self.stopping.load(Ordering::Acquire) {
                    std::thread::park_timeout(Duration::from_millis(5));
                }
                break;
            }
            if pending.is_empty() || self.ring.is_paused() || self.ring.flush_gen() != generation {
                std::thread::sleep(Duration::from_millis(2));
                continue;
            }
            // push_pcm_i32 returns samples, and may accept only a prefix.
            let written = handle.push_pcm_i32(&words[pending.clone()]);
            pending.start += written;
            self.frames
                .fetch_add((written / channels) as u64, Ordering::Relaxed);
            if written == 0 {
                std::thread::sleep(Duration::from_millis(2));
            }
        }
    }
}

pub struct DirectUsbAudioSink {
    granted: GrantedOutputFacts,
    state: Arc<Bridge>,
    bridge: Option<JoinHandle<()>>,
    #[cfg(any(target_os = "linux", target_os = "android"))]
    handle: Option<Arc<UsbPcmStreamHandle>>,
}

impl DirectUsbAudioSink {
    pub fn open(
        fd: i32,
        raw_descriptors: &[u8],
        config: AudioOutputConfig,
    ) -> Result<Self, PlayerError> {
        if fd < 0 {
            return Err(usb_error("invalid Direct USB cue file descriptor (fd)"));
        }
        if raw_descriptors.is_empty() {
            return Err(usb_error("missing Direct USB cue descriptors"));
        }
        let info = descriptors::parse(raw_descriptors)?;
        let rate = config.sample_rate;
        let channels = config.channels;
        let bits = select_depth(&info, rate, channels)?;

        #[cfg(not(any(target_os = "linux", target_os = "android")))]
        {
            let _ = bits;
            Err(usb_error("Direct USB cue requires Linux or Android"))
        }
        #[cfg(any(target_os = "linux", target_os = "android"))]
        {
            let ring = Arc::new(AudioRing::new(
                config.ring_capacity_frames(),
                channels.into(),
            ));
            ring.set_paused(true);
            let handle = Arc::new(usbfs::start_pcm_stream(
                fd,
                raw_descriptors,
                rate,
                bits,
                channels,
                true,
            )?);
            let state = Arc::new(Bridge {
                ring,
                stopping: AtomicBool::new(false),
                frames: AtomicU64::new(0),
                underruns: AtomicU32::new(0),
            });
            // Install the handle before spawning so Drop also stops usbfs on spawn failure.
            let mut sink = Self {
                granted: GrantedOutputFacts {
                    sample_rate: rate,
                    channels,
                    bit_depth: bits.into(),
                    is_float: false,
                    is_exclusive: true,
                    sharing_mode: 0,
                    device_id: fd,
                    frames_per_burst: 0,
                    buffer_size_frames: rate.max(44_100), // usbfs::start_alt PCM queue
                    backend: super::OutputBackendKind::DirectUsb,
                },
                state: Arc::clone(&state),
                bridge: None,
                handle: Some(Arc::clone(&handle)),
            };
            sink.bridge = Some(
                std::thread::Builder::new()
                    .name("dazzit-cue-usb-bridge".into())
                    .spawn(move || state.run(&handle, bits))
                    .map_err(|e| {
                        usb_error(format!("failed to start Direct USB cue bridge: {e}"))
                    })?,
            );
            Ok(sink)
        }
    }
}

impl AudioOutputSink for DirectUsbAudioSink {
    fn start(&mut self) -> Result<(), PlayerError> {
        if self.state.stopping.load(Ordering::Acquire) || self.is_disconnected() {
            return Err(usb_error("Direct USB cue stream is closed"));
        }
        self.state.ring.set_paused(false);
        if let Some(bridge) = &self.bridge {
            bridge.thread().unpark();
        }
        Ok(())
    }

    fn pause(&mut self) -> Result<(), PlayerError> {
        self.state.ring.set_paused(true);
        Ok(())
    }

    fn resume(&mut self) -> Result<(), PlayerError> {
        self.start()
    }

    fn flush(&mut self) -> Result<(), PlayerError> {
        self.state.ring.clear();
        Ok(())
    }

    fn stop(&mut self) -> Result<(), PlayerError> {
        self.state.stopping.store(true, Ordering::Release);
        self.state.ring.set_paused(true);
        #[cfg(any(target_os = "linux", target_os = "android"))]
        if let Some(handle) = &self.handle {
            handle.stop();
        }
        let joined = self.bridge.take().map(|bridge| {
            bridge.thread().unpark();
            bridge.join()
        });
        #[cfg(any(target_os = "linux", target_os = "android"))]
        if let Some(handle) = self.handle.take() {
            // Joining the bridge released the only other reference.
            let handle =
                Arc::into_inner(handle).ok_or_else(|| usb_error("USB cue bridge still running"))?;
            handle.finish()?;
        }
        if matches!(joined, Some(Err(_))) {
            return Err(usb_error("Direct USB cue bridge panicked"));
        }
        Ok(())
    }

    fn ring(&self) -> Arc<AudioRing> {
        Arc::clone(&self.state.ring)
    }

    fn granted_facts(&self) -> GrantedOutputFacts {
        self.granted
    }

    fn underrun_count(&self) -> u32 {
        self.state.underruns.load(Ordering::Relaxed)
    }

    // Frames accepted by usbfs, not a hardware playback timestamp.
    fn frames_played(&self) -> u64 {
        self.state.frames.load(Ordering::Relaxed)
    }

    fn is_disconnected(&self) -> bool {
        self.bridge.as_ref().is_some_and(JoinHandle::is_finished)
    }
}

impl Drop for DirectUsbAudioSink {
    fn drop(&mut self) {
        let _ = self.stop();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_bad_connection_before_hardware_access() {
        let cfg = AudioOutputConfig::new(48_000, 2);
        for (fd, raw, reason) in [
            (-1, &[1][..], "fd"),
            (0, &[][..], "descriptors"),
            (0, &[1][..], "device descriptor"),
        ] {
            assert!(matches!(DirectUsbAudioSink::open(fd, raw, cfg),
                Err(PlayerError::UsbHardware { msg }) if msg.contains(reason)));
        }
    }

    #[test]
    fn cue_uses_exact_depth_priority_and_checks_packet_budget() {
        let mut info = descriptors::parse_hex(include_str!("../usb/fixtures/uac2.hex")).unwrap();
        assert_eq!(select_depth(&info, 48_000, 2).unwrap(), 24);
        assert!(select_depth(&info, 0, 2).is_err());
        assert!(select_depth(&info, 48_000, 6).is_err());
        // At this rate a 3-byte stereo slot won't fit the 776-byte endpoint.
        assert_eq!(select_depth(&info, 1_200_000, 2).unwrap(), 16);
        info.alt_settings.retain(|a| a.bit_resolution != 24);
        assert_eq!(select_depth(&info, 48_000, 2).unwrap(), 16);
        info.alt_settings.retain(|a| a.bit_resolution != 16);
        assert_eq!(select_depth(&info, 48_000, 2).unwrap(), 32);
        info.alt_settings.retain(|a| a.is_raw_dsd);
        assert!(select_depth(&info, 48_000, 2).is_err());
    }

    #[test]
    fn conversion_clamps_and_aligns_for_all_usb_slot_sizes() {
        for (bits, peak) in [(16, 0x7fff_0000), (24, 0x7fff_ff00), (32, i32::MAX)] {
            let src = [-2.0, -1.0, -0.5, 0.0, 0.5, 1.0, 2.0, f32::NAN];
            let mut words = [1; 8];
            f32_to_msb_i32_block(&src, &mut words, bits);
            assert_eq!(
                words,
                [
                    i32::MIN,
                    i32::MIN,
                    -0x4000_0000,
                    0,
                    0x4000_0000,
                    peak,
                    peak,
                    0
                ]
            );
            let mut packed = Vec::new();
            assert!(pcm::pack(&words, bits / 8, &mut packed));
            assert_eq!(pcm::unpack(&packed, bits / 8).unwrap(), words);
        }
    }

    #[test]
    fn conversion_rounds_to_the_nearest_signed_lsb_and_preserves_unused_output() {
        for bits in [16, 24, 32] {
            let lsb = 2.0_f32.powi(1 - i32::from(bits));
            let mut words = [42; 5];
            f32_to_msb_i32_block(&[-lsb, -lsb * 0.4, lsb * 0.6, lsb], &mut words, bits);
            let step = 1 << (32 - bits);
            assert_eq!(words, [-step, 0, step, step, 42]);
        }
    }
}
