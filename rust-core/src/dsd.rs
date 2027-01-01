//! Clean-room DSD container parsing (Sony DSF, Philips DSDIFF/.dff),
//! DoP v1.1 24-bit frame packing (0x05 / 0xFA alternating marker bytes),
//! and software DSD-to-PCM low-pass decimation.

use crate::api::{LocalCodec, PlayerError};

pub const DOP_MARKER_EVEN: u8 = 0x05;
pub const DOP_MARKER_ODD: u8 = 0xFA;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DsdContainerInfo {
    pub codec: LocalCodec,
    pub sample_rate: u32,
    pub channels: u8,
    pub bits_per_sample: u8,
    pub block_size_per_channel: u32,
    pub data_offset: u64,
    pub data_bytes: u64,
    pub sample_count_per_channel: u64,
    pub lsb_first: bool,
}

impl DsdContainerInfo {
    pub fn duration_ms(&self) -> u64 {
        if self.sample_rate == 0 {
            0
        } else {
            self.sample_count_per_channel.saturating_mul(1000) / self.sample_rate as u64
        }
    }

    pub fn dop_pcm_rate(&self) -> u32 {
        self.sample_rate / 16
    }

    pub fn dsd_multiplier_label(&self) -> &'static str {
        match self.sample_rate {
            2_822_400 => "DSD64",
            5_644_800 => "DSD128",
            11_289_600 => "DSD256",
            22_579_200 => "DSD512",
            _ => "DSD",
        }
    }
}

pub const fn bit_reverse_u8(b: u8) -> u8 {
    b.reverse_bits()
}

pub const fn dop_marker(is_odd_frame: bool) -> u8 {
    if is_odd_frame {
        DOP_MARKER_ODD
    } else {
        DOP_MARKER_EVEN
    }
}

/// Pack two chronological MSB-first DSD bytes (`b0` earlier, `b1` later) into
/// a 32-bit MSB-justified signed word carrying the 24-bit DoP payload:
/// `[31..24]=marker`, `[23..16]=b0`, `[15..8]=b1`, `[7..0]=0`.
#[inline]
pub const fn pack_dop_word_i32(b0_msb: u8, b1_msb: u8, marker: u8) -> i32 {
    ((marker as i32) << 24) | ((b0_msb as i32) << 16) | ((b1_msb as i32) << 8)
}

/// Pack a stereo block of DSD bytes into interleaved 32-bit MSB-justified DoP PCM words.
/// `left` and `right` must have even length (`2 * frames`).
/// Returns `(frames_written, next_odd_flag)`.
pub fn pack_dsd_stereo_to_dop_i32(
    left: &[u8],
    right: &[u8],
    lsb_first: bool,
    start_odd: bool,
    out_interleaved: &mut Vec<i32>,
) -> (usize, bool) {
    let pairs = left.len().min(right.len()) / 2;
    let mut odd = start_odd;
    out_interleaved.reserve(pairs * 2);
    for p in 0..pairs {
        let idx = p * 2;
        let l0 = if lsb_first {
            bit_reverse_u8(left[idx])
        } else {
            left[idx]
        };
        let l1 = if lsb_first {
            bit_reverse_u8(left[idx + 1])
        } else {
            left[idx + 1]
        };
        let r0 = if lsb_first {
            bit_reverse_u8(right[idx])
        } else {
            right[idx]
        };
        let r1 = if lsb_first {
            bit_reverse_u8(right[idx + 1])
        } else {
            right[idx + 1]
        };
        let marker = dop_marker(odd);
        out_interleaved.push(pack_dop_word_i32(l0, l1, marker));
        out_interleaved.push(pack_dop_word_i32(r0, r1, marker));
        odd = !odd;
    }
    (pairs, odd)
}

fn le_u32(b: &[u8], off: usize) -> u32 {
    u32::from_le_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]])
}

fn le_u64(b: &[u8], off: usize) -> u64 {
    u64::from_le_bytes([
        b[off],
        b[off + 1],
        b[off + 2],
        b[off + 3],
        b[off + 4],
        b[off + 5],
        b[off + 6],
        b[off + 7],
    ])
}

fn be_u16(b: &[u8], off: usize) -> u16 {
    u16::from_be_bytes([b[off], b[off + 1]])
}

fn be_u32(b: &[u8], off: usize) -> u32 {
    u32::from_be_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]])
}

fn be_u64(b: &[u8], off: usize) -> u64 {
    u64::from_be_bytes([
        b[off],
        b[off + 1],
        b[off + 2],
        b[off + 3],
        b[off + 4],
        b[off + 5],
        b[off + 6],
        b[off + 7],
    ])
}

fn err_decode(msg: impl Into<String>) -> PlayerError {
    PlayerError::Decode { msg: msg.into() }
}

/// Parse a DSF file header slice (typically the first 92+ bytes).
pub fn parse_dsf_header(bytes: &[u8]) -> Result<DsdContainerInfo, PlayerError> {
    if bytes.len() < 92 {
        return Err(err_decode("DSF header too short"));
    }
    if &bytes[0..4] != b"DSD " {
        return Err(err_decode("missing DSF 'DSD ' chunk"));
    }
    let dsd_chunk_size = le_u64(bytes, 4) as usize;
    if dsd_chunk_size < 28 || dsd_chunk_size > bytes.len() - 64 {
        return Err(err_decode("invalid DSF chunk size"));
    }

    let fmt_off = dsd_chunk_size;
    if &bytes[fmt_off..fmt_off + 4] != b"fmt " {
        return Err(err_decode("missing DSF 'fmt ' chunk"));
    }
    let fmt_size = le_u64(bytes, fmt_off + 4) as usize;
    if fmt_size < 52 || fmt_size > bytes.len() - fmt_off - 12 {
        return Err(err_decode("invalid DSF 'fmt ' size"));
    }
    let format_id = le_u32(bytes, fmt_off + 16);
    if format_id != 0 {
        return Err(err_decode(format!("unsupported DSF format id {format_id}")));
    }
    let channels = le_u32(bytes, fmt_off + 24);
    let sample_rate = le_u32(bytes, fmt_off + 28);
    let bits_per_sample = le_u32(bytes, fmt_off + 32);
    let sample_count = le_u64(bytes, fmt_off + 36);
    let block_size = le_u32(bytes, fmt_off + 44);
    if channels == 0 || channels > 8 || sample_rate == 0 || block_size == 0 {
        return Err(err_decode("invalid DSF audio parameters"));
    }
    if bits_per_sample != 1 && bits_per_sample != 8 {
        return Err(err_decode(format!(
            "unsupported DSF bits per sample {bits_per_sample}"
        )));
    }

    let data_off = fmt_off + fmt_size;
    if &bytes[data_off..data_off + 4] != b"data" {
        return Err(err_decode("missing DSF 'data' chunk"));
    }
    let data_chunk_size = le_u64(bytes, data_off + 4);
    let payload_offset = (data_off + 12) as u64;
    let payload_bytes = data_chunk_size.saturating_sub(12);

    Ok(DsdContainerInfo {
        codec: LocalCodec::Dsf,
        sample_rate,
        channels: channels as u8,
        bits_per_sample: bits_per_sample as u8,
        block_size_per_channel: block_size,
        data_offset: payload_offset,
        data_bytes: payload_bytes,
        sample_count_per_channel: sample_count,
        lsb_first: bits_per_sample == 1,
    })
}

/// Parse a DSDIFF (.dff) header slice containing 'FRM8', 'PROP', and the 'DSD ' chunk header.
pub fn parse_dff_header(bytes: &[u8]) -> Result<DsdContainerInfo, PlayerError> {
    if bytes.len() < 16 || &bytes[0..4] != b"FRM8" || &bytes[12..16] != b"DSD " {
        return Err(err_decode("not a valid DSDIFF (.dff) file"));
    }
    let mut pos = 16usize;
    let mut sample_rate = 0u32;
    let mut channels = 0u8;
    let mut compressed_dst = false;
    let mut data_offset: Option<u64> = None;
    let mut data_bytes = 0u64;

    while pos + 12 <= bytes.len() {
        let id = &bytes[pos..pos + 4];
        let ck_size = be_u64(bytes, pos + 4);
        let body_start = pos + 12;
        if id == b"DSD " {
            data_offset = Some(body_start as u64);
            data_bytes = ck_size;
            break;
        }
        if ck_size > (bytes.len() - body_start) as u64 {
            break;
        }
        let padded_size = (ck_size + (ck_size & 1)) as usize;
        if body_start + padded_size > bytes.len() {
            break;
        }
        if id == b"PROP" && ck_size >= 4 && &bytes[body_start..body_start + 4] == b"SND " {
            let mut p = body_start + 4;
            let end = body_start + ck_size as usize;
            while p + 12 <= end {
                let sid = &bytes[p..p + 4];
                let ssize = usize::try_from(be_u64(bytes, p + 4))
                    .map_err(|_| err_decode("Invalid chunk size"))?;
                let sbody = p + 12;
                if ssize > end - sbody {
                    break;
                }
                if sid == b"FS  " && ssize >= 4 {
                    sample_rate = be_u32(bytes, sbody);
                } else if sid == b"CHNL" && ssize >= 2 {
                    channels = be_u16(bytes, sbody) as u8;
                } else if sid == b"CMPR" && ssize >= 4 && &bytes[sbody..sbody + 4] == b"DST " {
                    compressed_dst = true;
                }
                p = sbody + ssize + (ssize & 1);
            }
        }
        pos = body_start + padded_size;
    }

    if compressed_dst {
        return Err(err_decode("DST-compressed DSDIFF is not supported"));
    }
    let off = data_offset.ok_or_else(|| err_decode("missing DSDIFF 'DSD ' payload chunk"))?;
    if sample_rate == 0 || channels == 0 {
        return Err(err_decode("missing sample rate or channel count in DSDIFF"));
    }
    let sample_count_per_channel = (data_bytes / channels as u64).saturating_mul(8);
    Ok(DsdContainerInfo {
        codec: LocalCodec::Dff,
        sample_rate,
        channels,
        bits_per_sample: 1,
        block_size_per_channel: 1,
        data_offset: off,
        data_bytes,
        sample_count_per_channel,
        lsb_first: false,
    })
}

/// Simple 1-bit DSD to PCM f32 low-pass decimator (boxcar/CIC + smoothing stage)
/// scaled to SACD -6 dBFS reference headroom (`0.5` max full-scale).
pub fn decimate_dsd_msb_bytes_to_f32(msb_bytes: &[u8], decim_bytes: usize) -> Vec<f32> {
    let step = decim_bytes.max(1);
    let mut out = Vec::with_capacity(msb_bytes.len() / step);
    let norm = 0.5f32 / (step * 8) as f32;
    for chunk in msb_bytes.chunks_exact(step) {
        let mut ones = 0i32;
        for &b in chunk {
            ones += b.count_ones() as i32;
        }
        let total_bits = (step * 8) as i32;
        let bipolar = ones * 2 - total_bits;
        out.push(bipolar as f32 * norm);
    }
    out
}

/// Raw USB DSD_U32_BE uses four chronological MSB-first bytes per channel.
/// The transport writes little-endian words, so preserve byte order here.
#[cfg(any(target_os = "linux", target_os = "android"))]
pub(crate) fn raw_stereo(left: &[u8], right: &[u8]) -> Vec<i32> {
    let mut words = Vec::with_capacity(left.len() / 2);
    for (l, r) in left.as_chunks::<4>().0.iter().zip(right.as_chunks::<4>().0) {
        words.push(i32::from_le_bytes(*l));
        words.push(i32::from_le_bytes(*r));
    }
    words
}
#[cfg(test)]
mod tests {
    use super::*;

    fn build_valid_dsf_header(
        sample_rate: u32,
        channels: u32,
        sample_count: u64,
        bits: u32,
    ) -> Vec<u8> {
        let mut buf = Vec::new();
        buf.extend_from_slice(b"DSD ");
        buf.extend_from_slice(&28u64.to_le_bytes());
        buf.extend_from_slice(&(92u64 + 8192).to_le_bytes());
        buf.extend_from_slice(&0u64.to_le_bytes());

        buf.extend_from_slice(b"fmt ");
        buf.extend_from_slice(&52u64.to_le_bytes());
        buf.extend_from_slice(&1u32.to_le_bytes());
        buf.extend_from_slice(&0u32.to_le_bytes());
        buf.extend_from_slice(&channels.to_le_bytes());
        buf.extend_from_slice(&channels.to_le_bytes());
        buf.extend_from_slice(&sample_rate.to_le_bytes());
        buf.extend_from_slice(&bits.to_le_bytes());
        buf.extend_from_slice(&sample_count.to_le_bytes());
        buf.extend_from_slice(&4096u32.to_le_bytes());
        buf.extend_from_slice(&0u32.to_le_bytes());

        buf.extend_from_slice(b"data");
        buf.extend_from_slice(&(12u64 + 8192).to_le_bytes());
        buf
    }

    fn build_valid_dff_header(
        sample_rate: u32,
        channels: u16,
        payload_bytes: u64,
        dst: bool,
    ) -> Vec<u8> {
        let mut prop_body = Vec::new();
        prop_body.extend_from_slice(b"SND ");
        prop_body.extend_from_slice(b"FS  ");
        prop_body.extend_from_slice(&4u64.to_be_bytes());
        prop_body.extend_from_slice(&sample_rate.to_be_bytes());

        prop_body.extend_from_slice(b"CHNL");
        let ch_len = 2u64 + 4u64 * channels as u64;
        prop_body.extend_from_slice(&ch_len.to_be_bytes());
        prop_body.extend_from_slice(&channels.to_be_bytes());
        for _ in 0..channels {
            prop_body.extend_from_slice(b"SLFT");
        }

        prop_body.extend_from_slice(b"CMPR");
        prop_body.extend_from_slice(&4u64.to_be_bytes());
        prop_body.extend_from_slice(if dst { b"DST " } else { b"DSD " });

        let mut buf = Vec::new();
        buf.extend_from_slice(b"FRM8");
        buf.extend_from_slice(
            &(4u64 + 12 + prop_body.len() as u64 + 12 + payload_bytes).to_be_bytes(),
        );
        buf.extend_from_slice(b"DSD ");
        buf.extend_from_slice(b"PROP");
        buf.extend_from_slice(&(prop_body.len() as u64).to_be_bytes());
        buf.extend_from_slice(&prop_body);
        buf.extend_from_slice(b"DSD ");
        buf.extend_from_slice(&payload_bytes.to_be_bytes());
        buf
    }

    #[test]
    fn lyric_clip_dsd_formats_match() {
        use crate::api::lyric_audio::dsd_clip;
        use std::io::Cursor;
        for hz in [2_822_400, 5_644_800, 11_289_600, 22_579_200] {
            let mut dsf = build_valid_dsf_header(hz, 2, 32768, 1);
            let mut dff = build_valid_dff_header(hz, 2, 8192, false);
            dsf.extend([0x1f; 4096]);
            dsf.extend([0x03; 4096]);
            dff.extend([0xf8, 0xc0].repeat(4096));
            let pcm = dsd_clip(Cursor::new(dsf), 0, 1).unwrap();
            assert_eq!(pcm.len(), 192);
            assert!(pcm.iter().any(|&b| b != 0));
            assert_eq!(pcm, dsd_clip(Cursor::new(dff), 0, 1).unwrap());
        }
        let dst = build_valid_dff_header(2_822_400, 2, 8192, true);
        assert!(dsd_clip(Cursor::new(dst), 0, 1).is_err());
    }

    #[test]
    fn lyric_clip_seeks_across_dsf_blocks() {
        use crate::api::lyric_audio::dsd_clip;
        use std::io::Cursor;
        let mut dsf = build_valid_dsf_header(2_822_400, 2, 65536, 8);
        dsf[84..92].copy_from_slice(&(12u64 + 16384).to_le_bytes());
        let mut dff = build_valid_dff_header(2_822_400, 2, 16384, false);
        for (left, right) in [(0xff, 0), (0, 0xff)] {
            dsf.extend([left; 4096]);
            dsf.extend([right; 4096]);
            dff.extend([left, right].repeat(4096));
        }
        let pcm = dsd_clip(Cursor::new(dsf), 10, 5).unwrap();
        assert_eq!(pcm, dsd_clip(Cursor::new(dff), 10, 5).unwrap());
        assert_eq!(pcm.len(), 5 * 48 * 4);
        assert!(i16::from_le_bytes([pcm[160], pcm[161]]) > 0);
        assert!(i16::from_le_bytes([pcm[800], pcm[801]]) < 0);
    }

    #[test]
    fn parses_valid_dsf_and_dff_headers() {
        let dsf = build_valid_dsf_header(2_822_400, 2, 2_822_400 * 3, 1);
        let parsed_dsf = parse_dsf_header(&dsf).unwrap();
        assert_eq!(parsed_dsf.codec, LocalCodec::Dsf);
        assert_eq!(parsed_dsf.sample_rate, 2_822_400);
        assert_eq!(parsed_dsf.dop_pcm_rate(), 176_400);
        assert_eq!(parsed_dsf.duration_ms(), 3000);
        assert!(parsed_dsf.lsb_first);

        let dff = build_valid_dff_header(5_644_800, 2, 5_644_800 * 2 / 8, false);
        let parsed_dff = parse_dff_header(&dff).unwrap();
        assert_eq!(parsed_dff.codec, LocalCodec::Dff);
        assert_eq!(parsed_dff.sample_rate, 5_644_800);
        assert_eq!(parsed_dff.dop_pcm_rate(), 352_800);
        assert_eq!(parsed_dff.duration_ms(), 1000);
        assert!(!parsed_dff.lsb_first);

        let dst_dff = build_valid_dff_header(2_822_400, 2, 1024, true);
        assert!(parse_dff_header(&dst_dff).is_err());
    }

    #[test]
    fn packs_dop_with_alternating_05_fa_markers_and_bit_order() {
        // LSB-first byte 0x01 has chronological bits [1,0,0,0,0,0,0,0] -> MSB-first 0x80
        let left = [0x01u8, 0x02u8, 0x04u8, 0x08u8];
        let right = [0x80u8, 0x40u8, 0x20u8, 0x10u8];
        let mut out = Vec::new();
        let (frames, next_odd) = pack_dsd_stereo_to_dop_i32(&left, &right, true, false, &mut out);
        assert_eq!(frames, 2);
        assert!(!next_odd);
        assert_eq!(out[0], pack_dop_word_i32(0x80, 0x40, DOP_MARKER_EVEN));
        assert_eq!(out[1], pack_dop_word_i32(0x01, 0x02, DOP_MARKER_EVEN));
        assert_eq!(out[2], pack_dop_word_i32(0x20, 0x10, DOP_MARKER_ODD));
        assert_eq!(out[3], pack_dop_word_i32(0x04, 0x08, DOP_MARKER_ODD));
    }

    #[test]
    fn decimate_alternating_dsd_silence_produces_zero_dc() {
        let silence = vec![0x55u8; 64];
        let pcm = decimate_dsd_msb_bytes_to_f32(&silence, 4);
        assert_eq!(pcm.len(), 16);
        assert!(pcm.iter().all(|&s| s.abs() < 1e-6));
    }
}
