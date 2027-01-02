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
use std::fs::{self, File};
use std::io::{BufReader, BufWriter, Read, Write};
use std::path::Path;

const STEM_NAMES: [&str; 4] = ["vocals", "drums", "bass", "other"];
const STREAM_FRAMES: usize = 16384;

type Result<T> = std::result::Result<T, PlayerError>;

fn cache_io(_: std::io::Error) -> PlayerError {
    PlayerError::Io {
        msg: "Stem cache unavailable".into(),
    }
}

fn write_f32_file(path: &Path, values: &[f32]) -> Result<()> {
    let mut writer = BufWriter::new(File::create(path).map_err(cache_io)?);
    for value in values {
        writer.write_all(&value.to_le_bytes()).map_err(cache_io)?;
    }
    writer.flush().map_err(cache_io)
}

fn read_f32_file(path: &Path, len: usize) -> Result<Vec<f32>> {
    let mut reader = BufReader::new(File::open(path).map_err(cache_io)?);
    let mut out = vec![0.0f32; len];
    let mut bytes = [0u8; 4];
    for slot in &mut out {
        reader.read_exact(&mut bytes).map_err(cache_io)?;
        *slot = f32::from_le_bytes(bytes);
    }
    Ok(out)
}

fn read_f32_chunk(reader: &mut BufReader<File>, out: &mut [f32]) -> Result<()> {
    let mut bytes = [0u8; 4];
    for slot in out {
        reader.read_exact(&mut bytes).map_err(cache_io)?;
        *slot = f32::from_le_bytes(bytes);
    }
    Ok(())
}

fn convert_to_file(
    from: u32,
    to: u32,
    input: &[f32],
    target_frames: usize,
    path: &Path,
) -> Result<()> {
    let mut writer = BufWriter::new(File::create(path).map_err(cache_io)?);
    let target_samples = target_frames * 2;
    let mut written = 0usize;
    {
        let mut emit = |samples: &[f32]| -> Result<bool> {
            let take = samples.len().min(target_samples.saturating_sub(written));
            for value in &samples[..take] {
                writer.write_all(&value.to_le_bytes()).map_err(cache_io)?;
            }
            written += take;
            Ok(written >= target_samples)
        };
        if from == to {
            emit(input)?;
        } else {
            let mut converter = ClockConverter::new(from, to, 2);
            let step = STREAM_FRAMES * 2;
            let chunks = input.chunks(step);
            let count = chunks.len();
            for (i, chunk) in chunks.enumerate() {
                let out = converter.process(chunk, i + 1 == count);
                if emit(&out)? {
                    break;
                }
            }
        }
    }
    let zero = 0.0f32.to_le_bytes();
    while written < target_samples {
        writer.write_all(&zero).map_err(cache_io)?;
        written += 1;
    }
    writer.flush().map_err(cache_io)
}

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
    total: Option<Vec<f32>>,
    seen_mask: u8,
    pending_range: Option<PlayerError>,
}

impl Drop for Preparation {
    fn drop(&mut self) {
        self.cache.clean_temp();
    }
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
            total: None,
            seen_mask: 0,
            pending_range: None,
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

    fn reset_pending(&mut self) {
        self.pending = None;
        self.total = None;
        self.seen_mask = 0;
        self.pending_range = None;
        self.cache.clean_temp();
    }

    /// Stream one Spleeter stem estimate (0=vocals, 1=drums, 2=bass, 3=other).
    /// Returns true once all four stems are received and the window is committed.
    pub(crate) fn commit_stem(&mut self, stem: u8, mut estimates: Vec<f32>) -> Result<bool> {
        let index = usize::from(stem);
        let bit = 1u8.checked_shl(u32::from(stem)).unwrap_or(0);
        if index >= 4
            || self.seen_mask & bit != 0
            || !matches!(self.pending, Some(transform::Analysis::Spleeter(_)))
        {
            return Err(commit_error("state", "all", 0));
        }
        let name = STEM_NAMES[index];
        if estimates.len() != transform::STRIDE {
            self.reset_pending();
            return Err(commit_error("length", name, estimates.len() * 4));
        }
        if let Err(err) = transform::check_stem_estimates(name, &estimates, transform::STRIDE, true)
        {
            if matches!(&err, PlayerError::Decode { msg } if msg.starts_with("nonfinite ")) {
                self.reset_pending();
                return Err(err);
            }
            self.pending_range = Some(err);
        }
        let total = self
            .total
            .get_or_insert_with(|| vec![1e-10f32; transform::STRIDE]);
        for (value, sum) in estimates.iter_mut().zip(total.iter_mut()) {
            let clamped = value.max(0.0);
            *value = clamped * clamped;
            *sum += *value;
        }
        if index < 3 {
            let path = self.cache.temp_path(&format!("stem-{index}"));
            if let Err(err) = write_f32_file(&path, &estimates) {
                self.reset_pending();
                return Err(err);
            }
        }
        drop(estimates);
        self.seen_mask |= bit;
        if self.seen_mask != 0b1111 {
            return Ok(false);
        }
        let analysis = self
            .pending
            .take()
            .ok_or_else(|| commit_error("state", "all", 0))?;
        let total = self
            .total
            .take()
            .ok_or_else(|| commit_error("state", "all", 0))?;
        let range_error = self.pending_range.take();
        self.seen_mask = 0;
        if let Some(err) = range_error {
            self.cache.clean_temp();
            return Err(err);
        }
        let result = self.finalize_spleeter(analysis, total);
        self.cache.clean_temp();
        result.map(|()| true)
    }

    fn finalize_spleeter(&mut self, analysis: transform::Analysis, total: Vec<f32>) -> Result<()> {
        let l = self.cache.layout;
        let r = &self.request;
        let window = (l.hop + l.overlap) as usize;
        for i in 0..3 {
            let power_path = self.cache.temp_path(&format!("stem-{i}"));
            let mut mask = read_f32_file(&power_path, transform::STRIDE)?;
            let _ = fs::remove_file(&power_path);
            for (value, &sum) in mask.iter_mut().zip(&total) {
                *value = (*value + 2.5e-11) / sum;
            }
            let part = analysis.inverse_one(&mask)?;
            drop(mask);
            let pcm_path = self.cache.temp_path(&format!("stem-pcm-{i}"));
            convert_to_file(r.model_rate, l.rate, &part, window, &pcm_path)?;
        }
        drop(total);
        drop(analysis);
        let mut readers = [
            BufReader::new(File::open(self.cache.temp_path("stem-pcm-0")).map_err(cache_io)?),
            BufReader::new(File::open(self.cache.temp_path("stem-pcm-1")).map_err(cache_io)?),
            BufReader::new(File::open(self.cache.temp_path("stem-pcm-2")).map_err(cache_io)?),
        ];
        let count = l.hop.min(l.total - self.position) as usize;
        let end = self.position + count as u64;
        let write_chunk = end > self.ready;
        let final_path = self.cache.chunk_path(self.position);
        let partial_path = final_path.with_extension("partial");
        let mut writer = if write_chunk {
            Some(BufWriter::new(
                File::create(&partial_path).map_err(cache_io)?,
            ))
        } else {
            None
        };
        let mut hasher = crc32fast::Hasher::new();
        let mut new_tail = Vec::with_capacity(l.overlap as usize * 6);
        let mut stem_buf = vec![0.0f32; STREAM_FRAMES * 2];
        let mut block = Vec::with_capacity(STREAM_FRAMES * 6);
        let mut frame = 0usize;
        while frame < window {
            let n = STREAM_FRAMES.min(window - frame);
            block.clear();
            block.resize(n * 6, 0.0);
            for (i, reader) in readers.iter_mut().enumerate() {
                read_f32_chunk(reader, &mut stem_buf[..n * 2])?;
                for (dst, &val) in block
                    .as_chunks_mut::<3>()
                    .0
                    .iter_mut()
                    .zip(&stem_buf[..n * 2])
                {
                    dst[i] = val;
                }
            }
            if write_chunk {
                crossfade_at(&mut block, &self.output_tail, frame);
                let out_frames = count.saturating_sub(frame).min(n);
                if let Some(w) = writer.as_mut() {
                    let mut encoded = Vec::with_capacity(out_frames * 12);
                    for x in &block[..out_frames * 6] {
                        if !x.is_finite() {
                            return Err(commit_error("nonfinite", "all", 1));
                        }
                        encoded.extend_from_slice(&((x * 32768.0).round() as i16).to_le_bytes());
                    }
                    hasher.update(&encoded);
                    w.write_all(&encoded).map_err(cache_io)?;
                }
            }
            let hop = l.hop as usize;
            if frame + n > hop {
                let start = hop.saturating_sub(frame);
                new_tail.extend_from_slice(&block[start * 6..]);
            }
            frame += n;
        }
        drop(readers);
        if let Some(mut w) = writer {
            w.write_all(&hasher.finalize().to_le_bytes())
                .map_err(cache_io)?;
            w.flush().map_err(cache_io)?;
            drop(w);
            fs::rename(&partial_path, &final_path).map_err(cache_io)?;
            self.ready = end;
        }
        self.output_tail = new_tail;
        self.position = end;
        Ok(())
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
            crossfade_at(&mut joined, &self.output_tail, 0);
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
#[cfg(test)]
fn crossfade(current: &mut [f32], tail: &[f32]) {
    crossfade_at(current, tail, 0);
}

fn crossfade_at(current: &mut [f32], tail: &[f32], start_frame: usize) {
    let frames = tail.len() / 6;
    if start_frame >= frames {
        return;
    }
    for (offset, new) in current.as_chunks_mut::<6>().0.iter_mut().enumerate() {
        let i = start_frame + offset;
        if i >= frames {
            break;
        }
        let old = &tail[i * 6..i * 6 + 6];
        let t = i as f32 / (frames - 1) as f32;
        let weight = 0.5 - 0.5 * (std::f32::consts::PI * t).cos();
        for (sample, last) in new.iter_mut().zip(old) {
            *sample = last + (*sample - last) * weight;
        }
    }
}

#[cfg(test)]
mod tests;
