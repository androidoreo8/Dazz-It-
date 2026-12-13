//! Temporary UAC2 stereo attenuation. Values are signed 1/256 dB.
use crate::api::{PlayerError, ToneMode, UsbControlRequest, UsbDacInfo};

fn error(msg: &str) -> PlayerError {
    PlayerError::UsbHardware { msg: msg.into() }
}

type Transfer<'a> = dyn FnMut(&UsbControlRequest, &mut [u8]) -> Result<usize, PlayerError> + 'a;

struct Volume<'a> {
    index: u16,
    transfer: &'a mut Transfer<'a>,
}

impl Volume<'_> {
    fn request(
        &mut self,
        channel: u8,
        write: bool,
        range: bool,
        data: &mut [u8],
    ) -> Result<(), PlayerError> {
        let req = UsbControlRequest {
            request_type: if write { 0x21 } else { 0xa1 },
            request: if range { 2 } else { 1 },
            value: 0x200 | u16::from(channel),
            index: self.index,
            length: data.len() as u16,
        };
        if (self.transfer)(&req, data)? != data.len() {
            return Err(error("Short volume transfer"));
        }
        Ok(())
    }

    fn read(&mut self, ch: u8) -> Result<i16, PlayerError> {
        let mut bytes = [0; 2];
        self.request(ch, false, false, &mut bytes)?;
        Ok(i16::from_le_bytes(bytes))
    }

    fn write(&mut self, ch: u8, value: i16) -> Result<(), PlayerError> {
        self.request(ch, true, false, &mut value.to_le_bytes())?;
        if self.read(ch)? != value {
            return Err(error("Volume readback mismatch"));
        }
        Ok(())
    }

    // Respect a physical level change during the test. Never blindly raise gain
    // after a failed read or a user adjustment.
    fn restore(&mut self, ch: u8, (old, test): (i16, i16)) -> Result<(), PlayerError> {
        match self.read(ch)? {
            level if level == old => Ok(()),
            level if level == test => self.write(ch, old),
            _ => Err(error("Volume changed during test")),
        }
    }

    fn plan(&mut self, ch: u8, music: bool) -> Result<(i16, i16), PlayerError> {
        let mut b = [0; 8];
        self.request(ch, false, true, &mut b)?;
        let word = |i: usize| i16::from_le_bytes([b[i], b[i + 1]]) as i32;
        let (min, max, step) = (word(2), word(4), word(6));
        let old = self.read(ch)? as i32;
        if word(0) != 1
            || step <= 0
            || old < min
            || old > max
            || old == i16::MIN as i32
            || (old - min) % step != 0
        {
            return Err(error("Unsupported volume range or current level"));
        }
        // Music uses the listener's existing hardware level.
        let drop = if music { 0 } else { 6 * 256 };
        let target = old - ((drop + step - 1) / step) * step;
        if target < min || target <= i16::MIN as i32 {
            return Err(error("Insufficient volume range for attenuation"));
        }
        Ok((old as i16, target as i16))
    }
}

pub(super) fn verify_music(
    before: [i16; 2],
    info: &UsbDacInfo,
    mut transfer: impl FnMut(&UsbControlRequest, &mut [u8]) -> Result<usize, PlayerError>,
) -> Result<(), PlayerError> {
    let unit = info
        .feature_unit_id
        .ok_or_else(|| error("Missing feature unit"))?;
    let mut v = Volume {
        index: u16::from_be_bytes([unit, info.audio_control_interface]),
        transfer: &mut transfer,
    };
    for (ch, level) in [1, 2].into_iter().zip(before) {
        if v.read(ch)? > level {
            return Err(error("DAC gain increased after format change"));
        }
    }
    Ok(())
}

pub(super) fn with_volume(
    info: &UsbDacInfo,
    mode: Option<ToneMode>,
    mut transfer: impl FnMut(&UsbControlRequest, &mut [u8]) -> Result<usize, PlayerError>,
    play: impl FnOnce([i16; 2]) -> Result<String, PlayerError>,
) -> Result<String, PlayerError> {
    if info.volume_channels != [1, 2] {
        return Err(error("Need writable stereo volume"));
    }
    let unit = info
        .feature_unit_id
        .ok_or_else(|| error("Missing feature unit"))?;
    let mut v = Volume {
        index: u16::from_be_bytes([unit, info.audio_control_interface]),
        transfer: &mut transfer,
    };
    let (mut l, mut r) = (v.plan(1, mode.is_none())?, v.plan(2, mode.is_none())?);
    if mode.is_none() || mode == Some(ToneMode::QuietSource) {
        let report = play([l.0, r.0])?;
        let after = (v.read(1)?, v.read(2)?);
        return Ok(format!(
            "{report}No volume writes. L/R before {:?}, after {after:?} (1/256 dB)\n",
            (l.0, r.0)
        ));
    }
    if mode == Some(ToneMode::RewriteCurrent) {
        l.1 = l.0;
        r.1 = r.0;
    }
    let mut right = false;
    let result = (|| {
        v.write(1, l.1)?;
        right = true;
        v.write(2, r.1)?;
        play([l.1, r.1])
    })();
    // A timed-out SET may have reached the DAC. Attempt both restorations independently.
    let failed = right && v.restore(2, r).is_err();
    if v.restore(1, l).is_err() || failed {
        return Err(error(
            "Volume restoration failed. Check both DAC channels before listening.",
        ));
    }
    result.map(|s| {
        format!(
            "{s}Hardware L/R (1/256 dB): {l:?}, {r:?} (original, test), restored and verified\n"
        )
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn refuses_clock_change_that_reset_gain() {
        let info = crate::usb::descriptors::parse_hex(include_str!("fixtures/tp65.hex")).unwrap();
        for level in [-9216i16, 0] {
            let check = verify_music([-9216, -9216], &info, |r, b| {
                let db = if r.value == 0x201 { -9216 } else { level };
                b.copy_from_slice(&db.to_le_bytes());
                Ok(2)
            });
            assert_eq!(check.is_ok(), level <= -9216);
        }
    }
    #[test]
    fn music_preserves_existing_gain() {
        for (old, expected) in [(0i16, 0), (-256, -256), (-12032, -12032)] {
            let mut v = Volume {
                index: 0xa01,
                transfer: &mut |req, b| {
                    if req.request == 2 {
                        b.copy_from_slice(&[1, 0, 0, 0xc0, 0, 0, 0, 1]);
                    } else {
                        b.copy_from_slice(&old.to_le_bytes());
                    }
                    Ok(b.len())
                },
            };
            assert_eq!(v.plan(1, true).unwrap(), (old, expected));
        }
    }
    #[test]
    fn restoration_respects_a_manual_volume_reduction() {
        let mut v = Volume {
            index: 0xa01,
            transfer: &mut |req, b| {
                assert_eq!(req.request_type, 0xa1);
                b.copy_from_slice(&(-4096i16).to_le_bytes());
                Ok(2)
            },
        };
        assert!(v.restore(1, (-256, -1792)).is_err());
    }
    #[test]
    fn source_controls_preserve_asymmetric_levels_and_only_rewrite_on_request() {
        let info = crate::usb::descriptors::parse_hex(include_str!("fixtures/tp65.hex")).unwrap();
        for mode in [
            None,
            Some(ToneMode::QuietSource),
            Some(ToneMode::RewriteCurrent),
        ] {
            let mut writes = vec![];
            with_volume(
                &info,
                mode,
                |req, b| {
                    let level = if req.value == 0x201 { -256i16 } else { -512i16 };
                    match (req.request_type, req.request) {
                        (0xa1, 2) => b.copy_from_slice(&[1, 0, 0, 0xc0, 0, 0, 0, 1]),
                        (0xa1, 1) => b.copy_from_slice(&level.to_le_bytes()),
                        (0x21, 1) => {
                            assert_eq!(b, level.to_le_bytes());
                            writes.push(req.value);
                        }
                        _ => panic!(),
                    }
                    Ok(b.len())
                },
                |levels| {
                    assert_eq!(levels, [-256, -512]);
                    Ok(String::new())
                },
            )
            .unwrap();
            if mode != Some(ToneMode::RewriteCurrent) {
                assert!(writes.is_empty());
            } else {
                assert_eq!(writes, [0x201, 0x202]);
            }
        }
    }

    #[test]
    fn stereo_transaction_rolls_back_on_success_and_errors() {
        let info = crate::usb::descriptors::parse_hex(include_str!("fixtures/tp65.hex")).unwrap();
        for fail in [0, 1, 2, 3] {
            let mut levels = [-256i16, -512];
            let mut played = false;
            let result = with_volume(
                &info,
                Some(ToneMode::Hardware),
                |req, b| {
                    assert_eq!(req.index, 0xa01);
                    assert!([0x201, 0x202].contains(&req.value));
                    let i = (req.value - 0x201) as usize;
                    match (req.request_type, req.request) {
                        (0xa1, 2) => {
                            if fail == 3 {
                                return Ok(2);
                            }
                            b.copy_from_slice(&[1, 0, 0, 0xc0, 0, 0, 0, 1]);
                        }
                        (0xa1, 1) => b.copy_from_slice(&levels[i].to_le_bytes()),
                        (0x21, 1) => {
                            levels[i] = i16::from_le_bytes([b[0], b[1]]);
                            if fail == 1 && i == 1 && levels[i] == -2048 {
                                return Err(error("timeout"));
                            }
                        }
                        _ => panic!(),
                    }
                    Ok(b.len())
                },
                |_| {
                    played = true;
                    if fail == 2 {
                        Err(error("stream"))
                    } else {
                        Ok(String::new())
                    }
                },
            );
            assert_eq!(played, fail == 0 || fail == 2);
            assert_eq!(result.is_ok(), fail == 0);
            assert_eq!(levels, [-256, -512]);
        }
    }
}
