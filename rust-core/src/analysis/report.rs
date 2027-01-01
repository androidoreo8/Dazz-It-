//! Estimates over sampled seek windows only. These are neither an output
//! status nor proof of file provenance or a gated BS.1770 measurement.
use super::TrackSpectrum;

#[derive(Debug, uniffi::Record)]
pub struct SampledChannel {
    pub peak_db: f32,
    pub rms_db: f32,
    pub crest_db: f32,
    pub dynamic_range: i32,
}

#[derive(Debug, uniffi::Record)]
pub struct SampledGap {
    pub start_ms: i64,
    pub end_ms: i64,
}

#[derive(Debug, uniffi::Record)]
pub struct SampledReport {
    pub spectrum: TrackSpectrum,
    pub left_matrix: Vec<u8>,
    pub right_matrix: Vec<u8>,
    pub left: SampledChannel,
    pub right: SampledChannel,
    pub gaps: Vec<SampledGap>,
    pub leading_sec: f32,
    pub trailing_sec: f32,
    pub stereo_correlation: f32,
    pub balance_db: f32,
    pub side_mid_db: f32,
    pub subsonic_db: f32,
    pub bass_db: f32,
    pub mid_db: f32,
    pub treble_db: f32,
    pub peak_db: f32,
    pub peak_at_ms: i64,
    pub true_peak_dbtp: f32,
    pub true_peak_at_ms: i64,
    pub dc_offset_pct: f32,
    pub rms_db: f32,
    pub dynamic_range: i32,
    pub integrated_lufs: f32,
    pub loudness_range_lu: f32,
    pub plr_db: f32,
    pub max_momentary_lufs: f32,
    pub max_momentary_at_ms: i64,
    pub suggested_track_gain_db: f32,
    pub headroom_db: f32,
    pub after_suggested_gain_dbtp: f32,
    pub after_tag_gain_dbtp: Option<f32>,
    pub clipping_events: i32,
}

fn db(value: f32) -> f32 {
    super::linear_to_db(f64::from(value)).min(6.0)
}

fn lufs(rms_db: f32) -> f32 {
    (rms_db - 0.691 + 3.01).clamp(-70.0, 0.0)
}

fn cubic_peak([y0, y1, y2, y3]: [f32; 4]) -> f32 {
    let c1 = 0.5 * (y2 - y0);
    let c2 = y0 - 2.5 * y1 + 2.0 * y2 - 0.5 * y3;
    let c3 = 0.5 * (y3 - y0) + 1.5 * (y1 - y2);
    let mut peak = y1.abs().max(y2.abs());
    for t in [0.25, 0.5, 0.75] {
        peak = peak.max((((c3 * t + c2) * t + c1) * t + y1).abs());
    }
    peak
}

#[derive(Default)]
struct Channel {
    peak: f32,
    sum: f64,
    squares: f64,
}

impl Channel {
    fn add(&mut self, value: f32) {
        self.peak = self.peak.max(value.abs());
        self.sum += f64::from(value);
        self.squares += f64::from(value * value);
    }

    fn summary(&self, inv: f64) -> SampledChannel {
        let peak_db = db(self.peak);
        let rms_db = db((self.squares * inv).sqrt() as f32);
        let crest_db = (peak_db - rms_db).max(0.0);
        SampledChannel {
            peak_db,
            rms_db,
            crest_db,
            dynamic_range: (crest_db - 5.5).clamp(1.0, 24.0) as i32,
        }
    }
}

#[derive(Default)]
pub(super) struct Measurements {
    left: Channel,
    right: Channel,
    frames: usize,
    product: f64,
    mid: f64,
    side: f64,
    peak_index: usize,
    true_peak: f32,
    true_index: usize,
    clips: i32,
    blocks: Vec<f32>,
    gaps: Vec<SampledGap>,
    leading: usize,
    silent: usize,
}

impl Measurements {
    pub(super) fn observe(&mut self, frames: &[[f32; 2]], offset: usize) {
        self.frames += frames.len();
        for (i, &[l, r]) in frames.iter().enumerate() {
            if (l.abs() > self.left.peak && l.abs() >= self.right.peak)
                || (r.abs() > self.right.peak && r.abs() >= self.left.peak)
            {
                self.peak_index = offset + i;
            }
            self.left.add(l);
            self.right.add(r);
            if l.abs().max(r.abs()) >= 0.9995 {
                self.clips += 1;
            }
            self.product += f64::from(l * r);
            let mid = 0.5 * (l + r);
            let side = 0.5 * (l - r);
            self.mid += f64::from(mid * mid);
            self.side += f64::from(side * side);
        }
        // Never interpolate through a seek. Those four samples aren't neighbors.
        for (i, quad) in frames.array_windows::<4>().enumerate() {
            let peak = cubic_peak(quad.map(|p| p[0])).max(cubic_peak(quad.map(|p| p[1])));
            if peak > self.true_peak {
                self.true_peak = peak;
                self.true_index = offset + i + 1;
            }
        }
    }

    pub(super) fn loudness(&mut self, block: &[[f32; 2]]) {
        let sum: f64 = block
            .iter()
            .map(|&[l, r]| {
                let mid = (l + r) * 0.5;
                f64::from(mid * mid)
            })
            .sum();
        self.blocks
            .push(lufs(db((sum / block.len() as f64).sqrt() as f32)));
    }

    pub(super) fn silence(&mut self, samples: &[[f32; 2]], offset: usize, duration_ms: i64) {
        let scale = (duration_ms as f32 / 1000.0) / self.frames as f32;
        for (i, &[l, r]) in samples.iter().enumerate() {
            let pos = offset + i;
            if l.abs().max(r.abs()) < 0.00056 {
                if self.leading == pos {
                    self.leading += 1;
                } else {
                    self.silent += 1;
                }
            } else if self.silent != 0 {
                if self.gaps.len() < 32 && self.silent as f32 * scale >= 1.0 {
                    self.gaps.push(SampledGap {
                        start_ms: ((pos - self.silent) as f32 * scale * 1000.0) as i64,
                        end_ms: (pos as f32 * scale * 1000.0) as i64,
                    });
                }
                self.silent = 0;
            }
        }
    }

    pub(super) fn finish(
        mut self,
        duration_ms: i64,
        tag: Option<f32>,
        columns: usize,
        [subsonic_db, bass_db, mid_db, treble_db]: [f32; 4],
        spectrum: TrackSpectrum,
        [left_matrix, right_matrix]: [Vec<u8>; 2],
    ) -> SampledReport {
        let inv = 1.0 / self.frames as f64;
        let left = self.left.summary(inv);
        let right = self.right.summary(inv);
        let rms_db = db(((self.left.squares + self.right.squares) * 0.5 * inv).sqrt() as f32);
        let peak = self.left.peak.max(self.right.peak);
        if peak > self.true_peak {
            self.true_peak = peak;
            self.true_index = self.peak_index;
        }
        let true_peak_dbtp = db(self.true_peak);
        let denom = (self.left.squares * self.right.squares).sqrt();
        let stereo_correlation = if denom > 1e-12 {
            (self.product / denom).clamp(-1.0, 1.0) as f32
        } else {
            1.0
        };
        let side_mid_db = if self.mid > 1e-12 {
            (10.0 * (self.side.max(1e-12) / self.mid).log10()).clamp(-60.0, 24.0) as f32
        } else {
            -60.0
        };
        let integrated_lufs = lufs(rms_db);
        let mut max_momentary_lufs = integrated_lufs;
        let mut max_momentary_at_ms = (duration_ms as f32 * 0.5) as i64;
        for (col, &level) in self.blocks.iter().enumerate() {
            if level > max_momentary_lufs {
                max_momentary_lufs = level;
                max_momentary_at_ms = (col as f32 / columns as f32 * duration_ms as f32) as i64;
            }
        }
        self.blocks.retain(|&v| v > -60.0);
        let loudness_range_lu = if self.blocks.len() >= 4 {
            self.blocks.sort_unstable_by(f32::total_cmp);
            let percentile = |p: f32| self.blocks[(self.blocks.len() as f32 * p) as usize];
            (percentile(0.95) - percentile(0.10)).clamp(0.5, 32.0)
        } else {
            (left.crest_db * 0.55).clamp(1.0, 20.0)
        };
        let suggested_track_gain_db = (-18.0 - integrated_lufs).clamp(-20.0, 20.0);
        let after = |gain: f32| (true_peak_dbtp + gain).clamp(-40.0, 6.0);
        let at = |idx: usize| (idx as f64 / self.frames as f64 * duration_ms as f64) as i64;
        let scale = (duration_ms as f32 / 1000.0) / self.frames as f32;
        SampledReport {
            spectrum,
            left_matrix,
            right_matrix,
            gaps: self.gaps,
            leading_sec: (self.leading as f32 * scale).min(30.0),
            trailing_sec: (self.silent as f32 * scale).min(30.0),
            stereo_correlation,
            balance_db: (right.rms_db - left.rms_db).clamp(-24.0, 24.0),
            side_mid_db,
            subsonic_db,
            bass_db,
            mid_db,
            treble_db,
            peak_db: db(peak),
            peak_at_ms: at(self.peak_index),
            true_peak_dbtp,
            true_peak_at_ms: at(self.true_index),
            dc_offset_pct: ((self.left.sum + self.right.sum) * 0.5 * inv * 100.0)
                .clamp(-100.0, 100.0) as f32,
            rms_db,
            dynamic_range: (left.dynamic_range + right.dynamic_range) / 2,
            left,
            right,
            integrated_lufs,
            loudness_range_lu,
            plr_db: (true_peak_dbtp - integrated_lufs).clamp(0.0, 32.0),
            max_momentary_lufs,
            max_momentary_at_ms,
            suggested_track_gain_db,
            headroom_db: (-1.0 - true_peak_dbtp).clamp(-12.0, 24.0),
            after_suggested_gain_dbtp: after(suggested_track_gain_db),
            after_tag_gain_dbtp: tag.filter(|v| v.is_finite()).map(after),
            clipping_events: self.clips,
        }
    }
}
