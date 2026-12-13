//! Local lossless decode. File I/O and conversion stay on the worker.
use crate::api::{AudioFormat, LocalCodec, PlayerError};
use std::io::ErrorKind;
use symphonia::core::{
    audio::SampleBuffer,
    codecs::*,
    errors::Error,
    formats::{FormatOptions, FormatReader},
    io::{MediaSource, MediaSourceStream},
    probe::Hint,
};

fn error(e: impl ToString) -> PlayerError {
    PlayerError::Decode { msg: e.to_string() }
}
pub struct Track<S = f32> {
    reader: Box<dyn FormatReader>,
    decoder: Box<dyn Decoder>,
    id: u32,
    pub codec: LocalCodec,
    pub floating: bool,
    pub format: AudioFormat,
    pub duration_ms: u64,
    first: Option<Vec<S>>,
}
impl<S: symphonia::core::sample::Sample + symphonia::core::conv::ConvertibleSample> Track<S> {
    pub fn open(source: Box<dyn MediaSource>) -> Result<Self, PlayerError> {
        let stream = MediaSourceStream::new(source, Default::default());
        let reader = symphonia::default::get_probe()
            .format(
                &Hint::new(),
                stream,
                &FormatOptions {
                    enable_gapless: true,
                    ..Default::default()
                },
                &Default::default(),
            )
            .map_err(error)?
            .format;
        let track = reader
            .default_track()
            .ok_or_else(|| error("No audio track"))?;
        let id = track.id;
        let p = &track.codec_params;
        let codec = match p.codec {
            CODEC_TYPE_FLAC => LocalCodec::Flac,
            CODEC_TYPE_ALAC => LocalCodec::Alac,
            CODEC_TYPE_PCM_U8 | CODEC_TYPE_PCM_S16LE | CODEC_TYPE_PCM_S24LE
            | CODEC_TYPE_PCM_S32LE | CODEC_TYPE_PCM_F32LE | CODEC_TYPE_PCM_F64LE => LocalCodec::Wav,
            _ => {
                return Err(error(
                    "Choose FLAC, PCM WAV or ALAC (.m4a). AAC is unsupported.",
                ));
            }
        };
        let sample_rate = p
            .sample_rate
            .filter(|r| (8000..=384000).contains(r))
            .ok_or_else(|| error("Unsupported sample rate"))?;
        let format = AudioFormat {
            sample_rate,
            channels: 0,
            bit_depth: p.bits_per_sample.unwrap_or(0) as u16,
        };
        let floating = matches!(p.codec, CODEC_TYPE_PCM_F32LE | CODEC_TYPE_PCM_F64LE);
        let duration_ms = p.n_frames.unwrap_or(0).saturating_mul(1000) / u64::from(sample_rate);
        let decoder = symphonia::default::get_codecs()
            .make(p, &Default::default())
            .map_err(error)?;
        let mut track = Self {
            first: None,
            floating,
            reader,
            decoder,
            id,
            codec,
            format,
            duration_ms,
        };
        // ALAC in MP4 can omit channel metadata. Probe PCM once and retain it.
        let first = track.next()?.ok_or_else(|| error("No decoded audio"))?;
        track.first = Some(first);
        Ok(track)
    }
    #[cfg(any(target_os = "android", target_os = "linux"))]
    fn seek_ms(
        &mut self,
        ms: u64,
        stop: &std::sync::atomic::AtomicBool,
    ) -> Result<(), PlayerError> {
        use symphonia::core::formats::{SeekMode, SeekTo};
        if ms == 0 {
            return Ok(());
        }
        if self.duration_ms == 0 || ms >= self.duration_ms {
            return Err(error("Seek outside track"));
        }
        let rate = self.format.sample_rate;
        let target = ms.saturating_mul(u64::from(rate)) / 1000;
        let mut skip = target;
        let params = &self
            .reader
            .default_track()
            .ok_or_else(|| error("Missing track"))?
            .codec_params;
        if params
            .time_base
            .is_some_and(|tb| tb.numer == 1 && tb.denom == rate)
            && params.start_ts == 0
        {
            let result = self
                .reader
                .seek(
                    SeekMode::Accurate,
                    SeekTo::TimeStamp {
                        ts: target,
                        track_id: self.id,
                    },
                )
                .map_err(error)?;
            skip = target
                .checked_sub(result.actual_ts)
                .ok_or_else(|| error("Inexact seek"))?;
            self.decoder.reset();
            self.first = None;
        }
        while skip > 0 {
            if stop.load(std::sync::atomic::Ordering::Acquire) {
                return Ok(());
            }
            let block = self.next()?.ok_or_else(|| error("Seek past audio"))?;
            let n = block.len() as u64 / 2;
            if skip < n {
                self.first = Some(block[skip as usize * 2..].to_vec());
                break;
            }
            skip -= n;
        }
        Ok(())
    }
    pub fn next(&mut self) -> Result<Option<Vec<S>>, PlayerError> {
        if self.first.is_some() {
            return Ok(self.first.take());
        }
        loop {
            let packet = match self.reader.next_packet() {
                Ok(p) => p,
                Err(Error::IoError(e)) if e.kind() == ErrorKind::UnexpectedEof => return Ok(None),
                Err(e) => return Err(error(e)),
            };
            if packet.track_id() != self.id {
                continue;
            }
            let decoded = self.decoder.decode(&packet).map_err(error)?;
            let spec = *decoded.spec();
            if self.format.channels == 0 {
                let n = spec.channels.count();
                if !matches!(n, 1 | 2) {
                    return Err(error("Only mono or stereo supported"));
                }
                self.format.channels = n as u8;
            }
            if spec.rate != self.format.sample_rate
                || spec.channels.count() != self.format.channels as usize
            {
                return Err(error("Midstream format change"));
            }
            let mut buf = SampleBuffer::<S>::new(decoded.capacity() as u64, spec);
            buf.copy_interleaved_ref(decoded);
            let samples = buf.samples();
            if samples.is_empty() {
                continue;
            }
            let stereo = if self.format.channels == 1 {
                samples.iter().flat_map(|&s| [s, s]).collect()
            } else {
                samples.to_vec()
            };
            return Ok(Some(stereo));
        }
    }
}

/// Adjacent tracks sharing a negotiated format use one producer and one output.
/// Probe and retain the first decoded packet of every file before playback.
#[cfg(any(target_os = "android", target_os = "linux"))]
pub struct Group<S> {
    tracks: std::collections::VecDeque<Track<S>>,
    pub format: AudioFormat,
    pub codec: LocalCodec,
    pub duration_ms: u64,
    pub count: usize,
    pub floating: bool,
}

#[cfg(any(target_os = "android", target_os = "linux"))]
impl<S: symphonia::core::sample::Sample + symphonia::core::conv::ConvertibleSample> Group<S> {
    pub fn open(
        fds: Vec<i32>,
        session: &crate::api::LocalSession,
    ) -> Result<Vec<Self>, PlayerError> {
        use std::os::fd::FromRawFd;
        if !(1..=32).contains(&fds.len()) {
            return Err(error("Select 1–32 local tracks"));
        }
        let stop = &session.cancelled;
        let mut tracks = Vec::with_capacity(fds.len());
        for fd in fds {
            if stop.load(std::sync::atomic::Ordering::Acquire) {
                return Ok(vec![]);
            }
            // SAFETY: Kotlin retains each original. Own only the duplicate.
            let copy = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 0) };
            if copy < 0 {
                return Err(PlayerError::Io {
                    msg: std::io::Error::last_os_error().to_string(),
                });
            }
            let file = unsafe { std::fs::File::from_raw_fd(copy) };
            // A damaged upcoming document must not block a valid selection.
            // The service tries it as the first document of the next window.
            let mut t = match Track::open(Box::new(file)) {
                Ok(track) => track,
                Err(_) if !tracks.is_empty() => break,
                Err(e) => return Err(e),
            };
            if tracks.is_empty() {
                let ms = if session.tuned {
                    session.offset.saturating_mul(54) / 55
                } else {
                    session.offset
                };
                t.seek_ms(ms, stop)?;
            }
            tracks.push(t);
        }
        Ok(Self::partition(tracks))
    }
    pub fn begin(&self, session: &crate::api::LocalSession, index: u32) {
        let lengths = self
            .tracks
            .iter()
            .map(|t| {
                if session.tuned {
                    t.duration_ms.saturating_mul(55) / 54
                } else {
                    t.duration_ms
                }
            })
            .collect();
        let mut timeline = session.timeline.lock().unwrap();
        session
            .frames
            .store(0, std::sync::atomic::Ordering::Release);
        *timeline = (index, self.format.sample_rate, lengths);
    }
    fn partition(tracks: Vec<Track<S>>) -> Vec<Self> {
        let mut groups: Vec<Self> = Vec::new();
        for t in tracks {
            if let Some(group) = groups.last_mut().filter(|g| {
                g.format == t.format && g.floating == t.floating && t.format.bit_depth != 0
            }) {
                group.duration_ms = group.duration_ms.saturating_add(t.duration_ms);
                group.count += 1;
                group.tracks.push_back(t);
            } else {
                groups.push(Self {
                    format: t.format,
                    codec: t.codec,
                    duration_ms: t.duration_ms,
                    count: 1,
                    floating: t.floating,
                    tracks: [t].into(),
                });
            }
        }
        groups
    }
    pub fn tuned_next(
        &mut self,
        tuner: &mut Option<crate::dsp::tuning::Tuner>,
    ) -> Result<Option<Vec<S>>, PlayerError>
    where
        S: crate::dsp::tuning::Sample,
    {
        let data = self.next()?;
        if let Some(t) = tuner {
            if let Some(samples) = data {
                return Ok(Some(t.push(&samples, false)));
            }
            let tail = t.push::<S>(&[], true);
            *tuner = None;
            return Ok(Some(tail));
        }
        Ok(data)
    }
    pub fn next(&mut self) -> Result<Option<Vec<S>>, PlayerError> {
        while let Some(track) = self.tracks.front_mut() {
            if let Some(samples) = track.next()? {
                return Ok(Some(samples));
            }
            self.tracks.pop_front();
        }
        Ok(None)
    }
}

/// Callback-owned reversible five millisecond ramp. Hold the next source
/// frame while paused. Integer unity bypass keeps direct samples unchanged.
pub(crate) struct PauseRamp {
    pub level: u32,
    pub full: u32,
}
impl PauseRamp {
    pub fn for_start(rate: u32, session: &crate::api::LocalSession) -> Self {
        let mut ramp = Self::new(rate);
        if session.offset != 0 || session.paused.load(std::sync::atomic::Ordering::Acquire) {
            ramp.level = 0;
        }
        ramp
    }
    pub fn new(rate: u32) -> Self {
        let full = (rate / 200).max(1);
        Self { level: full, full }
    }
    pub fn advance(&mut self, paused: bool) -> bool {
        if paused {
            if self.level == 0 {
                return false;
            }
            self.level -= 1;
        } else if self.level < self.full {
            self.level += 1;
        }
        true
    }
    pub fn gain(&self) -> f32 {
        self.level as f32 / self.full as f32
    }
}

pub type Frame = (f32, f32);
/// Called from Oboe. No allocations, locks, I/O or cross-language calls.
pub fn render(rx: &mut rtrb::Consumer<Frame>, frames: &mut [Frame]) -> usize {
    for i in 0..frames.len() {
        if let Ok(frame) = rx.pop() {
            frames[i] = frame;
        } else {
            frames[i..].fill((0., 0.));
            return i;
        }
    }
    frames.len()
}

/// One-shot stereo ramp owned by the audio callback. Never drain the entire
/// prefetch buffer on Stop. Shorten the ramp if the track is nearly finished.
pub struct StopFade {
    limit: usize,
    length: Option<usize>,
    position: usize,
}
impl StopFade {
    pub fn new(rate: u32) -> Self {
        Self {
            limit: (rate as usize * 12).div_ceil(1000),
            length: None,
            position: 0,
        }
    }

    pub fn fill(&mut self, rx: &mut rtrb::Consumer<Frame>, out: &mut [Frame]) -> bool {
        let length = *self
            .length
            .get_or_insert_with(|| rx.slots().min(self.limit));
        let count = (length - self.position).min(out.len());
        for frame in &mut out[..count] {
            let (l, r) = rx.pop().unwrap_or_default();
            // Smoothstep has zero slope at both ends. One shared envelope
            // preserves the stereo balance. A single remaining frame is silent.
            let t = (length - 1 - self.position) as f32 / (length - 1).max(1) as f32;
            let gain = t * t * (3.0 - 2.0 * t);
            *frame = (l * gain, r * gain);
            self.position += 1;
        }
        out[count..].fill((0., 0.));
        self.position == length
    }
}

#[cfg(any(target_os = "android", test))]
pub(crate) struct MixerGain {
    target: std::sync::Arc<std::sync::atomic::AtomicU32>,
    current: f32,
    fade: u64,
    played: u64,
    step: f32,
}
#[cfg(any(target_os = "android", test))]
impl MixerGain {
    pub fn new(rate: u32, session: &crate::api::LocalSession) -> Option<Self> {
        let target = session.mixer_gain.clone()?;
        let current = f32::from_bits(target.load(std::sync::atomic::Ordering::Acquire));
        Some(Self {
            target,
            current,
            fade: u64::from(rate) * u64::from(session.fade_ms) / 1000,
            played: 0,
            step: 1.0 / (rate / 100).max(1) as f32,
        })
    }
    fn advance(&mut self, goal: f32) -> f32 {
        self.current += (goal - self.current).clamp(-self.step, self.step);
        if self.played < self.fade {
            let gain = self.current * self.played as f32 / self.fade as f32;
            self.played += 1;
            gain
        } else {
            self.current
        }
    }

    #[cfg(any(target_os = "android", all(test, target_os = "linux")))]
    pub fn direct(&mut self, pair: [i32; 2]) -> [i32; 2] {
        let goal = f32::from_bits(self.target.load(std::sync::atomic::Ordering::Acquire));
        let gain = self.advance(goal);
        if gain == 1.0 {
            return pair;
        }
        pair.map(|v| (f64::from(v) * f64::from(gain)).round() as i32)
    }

    pub fn apply(&mut self, frames: &mut [Frame]) {
        let goal = f32::from_bits(self.target.load(std::sync::atomic::Ordering::Acquire));
        for (left, right) in frames {
            let gain = self.advance(goal);
            *left *= gain;
            *right *= gain;
        }
    }
}
#[test]
fn mixer_gain_fades_and_honors_live_mute() {
    let session = crate::api::LocalSession::mixer_session(0, 0.5, 10);
    let mut gain = MixerGain::new(1000, &session).unwrap();
    let mut f = [(1., -1.); 12];
    gain.apply(&mut f);
    assert_eq!(f[0].0, 0.);
    assert_eq!(f[11], (0.5, -0.5));
    session.set_mixer_gain(f32::NAN);
    gain.apply(&mut f);
    assert_eq!(f[11].0, 0.);
    assert!(MixerGain::new(1000, &crate::api::LocalSession::new()).is_none());
}
#[cfg(test)]
mod tests {
    #[test]
    fn pause_holds_then_resumes_without_a_gain_jump() {
        let mut p = super::PauseRamp::new(800);
        assert!(p.advance(true));
        assert_eq!(p.gain(), 0.75);
        assert!(p.advance(false));
        assert_eq!(p.gain(), 1.);
        for _ in 0..4 {
            assert!(p.advance(true));
        }
        assert!(!p.advance(true));
        assert_eq!(p.gain(), 0.);
        assert!(p.advance(false));
        assert_eq!(p.gain(), 0.25);
    }

    use super::*;
    use std::io::Cursor;
    #[test]
    fn stop_fades_across_callbacks_without_playing_the_prefetch_tail() {
        for rate in [44100, 48000, 96000, 192000] {
            let n = (rate as usize * 12).div_ceil(1000);
            let (mut tx, mut rx) = rtrb::RingBuffer::new(n + 40);
            for _ in 0..n + 40 {
                tx.push((1., -0.5)).unwrap();
            }
            let mut fade = StopFade::new(rate);
            let mut output = vec![(9., 9.); n + 200];
            let mut rendered = 0;
            for block in output.chunks_mut(97) {
                rendered += block.len();
                assert_eq!(fade.fill(&mut rx, block), rendered >= n);
            }
            assert_eq!(output[0], (1., -0.5));
            assert!(output
                .windows(2)
                .all(|w| w[0].0 >= w[1].0 && w[0].0 - w[1].0 < 0.004));
            assert!(output.iter().all(|&(l, r)| r == l * (-0.5)));
            assert!(output[n - 1..].iter().all(|&f| f == (0., 0.)));
            assert_eq!(rx.slots(), 40);
        }
    }
    #[test]
    fn stop_near_eof_or_empty_never_resumes() {
        for n in [0, 1, 3] {
            let (mut tx, mut rx) = rtrb::RingBuffer::new(8);
            for _ in 0..n {
                tx.push((1., 1.)).unwrap();
            }
            let mut fade = StopFade::new(44100);
            let mut block = [(9., 9.); 8];
            assert!(fade.fill(&mut rx, &mut block));
            if n == 3 {
                assert_eq!(block[..3], [(1., 1.), (0.5, 0.5), (0., 0.)]);
            } else {
                assert_eq!(block, [(0., 0.); 8]);
            }
            tx.push((1., 1.)).unwrap();
            assert!(fade.fill(&mut rx, &mut block));
            assert_eq!(block, [(0., 0.); 8]);
        }
    }

    fn fixture(s: &str) -> Vec<u8> {
        s.trim()
            .as_bytes()
            .as_chunks::<2>()
            .0
            .iter()
            .map(|x| u8::from_str_radix(std::str::from_utf8(x).unwrap(), 16).unwrap())
            .collect()
    }
    #[cfg(target_os = "linux")]
    fn queue_fixture(rate: u32, bits: u16, values: &[i32]) -> Track<i32> {
        let mut t =
            Track::<i32>::open(Box::new(Cursor::new(fixture(include_str!("flac.hex"))))).unwrap();
        t.format.sample_rate = rate;
        t.format.bit_depth = bits;
        t.first = Some(values.to_vec());
        t
    }
    #[cfg(target_os = "linux")]
    #[test]
    fn gapless_boundary_preserves_adjacent_samples_and_reopens_on_changes() {
        let mut groups = Group::partition(vec![
            queue_fixture(44100, 16, &[1, -1, 2, -2]),
            queue_fixture(44100, 16, &[3, -3]),
            queue_fixture(48000, 16, &[4, -4]),
            queue_fixture(48000, 24, &[5, -5]),
            queue_fixture(44100, 16, &[6, -6]),
        ]);
        assert_eq!(groups.len(), 4);
        assert_eq!(groups[0].count, 2);
        let mut pcm = Vec::new();
        while let Some(block) = groups[0].next().unwrap() {
            pcm.extend(block);
        }
        assert_eq!(pcm, [1, -1, 2, -2, 3, -3]);
        assert_eq!(groups[1].next().unwrap().unwrap(), [4, -4]);
    }
    #[cfg(target_os = "linux")]
    #[test]
    fn rate_depth_matrix_groups_only_neighbors() {
        let mut tracks = Vec::new();
        for r in [44100, 48000, 88200, 96000, 176400, 192000] {
            for bits in [16, 24] {
                for _ in 0..2 {
                    tracks.push(queue_fixture(r, bits, &[12, -12]));
                }
            }
        }
        let groups = Group::partition(tracks);
        assert_eq!(groups.len(), 12);
        assert!(groups.iter().all(|g| g.count == 2));
    }
    #[test]
    fn lossless_integer_path_retains_channel_order_and_low_bits() {
        for hex in [include_str!("flac.hex"), include_str!("m4a.hex")] {
            let mut t = Track::<i32>::open(Box::new(Cursor::new(fixture(hex)))).unwrap();
            let mut samples = Vec::new();
            while let Some(block) = t.next().unwrap() {
                samples.extend(block);
            }
            assert_eq!(samples, [4096i32 << 16, -8192i32 << 16].repeat(1024));
        }
    }
    #[test]
    #[cfg(target_os = "linux")]
    fn cursor_and_seek_follow_pcm_boundaries() {
        let stop = std::sync::atomic::AtomicBool::new(false);
        for hex in [include_str!("flac.hex"), include_str!("m4a.hex")] {
            let open = || Track::<i32>::open(Box::new(Cursor::new(fixture(hex)))).unwrap();
            let mut original = open();
            let mut all = vec![];
            while let Some(b) = original.next().unwrap() {
                all.extend(b);
            }
            let mut t = open();
            t.seek_ms(10, &stop).unwrap();
            let mut tail = vec![];
            while let Some(b) = t.next().unwrap() {
                tail.extend(b);
            }
            assert_eq!(tail, all[t.format.sample_rate as usize / 100 * 2..]);
            assert!(t.seek_ms(t.duration_ms, &stop).is_err());
        }
        let session = crate::api::LocalSession::at_position(500, false);
        *session.timeline.lock().unwrap() = (0, 48000, vec![1000, 2000]);
        session
            .frames
            .store(24000, std::sync::atomic::Ordering::Release);
        assert_eq!(session.cursor().index, 1);
        assert_eq!(session.cursor().position_ms, 0);
        assert_eq!(session.cursor().duration_ms, 2000);
        assert_eq!(session.completed_count(), 2);
        *session.timeline.lock().unwrap() = (2, 44100, vec![3000]);
        assert_eq!(session.completed_count(), 3);
        session.stop();
        assert_eq!(session.completed_count(), 0);
    }
    #[test]
    #[cfg(target_os = "linux")]
    fn wav_seek_discards_cached_first_packet() {
        let mut wav=b"RIFF\x28\0\0\0WAVEfmt \x10\0\0\0\x01\0\x01\0\x44\xac\0\0\x88\x58\x01\0\x02\0\x10\0data\x04\0\0\0\0\x40\0\xc0".to_vec();
        wav.truncate(44);
        wav[4..8].copy_from_slice(&(36 + 88200u32).to_le_bytes());
        wav[40..44].copy_from_slice(&88200u32.to_le_bytes());
        for i in 0..44100i32 {
            wav.extend_from_slice(&(i as i16).to_le_bytes());
        }
        let mut track = Track::<i32>::open(Box::new(Cursor::new(wav))).unwrap();
        track
            .seek_ms(501, &std::sync::atomic::AtomicBool::new(false))
            .unwrap();
        let block = track.next().unwrap().unwrap();
        assert_eq!(block[0], 22094 << 16);
        assert_eq!(block[0], block[1]);
    }
    #[test]
    fn paused_restart_does_not_consume_audio() {
        let token = crate::api::LocalSession::at_position(0, false);
        token.set_paused(true);
        let mut ramp = super::PauseRamp::for_start(48000, &token);
        assert!(!ramp.advance(true));
        assert_eq!(ramp.level, 0);
        assert!(ramp.advance(false));
        assert_eq!(ramp.level, 1);
        let seek = crate::api::LocalSession::at_position(900, false);
        assert_eq!(super::PauseRamp::for_start(44100, &seek).level, 0);
    }
    #[test]
    fn decodes_flac_and_alac_stereo() {
        for (codec, hex) in [
            (LocalCodec::Flac, include_str!("flac.hex")),
            (LocalCodec::Alac, include_str!("m4a.hex")),
        ] {
            let mut t = Track::<f32>::open(Box::new(Cursor::new(fixture(hex)))).unwrap();
            assert!(!t.floating);
            assert_eq!(t.codec, codec);
            assert_eq!(t.duration_ms, 23);
            let mut all = vec![];
            while let Some(block) = t.next().unwrap() {
                all.extend(block);
            }
            assert_eq!(all, [0.125, -0.25].repeat(1024));
        }
    }
    #[test]
    fn mono_wav_duplicates_and_corruption_is_rejected() {
        let mut wav=b"RIFF\x28\0\0\0WAVEfmt \x10\0\0\0\x01\0\x01\0\x44\xac\0\0\x88\x58\x01\0\x02\0\x10\0data\x04\0\0\0\0\x40\0\xc0".to_vec();
        let mut t = Track::<f32>::open(Box::new(Cursor::new(wav.clone()))).unwrap();
        assert_eq!(t.next().unwrap().unwrap(), [0.5, 0.5, -0.5, -0.5]);
        wav.truncate(7);
        assert!(Track::<f32>::open(Box::new(Cursor::new(wav))).is_err());
    }
    #[test]
    fn callback_zero_fills_underflow_and_recovers() {
        let (mut tx, mut rx) = rtrb::RingBuffer::new(2);
        let mut out = [(1., 1.); 3];
        for i in 1..4 {
            tx.push((i as f32, 0.)).unwrap();
            assert_eq!(render(&mut rx, &mut out), 1);
            assert_eq!(out, [(i as f32, 0.), (0., 0.), (0., 0.)]);
        }
    }
}
