use super::{PlayerError, UsbAudioAltSetting, UsbDacInfo};
use crate::usb::{control, descriptors, pacing, usbfs};
use std::sync::{Arc, Mutex};

fn err(msg: &str) -> PlayerError {
    PlayerError::UsbHardware { msg: msg.into() }
}

fn candidates(
    info: &UsbDacInfo,
    hz: u32,
    native: bool,
    dop: bool,
) -> Vec<(&UsbAudioAltSetting, u32)> {
    if info.uac_version != 2
        || !matches!(
            hz,
            2822400 | 3072000 | 5644800 | 6144000 | 11289600 | 12288000 | 22579200 | 24576000
        )
    {
        return vec![];
    }
    let mut routes = vec![];
    for alt in &info.alt_settings {
        if alt.channels != 2 || alt.interval != 1 {
            continue;
        }
        let rate = if native
            && alt.is_raw_dsd
            && !alt.is_pcm
            && alt.subslot_bytes == 4
            && alt.bit_resolution == 32
        {
            hz / 32
        } else if dop
            && alt.is_pcm
            && !alt.is_raw_dsd
            && (3..=4).contains(&alt.subslot_bytes)
            && alt.bit_resolution >= 24
        {
            hz / 16
        } else {
            continue;
        };
        if pacing::max_packet_bytes(rate, 2, alt.subslot_bytes) <= alt.max_packet_size as u32 {
            routes.push((alt, rate))
        }
    }
    routes.sort_by_key(|(a, _)| (!a.is_raw_dsd, a.subslot_bytes));
    routes
}

struct State {
    worker: Option<usbfs::UsbPcmStreamHandle>,
    odd: bool,
    sent: u64,
}

#[derive(uniffi::Object)]
pub struct DirectDsd {
    raw: bool,
    bits: u8,
    rate: u32,
    state: Mutex<State>,
}

#[uniffi::export]
pub fn open_direct_dsd(
    fd: i32,
    descriptors: Vec<u8>,
    dsd_hz: u32,
    native: bool,
    dop: bool,
) -> Result<Arc<DirectDsd>, PlayerError> {
    let info = descriptors::parse(&descriptors)?;
    let mut ranges = vec![];
    if info.clock_rate_writable {
        let mut head = [0; 2];
        if usbfs::control_transfer(fd, &control::get_rate_range_request(&info, 2)?, &mut head)? != 2
        {
            return Err(err("Missing DAC rates"));
        }
        let len = control::range_response_length(&head)?;
        let mut bytes = vec![0; len as usize];
        let read = usbfs::control_transfer(
            fd,
            &control::get_rate_range_request(&info, len)?,
            &mut bytes,
        )?;
        ranges = control::parse_rate_ranges(&bytes[..read])?;
    }
    for (alt, rate) in candidates(&info, dsd_hz, native, dop) {
        if info.clock_rate_writable && !ranges.iter().any(|r| control::allows(r, rate)) {
            continue;
        }
        if let Ok(worker) = usbfs::start_alt(fd, &info, alt, rate, true, true) {
            return Ok(Arc::new(DirectDsd {
                raw: alt.is_raw_dsd,
                bits: alt.bit_resolution,
                rate,
                state: Mutex::new(State {
                    worker: Some(worker),
                    odd: false,
                    sent: 0,
                }),
            }));
        }
    }
    Err(err("No compatible DSD route"))
}

#[uniffi::export]
impl DirectDsd {
    pub fn native_mode(&self) -> bool {
        self.raw
    }
    pub fn bits(&self) -> u8 {
        self.bits
    }
    pub fn clock_hz(&self) -> u32 {
        self.rate
    }
    pub fn buffered_ms(&self) -> u32 {
        self.state
            .lock()
            .unwrap()
            .worker
            .as_ref()
            .map_or(0, |w| w.buffered_ms())
    }
    pub fn write_block(&self, mut left: Vec<u8>, mut right: Vec<u8>) -> Result<(), PlayerError> {
        if left.len() != right.len() || left.is_empty() {
            return Err(err("Invalid DSD channels"));
        }
        let mut state = self.state.lock().unwrap();
        let width = if self.raw { 4 } else { 2 };
        // Only the final partial frame needs padding with DSD silence.
        let size = left.len().next_multiple_of(width);
        left.resize(size, 0x69);
        right.resize(size, 0x69);
        let words = if self.raw {
            crate::dsd::raw_stereo(&left, &right)
        } else {
            let mut words = vec![];
            state.odd =
                crate::dsd::pack_dsd_stereo_to_dop_i32(&left, &right, false, state.odd, &mut words)
                    .1;
            words
        };
        let w = state.worker.as_ref().ok_or_else(|| err("Stream closed"))?;
        let mut rest = &words[..];
        let deadline = std::time::Instant::now() + std::time::Duration::from_millis(400);
        while !rest.is_empty() {
            if w.finished() || w.underruns() > 0 || std::time::Instant::now() > deadline {
                return Err(err("DSD stream interrupted"));
            }
            let used = w.push_pcm_i32(rest);
            rest = &rest[used..];
            if used == 0 {
                std::thread::sleep(std::time::Duration::from_millis(2))
            }
        }
        state.sent += words.len() as u64 / 2;
        Ok(())
    }
    pub fn finish(&self, drain: bool) -> Result<(), PlayerError> {
        let mut state = self.state.lock().unwrap();
        if let Some(w) = state.worker.take() {
            if !drain {
                w.stop()
            }
            let (stats, underruns) = w.finish()?;
            if drain
                && (stats.packet_errors != 0 || underruns != 0 || stats.frames_sent != state.sent)
            {
                return Err(err("Incomplete DSD transfer"));
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn routes_follow_capabilities() {
        let mut dac = descriptors::parse_hex(include_str!("../usb/fixtures/uac2.hex")).unwrap();
        let choices = candidates(&dac, 2822400, true, true);
        assert_eq!(
            choices
                .iter()
                .map(|(a, r)| (a.is_raw_dsd, *r))
                .collect::<Vec<_>>(),
            [(true, 88200), (false, 176400), (false, 176400)]
        );
        assert!(candidates(&dac, 2822400, false, false).is_empty());
        dac.alt_settings.retain(|a| a.is_pcm);
        assert!(candidates(&dac, 2822400, true, false).is_empty());
        assert_eq!(candidates(&dac, 2822400, true, true)[0].0.subslot_bytes, 3);
        dac.alt_settings.retain(|a| a.bit_resolution == 16);
        assert!(candidates(&dac, 2822400, true, true).is_empty());
    }
    #[test]
    fn raw_words_preserve_channel_order() {
        let words =
            crate::dsd::raw_stereo(&[1, 2, 3, 4, 9, 10, 11, 12], &[5, 6, 7, 8, 13, 14, 15, 16]);
        let mut bytes = vec![];
        crate::usb::pcm::pack(&words, 4, &mut bytes);
        assert_eq!(bytes, (1..=16).collect::<Vec<u8>>());
    }
}
