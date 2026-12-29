use rustfft::{num_complex::Complex32, Fft, FftPlanner};
use std::sync::Arc;

pub(super) const MS: i64 = 40;
const N: usize = 320; // 8 kHz, 25 Hz per bin
const VOCAL_LO: usize = 10; // 250 Hz lower bound of vocal presence band
const VOCAL_HI: usize = 152; // 3.8 kHz upper bound of vocal presence band
const VOCAL_BINS: usize = VOCAL_HI - VOCAL_LO + 1;
const MAX: usize = 25 * 60 * 12;

#[derive(Default, Clone)]
pub(super) struct Frame {
    pub voice: f32,
    pub onset: f32,
    pub beat: f32,
    pub repeat: f32,
    chroma: [f32; 12],
    level: f32,
    flux: f32,
    vocal_centre: f32,
    vocal_band_share: f32,
    flatness: f32,
    harmonic: f32,
}

pub(crate) struct Scanner {
    fft: Arc<dyn Fft<f32>>,
    scratch: Vec<Complex32>,
    window: [f32; N],
    pitch_class: [usize; 120],
    mid: [Complex32; N],
    side: [Complex32; N],
    previous: [f32; 120],
    rate: usize,
    phase: usize,
    count: usize,
    sum: [f32; 2],
    pos: usize,
    frames: Vec<Frame>,
}

impl Scanner {
    pub fn new() -> Self {
        let fft = FftPlanner::<f32>::new().plan_fft_forward(N);
        Self {
            scratch: vec![Complex32::default(); fft.get_inplace_scratch_len()],
            fft,
            window: std::array::from_fn(|i| {
                (std::f32::consts::PI * i as f32 / N as f32).sin().powi(2)
            }),
            pitch_class: std::array::from_fn(|i| {
                (69. + 12. * (25. * i.max(1) as f32 / 440.).log2()).round() as usize % 12
            }),
            mid: [Complex32::default(); N],
            side: [Complex32::default(); N],
            previous: [0.; 120],
            rate: 0,
            phase: 0,
            count: 0,
            sum: [0.; 2],
            pos: 0,
            frames: Vec::new(),
        }
    }

    pub(crate) fn push_stereo_bytes(&mut self, pcm: &[u8]) -> bool {
        if pcm.is_empty() || pcm.len() > 8192 || pcm.len() & 3 != 0 {
            return false;
        }
        let mut samples = [0f32; N * 2];
        for bytes in pcm.chunks(N * 4) {
            let block = &mut samples[..bytes.len() / 2];
            for (dst, src) in block.iter_mut().zip(bytes.as_chunks::<2>().0) {
                *dst = i16::from_le_bytes(*src) as f32 / 32768.;
            }
            if !self.push(8000, 2, block) {
                return false;
            }
        }
        true
    }

    // Integrate before decimating. Keep fractional phase across packet boundaries.
    pub fn push(&mut self, rate: usize, channels: usize, pcm: &[f32]) -> bool {
        if !(1..=2).contains(&channels) || !(8000..=192000).contains(&rate) {
            return false;
        }
        if self.rate != rate {
            if self.rate > 0 {
                self.phase = (self.phase as u64 * rate as u64 / self.rate as u64) as usize;
            }
            self.rate = rate;
        }
        for sample in pcm.chunks_exact(channels) {
            if sample.iter().any(|v| !v.is_finite() || v.abs() > 16.0) {
                return false;
            }
            self.sum[0] += sample[0];
            self.sum[1] += sample[channels - 1];
            self.count += 1;
            self.phase += 8000;
            if self.phase < rate {
                continue;
            }
            self.phase -= rate;
            let w = self.window[self.pos] * 0.5 / self.count as f32;
            self.mid[self.pos] = Complex32::new((self.sum[0] + self.sum[1]) * w, 0.);
            self.side[self.pos] = Complex32::new((self.sum[0] - self.sum[1]) * w, 0.);
            self.pos += 1;
            self.sum = [0.; 2];
            self.count = 0;
            if self.pos == N {
                if self.frames.len() == MAX {
                    return false;
                }
                self.measure();
                self.pos = 0;
            }
        }
        true
    }

    fn measure(&mut self) {
        self.fft
            .process_with_scratch(&mut self.mid, &mut self.scratch);
        self.fft
            .process_with_scratch(&mut self.side, &mut self.scratch);
        let mut f = Frame::default();
        let mut power = [0f32; 120];
        let mut mid_vocal = [0f32; VOCAL_BINS];
        let (mut total, mut total_mid, mut vocal_mid, mut vocal_side) = (0., 0., 0., 0.);
        let mut mid = 0.;
        for (i, p) in power.iter_mut().enumerate().skip(1) {
            *p = self.mid[i].norm_sqr();
            let s = self.side[i].norm_sqr();
            total += *p + s;
            total_mid += *p;
            if i >= 4 {
                mid += *p;
                let amp = p.sqrt();
                f.flux += (amp - self.previous[i]).max(0.);
                self.previous[i] = amp;
                f.chroma[self.pitch_class[i]] += (*p + s).sqrt();
            }
            if i >= VOCAL_LO {
                vocal_mid += *p;
                vocal_side += s;
                mid_vocal[i - VOCAL_LO] = *p;
            }
        }
        for i in power.len()..=VOCAL_HI {
            let p = self.mid[i].norm_sqr();
            let s = self.side[i].norm_sqr();
            total_mid += p;
            vocal_mid += p;
            vocal_side += s;
            mid_vocal[i - VOCAL_LO] = p;
        }
        f.level = total.sqrt();
        // Stereo Center-vs-Side ratio strictly inside the 250 Hz–3.8 kHz vocal band.
        f.vocal_centre = vocal_mid / (vocal_mid + vocal_side + 1e-9);
        // Reject mono bass drops / kick fundamentals sitting below 250 Hz.
        f.vocal_band_share = vocal_mid / (total_mid + 1e-9);
        // Wiener spectral flatness in the vocal band: broadband drums/noise sit high,
        // pitched harmonic vocals sit low.
        let mean_vocal = vocal_mid / VOCAL_BINS as f32;
        let eps = mean_vocal * 1e-6 + 1e-12;
        let log_sum: f32 = mid_vocal.iter().map(|&p| (p + eps).ln()).sum();
        f.flatness = ((log_sum / VOCAL_BINS as f32).exp() / (mean_vocal + eps)).clamp(0., 1.);
        // Harmonic comb, 100..400 Hz. Require upper partials so a single
        // sustained instrument or bass sine isn't treated as a singer.
        for pitch in 4..=16 {
            let peak = |i: usize| power[i - 1] + power[i] + power[i + 1];
            let fundamental = peak(pitch);
            let overtones: f32 = (2..=6).map(|h| peak(h * pitch)).sum();
            let score = (fundamental + overtones) / (mid + 1e-9)
                * (fundamental.min(overtones) * 12. / (mid + 1e-9)).min(1.);
            f.harmonic = f.harmonic.max(score.min(1.));
        }
        self.frames.push(f);
    }

    #[cfg(test)]
    pub(super) fn finish(self) -> Option<Analysis> {
        self.finish_while(&|| true)
    }

    pub(super) fn finish_while(self, alive: &dyn Fn() -> bool) -> Option<Analysis> {
        let mut frames = self.frames;
        if frames.len() < 75 {
            return None;
        }
        let mut levels: Vec<_> = frames.iter().map(|f| f.level).collect();
        let p90 = levels.len() * 9 / 10;
        let reference = (*levels.select_nth_unstable_by(p90, f32::total_cmp).1).max(0.01);
        for f in &mut frames {
            let loud = (f.level / (reference * 0.20)).clamp(0., 1.);
            let centre_gate = ((f.vocal_centre - 0.52) / 0.30).clamp(0., 1.);
            let presence_gate = (f.vocal_band_share / 0.12).clamp(0., 1.);
            // Single-frame broadband noise flatness hovers around e^-gamma (~0.56),
            // while harmonic vocals stay well below 0.14.
            let tonality = (1. - (f.flatness - 0.14) / 0.24).clamp(0., 1.);
            f.voice = loud * centre_gate * presence_gate * tonality * (0.21 + 0.79 * f.harmonic);
            f.onset = f.voice * (f.flux / (f.level + 0.001)).min(1.);
        }
        let mut spans = Vec::new();
        let mut start = None;
        let mut last = 0;
        for (i, f) in frames.iter().enumerate() {
            if f.voice >= 0.48 {
                start.get_or_insert(i);
                last = i;
            }
            if i < last + 5 && i + 1 < frames.len() {
                continue;
            }
            if let Some(a) = start.take().filter(|&a| last >= a + 3) {
                spans.push(a..last + 1);
            }
        }
        let mut sung = Vec::new();
        let mut gaps = Vec::new();
        let mut cursor = 0;
        for span in spans {
            if span.start > cursor {
                gaps.push(cursor..span.start);
            }
            cursor = span.end;
            frames[span.start].onset = frames[span.start].voice;
            sung.extend(span);
        }
        if cursor < frames.len() {
            gaps.push(cursor..frames.len());
        }
        if sung.len() < 12 {
            return None;
        }
        let beat_confidence = grid(&mut frames);
        repeats(&mut frames, alive)?;
        Some(Analysis {
            frames,
            sung,
            gaps,
            beat_confidence,
        })
    }
}

pub struct Analysis {
    pub(super) frames: Vec<Frame>,
    pub(super) sung: Vec<usize>,
    pub(super) gaps: Vec<std::ops::Range<usize>>,
    pub(super) beat_confidence: f32,
}

/// Return sorted, non-overlapping `(start_ms, end_ms)` singing spans, excluding
/// instrumental intros, interludes, solos, and outros.
pub fn detect_vocal_spans(analysis: &Analysis) -> Vec<(u64, u64)> {
    let ms = MS as u64;
    let mut spans = Vec::new();
    let mut iter = analysis.sung.iter().copied();
    let Some(mut start) = iter.next() else {
        return spans;
    };
    let mut end = start;
    for idx in iter {
        if idx > end + 1 {
            spans.push((start as u64 * ms, (end as u64 + 1) * ms));
            start = idx;
        }
        end = idx;
    }
    spans.push((start as u64 * ms, (end as u64 + 1) * ms));
    spans
}

// Autocorrelation of positive spectral flux, then choose the strongest
// phase and four-beat accent. Ambiguous tempi contribute no alignment bonus.
fn grid(frames: &mut [Frame]) -> f32 {
    let mean = frames.iter().map(|f| f.flux).sum::<f32>() / frames.len() as f32;
    let strength: Vec<_> = frames.iter().map(|f| (f.flux - mean).max(0.)).collect();
    let norm = strength.iter().map(|x| x * x).sum::<f32>() + 1e-6;
    let mut confidence = 0.;
    let mut period = 8;
    for lag in 8..=25 {
        let corr = strength
            .iter()
            .zip(&strength[lag..])
            .map(|(a, b)| a * b)
            .sum::<f32>()
            / norm;
        if corr > confidence {
            confidence = corr;
            period = lag;
        }
    }
    let phase =
        |offset: usize, stride: usize| strength[offset..].iter().step_by(stride).sum::<f32>();
    let beat = (0..period)
        .max_by(|&a, &b| phase(a, period).total_cmp(&phase(b, period)))
        .unwrap();
    let down = (beat..4 * period)
        .step_by(period)
        .filter(|&i| i < frames.len())
        .max_by(|&a, &b| phase(a, 4 * period).total_cmp(&phase(b, 4 * period)))
        .unwrap();
    for i in (beat..frames.len()).step_by(period) {
        frames[i].beat = if i % (4 * period) == down { 1. } else { 0.6 };
    }
    confidence
}

// Diagonals in chroma self-similarity (Foote, "Visualizing Music and
// Audio Using Self-Similarity", ACM Multimedia 1999). Four successive
// one-second blocks, excluding neighbours and static chords. No NxN matrix.
fn repeats(frames: &mut [Frame], alive: &dyn Fn() -> bool) -> Option<()> {
    let blocks: Vec<_> = frames
        .as_chunks::<25>()
        .0
        .iter()
        .map(|chunk| {
            let mut x = [0f32; 12];
            for f in chunk {
                for (v, c) in x.iter_mut().zip(f.chroma) {
                    *v += c;
                }
            }
            let norm = x.iter().map(|v| v * v).sum::<f32>().sqrt().max(1e-6);
            x.map(|v| v / norm)
        })
        .collect();
    let dot = |a: usize, b: usize| {
        blocks[a]
            .iter()
            .zip(blocks[b])
            .map(|(x, y)| x * y)
            .sum::<f32>()
    };
    for i in 0..blocks.len().saturating_sub(3) {
        if i.is_multiple_of(8) && !alive() {
            return None;
        }
        if (1..4).all(|k| dot(i, i + k) > 0.985) {
            continue;
        }
        for j in i + 6..blocks.len().saturating_sub(3) {
            let score = (0..4).map(|k| dot(i + k, j + k)).sum::<f32>() * 0.25;
            if score > 0.93 {
                for start in [i, j] {
                    for f in &mut frames[start * 25..start * 25 + 25] {
                        f.repeat = f.repeat.max(score);
                    }
                }
            }
        }
    }
    Some(())
}
