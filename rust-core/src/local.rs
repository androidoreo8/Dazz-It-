//! Isolated direct USB test. No mixer, effects, gain or sample-rate converter.
use crate::api::{LocalCheck, PlayerError};
use std::{fs::File, sync::atomic::Ordering, time::Duration};
use symphonia::core::{
    audio::SampleBuffer, codecs::*, errors::Error, io::MediaSourceStream, probe::Hint,
};
fn error(e: impl std::fmt::Display) -> PlayerError {
    PlayerError::Decode { msg: e.to_string() }
}

struct Track {
    reader: Box<dyn symphonia::core::formats::FormatReader>,
    decoder: Box<dyn Decoder>,
    id: u32,
    rate: u32,
    bits: u8,
    channels: u8,
    expected: Option<u64>,
}
impl Track {
    fn open(path: String) -> Result<Self, PlayerError> {
        let input = MediaSourceStream::new(
            Box::new(File::open(&path).map_err(error)?),
            Default::default(),
        );
        let reader = symphonia::default::get_probe()
            .format(
                &Hint::new(),
                input,
                &Default::default(),
                &Default::default(),
            )
            .map_err(error)?
            .format;
        let track = reader
            .default_track()
            .ok_or_else(|| error("Missing audio track"))?;
        let p = &track.codec_params;
        if !matches!(
            p.codec,
            CODEC_TYPE_FLAC
                | CODEC_TYPE_ALAC
                | CODEC_TYPE_PCM_S16LE
                | CODEC_TYPE_PCM_S24LE
                | CODEC_TYPE_PCM_S32LE
        ) {
            return Err(error("Choose FLAC, ALAC or integer WAV"));
        }
        let decoder = symphonia::default::get_codecs()
            .make(p, &Default::default())
            .map_err(error)?;
        let params = decoder.codec_params();
        let bits = params.bits_per_sample.or(p.bits_per_sample).unwrap_or(0);
        let rate = params.sample_rate.unwrap_or(0);
        let channels = params.channels.map_or(0, |c| c.count());
        // ALACSpecificConfig stores depth and channel count in the magic cookie.
        let (bits, channels) = if p.codec == CODEC_TYPE_ALAC {
            let cookie = p
                .extra_data
                .as_deref()
                .filter(|v| v.len() >= 24)
                .ok_or_else(|| error("Missing ALAC configuration"))?;
            (u32::from(cookie[5]), usize::from(cookie[9]))
        } else {
            (bits, channels)
        };
        if !matches!(bits, 16 | 24 | 32) || channels != 2 || !(8000..=768000).contains(&rate) {
            return Err(error(
                "Requires stereo 16/24/32-bit PCM with a known sample rate",
            ));
        }
        Ok(Self {
            id: track.id,
            rate,
            bits: bits as u8,
            channels: channels as u8,
            expected: p.n_frames,
            reader,
            decoder,
        })
    }
    fn next(&mut self) -> Result<Option<Vec<i32>>, PlayerError> {
        loop {
            let packet = match self.reader.next_packet() {
                Ok(p) => p,
                Err(Error::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => {
                    return Ok(None)
                }
                Err(e) => return Err(error(e)),
            };
            if packet.track_id() != self.id {
                continue;
            }
            let audio = self.decoder.decode(&packet).map_err(error)?;
            if audio.spec().rate != self.rate
                || audio.spec().channels.count() != self.channels as usize
            {
                return Err(error("Format changed during playback"));
            }
            let mut samples = SampleBuffer::<i32>::new(audio.capacity() as u64, *audio.spec());
            samples.copy_interleaved_ref(audio);
            if !samples.samples().is_empty() {
                return Ok(Some(samples.samples().to_vec()));
            }
        }
    }
}

// Independently form the expected wire bytes, rejecting precision loss.
fn reference(samples: &[i32], slot: usize, crc: &mut crc32fast::Hasher) -> Result<(), PlayerError> {
    if !(2..=4).contains(&slot) {
        return Err(error("Unsupported USB slot"));
    }
    let mut bytes = Vec::with_capacity(samples.len() * slot);
    for sample in samples {
        let le = sample.to_le_bytes();
        if le[..4 - slot].iter().any(|b| *b != 0) {
            return Err(error("USB slot would truncate PCM"));
        }
        bytes.extend_from_slice(&le[4 - slot..]);
    }
    crc.update(&bytes);
    Ok(())
}

#[cfg(any(target_os = "linux", target_os = "android"))]
pub fn play(
    session: &LocalCheck,
    path: String,
    fd: i32,
    raw: Vec<u8>,
) -> Result<String, PlayerError> {
    use crate::usb::{descriptors, format, usbfs};
    let mut track = Track::open(path)?;
    let info = descriptors::parse(&raw)?;
    let alt = format::select_pcm_alt(&info, track.bits, track.channels)
        .ok_or_else(|| error("No lossless USB format"))?;
    let mut block = track.next()?.ok_or_else(|| error("Empty track"))?;
    let mut reference_crc = crc32fast::Hasher::new();
    let mut count = 0u64;
    if session.stop.load(Ordering::Acquire) {
        return Err(error("Stopped"));
    }
    let stream = usbfs::start_pcm_stream(fd, &raw, track.rate, track.bits, track.channels, true)?;
    let feed = (|| -> Result<(), PlayerError> {
        loop {
            reference(&block, alt.subslot_bytes as usize, &mut reference_crc)?;
            count += block.len() as u64 / 2;
            let mut remaining = &block[..];
            while !remaining.is_empty() {
                if session.stop.load(Ordering::Acquire) {
                    return Err(error("Stopped"));
                }
                if stream.finished() {
                    return Err(error("USB output ended early"));
                }
                let n = stream.push_pcm_i32(remaining);
                if n == 0 {
                    std::thread::sleep(Duration::from_millis(2))
                }
                remaining = &remaining[n..];
            }
            match track.next()? {
                Some(b) => block = b,
                None => break,
            }
        }
        Ok(())
    })();
    if feed.is_err() {
        stream.stop()
    }
    let (stats, underruns) = stream.finish()?;
    feed?;
    let integrity = stats.frames_sent == count && stats.pcm_crc == reference_crc.finalize();
    let complete = track.expected == Some(count);
    let feedback_ok = alt.feedback_endpoint.is_none() || stats.feedback_count > 0;
    let pass = integrity
        && feedback_ok
        && complete
        && stats.packet_errors == 0
        && underruns == 0
        && stats.urbs_completed == stats.urbs_submitted;
    let result = if pass { "passed" } else { "inconclusive" };
    let checksum = if integrity { "matched" } else { "mismatch" };
    let length = if complete {
        "length confirmed"
    } else {
        "length unconfirmed"
    };
    Ok(format!(
        "Software check {result}\\n{} Hz source and initial DAC clock · {} bit · DSP off · No resampling\\nDecoded PCM → USB CRC32 {checksum} · {count} frames · {length}\\n{} packet errors · {underruns} underruns · {} feedback reports\\nDAC output unverified. Digital capture required.",
        track.rate, track.bits, stats.packet_errors, stats.feedback_count
    ))
}
#[cfg(not(any(target_os = "linux", target_os = "android")))]
pub fn play(_: &LocalCheck, _: String, _: i32, _: Vec<u8>) -> Result<String, PlayerError> {
    Err(error("Requires USB on Android or Linux"))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn lossless_formats_match_and_round_trip() {
        let mut expected = None;
        for ext in ["wav", "flac", "m4a"] {
            let path = format!("{}/tests/audio/tiny.{ext}", env!("CARGO_MANIFEST_DIR"));
            let mut track = Track::open(path).unwrap();
            let mut pcm = vec![];
            while let Some(b) = track.next().unwrap() {
                pcm.extend(b)
            }
            assert_eq!(track.expected, Some(882), "{ext}");
            assert_eq!(pcm.len(), 1764);
            assert_eq!(track.bits, 16);
            assert!(pcm.iter().any(|s| *s != 0));
            assert_eq!(&pcm, expected.get_or_insert_with(|| pcm.clone()));
            for width in 2..=4 {
                let mut crc = crc32fast::Hasher::new();
                reference(&pcm, width, &mut crc).unwrap();
                let mut wire = vec![];
                crate::usb::pcm::pack(&pcm, width as u8, &mut wire);
                let digest = crc.finalize();
                assert_eq!(digest, crc32fast::hash(&wire));
                wire[0] ^= 1;
                assert_ne!(digest, crc32fast::hash(&wire));
            }
        }
        assert!(reference(&[1], 3, &mut crc32fast::Hasher::new()).is_err());
    }
}
