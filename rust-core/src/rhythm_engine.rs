//! Clean-room beatmap, storyboard, `dazhu` course, and rhythm-grid timing engines.
//!
//! Faithfully ports the pure parsing, easing/interpolation, timeline evaluation, hit-window
//! judgment, and tempo-grid logic from `OsuBeatmapEngine.kt`, `OsuStoryboard.kt`,
//! `DazhuCourseImporter.kt`, and `RhythmGrid.kt`.
//!
//! Strictly pure data/math (`std` + `serde` + `serde_json`). Never touches audio output,
//! `fidelity.rs`, or platform APIs.

use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashMap;
use std::f32::consts::PI;

pub const PLAYFIELD_WIDTH: f32 = 512.0;
pub const PLAYFIELD_HEIGHT: f32 = 384.0;
pub const STAGE_WIDTH: f32 = 640.0;
pub const STAGE_HEIGHT: f32 = 480.0;
pub const MAX_LOOP_EXPANSION: usize = 10_000;

// ---------------------------------------------------------------------------
// 1. `.osu` Beatmap Parser & Hit-Judgment / AR / CS Math
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct OsuPoint {
    pub x: f32,
    pub y: f32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OsuGeneral {
    pub audio_filename: String,
    pub audio_lead_in_ms: i64,
    pub preview_time_ms: i64,
    pub countdown: i32,
    pub sample_set: String,
    pub stack_leniency: f32,
    pub mode: u8,
}

impl Default for OsuGeneral {
    fn default() -> Self {
        Self {
            audio_filename: String::new(),
            audio_lead_in_ms: 0,
            preview_time_ms: -1,
            countdown: 1,
            sample_set: "Normal".to_string(),
            stack_leniency: 0.7,
            mode: 0,
        }
    }
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct OsuMetadata {
    pub title: String,
    pub title_unicode: String,
    pub artist: String,
    pub artist_unicode: String,
    pub creator: String,
    pub version: String,
    pub source: String,
    pub tags: String,
    pub beatmap_id: Option<i64>,
    pub beatmap_set_id: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OsuDifficulty {
    pub hp_drain_rate: f32,
    pub circle_size: f32,
    pub overall_difficulty: f32,
    pub approach_rate: f32,
    pub slider_multiplier: f32,
    pub slider_tick_rate: f32,
}

impl Default for OsuDifficulty {
    fn default() -> Self {
        Self {
            hp_drain_rate: 5.0,
            circle_size: 5.0,
            overall_difficulty: 5.0,
            approach_rate: 5.0,
            slider_multiplier: 1.4,
            slider_tick_rate: 1.0,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OsuTimingPoint {
    pub time_ms: f64,
    pub beat_length: f64,
    pub meter: u32,
    pub sample_set: u8,
    pub sample_index: u32,
    pub volume: u8,
    pub uninherited: bool,
    pub effects: u8,
}

impl OsuTimingPoint {
    /// Returns the BPM for an uninherited timing point with positive `beat_length`.
    pub fn bpm(&self) -> Option<f64> {
        if self.uninherited && self.beat_length.is_finite() && self.beat_length > 0.0 {
            Some(60_000.0 / self.beat_length)
        } else {
            None
        }
    }

    /// Returns the slider velocity multiplier for an inherited timing point.
    pub fn slider_velocity_multiplier(&self) -> f64 {
        if !self.uninherited && self.beat_length.is_finite() && self.beat_length < 0.0 {
            (-100.0 / self.beat_length).clamp(0.1, 10.0)
        } else {
            1.0
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum OsuCurveType {
    Linear,
    PerfectCircle,
    Bezier,
    Catmull,
}

impl OsuCurveType {
    pub fn parse(token: &str) -> Self {
        match token.trim() {
            "L" => Self::Linear,
            "P" => Self::PerfectCircle,
            "C" => Self::Catmull,
            _ => Self::Bezier,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum OsuHitObjectKind {
    Circle,
    Slider,
    Spinner,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OsuHitObject {
    pub x: f32,
    pub y: f32,
    pub time_ms: i64,
    pub end_time_ms: i64,
    pub kind: OsuHitObjectKind,
    pub new_combo: bool,
    pub combo_skip: u8,
    pub hit_sound: u32,
    pub curve_type: Option<OsuCurveType>,
    pub curve_points: Vec<OsuPoint>,
    pub slides: u32,
    pub length: f64,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct OsuBeatmap {
    pub format_version: u32,
    pub general: OsuGeneral,
    pub metadata: OsuMetadata,
    pub difficulty: OsuDifficulty,
    pub timing_points: Vec<OsuTimingPoint>,
    pub hit_objects: Vec<OsuHitObject>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum OsuHitJudgment {
    Hit300,
    Hit100,
    Hit50,
    Miss,
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct OsuHitWindows {
    pub window_300_ms: f32,
    pub window_100_ms: f32,
    pub window_50_ms: f32,
}

/// Exact circle radius formula matching `OsuBeatmapEngine.circleRadiusForCs`.
pub fn circle_radius_for_cs(cs: f32) -> f32 {
    (54.4 - 4.48 * cs.clamp(0.0, 10.0)).clamp(12.0, 44.0)
}

/// Exact AR preempt duration in ms matching `OsuBeatmapEngine.preemptMsForAr`.
pub fn preempt_ms_for_ar(ar: f32) -> i64 {
    let c = ar.clamp(0.0, 11.0);
    let ms = if c < 5.0 {
        1200.0 + 600.0 * (5.0 - c) / 5.0
    } else if c > 5.0 {
        1200.0 - 750.0 * (c - 5.0) / 5.0
    } else {
        1200.0
    };
    (ms.round() as i64).max(300)
}

/// Exact AR fade-in duration in ms matching `OsuBeatmapEngine.fadeInMsForAr`.
pub fn fade_in_ms_for_ar(ar: f32) -> i64 {
    let c = ar.clamp(0.0, 11.0);
    let ms = if c < 5.0 {
        800.0 + 400.0 * (5.0 - c) / 5.0
    } else if c > 5.0 {
        800.0 - 500.0 * (c - 5.0) / 5.0
    } else {
        800.0
    };
    (ms.round() as i64).clamp(180, preempt_ms_for_ar(ar))
}

/// Exact OD-based hit-judgment windows per the public osu!standard specification.
pub fn hit_windows_for_od(overall_difficulty: f32) -> OsuHitWindows {
    let od = overall_difficulty.clamp(0.0, 10.0);
    OsuHitWindows {
        window_300_ms: 80.0 - 6.0 * od,
        window_100_ms: 140.0 - 8.0 * od,
        window_50_ms: 200.0 - 10.0 * od,
    }
}

/// Evaluates hit judgment (`300` / `100` / `50` / `Miss`) for a timing error `delta_ms`.
pub fn judge_hit(delta_ms: f32, overall_difficulty: f32) -> OsuHitJudgment {
    if !delta_ms.is_finite() {
        return OsuHitJudgment::Miss;
    }
    let abs_delta = delta_ms.abs();
    let windows = hit_windows_for_od(overall_difficulty);
    if abs_delta <= windows.window_300_ms {
        OsuHitJudgment::Hit300
    } else if abs_delta <= windows.window_100_ms {
        OsuHitJudgment::Hit100
    } else if abs_delta <= windows.window_50_ms {
        OsuHitJudgment::Hit50
    } else {
        OsuHitJudgment::Miss
    }
}

/// Prevents half-time BPM octave collapse matching `OsuBeatmapEngine.resolveEffectiveBpm`.
pub fn resolve_effective_bpm(raw_bpm: f32, energy_level: f32, onset_density_hz: f32) -> f32 {
    let clamped = raw_bpm.clamp(45.0, 360.0);
    let should_double = clamped < 92.0 && (energy_level >= 0.45 || onset_density_hz >= 1.50);
    let promoted = if should_double {
        clamped * 2.0
    } else {
        clamped
    };
    promoted.clamp(45.0, 360.0)
}

/// Parses a `.osu` beatmap text cleanly without panicking on malformed lines.
///
/// Parses `[General]`, `[Metadata]`, `[Difficulty]`, `[TimingPoints]`, and `[HitObjects]`.
pub fn parse_osu_beatmap(text: &str) -> OsuBeatmap {
    let text = text.strip_prefix('\u{FEFF}').unwrap_or(text);
    let mut map = OsuBeatmap::default();
    let mut section = String::new();
    let mut saw_approach_rate = false;

    for raw_line in text.lines() {
        let trimmed = raw_line.trim();
        if trimmed.is_empty() || trimmed.starts_with("//") {
            continue;
        }
        if section.is_empty() && trimmed.starts_with("osu file format v") {
            if let Some(ver) = trimmed
                .strip_prefix("osu file format v")
                .and_then(|s| s.trim().parse::<u32>().ok())
            {
                map.format_version = ver;
            }
            continue;
        }
        if trimmed.starts_with('[') && trimmed.ends_with(']') {
            section = trimmed.to_string();
            continue;
        }

        match section.as_str() {
            "[General]" => {
                if let Some((k, v)) = split_kv(trimmed) {
                    match k {
                        "AudioFilename" => map.general.audio_filename = v.to_string(),
                        "AudioLeadIn" => {
                            if let Ok(n) = v.parse::<i64>() {
                                map.general.audio_lead_in_ms = n;
                            }
                        }
                        "PreviewTime" => {
                            if let Ok(n) = v.parse::<i64>() {
                                map.general.preview_time_ms = n;
                            }
                        }
                        "Countdown" => {
                            if let Ok(n) = v.parse::<i32>() {
                                map.general.countdown = n;
                            }
                        }
                        "SampleSet" => map.general.sample_set = v.to_string(),
                        "StackLeniency" => {
                            if let Ok(n) = v.parse::<f32>() {
                                map.general.stack_leniency = n;
                            }
                        }
                        "Mode" => {
                            if let Ok(n) = v.parse::<u8>() {
                                map.general.mode = n;
                            }
                        }
                        _ => {}
                    }
                }
            }
            "[Metadata]" => {
                if let Some((k, v)) = split_kv(trimmed) {
                    match k {
                        "Title" => map.metadata.title = v.to_string(),
                        "TitleUnicode" => map.metadata.title_unicode = v.to_string(),
                        "Artist" => map.metadata.artist = v.to_string(),
                        "ArtistUnicode" => map.metadata.artist_unicode = v.to_string(),
                        "Creator" => map.metadata.creator = v.to_string(),
                        "Version" => map.metadata.version = v.to_string(),
                        "Source" => map.metadata.source = v.to_string(),
                        "Tags" => map.metadata.tags = v.to_string(),
                        "BeatmapID" => map.metadata.beatmap_id = v.parse::<i64>().ok(),
                        "BeatmapSetID" => map.metadata.beatmap_set_id = v.parse::<i64>().ok(),
                        _ => {}
                    }
                }
            }
            "[Difficulty]" => {
                if let Some((k, v)) = split_kv(trimmed) {
                    if let Ok(val) = v.parse::<f32>() {
                        if val.is_finite() {
                            match k {
                                "HPDrainRate" => map.difficulty.hp_drain_rate = val,
                                "CircleSize" => map.difficulty.circle_size = val,
                                "OverallDifficulty" => map.difficulty.overall_difficulty = val,
                                "ApproachRate" => {
                                    map.difficulty.approach_rate = val;
                                    saw_approach_rate = true;
                                }
                                "SliderMultiplier" => map.difficulty.slider_multiplier = val,
                                "SliderTickRate" => map.difficulty.slider_tick_rate = val,
                                _ => {}
                            }
                        }
                    }
                }
            }
            "[TimingPoints]" => {
                if let Some(tp) = parse_timing_point(trimmed) {
                    map.timing_points.push(tp);
                }
            }
            "[HitObjects]" => {
                if let Some(obj) = parse_hit_object(trimmed, &map.timing_points, &map.difficulty) {
                    map.hit_objects.push(obj);
                }
            }
            _ => {}
        }
    }

    if !saw_approach_rate {
        map.difficulty.approach_rate = map.difficulty.overall_difficulty;
    }

    map
}

fn split_kv(line: &str) -> Option<(&str, &str)> {
    let idx = line.find(':')?;
    let key = line[..idx].trim();
    let value = line[idx + 1..].trim();
    if key.is_empty() {
        None
    } else {
        Some((key, value))
    }
}

fn parse_timing_point(line: &str) -> Option<OsuTimingPoint> {
    let parts: Vec<&str> = line.split(',').map(|s| s.trim()).collect();
    if parts.len() < 2 {
        return None;
    }
    let time_ms = parts[0].parse::<f64>().ok().filter(|v| v.is_finite())?;
    let beat_length = parts[1].parse::<f64>().ok().filter(|v| v.is_finite())?;
    let meter = parts
        .get(2)
        .and_then(|s| s.parse::<u32>().ok())
        .filter(|&m| m > 0)
        .unwrap_or(4);
    let sample_set = parts.get(3).and_then(|s| s.parse::<u8>().ok()).unwrap_or(0);
    let sample_index = parts
        .get(4)
        .and_then(|s| s.parse::<u32>().ok())
        .unwrap_or(0);
    let volume = parts
        .get(5)
        .and_then(|s| s.parse::<u8>().ok())
        .unwrap_or(100)
        .min(100);
    let uninherited = parts
        .get(6)
        .and_then(|s| s.parse::<u8>().ok())
        .map(|v| v != 0)
        .unwrap_or(beat_length > 0.0);
    let effects = parts.get(7).and_then(|s| s.parse::<u8>().ok()).unwrap_or(0);

    Some(OsuTimingPoint {
        time_ms,
        beat_length,
        meter,
        sample_set,
        sample_index,
        volume,
        uninherited,
        effects,
    })
}

fn active_slider_timing(time_ms: i64, timing_points: &[OsuTimingPoint]) -> (f64, f64) {
    let t = time_ms as f64;
    let mut beat_length = 500.0; // Default 120 BPM fallback.
    let mut sv_mult = 1.0;

    for tp in timing_points {
        if tp.time_ms > t {
            break;
        }
        if tp.uninherited && tp.beat_length > 0.0 {
            beat_length = tp.beat_length;
            sv_mult = 1.0;
        } else if !tp.uninherited && tp.beat_length < 0.0 {
            sv_mult = tp.slider_velocity_multiplier();
        }
    }

    (beat_length, sv_mult)
}

fn parse_hit_object(
    line: &str,
    timing_points: &[OsuTimingPoint],
    difficulty: &OsuDifficulty,
) -> Option<OsuHitObject> {
    let parts: Vec<&str> = line.split(',').map(|s| s.trim()).collect();
    if parts.len() < 5 {
        return None;
    }
    let x = parts[0].parse::<f32>().ok().filter(|v| v.is_finite())?;
    let y = parts[1].parse::<f32>().ok().filter(|v| v.is_finite())?;
    let time_ms = parts[2]
        .parse::<f64>()
        .ok()
        .filter(|v| v.is_finite())?
        .round() as i64;
    let obj_type = parts[3].parse::<u32>().ok()?;
    let hit_sound = parts[4].parse::<u32>().ok().unwrap_or(0);

    let new_combo = (obj_type & 0x04) != 0;
    let combo_skip = ((obj_type >> 4) & 0x07) as u8;

    let kind = if (obj_type & 0x02) != 0 {
        OsuHitObjectKind::Slider
    } else if (obj_type & 0x08) != 0 {
        OsuHitObjectKind::Spinner
    } else {
        OsuHitObjectKind::Circle
    };

    match kind {
        OsuHitObjectKind::Circle => Some(OsuHitObject {
            x,
            y,
            time_ms,
            end_time_ms: time_ms,
            kind,
            new_combo,
            combo_skip,
            hit_sound,
            curve_type: None,
            curve_points: Vec::new(),
            slides: 1,
            length: 0.0,
        }),
        OsuHitObjectKind::Slider => {
            let curve_field = parts.get(5).copied().unwrap_or("");
            let mut segs = curve_field.split('|');
            let curve_type = Some(OsuCurveType::parse(segs.next().unwrap_or("B")));
            let mut curve_points = vec![OsuPoint { x, y }];
            for seg in segs {
                if let Some((px_s, py_s)) = seg.split_once(':') {
                    if let (Ok(px), Ok(py)) =
                        (px_s.trim().parse::<f32>(), py_s.trim().parse::<f32>())
                    {
                        if px.is_finite() && py.is_finite() {
                            curve_points.push(OsuPoint { x: px, y: py });
                        }
                    }
                }
            }
            let slides = parts
                .get(6)
                .and_then(|s| s.parse::<u32>().ok())
                .unwrap_or(1)
                .max(1);
            let length = parts
                .get(7)
                .and_then(|s| s.parse::<f64>().ok())
                .filter(|v| v.is_finite() && *v >= 0.0)
                .unwrap_or(0.0);

            let (beat_length, sv_mult) = active_slider_timing(time_ms, timing_points);
            let px_per_beat = (difficulty.slider_multiplier as f64).max(0.1) * 100.0 * sv_mult;
            let dur_ms = (length / px_per_beat) * beat_length * (slides as f64);
            let end_time_ms = if dur_ms.is_finite() && dur_ms > 0.0 {
                time_ms.saturating_add(dur_ms.round() as i64)
            } else {
                time_ms
            };

            Some(OsuHitObject {
                x,
                y,
                time_ms,
                end_time_ms,
                kind,
                new_combo,
                combo_skip,
                hit_sound,
                curve_type,
                curve_points,
                slides,
                length,
            })
        }
        OsuHitObjectKind::Spinner => {
            let end_time_ms = parts
                .get(5)
                .and_then(|s| s.parse::<f64>().ok())
                .filter(|v| v.is_finite())
                .map(|v| v.round() as i64)
                .unwrap_or(time_ms)
                .max(time_ms);

            Some(OsuHitObject {
                x,
                y,
                time_ms,
                end_time_ms,
                kind,
                new_combo,
                combo_skip,
                hit_sound,
                curve_type: None,
                curve_points: Vec::new(),
                slides: 1,
                length: 0.0,
            })
        }
    }
}

/// Evaluates a Bezier curve at `t` in `[0, 1]` using de Casteljau's algorithm.
pub fn de_casteljau(ctrl: &[OsuPoint], t: f32) -> OsuPoint {
    if ctrl.is_empty() {
        return OsuPoint { x: 0.0, y: 0.0 };
    }
    let mut buf = ctrl.to_vec();
    let mut len = buf.len();
    while len > 1 {
        for i in 0..len - 1 {
            buf[i] = OsuPoint {
                x: buf[i].x + (buf[i + 1].x - buf[i].x) * t,
                y: buf[i].y + (buf[i + 1].y - buf[i].y) * t,
            };
        }
        len -= 1;
    }
    buf[0]
}

/// Samples a circular arc passing through `p0`, `p1`, and `p2`.
pub fn sample_perfect_circle_arc(
    p0: OsuPoint,
    p1: OsuPoint,
    p2: OsuPoint,
    samples: usize,
) -> Vec<OsuPoint> {
    let n = samples.max(2);
    let det = 2.0 * (p0.x * (p1.y - p2.y) + p1.x * (p2.y - p0.y) + p2.x * (p0.y - p1.y));
    let linear_fallback = || {
        (0..n)
            .map(|i| {
                let t = i as f32 / (n - 1) as f32;
                OsuPoint {
                    x: p0.x + (p2.x - p0.x) * t,
                    y: p0.y + (p2.y - p0.y) * t,
                }
            })
            .collect()
    };

    if det.abs() < 1e-3 {
        return linear_fallback();
    }
    let p0_sq = p0.x * p0.x + p0.y * p0.y;
    let p1_sq = p1.x * p1.x + p1.y * p1.y;
    let p2_sq = p2.x * p2.x + p2.y * p2.y;
    let cx = (p0_sq * (p1.y - p2.y) + p1_sq * (p2.y - p0.y) + p2_sq * (p0.y - p1.y)) / det;
    let cy = (p0_sq * (p2.x - p1.x) + p1_sq * (p0.x - p2.x) + p2_sq * (p1.x - p0.x)) / det;
    let r = (p0.x - cx).hypot(p0.y - cy);
    if !r.is_finite() || r > 4000.0 {
        return linear_fallback();
    }

    let two_pi = 2.0 * PI;
    let norm = |a: f32| {
        let m = a % two_pi;
        if m < 0.0 {
            m + two_pi
        } else {
            m
        }
    };
    let a0 = (p0.y - cy).atan2(p0.x - cx);
    let a1 = (p1.y - cy).atan2(p1.x - cx);
    let a2 = (p2.y - cy).atan2(p2.x - cx);
    let mut sweep = norm(a2 - a0);
    if norm(a1 - a0) > sweep {
        sweep -= two_pi;
    }

    (0..n)
        .map(|i| {
            let t = i as f32 / (n - 1) as f32;
            let ang = a0 + sweep * t;
            OsuPoint {
                x: cx + ang.cos() * r,
                y: cy + ang.sin() * r,
            }
        })
        .collect()
}

/// Computes slider repeat progress `u` in `[0, 1]`, matching `OsuBeatmapEngine.sliderU`.
pub fn slider_u(raw: f32, repeats: u32) -> f32 {
    let reps = repeats.max(1) as f32;
    let scaled = raw.clamp(0.0, 1.0) * reps;
    let leg = scaled.floor() as i32;
    let frac = scaled - scaled.floor();
    if leg % 2 == 1 {
        1.0 - frac
    } else {
        frac
    }
}

// ---------------------------------------------------------------------------
// 2. `.osb` / `[Events]` Storyboard Parser & Timeline Evaluator
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
pub enum StoryboardLayer {
    Background = 0,
    Fail = 1,
    Pass = 2,
    Foreground = 3,
    Overlay = 4,
}

impl StoryboardLayer {
    pub fn parse(token: &str) -> Option<Self> {
        match token.trim() {
            "Background" | "0" => Some(Self::Background),
            "Fail" | "1" => Some(Self::Fail),
            "Pass" | "2" => Some(Self::Pass),
            "Foreground" | "3" => Some(Self::Foreground),
            "Overlay" | "4" => Some(Self::Overlay),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum StoryboardOrigin {
    TopLeft,
    TopCentre,
    TopRight,
    CentreLeft,
    Centre,
    CentreRight,
    BottomLeft,
    BottomCentre,
    BottomRight,
}

impl StoryboardOrigin {
    pub fn parse(token: &str) -> Self {
        match token.trim() {
            "TopLeft" | "0" => Self::TopLeft,
            "TopCentre" | "TopCenter" | "1" => Self::TopCentre,
            "TopRight" | "2" => Self::TopRight,
            "CentreLeft" | "CenterLeft" | "3" => Self::CentreLeft,
            "Centre" | "Center" | "4" => Self::Centre,
            "CentreRight" | "CenterRight" | "5" => Self::CentreRight,
            "BottomLeft" | "6" => Self::BottomLeft,
            "BottomCentre" | "BottomCenter" | "7" => Self::BottomCentre,
            "BottomRight" | "8" => Self::BottomRight,
            _ => Self::Centre,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum StoryboardLoopType {
    LoopForever,
    LoopOnce,
}

impl StoryboardLoopType {
    pub fn parse(token: Option<&str>) -> Self {
        match token.map(|s| s.trim()) {
            Some("LoopOnce") | Some("1") => Self::LoopOnce,
            _ => Self::LoopForever,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum StoryboardParameter {
    FlipH,
    FlipV,
    Additive,
}

impl StoryboardParameter {
    pub fn parse(token: &str) -> Option<Self> {
        match token.trim() {
            "H" | "h" => Some(Self::FlipH),
            "V" | "v" => Some(Self::FlipV),
            "A" | "a" => Some(Self::Additive),
            _ => None,
        }
    }
}

/// Evaluates osu! storyboard easing IDs `0..=34`.
///
/// IDs `0..=8` match `OsuStoryboard.kt` identically; IDs `9..=34` implement the
/// standard public Quart, Quint, Sine, Expo, Circ, Elastic, Back, and Bounce curves.
pub fn apply_easing(easing_id: i32, t: f32) -> f32 {
    let x = t.clamp(0.0, 1.0);
    if x == 0.0 || x == 1.0 {
        return x;
    }
    match easing_id {
        0 => x,                               // Linear
        1 | 4 => 1.0 - (1.0 - x) * (1.0 - x), // Out / QuadOut
        2 | 3 => x * x,                       // In / QuadIn
        5 => {
            // QuadInOut
            if x < 0.5 {
                2.0 * x * x
            } else {
                let u = -2.0 * x + 2.0;
                1.0 - (u * u) * 0.5
            }
        }
        6 => x * x * x, // CubicIn
        7 => {
            // CubicOut
            let u = 1.0 - x;
            1.0 - u * u * u
        }
        8 => {
            // CubicInOut
            if x < 0.5 {
                4.0 * x * x * x
            } else {
                let u = -2.0 * x + 2.0;
                1.0 - (u * u * u) * 0.5
            }
        }
        9 => x.powi(4),                // QuartIn
        10 => 1.0 - (1.0 - x).powi(4), // QuartOut
        11 => {
            // QuartInOut
            if x < 0.5 {
                8.0 * x.powi(4)
            } else {
                1.0 - (-2.0 * x + 2.0).powi(4) * 0.5
            }
        }
        12 => x.powi(5),               // QuintIn
        13 => 1.0 - (1.0 - x).powi(5), // QuintOut
        14 => {
            // QuintInOut
            if x < 0.5 {
                16.0 * x.powi(5)
            } else {
                1.0 - (-2.0 * x + 2.0).powi(5) * 0.5
            }
        }
        15 => 1.0 - (x * PI * 0.5).cos(),     // SineIn
        16 => (x * PI * 0.5).sin(),           // SineOut
        17 => -((PI * x).cos() - 1.0) * 0.5,  // SineInOut
        18 => 2.0_f32.powf(10.0 * (x - 1.0)), // ExpoIn
        19 => 1.0 - 2.0_f32.powf(-10.0 * x),  // ExpoOut
        20 => {
            // ExpoInOut
            if x < 0.5 {
                2.0_f32.powf(20.0 * x - 10.0) * 0.5
            } else {
                (2.0 - 2.0_f32.powf(-20.0 * x + 10.0)) * 0.5
            }
        }
        21 => 1.0 - (1.0 - x * x).max(0.0).sqrt(), // CircIn
        22 => (1.0 - (x - 1.0) * (x - 1.0)).max(0.0).sqrt(), // CircOut
        23 => {
            // CircInOut
            if x < 0.5 {
                (1.0 - (1.0 - (2.0 * x).powi(2)).max(0.0).sqrt()) * 0.5
            } else {
                ((1.0 - (-2.0 * x + 2.0).powi(2)).max(0.0).sqrt() + 1.0) * 0.5
            }
        }
        24 => {
            // ElasticIn
            let p = 0.3_f32;
            -2.0_f32.powf(10.0 * (x - 1.0)) * ((x - 1.0 - p / 4.0) * (2.0 * PI) / p).sin()
        }
        25 => {
            // ElasticOut
            let p = 0.3_f32;
            2.0_f32.powf(-10.0 * x) * ((x - p / 4.0) * (2.0 * PI) / p).sin() + 1.0
        }
        26 => {
            // ElasticHalfOut
            let p = 0.3_f32;
            2.0_f32.powf(-10.0 * x) * ((x * 0.5 - p / 4.0) * (2.0 * PI) / p).sin() + 1.0
        }
        27 => {
            // ElasticQuarterOut
            let p = 0.3_f32;
            2.0_f32.powf(-10.0 * x) * ((x * 0.25 - p / 4.0) * (2.0 * PI) / p).sin() + 1.0
        }
        28 => {
            // ElasticInOut
            let c = (2.0 * PI) / 4.5;
            if x < 0.5 {
                -(2.0_f32.powf(20.0 * x - 10.0) * ((20.0 * x - 11.125) * c).sin()) * 0.5
            } else {
                (2.0_f32.powf(-20.0 * x + 10.0) * ((20.0 * x - 11.125) * c).sin()) * 0.5 + 1.0
            }
        }
        29 => {
            // BackIn
            let s = 1.70158_f32;
            x * x * ((s + 1.0) * x - s)
        }
        30 => {
            // BackOut
            let s = 1.70158_f32;
            let u = x - 1.0;
            u * u * ((s + 1.0) * u + s) + 1.0
        }
        31 => {
            // BackInOut
            let s = 1.70158_f32 * 1.525;
            if x < 0.5 {
                let u = 2.0 * x;
                (u * u * ((s + 1.0) * u - s)) * 0.5
            } else {
                let u = 2.0 * x - 2.0;
                (u * u * ((s + 1.0) * u + s) + 2.0) * 0.5
            }
        }
        32 => 1.0 - bounce_out(1.0 - x), // BounceIn
        33 => bounce_out(x),             // BounceOut
        34 => {
            // BounceInOut
            if x < 0.5 {
                (1.0 - bounce_out(1.0 - 2.0 * x)) * 0.5
            } else {
                (1.0 + bounce_out(2.0 * x - 1.0)) * 0.5
            }
        }
        _ => x,
    }
}

fn bounce_out(x: f32) -> f32 {
    const N1: f32 = 7.5625;
    const D1: f32 = 2.75;
    if x < 1.0 / D1 {
        N1 * x * x
    } else if x < 2.0 / D1 {
        let u = x - 1.5 / D1;
        N1 * u * u + 0.75
    } else if x < 2.5 / D1 {
        let u = x - 2.25 / D1;
        N1 * u * u + 0.9375
    } else {
        let u = x - 2.625 / D1;
        N1 * u * u + 0.984375
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StoryboardBackground {
    pub file_path: String,
    pub x_offset: f32,
    pub y_offset: f32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StoryboardVideo {
    pub file_path: String,
    pub offset_ms: i64,
    pub x_offset: f32,
    pub y_offset: f32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StoryboardBreak {
    pub start_time_ms: i64,
    pub end_time_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub enum StoryboardCommand {
    Fade {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_opacity: f32,
        end_opacity: f32,
    },
    Move {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_x: f32,
        start_y: f32,
        end_x: f32,
        end_y: f32,
    },
    MoveX {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_x: f32,
        end_x: f32,
    },
    MoveY {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_y: f32,
        end_y: f32,
    },
    Scale {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_scale: f32,
        end_scale: f32,
    },
    VectorScale {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_x: f32,
        start_y: f32,
        end_x: f32,
        end_y: f32,
    },
    Rotate {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_rad: f32,
        end_rad: f32,
    },
    Color {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        start_r: u8,
        start_g: u8,
        start_b: u8,
        end_r: u8,
        end_g: u8,
        end_b: u8,
    },
    Parameter {
        easing: i32,
        start_time_ms: i64,
        end_time_ms: i64,
        parameter: StoryboardParameter,
    },
}

impl StoryboardCommand {
    pub fn start_time_ms(&self) -> i64 {
        match *self {
            Self::Fade { start_time_ms, .. }
            | Self::Move { start_time_ms, .. }
            | Self::MoveX { start_time_ms, .. }
            | Self::MoveY { start_time_ms, .. }
            | Self::Scale { start_time_ms, .. }
            | Self::VectorScale { start_time_ms, .. }
            | Self::Rotate { start_time_ms, .. }
            | Self::Color { start_time_ms, .. }
            | Self::Parameter { start_time_ms, .. } => start_time_ms,
        }
    }

    pub fn end_time_ms(&self) -> i64 {
        match *self {
            Self::Fade { end_time_ms, .. }
            | Self::Move { end_time_ms, .. }
            | Self::MoveX { end_time_ms, .. }
            | Self::MoveY { end_time_ms, .. }
            | Self::Scale { end_time_ms, .. }
            | Self::VectorScale { end_time_ms, .. }
            | Self::Rotate { end_time_ms, .. }
            | Self::Color { end_time_ms, .. }
            | Self::Parameter { end_time_ms, .. } => end_time_ms,
        }
    }

    fn shifted(&self, offset_ms: i64) -> Self {
        let mut cloned = self.clone();
        match &mut cloned {
            Self::Fade {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::Move {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::MoveX {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::MoveY {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::Scale {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::VectorScale {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::Rotate {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::Color {
                start_time_ms,
                end_time_ms,
                ..
            }
            | Self::Parameter {
                start_time_ms,
                end_time_ms,
                ..
            } => {
                *start_time_ms = start_time_ms.saturating_add(offset_ms);
                *end_time_ms = end_time_ms.saturating_add(offset_ms);
            }
        }
        cloned
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StoryboardTrigger {
    pub name: String,
    pub start_time_ms: Option<i64>,
    pub end_time_ms: Option<i64>,
    pub group_number: i32,
    pub commands: Vec<StoryboardCommand>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct ScalarEvent {
    start_time_ms: i64,
    end_time_ms: i64,
    easing: i32,
    start_value: f32,
    end_value: f32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct ColorEvent {
    start_time_ms: i64,
    end_time_ms: i64,
    easing: i32,
    start_r: u8,
    start_g: u8,
    start_b: u8,
    end_r: u8,
    end_g: u8,
    end_b: u8,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
struct ParameterEvent {
    start_time_ms: i64,
    end_time_ms: i64,
    parameter: StoryboardParameter,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct EvaluatedStoryboardSprite {
    pub layer: StoryboardLayer,
    pub origin: StoryboardOrigin,
    pub file_path: String,
    pub frame_index: usize,
    pub x: f32,
    pub y: f32,
    pub scale_x: f32,
    pub scale_y: f32,
    pub rotation: f32,
    pub alpha: f32,
    pub r: u8,
    pub g: u8,
    pub b: u8,
    pub additive: bool,
    pub flip_h: bool,
    pub flip_v: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct StoryboardSprite {
    pub layer: StoryboardLayer,
    pub origin: StoryboardOrigin,
    pub file_path: String,
    pub initial_x: f32,
    pub initial_y: f32,
    pub is_animation: bool,
    pub frame_count: usize,
    pub frame_delay_ms: f64,
    pub loop_type: StoryboardLoopType,
    pub start_time_ms: i64,
    pub end_time_ms: i64,
    pub has_commands: bool,
    pub triggers: Vec<StoryboardTrigger>,
    fade_events: Vec<ScalarEvent>,
    x_events: Vec<ScalarEvent>,
    y_events: Vec<ScalarEvent>,
    scale_x_events: Vec<ScalarEvent>,
    scale_y_events: Vec<ScalarEvent>,
    rotate_events: Vec<ScalarEvent>,
    color_events: Vec<ColorEvent>,
    parameter_events: Vec<ParameterEvent>,
}

impl StoryboardSprite {
    #[allow(clippy::too_many_arguments)]
    pub fn new(
        layer: StoryboardLayer,
        origin: StoryboardOrigin,
        file_path: String,
        initial_x: f32,
        initial_y: f32,
        is_animation: bool,
        frame_count: usize,
        frame_delay_ms: f64,
        loop_type: StoryboardLoopType,
        commands: Vec<StoryboardCommand>,
        triggers: Vec<StoryboardTrigger>,
    ) -> Self {
        let has_commands = !commands.is_empty();
        let start_time_ms = commands
            .iter()
            .map(StoryboardCommand::start_time_ms)
            .min()
            .unwrap_or(0);
        let end_time_ms = commands
            .iter()
            .map(StoryboardCommand::end_time_ms)
            .max()
            .unwrap_or(0);

        let mut fade_events = Vec::new();
        let mut x_events = Vec::new();
        let mut y_events = Vec::new();
        let mut scale_x_events = Vec::new();
        let mut scale_y_events = Vec::new();
        let mut rotate_events = Vec::new();
        let mut color_events = Vec::new();
        let mut parameter_events = Vec::new();

        for cmd in commands {
            match cmd {
                StoryboardCommand::Fade {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_opacity,
                    end_opacity,
                } => fade_events.push(ScalarEvent {
                    start_time_ms,
                    end_time_ms,
                    easing,
                    start_value: start_opacity,
                    end_value: end_opacity,
                }),
                StoryboardCommand::Move {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_x,
                    start_y,
                    end_x,
                    end_y,
                } => {
                    x_events.push(ScalarEvent {
                        start_time_ms,
                        end_time_ms,
                        easing,
                        start_value: start_x,
                        end_value: end_x,
                    });
                    y_events.push(ScalarEvent {
                        start_time_ms,
                        end_time_ms,
                        easing,
                        start_value: start_y,
                        end_value: end_y,
                    });
                }
                StoryboardCommand::MoveX {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_x,
                    end_x,
                } => x_events.push(ScalarEvent {
                    start_time_ms,
                    end_time_ms,
                    easing,
                    start_value: start_x,
                    end_value: end_x,
                }),
                StoryboardCommand::MoveY {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_y,
                    end_y,
                } => y_events.push(ScalarEvent {
                    start_time_ms,
                    end_time_ms,
                    easing,
                    start_value: start_y,
                    end_value: end_y,
                }),
                StoryboardCommand::Scale {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_scale,
                    end_scale,
                } => {
                    scale_x_events.push(ScalarEvent {
                        start_time_ms,
                        end_time_ms,
                        easing,
                        start_value: start_scale,
                        end_value: end_scale,
                    });
                    scale_y_events.push(ScalarEvent {
                        start_time_ms,
                        end_time_ms,
                        easing,
                        start_value: start_scale,
                        end_value: end_scale,
                    });
                }
                StoryboardCommand::VectorScale {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_x,
                    start_y,
                    end_x,
                    end_y,
                } => {
                    scale_x_events.push(ScalarEvent {
                        start_time_ms,
                        end_time_ms,
                        easing,
                        start_value: start_x,
                        end_value: end_x,
                    });
                    scale_y_events.push(ScalarEvent {
                        start_time_ms,
                        end_time_ms,
                        easing,
                        start_value: start_y,
                        end_value: end_y,
                    });
                }
                StoryboardCommand::Rotate {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_rad,
                    end_rad,
                } => rotate_events.push(ScalarEvent {
                    start_time_ms,
                    end_time_ms,
                    easing,
                    start_value: start_rad,
                    end_value: end_rad,
                }),
                StoryboardCommand::Color {
                    easing,
                    start_time_ms,
                    end_time_ms,
                    start_r,
                    start_g,
                    start_b,
                    end_r,
                    end_g,
                    end_b,
                } => color_events.push(ColorEvent {
                    start_time_ms,
                    end_time_ms,
                    easing,
                    start_r,
                    start_g,
                    start_b,
                    end_r,
                    end_g,
                    end_b,
                }),
                StoryboardCommand::Parameter {
                    start_time_ms,
                    end_time_ms,
                    parameter,
                    ..
                } => parameter_events.push(ParameterEvent {
                    start_time_ms,
                    end_time_ms,
                    parameter,
                }),
            }
        }

        // Stable sort preserves declaration order for equal start times.
        fade_events.sort_by_key(|e| e.start_time_ms);
        x_events.sort_by_key(|e| e.start_time_ms);
        y_events.sort_by_key(|e| e.start_time_ms);
        scale_x_events.sort_by_key(|e| e.start_time_ms);
        scale_y_events.sort_by_key(|e| e.start_time_ms);
        rotate_events.sort_by_key(|e| e.start_time_ms);
        color_events.sort_by_key(|e| e.start_time_ms);
        parameter_events.sort_by_key(|e| e.start_time_ms);

        Self {
            layer,
            origin,
            file_path,
            initial_x,
            initial_y,
            is_animation,
            frame_count: frame_count.max(1),
            frame_delay_ms: frame_delay_ms.max(0.0),
            loop_type,
            start_time_ms,
            end_time_ms,
            has_commands,
            triggers,
            fade_events,
            x_events,
            y_events,
            scale_x_events,
            scale_y_events,
            rotate_events,
            color_events,
            parameter_events,
        }
    }

    pub fn evaluate(&self, time_ms: i64) -> Option<EvaluatedStoryboardSprite> {
        if !self.has_commands || time_ms < self.start_time_ms || time_ms > self.end_time_ms {
            return None;
        }

        let alpha = sample_scalar(&self.fade_events, time_ms, 1.0).clamp(0.0, 1.0);
        if alpha <= 0.0 {
            return None;
        }

        let scale_x = sample_scalar(&self.scale_x_events, time_ms, 1.0);
        let scale_y = sample_scalar(&self.scale_y_events, time_ms, 1.0);
        if scale_x == 0.0 || scale_y == 0.0 {
            return None;
        }

        let x = sample_scalar(&self.x_events, time_ms, self.initial_x);
        let y = sample_scalar(&self.y_events, time_ms, self.initial_y);
        let rotation = sample_scalar(&self.rotate_events, time_ms, 0.0);
        let (r, g, b) = sample_color(&self.color_events, time_ms);

        let mut flip_h = false;
        let mut flip_v = false;
        let mut additive = false;
        for param in &self.parameter_events {
            let active = if param.start_time_ms == param.end_time_ms {
                time_ms >= param.start_time_ms
            } else {
                time_ms >= param.start_time_ms && time_ms <= param.end_time_ms
            };
            if active {
                match param.parameter {
                    StoryboardParameter::FlipH => flip_h = true,
                    StoryboardParameter::FlipV => flip_v = true,
                    StoryboardParameter::Additive => additive = true,
                }
            }
        }

        let frame_index = if self.is_animation && self.frame_count > 1 && self.frame_delay_ms > 0.0
        {
            let elapsed = (time_ms - self.start_time_ms).max(0) as f64;
            let raw_frame = (elapsed / self.frame_delay_ms) as u64;
            match self.loop_type {
                StoryboardLoopType::LoopForever => (raw_frame % self.frame_count as u64) as usize,
                StoryboardLoopType::LoopOnce => {
                    raw_frame.min((self.frame_count - 1) as u64) as usize
                }
            }
        } else {
            0
        };

        let file_path = if self.is_animation {
            resolve_frame_path(&self.file_path, frame_index)
        } else {
            self.file_path.clone()
        };

        Some(EvaluatedStoryboardSprite {
            layer: self.layer,
            origin: self.origin,
            file_path,
            frame_index,
            x,
            y,
            scale_x,
            scale_y,
            rotation,
            alpha,
            r,
            g,
            b,
            additive,
            flip_h,
            flip_v,
        })
    }
}

fn event_progress(start_ms: i64, end_ms: i64, easing: i32, time_ms: i64) -> f32 {
    if time_ms <= start_ms || end_ms <= start_ms {
        return if time_ms >= end_ms { 1.0 } else { 0.0 };
    }
    if time_ms >= end_ms {
        return 1.0;
    }
    let raw = (time_ms - start_ms) as f32 / (end_ms - start_ms) as f32;
    apply_easing(easing, raw)
}

fn sample_scalar(events: &[ScalarEvent], time_ms: i64, default_value: f32) -> f32 {
    if events.is_empty() {
        return default_value;
    }
    if time_ms < events[0].start_time_ms {
        return events[0].start_value;
    }
    let mut chosen = &events[0];
    for ev in &events[1..] {
        if ev.start_time_ms <= time_ms {
            chosen = ev;
        } else {
            break;
        }
    }
    let factor = event_progress(
        chosen.start_time_ms,
        chosen.end_time_ms,
        chosen.easing,
        time_ms,
    );
    chosen.start_value + (chosen.end_value - chosen.start_value) * factor
}

fn sample_color(events: &[ColorEvent], time_ms: i64) -> (u8, u8, u8) {
    if events.is_empty() {
        return (255, 255, 255);
    }
    if time_ms < events[0].start_time_ms {
        return (events[0].start_r, events[0].start_g, events[0].start_b);
    }
    let mut chosen = &events[0];
    for ev in &events[1..] {
        if ev.start_time_ms <= time_ms {
            chosen = ev;
        } else {
            break;
        }
    }
    let factor = event_progress(
        chosen.start_time_ms,
        chosen.end_time_ms,
        chosen.easing,
        time_ms,
    );
    let lerp_u8 = |a: u8, b: u8| -> u8 {
        (a as f32 + (b as f32 - a as f32) * factor).clamp(0.0, 255.0) as u8
    };
    (
        lerp_u8(chosen.start_r, chosen.end_r),
        lerp_u8(chosen.start_g, chosen.end_g),
        lerp_u8(chosen.start_b, chosen.end_b),
    )
}

fn resolve_frame_path(base_path: &str, frame_index: usize) -> String {
    let last_slash = base_path.rfind('/');
    let last_dot = base_path.rfind('.');
    match (last_dot, last_slash) {
        (Some(dot), Some(slash)) if dot > slash => {
            format!("{}{}{}", &base_path[..dot], frame_index, &base_path[dot..])
        }
        (Some(dot), None) => format!("{}{}{}", &base_path[..dot], frame_index, &base_path[dot..]),
        _ => format!("{}{}", base_path, frame_index),
    }
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct OsuStoryboard {
    pub background: Option<StoryboardBackground>,
    pub video: Option<StoryboardVideo>,
    pub breaks: Vec<StoryboardBreak>,
    pub sprites: Vec<StoryboardSprite>,
    pub variables: HashMap<String, String>,
}

/// Parses `.osu` `[Events]` and optional `.osb` storyboard text into a merged `OsuStoryboard`.
pub fn parse_osu_storyboard(osu_text: &str, osb_text: Option<&str>) -> OsuStoryboard {
    let mut from_osu = parse_single_storyboard(osu_text);
    let Some(osb) = osb_text.filter(|s| !s.is_empty()) else {
        from_osu.sprites.sort_by_key(|s| s.layer);
        return from_osu;
    };
    let mut from_osb = parse_single_storyboard(osb);

    let mut breaks = from_osu.breaks;
    breaks.append(&mut from_osb.breaks);
    breaks.sort_by_key(|b| b.start_time_ms);

    let mut sprites = from_osu.sprites;
    sprites.append(&mut from_osb.sprites);
    sprites.sort_by_key(|s| s.layer);

    let mut variables = from_osu.variables;
    for (k, v) in from_osb.variables {
        variables.insert(k, v);
    }

    OsuStoryboard {
        background: from_osu.background.or(from_osb.background),
        video: from_osu.video.or(from_osb.video),
        breaks,
        sprites,
        variables,
    }
}

/// Evaluates all active storyboard sprites visible at `time_ms`.
pub fn evaluate_storyboard_frame(
    storyboard: &OsuStoryboard,
    time_ms: i64,
) -> Vec<EvaluatedStoryboardSprite> {
    let mut visible = Vec::with_capacity(storyboard.sprites.len());
    for sprite in &storyboard.sprites {
        if let Some(ev) = sprite.evaluate(time_ms) {
            visible.push(ev);
        }
    }
    visible
}

struct SpriteBuilder {
    layer: StoryboardLayer,
    origin: StoryboardOrigin,
    file_path: String,
    x: f32,
    y: f32,
    is_animation: bool,
    frame_count: usize,
    frame_delay_ms: f64,
    loop_type: StoryboardLoopType,
    commands: Vec<StoryboardCommand>,
    triggers: Vec<StoryboardTrigger>,
}

impl SpriteBuilder {
    fn build(self) -> StoryboardSprite {
        StoryboardSprite::new(
            self.layer,
            self.origin,
            self.file_path,
            self.x,
            self.y,
            self.is_animation,
            self.frame_count,
            self.frame_delay_ms,
            self.loop_type,
            self.commands,
            self.triggers,
        )
    }
}

enum ActiveGroup {
    Loop {
        start_time_ms: i64,
        loop_count: usize,
        commands: Vec<StoryboardCommand>,
    },
    Trigger {
        name: String,
        start_time_ms: Option<i64>,
        end_time_ms: Option<i64>,
        group_number: i32,
        commands: Vec<StoryboardCommand>,
    },
}

fn flush_group(
    current_sprite: &mut Option<SpriteBuilder>,
    current_group: &mut Option<ActiveGroup>,
) {
    let (Some(sprite), Some(group)) = (current_sprite.as_mut(), current_group.take()) else {
        return;
    };
    match group {
        ActiveGroup::Loop {
            start_time_ms,
            loop_count,
            commands,
        } => {
            if !commands.is_empty() {
                let loop_duration = commands
                    .iter()
                    .map(StoryboardCommand::end_time_ms)
                    .max()
                    .unwrap_or(0);
                let iterations = if loop_duration <= 0 {
                    1
                } else {
                    loop_count.clamp(1, MAX_LOOP_EXPANSION)
                };
                for iter in 0..iterations {
                    let offset_ms =
                        start_time_ms.saturating_add((iter as i64).saturating_mul(loop_duration));
                    for cmd in &commands {
                        sprite.commands.push(cmd.shifted(offset_ms));
                    }
                }
            }
        }
        ActiveGroup::Trigger {
            name,
            start_time_ms,
            end_time_ms,
            group_number,
            commands,
        } => sprite.triggers.push(StoryboardTrigger {
            name,
            start_time_ms,
            end_time_ms,
            group_number,
            commands,
        }),
    }
}

fn flush_sprite(
    current_sprite: &mut Option<SpriteBuilder>,
    current_group: &mut Option<ActiveGroup>,
    sprites: &mut Vec<StoryboardSprite>,
) {
    flush_group(current_sprite, current_group);
    if let Some(builder) = current_sprite.take() {
        sprites.push(builder.build());
    }
}

fn parse_single_storyboard(raw_text: &str) -> OsuStoryboard {
    let text = raw_text.strip_prefix('\u{FEFF}').unwrap_or(raw_text);
    let mut variables: HashMap<String, String> = HashMap::new();
    let mut ordered_vars: Vec<(String, String)> = Vec::new();
    let mut section = String::new();

    let mut background: Option<StoryboardBackground> = None;
    let mut video: Option<StoryboardVideo> = None;
    let mut breaks: Vec<StoryboardBreak> = Vec::new();
    let mut sprites: Vec<StoryboardSprite> = Vec::new();

    let mut current_sprite: Option<SpriteBuilder> = None;
    let mut current_group: Option<ActiveGroup> = None;

    for raw_line in text.lines() {
        let trimmed = raw_line.trim();
        if trimmed.is_empty() || trimmed.starts_with("//") {
            continue;
        }
        if trimmed.starts_with('[') && trimmed.ends_with(']') {
            flush_sprite(&mut current_sprite, &mut current_group, &mut sprites);
            section = trimmed.to_string();
            continue;
        }

        match section.as_str() {
            "[Variables]" => {
                if let Some((k, v)) = trimmed.split_once('=') {
                    let key = k.trim();
                    let val = v.trim();
                    if key.starts_with('$') {
                        variables.insert(key.to_string(), val.to_string());
                        ordered_vars = variables
                            .iter()
                            .map(|(rk, rv)| (rk.clone(), rv.clone()))
                            .collect();
                        // Longest-first prevents $a from replacing prefixes of $ab.
                        ordered_vars.sort_by_key(|v| std::cmp::Reverse(v.0.len()));
                    }
                }
            }
            "[Events]" => {
                let depth = count_indent_depth(raw_line);
                let substituted = if ordered_vars.is_empty() {
                    raw_line.to_string()
                } else {
                    substitute_variables(raw_line, &ordered_vars)
                };
                let slice_start = depth.min(substituted.len());
                let content = substituted[slice_start..].trim();
                if content.is_empty() || content.starts_with("//") {
                    continue;
                }
                let parts = split_csv_line(content);
                if parts.is_empty() {
                    continue;
                }

                if depth == 0 {
                    flush_sprite(&mut current_sprite, &mut current_group, &mut sprites);
                    match parts[0].trim() {
                        "0" | "Background" if parts.len() >= 3 => {
                            background = Some(StoryboardBackground {
                                file_path: clean_path(&parts[2]),
                                x_offset: parts
                                    .get(3)
                                    .and_then(|s| s.trim().parse().ok())
                                    .unwrap_or(0.0),
                                y_offset: parts
                                    .get(4)
                                    .and_then(|s| s.trim().parse().ok())
                                    .unwrap_or(0.0),
                            });
                        }
                        "1" | "Video" if parts.len() >= 3 => {
                            video = Some(StoryboardVideo {
                                file_path: clean_path(&parts[2]),
                                offset_ms: parts[1].trim().parse().unwrap_or(0),
                                x_offset: parts
                                    .get(3)
                                    .and_then(|s| s.trim().parse().ok())
                                    .unwrap_or(0.0),
                                y_offset: parts
                                    .get(4)
                                    .and_then(|s| s.trim().parse().ok())
                                    .unwrap_or(0.0),
                            });
                        }
                        "2" | "Break" if parts.len() >= 3 => {
                            if let (Ok(start), Ok(end)) = (
                                parts[1].trim().parse::<i64>(),
                                parts[2].trim().parse::<i64>(),
                            ) {
                                breaks.push(StoryboardBreak {
                                    start_time_ms: start,
                                    end_time_ms: end,
                                });
                            }
                        }
                        "4" | "Sprite" if parts.len() >= 6 => {
                            let Some(layer) = StoryboardLayer::parse(&parts[1]) else {
                                continue;
                            };
                            let origin = StoryboardOrigin::parse(&parts[2]);
                            let file_path = clean_path(&parts[3]);
                            let x = parts[4].trim().parse::<f32>().unwrap_or(0.0);
                            let y = parts[5].trim().parse::<f32>().unwrap_or(0.0);
                            current_sprite = Some(SpriteBuilder {
                                layer,
                                origin,
                                file_path,
                                x,
                                y,
                                is_animation: false,
                                frame_count: 1,
                                frame_delay_ms: 0.0,
                                loop_type: StoryboardLoopType::LoopForever,
                                commands: Vec::new(),
                                triggers: Vec::new(),
                            });
                        }
                        "6" | "Animation" if parts.len() >= 8 => {
                            let Some(layer) = StoryboardLayer::parse(&parts[1]) else {
                                continue;
                            };
                            let origin = StoryboardOrigin::parse(&parts[2]);
                            let file_path = clean_path(&parts[3]);
                            let x = parts[4].trim().parse::<f32>().unwrap_or(0.0);
                            let y = parts[5].trim().parse::<f32>().unwrap_or(0.0);
                            let frame_count = parts[6].trim().parse::<usize>().unwrap_or(1).max(1);
                            let frame_delay_ms =
                                parts[7].trim().parse::<f64>().unwrap_or(0.0).max(0.0);
                            let loop_type =
                                StoryboardLoopType::parse(parts.get(8).map(String::as_str));
                            current_sprite = Some(SpriteBuilder {
                                layer,
                                origin,
                                file_path,
                                x,
                                y,
                                is_animation: true,
                                frame_count,
                                frame_delay_ms,
                                loop_type,
                                commands: Vec::new(),
                                triggers: Vec::new(),
                            });
                        }
                        _ => {}
                    }
                } else if current_sprite.is_some() {
                    let op = parts[0].trim();
                    if depth == 1 {
                        flush_group(&mut current_sprite, &mut current_group);
                        match op {
                            "L" if parts.len() >= 3 => {
                                let start_time_ms = parts[1].trim().parse::<i64>().unwrap_or(0);
                                let loop_count = parts[2].trim().parse::<usize>().unwrap_or(1);
                                current_group = Some(ActiveGroup::Loop {
                                    start_time_ms,
                                    loop_count,
                                    commands: Vec::new(),
                                });
                            }
                            "T" if parts.len() >= 2 => {
                                current_group = Some(ActiveGroup::Trigger {
                                    name: parts[1].trim().to_string(),
                                    start_time_ms: parts.get(2).and_then(|s| s.trim().parse().ok()),
                                    end_time_ms: parts.get(3).and_then(|s| s.trim().parse().ok()),
                                    group_number: parts
                                        .get(4)
                                        .and_then(|s| s.trim().parse().ok())
                                        .unwrap_or(0),
                                    commands: Vec::new(),
                                });
                            }
                            _ => {
                                if let Some(sprite) = current_sprite.as_mut() {
                                    parse_commands(&parts, &mut sprite.commands);
                                }
                            }
                        }
                    } else {
                        let target = match current_group.as_mut() {
                            Some(ActiveGroup::Loop { commands, .. })
                            | Some(ActiveGroup::Trigger { commands, .. }) => commands,
                            None => &mut current_sprite.as_mut().unwrap().commands,
                        };
                        parse_commands(&parts, target);
                    }
                }
            }
            _ => {}
        }
    }

    flush_sprite(&mut current_sprite, &mut current_group, &mut sprites);
    breaks.sort_by_key(|b| b.start_time_ms);

    OsuStoryboard {
        background,
        video,
        breaks,
        sprites,
        variables,
    }
}

fn parse_commands(parts: &[String], out: &mut Vec<StoryboardCommand>) {
    if parts.len() < 5 {
        return;
    }
    let op = parts[0].trim();
    let easing = parts[1].trim().parse::<i32>().unwrap_or(0);
    let Ok(start_ms) = parts[2].trim().parse::<i64>() else {
        return;
    };
    let end_token = parts[3].trim();
    let end_ms = if end_token.is_empty() {
        start_ms
    } else {
        end_token.parse::<i64>().unwrap_or(start_ms)
    };
    let step_ms = end_ms - start_ms;
    let raw_params = &parts[4..];

    match op {
        "P" => {
            if let Some(parameter) = StoryboardParameter::parse(&raw_params[0]) {
                out.push(StoryboardCommand::Parameter {
                    easing,
                    start_time_ms: start_ms,
                    end_time_ms: end_ms,
                    parameter,
                });
            }
        }
        "F" | "MX" | "MY" | "S" | "R" => {
            let values: Vec<f32> = raw_params
                .iter()
                .filter_map(|s| s.trim().parse::<f32>().ok())
                .filter(|v| v.is_finite())
                .collect();
            emit_tuple_segments(&values, 1, start_ms, step_ms, |s, e, from, to| {
                out.push(match op {
                    "F" => StoryboardCommand::Fade {
                        easing,
                        start_time_ms: s,
                        end_time_ms: e,
                        start_opacity: from[0],
                        end_opacity: to[0],
                    },
                    "MX" => StoryboardCommand::MoveX {
                        easing,
                        start_time_ms: s,
                        end_time_ms: e,
                        start_x: from[0],
                        end_x: to[0],
                    },
                    "MY" => StoryboardCommand::MoveY {
                        easing,
                        start_time_ms: s,
                        end_time_ms: e,
                        start_y: from[0],
                        end_y: to[0],
                    },
                    "S" => StoryboardCommand::Scale {
                        easing,
                        start_time_ms: s,
                        end_time_ms: e,
                        start_scale: from[0],
                        end_scale: to[0],
                    },
                    _ => StoryboardCommand::Rotate {
                        easing,
                        start_time_ms: s,
                        end_time_ms: e,
                        start_rad: from[0],
                        end_rad: to[0],
                    },
                });
            });
        }
        "M" | "V" => {
            let values: Vec<f32> = raw_params
                .iter()
                .filter_map(|s| s.trim().parse::<f32>().ok())
                .filter(|v| v.is_finite())
                .collect();
            emit_tuple_segments(&values, 2, start_ms, step_ms, |s, e, from, to| {
                out.push(if op == "M" {
                    StoryboardCommand::Move {
                        easing,
                        start_time_ms: s,
                        end_time_ms: e,
                        start_x: from[0],
                        start_y: from[1],
                        end_x: to[0],
                        end_y: to[1],
                    }
                } else {
                    StoryboardCommand::VectorScale {
                        easing,
                        start_time_ms: s,
                        end_time_ms: e,
                        start_x: from[0],
                        start_y: from[1],
                        end_x: to[0],
                        end_y: to[1],
                    }
                });
            });
        }
        "C" => {
            let values: Vec<f32> = raw_params
                .iter()
                .filter_map(|s| s.trim().parse::<f32>().ok())
                .filter(|v| v.is_finite())
                .collect();
            emit_tuple_segments(&values, 3, start_ms, step_ms, |s, e, from, to| {
                out.push(StoryboardCommand::Color {
                    easing,
                    start_time_ms: s,
                    end_time_ms: e,
                    start_r: from[0].clamp(0.0, 255.0) as u8,
                    start_g: from[1].clamp(0.0, 255.0) as u8,
                    start_b: from[2].clamp(0.0, 255.0) as u8,
                    end_r: to[0].clamp(0.0, 255.0) as u8,
                    end_g: to[1].clamp(0.0, 255.0) as u8,
                    end_b: to[2].clamp(0.0, 255.0) as u8,
                });
            });
        }
        _ => {}
    }
}

fn emit_tuple_segments<F>(
    values: &[f32],
    tuple_size: usize,
    start_ms: i64,
    step_ms: i64,
    mut emit: F,
) where
    F: FnMut(i64, i64, &[f32], &[f32]),
{
    let count = values.len() / tuple_size;
    if count == 0 {
        return;
    }
    if count == 1 {
        let single = &values[..tuple_size];
        emit(start_ms, start_ms.saturating_add(step_ms), single, single);
        return;
    }
    for seg in 0..(count - 1) {
        let seg_start = start_ms.saturating_add((seg as i64).saturating_mul(step_ms));
        let seg_end = seg_start.saturating_add(step_ms);
        let from = &values[seg * tuple_size..(seg + 1) * tuple_size];
        let to = &values[(seg + 1) * tuple_size..(seg + 2) * tuple_size];
        emit(seg_start, seg_end, from, to);
    }
}

fn count_indent_depth(line: &str) -> usize {
    line.bytes()
        .take_while(|&b| b == b' ' || b == b'_' || b == b'\t')
        .count()
}

fn substitute_variables(line: &str, ordered_vars: &[(String, String)]) -> String {
    if !line.contains('$') {
        return line.to_string();
    }
    let mut result = line.to_string();
    for (key, value) in ordered_vars {
        if result.contains(key.as_str()) {
            result = result.replace(key.as_str(), value.as_str());
        }
    }
    result
}

fn clean_path(raw: &str) -> String {
    let trimmed = raw.trim();
    let unquoted = if trimmed.len() >= 2 && trimmed.starts_with('"') && trimmed.ends_with('"') {
        &trimmed[1..trimmed.len() - 1]
    } else {
        trimmed
    };
    unquoted.replace('\\', "/")
}

fn split_csv_line(line: &str) -> Vec<String> {
    let mut parts = Vec::new();
    let mut current = String::new();
    let mut in_quotes = false;
    for ch in line.chars() {
        match ch {
            '"' => {
                in_quotes = !in_quotes;
                current.push(ch);
            }
            ',' if !in_quotes => {
                parts.push(std::mem::take(&mut current));
            }
            _ => current.push(ch),
        }
    }
    parts.push(current);
    parts
}

// ---------------------------------------------------------------------------
// 3. `dazhu` Course / Obstacle Parser & Rhythm Grid
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum DazhuFeatureKind {
    Spike,
    DoubleSpike,
    Platform,
    JumpPadYellow,
    JumpOrbYellow,
    JumpOrbPink,
    Sawblade,
    PortalShip,
    PortalWave,
    PortalUfo,
    PortalCube,
    PortalGravity,
}

impl DazhuFeatureKind {
    pub fn parse(token: &str) -> Option<Self> {
        match token.trim().to_ascii_uppercase().as_str() {
            "SPIKE" => Some(Self::Spike),
            "DOUBLE_SPIKE" => Some(Self::DoubleSpike),
            "PLATFORM" => Some(Self::Platform),
            "JUMP_PAD_YELLOW" => Some(Self::JumpPadYellow),
            "JUMP_ORB_YELLOW" => Some(Self::JumpOrbYellow),
            "JUMP_ORB_PINK" => Some(Self::JumpOrbPink),
            "SAWBLADE" => Some(Self::Sawblade),
            "PORTAL_SHIP" => Some(Self::PortalShip),
            "PORTAL_WAVE" => Some(Self::PortalWave),
            "PORTAL_UFO" => Some(Self::PortalUfo),
            "PORTAL_CUBE" => Some(Self::PortalCube),
            "PORTAL_GRAVITY" => Some(Self::PortalGravity),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DazhuLevelElement {
    pub id: usize,
    pub time_ms: i64,
    pub kind: DazhuFeatureKind,
    pub elevation_norm: f32,
    pub width_ms: i64,
}

/// Parses a `dazhu` course from JSON array, JSON `{"elements": [...]}`, or CSV rows.
/// Always returns elements sorted by `time_ms` and never panics on malformed input.
pub fn parse_dazhu_course(raw: &str) -> Vec<DazhuLevelElement> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Vec::new();
    }
    let mut elements = if trimmed.starts_with('[') || trimmed.starts_with('{') {
        parse_dazhu_json(trimmed)
    } else {
        parse_dazhu_csv(trimmed)
    };
    elements.sort_by_key(|el| el.time_ms);
    elements
}

fn parse_dazhu_json(json_text: &str) -> Vec<DazhuLevelElement> {
    let Ok(val) = serde_json::from_str::<Value>(json_text) else {
        return Vec::new();
    };
    let arr = match val {
        Value::Array(items) => items,
        Value::Object(mut map) => match map.remove("elements") {
            Some(Value::Array(items)) => items,
            _ => return Vec::new(),
        },
        _ => return Vec::new(),
    };

    let mut out = Vec::with_capacity(arr.len());
    for (i, item) in arr.into_iter().enumerate() {
        let Some(obj) = item.as_object() else {
            continue;
        };
        let Some(kind_str) = obj.get("kind").and_then(Value::as_str) else {
            continue;
        };
        let Some(kind) = DazhuFeatureKind::parse(kind_str) else {
            continue;
        };
        let time_ms = obj
            .get("timeMs")
            .and_then(|v| v.as_i64().or_else(|| v.as_f64().map(|f| f as i64)))
            .unwrap_or(-1);
        if time_ms < 0 {
            continue;
        }
        let elevation_norm = obj
            .get("elevation")
            .or_else(|| obj.get("elevationNorm"))
            .and_then(Value::as_f64)
            .unwrap_or(0.0) as f32;
        let width_ms = obj
            .get("widthMs")
            .and_then(|v| v.as_i64().or_else(|| v.as_f64().map(|f| f as i64)))
            .unwrap_or(0)
            .max(0);
        out.push(DazhuLevelElement {
            id: i,
            time_ms,
            kind,
            elevation_norm: elevation_norm.clamp(0.0, 1.0),
            width_ms,
        });
    }
    out
}

fn parse_dazhu_csv(csv_text: &str) -> Vec<DazhuLevelElement> {
    let mut out = Vec::new();
    let mut next_id = 0usize;
    for raw_line in csv_text.lines() {
        let line = raw_line.trim();
        if line.is_empty()
            || line.starts_with('#')
            || line.len() >= 6 && line[..6].eq_ignore_ascii_case("timeMs")
        {
            continue;
        }
        let parts: Vec<&str> = line.split(',').map(|s| s.trim()).collect();
        if parts.len() < 2 {
            continue;
        }
        let Ok(time_ms) = parts[0].parse::<i64>() else {
            continue;
        };
        if time_ms < 0 {
            continue;
        }
        let Some(kind) = DazhuFeatureKind::parse(parts[1]) else {
            continue;
        };
        let elevation_norm = parts
            .get(2)
            .and_then(|s| s.parse::<f32>().ok())
            .filter(|v| v.is_finite())
            .unwrap_or(0.0)
            .clamp(0.0, 1.0);
        let width_ms = parts
            .get(3)
            .and_then(|s| s.parse::<i64>().ok())
            .unwrap_or(0)
            .max(0);
        out.push(DazhuLevelElement {
            id: next_id,
            time_ms,
            kind,
            elevation_norm,
            width_ms,
        });
        next_id += 1;
    }
    out
}

/// Monotone tempo-tracking clock with 50–200 BPM range, matching `RhythmGrid.kt`.
#[derive(Debug, Clone)]
pub struct RhythmGrid {
    attacks: [i64; 24],
    count: usize,
    floor: f32,
    previous: f32,
    last: i64,
    position: f64,
    pull: f64,
    initial_period: f64,
    active_energy_ms: i64,
    period: f64,
    onset_confidence: f32,
    energy_envelope: f32,
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct RhythmGridStep {
    pub position_ms: i64,
    pub bpm: f32,
    pub period_ms: f64,
    pub onset_confidence: f32,
    pub energy_envelope: f32,
}

impl RhythmGrid {
    pub fn new(start: i64, initial_bpm: f32) -> Self {
        let initial_period =
            (60_000.0 / initial_bpm.clamp(50.0, 200.0) as f64).clamp(300.0, 1200.0);
        Self {
            attacks: [0; 24],
            count: 0,
            floor: 0.0,
            previous: 0.0,
            last: start,
            position: start as f64,
            pull: 0.0,
            initial_period,
            active_energy_ms: 0,
            period: initial_period,
            onset_confidence: 0.0,
            energy_envelope: 0.0,
        }
    }

    pub fn period(&self) -> f64 {
        self.period
    }

    pub fn onset_confidence(&self) -> f32 {
        self.onset_confidence
    }

    pub fn energy_envelope(&self) -> f32 {
        self.energy_envelope
    }

    pub fn current_bpm(&self) -> f32 {
        ((60_000.0 / self.period.clamp(300.0, 1200.0)) as f32).clamp(50.0, 200.0)
    }

    pub fn seek(&mut self, ms: i64) -> i64 {
        self.count = 0;
        self.previous = 0.0;
        self.floor = 0.0;
        self.pull = 0.0;
        self.onset_confidence = 0.0;
        self.energy_envelope = 0.0;
        self.active_energy_ms = 0;
        self.last = ms;
        self.position = ms as f64 * 500.0 / self.period;
        self.position.round() as i64
    }

    pub fn set_prior_bpm(&mut self, bpm: f32) {
        let next_period = (60_000.0 / bpm.clamp(50.0, 200.0) as f64).clamp(300.0, 1200.0);
        self.initial_period = next_period;
        if self.count < 4 {
            self.period = next_period;
        }
    }

    pub fn advance(&mut self, ms: i64, energy: f32) -> i64 {
        let dt = ms - self.last;
        if !(0..=500).contains(&dt) {
            return self.seek(ms);
        }
        self.last = ms;
        let max_corr = dt as f64 * 0.14;
        let correction = self.pull.clamp(-max_corr, max_corr);
        self.position += dt as f64 * 500.0 / self.period + correction;
        self.pull -= correction;

        let rms = if energy.is_finite() {
            energy.clamp(0.0, 1.0)
        } else {
            0.0
        };
        let env_rate = if rms > self.energy_envelope {
            dt as f32 / 120.0
        } else {
            dt as f32 / 320.0
        };
        self.energy_envelope = (self.energy_envelope
            + (rms - self.energy_envelope) * env_rate.clamp(0.0, 1.0))
        .clamp(0.0, 1.0);
        if self.energy_envelope > 0.014 {
            self.active_energy_ms += dt;
        } else {
            self.active_energy_ms = (self.active_energy_ms - dt / 2).max(0);
        }

        if rms > (0.003_f32).max(self.floor * 1.22)
            && rms - self.previous > (0.002_f32).max(self.floor * 0.13)
            && (self.count == 0 || ms - self.attacks[self.count - 1] >= 145)
        {
            self.attack(ms);
        } else if self.count > 0 && ms - self.attacks[self.count - 1] > 2400 {
            self.onset_confidence = (self.onset_confidence * 0.92).max(0.0);
        }
        self.previous = rms;
        self.floor += (rms - self.floor) * (dt as f32 / 180.0).min(1.0);
        self.position.round() as i64
    }

    pub fn is_rhythm_ready(
        &self,
        elapsed_ms: i64,
        intro_hold_ms: i64,
        min_energy: f32,
        min_confidence: f32,
    ) -> bool {
        if elapsed_ms < 600 {
            return false;
        }
        let has_sustained_audio =
            self.energy_envelope >= min_energy && self.active_energy_ms >= 450;
        let locked_beat = has_sustained_audio
            && self.onset_confidence >= min_confidence
            && elapsed_ms >= (intro_hold_ms as f32 * 0.55) as i64;
        let slow_wake_failsafe = has_sustained_audio && elapsed_ms >= intro_hold_ms + 1800;
        let silent_fallback = elapsed_ms >= intro_hold_ms + 4500;
        locked_beat || slow_wake_failsafe || silent_fallback
    }

    fn attack(&mut self, ms: i64) {
        if self.count > 0 && ms - self.attacks[self.count - 1] > 2600 {
            self.count = 0;
            self.onset_confidence *= 0.45;
        }
        if self.count == self.attacks.len() {
            self.attacks.copy_within(1.., 0);
            self.count -= 1;
        }
        self.attacks[self.count] = ms;
        self.count += 1;
        if self.count < 4 {
            return;
        }

        let mut best = 2.25_f64;
        let mut winner = 0.0_f64;
        for i in 0..(self.count - 1) {
            let gap = ms - self.attacks[i];
            let max_beats = 8.min((gap / 300) as usize);
            for beats in 1..=max_beats {
                let candidate = gap as f64 / beats as f64;
                if !(300.0..=1200.0).contains(&candidate) {
                    continue;
                }
                let mut score = 0.0_f64;
                for &attack in &self.attacks[..self.count - 1] {
                    let age = (ms - attack) as f64;
                    let n = (age / candidate).round();
                    if !(1.0..=10.0).contains(&n) {
                        continue;
                    }
                    let error = (age - n * candidate).abs();
                    let tolerance = if candidate >= 850.0 { 85.0 } else { 68.0 };
                    let weight = if n <= 4.0 { 1.0 } else { 0.65 };
                    score += (1.0 - error / tolerance).max(0.0) * weight;
                }
                let stability_penalty = (candidate / self.period).ln().abs() * 0.62
                    + (candidate / self.initial_period).ln().abs() * 0.22;
                score -= stability_penalty;
                if score > best {
                    best = score;
                    winner = candidate;
                }
            }
        }
        if winner == 0.0 {
            self.onset_confidence = (self.onset_confidence * 0.90).max(0.0);
            return;
        }
        let target_confidence = ((best - 1.5) / 5.5).clamp(0.0, 1.0) as f32;
        self.onset_confidence =
            (self.onset_confidence * 0.55 + target_confidence * 0.45).clamp(0.0, 1.0);
        let gain = if self.count <= 6 { 0.68 } else { 0.26 };
        self.period += (winner - self.period) * gain;
        self.pull = (self.position / 500.0).round() * 500.0 - self.position;
    }
}

/// Evaluates a `RhythmGrid` across `(timestamp_ms, energy)` samples.
pub fn build_rhythm_grid(
    start_ms: i64,
    initial_bpm: f32,
    samples: &[(i64, f32)],
) -> Vec<RhythmGridStep> {
    let mut grid = RhythmGrid::new(start_ms, initial_bpm);
    let mut out = Vec::with_capacity(samples.len());
    for &(ms, energy) in samples {
        let position_ms = grid.advance(ms, energy);
        out.push(RhythmGridStep {
            position_ms,
            bpm: grid.current_bpm(),
            period_ms: grid.period(),
            onset_confidence: grid.onset_confidence(),
            energy_envelope: grid.energy_envelope(),
        });
    }
    out
}

// ---------------------------------------------------------------------------
// Tests
// ---------------------------------------------------------------------------

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_OSU: &str = "\u{FEFF}osu file format v14

[General]
AudioFilename: track.mp3
AudioLeadIn: 100
PreviewTime: 45000
StackLeniency: 0.7
Mode: 0

[Metadata]
Title: Test Song
Artist: Test Artist
Creator: Mapper
Version: Insane
BeatmapID: 12345
BeatmapSetID: 67890

[Difficulty]
HPDrainRate: 6
CircleSize: 4
OverallDifficulty: 8
ApproachRate: 9
SliderMultiplier: 1.4
SliderTickRate: 1

[TimingPoints]
1000,500,4,2,0,80,1,0
3000,-50,4,2,0,80,0,0

[HitObjects]
128,192,1000,5,0,0:0:0:0:
256,192,2000,2,0,B|320:120|384:192,2,140
300,200,3000,2,0,P|350:150|400:200,1,280
256,192,5000,12,0,7000,0:0:0:0:
malformed,line
";

    #[test]
    fn parse_osu_metadata_timing_and_hit_objects() {
        let map = parse_osu_beatmap(SAMPLE_OSU);
        assert_eq!(map.format_version, 14);
        assert_eq!(map.general.audio_filename, "track.mp3");
        assert_eq!(map.general.audio_lead_in_ms, 100);
        assert_eq!(map.metadata.title, "Test Song");
        assert_eq!(map.metadata.artist, "Test Artist");
        assert_eq!(map.metadata.beatmap_id, Some(12345));
        assert_eq!(map.difficulty.circle_size, 4.0);
        assert_eq!(map.difficulty.overall_difficulty, 8.0);
        assert_eq!(map.difficulty.approach_rate, 9.0);

        assert_eq!(map.timing_points.len(), 2);
        assert!((map.timing_points[0].bpm().unwrap() - 120.0).abs() < 1e-6);
        assert!((map.timing_points[1].slider_velocity_multiplier() - 2.0).abs() < 1e-6);

        assert_eq!(map.hit_objects.len(), 4);
        // Circle
        assert_eq!(map.hit_objects[0].kind, OsuHitObjectKind::Circle);
        assert!(map.hit_objects[0].new_combo);
        assert_eq!(map.hit_objects[0].time_ms, 1000);
        assert_eq!(map.hit_objects[0].end_time_ms, 1000);
        // Bezier slider at 1.4x, 120 BPM (500 ms/beat), SV 1.0x, 2 slides, length 140 => 1000 ms duration
        assert_eq!(map.hit_objects[1].kind, OsuHitObjectKind::Slider);
        assert_eq!(map.hit_objects[1].curve_type, Some(OsuCurveType::Bezier));
        assert_eq!(map.hit_objects[1].curve_points.len(), 3);
        assert_eq!(map.hit_objects[1].slides, 2);
        assert_eq!(map.hit_objects[1].end_time_ms, 3000);
        // Perfect circle slider at inherited SV 2.0x, length 280 => 1 beat => 500 ms
        assert_eq!(map.hit_objects[2].kind, OsuHitObjectKind::Slider);
        assert_eq!(
            map.hit_objects[2].curve_type,
            Some(OsuCurveType::PerfectCircle)
        );
        assert_eq!(map.hit_objects[2].end_time_ms, 3500);
        // Spinner
        assert_eq!(map.hit_objects[3].kind, OsuHitObjectKind::Spinner);
        assert_eq!(map.hit_objects[3].time_ms, 5000);
        assert_eq!(map.hit_objects[3].end_time_ms, 7000);
    }

    #[test]
    fn exact_od_hit_windows_and_ar_cs_math() {
        let w8 = hit_windows_for_od(8.0);
        assert!((w8.window_300_ms - 32.0).abs() < 1e-4);
        assert!((w8.window_100_ms - 76.0).abs() < 1e-4);
        assert!((w8.window_50_ms - 120.0).abs() < 1e-4);

        assert_eq!(judge_hit(0.0, 8.0), OsuHitJudgment::Hit300);
        assert_eq!(judge_hit(-32.0, 8.0), OsuHitJudgment::Hit300);
        assert_eq!(judge_hit(32.5, 8.0), OsuHitJudgment::Hit100);
        assert_eq!(judge_hit(-76.0, 8.0), OsuHitJudgment::Hit100);
        assert_eq!(judge_hit(100.0, 8.0), OsuHitJudgment::Hit50);
        assert_eq!(judge_hit(121.0, 8.0), OsuHitJudgment::Miss);
        assert_eq!(judge_hit(f32::NAN, 8.0), OsuHitJudgment::Miss);

        assert_eq!(preempt_ms_for_ar(5.0), 1200);
        assert_eq!(preempt_ms_for_ar(9.0), 600);
        assert_eq!(fade_in_ms_for_ar(5.0), 800);
        assert_eq!(fade_in_ms_for_ar(9.0), 400);
        assert!((circle_radius_for_cs(4.0) - 36.48).abs() < 1e-3);
        assert!((resolve_effective_bpm(70.0, 0.7, 0.0) - 140.0).abs() < 1e-3);
        assert!((resolve_effective_bpm(70.0, 0.2, 0.5) - 70.0).abs() < 1e-3);
    }

    #[test]
    fn storyboard_parse_easing_loop_and_evaluate() {
        let osb = r#"
[Variables]
$bg=sb\star.png

[Events]
Sprite,Foreground,Centre,"$bg",320,240
_F,0,1000,2000,0,1
_M,0,1000,2000,100,100,300,200
_S,0,1000,2000,1,2
_P,0,1000,2000,A
_P,0,1000,2000,H
_L,2000,2
__F,0,0,500,1,0.5
__F,0,500,1000,0.5,1
"#;
        let sb = parse_osu_storyboard("", Some(osb));
        assert_eq!(sb.sprites.len(), 1);
        assert_eq!(sb.sprites[0].file_path, "sb/star.png");

        // Before start => hidden
        assert!(evaluate_storyboard_frame(&sb, 999).is_empty());

        // Midpoint of first Fade/Move/Scale segment
        let mid = evaluate_storyboard_frame(&sb, 1500);
        assert_eq!(mid.len(), 1);
        let sp = &mid[0];
        assert!((sp.alpha - 0.5).abs() < 1e-4);
        assert!((sp.x - 200.0).abs() < 1e-4);
        assert!((sp.y - 150.0).abs() < 1e-4);
        assert!((sp.scale_x - 1.5).abs() < 1e-4);
        assert!((sp.scale_y - 1.5).abs() < 1e-4);
        assert!(sp.additive);
        assert!(sp.flip_h);
        assert!(!sp.flip_v);

        // Inside 2nd loop iteration (offset = 2000 + 1*1000 = 3000; at 3250 fade 1.0 -> 0.5 midpoint = 0.75)
        let loop2 = evaluate_storyboard_frame(&sb, 3250);
        assert_eq!(loop2.len(), 1);
        assert!((loop2[0].alpha - 0.75).abs() < 1e-4);

        // Verify all easings 0..=34 return finite values and anchor endpoints
        for id in 0..=34 {
            assert_eq!(apply_easing(id, 0.0), 0.0);
            assert_eq!(apply_easing(id, 1.0), 1.0);
            assert!(apply_easing(id, 0.5).is_finite());
        }
    }

    #[test]
    fn dazhu_course_json_and_csv_parsing() {
        let json = r#"{"elements":[
            {"timeMs":2000,"kind":"SPIKE","elevation":0.0,"widthMs":0},
            {"timeMs":1000,"kind":"PORTAL_SHIP","elevationNorm":0.5,"widthMs":150},
            {"timeMs":-50,"kind":"SAWBLADE"},
            {"timeMs":3000,"kind":"UNKNOWN"}
        ]}"#;
        let parsed_json = parse_dazhu_course(json);
        assert_eq!(parsed_json.len(), 2);
        assert_eq!(parsed_json[0].time_ms, 1000);
        assert_eq!(parsed_json[0].kind, DazhuFeatureKind::PortalShip);
        assert!((parsed_json[0].elevation_norm - 0.5).abs() < 1e-4);
        assert_eq!(parsed_json[1].time_ms, 2000);
        assert_eq!(parsed_json[1].kind, DazhuFeatureKind::Spike);

        let csv = "# comment\ntimeMs,kind,elevation,widthMs\n1500,SAWBLADE,1.5,80\n500,JUMP_PAD_YELLOW,0,40\n";
        let parsed_csv = parse_dazhu_course(csv);
        assert_eq!(parsed_csv.len(), 2);
        assert_eq!(parsed_csv[0].time_ms, 500);
        assert_eq!(parsed_csv[0].kind, DazhuFeatureKind::JumpPadYellow);
        assert_eq!(parsed_csv[1].time_ms, 1500);
        assert_eq!(parsed_csv[1].elevation_norm, 1.0); // clamped
        assert_eq!(parsed_csv[1].width_ms, 80);

        assert!(parse_dazhu_course("{not valid json").is_empty());
    }

    #[test]
    fn rhythm_grid_tracks_120_bpm_pulses() {
        let mut samples = Vec::new();
        for t in (0..=4000).step_by(20) {
            let energy = if t % 500 == 0 { 0.85 } else { 0.01 };
            samples.push((t, energy));
        }
        let steps = build_rhythm_grid(0, 120.0, &samples);
        assert_eq!(steps.len(), samples.len());
        let last = steps.last().unwrap();
        assert!(
            (last.bpm - 120.0).abs() < 8.0,
            "expected ~120 BPM, got {}",
            last.bpm
        );
        assert!(last.onset_confidence > 0.0);
        assert!(last.position_ms > 0);
    }
}
