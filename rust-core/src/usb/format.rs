//! Choosing which USB alternate setting (bit depth) carries a given source.

use crate::api::{UsbAudioAltSetting, UsbDacInfo};

/// Pick the PCM alternate setting for a source with `source_bits` significant bits
/// and `channels` channels.
///
/// Bit-exact rule: the DAC format must hold at least `source_bits` bits, so no
/// sample value is ever cut. A 16-bit source in a 24- or 32-bit slot is fine
/// (the extra bits are zeros). Among valid choices the smallest wins, to save
/// USB bandwidth.
pub fn select_pcm_alt(
    info: &UsbDacInfo,
    source_bits: u8,
    channels: u8,
) -> Option<&UsbAudioAltSetting> {
    info.alt_settings
        .iter()
        .filter(|a| a.is_pcm && !a.is_raw_dsd)
        .filter(|a| a.channels == channels && a.bit_resolution >= source_bits)
        .min_by_key(|a| (a.bit_resolution, a.subslot_bytes))
}

/// The native-DSD alternate setting, if the DAC has one.
pub fn select_dsd_alt(info: &UsbDacInfo, channels: u8) -> Option<&UsbAudioAltSetting> {
    info.alt_settings
        .iter()
        .find(|a| a.is_raw_dsd && a.channels == channels)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::usb::descriptors::parse_hex;

    fn tp65() -> UsbDacInfo {
        parse_hex(include_str!("fixtures/tp65.hex")).unwrap()
    }

    #[test]
    fn each_bit_depth_picks_the_matching_alt() {
        let info = tp65();
        assert_eq!(select_pcm_alt(&info, 16, 2).unwrap().alt_setting, 1);
        assert_eq!(select_pcm_alt(&info, 24, 2).unwrap().alt_setting, 2);
        assert_eq!(select_pcm_alt(&info, 32, 2).unwrap().alt_setting, 3);
    }

    #[test]
    fn odd_depths_round_up_never_down() {
        let info = tp65();
        assert_eq!(select_pcm_alt(&info, 8, 2).unwrap().alt_setting, 1);
        assert_eq!(select_pcm_alt(&info, 20, 2).unwrap().alt_setting, 2);
        assert_eq!(select_pcm_alt(&info, 17, 2).unwrap().alt_setting, 2);
    }

    #[test]
    fn impossible_requests_return_none() {
        let info = tp65();
        assert!(select_pcm_alt(&info, 33, 2).is_none());
        assert!(select_pcm_alt(&info, 16, 6).is_none());
    }

    #[test]
    fn dsd_alt_is_never_chosen_for_pcm_and_vice_versa() {
        let info = tp65();
        assert_eq!(select_dsd_alt(&info, 2).unwrap().alt_setting, 4);
        assert!(select_pcm_alt(&info, 32, 2).unwrap().alt_setting != 4);
        assert!(select_dsd_alt(&info, 6).is_none());
    }
}
