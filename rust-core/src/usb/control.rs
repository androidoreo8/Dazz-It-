//! UAC2 clock-source control requests (public USB Audio Class 2.0 spec).
//!
//! Rust decides WHAT to ask and how to read the answer; Kotlin performs the
//! actual USB control transfer for now (it owns the open connection).
//! Only READ requests live here so far; nothing changes the DAC's state.

use crate::api::{PlayerError, RateRange, UsbControlRequest, UsbDacInfo, VolumeRange};

const REQ_TYPE_GET_CLASS_INTERFACE: u8 = 0xA1; // device-to-host, class, interface
const REQ_TYPE_SET_CLASS_INTERFACE: u8 = 0x21; // host-to-device, class, interface
const REQ_CUR: u8 = 0x01;
const REQ_RANGE: u8 = 0x02;
const CS_SAM_FREQ_CONTROL: u16 = 0x01;
const FU_MUTE_CONTROL: u16 = 0x01;
const FU_VOLUME_CONTROL: u16 = 0x02;
const MAX_SUBRANGES: usize = 128;

/// Rates worth reporting when a DAC advertises a continuous range.
pub const STANDARD_RATES: [u32; 10] = [
    44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 352_800, 384_000, 705_600, 768_000,
];

fn err(msg: impl Into<String>) -> PlayerError {
    PlayerError::UsbHardware { msg: msg.into() }
}

fn request(info: &UsbDacInfo, request: u8, length: u16) -> Result<UsbControlRequest, PlayerError> {
    let clock = info
        .clock_source_id
        .ok_or_else(|| err("this DAC has no clock source descriptor"))?;
    Ok(UsbControlRequest {
        request_type: REQ_TYPE_GET_CLASS_INTERFACE,
        request,
        value: CS_SAM_FREQ_CONTROL << 8,
        index: ((clock as u16) << 8) | info.audio_control_interface as u16,
        length,
    })
}

/// GET_RANGE for the sample-rate control. `length` is 2 for the first
/// (count only) read, then `range_response_length(..)` for the full read.
pub fn get_rate_range_request(
    info: &UsbDacInfo,
    length: u16,
) -> Result<UsbControlRequest, PlayerError> {
    request(info, REQ_RANGE, length)
}

/// SET_CUR for the sample rate: the request plus its 4-byte payload.
/// This CHANGES the DAC's clock, so only call it for a rate the DAC listed.
pub fn set_rate_request(
    info: &UsbDacInfo,
    rate: u32,
) -> Result<(UsbControlRequest, [u8; 4]), PlayerError> {
    let mut r = request(info, REQ_CUR, 4)?;
    r.request_type = REQ_TYPE_SET_CLASS_INTERFACE;
    Ok((r, rate.to_le_bytes()))
}

pub fn get_current_rate_request(info: &UsbDacInfo) -> Result<UsbControlRequest, PlayerError> {
    request(info, REQ_CUR, 4)
}

/// From the first 2 bytes of a GET_RANGE answer: how many bytes the full answer has.
pub fn range_response_length(first_bytes: &[u8]) -> Result<u16, PlayerError> {
    if first_bytes.len() < 2 {
        return Err(err("range answer too short to read the count"));
    }
    let count = u16::from_le_bytes([first_bytes[0], first_bytes[1]]) as usize;
    if count == 0 {
        return Err(err("DAC reported zero sample-rate ranges"));
    }
    if count > MAX_SUBRANGES {
        return Err(err(format!("implausible number of rate ranges: {count}")));
    }
    Ok((2 + count * 12) as u16)
}

pub fn parse_rate_ranges(bytes: &[u8]) -> Result<Vec<RateRange>, PlayerError> {
    let total = range_response_length(bytes)? as usize;
    if bytes.len() < total {
        return Err(err(format!(
            "range answer truncated: have {} bytes, need {total}",
            bytes.len()
        )));
    }
    let word =
        |at: usize| u32::from_le_bytes([bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]]);
    let count = (total - 2) / 12;
    let mut out = Vec::with_capacity(count);
    for n in 0..count {
        let at = 2 + n * 12;
        let (min, max, res) = (word(at), word(at + 4), word(at + 8));
        if min > max {
            return Err(err("rate range has min above max"));
        }
        out.push(RateRange {
            min_hz: min,
            max_hz: max,
            step_hz: res,
        });
    }
    Ok(out)
}

pub fn parse_current_rate(bytes: &[u8]) -> Result<u32, PlayerError> {
    if bytes.len() < 4 {
        return Err(err("current-rate answer too short"));
    }
    Ok(u32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]))
}

/// The common rates that the DAC's ranges actually allow, ascending.
pub fn standard_rates_in(ranges: &[RateRange]) -> Vec<u32> {
    let mut out: Vec<u32> = STANDARD_RATES
        .iter()
        .copied()
        .filter(|&rate| ranges.iter().any(|r| allows(r, rate)))
        .collect();
    out.sort_unstable();
    out
}

pub(crate) fn allows(r: &RateRange, rate: u32) -> bool {
    if rate < r.min_hz || rate > r.max_hz {
        return false;
    }
    r.step_hz == 0 || (rate - r.min_hz).is_multiple_of(r.step_hz)
}

fn feature_request(
    info: &UsbDacInfo,
    control_selector: u16,
    channel: u8,
    request: u8,
    length: u16,
    is_set: bool,
) -> Result<UsbControlRequest, PlayerError> {
    let fu = info
        .feature_unit_id
        .ok_or_else(|| err("this DAC has no feature unit descriptor"))?;
    Ok(UsbControlRequest {
        request_type: if is_set {
            REQ_TYPE_SET_CLASS_INTERFACE
        } else {
            REQ_TYPE_GET_CLASS_INTERFACE
        },
        request,
        value: (control_selector << 8) | channel as u16,
        index: ((fu as u16) << 8) | info.audio_control_interface as u16,
        length,
    })
}

/// Target channels for hardware volume/mute: uses explicit volume channels when
/// present (e.g. Left=1, Right=2 on UAC2_SAMPLE), falling back to master (channel 0).
pub fn effective_volume_channels(info: &UsbDacInfo) -> Vec<u8> {
    if !info.volume_channels.is_empty() {
        info.volume_channels.clone()
    } else if info.has_hardware_volume {
        vec![0]
    } else {
        Vec::new()
    }
}

pub fn get_volume_range_request(
    info: &UsbDacInfo,
    channel: u8,
    length: u16,
) -> Result<UsbControlRequest, PlayerError> {
    feature_request(info, FU_VOLUME_CONTROL, channel, REQ_RANGE, length, false)
}

pub fn get_volume_request(
    info: &UsbDacInfo,
    channel: u8,
) -> Result<UsbControlRequest, PlayerError> {
    feature_request(info, FU_VOLUME_CONTROL, channel, REQ_CUR, 2, false)
}

pub fn set_volume_request(
    info: &UsbDacInfo,
    channel: u8,
    raw_q8: i16,
) -> Result<(UsbControlRequest, [u8; 2]), PlayerError> {
    let req = feature_request(info, FU_VOLUME_CONTROL, channel, REQ_CUR, 2, true)?;
    Ok((req, raw_q8.to_le_bytes()))
}

pub fn set_volume_db_requests(
    info: &UsbDacInfo,
    gain_db: f32,
) -> Result<Vec<(UsbControlRequest, [u8; 2])>, PlayerError> {
    if !info.has_hardware_volume {
        return Err(err("this DAC does not expose hardware volume"));
    }
    let raw = db_to_raw_q8(gain_db);
    effective_volume_channels(info)
        .into_iter()
        .map(|ch| set_volume_request(info, ch, raw))
        .collect()
}

pub fn get_mute_request(info: &UsbDacInfo, channel: u8) -> Result<UsbControlRequest, PlayerError> {
    feature_request(info, FU_MUTE_CONTROL, channel, REQ_CUR, 1, false)
}

pub fn set_mute_requests(
    info: &UsbDacInfo,
    muted: bool,
) -> Result<Vec<(UsbControlRequest, [u8; 1])>, PlayerError> {
    if !info.has_hardware_mute {
        return Err(err("this DAC does not expose hardware mute"));
    }
    let byte = [u8::from(muted)];
    let channels = if info.volume_channels.is_empty() {
        vec![0]
    } else {
        info.volume_channels.clone()
    };
    channels
        .into_iter()
        .map(|ch| {
            feature_request(info, FU_MUTE_CONTROL, ch, REQ_CUR, 1, true).map(|req| (req, byte))
        })
        .collect()
}

/// For 2-byte parameter GET_RANGE responses: `2 + wNumSubRanges * 6` bytes.
pub fn volume_range_response_length(first_bytes: &[u8]) -> Result<u16, PlayerError> {
    if first_bytes.len() < 2 {
        return Err(err("volume range answer too short"));
    }
    let count = u16::from_le_bytes([first_bytes[0], first_bytes[1]]) as usize;
    if count == 0 {
        return Err(err("DAC reported zero volume ranges"));
    }
    if count > MAX_SUBRANGES {
        return Err(err(format!("implausible volume range count: {count}")));
    }
    Ok((2 + count * 6) as u16)
}

pub fn parse_volume_ranges(bytes: &[u8]) -> Result<Vec<VolumeRange>, PlayerError> {
    let total = volume_range_response_length(bytes)? as usize;
    if bytes.len() < total {
        return Err(err("volume range answer truncated"));
    }
    let count = (total - 2) / 6;
    let mut out = Vec::with_capacity(count);
    for n in 0..count {
        let at = 2 + n * 6;
        let min_raw = i16::from_le_bytes([bytes[at], bytes[at + 1]]);
        let max_raw = i16::from_le_bytes([bytes[at + 2], bytes[at + 3]]);
        let step_raw = u16::from_le_bytes([bytes[at + 4], bytes[at + 5]]);
        if min_raw > max_raw {
            return Err(err("volume range has min above max"));
        }
        out.push(VolumeRange {
            min_raw,
            max_raw,
            step_raw,
            min_db: raw_q8_to_db(min_raw),
            max_db: raw_q8_to_db(max_raw),
            step_db: step_raw as f32 / 256.0,
        });
    }
    Ok(out)
}

pub fn parse_volume_db(bytes: &[u8]) -> Result<f32, PlayerError> {
    if bytes.len() < 2 {
        return Err(err("current volume answer too short"));
    }
    let raw = i16::from_le_bytes([bytes[0], bytes[1]]);
    Ok(raw_q8_to_db(raw))
}

pub fn raw_q8_to_db(raw: i16) -> f32 {
    if raw == i16::MIN {
        f32::NEG_INFINITY
    } else {
        raw as f32 / 256.0
    }
}

pub fn db_to_raw_q8(gain_db: f32) -> i16 {
    if !gain_db.is_finite() {
        return 0;
    }
    (gain_db * 256.0)
        .round()
        .clamp((i16::MIN + 1) as f32, i16::MAX as f32) as i16
}

pub fn clamp_volume_raw(raw: i16, range: &VolumeRange) -> i16 {
    let clamped = raw.clamp(range.min_raw, range.max_raw);
    if range.step_raw == 0 {
        return clamped;
    }
    let step = range.step_raw as i32;
    let delta = clamped as i32 - range.min_raw as i32;
    let snapped = range.min_raw as i32 + ((delta + step / 2) / step) * step;
    snapped.clamp(range.min_raw as i32, range.max_raw as i32) as i16
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::usb::descriptors::parse_hex;

    fn uac2() -> UsbDacInfo {
        parse_hex(include_str!("fixtures/uac2.hex")).unwrap()
    }

    /// Build a GET_RANGE answer the way the spec lays it out.
    fn answer(ranges: &[(u32, u32, u32)]) -> Vec<u8> {
        let mut b = (ranges.len() as u16).to_le_bytes().to_vec();
        for (min, max, res) in ranges {
            b.extend(min.to_le_bytes());
            b.extend(max.to_le_bytes());
            b.extend(res.to_le_bytes());
        }
        b
    }

    #[test]
    fn requests_are_addressed_to_the_uac2_clock() {
        let info = uac2(); // clock source 1, audio control interface 1
        let r = get_rate_range_request(&info, 2).unwrap();
        assert_eq!(
            (r.request_type, r.request, r.value, r.index, r.length),
            (0xA1, 0x02, 0x0100, 0x0101, 2)
        );
        let c = get_current_rate_request(&info).unwrap();
        assert_eq!((c.request, c.length), (0x01, 4));
    }

    #[test]
    fn set_rate_request_is_host_to_device_with_a_le_payload() {
        let (r, payload) = set_rate_request(&uac2(), 44_100).unwrap();
        assert_eq!(
            (r.request_type, r.request, r.value, r.index, r.length),
            (0x21, 0x01, 0x0100, 0x0101, 4)
        );
        assert_eq!(payload, 44_100u32.to_le_bytes());
    }

    #[test]
    fn dac_without_clock_source_is_an_error() {
        let mut info = uac2();
        info.clock_source_id = None;
        assert!(get_rate_range_request(&info, 2).is_err());
    }

    #[test]
    fn answer_length_comes_from_the_count() {
        assert_eq!(range_response_length(&[3, 0]).unwrap(), 38);
        assert!(range_response_length(&[0, 0]).is_err());
        assert!(range_response_length(&[1]).is_err());
        assert!(range_response_length(&[0xFF, 0xFF]).is_err());
    }

    #[test]
    fn parses_discrete_rates() {
        let b = answer(&[
            (44_100, 44_100, 0),
            (48_000, 48_000, 0),
            (96_000, 96_000, 0),
        ]);
        let ranges = parse_rate_ranges(&b).unwrap();
        assert_eq!(ranges.len(), 3);
        assert_eq!(ranges[2].min_hz, 96_000);
        assert_eq!(standard_rates_in(&ranges), vec![44_100, 48_000, 96_000]);
    }

    #[test]
    fn continuous_ranges_use_the_step() {
        // 44100 and its multiples only
        let ranges = parse_rate_ranges(&answer(&[(44_100, 352_800, 44_100)])).unwrap();
        assert_eq!(
            standard_rates_in(&ranges),
            vec![44_100, 88_200, 176_400, 352_800]
        );
        // a fine-grained range allows every standard rate inside it
        let wide = parse_rate_ranges(&answer(&[(8_000, 384_000, 1)])).unwrap();
        assert_eq!(
            standard_rates_in(&wide),
            vec![44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 352_800, 384_000]
        );
    }

    #[test]
    fn rejects_bad_answers() {
        assert!(parse_rate_ranges(&[]).is_err());
        let mut b = answer(&[(44_100, 44_100, 0), (48_000, 48_000, 0)]);
        b.truncate(b.len() - 1);
        assert!(parse_rate_ranges(&b).is_err());
        assert!(parse_rate_ranges(&answer(&[(96_000, 48_000, 0)])).is_err());
    }

    #[test]
    fn garbage_never_panics() {
        for n in 0..60u8 {
            let junk: Vec<u8> = (0..n).map(|i| i.wrapping_mul(37).wrapping_add(n)).collect();
            let _ = parse_rate_ranges(&junk);
            let _ = parse_current_rate(&junk);
            let _ = range_response_length(&junk);
        }
    }

    #[test]
    fn current_rate_is_little_endian_u32() {
        assert_eq!(
            parse_current_rate(&96_000u32.to_le_bytes()).unwrap(),
            96_000
        );
        assert!(parse_current_rate(&[1, 2, 3]).is_err());
    }

    /// Real answer from a USB DAC (captured 2026-12): ten fixed rates.
    #[test]
    fn parses_the_real_uac2_rate_answer() {
        let hex: String = include_str!("fixtures/uac2_rates.hex")
            .chars()
            .filter(|c| c.is_ascii_hexdigit())
            .collect();
        let bytes: Vec<u8> = (0..hex.len())
            .step_by(2)
            .map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap())
            .collect();
        assert_eq!(bytes.len(), 122);
        assert_eq!(range_response_length(&bytes[..2]).unwrap(), 122);
        let ranges = parse_rate_ranges(&bytes).unwrap();
        assert_eq!(ranges.len(), 10);
        assert!(ranges
            .iter()
            .all(|r| r.min_hz == r.max_hz && r.step_hz == 0));
        assert_eq!(standard_rates_in(&ranges), STANDARD_RATES.to_vec());
        // Android hid 44.1 kHz and anything above 384 kHz; the DAC has them.
        assert!(ranges.iter().any(|r| r.min_hz == 44_100));
        assert!(ranges.iter().any(|r| r.min_hz == 768_000));
    }

    #[test]
    fn builds_and_parses_uac2_hardware_volume_and_mute_requests() {
        let info = uac2();
        let reqs = set_volume_db_requests(&info, -6.0).unwrap();
        assert_eq!(reqs.len(), info.volume_channels.len().max(1));
        for (idx, (r, payload)) in reqs.iter().enumerate() {
            assert_eq!(r.request_type, 0x21);
            assert_eq!(r.request, 0x01);
            assert_eq!(r.value & 0xFF00, 0x0200);
            assert_eq!((r.value & 0x00FF) as u8, info.volume_channels[idx]);
            assert_eq!(*payload, (-1536i16).to_le_bytes());
        }

        // Range: [-60.0 dB, 0.0 dB, 0.5 dB step] => [-15360, 0, 128]
        let mut range_bytes = 1u16.to_le_bytes().to_vec();
        range_bytes.extend((-15360i16).to_le_bytes());
        range_bytes.extend(0i16.to_le_bytes());
        range_bytes.extend(128u16.to_le_bytes());
        assert_eq!(volume_range_response_length(&range_bytes[..2]).unwrap(), 8);
        let parsed = parse_volume_ranges(&range_bytes).unwrap();
        assert_eq!(parsed.len(), 1);
        assert!((parsed[0].min_db - (-60.0)).abs() < 0.01);
        assert!((parsed[0].max_db - 0.0).abs() < 0.01);
        assert!((parsed[0].step_db - 0.5).abs() < 0.01);
        // The midpoint between adjacent half-dB steps is -192.
        assert_eq!(clamp_volume_raw(-190, &parsed[0]), -128);
        assert_eq!(clamp_volume_raw(-194, &parsed[0]), -256);
    }
}
