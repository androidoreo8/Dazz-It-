//! Bounded edge scans on the analysis worker, never on the output thread.
use crate::decode::DecodeSession;

#[derive(uniffi::Record, Debug, Clone)]
pub struct MixEdges {
    pub trim_start_ms: u64,
    pub trim_end_ms: u64,
}

fn audible(samples: &[f32]) -> bool {
    // A peak guard protects quiet, short transients inside a 10 ms window.
    let energy: f32 = samples.iter().map(|v| v * v).sum();
    energy > 1e-7 * samples.len() as f32 || samples.iter().any(|v| v.abs() > 0.003)
}

fn scan(session: &mut DecodeSession) -> Option<MixEdges> {
    let format = session.format();
    let duration = format.duration_ms?;
    let hop = (format.sample_rate as usize / 100).max(1);
    let mut start = None;
    while session.position_ms() < duration.min(25_000) {
        let t = session.position_ms();
        let block = session.read_f32(hop).ok()?;
        if block.is_empty() {
            break;
        }
        if audible(&block) {
            start = Some(t.saturating_sub(40));
            break;
        }
    }
    let start = start?;
    let target = duration.saturating_sub(30_000);
    if target > session.position_ms() {
        let actual = session.seek_ms(target).ok()?;
        if actual.abs_diff(target) > 2_000 {
            return None;
        }
    }
    let mut end = None;
    while session.position_ms() < duration {
        let block = session.read_f32(hop).ok()?;
        if block.is_empty() {
            break;
        }
        if audible(&block) {
            end = Some(session.position_ms());
        }
    }
    let end = end?.saturating_add(80).min(duration);
    (end > start + 1000).then_some(MixEdges {
        trim_start_ms: start,
        trim_end_ms: end,
    })
}

/// Takes ownership of an independently opened file descriptor.
pub fn analyze_mix_edges(fd: i32) -> Option<MixEdges> {
    scan(&mut DecodeSession::open_fd(fd, None).ok()?)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn preserves_transients_but_rejects_the_noise_floor() {
        let mut block = [0.00001; 960];
        assert!(!audible(&block));
        block[300] = 0.005;
        assert!(audible(&block));
    }
}

/// Decode only a bounded prefix. Missing headers, truncated packets and silence
/// return no cue so playback can always fall back to the original start.
pub fn stream_intro(bytes: Vec<u8>) -> Option<u64> {
    use symphonia::core::io::MediaSourceStream;
    if bytes.is_empty() || bytes.len() > 512 * 1024 {
        return None;
    }
    let source = MediaSourceStream::new(Box::new(std::io::Cursor::new(bytes)), Default::default());
    let mut elapsed_us = 0u64;
    let mut first = None;
    visit_audio(source, 4096, |rate, channels, samples| {
        for window in samples.chunks((rate / 100) * channels) {
            if audible(window) {
                first = Some((elapsed_us / 1000).saturating_sub(60));
                return true;
            }
            elapsed_us += (window.len() / channels) as u64 * 1_000_000 / rate as u64;
            if elapsed_us >= 25_000_000 {
                return true;
            }
        }
        false
    })?;
    first
}

/// Shared packet decoder for isolated analysis. A visitor can stop the scan
/// by returning true. Clean EOF returns Some(false), errors return None.
pub(crate) fn visit_audio(
    source: symphonia::core::io::MediaSourceStream,
    packet_limit: usize,
    mut visit: impl FnMut(usize, usize, &[f32]) -> bool,
) -> Option<bool> {
    use symphonia::core::{audio::SampleBuffer, codecs::CODEC_TYPE_OPUS, probe::Hint};
    let mut reader = symphonia::default::get_probe()
        .format(
            &Hint::new(),
            source,
            &Default::default(),
            &Default::default(),
        )
        .ok()?
        .format;
    let track = reader.default_track()?;
    let id = track.id;
    let params = &track.codec_params;
    let mut opus = if params.codec == CODEC_TYPE_OPUS {
        Some(opus::Decoder::new(48000, opus::Channels::Stereo).ok()?)
    } else {
        None
    };
    let mut decoder = if opus.is_none() {
        Some(
            symphonia::default::get_codecs()
                .make(params, &Default::default())
                .ok()?,
        )
    } else {
        None
    };
    let mut pcm = vec![0.0f32; 5760 * 2];
    for _ in 0..packet_limit {
        let packet = match reader.next_packet() {
            Ok(packet) => packet,
            Err(symphonia::core::errors::Error::IoError(e))
                if e.kind() == std::io::ErrorKind::UnexpectedEof =>
            {
                return Some(false)
            }
            Err(_) => return None,
        };
        if packet.track_id() != id {
            continue;
        }
        let (rate, channels, samples) = if let Some(d) = opus.as_mut() {
            let frames = d.decode_float(&packet.data, &mut pcm, false).ok()?;
            (48000, 2, &pcm[..frames * 2])
        } else {
            let audio = decoder.as_mut()?.decode(&packet).ok()?;
            let spec = *audio.spec();
            let channels = spec.channels.count();
            if !(8000..=192000).contains(&spec.rate)
                || !(1..=8).contains(&channels)
                || audio.frames() > 65536
            {
                return None;
            }
            let mut out = SampleBuffer::<f32>::new(audio.frames() as u64, spec);
            out.copy_interleaved_ref(audio);
            pcm.clear();
            pcm.extend_from_slice(out.samples());
            (spec.rate as usize, channels, &pcm[..])
        };
        if visit(rate, channels, samples) {
            return Some(true);
        }
    }
    None
}

#[cfg(test)]
mod prefix_tests {
    use super::*;
    #[test]
    fn bounded_intro_keeps_attack_and_rejects_silence() {
        let mut wav = b"RIFF".to_vec();
        wav.extend(16036u32.to_le_bytes());
        wav.extend(b"WAVEfmt ");
        wav.extend(16u32.to_le_bytes());
        wav.extend([1, 0, 1, 0]);
        wav.extend(8000u32.to_le_bytes());
        wav.extend(16000u32.to_le_bytes());
        wav.extend([2, 0, 16, 0]);
        wav.extend(b"data");
        wav.extend(16000u32.to_le_bytes());
        wav.resize(16044, 0);
        assert_eq!(stream_intro(wav.clone()), None);
        wav[8045] = 64;
        // Windows restart at packet boundaries. The onset can be up to
        // one 10 ms window after its start, plus the 60 ms safety margin.
        assert!((430..=440).contains(&stream_intro(wav).unwrap()));
        assert_eq!(stream_intro(vec![0; 524289]), None);
    }
}
