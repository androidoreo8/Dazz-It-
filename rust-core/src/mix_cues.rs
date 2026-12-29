//! Bounded edge scans on the analysis worker, never on the output thread.
use crate::decode::DecodeSession;

#[derive(uniffi::Record, Debug, Clone)]
pub struct MixEdges {
    pub trim_start_ms: u64,
    pub trim_end_ms: u64,
    pub intro_immediate: bool,
    pub intro_silence_verified: bool,
    pub intro_attack_sharpness: f32,
    pub intro_bass_ratio: f32,
    pub outro_bass_ratio: f32,
    pub intro_vocal_density: f32,
    pub outro_vocal_density: f32,
    pub intro_rhythm_density: f32,
    pub outro_rhythm_density: f32,
    pub intro_brightness: f32,
    pub outro_brightness: f32,
    pub outro_fade_slope: f32,
    pub intro_rms_db: f32,
    pub outro_rms_db: f32,
    pub intro_sustained: bool,
}

fn audible(samples: &[f32]) -> bool {
    // A peak guard protects quiet, short transients inside a 10 ms window.
    let energy: f32 = samples.iter().map(|v| v * v).sum();
    energy > 1e-7 * samples.len() as f32 || samples.iter().any(|v| v.abs() >= 0.002)
}

#[derive(Default)]
struct Edge {
    first: Option<u64>,
    last: u64,
    low: f32,
    mid: f32,
    energy: f64,
    bass: f64,
    center: f64,
    high: f64,
    frames: usize,
    attack: f32,
    levels: Vec<f32>,
    onsets: usize,
    last_onset: usize,
}

impl Edge {
    fn push(&mut self, block: &[f32], channels: usize, rate: f32, start: u64, end: u64) {
        let active = audible(block);
        if active {
            self.first.get_or_insert(start);
            self.last = end;
        }
        if self.first.is_none() {
            return;
        }
        let bass_alpha = 1.0 - (-std::f32::consts::TAU * 160.0 / rate).exp();
        let mid_alpha = 1.0 - (-std::f32::consts::TAU * 3400.0 / rate).exp();
        let mut power = 0.0;
        for frame in block.chunks_exact(channels) {
            let l = frame[0];
            let r = frame[channels - 1];
            let x = (l + r) * 0.5;
            self.low += bass_alpha * (x - self.low);
            self.mid += mid_alpha * (x - self.mid);
            power += (l * l + r * r) * 0.5;
            self.bass += f64::from(self.low * self.low);
            self.center += f64::from((self.mid - self.low).powi(2));
            self.high += f64::from((x - self.mid).powi(2));
        }
        let frames = block.len() / channels;
        self.frames += frames;
        self.energy += f64::from(power);
        let rms = (power / frames.max(1) as f32).sqrt();
        let prev = self.levels.last().copied().unwrap_or_default();
        let rise = (rms - prev).max(0.0);
        let n = self.levels.len();
        if n < 10 {
            self.attack = self.attack.max(rise);
        }
        if rise > 0.005 + prev * 0.45 && n >= self.last_onset + 9 {
            self.onsets += 1;
            self.last_onset = n;
        }
        self.levels.push(rms);
    }

    fn ratio(&self, energy: f64) -> f32 {
        (energy / self.energy.max(1e-12)).clamp(0.0, 1.0) as f32
    }

    fn db(&self) -> f32 {
        (10.0 * (self.energy / self.frames.max(1) as f64).max(1e-10).log10()) as f32
    }

    fn rhythm(&self) -> f32 {
        (self.onsets as f32 * 20.0 / self.levels.len().max(100) as f32).min(1.0)
    }

    fn sustained(&self) -> bool {
        self.levels.len() >= 300 && self.levels[..300].iter().all(|&v| v > 0.002)
    }

    fn fade(&self) -> f32 {
        let n = self.levels.len();
        if n < 100 {
            return 0.0;
        }
        let width = n / 4;
        let head: f32 = self.levels[..width].iter().sum();
        let tail: f32 = self.levels[n - width..].iter().sum();
        (1.0 - tail / head.max(1e-6)).clamp(0.0, 1.0)
    }
}

fn describe(intro: Edge, outro: Edge, duration: u64) -> MixEdges {
    let start = intro.first.unwrap_or_default();
    MixEdges {
        trim_start_ms: start.saturating_sub(50),
        trim_end_ms: if outro.last > start + 1000 {
            (outro.last + 80).min(duration)
        } else {
            0
        },
        intro_immediate: intro.first.is_some() && start <= 50,
        intro_silence_verified: intro.first.is_some(),
        intro_attack_sharpness: (intro.attack * 6.0).min(1.0),
        intro_bass_ratio: intro.ratio(intro.bass),
        outro_bass_ratio: outro.ratio(outro.bass),
        intro_vocal_density: intro.ratio(intro.center),
        outro_vocal_density: outro.ratio(outro.center),
        intro_rhythm_density: intro.rhythm(),
        outro_rhythm_density: outro.rhythm(),
        intro_brightness: intro.ratio(intro.high),
        outro_brightness: outro.ratio(outro.high),
        outro_fade_slope: outro.fade(),
        intro_rms_db: intro.db(),
        outro_rms_db: outro.db(),
        intro_sustained: intro.sustained(),
    }
}

fn scan(session: &mut DecodeSession) -> Option<MixEdges> {
    let format = session.format();
    let duration = format.duration_ms?;
    let hop = (format.sample_rate as usize / 100).max(1);
    let channels = usize::from(format.channels);
    let rate = format.sample_rate as f32;
    let target = duration.saturating_sub(14_000);
    let mut intro = Edge::default();
    let mut outro = Edge::default();
    let mut sought = false;
    while session.position_ms() < duration {
        let t = session.position_ms();
        if !sought && t >= 12_000 && t < target {
            sought = true;
            let Ok(actual) = session.seek_ms(target) else {
                break;
            };
            if actual.abs_diff(target) > 2000 {
                break;
            }
            continue;
        }
        let block = session.read_f32(hop).ok()?;
        if block.is_empty() {
            break;
        }
        let end = session.position_ms();
        if t < 12_000 {
            intro.push(&block, channels, rate, t, end);
        }
        if t >= target {
            outro.push(&block, channels, rate, t, end);
        }
    }
    let mut edges = describe(intro, outro, duration);
    if session.position_ms().saturating_add(20) < duration {
        edges.trim_end_ms = 0;
    }
    Some(edges)
}

/// Takes ownership of an independently opened file descriptor.
pub fn analyze_mix_edges(fd: i32) -> Option<MixEdges> {
    scan(&mut DecodeSession::open_fd(fd, None).ok()?)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn verified_zero_is_distinct_from_an_unknown_or_padded_start() {
        let mut intro = Edge::default();
        let mut outro = Edge::default();
        for i in 0..400 {
            let level = if i < 10 { 0.0 } else { 0.1 };
            intro.push(&[level; 80], 1, 8000.0, i * 10, i * 10 + 10);
            outro.push(
                &[0.2 - i as f32 * 0.0005; 80],
                1,
                8000.0,
                i * 10,
                i * 10 + 10,
            );
        }
        let edges = describe(intro, outro, 4000);
        assert_eq!(edges.trim_start_ms, 50);
        assert!(edges.intro_silence_verified && !edges.intro_immediate);
        assert!(edges.intro_bass_ratio > 0.9 && edges.intro_sustained);
        assert!(edges.outro_fade_slope > 0.7);
        assert!((edges.intro_rms_db + 20.0).abs() < 0.1);
        let mut immediate = Edge::default();
        immediate.push(&[0.003; 80], 1, 8000.0, 0, 10);
        let edges = describe(immediate, Edge::default(), 4000);
        assert!(edges.intro_immediate && edges.intro_silence_verified);
        assert_eq!(edges.trim_start_ms, 0);
        assert!(!describe(Edge::default(), Edge::default(), 4000).intro_silence_verified);
    }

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
