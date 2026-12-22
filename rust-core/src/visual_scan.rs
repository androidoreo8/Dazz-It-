//! Independent, cancellable visual pre-scan. No playback handles or output writes.
use crate::api::{PlayerError, VisualNote};
use crate::local::PacketSource;
use crc32fast::Hasher;
use rand_chacha::{
    rand_core::{RngCore, SeedableRng},
    ChaCha8Rng,
};
use rustfft::{num_complex::Complex32, Fft, FftPlanner};
use std::{f32::consts::PI, sync::Arc};

const N: usize = 4096;
const SHORT: usize = 1024;
#[derive(Default, Clone, Copy)]
struct Frame {
    flux: f32,
    rms: f32,
    centroid: f32,
    accents: [f32; 3],
    bass: f32,
}

pub(crate) struct Scanner {
    source: PacketSource,
    rate: usize,
    width: usize,
    stride: usize,
    fft: Arc<dyn Fft<f32>>,
    bins: Vec<Complex32>,
    scratch: Vec<Complex32>,
    blackman: Vec<f32>,
    short_fft: Arc<dyn Fft<f32>>,
    short_bins: Vec<Complex32>,
    hann: Vec<f32>,
    window: Vec<f32>,
    prior: Vec<f32>,
    frames: Vec<Frame>,
    samples: usize,
    hash: Hasher,
}
impl Scanner {
    pub(crate) fn open(fd: i32) -> Result<Self, PlayerError> {
        let source = PacketSource::open(fd)?;
        let fmt = source.format();
        let rate = fmt.sample_rate as usize;
        let width = usize::from(fmt.bit_depth) / 8;
        if !(16000..=96000).contains(&rate)
            || !(2..=3).contains(&width)
            || !(1..=2).contains(&fmt.channels)
        {
            return Err(PlayerError::Decode {
                msg: "Use live visual timing for this format".into(),
            });
        }
        let fft = FftPlanner::<f32>::new().plan_fft_forward(N);
        let short_fft = FftPlanner::<f32>::new().plan_fft_forward(SHORT);
        let scratch = vec![
            Complex32::default();
            fft.get_inplace_scratch_len()
                .max(short_fft.get_inplace_scratch_len())
        ];
        Ok(Self {
            source,
            rate,
            width,
            stride: width * usize::from(fmt.channels),
            fft,
            scratch,
            bins: vec![Complex32::default(); N],
            blackman: (0..N)
                .map(|i| {
                    let phase = 2.0 * PI * i as f32 / (N - 1) as f32;
                    0.42 - 0.5 * phase.cos() + 0.08 * (2.0 * phase).cos()
                })
                .collect(),
            short_fft,
            short_bins: vec![Complex32::default(); SHORT],
            hann: (0..SHORT)
                .map(|i| 0.5 - 0.5 * (2.0 * PI * i as f32 / SHORT as f32).cos())
                .collect(),
            window: Vec::with_capacity(N),
            prior: vec![0.0; N / 2 + SHORT / 2],
            frames: Vec::new(),
            samples: 0,
            hash: Hasher::new(),
        })
    }
    pub(crate) fn batch(&mut self) -> Result<bool, PlayerError> {
        for _ in 0..16 {
            let Some(bytes) = self.source.next_packet(60000)? else {
                return Ok(true);
            };
            if self.samples < self.rate * 2 {
                self.hash.update(&bytes[16..]);
            }
            for frame in bytes[16..].chunks_exact(self.stride) {
                let mono = frame
                    .chunks_exact(self.width)
                    .map(|b| {
                        let mut sample = [0; 4];
                        sample[4 - b.len()..].copy_from_slice(b);
                        i32::from_le_bytes(sample) as f32 / 2147483648.0
                    })
                    .sum::<f32>()
                    / (self.stride / self.width) as f32;
                self.window.push(mono);
                self.samples += 1;
                if self.window.len() == N {
                    self.analyse();
                }
            }
            if self.samples > self.rate * 900 {
                return Err(PlayerError::Decode {
                    msg: "Visual scan budget exceeded".into(),
                });
            }
        }
        Ok(false)
    }
    fn analyse(&mut self) {
        let mut rms = 0.0;
        for ((bin, &x), &w) in self.bins.iter_mut().zip(&self.window).zip(&self.blackman) {
            rms += x * x;
            *bin = Complex32::new(x * w, 0.0);
        }
        self.fft
            .process_with_scratch(&mut self.bins, &mut self.scratch);
        let center = (N - SHORT) / 2;
        for ((bin, &x), &w) in self
            .short_bins
            .iter_mut()
            .zip(&self.window[center..])
            .zip(&self.hann)
        {
            *bin = Complex32::new(x * w, 0.0);
        }
        self.short_fft
            .process_with_scratch(&mut self.short_bins, &mut self.scratch);
        let mut bands = [0.0_f32; 7];
        let mut sum = 0.0;
        let mut centroid = 0.0;
        let mut bass = 0.0;
        let (low, high) = self.prior.split_at_mut(N / 2);
        for (bins, previous, first, last) in [
            (&self.bins, low, 20, 500),
            (&self.short_bins, high, 500, 16001),
        ] {
            let n = bins.len();
            let mut left = 0.0_f32;
            for (i, bin) in bins.iter().take(n / 2).enumerate() {
                let hz = i * self.rate / n;
                if hz < first || hz >= last {
                    continue;
                }
                let band = match hz {
                    20..=59 => 0,
                    60..=249 => 1,
                    250..=499 => 2,
                    500..=1999 => 3,
                    2000..=3999 => 4,
                    4000..=5999 => 5,
                    _ => 6,
                };
                let magnitude = bin.norm() / n as f32;
                let power = (50.0 * magnitude).ln_1p();
                // Compare to the previous frame's three-bin maximum before overwriting it.
                let baseline = left
                    .max(previous[i])
                    .max(previous.get(i + 1).copied().unwrap_or(0.0));
                left = previous[i];
                previous[i] = power;
                bands[band] += (power - baseline).max(0.0);
                if band < 2 {
                    bass += magnitude * magnitude;
                }
                centroid += magnitude * hz as f32;
                sum += magnitude;
            }
        }
        let accents = [
            bands[0] + bands[1],
            (bands[2] + bands[3]) * 0.48,
            (bands[4] + bands[5] + bands[6]) * 0.18,
        ];
        self.frames.push(Frame {
            flux: accents.iter().sum(),
            accents,
            bass,
            rms: (rms / N as f32).sqrt(),
            centroid: centroid / sum.max(0.000001),
        });
        let hop = (self.frames.len() * self.rate / 100) - (self.frames.len() - 1) * self.rate / 100;
        self.window.copy_within(hop.., 0);
        self.window.truncate(N - hop);
    }
    pub(crate) fn compile(&self, density: f32) -> Vec<VisualNote> {
        score(
            &self.frames,
            N as i64 * 500 / self.rate as i64,
            self.hash.clone().finalize(),
            density,
        )
    }
}

// Interleaved spectral flux, RMS and brightness at 10 ms per frame.
pub(crate) fn live(samples: &[f32], density: f32) -> Vec<VisualNote> {
    if samples.len() > 4800 || samples.iter().any(|v| !v.is_finite()) {
        return Vec::new();
    }
    let frames: Vec<_> = samples
        .as_chunks::<3>()
        .0
        .iter()
        .map(|v| Frame {
            flux: v[0],
            rms: v[1],
            centroid: v[2],
            ..Frame::default()
        })
        .collect();
    score(&frames, 0, frames.len() as u32, density)
}

fn score(frames: &[Frame], delay: i64, seed: u32, density: f32) -> Vec<VisualNote> {
    let mut rng = ChaCha8Rng::seed_from_u64(seed.into());
    let peaks = onsets(frames);
    let events = grid(&peaks, delay);
    let mut notes = Vec::new();
    let mut flow = Flow::new(&mut rng);
    let mut skip = 0;
    let mut phrase = 0;
    let mut boundary = 0;
    let mut energy = 0.0;
    let mut last_combo = 0;
    let mean = frames.iter().map(|x| x.rms).sum::<f32>() / frames.len().max(1) as f32;
    for (i, &(time, period, index)) in events.iter().enumerate() {
        if time < skip || time < 300 {
            continue;
        }
        let start = time >= boundary;
        if start {
            boundary = time + period * 16;
            phrase += 1;
            let slice = &frames[index..(index + (period * 16 / 10) as usize).min(frames.len())];
            let level = slice.iter().map(|f| f.rms).sum::<f32>() / slice.len() as f32;
            let change = (slice.last().unwrap().centroid - slice[0].centroid).abs() / 16000.0;
            energy = ((level / mean.max(0.0001) - 0.4) * 0.7 + change).clamp(0.0, 1.0);
        }
        if !start && density < 0.8 && time - flow.last < period / 2 {
            continue;
        }
        let gap = events.get(i + 1).map_or(period, |n| n.0 - time);
        let beat = (period / 10) as usize;
        let sustain = if period < 420 { beat / 2 } else { beat };
        let slice = &frames[index..(index + 4 * beat).min(frames.len())];
        let base = slice[0].rms.max(0.0001);
        let held = slice.len() >= sustain
            && slice[..sustain]
                .iter()
                .filter(|f| f.rms > base * 0.55)
                .count()
                * 5
                >= sustain * 4;
        let spinner = slice.len() == 4 * beat
            && held
            && gap >= period * 4
            && slice[3 * beat..].iter().map(|x| x.rms).sum::<f32>() > base * beat as f32 * 1.5
            && slice[3 * beat..].iter().map(|x| x.flux).sum::<f32>()
                > slice[..beat].iter().map(|x| x.flux).sum::<f32>();
        let (kind, duration, repeats) = if spinner {
            (2, period * 4, 0)
        } else if held && gap >= period / 2 {
            let ticks = [8, 4, 3, 2, 1]
                .into_iter()
                .find(|&n| period * n / 4 + period / 8 <= gap)
                .unwrap_or(1);
            let pulses = slice[..sustain]
                .windows(3)
                .filter(|w| {
                    w[1].flux > w[0].flux
                        && w[1].flux > w[2].flux
                        && w[1].flux > slice[0].flux * 0.45
                })
                .count();
            (
                1,
                ticks * period / 4,
                pulses.min((ticks / 2).min(3) as usize) as u8,
            )
        } else {
            (0, 0, 0)
        };
        if start || time - last_combo >= period * 6 || flow.reset {
            flow.combo = 0;
            flow.color = (flow.color + 1) % 4;
            last_combo = time;
        }
        let mut note = VisualNote {
            time_ms: time,
            end_ms: time + duration,
            period_ms: period,
            phrase,
            energy: accent_energy(frames, index, energy),
            accents: frames[index].accents.to_vec(),
            kind,
            repeats,
            combo: flow.combo + 1,
            color: flow.color,
            points: Vec::new(),
        };
        flow.place(&mut note, &mut rng);
        skip = time + duration + (period as f32 / (8.0 * density.clamp(0.5, 1.5))) as i64;
        notes.push(note);
    }
    notes
}

// Contrast over the last 400 ms vs the previous three seconds. A bass impact
// with a falling centroid survives even when mastering flattens the RMS.
fn accent_energy(frames: &[Frame], index: usize, phrase: f32) -> f32 {
    let past = &frames[index.saturating_sub(300)..index];
    if past.is_empty() {
        return phrase;
    }
    let now = &frames[index..(index + 40).min(frames.len())];
    let mean =
        |part: &[Frame], f: fn(&Frame) -> f32| part.iter().map(f).sum::<f32>() / part.len() as f32;
    let impact = mean(now, |x| x.bass) > (mean(past, |x| x.bass) + 1e-9) * 3.55
        && mean(past, |x| x.centroid) - mean(now, |x| x.centroid) > 650.0;
    if impact {
        return 1.0;
    }
    let ratio = mean(now, |x| x.rms) / mean(past, |x| x.rms).max(0.0001);
    (phrase * 0.7 + ratio.min(2.0) * 0.25).clamp(0.0, 1.0)
}

fn onsets(frames: &[Frame]) -> Vec<f32> {
    let mut peaks = vec![0.0; frames.len()];
    let mut last: Option<usize> = None;
    for (i, w) in frames.windows(3).enumerate() {
        let j = i + 1;
        let local = &frames[j.saturating_sub(20)..(j + 21).min(frames.len())];
        let avg = local.iter().map(|x| x.flux).sum::<f32>() / local.len() as f32;
        if w[1].flux > avg * 1.55 + 0.001 && w[1].flux > w[0].flux && w[1].flux >= w[2].flux {
            if let Some(old) = last {
                if j - old < 3 {
                    if peaks[old] >= w[1].flux {
                        continue;
                    }
                    peaks[old] = 0.0;
                }
            }
            peaks[j] = w[1].flux;
            last = Some(j);
        }
    }
    peaks
}

// Estimate each 8-second region using an overlapping 12-second window.
// A continuity cost suppresses octave flips without fixing the tempo.
fn grid(peaks: &[f32], delay: i64) -> Vec<(i64, i64, usize)> {
    let mut out = Vec::new();
    let mut previous = 50usize;
    for base in (0..peaks.len()).step_by(800) {
        let low = base.saturating_sub(200);
        let window = &peaks[low..(base + 1000).min(peaks.len())];
        let mut best = 0.0;
        let mut period = previous;
        for lag in 17..=133usize {
            let dot = window
                .iter()
                .zip(window.iter().skip(lag))
                .map(|(a, b)| a * b)
                .sum::<f32>();
            let value = dot / (1.0 + 0.015 * lag.abs_diff(previous) as f32);
            if value > best {
                best = value;
                period = lag;
            }
        }
        if best <= 0.0 {
            continue;
        }
        previous = period;
        let mut dp = vec![0.0_f32; window.len()];
        let mut anchor = 0;
        for i in 0..window.len() {
            let mut parent = 0.0_f32;
            for lag in period - 2..=period + 2 {
                if i >= lag {
                    parent = parent.max(dp[i - lag] * (1.0 - 0.05 * lag.abs_diff(period) as f32));
                }
            }
            dp[i] = window[i] + parent * 0.9;
            if dp[i] > dp[anchor] {
                anchor = i;
            }
        }
        let beat = period as i64 * 10;
        let start = (low + anchor) as i64 * 10 + delay;
        for (i, &peak) in peaks.iter().enumerate().skip(base).take(800) {
            if peak <= 0.0 {
                continue;
            }
            let at = i as i64 * 10 + delay;
            let snapped = [1, 2, 3, 4, 6, 8]
                .into_iter()
                .map(|d| {
                    let unit = beat as f64 / d as f64;
                    start + (((at - start) as f64 / unit).round() * unit).round() as i64
                })
                .min_by_key(|v| (v - at).abs())
                .unwrap();
            if (snapped - at).abs() <= 18
                && out.last().is_none_or(|v: &(i64, i64, usize)| v.0 < snapped)
            {
                out.push((snapped, beat, i));
            }
        }
    }
    out
}

type Point = [f32; 2];
fn step(p: Point, a: f32, d: f32) -> Point {
    [p[0] + d * a.cos(), p[1] + d * a.sin()]
}
fn inside(p: Point) -> bool {
    (48.0..=464.0).contains(&p[0]) && (48.0..=336.0).contains(&p[1])
}
fn direction(a: Point, b: Point) -> f32 {
    (b[1] - a[1]).atan2(b[0] - a[0])
}
fn distance(a: Point, b: Point) -> f32 {
    (b[0] - a[0]).hypot(b[1] - a[1])
}

fn curve(start: Point, angle: f32, length: f32, style: u32, sign: f32) -> Vec<Point> {
    let mut raw = [start; 97];
    let mut arc = [0.0; 97];
    for i in 1..=96 {
        let t = i as f32 / 96.0;
        let turn = match style {
            0 => 0.0,
            1 => t * PI * 0.6,
            _ => (t * 2.0 * PI).sin() * 0.95,
        };
        raw[i] = step(raw[i - 1], angle + sign * turn, length / 96.0);
        arc[i] = arc[i - 1] + distance(raw[i], raw[i - 1]);
    }
    let mut result = vec![start];
    let mut j = 1;
    for i in 1..=32 {
        let goal = arc[96] * i as f32 / 32.0;
        while j < 96 && arc[j] < goal {
            j += 1;
        }
        result.push(step(
            raw[j - 1],
            direction(raw[j - 1], raw[j]),
            goal - arc[j - 1],
        ));
    }
    result
}

struct Flow {
    p: Point,
    angle: f32,
    sign: f32,
    last: i64,
    combo: u32,
    color: u8,
    reset: bool,
    tail: bool,
    run: usize,
    anchors: [Option<(i64, Point)>; 16],
}
impl Flow {
    fn new(rng: &mut ChaCha8Rng) -> Self {
        Self {
            p: [256.0, 192.0],
            angle: (rng.next_u32() % 360) as f32 * PI / 180.0,
            sign: 1.0,
            last: 0,
            combo: 0,
            color: 0,
            reset: false,
            tail: false,
            run: 0,
            anchors: [None; 16],
        }
    }
    fn place(&mut self, n: &mut VisualNote, rng: &mut ChaCha8Rng) {
        let delta = n.time_ms - self.last;
        let ratio = delta as f32 / n.period_ms as f32;
        let close = ratio < 0.4;
        self.run = if close { self.run + 1 } else { 0 };
        if self.run == 1 || n.combo == 1 {
            self.sign = if rng.next_u32() & 1 == 0 { 1.0 } else { -1.0 };
        }
        let turn = if self.tail {
            0.12
        } else if close {
            0.39
        } else if n.energy > 0.6 {
            2.0 * PI / 3.0
        } else {
            0.81
        };
        self.angle += self.sign * turn;
        let d = (ratio * 108.0 * (0.92 + n.energy * 0.26)).clamp(20.0, 174.0);
        let mut p = step(self.p, self.angle, d);
        if !inside(p) || (close && !inside(step(p, self.angle, d * 2.0))) {
            let center = direction(self.p, [256.0, 192.0]);
            let diff = (center - self.angle + PI).rem_euclid(2.0 * PI) - PI;
            self.sign = diff.signum();
            self.angle += diff.clamp(-0.5, 0.5);
            p = step(self.p, self.angle, d);
            if !inside(p) {
                self.angle = center;
                p = step(self.p, center, d.min(distance(self.p, [256.0, 192.0])));
            }
        }
        let slot = ((n.time_ms * 4 / n.period_ms) % 16) as usize;
        if n.kind == 0 && !close && !self.tail {
            if let Some((t, anchor)) = self.anchors[slot] {
                let stacked = [anchor[0] - 3.2, anchor[1] - 3.2];
                if n.time_ms - t == 4 * n.period_ms && inside(stacked) && n.combo == 1 {
                    p = stacked;
                }
            }
            self.anchors[slot] = Some((n.time_ms, p));
        }
        self.reset = n.kind == 2;
        self.tail = n.kind == 1;
        if self.reset {
            p = [256.0, 192.0];
        }
        self.p = p;
        n.points.extend(p);
        if self.tail {
            let length = 100.0 * (1.0 + n.energy * 0.4) * (n.end_ms - n.time_ms) as f32
                / n.period_ms as f32
                / (1.0 + n.repeats as f32);
            let style = if length < 65.0 {
                0
            } else {
                1 + rng.next_u32() % 2
            };
            let center = direction(p, [256.0, 192.0]);
            for (a, s, shape) in [
                (self.angle, self.sign, style),
                (self.angle, -self.sign, style),
                (center, self.sign, style),
                (center, 1.0, 0),
                (center + PI, 1.0, 0),
            ] {
                let path = curve(p, a, length, shape, s);
                if !path.iter().all(|&q| inside(q)) {
                    continue;
                }
                n.points.clear();
                n.points.extend(path.iter().flatten().copied());
                if n.repeats % 2 == 1 {
                    self.angle = direction(path[1], p);
                } else {
                    self.p = path[32];
                    self.angle = direction(path[31], path[32]);
                }
                break;
            }
            if n.points.len() == 2 {
                n.kind = 0;
                n.end_ms = n.time_ms;
                n.repeats = 0;
                self.tail = false;
            }
        }
        self.combo = n.combo;
        self.last = n.end_ms;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn live_score_tracks_pulses_and_rejects_silence() {
        let mut samples = vec![0.0; 2400];
        assert!(live(&samples, 1.0).is_empty());
        for i in (25..800).step_by(50) {
            samples[i * 3] = 1.0;
            samples[i * 3 + 1] = 0.6;
        }
        let notes = live(&samples, 1.0);
        assert!(notes.len() >= 10);
        assert!(notes.iter().all(|n| n.time_ms % 500 == 250));
    }

    #[test]
    fn rejects_noise_and_finds_the_offset() {
        let mut peaks = vec![0.0; 1600];
        for i in (12..1600).step_by(50) {
            peaks[i] = 1.0;
        }
        peaks[15] = 0.1;
        let hits = grid(&peaks, 10);
        assert_eq!(hits.len(), 32);
        assert_eq!(hits[0], (130, 500, 12));
        assert!(grid(&[0.0; 200], 0).is_empty());
    }
    #[test]
    fn curves_are_uniform() {
        for style in 0..3 {
            let points = curve([160.0, 145.0], 0.0, 128.0, style, 1.0);
            assert!(points
                .windows(2)
                .all(|p| (distance(p[0], p[1]) - 4.0).abs() < 0.04));
        }
    }
    #[test]
    fn bounded_seeded_flow() {
        let mut rng = ChaCha8Rng::from_seed([7; 32]);
        let mut flow = Flow::new(&mut rng);
        for i in 1..=2048 {
            let t = i * 250;
            let mut n = VisualNote {
                time_ms: t,
                end_ms: t + 125,
                period_ms: 500,
                phrase: 0,
                energy: 0.9,
                accents: vec![],
                kind: u8::from(i % 5 == 0),
                repeats: 0,
                combo: 1,
                color: 0,
                points: vec![],
            };
            flow.place(&mut n, &mut rng);
            assert!(n.points.as_chunks::<2>().0.iter().copied().all(inside));
        }
    }
}
