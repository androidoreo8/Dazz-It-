//! Verify the playback clock on the claimed connection, before submitting any URBs.
use super::{control, pacing};
use crate::api::{PlayerError, UsbAudioAltSetting, UsbControlRequest, UsbDacInfo, UsbSyncType};

fn error(msg: impl Into<String>) -> PlayerError {
    PlayerError::UsbHardware { msg: msg.into() }
}

// PacketSizer schedules one OUT packet every 125 us. An implicit-feedback
// device needs a capture stream we don't run, so leave that route to Android.
pub(super) fn check_endpoint(
    alt: &UsbAudioAltSetting,
    rate: u32,
    feedback: bool,
) -> Result<(), PlayerError> {
    if alt.interval != 1
        || alt.channels == 0
        || !(2..=4).contains(&alt.subslot_bytes)
        || !(8000..=768000).contains(&rate)
        || pacing::max_packet_bytes(rate, alt.channels, alt.subslot_bytes)
            > u32::from(alt.max_packet_size)
    {
        return Err(error("Unsupported USB packet timing or size"));
    }
    if alt.sync == UsbSyncType::None
        || (alt.sync == UsbSyncType::Async
            && feedback
            && (alt.feedback_endpoint.is_none() || alt.feedback_max_packet < 4))
    {
        return Err(error("DAC needs unsupported feedback"));
    }
    Ok(())
}

type Transfer<'a> = dyn FnMut(&UsbControlRequest, &mut [u8]) -> Result<usize, PlayerError> + 'a;

fn verify(info: &UsbDacInfo, rate: u32, io: &mut Transfer) -> Result<(), PlayerError> {
    let mut cur = [0; 4];
    if io(&control::get_current_rate_request(info)?, &mut cur)? != 4 {
        return Err(error("Short DAC clock read"));
    }
    let actual = control::parse_current_rate(&cur)?;
    if actual != rate {
        return Err(error(format!(
            "DAC clock is {actual} Hz, expected {rate} Hz"
        )));
    }
    Ok(())
}

pub(super) fn activate(
    info: &UsbDacInfo,
    rate: u32,
    io: &mut Transfer,
    mut select: impl FnMut(bool) -> Result<(), PlayerError>,
) -> Result<(), PlayerError> {
    // Neither Android's mixer rate list nor an earlier unclaimed probe proves
    // this clock supports the rate. Check discrete and stepped ranges alike.
    let mut head = [0; 2];
    if io(&control::get_rate_range_request(info, 2)?, &mut head)? != 2 {
        return Err(error("Missing DAC rates"));
    }
    let len = control::range_response_length(&head)?;
    let mut data = vec![0; usize::from(len)];
    if io(&control::get_rate_range_request(info, len)?, &mut data)? != data.len()
        || data[..2] != head
    {
        return Err(error("Incomplete DAC rates"));
    }
    let ranges = control::parse_rate_ranges(&data)?;
    if !ranges.iter().any(|r| control::allows(r, rate)) {
        return Err(error(format!("DAC does not support {rate} Hz")));
    }
    // The previous owner can leave a nonzero alternate active. A device
    // may acknowledge a clock write but ignore it while streaming.
    select(false)?;
    if info.clock_rate_writable {
        let (req, mut payload) = control::set_rate_request(info, rate)?;
        if io(&req, &mut payload)? != 4 {
            return Err(error("Short DAC clock write"));
        }
    }
    verify(info, rate, io)?;
    select(true)?;
    // Some devices reset their rate on SET_INTERFACE. Undo the selection
    // even on a failed control transfer, before the next route is tried.
    if let Err(e) = verify(info, rate, io) {
        let _ = select(false);
        return Err(e);
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::usb::descriptors::parse_hex;

    fn attempt(rates: &[u32], reads: &[u32]) -> (bool, usize, Vec<bool>) {
        // Synthetic Odo endpoint layout. Clock IDs are hypothetical.
        let info = parse_hex(include_str!("fixtures/sync_composite.hex")).unwrap();
        let mut ranges = (rates.len() as u16).to_le_bytes().to_vec();
        for rate in rates {
            ranges.extend(rate.to_le_bytes().repeat(2));
            ranges.extend([0; 4]);
        }
        let mut reads = reads.iter();
        let mut writes = 0;
        let mut selected = Vec::new();
        let result = activate(
            &info,
            44100,
            &mut |req, bytes| {
                assert_eq!(req.index, 0x0700);
                match (req.request_type, req.request) {
                    (0xa1, 2) => bytes.copy_from_slice(&ranges[..bytes.len()]),
                    (0x21, 1) => {
                        assert_eq!(bytes, 44100u32.to_le_bytes());
                        writes += 1;
                    }
                    (0xa1, 1) => bytes.copy_from_slice(&reads.next().unwrap().to_le_bytes()),
                    _ => unreachable!(),
                }
                Ok(bytes.len())
            },
            |on| {
                selected.push(on);
                Ok(())
            },
        );
        (result.is_ok(), writes, selected)
    }

    #[test]
    fn unsupported_or_unknown_rate_never_writes_or_selects() {
        assert_eq!(attempt(&[], &[]), (false, 0, vec![]));
        let rates = [48000, 96000, 192000, 384000];
        assert_eq!(attempt(&rates, &[]), (false, 0, vec![]));
    }

    #[test]
    fn ignored_write_or_clock_reset_never_starts_streaming() {
        assert_eq!(attempt(&[44100], &[48000]), (false, 1, vec![false]));
        assert_eq!(
            attempt(&[44100], &[44100, 48000]),
            (false, 1, vec![false, true, false])
        );
        assert_eq!(
            attempt(&[44100], &[44100, 44100]),
            (true, 1, vec![false, true])
        );
    }

    #[test]
    fn packet_capacity_does_not_prove_rate_support() {
        let mut info = parse_hex(include_str!("fixtures/uac2.hex")).unwrap();
        for (alt, size) in info.alt_settings.iter_mut().zip([196, 294, 392]) {
            alt.max_packet_size = size;
            assert!(check_endpoint(alt, 44100, true).is_ok());
            assert!(check_endpoint(alt, 384000, true).is_ok());
            assert!(check_endpoint(alt, 768000, true).is_err());
            alt.feedback_endpoint = None;
            assert!(check_endpoint(alt, 48000, true).is_err());
            alt.sync = UsbSyncType::Adaptive;
            assert!(check_endpoint(alt, 48000, true).is_ok());
            alt.interval = 2;
            assert!(check_endpoint(alt, 48000, true).is_err());
        }
    }
}
