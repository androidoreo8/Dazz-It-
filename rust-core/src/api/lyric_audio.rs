//! Offline export only. Use the existing stream decoder and DSD low-pass filter.
use super::{dsd_filter::DsdFilter, LocalCodec, PlayerError};
use crate::{decode::DecodeSession, dsd};
use std::io::{Read, Seek, SeekFrom};

fn io(e: std::io::Error) -> PlayerError {
    PlayerError::Io { msg: e.to_string() }
}

fn invalid() -> PlayerError {
    PlayerError::Decode {
        msg: "Invalid or unsupported lyric audio range".into(),
    }
}

#[cfg(unix)]
pub(super) fn read_clip(
    mut file: std::fs::File,
    start: u64,
    duration: u64,
) -> Result<Vec<u8>, PlayerError> {
    let mut magic = [0; 4];
    file.read_exact(&mut magic).map_err(io)?;
    file.rewind().map_err(io)?;
    if matches!(&magic, b"DSD " | b"FRM8") {
        return dsd_clip(file, start, duration);
    }
    DecodeSession::from_source(Box::new(file), None)?.lyric_clip_pcm(start, duration)
}

pub(crate) fn dsd_clip(
    mut file: impl Read + Seek,
    start: u64,
    duration: u64,
) -> Result<Vec<u8>, PlayerError> {
    if !(1..=10_000).contains(&duration) {
        return Err(invalid());
    }
    let mut header = Vec::new();
    file.by_ref()
        .take(256 * 1024)
        .read_to_end(&mut header)
        .map_err(io)?;
    let info = if header.starts_with(b"DSD ") {
        dsd::parse_dsf_header(&header)?
    } else {
        dsd::parse_dff_header(&header)?
    };
    let filter = DsdFilter::new(info.sample_rate, info.channels)?;
    let channels = usize::from(info.channels);
    let step = u64::from(info.sample_rate / filter.output_rate() / 8);
    let block = u64::from(info.block_size_per_channel);
    if !(1..=65536).contains(&block)
        || info
            .data_offset
            .checked_add(info.data_bytes)
            .is_none_or(|end| end > file.seek(SeekFrom::End(0)).unwrap_or(0))
    {
        return Err(invalid());
    }
    let mut pos = start
        .checked_mul(u64::from(info.sample_rate))
        .ok_or_else(invalid)?
        / 8000;
    let limit = (info.sample_count_per_channel / 8)
        .min(info.data_bytes / channels as u64)
        .min(pos + duration * u64::from(info.sample_rate) / 8000);
    DecodeSession::clip_stereo(filter.output_rate(), channels, duration, |out| {
        let frames = ((limit.saturating_sub(pos) / step) as usize).min(out.len() / channels);
        if frames == 0 {
            return Ok(0);
        }
        let count = frames * step as usize;
        let mut planes = vec![vec![0u8; count]; channels];
        if info.codec == LocalCodec::Dsf {
            // DSF stores a whole block per channel, including a padded last block.
            let mut done = 0;
            while done < count {
                let at = pos + done as u64;
                let n = (count - done).min((block - at % block) as usize);
                for (ch, plane) in planes.iter_mut().enumerate() {
                    let offset = (at / block * channels as u64 + ch as u64) * block + at % block;
                    if offset + n as u64 > info.data_bytes {
                        return Err(invalid());
                    }
                    file.seek(SeekFrom::Start(info.data_offset + offset))
                        .map_err(io)?;
                    file.read_exact(&mut plane[done..done + n]).map_err(io)?;
                }
                done += n;
            }
            if info.lsb_first {
                for byte in planes.iter_mut().flatten() {
                    *byte = byte.reverse_bits();
                }
            }
        } else {
            let mut raw = vec![0; count * channels];
            file.seek(SeekFrom::Start(info.data_offset + pos * channels as u64))
                .map_err(io)?;
            file.read_exact(&mut raw).map_err(io)?;
            for (i, chunk) in raw.chunks_exact(channels).enumerate() {
                for (plane, byte) in planes.iter_mut().zip(chunk) {
                    plane[i] = *byte;
                }
            }
        }
        pos += count as u64;
        let pcm = filter.convert(planes)?;
        for (dst, value) in out.iter_mut().zip(pcm.as_chunks::<4>().0) {
            *dst = f32::from_le_bytes(*value);
        }
        Ok(frames)
    })
}
