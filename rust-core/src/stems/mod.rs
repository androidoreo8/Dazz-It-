//! Offline separation. Inference sees a single fixed window, never an entire song.
mod cache;
mod playback;
pub(crate) mod precision;
mod transform;

use crate::api::{PlayerError, StemRequest};
use crate::automix::ClockConverter;
use crate::decode::DecodeSession;
use cache::{Cache, Layout};
pub(crate) use playback::Playback;

type Result<T> = std::result::Result<T, PlayerError>;

pub(crate) fn invalid() -> PlayerError {
    PlayerError::Decode {
        msg: "Incompatible song or stem data".into(),
    }
}

pub(crate) fn commit_error(reason: &str, stem: &str, count: usize) -> PlayerError {
    PlayerError::Decode {
        msg: format!("{reason} stem={stem} count={count}"),
    }
}

fn convert(pcm: Vec<f32>, from: u32, to: u32, frames: usize) -> Vec<f32> {
    let mut out = if from == to {
        pcm
    } else {
        ClockConverter::new(from, to, 2).process(&pcm, true)
    };
    out.resize(frames * 2, 0.0);
    out
}

pub(crate) struct Preparation {
    source: DecodeSession,
    request: StemRequest,
    cache: Cache,
    skip: u64,
    position: u64,
    ready: u64,
    input_tail: Vec<f32>,
    output_tail: Vec<f32>,
    pending: Option<transform::Analysis>,
}

impl Preparation {
    pub(crate) fn open(source: DecodeSession, request: StemRequest) -> Result<Self> {
        let format = source.format();
        let rate = u64::from(format.sample_rate);
        let model = u64::from(request.model_rate);
        let frames = format.total_frames.ok_or_else(invalid)?;
        // DecodeSession consumes Opus pre-skip internally. Never trim it twice.
        let pre_skip = source.pre_skip();
        let delay = u64::from(request.delay).max(pre_skip);
        let usable = frames
            .checked_sub(delay + u64::from(request.padding))
            .ok_or_else(invalid)?;
        let start = request.start_ms.saturating_mul(rate) / 1000;
        let end = if request.end_ms == 0 {
            usable
        } else {
            request.end_ms.saturating_mul(rate) / 1000
        };
        if !(8000..=192000).contains(&rate)
            || !(8000..=96000).contains(&model)
            || !(1..=2).contains(&format.channels)
            || frames > u64::from(u32::MAX)
            || request.padding > format.sample_rate * 2
            || start >= end
            || end > usable
            || (request.fft != 0
                && (request.model_rate != 44100
                    || request.fft != transform::FFT as u32
                    || request.window != transform::SAMPLES as u32))
            || request.window > request.model_rate * 20
            || request.overlap < request.model_rate / 100
            || request.overlap > request.window / 2
            || request.window < request.model_rate / 4
        {
            return Err(invalid());
        }
        let total = end - start;
        let duration = total.saturating_mul(1000) / rate;
        let raw_duration = frames.saturating_mul(1000) / rate;
        if duration.abs_diff(request.duration_ms) > 1
            && (start != 0 || end != usable || raw_duration.abs_diff(request.duration_ms) > 1)
        {
            return Err(invalid());
        }
        let scale = |n: u32| (u64::from(n) * rate + model / 2) / model;
        let layout = Layout {
            rate: format.sample_rate,
            channels: format.channels,
            start,
            total,
            hop: scale(request.window - request.overlap),
            overlap: scale(request.overlap),
        };
        let cache = Cache::create(&request.root, &request.key, layout)?;
        let ready = cache.ready();
        // Regenerate just the last window to recover its overlap after a stop.
        let position = ready.saturating_sub(layout.hop);
        Ok(Self {
            source,
            request,
            cache,
            skip: delay - pre_skip + start + position,
            position,
            ready,
            input_tail: Vec::new(),
            output_tail: Vec::new(),
            pending: None,
        })
    }

    pub(crate) fn reserve(&self, limit: u64, free: u64, playing: &str) -> Result<()> {
        self.cache.reserve(limit, free, playing, self.ready)
    }

    pub(crate) fn progress(&self) -> u32 {
        self.cache.layout.progress(self.ready)
    }

    pub(crate) fn aligned(&mut self) -> Result<bool> {
        if self.skip > 0 {
            let n = self.skip.min(32768);
            let ch = self.cache.layout.channels as usize;
            if self.source.read_f32(n as usize)?.len() != n as usize * ch {
                return Err(invalid());
            }
            self.skip -= n;
        }
        Ok(self.skip == 0)
    }

    pub(crate) fn input(&mut self) -> Result<Vec<f32>> {
        let l = self.cache.layout;
        if self.skip > 0 || self.pending.is_some() || self.ready == l.total {
            return Err(invalid());
        }
        let window = (l.hop + l.overlap) as usize;
        let take = (l.total - self.position).min(window as u64) as usize;
        let mut pcm = std::mem::take(&mut self.input_tail);
        let missing = take - pcm.len() / 2;
        let data = self.source.read_f32(missing)?;
        if data.len() != missing * l.channels as usize {
            return Err(invalid());
        }
        if self.request.end_ms == 0 && self.position + l.hop >= l.total {
            let padding = self.request.padding as usize;
            if self.source.read_f32(padding + 1)?.len() != padding * l.channels as usize {
                return Err(invalid());
            }
        }
        if l.channels == 1 {
            pcm.extend(data.into_iter().flat_map(|x| [x, x]));
        } else {
            pcm.extend(data);
        }
        if take > l.hop as usize {
            self.input_tail = pcm[l.hop as usize * 2..].to_vec();
        }
        pcm.resize(window * 2, 0.0);
        let r = &self.request;
        let input = convert(pcm, l.rate, r.model_rate, r.window as usize);
        let (analysis, tensor) = transform::forward(input, r.fft as usize)?;
        self.pending = Some(analysis);
        Ok(tensor)
    }

    pub(crate) fn commit(&mut self, output: Vec<f32>) -> Result<()> {
        let l = self.cache.layout;
        let r = &self.request;
        let window = (l.hop + l.overlap) as usize;
        let analysis = self
            .pending
            .take()
            .ok_or_else(|| commit_error("state", "all", 0))?;
        let parts = analysis.inverse(output)?;
        let mut joined = vec![0.0; window * 6];
        for (i, part) in parts.into_iter().enumerate() {
            let native = convert(part, r.model_rate, l.rate, window);
            for (sample, value) in joined.as_chunks_mut::<3>().0.iter_mut().zip(native) {
                sample[i] = value;
            }
        }
        let count = l.hop.min(l.total - self.position);
        let end = self.position + count;
        if end > self.ready {
            crossfade(&mut joined, &self.output_tail);
            self.cache
                .write(self.position, &joined[..count as usize * 6])?;
            self.ready = end;
        }
        self.output_tail = joined[l.hop as usize * 6..].to_vec();
        self.position = end;
        Ok(())
    }
}

// Complementary raised cosines preserve a constant signal across the join.
fn crossfade(current: &mut [f32], tail: &[f32]) {
    let frames = tail.len() / 6;
    for (i, (new, old)) in current
        .as_chunks_mut::<6>()
        .0
        .iter_mut()
        .zip(tail.as_chunks::<6>().0)
        .enumerate()
    {
        let t = i as f32 / (frames - 1) as f32;
        let weight = 0.5 - 0.5 * (std::f32::consts::PI * t).cos();
        for (sample, last) in new.iter_mut().zip(old) {
            *sample = last + (*sample - last) * weight;
        }
    }
}

#[cfg(test)]
mod tests;
