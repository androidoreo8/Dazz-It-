use crate::api::PlayerError;

/// PCM width is 2/3/4 bytes for signed integer PCM or zero for float32.
pub fn stereo(pcm: &[u8], width: u8, channels: u8) -> Result<Vec<u8>, PlayerError> {
    let slot = if width == 0 { 4 } else { usize::from(width) };
    if !matches!(width, 0 | 2..=4)
        || !matches!(channels, 1 | 2)
        || !pcm.len().is_multiple_of(slot * usize::from(channels))
    {
        return Err(PlayerError::Decode {
            msg: "Invalid player PCM".into(),
        });
    }
    let mut out = Vec::with_capacity(pcm.len() / slot * 6 / usize::from(channels));
    for sample in pcm.chunks_exact(slot) {
        let packed = match width {
            0 => {
                let value = f32::from_le_bytes(sample.try_into().unwrap());
                ((value * 8388608.0).round().clamp(-8388608.0, 8388607.0) as i32).to_le_bytes()
            }
            2 => [0, sample[0], sample[1], 0],
            3 => [sample[0], sample[1], sample[2], 0],
            _ => [sample[1], sample[2], sample[3], 0],
        };
        out.extend_from_slice(&packed[..3]);
        if channels == 1 {
            out.extend_from_slice(&packed[..3]);
        }
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mono_and_stereo_preserve_sign_and_order() {
        assert_eq!(stereo(&[0, 128], 2, 1).unwrap(), [0, 0, 128, 0, 0, 128]);
        let stereo24 = [1, 2, 3, 4, 5, 6];
        assert_eq!(stereo(&stereo24, 3, 2).unwrap(), stereo24);
        assert_eq!(stereo(&[0, 1, 2, 3, 0, 4, 5, 6], 4, 2).unwrap(), stereo24);
    }

    #[test]
    fn float_saturates_and_incomplete_frames_fail() {
        let bytes = [(-2.0_f32).to_le_bytes(), 1.0_f32.to_le_bytes()].concat();
        assert_eq!(stereo(&bytes, 0, 2).unwrap(), [0, 0, 128, 255, 255, 127]);
        assert!(stereo(&[0; 5], 3, 2).is_err());
        assert!(stereo(&[], 2, 0).is_err());
    }
}
