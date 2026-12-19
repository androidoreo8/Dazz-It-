//! BPA1 (v1) wire protocol codec and receiver ring-buffer pacing (BRIEF.md section 7).
//!
//! 16-byte little-endian audio frame header:
//! - `[0..4]`  magic `0x42 0x50 0x41 0x31` ("BPA1")
//! - `[4..8]`  sample_rate: u32 LE
//! - `[8]`     bit_depth: u8 (16, 24, 32)
//! - `[9]`     channels: u8 (1..=8)
//! - `[10..12]` payload_bytes: u16 LE
//! - `[12..16]` sequence: u32 LE

use crate::api::AudioFormat;
use crate::usb::pcm;
use std::collections::VecDeque;

pub const BPA1_MAGIC: [u8; 4] = *b"BPA1";
pub const BPA1_HEADER_BYTES: usize = 16;
pub const BPA1_PROTOCOL_VERSION: u8 = 1;
pub const BPA1_MAX_CONTROL_FRAME_BYTES: usize = 64 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Bpa1Header {
    pub sample_rate: u32,
    pub bit_depth: u8,
    pub channels: u8,
    pub payload_bytes: u16,
    pub sequence: u32,
}

impl Bpa1Header {
    pub fn slot_bytes(&self) -> u8 {
        self.bit_depth / 8
    }

    pub fn frame_bytes(&self) -> usize {
        self.channels as usize * self.slot_bytes() as usize
    }

    pub fn audio_format(&self) -> AudioFormat {
        AudioFormat {
            sample_rate: self.sample_rate,
            bit_depth: self.bit_depth as u16,
            channels: self.channels,
        }
    }

    pub fn validate(&self) -> Result<(), &'static str> {
        if !(8_000..=768_000).contains(&self.sample_rate) {
            return Err("invalid BPA1 sample rate");
        }
        if !matches!(self.bit_depth, 16 | 24 | 32) {
            return Err("invalid BPA1 bit depth");
        }
        if !(1..=8).contains(&self.channels) {
            return Err("invalid BPA1 channel count");
        }
        let fb = self.frame_bytes();
        if fb == 0 || !(self.payload_bytes as usize).is_multiple_of(fb) {
            return Err("BPA1 payload length is not a whole multiple of frame size");
        }
        Ok(())
    }

    pub fn encode(&self) -> Result<[u8; BPA1_HEADER_BYTES], &'static str> {
        self.validate()?;
        let mut out = [0u8; BPA1_HEADER_BYTES];
        out[0..4].copy_from_slice(&BPA1_MAGIC);
        out[4..8].copy_from_slice(&self.sample_rate.to_le_bytes());
        out[8] = self.bit_depth;
        out[9] = self.channels;
        out[10..12].copy_from_slice(&self.payload_bytes.to_le_bytes());
        out[12..16].copy_from_slice(&self.sequence.to_le_bytes());
        Ok(out)
    }

    pub fn decode(bytes: &[u8]) -> Result<Self, &'static str> {
        if bytes.len() < BPA1_HEADER_BYTES {
            return Err("truncated BPA1 header");
        }
        if bytes[0..4] != BPA1_MAGIC {
            return Err("invalid BPA1 magic");
        }
        let sample_rate = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
        let bit_depth = bytes[8];
        let channels = bytes[9];
        let payload_bytes = u16::from_le_bytes([bytes[10], bytes[11]]);
        let sequence = u32::from_le_bytes([bytes[12], bytes[13], bytes[14], bytes[15]]);
        let hdr = Self {
            sample_rate,
            bit_depth,
            channels,
            payload_bytes,
            sequence,
        };
        hdr.validate()?;
        Ok(hdr)
    }
}

/// Validate a full BPA1 frame (header + payload) and unpack PCM payload into
/// Dazzit's bit-exact MSB-justified `i32` interleaved samples.
pub fn decode_audio_frame(frame_bytes: &[u8]) -> Result<(Bpa1Header, Vec<i32>), &'static str> {
    let hdr = Bpa1Header::decode(frame_bytes)?;
    let expected_total = BPA1_HEADER_BYTES + hdr.payload_bytes as usize;
    if frame_bytes.len() != expected_total {
        return Err("BPA1 frame length mismatch");
    }
    let payload = &frame_bytes[BPA1_HEADER_BYTES..expected_total];
    let samples =
        pcm::unpack(payload, hdr.slot_bytes()).ok_or("failed to unpack BPA1 PCM payload")?;
    Ok((hdr, samples))
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ControlMessage {
    Hello {
        version: u8,
        pairing_token: String,
        peer_name: String,
        capabilities: u32,
    },
    HelloAck {
        version: u8,
        accepted: bool,
        device_name: String,
        audio_port: u16,
        capabilities: u32,
        reason: String,
    },
    TrackStart {
        format: AudioFormat,
        duration_ms: u64,
        starting_sequence: u32,
        title: String,
        artist: String,
        album: String,
    },
    TrackEnd,
    Pause,
    Resume,
    Flush,
    Stop,
    BufferReport {
        buffered_ms: u32,
        target_ms: u32,
        underruns: u32,
        free_bytes: u32,
    },
    Error {
        message: String,
    },
}

fn push_str(out: &mut Vec<u8>, s: &str) -> Result<(), &'static str> {
    let bytes = s.as_bytes();
    let len = u16::try_from(bytes.len()).map_err(|_| "control string too long")?;
    out.extend_from_slice(&len.to_le_bytes());
    out.extend_from_slice(bytes);
    Ok(())
}

fn read_str(buf: &[u8], pos: &mut usize) -> Result<String, &'static str> {
    if *pos + 2 > buf.len() {
        return Err("truncated string length in control message");
    }
    let len = u16::from_le_bytes([buf[*pos], buf[*pos + 1]]) as usize;
    *pos += 2;
    if *pos + len > buf.len() {
        return Err("truncated string payload in control message");
    }
    let slice = &buf[*pos..*pos + len];
    *pos += len;
    String::from_utf8(slice.to_vec()).map_err(|_| "non-UTF8 string in control message")
}

fn read_u8(buf: &[u8], pos: &mut usize) -> Result<u8, &'static str> {
    if *pos >= buf.len() {
        return Err("truncated u8 in control message");
    }
    let v = buf[*pos];
    *pos += 1;
    Ok(v)
}

fn read_u16(buf: &[u8], pos: &mut usize) -> Result<u16, &'static str> {
    if *pos + 2 > buf.len() {
        return Err("truncated u16 in control message");
    }
    let v = u16::from_le_bytes([buf[*pos], buf[*pos + 1]]);
    *pos += 2;
    Ok(v)
}

fn read_u32(buf: &[u8], pos: &mut usize) -> Result<u32, &'static str> {
    if *pos + 4 > buf.len() {
        return Err("truncated u32 in control message");
    }
    let v = u32::from_le_bytes([buf[*pos], buf[*pos + 1], buf[*pos + 2], buf[*pos + 3]]);
    *pos += 4;
    Ok(v)
}

fn read_u64(buf: &[u8], pos: &mut usize) -> Result<u64, &'static str> {
    if *pos + 8 > buf.len() {
        return Err("truncated u64 in control message");
    }
    let v = u64::from_le_bytes([
        buf[*pos],
        buf[*pos + 1],
        buf[*pos + 2],
        buf[*pos + 3],
        buf[*pos + 4],
        buf[*pos + 5],
        buf[*pos + 6],
        buf[*pos + 7],
    ]);
    *pos += 8;
    Ok(v)
}

impl ControlMessage {
    pub fn type_id(&self) -> u8 {
        match self {
            ControlMessage::Hello { .. } => 0x01,
            ControlMessage::HelloAck { .. } => 0x02,
            ControlMessage::TrackStart { .. } => 0x03,
            ControlMessage::TrackEnd => 0x04,
            ControlMessage::Pause => 0x05,
            ControlMessage::Resume => 0x06,
            ControlMessage::Flush => 0x07,
            ControlMessage::Stop => 0x08,
            ControlMessage::BufferReport { .. } => 0x09,
            ControlMessage::Error { .. } => 0x0A,
        }
    }

    /// Encode as `[u16 LE total_body_len][u8 type][body...]`, where `total_body_len = 1 + body.len()`.
    pub fn encode(&self) -> Result<Vec<u8>, &'static str> {
        let mut body = Vec::new();
        body.push(self.type_id());
        match self {
            ControlMessage::Hello {
                version,
                pairing_token,
                peer_name,
                capabilities,
            } => {
                body.push(*version);
                body.extend_from_slice(&capabilities.to_le_bytes());
                push_str(&mut body, pairing_token)?;
                push_str(&mut body, peer_name)?;
            }
            ControlMessage::HelloAck {
                version,
                accepted,
                device_name,
                audio_port,
                capabilities,
                reason,
            } => {
                body.push(*version);
                body.push(u8::from(*accepted));
                body.extend_from_slice(&audio_port.to_le_bytes());
                body.extend_from_slice(&capabilities.to_le_bytes());
                push_str(&mut body, device_name)?;
                push_str(&mut body, reason)?;
            }
            ControlMessage::TrackStart {
                format,
                duration_ms,
                starting_sequence,
                title,
                artist,
                album,
            } => {
                body.extend_from_slice(&format.sample_rate.to_le_bytes());
                body.extend_from_slice(&format.bit_depth.to_le_bytes());
                body.push(format.channels);
                body.extend_from_slice(&duration_ms.to_le_bytes());
                body.extend_from_slice(&starting_sequence.to_le_bytes());
                push_str(&mut body, title)?;
                push_str(&mut body, artist)?;
                push_str(&mut body, album)?;
            }
            ControlMessage::TrackEnd
            | ControlMessage::Pause
            | ControlMessage::Resume
            | ControlMessage::Flush
            | ControlMessage::Stop => {}
            ControlMessage::BufferReport {
                buffered_ms,
                target_ms,
                underruns,
                free_bytes,
            } => {
                body.extend_from_slice(&buffered_ms.to_le_bytes());
                body.extend_from_slice(&target_ms.to_le_bytes());
                body.extend_from_slice(&underruns.to_le_bytes());
                body.extend_from_slice(&free_bytes.to_le_bytes());
            }
            ControlMessage::Error { message } => {
                push_str(&mut body, message)?;
            }
        }
        if body.len() > BPA1_MAX_CONTROL_FRAME_BYTES {
            return Err("control frame exceeds limit");
        }
        let len = u16::try_from(body.len()).map_err(|_| "control frame exceeds u16 length")?;
        let mut framed = Vec::with_capacity(2 + body.len());
        framed.extend_from_slice(&len.to_le_bytes());
        framed.extend_from_slice(&body);
        Ok(framed)
    }

    /// Decode a length-prefixed control frame `[u16 LE len][u8 type][body...]`.
    pub fn decode_framed(frame: &[u8]) -> Result<Self, &'static str> {
        if frame.len() < 3 {
            return Err("truncated control frame");
        }
        let declared_len = u16::from_le_bytes([frame[0], frame[1]]) as usize;
        if frame.len() != 2 + declared_len || declared_len == 0 {
            return Err("control frame length mismatch");
        }
        Self::decode_payload(&frame[2..])
    }

    pub fn decode_payload(payload: &[u8]) -> Result<Self, &'static str> {
        if payload.is_empty() {
            return Err("empty control payload");
        }
        let msg_type = payload[0];
        let mut pos = 1;
        let msg = match msg_type {
            0x01 => {
                let version = read_u8(payload, &mut pos)?;
                let capabilities = read_u32(payload, &mut pos)?;
                let pairing_token = read_str(payload, &mut pos)?;
                let peer_name = read_str(payload, &mut pos)?;
                ControlMessage::Hello {
                    version,
                    pairing_token,
                    peer_name,
                    capabilities,
                }
            }
            0x02 => {
                let version = read_u8(payload, &mut pos)?;
                let accepted = read_u8(payload, &mut pos)? != 0;
                let audio_port = read_u16(payload, &mut pos)?;
                let capabilities = read_u32(payload, &mut pos)?;
                let device_name = read_str(payload, &mut pos)?;
                let reason = read_str(payload, &mut pos)?;
                ControlMessage::HelloAck {
                    version,
                    accepted,
                    device_name,
                    audio_port,
                    capabilities,
                    reason,
                }
            }
            0x03 => {
                let sample_rate = read_u32(payload, &mut pos)?;
                let bit_depth = read_u16(payload, &mut pos)?;
                let channels = read_u8(payload, &mut pos)?;
                let duration_ms = read_u64(payload, &mut pos)?;
                let starting_sequence = read_u32(payload, &mut pos)?;
                let title = read_str(payload, &mut pos)?;
                let artist = read_str(payload, &mut pos)?;
                let album = read_str(payload, &mut pos)?;
                ControlMessage::TrackStart {
                    format: AudioFormat {
                        sample_rate,
                        bit_depth,
                        channels,
                    },
                    duration_ms,
                    starting_sequence,
                    title,
                    artist,
                    album,
                }
            }
            0x04 => ControlMessage::TrackEnd,
            0x05 => ControlMessage::Pause,
            0x06 => ControlMessage::Resume,
            0x07 => ControlMessage::Flush,
            0x08 => ControlMessage::Stop,
            0x09 => {
                let buffered_ms = read_u32(payload, &mut pos)?;
                let target_ms = read_u32(payload, &mut pos)?;
                let underruns = read_u32(payload, &mut pos)?;
                let free_bytes = read_u32(payload, &mut pos)?;
                ControlMessage::BufferReport {
                    buffered_ms,
                    target_ms,
                    underruns,
                    free_bytes,
                }
            }
            0x0A => {
                let message = read_str(payload, &mut pos)?;
                ControlMessage::Error { message }
            }
            _ => return Err("unknown control message type"),
        };
        if pos != payload.len() {
            return Err("trailing bytes in control message");
        }
        Ok(msg)
    }
}

/// Bit-exact PCM receiver buffer paced by receiver clock watermarks.
/// Never drops, repeats, or resamples samples; pushes backpressure via `BufferReport`.
pub struct ReceiverRingBuffer {
    format: AudioFormat,
    samples: VecDeque<i32>,
    capacity_samples: usize,
    target_samples: usize,
    start_watermark_samples: usize,
    expected_sequence: Option<u32>,
    underruns: u32,
    sequence_gaps: u32,
    primed: bool,
    finished: bool,
}

impl ReceiverRingBuffer {
    pub fn new(format: AudioFormat, target_ms: u32, capacity_ms: u32) -> Self {
        let ch = format.channels.max(1) as usize;
        let sr = format.sample_rate.max(8_000) as usize;
        let frames_for_ms = |ms: u32| -> usize { ((sr as u64 * ms as u64) / 1000).max(1) as usize };
        let cap_frames = frames_for_ms(capacity_ms.max(target_ms.max(80)));
        let tgt_frames = frames_for_ms(target_ms.max(40)).min(cap_frames);
        let start_frames = (tgt_frames / 2).max(1);
        Self {
            format,
            samples: VecDeque::with_capacity(cap_frames * ch),
            capacity_samples: cap_frames * ch,
            target_samples: tgt_frames * ch,
            start_watermark_samples: start_frames * ch,
            expected_sequence: None,
            underruns: 0,
            sequence_gaps: 0,
            primed: false,
            finished: false,
        }
    }

    pub fn format(&self) -> AudioFormat {
        self.format
    }

    pub fn reset(&mut self, starting_sequence: Option<u32>) {
        self.samples.clear();
        self.finished = false;
        self.expected_sequence = starting_sequence;
        self.primed = false;
    }

    pub fn push_frame(
        &mut self,
        hdr: &Bpa1Header,
        interleaved_i32: &[i32],
    ) -> Result<usize, &'static str> {
        if hdr.audio_format() != self.format {
            return Err("BPA1 frame format does not match active track format");
        }
        if self
            .expected_sequence
            .is_some_and(|expected| hdr.sequence != expected)
        {
            self.sequence_gaps = self.sequence_gaps.saturating_add(1);
        }
        self.expected_sequence = Some(hdr.sequence.wrapping_add(1));

        let free_samples = self.capacity_samples.saturating_sub(self.samples.len());
        let accepted = interleaved_i32.len().min(free_samples);
        self.finished = false;
        self.samples
            .extend(interleaved_i32[..accepted].iter().copied());
        if self.samples.len() >= self.start_watermark_samples {
            self.primed = true;
        }
        Ok(accepted)
    }

    /// Allow the consumer to read a short final block below the start watermark.
    pub fn finish_input(&mut self) {
        self.finished = true;
        self.primed = !self.samples.is_empty();
    }

    pub fn drain_samples(&mut self, max_samples: usize) -> Vec<i32> {
        if !self.primed {
            return Vec::new();
        }
        let ch = self.format.channels.max(1) as usize;
        let aligned_req = (max_samples / ch) * ch;
        let available_aligned = (self.samples.len() / ch) * ch;
        let take = aligned_req.min(available_aligned);
        if take == 0 {
            self.underruns = self.underruns.saturating_add(1);
            self.primed = false;
            return Vec::new();
        }
        let mut out = Vec::with_capacity(take);
        for _ in 0..take {
            if let Some(s) = self.samples.pop_front() {
                out.push(s);
            }
        }
        if self.finished && self.samples.is_empty() {
            self.primed = false;
        }
        out
    }

    pub fn is_primed(&self) -> bool {
        self.primed
    }

    pub fn buffered_ms(&self) -> u32 {
        let ch = self.format.channels.max(1) as u64;
        let sr = self.format.sample_rate.max(1) as u64;
        let frames = self.samples.len() as u64 / ch;
        ((frames * 1000) / sr) as u32
    }

    pub fn target_ms(&self) -> u32 {
        let ch = self.format.channels.max(1) as u64;
        let sr = self.format.sample_rate.max(1) as u64;
        let frames = self.target_samples as u64 / ch;
        ((frames * 1000) / sr) as u32
    }

    pub fn free_bytes(&self) -> u32 {
        let free_samples = self.capacity_samples.saturating_sub(self.samples.len());
        let slot_bytes = (self.format.bit_depth / 8).max(2) as usize;
        (free_samples * slot_bytes).min(u32::MAX as usize) as u32
    }

    pub fn underruns(&self) -> u32 {
        self.underruns
    }

    pub fn sequence_gaps(&self) -> u32 {
        self.sequence_gaps
    }

    pub fn buffer_report(&self) -> ControlMessage {
        ControlMessage::BufferReport {
            buffered_ms: self.buffered_ms(),
            target_ms: self.target_ms(),
            underruns: self.underruns,
            free_bytes: self.free_bytes(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn short_tail_drains_without_false_underrun() {
        let header = Bpa1Header {
            sample_rate: 48000,
            bit_depth: 24,
            channels: 2,
            payload_bytes: 6,
            sequence: 0,
        };
        let mut ring = ReceiverRingBuffer::new(header.audio_format(), 240, 960);
        ring.push_frame(&header, &[256, -256]).unwrap();
        assert!(!ring.is_primed());
        ring.finish_input();
        assert_eq!(ring.drain_samples(128), [256, -256]);
        assert!(!ring.is_primed());
        assert_eq!(ring.underruns(), 0);
    }

    #[test]
    fn bpa1_header_and_frame_round_trip_exact_samples() {
        let orig = vec![
            pcm::justify(123_456, 24),
            pcm::justify(-654_321, 24),
            pcm::justify(8_388_607, 24),
            pcm::justify(-8_388_608, 24),
        ];
        let mut payload = Vec::new();
        assert!(pcm::pack(&orig, 3, &mut payload));
        let hdr = Bpa1Header {
            sample_rate: 96_000,
            bit_depth: 24,
            channels: 2,
            payload_bytes: payload.len() as u16,
            sequence: 42,
        };
        let encoded_hdr = hdr.encode().unwrap();
        assert_eq!(&encoded_hdr[0..4], b"BPA1");
        let mut frame = Vec::from(encoded_hdr);
        frame.extend_from_slice(&payload);

        let (decoded_hdr, decoded_samples) = decode_audio_frame(&frame).unwrap();
        assert_eq!(decoded_hdr, hdr);
        assert_eq!(decoded_samples, orig);
    }

    #[test]
    fn bpa1_rejects_bad_magic_unaligned_payload_and_bad_depth() {
        let mut bad_magic = [0u8; 16];
        bad_magic[0..4].copy_from_slice(b"NOPE");
        assert!(Bpa1Header::decode(&bad_magic).is_err());

        // 24-bit stereo frame size = 6 bytes; payload of 5 bytes must fail
        let bad_align = Bpa1Header {
            sample_rate: 48_000,
            bit_depth: 24,
            channels: 2,
            payload_bytes: 5,
            sequence: 0,
        };
        assert!(bad_align.encode().is_err());

        let bad_depth = Bpa1Header {
            sample_rate: 48_000,
            bit_depth: 12,
            channels: 2,
            payload_bytes: 8,
            sequence: 0,
        };
        assert!(bad_depth.encode().is_err());
    }

    #[test]
    fn control_messages_round_trip() {
        let msgs = [
            ControlMessage::Hello {
                version: 1,
                pairing_token: "942815".into(),
                peer_name: "Pixel Fold".into(),
                capabilities: 0x03,
            },
            ControlMessage::HelloAck {
                version: 1,
                accepted: true,
                device_name: "TB321FU".into(),
                audio_port: 49210,
                capabilities: 0x03,
                reason: String::new(),
            },
            ControlMessage::TrackStart {
                format: AudioFormat {
                    sample_rate: 192_000,
                    bit_depth: 24,
                    channels: 2,
                },
                duration_ms: 215_000,
                starting_sequence: 1,
                title: "Blue Train".into(),
                artist: "John Coltrane".into(),
                album: "Blue Train".into(),
            },
            ControlMessage::Pause,
            ControlMessage::Resume,
            ControlMessage::Flush,
            ControlMessage::Stop,
            ControlMessage::TrackEnd,
            ControlMessage::BufferReport {
                buffered_ms: 240,
                target_ms: 280,
                underruns: 0,
                free_bytes: 65_536,
            },
            ControlMessage::Error {
                message: "token rejected".into(),
            },
        ];

        for msg in msgs {
            let encoded = msg.encode().unwrap();
            let decoded = ControlMessage::decode_framed(&encoded).unwrap();
            assert_eq!(decoded, msg);
        }
    }

    #[test]
    fn receiver_ring_buffer_primes_tracks_gaps_and_underruns() {
        let fmt = AudioFormat {
            sample_rate: 48_000,
            bit_depth: 16,
            channels: 2,
        };
        let mut ring = ReceiverRingBuffer::new(fmt, 100, 300);
        // 48kHz stereo, 60 ms = 2880 frames = 5760 samples -> clears 50ms priming threshold
        let samples = vec![pcm::justify(1024, 16); 5760];
        let hdr0 = Bpa1Header {
            sample_rate: 48_000,
            bit_depth: 16,
            channels: 2,
            payload_bytes: (samples.len() * 2) as u16,
            sequence: 10,
        };
        assert_eq!(ring.push_frame(&hdr0, &samples).unwrap(), 5760);
        assert!(ring.is_primed());
        assert_eq!(ring.sequence_gaps(), 0);

        let drained = ring.drain_samples(5760);
        assert_eq!(drained.len(), 5760);
        // Next drain hits empty -> counts underrun & clears primed flag
        assert!(ring.drain_samples(1024).is_empty());
        assert_eq!(ring.underruns(), 1);
        assert!(!ring.is_primed());

        // Sequence jump is recorded cleanly
        let hdr_jump = Bpa1Header {
            sequence: 12,
            ..hdr0
        };
        ring.push_frame(&hdr_jump, &samples).unwrap();
        assert_eq!(ring.sequence_gaps(), 1);
    }
}
