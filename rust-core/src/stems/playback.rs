use super::cache::Cache;
use super::Result;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

struct Segment {
    start: u64,
    samples: Vec<u8>,
}

#[derive(Default)]
struct Buffer {
    segments: Vec<Arc<Segment>>,
    next_frame: Option<u64>,
    fade: u64,
}

pub(crate) struct Playback {
    cache: Cache,
    wanted: AtomicU64,
    buffer: Mutex<Buffer>,
}

impl Playback {
    pub(crate) fn open(root: &str, key: &str) -> Result<Self> {
        Ok(Self {
            cache: Cache::open(root, key)?,
            wanted: AtomicU64::new(0),
            buffer: Mutex::default(),
        })
    }

    pub(crate) fn progress(&self) -> u32 {
        self.cache.layout.progress(self.cache.ready())
    }

    pub(crate) fn prefetch(&self) {
        let l = self.cache.layout;
        let start = self.wanted.load(Ordering::Relaxed) / l.hop * l.hop;
        let mut segments = Vec::with_capacity(2);
        for frame in [start, start + l.hop] {
            if frame >= l.total {
                break;
            }
            let loaded = self
                .buffer
                .lock()
                .unwrap()
                .segments
                .iter()
                .find(|s| s.start == frame)
                .cloned();
            if let Some(segment) = loaded {
                segments.push(segment);
            } else if let Some(samples) = self.cache.read(frame) {
                segments.push(Arc::new(Segment {
                    start: frame,
                    samples,
                }));
            } else {
                break;
            }
        }
        let mut guard = self.buffer.lock().unwrap();
        std::mem::swap(&mut guard.segments, &mut segments);
    }

    pub(crate) fn mix(
        &self,
        pcm: &mut [f32],
        pts_us: i64,
        rate: u32,
        channels: u8,
        levels: [f32; 4],
    ) -> bool {
        let l = self.cache.layout;
        if levels == [1.0; 4]
            || levels.iter().any(|x| !(0.0..=2.0).contains(x))
            || rate != l.rate
            || channels != l.channels
            || pts_us < 0
            || !pcm.len().is_multiple_of(channels as usize)
        {
            return false;
        }
        let absolute = (pts_us as u64)
            .saturating_mul(u64::from(rate))
            .saturating_add(500_000)
            / 1_000_000;
        let first = absolute.saturating_sub(l.start);
        self.wanted.store(first, Ordering::Relaxed);
        let Ok(mut buffer) = self.buffer.try_lock() else {
            return false;
        };
        let ramp = u64::from(rate) / 100;
        if buffer.next_frame != Some(absolute) {
            buffer.fade = ramp;
        }
        buffer.next_frame = Some(absolute + (pcm.len() / channels as usize) as u64);
        let mut changed = false;
        let mut fade = buffer.fade;
        for (offset, frame) in pcm.chunks_exact_mut(channels as usize).enumerate() {
            let Some(pos) = (absolute + offset as u64).checked_sub(l.start) else {
                continue;
            };
            let start = pos / l.hop * l.hop;
            let Some(segment) = buffer.segments.iter().find(|s| s.start == start) else {
                fade = 0;
                continue;
            };
            let frontier = buffer.segments.last().unwrap().start + l.hop;
            fade = (fade + 1).min(ramp);
            if frontier < l.total {
                fade = fade.min(frontier.saturating_sub(pos + 1));
            }
            let base = (pos - segment.start) as usize * 12;
            let Some(data) = segment.samples.get(base..base + 12) else {
                continue;
            };
            if fade == 0 {
                continue;
            }
            for (c, sample) in frame.iter_mut().enumerate() {
                let part = |i: usize| {
                    let j = c * 6 + i * 2;
                    f32::from(i16::from_le_bytes([data[j], data[j + 1]])) / 32768.0
                };
                let parts = [part(0), part(1), part(2)];
                *sample = remix(*sample, parts, levels, fade as f32 / ramp as f32);
            }
            changed = true;
        }
        buffer.fade = fade;
        changed
    }
}

fn remix(original: f32, parts: [f32; 3], levels: [f32; 4], wet: f32) -> f32 {
    let [v, d, b] = parts;
    let other = original - (v + d + b);
    let delta = [v, d, b, other]
        .iter()
        .zip(levels)
        .map(|(part, gain)| part * (gain - 1.0))
        .sum::<f32>();
    original + wet * delta
}

#[test]
fn residual_reconstructs_and_mutes_cancel() {
    let parts = [0.25, -0.125, 0.0625];
    let original = -0.375;
    let mut sum = 0.0;
    for i in 0..4 {
        let mut solo = [0.0; 4];
        solo[i] = 1.0;
        sum += remix(original, parts, solo, 1.0);
    }
    assert_eq!(sum, original);
    assert_eq!(remix(original, parts, [0.0; 4], 1.0), 0.0);
}
