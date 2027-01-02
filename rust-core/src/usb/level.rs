//! UAC2 4.7.2.8 and 5.2.5.7. Only a simple, unambiguous playback path is writable.
use super::{control, descriptors};
use crate::api::{PlayerError, UsbControlRequest, UsbDacInfo, UsbPcmLevel};

fn invalid() -> PlayerError {
    PlayerError::UsbHardware {
        msg: "DAC level not confirmed. Playback stopped.".into(),
    }
}

// Never send SET_CUR to a microphone, a selector or the first arbitrary Feature Unit.
fn playback_unit(raw: &[u8], interface: u8, alternate: u8) -> Option<(UsbDacInfo, Vec<u8>)> {
    let mut info = descriptors::parse(raw).ok()?;
    let alt = info.alt_settings.iter().find(|a| {
        a.interface_number == interface && a.alt_setting == alternate && a.is_pcm && !a.is_raw_dsd
    })?;
    let mut input = None;
    let mut output = None;
    let mut unit = None;
    let mut terminal = None;
    let mut ac = false;
    let mut playback = false;
    let mut controls = 0;
    let mut bytes = raw;
    while !bytes.is_empty() {
        let len = *bytes.first()? as usize;
        if len < 2 {
            return None;
        }
        let d = bytes.get(..len)?;
        bytes = &bytes[len..];
        if d[1] == 4 {
            if len < 9 {
                return None;
            }
            ac = d[5..8] == [1, 1, 0x20];
            if ac {
                controls += 1;
            }
            playback = d[5..8] == [1, 2, 0x20] && d[2] == interface && d[3] == alternate;
        } else if d[1] == 0x24 && len >= 4 {
            if playback && d[2] == 1 {
                terminal = Some(d[3]);
            }
            if ac {
                match d[2] {
                    2 if len >= 17 && d[4..6] == [1, 1] => input = Some(d[3]),
                    3 if len >= 12 && d[5] != 1 => output = Some(d[7]),
                    6 if len == 6 + 4 * (1 + alt.channels as usize) && unit.is_none() => {
                        unit = Some(d)
                    }
                    6 => return None,
                    _ => {}
                }
            }
        }
    }
    let unit = unit?;
    if controls != 1
        || terminal? != input?
        || unit[4] != input?
        || unit[3] != output?
        || info.feature_unit_id != Some(unit[3])
        || unit[3] == 0
    {
        return None;
    }
    let mut mutes = Vec::new();
    for (channel, c) in unit[5..].as_chunks::<4>().0.iter().enumerate() {
        if c[0] & 3 == 2 {
            return None;
        }
        if c[0] & 1 != 0 {
            mutes.push(channel as u8);
        }
    }
    if info.volume_channels.contains(&0) {
        info.volume_channels = vec![0];
    } else if !info.volume_channels.iter().copied().eq(1..=alt.channels) || alt.channels == 0 {
        return None;
    }
    Some((info, mutes))
}

type Transfer<'a> = dyn FnMut(&UsbControlRequest, &mut [u8]) -> Result<usize, PlayerError> + 'a;

fn read<const N: usize>(io: &mut Transfer, req: UsbControlRequest) -> Result<[u8; N], PlayerError> {
    let mut data = [0; N];
    if io(&req, &mut data)? != N {
        return Err(invalid());
    }
    Ok(data)
}

fn inspect(io: &mut Transfer, info: &UsbDacInfo, mutes: &[u8]) -> Result<UsbPcmLevel, PlayerError> {
    let mut muted = false;
    for &ch in mutes {
        muted |= read::<1>(io, control::get_mute_request(info, ch)?)?[0] != 0;
    }
    let mut pair = None;
    for &ch in &info.volume_channels {
        let data = read::<8>(io, control::get_volume_range_request(info, ch, 8)?)?;
        let range = control::parse_volume_ranges(&data)?[0];
        let raw = i16::from_le_bytes(read(io, control::get_volume_request(info, ch)?)?);
        if range.min_raw == i16::MIN
            || range.min_raw >= range.max_raw
            || range.step_raw == 0
            || !(range.min_raw..=range.max_raw).contains(&raw)
            || raw > 0
            || (i32::from(raw) - i32::from(range.min_raw)) % i32::from(range.step_raw) != 0
            || pair.is_some_and(|p| p != (range, raw))
        {
            return Err(invalid());
        }
        pair = Some((range, raw));
    }
    let (range, current_raw) = pair.ok_or_else(invalid)?;
    Ok(UsbPcmLevel {
        range,
        current_raw,
        fraction: 10f32.powf(f32::from(current_raw) / (256.0 * 60.0)),
        muted,
    })
}

pub fn apply(
    raw: &[u8],
    interface: u8,
    alternate: u8,
    fraction: f32,
    raise_from: Option<i16>,
    mut io: impl FnMut(&UsbControlRequest, &mut [u8]) -> Result<usize, PlayerError>,
) -> Result<Option<UsbPcmLevel>, PlayerError> {
    if !(0.0..=1.0).contains(&fraction) || fraction == 0.0 {
        return Ok(None);
    }
    let Some((info, mutes)) = playback_unit(raw, interface, alternate) else {
        return Ok(None);
    };
    let Ok(level) = inspect(&mut io, &info, &mutes) else {
        return Ok(None);
    };
    // Cubic taper for quiet listening. Round down, never boost, and never lift a
    // quieter setting on open, after reconnect, or after an external knob change.
    let range = level.range;
    let wanted = (60.0 * 256.0 * fraction.log10()).floor() as i32;
    let min = i32::from(range.min_raw);
    // Below the hardware floor the sink applies the remaining attenuation in software.
    let wanted = wanted.max(min);
    let step = i32::from(range.step_raw);
    let target = (min + (wanted.min(i32::from(range.max_raw)) - min) / step * step) as i16;
    if target == level.current_raw
        || level.muted
        || (target > level.current_raw && raise_from != Some(level.current_raw))
    {
        return Ok(Some(level));
    }
    for &ch in &info.volume_channels {
        let (req, mut data) = control::set_volume_request(&info, ch, target)?;
        if io(&req, &mut data)? != 2 {
            return Err(invalid());
        }
    }
    let actual = inspect(&mut io, &info, &mutes)?;
    if actual.current_raw != target || actual.range != range {
        return Err(invalid());
    }
    Ok(Some(actual))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fixture() -> Vec<u8> {
        let text = include_str!("fixtures/uac2.hex")
            .split_whitespace()
            .collect::<String>();
        (0..text.len())
            .step_by(2)
            .map(|i| u8::from_str_radix(&text[i..i + 2], 16).unwrap())
            .collect()
    }

    struct Dac {
        gains: [i16; 3],
        writes: Vec<usize>,
        muted: bool,
        fail: bool,
        ignore: bool,
    }
    impl Dac {
        fn new() -> Self {
            Self {
                gains: [-6 * 256; 3],
                writes: vec![],
                muted: false,
                fail: false,
                ignore: false,
            }
        }
        fn change(
            &mut self,
            raw: &[u8],
            level: f32,
            prior: Option<i16>,
        ) -> Result<Option<UsbPcmLevel>, PlayerError> {
            apply(raw, 2, 1, level, prior, |r, data| {
                let ch = (r.value & 255) as usize;
                assert_eq!(r.index, 0x0a01);
                match (r.request_type, r.request, r.value >> 8) {
                    (0xa1, 2, 2) => data.copy_from_slice(&[1, 0, 0, 160, 0, 6, 128, 0]),
                    (0xa1, 1, 2) => data.copy_from_slice(&self.gains[ch].to_le_bytes()),
                    (0xa1, 1, 1) => data[0] = u8::from(self.muted),
                    (0x21, 1, 2) => {
                        self.writes.push(ch);
                        if self.fail && ch == 2 {
                            return Ok(1);
                        }
                        if !self.ignore {
                            self.gains[ch] = i16::from_le_bytes([data[0], data[1]]);
                        }
                    }
                    _ => panic!("unexpected control"),
                }
                Ok(data.len())
            })
        }
    }

    #[test]
    fn stereo_low_level_and_explicit_raise_only() {
        let mut d = Dac::new();
        let raw = fixture();
        let low = d.change(&raw, 0.1, None).unwrap().unwrap();
        assert_eq!(low.current_raw, -60 * 256);
        assert_eq!(d.writes, [1, 2]);
        let held = d.change(&raw, 1.0, None).unwrap().unwrap();
        assert_eq!(held.current_raw, low.current_raw);
        assert_eq!(
            d.change(&raw, 0.5, Some(low.current_raw))
                .unwrap()
                .unwrap()
                .current_raw,
            -37 * 128
        );
        d.gains = [-75 * 256; 3];
        assert_eq!(
            d.change(&raw, 0.8, Some(-37 * 128))
                .unwrap()
                .unwrap()
                .current_raw,
            -75 * 256
        );
    }

    #[test]
    fn signed_stereo_steps_follow_user_requests_and_hold_on_reconnect() {
        let raw = fixture();
        let mut d = Dac::new();
        let mut prior = None;
        let mut previous = 0.0;
        for level in [0.40, 0.30, 0.35, 0.20, 0.30] {
            let from = if level > previous { prior } else { None };
            let actual = d.change(&raw, level, from).unwrap().unwrap();
            assert!((level - 0.01..=level).contains(&actual.fraction));
            assert_eq!(actual.current_raw % 128, 0);
            assert_eq!(d.gains[1..], [actual.current_raw; 2]);
            previous = level;
            prior = Some(actual.current_raw);
        }
        assert_eq!(d.writes, [1, 2].repeat(5));
        let held = d.change(&raw, 0.40, None).unwrap().unwrap();
        assert_eq!(Some(held.current_raw), prior);
        assert_eq!(d.writes.len(), 10);
    }

    #[test]
    fn below_floor_returns_the_real_floor_for_residual_attenuation() {
        let mut d = Dac::new();
        let actual = d.change(&fixture(), 0.02, None).unwrap().unwrap();
        assert_eq!(actual.current_raw, -96 * 256);
        assert!(actual.fraction > 0.02);
    }

    #[test]
    fn master_mute_is_never_cleared() {
        let mut raw = fixture();
        let unit = raw.windows(4).position(|s| s == [18, 36, 6, 10]).unwrap();
        raw[unit + 5] = 15;
        let mut d = Dac::new();
        d.muted = true;
        assert!(d.change(&raw, 0.2, None).unwrap().unwrap().muted);
        assert!(d.writes.is_empty());
        d.muted = false;
        d.change(&raw, 0.2, None).unwrap();
        assert_eq!(d.writes, [0]);
    }

    #[test]
    fn unsupported_or_unequal_channels_do_not_write() {
        let mut d = Dac::new();
        let mut raw = fixture();
        for level in [0.0, f32::NAN, 1.2] {
            assert!(d.change(&raw, level, None).unwrap().is_none());
        }
        d.gains[1] = -42 * 256;
        assert!(d.change(&raw, 0.5, None).unwrap().is_none());
        d.gains[1] = d.gains[2];
        let unit = raw.windows(4).position(|s| s == [18, 36, 6, 10]).unwrap();
        raw[unit + 4] = 9;
        assert!(d.change(&raw, 0.1, None).unwrap().is_none());
        assert!(d.writes.is_empty());
    }

    #[test]
    fn short_write_and_false_success_abort() {
        let raw = fixture();
        let mut d = Dac::new();
        d.fail = true;
        assert!(d.change(&raw, 0.2, None).is_err());
        let mut d = Dac::new();
        d.ignore = true;
        assert!(d.change(&raw, 0.2, None).is_err());
    }
}
