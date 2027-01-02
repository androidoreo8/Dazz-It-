//! Parser for the raw USB descriptors of a UAC2 (USB Audio Class 2.0) DAC.
//!
//! Input is the byte blob Android gives us in `UsbDeviceConnection.rawDescriptors`
//! (device descriptor followed by the configuration descriptor and everything
//! inside it). The parser never panics: every read is bounds-checked, and
//! garbage input produces an error.
//!
//! Layout facts used here come from the public USB Audio Class 2.0 spec.
//! Sample RATES are NOT in these descriptors for UAC2; they are read from the
//! clock source with a control request (a later step).

use crate::api::{PlayerError, UsbAudioAltSetting, UsbDacInfo, UsbSyncType};

const DT_DEVICE: u8 = 0x01;
const DT_INTERFACE: u8 = 0x04;
const DT_ENDPOINT: u8 = 0x05;
const DT_CS_INTERFACE: u8 = 0x24;

const CLASS_AUDIO: u8 = 0x01;
const SUBCLASS_CONTROL: u8 = 0x01;
const SUBCLASS_STREAMING: u8 = 0x02;
const PROTOCOL_UAC2: u8 = 0x20;

// class-specific interface subtypes (UAC2)
const AC_FEATURE_UNIT: u8 = 0x06;
const AC_CLOCK_SOURCE: u8 = 0x0A;
const AS_GENERAL: u8 = 0x01;
const AS_FORMAT_TYPE: u8 = 0x02;

fn err(msg: impl Into<String>) -> PlayerError {
    PlayerError::UsbHardware { msg: msg.into() }
}

fn u16le(b: &[u8], at: usize) -> Option<u16> {
    Some(u16::from_le_bytes([*b.get(at)?, *b.get(at + 1)?]))
}

fn u32le(b: &[u8], at: usize) -> Option<u32> {
    Some(u32::from_le_bytes([
        *b.get(at)?,
        *b.get(at + 1)?,
        *b.get(at + 2)?,
        *b.get(at + 3)?,
    ]))
}

#[derive(Default)]
struct Iface {
    number: u8,
    alt: u8,
    class: u8,
    subclass: u8,
    protocol: u8,
}

#[derive(Default)]
struct Pending {
    iface: u8,
    alt: u8,
    terminal: u8,
    channels: u8,
    subslot_bytes: u8,
    bit_resolution: u8,
    is_pcm: bool,
    is_raw_dsd: bool,
    data_ep: Option<(u8, u16, u8, UsbSyncType)>, // address, max packet, interval, sync
    feedback_ep: Option<(u8, u16)>,
}

impl Pending {
    fn finish(self, out: &mut Vec<UsbAudioAltSetting>, links: &mut Vec<u8>) {
        if let Some((addr, max_packet, interval, sync)) = self.data_ep {
            links.push(self.terminal);
            out.push(UsbAudioAltSetting {
                interface_number: self.iface,
                alt_setting: self.alt,
                channels: self.channels,
                subslot_bytes: self.subslot_bytes,
                bit_resolution: self.bit_resolution,
                is_pcm: self.is_pcm,
                is_raw_dsd: self.is_raw_dsd,
                endpoint_address: addr,
                max_packet_size: max_packet,
                interval,
                sync,
                feedback_endpoint: self.feedback_ep.map(|f| f.0),
                feedback_max_packet: self.feedback_ep.map(|f| f.1).unwrap_or(0),
            });
        }
    }
}

pub fn parse(raw: &[u8]) -> Result<UsbDacInfo, PlayerError> {
    parse_with_unit(raw).map(|(info, _)| info)
}

pub(super) fn parse_with_unit(raw: &[u8]) -> Result<(UsbDacInfo, Option<&[u8]>), PlayerError> {
    if raw.len() < 18 || raw[0] != 18 || raw[1] != DT_DEVICE {
        return Err(err("missing USB device descriptor"));
    }
    let vendor_id = u16le(raw, 8).ok_or_else(|| err("truncated device descriptor"))?;
    let product_id = u16le(raw, 10).ok_or_else(|| err("truncated device descriptor"))?;

    let mut info = UsbDacInfo {
        vendor_id,
        product_id,
        uac_version: 0,
        audio_control_interface: 0,
        clock_source_id: None,
        clock_rate_writable: false,
        feature_unit_id: None,
        has_hardware_volume: false,
        volume_channels: Vec::new(),
        has_hardware_mute: false,
        alt_settings: Vec::new(),
    };

    let mut cur = Iface::default();
    let mut pending: Option<Pending> = None;
    let mut saw_audio_control = false;
    // UAC2 AS_GENERAL.bTerminalLink -> USB streaming Input Terminal
    // -> bCSourceID. A capture clock can precede the playback clock.
    let mut links = Vec::new();
    let mut terminals = [0u8; 256];
    let mut clocks = [None; 256];
    let mut units = Vec::new();
    let mut outputs = Vec::new();
    let mut pos = 18usize;

    while pos < raw.len() {
        let len = raw[pos] as usize;
        if len < 2 {
            return Err(err(format!("bad descriptor length {len} at offset {pos}")));
        }
        let end = pos + len;
        if end > raw.len() {
            return Err(err(format!("descriptor at offset {pos} runs past the end")));
        }
        let d = &raw[pos..end];
        let dtype = d[1];

        match dtype {
            DT_INTERFACE if len >= 9 => {
                if let Some(p) = pending.take() {
                    p.finish(&mut info.alt_settings, &mut links);
                }
                cur = Iface {
                    number: d[2],
                    alt: d[3],
                    class: d[5],
                    subclass: d[6],
                    protocol: d[7],
                };
                if cur.class == CLASS_AUDIO && cur.subclass == SUBCLASS_CONTROL {
                    if saw_audio_control {
                        return Err(err("ambiguous USB audio control interfaces"));
                    }
                    saw_audio_control = true;
                    info.audio_control_interface = cur.number;
                    info.uac_version = if cur.protocol == PROTOCOL_UAC2 { 2 } else { 1 };
                }
                if cur.class == CLASS_AUDIO
                    && cur.subclass == SUBCLASS_STREAMING
                    && cur.protocol == PROTOCOL_UAC2
                    && cur.alt > 0
                {
                    pending = Some(Pending {
                        iface: cur.number,
                        alt: cur.alt,
                        ..Default::default()
                    });
                }
            }
            DT_CS_INTERFACE if len >= 4 && cur.class == CLASS_AUDIO => {
                let subtype = d[2];
                if cur.subclass == SUBCLASS_CONTROL && cur.protocol == PROTOCOL_UAC2 {
                    match subtype {
                        2 if len >= 17 && d[4..6] == [1, 1] => {
                            terminals[d[3] as usize] = d[7];
                        }
                        AC_CLOCK_SOURCE if len >= 8 && d[5] & 1 != 0 => {
                            let prior = clocks[d[3] as usize].replace(d[5] & 3 == 3);
                            if prior.is_some() {
                                return Err(err("duplicate USB clock source"));
                            }
                        }
                        3 if len >= 12 && d[5] != 1 => outputs.push((d[7], d[8])),
                        AC_FEATURE_UNIT if len >= 10 => units.push(d),
                        _ => {}
                    }
                } else if cur.subclass == SUBCLASS_STREAMING && cur.protocol == PROTOCOL_UAC2 {
                    if let Some(p) = pending.as_mut() {
                        match subtype {
                            AS_GENERAL if len >= 16 => {
                                p.terminal = d[3];
                                let formats = u32le(d, 6).unwrap_or(0);
                                p.is_pcm = formats & 1 != 0;
                                p.is_raw_dsd = formats & (1 << 31) != 0;
                                p.channels = d[10];
                            }
                            AS_FORMAT_TYPE if len >= 6 => {
                                p.subslot_bytes = d[4];
                                p.bit_resolution = d[5];
                            }
                            _ => {}
                        }
                    }
                }
            }
            DT_ENDPOINT if len >= 7 => {
                if let Some(p) = pending.as_mut() {
                    let addr = d[2];
                    let attrs = d[3];
                    let max_packet = u16le(d, 4).unwrap_or(0) & 0x07FF;
                    let interval = d[6];
                    let is_iso = attrs & 0b11 == 0b01;
                    let usage = (attrs >> 4) & 0b11;
                    let sync = match (attrs >> 2) & 0b11 {
                        1 => UsbSyncType::Async,
                        2 => UsbSyncType::Adaptive,
                        3 => UsbSyncType::Synchronous,
                        _ => UsbSyncType::None,
                    };
                    let is_in = addr & 0x80 != 0;
                    if is_iso && usage == 1 && is_in {
                        p.feedback_ep = Some((addr, max_packet));
                    } else if is_iso && !is_in {
                        p.data_ep = Some((addr, max_packet, interval, sync));
                    }
                }
            }
            _ => {}
        }
        pos = end;
    }
    if let Some(p) = pending.take() {
        p.finish(&mut info.alt_settings, &mut links);
    }

    if !saw_audio_control {
        return Err(err("not a USB audio device (no audio control interface)"));
    }
    if info.uac_version != 2 {
        return Err(err("only USB Audio Class 2.0 is supported so far"));
    }
    if info.alt_settings.is_empty() {
        return Err(err("no playback alternate settings found"));
    }
    // UsbDacInfo represents one playback clock. Never guess a selector's
    // current input or substitute another alternate's clock.
    let clock = terminals[links[0] as usize];
    let linked = clock != 0
        && links
            .iter()
            .all(|&t| t != 0 && terminals[t as usize] == clock);
    if let Some(writable) = clocks[clock as usize].filter(|_| linked) {
        info.clock_source_id = Some(clock);
        info.clock_rate_writable = writable;
    }
    // Only a unique, direct USB Input -> Feature Unit -> physical Output
    // chain permits level writes. Capture controls can have the same shape.
    let mut candidates = units.iter().copied().filter(|u| {
        u[3] != 0
            && info.clock_source_id.is_some()
            && links.iter().all(|&link| link == u[4])
            && outputs.contains(&(u[3], clock))
    });
    let unit = candidates.next().filter(|u| {
        candidates.next().is_none() && units.iter().filter(|v| v[3] == u[3]).count() == 1
    });
    if let Some(d) = unit {
        info.feature_unit_id = Some(d[3]);
        for (n, c) in d[5..].as_chunks::<4>().0.iter().enumerate() {
            if c[0] & 12 == 12 {
                info.volume_channels.push(n as u8);
            }
            if n == 0 && c[0] & 3 == 3 {
                info.has_hardware_mute = true;
            }
        }
        info.has_hardware_volume = !info.volume_channels.is_empty();
    }
    Ok((info, unit))
}

/// Parse a hex dump (as printed by the Dazzit probe screen).
pub fn parse_hex(text: &str) -> Result<UsbDacInfo, PlayerError> {
    let cleaned: String = text.chars().filter(|c| c.is_ascii_hexdigit()).collect();
    if cleaned.len() & 1 == 1 {
        return Err(err("hex dump has an odd number of digits"));
    }
    let bytes: Result<Vec<u8>, _> = (0..cleaned.len())
        .step_by(2)
        .map(|i| u8::from_str_radix(&cleaned[i..i + 2], 16))
        .collect();
    parse(&bytes.map_err(|_| err("invalid hex"))?)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Real descriptors captured from a USB DAC on 2026-12.
    const UAC2_SAMPLE: &str = include_str!("fixtures/uac2.hex");

    #[test]
    fn out_terminal_selects_playback_clock_even_with_capture_first() {
        // A read-only mic clock 9 and a microphone terminal before clock 1.
        let raw = UAC2_SAMPLE.replace(
            "08240a01",
            "08240a0901010000 1124020801020009010000000000000000 08240a01",
        );
        let info = parse_hex(&raw).unwrap();
        assert_eq!(info.clock_source_id, Some(1));
        assert!(info.clock_rate_writable);
        let req = crate::usb::control::get_current_rate_request(&info).unwrap();
        assert_eq!(req.index, 0x0101);
        let broken = raw.replace("0301010001", "030101007f");
        assert_eq!(parse_hex(&broken).unwrap().clock_source_id, None);
    }

    #[test]
    fn parses_the_real_uac2() {
        let i = parse_hex(UAC2_SAMPLE).unwrap();
        assert_eq!((i.vendor_id, i.product_id), (0x3302, 0x4325));
        assert_eq!(i.uac_version, 2);
        assert_eq!(i.audio_control_interface, 1);
        assert_eq!(i.clock_source_id, Some(1));
        assert!(i.clock_rate_writable);
        assert_eq!(i.feature_unit_id, Some(0x0A));
        // The UAC2_SAMPLE has volume on channel 1 and 2 individually, not on the master (0).
        assert!(i.has_hardware_volume);
        assert_eq!(i.volume_channels, vec![1, 2]);
        assert!(!i.has_hardware_mute);
        assert_eq!(i.alt_settings.len(), 4);
    }

    #[test]
    fn uac2_alt_settings_are_16_24_32_and_raw_dsd() {
        let i = parse_hex(UAC2_SAMPLE).unwrap();
        let shape: Vec<(u8, u8, u8, bool, bool)> = i
            .alt_settings
            .iter()
            .map(|a| {
                (
                    a.alt_setting,
                    a.subslot_bytes,
                    a.bit_resolution,
                    a.is_pcm,
                    a.is_raw_dsd,
                )
            })
            .collect();
        assert_eq!(
            shape,
            vec![
                (1, 2, 16, true, false),
                (2, 3, 24, true, false),
                (3, 4, 32, true, false),
                (4, 4, 32, false, true), // native DSD (raw data), not PCM
            ]
        );
    }

    #[test]
    fn uac2_endpoints_are_async_with_feedback() {
        let i = parse_hex(UAC2_SAMPLE).unwrap();
        for a in &i.alt_settings {
            assert_eq!(a.interface_number, 2);
            assert_eq!(a.channels, 2);
            assert_eq!(a.endpoint_address, 0x07);
            assert_eq!(a.max_packet_size, 776);
            assert_eq!(a.interval, 1);
            assert_eq!(a.sync, UsbSyncType::Async);
            assert_eq!(a.feedback_endpoint, Some(0x83));
            assert_eq!(a.feedback_max_packet, 4);
        }
    }

    #[test]
    fn hex_with_spaces_and_newlines_is_fine() {
        let spaced: String = UAC2_SAMPLE
            .chars()
            .filter(|c| c.is_ascii_hexdigit())
            .collect::<Vec<_>>()
            .chunks(2)
            .map(|c| c.iter().collect::<String>())
            .collect::<Vec<_>>()
            .join(" ");
        assert!(parse_hex(&spaced).is_ok());
    }

    #[test]
    fn garbage_never_panics() {
        assert!(parse(&[]).is_err());
        assert!(parse(&[0u8; 18]).is_err());
        assert!(parse_hex("zz").is_err());
        assert!(parse_hex("123").is_err());
        // every truncation and every single-byte corruption must be handled
        let bytes: Vec<u8> = {
            let c: String = UAC2_SAMPLE
                .chars()
                .filter(|c| c.is_ascii_hexdigit())
                .collect();
            (0..c.len())
                .step_by(2)
                .map(|i| u8::from_str_radix(&c[i..i + 2], 16).unwrap())
                .collect()
        };
        for n in 0..bytes.len() {
            let _ = parse(&bytes[..n]);
        }
        for i in 0..bytes.len() {
            let mut b = bytes.clone();
            b[i] ^= 0xFF;
            let _ = parse(&b);
            b[i] = 0;
            let _ = parse(&b);
        }
    }

    #[test]
    fn uac1_is_rejected_with_a_clear_message() {
        // flip the audio-control interface protocol 0x20 -> 0x00 (offset 67+7 = 74)
        let mut bytes: Vec<u8> = {
            let c: String = UAC2_SAMPLE
                .chars()
                .filter(|c| c.is_ascii_hexdigit())
                .collect();
            (0..c.len())
                .step_by(2)
                .map(|i| u8::from_str_radix(&c[i..i + 2], 16).unwrap())
                .collect()
        };
        assert_eq!(bytes[74], 0x20);
        bytes[74] = 0x00;
        let e = parse(&bytes).unwrap_err();
        assert!(e.to_string().contains("2.0"), "{e}");
    }
}
