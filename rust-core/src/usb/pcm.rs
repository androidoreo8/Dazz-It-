//! Packing decoded samples into USB audio slots, bit-exactly.
//!
//! Dazzit's internal PCM is `i32`, MSB-justified: an N-bit sample `x` is stored
//! as `x << (32 - N)`. A 16-bit sample, a 24-bit sample and a 32-bit sample all
//! use the same scale, and sending any of them into a wider slot only appends
//! zero bits. Nothing is ever rounded, dithered or scaled here.

/// N-bit sample (right-aligned, signed) -> internal MSB-justified form.
pub fn justify(sample: i32, bits: u8) -> i32 {
    debug_assert!((1..=32).contains(&bits));
    sample.wrapping_shl(32 - bits as u32)
}

/// Internal MSB-justified form -> N-bit sample (right-aligned, signed).
pub fn unjustify(sample: i32, bits: u8) -> i32 {
    debug_assert!((1..=32).contains(&bits));
    sample >> (32 - bits as u32)
}

/// Append `samples` to `out` using slots of `slot_bytes` (2, 3 or 4) bytes,
/// little-endian. Returns false (and writes nothing) for an unsupported size.
pub fn pack(samples: &[i32], slot_bytes: u8, out: &mut Vec<u8>) -> bool {
    match slot_bytes {
        2 => {
            out.reserve(samples.len() * 2);
            for &s in samples {
                out.extend_from_slice(&((s >> 16) as i16).to_le_bytes());
            }
        }
        3 => {
            out.reserve(samples.len() * 3);
            for &s in samples {
                let b = s.to_le_bytes(); // b[3] is the most significant byte
                out.extend_from_slice(&[b[1], b[2], b[3]]);
            }
        }
        4 => {
            out.reserve(samples.len() * 4);
            for &s in samples {
                out.extend_from_slice(&s.to_le_bytes());
            }
        }
        _ => return false,
    }
    true
}

/// Inverse of `pack` (used by tests and by the receiver side later).
pub fn unpack(bytes: &[u8], slot_bytes: u8) -> Option<Vec<i32>> {
    let n = slot_bytes as usize;
    if !(2..=4).contains(&n) || !bytes.len().is_multiple_of(n) {
        return None;
    }
    Some(
        bytes
            .chunks_exact(n)
            .map(|c| {
                let mut b = [0u8; 4];
                b[4 - n..].copy_from_slice(c);
                i32::from_le_bytes(b)
            })
            .collect(),
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn justify_round_trips_for_every_depth() {
        for bits in [8u8, 16, 20, 24, 32] {
            let max = if bits == 32 {
                i32::MAX
            } else {
                (1i32 << (bits - 1)) - 1
            };
            let min = if bits == 32 {
                i32::MIN
            } else {
                -(1i32 << (bits - 1))
            };
            for v in [min, min + 1, -1, 0, 1, max - 1, max] {
                assert_eq!(
                    unjustify(justify(v, bits), bits),
                    v,
                    "bits {bits} value {v}"
                );
            }
        }
    }

    #[test]
    fn every_16_bit_value_survives_every_slot_size() {
        let all: Vec<i32> = (i16::MIN..=i16::MAX)
            .map(|v| justify(v as i32, 16))
            .collect();
        for slot in [2u8, 3, 4] {
            let mut bytes = Vec::new();
            assert!(pack(&all, slot, &mut bytes));
            assert_eq!(bytes.len(), all.len() * slot as usize);
            let back = unpack(&bytes, slot).unwrap();
            assert_eq!(back, all, "slot {slot}");
            // and the 16-bit values come back exactly
            for (b, v) in back.iter().zip(i16::MIN..=i16::MAX) {
                assert_eq!(unjustify(*b, 16), v as i32);
            }
        }
    }

    #[test]
    fn a_24_bit_sample_fits_3_and_4_byte_slots_exactly() {
        let samples: Vec<i32> = [-8_388_608, -1, 0, 1, 8_388_607, 123_456, -654_321]
            .iter()
            .map(|&v| justify(v, 24))
            .collect();
        for slot in [3u8, 4] {
            let mut bytes = Vec::new();
            assert!(pack(&samples, slot, &mut bytes));
            let back = unpack(&bytes, slot).unwrap();
            assert_eq!(back, samples);
        }
    }

    #[test]
    fn byte_layout_is_little_endian_msb_justified() {
        // 24-bit sample 0x123456 in a 3-byte slot -> 56 34 12
        let mut b = Vec::new();
        pack(&[justify(0x123456, 24)], 3, &mut b);
        assert_eq!(b, vec![0x56, 0x34, 0x12]);
        // the same value in a 4-byte slot has a zero low byte
        let mut b = Vec::new();
        pack(&[justify(0x123456, 24)], 4, &mut b);
        assert_eq!(b, vec![0x00, 0x56, 0x34, 0x12]);
        // 16-bit 0x7FFF in a 3-byte slot has a zero low byte
        let mut b = Vec::new();
        pack(&[justify(0x7FFF, 16)], 3, &mut b);
        assert_eq!(b, vec![0x00, 0xFF, 0x7F]);
    }

    #[test]
    fn bad_slot_sizes_and_lengths_are_rejected() {
        let mut b = Vec::new();
        assert!(!pack(&[1], 1, &mut b));
        assert!(!pack(&[1], 5, &mut b));
        assert!(b.is_empty());
        assert!(unpack(&[1, 2, 3], 2).is_none());
        assert!(unpack(&[1, 2], 5).is_none());
    }
}
