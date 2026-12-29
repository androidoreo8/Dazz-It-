//! Isolated direct USB test. No mixer, effects, gain or sample-rate converter.
use crate::api::{LocalCheck, PlayerError};
#[cfg(any(test, target_os = "linux", target_os = "android"))]
use std::fs::File;
#[cfg(any(test, target_os = "linux", target_os = "android"))]
use symphonia::core::{audio::SampleBuffer, codecs::Decoder, errors::Error};
fn error(e: impl std::fmt::Display) -> PlayerError {
    PlayerError::Decode { msg: e.to_string() }
}

#[cfg(any(test, target_os = "linux", target_os = "android"))]
struct Track {
    reader: Box<dyn symphonia::core::formats::FormatReader>,
    decoder: Box<dyn Decoder>,
    id: u32,
    rate: u32,
    bits: u8,
    channels: u8,
    expected: Option<u64>,
}
#[cfg(any(test, target_os = "linux", target_os = "android"))]
impl Track {
    fn open(file: File) -> Result<Self, PlayerError> {
        use symphonia::core::{codecs::*, io::MediaSourceStream, probe::Hint};
        let input = MediaSourceStream::new(Box::new(file), Default::default());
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
#[cfg(any(test, target_os = "linux", target_os = "android"))]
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

// Android document providers grant access to the open descriptor. Reopening
// its /proc path can require unrelated filesystem permissions.
#[cfg(any(target_os = "linux", target_os = "android"))]
fn duplicate_input(input_fd: i32) -> Result<File, PlayerError> {
    use std::os::fd::FromRawFd;
    // SAFETY: F_DUPFD_CLOEXEC accepts an integer descriptor and minimum fd.
    let copy = unsafe { libc::fcntl(input_fd, libc::F_DUPFD_CLOEXEC, 0) };
    if copy < 0 {
        return Err(error(format!(
            "Audio file access failed: {}",
            std::io::Error::last_os_error()
        )));
    }
    // SAFETY: successful duplication returns a new, exclusively owned fd.
    Ok(unsafe { File::from_raw_fd(copy) })
}

#[cfg(any(target_os = "linux", target_os = "android"))]
pub fn play(
    session: &LocalCheck,
    input_fd: i32,
    fd: i32,
    raw: Vec<u8>,
) -> Result<String, PlayerError> {
    use crate::usb::{descriptors, format, usbfs};
    use std::{sync::atomic::Ordering, time::Duration};
    let mut track = Track::open(duplicate_input(input_fd)?)?;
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
        "Software check {result}\n{} Hz source and initial DAC clock · {} bit · DSP off · No resampling\nDecoded PCM → USB CRC32 {checksum} · {count} frames · {length}\n{} packet errors · {underruns} underruns · {} feedback reports\nDAC output unverified. Digital capture required.",
        track.rate, track.bits, stats.packet_errors, stats.feedback_count
    ))
}
#[cfg(not(any(target_os = "linux", target_os = "android")))]
pub fn play(_: &LocalCheck, _: i32, _: i32, _: Vec<u8>) -> Result<String, PlayerError> {
    Err(error("Requires USB on Android or Linux"))
}

#[cfg(any(target_os = "linux", target_os = "android"))]
pub(crate) struct PacketSource {
    track: Track,
    block: Vec<i32>,
    offset: usize,
    sent: u64,
    sequence: u32,
}

#[cfg(any(target_os = "linux", target_os = "android"))]
impl PacketSource {
    pub(crate) fn open(fd: i32) -> Result<Self, PlayerError> {
        Ok(Self {
            track: Track::open(duplicate_input(fd)?)?,
            block: Vec::new(),
            offset: 0,
            sent: 0,
            sequence: 0,
        })
    }
    pub(crate) fn format(&self) -> crate::api::AudioFormat {
        crate::api::AudioFormat {
            sample_rate: self.track.rate,
            bit_depth: u16::from(self.track.bits),
            channels: self.track.channels,
        }
    }
    // Advance within a freshly opened file without transferring discarded PCM over FFI.
    pub(crate) fn skip_frames(&mut self, requested: u64) -> Result<u64, PlayerError> {
        let ch = usize::from(self.track.channels);
        let mut left = requested;
        while left > 0 {
            if self.offset == self.block.len() {
                let Some(next) = self.track.next()? else {
                    break;
                };
                self.block = next;
                self.offset = 0;
            }
            let frames = left.min(((self.block.len() - self.offset) / ch) as u64);
            if frames == 0 {
                return Err(error("Unaligned PCM source"));
            }
            self.offset += frames as usize * ch;
            self.sent += frames;
            left -= frames;
        }
        Ok(requested - left)
    }

    pub(crate) fn next_packet(&mut self, max_bytes: u32) -> Result<Option<Vec<u8>>, PlayerError> {
        use crate::stream::bpa1::Bpa1Header;
        let slot = self.track.bits / 8;
        let frame = usize::from(slot) * usize::from(self.track.channels);
        let limit = (max_bytes.min(u32::from(u16::MAX)) as usize / frame)
            .min(self.track.rate as usize / 40);
        if limit == 0 {
            return Err(error("Insufficient BPA1 frame credit"));
        }
        let mut packet = Vec::with_capacity(16 + limit * frame);
        packet.resize(16, 0);
        while packet.len() < 16 + limit * frame {
            if self.offset == self.block.len() {
                let Some(next) = self.track.next()? else {
                    if self.track.expected.is_some_and(|n| n != self.sent) {
                        return Err(error("Incomplete PCM source"));
                    }
                    break;
                };
                self.block = next;
                self.offset = 0;
            }
            let frames = ((self.block.len() - self.offset) / usize::from(self.track.channels))
                .min(limit - (packet.len() - 16) / frame);
            if frames == 0 {
                return Err(error("Unaligned PCM source"));
            }
            let end = self.offset + frames * usize::from(self.track.channels);
            crate::usb::pcm::pack(&self.block[self.offset..end], slot, &mut packet);
            self.sent += frames as u64;
            self.offset = end;
        }
        if packet.len() == 16 {
            return Ok(None);
        }
        let header = Bpa1Header {
            sample_rate: self.track.rate,
            bit_depth: self.track.bits,
            channels: self.track.channels,
            payload_bytes: (packet.len() - 16) as u16,
            sequence: self.sequence,
        };
        packet[..16].copy_from_slice(&header.encode().map_err(error)?);
        self.sequence = self.sequence.wrapping_add(1);
        Ok(Some(packet))
    }
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
pub(crate) struct PacketSource(std::convert::Infallible);

#[cfg(not(any(target_os = "linux", target_os = "android")))]
impl PacketSource {
    pub(crate) fn open(_: i32) -> Result<Self, PlayerError> {
        Err(error("File descriptors require Android or Linux"))
    }
    pub(crate) fn format(&self) -> crate::api::AudioFormat {
        match self.0 {}
    }
    pub(crate) fn skip_frames(&mut self, _: u64) -> Result<u64, PlayerError> {
        match self.0 {}
    }
    pub(crate) fn next_packet(&mut self, _: u32) -> Result<Option<Vec<u8>>, PlayerError> {
        match self.0 {}
    }
}

#[cfg(all(test, target_os = "linux"))]
mod packet_tests {
    use super::*;
    use std::os::fd::AsRawFd;
    #[test]
    fn source_respects_credit_sequence_and_final_partial_frame_block() {
        for bits in [16u16, 24, 32] {
            let width = bits / 8;
            let len = u32::from(width) * 2 * 503;
            let mut data = b"RIFF".to_vec();
            data.extend((36 + len).to_le_bytes());
            data.extend(b"WAVEfmt ");
            data.extend(16u32.to_le_bytes());
            data.extend(1u16.to_le_bytes());
            data.extend(2u16.to_le_bytes());
            data.extend(48000u32.to_le_bytes());
            data.extend((96000 * u32::from(width)).to_le_bytes());
            data.extend((width * 2).to_le_bytes());
            data.extend(bits.to_le_bytes());
            data.extend(b"data");
            data.extend(len.to_le_bytes());
            data.extend((0..len).map(|n| n as u8));
            let path = std::env::temp_dir().join(format!("bpa1-{}-{bits}.wav", std::process::id()));
            std::fs::write(&path, &data).unwrap();
            let file = File::open(&path).unwrap();
            let second = File::open(&path).unwrap();
            let mut seek = PacketSource::open(second.as_raw_fd()).unwrap();
            assert_eq!(seek.skip_frames(501).unwrap(), 501);
            let tail = seek.next_packet(257).unwrap().unwrap();
            let start = 44 + 501 * 2 * usize::from(width);
            assert_eq!(&tail[16..], &data[start..]);
            std::fs::remove_file(&path).unwrap();
            let mut src = PacketSource::open(file.as_raw_fd()).unwrap();
            drop(file);
            assert!(src.next_packet(1).is_err());
            let mut bytes = Vec::new();
            let mut sequence = 0;
            while let Some(packet) = src.next_packet(257).unwrap() {
                let (h, pcm) = crate::stream::bpa1::decode_audio_frame(&packet).unwrap();
                assert_eq!(h.sequence, sequence);
                assert!(h.payload_bytes <= 257);
                sequence += 1;
                crate::usb::pcm::pack(&pcm, width as u8, &mut bytes);
            }
            assert_eq!(bytes, &data[44..]);
            assert_eq!(src.skip_frames(1).unwrap(), 0);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[cfg(any(target_os = "linux", target_os = "android"))]
    #[test]
    fn granted_descriptor_stays_open() {
        use std::os::fd::AsRawFd;
        let original = File::open("tests/audio/tiny.wav").unwrap();
        let mut track = Track::open(duplicate_input(original.as_raw_fd()).unwrap()).unwrap();
        assert!(track.next().unwrap().is_some());
        drop(track);
        assert!(original.metadata().is_ok());
        assert!(duplicate_input(-1).is_err());
    }

    #[test]
    fn lossless_formats_match_and_round_trip() {
        let mut expected = None;
        for ext in ["wav", "flac", "m4a"] {
            let path = format!("{}/tests/audio/tiny.{ext}", env!("CARGO_MANIFEST_DIR"));
            let mut track = Track::open(File::open(path).unwrap()).unwrap();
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
