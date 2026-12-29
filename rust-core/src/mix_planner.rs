//! Pure-Rust song-aware MixxIt! transition planner, style scorer, intro protector,
//! and continuous choreography evaluator.
//!
//! Clean-room implementation using only `std` and public music-theory constants
//! (Camelot harmonic wheel distance, half/double-time BPM equivalence, smoothstep
//! shelving cross-trades). Contains no I/O, no JNI, and no audio decoding.

use std::f32::consts::FRAC_PI_2;
use std::f32::consts::PI;

/// Camelot Wheel harmonic key notation (`1..=12`, minor = `false` / `'A'`, major = `true` / `'B'`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct CamelotKey {
    pub number: u8,
    pub is_major: bool,
}

impl CamelotKey {
    /// Constructs a validated Camelot key (`number` in `1..=12`).
    pub fn new(number: u8, is_major: bool) -> Option<Self> {
        if (1..=12).contains(&number) {
            Some(Self { number, is_major })
        } else {
            None
        }
    }

    /// Formats the key as standard Camelot notation (e.g. `"8B"` or `"5A"`).
    pub fn label(self) -> String {
        format!("{}{}", self.number, if self.is_major { 'B' } else { 'A' })
    }
}

/// Harmonic compatibility score in `0.0..=1.0` based on Camelot wheel distance.
pub fn camelot_compatibility(a: Option<CamelotKey>, b: Option<CamelotKey>) -> f32 {
    let (Some(k1), Some(k2)) = (a, b) else {
        return 0.55;
    };
    if !(1..=12).contains(&k1.number) || !(1..=12).contains(&k2.number) {
        return 0.55;
    }
    if k1.number == k2.number && k1.is_major == k2.is_major {
        return 1.0;
    }
    if k1.number == k2.number && k1.is_major != k2.is_major {
        return 0.92; // relative major/minor
    }
    let raw_dist = k1.number.abs_diff(k2.number);
    let wheel_dist = raw_dist.min(12 - raw_dist);
    match (wheel_dist, k1.is_major == k2.is_major) {
        (1, true) => 0.90,
        (2, true) => 0.65,
        (1, false) => 0.50,
        _ => 0.22,
    }
}

/// Returns `bpm_b`, `bpm_b * 2.0`, or `bpm_b * 0.5`—whichever is closest to `bpm_a`.
pub fn matching_bpm(bpm_a: f32, bpm_b: f32) -> f32 {
    if !bpm_a.is_finite() || !bpm_b.is_finite() || bpm_a <= 0.0 || bpm_b <= 0.0 {
        return bpm_b.max(0.0);
    }
    let diff_normal = (bpm_a - bpm_b).abs();
    let diff_double = (bpm_a - bpm_b * 2.0).abs();
    let diff_half = (bpm_a - bpm_b * 0.5).abs();
    if diff_double < diff_normal && diff_double <= diff_half {
        bpm_b * 2.0
    } else if diff_half < diff_normal {
        bpm_b * 0.5
    } else {
        bpm_b
    }
}

/// Normalized tempo mismatch between two tracks after accounting for half-time
/// and double-time equivalence (e.g. `72.0` vs `144.0` BPM returns `0.0`).
pub fn effective_bpm_ratio_diff(bpm_a: f32, bpm_b: f32) -> f32 {
    if !bpm_a.is_finite() || !bpm_b.is_finite() || bpm_a <= 0.0 || bpm_b <= 0.0 {
        return 1.0;
    }
    let matched = matching_bpm(bpm_a, bpm_b);
    (bpm_a - matched).abs() / bpm_a.max(1.0)
}

/// Transition style supported by the MixxIt! planner and choreography evaluator.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum MixStyle {
    SmoothBlend,
    ClubBassSwap,
    EchoDrop,
    FilterRide,
    CleanHandoff,
    TailGlide,
    HarmonicBlend,
    EnergyLift,
    VocalPocket,
    Custom,
}

impl MixStyle {
    /// Returns `true` for styles allowed to use gradual overlap when Song 2's intro is verified safe.
    pub fn is_gradual_eligible(self) -> bool {
        matches!(
            self,
            Self::SmoothBlend | Self::ClubBassSwap | Self::HarmonicBlend | Self::FilterRide
        )
    }

    /// Short human-readable phase label for the live transition badge.
    pub fn phase_label(self, progress: f32) -> &'static str {
        let p = progress.clamp(0.0, 1.0);
        match self {
            Self::CleanHandoff => "Handing over",
            Self::TailGlide => "Riding the tail",
            Self::HarmonicBlend => "Harmonic blend",
            Self::EnergyLift => {
                if p < 0.70 {
                    "Making room"
                } else {
                    "Energy lift"
                }
            }
            Self::VocalPocket => "Clearing vocals",
            Self::ClubBassSwap => {
                if p < 0.70 {
                    "Trading bass"
                } else {
                    "Handing over"
                }
            }
            Self::FilterRide => "Filter wash",
            Self::EchoDrop => {
                if p < 0.62 {
                    "Echo tail"
                } else {
                    "Dropping in"
                }
            }
            Self::SmoothBlend => "Blending",
            Self::Custom => {
                if p < 0.75 {
                    "Mixing"
                } else {
                    "Handing over"
                }
            }
        }
    }

    /// Deterministic ordering used when breaking exact score ties.
    fn tie_order(self) -> u8 {
        match self {
            Self::ClubBassSwap => 0,
            Self::EchoDrop => 1,
            Self::VocalPocket => 2,
            Self::EnergyLift => 3,
            Self::HarmonicBlend => 4,
            Self::TailGlide => 5,
            Self::SmoothBlend => 6,
            Self::FilterRide => 7,
            Self::CleanHandoff => 8,
            Self::Custom => 9,
        }
    }
}

/// Playback tempo strategy across the mix window.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum TempoMode {
    BlendBoth,
    LockSong1,
    LockSong2,
    Original,
}

/// Per-deck band mute overrides (used mainly by `MixStyle::Custom`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub struct BandMutes {
    pub lows: bool,
    pub mids: bool,
    pub highs: bool,
}

impl BandMutes {
    pub fn any_muted(self) -> bool {
        self.lows || self.mids || self.highs
    }
}

/// Complete acoustic feature profile for one track.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct TrackMixFeatures {
    pub duration_ms: u64,
    pub bpm: f32,
    pub bpm_confidence: f32,
    pub key: Option<CamelotKey>,
    pub key_confidence: f32,
    pub rms_db: f32,
    pub first_beat_offset_ms: u64,
    pub trim_start_ms: u64,
    pub trim_end_ms: u64,
    pub intro_silence_verified: bool,
    pub intro_immediate: bool,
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

impl Default for TrackMixFeatures {
    fn default() -> Self {
        Self {
            duration_ms: 180_000,
            bpm: 120.0,
            bpm_confidence: 0.0,
            key: None,
            key_confidence: 0.0,
            rms_db: -14.0,
            first_beat_offset_ms: 0,
            trim_start_ms: 0,
            trim_end_ms: 0,
            intro_silence_verified: false,
            intro_immediate: false,
            intro_attack_sharpness: 0.0,
            intro_bass_ratio: 0.0,
            outro_bass_ratio: 0.0,
            intro_vocal_density: 0.0,
            outro_vocal_density: 0.0,
            intro_rhythm_density: 0.0,
            outro_rhythm_density: 0.0,
            intro_brightness: 0.0,
            outro_brightness: 0.0,
            outro_fade_slope: 0.0,
            intro_rms_db: -100.0,
            outro_rms_db: -100.0,
            intro_sustained: false,
        }
    }
}

impl TrackMixFeatures {
    /// Returns `true` only when the intro has verified leading silence/build,
    /// gentle attack, low vocal clutter, and rhythmic or sustained ambient structure.
    pub fn allows_gradual_intro(&self) -> bool {
        self.intro_silence_verified
            && !self.intro_immediate
            && self.trim_start_ms > 0
            && self.intro_attack_sharpness < 0.48
            && self.intro_vocal_density < 0.42
            && ((self.intro_rhythm_density >= 0.35 && self.bpm_confidence >= 0.25)
                || (self.intro_sustained
                    && self.intro_rhythm_density < 0.18
                    && self.intro_brightness < 0.35))
    }

    /// Returns `true` when the intro starts immediately, is unverified with zero trim,
    /// or has a sharp/vocal opening that must never be faded away.
    pub fn needs_intro_protection(&self) -> bool {
        !self.allows_gradual_intro()
    }
}

/// Caller options for `plan_transition`.
#[derive(Debug, Clone, Copy)]
pub struct PlanOptions<'a> {
    /// Override automatic style selection when `Some`.
    pub forced_style: Option<MixStyle>,
    /// Override automatic tempo mode when `Some` (still forced to `Original` in `light_mode`).
    pub forced_tempo_mode: Option<TempoMode>,
    /// Recently auto-picked styles in chronological order (most recent last).
    /// Only the last 2 entries receive a gentle anti-repetition penalty.
    pub recent_styles: &'a [MixStyle],
    /// Enables low-CPU profile for weak DAPs (unity tempo `1.0`, no heavy echo, nimble windows).
    pub light_mode: bool,
    /// Uses verified `trim_end_ms` from Song 1 when available.
    pub skip_silence: bool,
    /// Enables bounded ±6 dB loudness matching during gradual overlaps.
    pub match_loudness: bool,
}

impl<'a> Default for PlanOptions<'a> {
    fn default() -> Self {
        Self {
            forced_style: None,
            forced_tempo_mode: None,
            recent_styles: &[],
            light_mode: false,
            skip_silence: true,
            match_loudness: true,
        }
    }
}

/// Immutable transition plan for a single Song 1 -> Song 2 pair.
#[derive(Debug, Clone, PartialEq)]
pub struct MixPlan {
    pub style: MixStyle,
    pub tempo_mode: TempoMode,
    pub mix_start_ms: u64,
    pub mix_end_ms: u64,
    pub song2_entry_offset_ms: u64,
    pub song1_bpm: f32,
    pub song2_bpm: f32,
    pub match_half_time: bool,
    pub gradual_intro: bool,
    pub protected_intro: bool,
    pub intro_entry_gain: f32,
    pub intro_ramp_ms: u64,
    pub loudness_match_gain: f32,
    pub light_mode: bool,
    pub auto_picked: bool,
    pub key_compatibility: f32,
    pub bpm_ratio_diff: f32,
    pub song1_mutes: BandMutes,
    pub song2_mutes: BandMutes,
}

impl MixPlan {
    /// Total overlap/transition window length in milliseconds.
    pub fn mix_duration_ms(&self) -> u64 {
        self.mix_end_ms.saturating_sub(self.mix_start_ms).max(250)
    }

    /// Clamped entry offset after `mix_start_ms`.
    pub fn clamped_entry_offset_ms(&self) -> u64 {
        let max_offset = self.mix_duration_ms().saturating_sub(100);
        self.song2_entry_offset_ms.min(max_offset)
    }

    /// Absolute Song 1 timestamp (ms) where Song 2 begins playback.
    pub fn entry_ms(&self) -> u64 {
        self.mix_start_ms
            .saturating_add(self.clamped_entry_offset_ms())
    }

    /// Normalized progress `0.0..=1.0` across the mix window.
    pub fn progress_at(&self, song1_pos_ms: u64) -> f32 {
        if song1_pos_ms <= self.mix_start_ms {
            return 0.0;
        }
        if song1_pos_ms >= self.mix_end_ms {
            return 1.0;
        }
        let elapsed = song1_pos_ms - self.mix_start_ms;
        (elapsed as f32 / self.mix_duration_ms() as f32).clamp(0.0, 1.0)
    }
}

/// Continuous, click-free choreography sample at a given Song 1 position.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct ChoreographySample {
    pub in_mix: bool,
    pub song2_active: bool,
    pub progress: f32,
    pub song1_gain: f32,
    pub song2_gain: f32,
    pub song1_tempo: f32,
    pub song2_tempo: f32,
    pub loudness_match_gain: f32,
    pub deck1_low_shelf_db: f32,
    pub deck2_low_shelf_db: f32,
    pub deck1_high_shelf_db: f32,
    pub deck2_high_shelf_db: f32,
    pub deck1_lp_hz: f32,
    pub deck2_lp_hz: f32,
    pub deck1_hp_hz: f32,
    pub deck2_hp_hz: f32,
    pub vocal_pocket_amount: f32,
    pub echo_wet: f32,
    pub phase_label: &'static str,
}

/// Computes a safe linear loudness match gain clamped to ±6 dB (`0.5..=2.0`).
pub fn compute_loudness_match_gain(rms1_db: f32, rms2_db: f32) -> f32 {
    if !rms1_db.is_finite() || !rms2_db.is_finite() {
        return 1.0;
    }
    let delta_db = (rms1_db - rms2_db).clamp(-6.0, 6.0);
    10.0_f32.powf(delta_db / 20.0).clamp(0.5, 2.0)
}

/// Scores every eligible automatic `MixStyle` for `(song1, song2)` and applies
/// a gentle anti-repetition penalty to the last 2 styles in `recent_styles`
/// (chronological, most recent last). Returns candidates sorted highest score first.
pub fn score_styles(
    song1: &TrackMixFeatures,
    song2: &TrackMixFeatures,
    recent_styles: &[MixStyle],
    light_mode: bool,
) -> Vec<(MixStyle, f32)> {
    let gap = effective_bpm_ratio_diff(song1.bpm, song2.bpm);
    let bpm_confident = song1.bpm_confidence.min(song2.bpm_confidence) >= 0.25;
    let close_bpm = bpm_confident && gap <= 0.09;
    let large_bpm_gap = bpm_confident && gap > 0.17;
    let key_compat = if song1.key_confidence.min(song2.key_confidence) >= 0.15 {
        camelot_compatibility(song1.key, song2.key)
    } else {
        0.55
    };
    let gradual = song2.allows_gradual_intro();

    let mut raw: Vec<(MixStyle, f32)> = Vec::with_capacity(9);
    raw.push((MixStyle::CleanHandoff, if gradual { 35.0 } else { 74.0 }));

    if song1.outro_fade_slope > 0.48 {
        raw.push((
            MixStyle::TailGlide,
            89.0 + song1.outro_fade_slope.clamp(0.0, 1.0) * 12.0,
        ));
    }

    if song2.intro_rms_db > -40.0
        && song1.outro_rms_db > -55.0
        && (song2.intro_rms_db - song1.outro_rms_db >= 5.0 || song2.intro_attack_sharpness >= 0.68)
    {
        raw.push((
            MixStyle::EnergyLift,
            91.0 + song2.intro_attack_sharpness.clamp(0.0, 1.0) * 4.0,
        ));
    }

    if !light_mode
        && (key_compat < 0.35 || large_bpm_gap)
        && (song1.outro_rhythm_density > 0.50 || song1.outro_rms_db > -12.0)
    {
        raw.push((MixStyle::EchoDrop, 101.0));
    }

    if (close_bpm || key_compat > 0.80)
        && song1.outro_vocal_density.min(song2.intro_vocal_density) > 0.48
    {
        raw.push((MixStyle::VocalPocket, 99.0));
    }

    if gradual {
        raw.push((MixStyle::SmoothBlend, if close_bpm { 78.0 } else { 66.0 }));
        let brightness_delta = (song1.outro_brightness - song2.intro_brightness)
            .abs()
            .clamp(0.0, 1.0);
        raw.push((MixStyle::FilterRide, 66.0 + 14.0 * brightness_delta));

        if close_bpm && key_compat >= 0.85 && song1.outro_vocal_density < 0.50 {
            raw.push((MixStyle::HarmonicBlend, 92.0 + (key_compat - 0.85) * 20.0));
        }

        if close_bpm
            && song1.outro_rhythm_density.min(song2.intro_rhythm_density) >= 0.40
            && song1.outro_bass_ratio.min(song2.intro_bass_ratio) >= 0.35
        {
            raw.push((MixStyle::ClubBassSwap, 103.0));
        }
    }

    let last = recent_styles.last().copied();
    let previous = if recent_styles.len() >= 2 {
        Some(recent_styles[recent_styles.len() - 2])
    } else {
        None
    };

    for (style, score) in &mut raw {
        let penalty = if Some(*style) == last {
            7.0
        } else if Some(*style) == previous {
            3.0
        } else {
            0.0
        };
        *score -= penalty;
    }

    raw.sort_by(|(s1, a), (s2, b)| {
        b.total_cmp(a)
            .then_with(|| s1.tie_order().cmp(&s2.tie_order()))
    });
    raw
}

/// Builds a deterministic, intro-safe `MixPlan` for transitioning from `song1` to `song2`.
pub fn plan_transition(
    song1: &TrackMixFeatures,
    song2: &TrackMixFeatures,
    options: &PlanOptions<'_>,
) -> MixPlan {
    let song1_bpm = if song1.bpm.is_finite() && song1.bpm > 0.0 {
        song1.bpm.clamp(40.0, 240.0)
    } else {
        120.0
    };
    let song2_bpm = if song2.bpm.is_finite() && song2.bpm > 0.0 {
        song2.bpm.clamp(40.0, 240.0)
    } else {
        120.0
    };
    let bpm_ratio_diff = effective_bpm_ratio_diff(song1_bpm, song2_bpm);
    let bpm_confident = song1.bpm_confidence.min(song2.bpm_confidence) >= 0.25;
    let close_bpm = bpm_confident && bpm_ratio_diff <= 0.09;
    let key_compatibility = if song1.key_confidence.min(song2.key_confidence) >= 0.15 {
        camelot_compatibility(song1.key, song2.key)
    } else {
        0.55
    };

    let auto_picked = options.forced_style.is_none();
    let style = options.forced_style.unwrap_or_else(|| {
        score_styles(song1, song2, options.recent_styles, options.light_mode)
            .first()
            .map(|(s, _)| *s)
            .unwrap_or(MixStyle::CleanHandoff)
    });

    let duration_ms = song1.duration_ms.max(1_000);
    let mix_end_ms =
        if options.skip_silence && song1.trim_end_ms >= 5_000 && song1.trim_end_ms <= duration_ms {
            song1.trim_end_ms
        } else {
            duration_ms
        };

    let mut window_ms = match style {
        MixStyle::CleanHandoff => 300,
        MixStyle::EnergyLift => 1_800,
        MixStyle::VocalPocket | MixStyle::EchoDrop => 4_200,
        MixStyle::TailGlide => 5_500,
        MixStyle::HarmonicBlend => 12_000,
        MixStyle::SmoothBlend
        | MixStyle::ClubBassSwap
        | MixStyle::FilterRide
        | MixStyle::Custom => 8_500,
    };
    if options.light_mode {
        window_ms = window_ms.min(match style {
            MixStyle::EchoDrop => 3_600,
            _ => 4_500,
        });
    }
    let mix_duration = window_ms.min(mix_end_ms / 4).max(250).min(mix_end_ms);
    let mix_start_ms = mix_end_ms.saturating_sub(mix_duration);

    let gradual_intro = style.is_gradual_eligible() && song2.allows_gradual_intro();
    let protected_intro = style != MixStyle::Custom && !gradual_intro;
    let match_half_time = gradual_intro && close_bpm;

    let song2_entry_offset_ms = if style == MixStyle::EchoDrop {
        // Always hold Song 2 until ~62% so it drops at full impact on frame 0.
        (mix_duration * 62) / 100
    } else if protected_intro {
        match style {
            MixStyle::CleanHandoff => mix_duration / 2,
            MixStyle::VocalPocket => (mix_duration * 70) / 100,
            MixStyle::EnergyLift => mix_duration.saturating_sub(mix_duration.min(450)),
            MixStyle::TailGlide => mix_duration.saturating_sub(mix_duration.min(550)),
            _ => mix_duration.saturating_sub(550.min(mix_duration / 3)),
        }
    } else {
        0
    }
    .min(mix_duration.saturating_sub(100));

    let tempo_mode = if options.light_mode {
        TempoMode::Original
    } else if let Some(forced) = options.forced_tempo_mode {
        forced
    } else if gradual_intro && close_bpm {
        TempoMode::LockSong1
    } else {
        TempoMode::Original
    };

    let (intro_entry_gain, intro_ramp_ms) = if protected_intro {
        match style {
            MixStyle::EchoDrop | MixStyle::EnergyLift => (1.0, 0),
            _ => (0.90, 65),
        }
    } else {
        (0.0, 0)
    };

    let loudness_match_gain = if options.match_loudness && !protected_intro {
        compute_loudness_match_gain(song1.rms_db, song2.rms_db)
    } else {
        1.0
    };

    MixPlan {
        style,
        tempo_mode,
        mix_start_ms,
        mix_end_ms,
        song2_entry_offset_ms,
        song1_bpm,
        song2_bpm,
        match_half_time,
        gradual_intro,
        protected_intro,
        intro_entry_gain,
        intro_ramp_ms,
        loudness_match_gain,
        light_mode: options.light_mode,
        auto_picked,
        key_compatibility,
        bpm_ratio_diff,
        song1_mutes: BandMutes::default(),
        song2_mutes: BandMutes::default(),
    }
}

/// Smoothstep curve `0.0..=1.0` for complementary bass cross-trades with zero cliffs.
fn bass_trade(progress: f32) -> f32 {
    let t = ((progress - 0.28) / 0.44).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

fn sample_curve(points: &[f32], t: f32) -> f32 {
    if points.is_empty() {
        return 0.0;
    }
    if points.len() == 1 {
        return points[0].clamp(0.0, 1.0);
    }
    let scaled = t.clamp(0.0, 1.0) * (points.len() - 1) as f32;
    let lo = (scaled.floor() as usize).min(points.len() - 1);
    let hi = (lo + 1).min(points.len() - 1);
    let frac = scaled - lo as f32;
    let v0 = points[lo].clamp(0.0, 1.0);
    let v1 = points[hi].clamp(0.0, 1.0);
    v0 + (v1 - v0) * frac
}

fn compute_tempos(plan: &MixPlan, progress: f32) -> (f32, f32) {
    if plan.light_mode || plan.tempo_mode == TempoMode::Original {
        return (1.0, 1.0);
    }
    let b1 = plan.song1_bpm.clamp(40.0, 240.0);
    let matched_b2 = if plan.match_half_time {
        matching_bpm(b1, plan.song2_bpm)
    } else {
        plan.song2_bpm
    }
    .clamp(40.0, 240.0);
    let smooth_t = 0.5 - 0.5 * (progress.clamp(0.0, 1.0) * PI).cos();
    match plan.tempo_mode {
        TempoMode::Original => (1.0, 1.0),
        TempoMode::LockSong1 => (1.0, (b1 / matched_b2).clamp(0.75, 1.35)),
        TempoMode::LockSong2 => {
            let target = b1 + (matched_b2 - b1) * smooth_t;
            ((target / b1).clamp(0.75, 1.35), 1.0)
        }
        TempoMode::BlendBoth => {
            let target = b1 + (matched_b2 - b1) * smooth_t;
            (
                (target / b1).clamp(0.75, 1.35),
                (target / matched_b2).clamp(0.75, 1.35),
            )
        }
    }
}

fn outgoing_gain(plan: &MixPlan, song1_pos_ms: u64, p: f32) -> f32 {
    if song1_pos_ms <= plan.mix_start_ms {
        return 1.0;
    }
    if song1_pos_ms >= plan.mix_end_ms {
        return 0.0;
    }
    if plan.protected_intro {
        let entry = plan.clamped_entry_offset_ms().max(1);
        let entry_ms = plan.entry_ms();
        let release = entry.min(match plan.style {
            MixStyle::TailGlide => 1_800,
            MixStyle::EnergyLift => 280,
            MixStyle::EchoDrop => 450,
            _ => 650,
        });
        let rel_pos = (song1_pos_ms as f32 - entry_ms as f32 + release as f32) / release as f32;
        let t = rel_pos.clamp(0.0, 1.0);
        let smooth = t * t * (3.0 - 2.0 * t);
        let remaining_after_entry = plan.mix_duration_ms().saturating_sub(entry).max(1);
        let tail = (plan.mix_end_ms.saturating_sub(song1_pos_ms) as f32
            / remaining_after_entry as f32)
            .clamp(0.0, 1.0);
        return ((1.0 - 0.83 * smooth) * tail).clamp(0.0, 1.0);
    }

    match plan.style {
        MixStyle::SmoothBlend | MixStyle::HarmonicBlend => (p * FRAC_PI_2).cos().clamp(0.0, 1.0),
        MixStyle::ClubBassSwap => sample_curve(&[1.0, 0.96, 0.85, 0.42, 0.0], p),
        MixStyle::FilterRide => sample_curve(&[1.0, 0.80, 0.52, 0.24, 0.0], p),
        _ => (1.0 - p).clamp(0.0, 1.0),
    }
}

fn incoming_gain(plan: &MixPlan, song1_pos_ms: u64) -> f32 {
    let entry_ms = plan.entry_ms();
    if song1_pos_ms < entry_ms {
        return 0.0;
    }
    let elapsed = song1_pos_ms - entry_ms;
    if plan.protected_intro {
        if plan.intro_ramp_ms == 0 {
            return plan.intro_entry_gain.clamp(0.90, 1.0);
        }
        let ramp = (elapsed as f32 / plan.intro_ramp_ms as f32).clamp(0.0, 1.0);
        return plan.intro_entry_gain + (1.0 - plan.intro_entry_gain) * ramp;
    }
    let span = plan
        .mix_duration_ms()
        .saturating_sub(plan.clamped_entry_offset_ms())
        .max(1);
    let t = (elapsed as f32 / span as f32).clamp(0.0, 1.0);
    match plan.style {
        MixStyle::SmoothBlend | MixStyle::HarmonicBlend => (t * FRAC_PI_2).sin().clamp(0.0, 1.0),
        MixStyle::ClubBassSwap => sample_curve(&[0.0, 0.55, 0.88, 0.98, 1.0], t),
        MixStyle::FilterRide => sample_curve(&[0.0, 0.24, 0.55, 0.86, 1.0], t),
        _ => t,
    }
}

/// Evaluates continuous, click-free gains, tempos, and DSP parameters for `plan` at `song1_pos_ms`.
pub fn evaluate_choreography(plan: &MixPlan, song1_pos_ms: u64) -> ChoreographySample {
    let in_mix = song1_pos_ms >= plan.mix_start_ms;
    let song2_active = song1_pos_ms >= plan.entry_ms();
    let progress = plan.progress_at(song1_pos_ms);
    let phase_label = plan.style.phase_label(progress);

    if !in_mix {
        return ChoreographySample {
            in_mix: false,
            song2_active: false,
            progress: 0.0,
            song1_gain: 1.0,
            song2_gain: 0.0,
            song1_tempo: 1.0,
            song2_tempo: 1.0,
            loudness_match_gain: 1.0,
            deck1_low_shelf_db: 0.0,
            deck2_low_shelf_db: 0.0,
            deck1_high_shelf_db: 0.0,
            deck2_high_shelf_db: 0.0,
            deck1_lp_hz: 20_000.0,
            deck2_lp_hz: 20_000.0,
            deck1_hp_hz: 0.0,
            deck2_hp_hz: 0.0,
            vocal_pocket_amount: 0.0,
            echo_wet: 0.0,
            phase_label,
        };
    }

    let (song1_tempo, song2_tempo) = compute_tempos(plan, progress);
    let song1_gain = outgoing_gain(plan, song1_pos_ms, progress);
    let song2_gain = incoming_gain(plan, song1_pos_ms);
    let curve = 4.0 * progress * (1.0 - progress);
    let trade = bass_trade(progress);

    let deck1_low_shelf_db = match plan.style {
        MixStyle::ClubBassSwap => -12.0 * trade,
        MixStyle::HarmonicBlend => -3.0 * progress,
        _ => 0.0,
    };
    let deck2_low_shelf_db = if plan.gradual_intro && plan.style == MixStyle::ClubBassSwap {
        -12.0 * (1.0 - trade)
    } else {
        0.0
    };

    let deck1_high_shelf_db = match plan.style {
        MixStyle::EnergyLift => -4.0 * progress,
        MixStyle::HarmonicBlend => -2.0 * curve,
        MixStyle::EchoDrop if plan.light_mode => 2.0 * curve,
        _ => 0.0,
    };
    let deck2_high_shelf_db = if plan.gradual_intro && plan.style == MixStyle::HarmonicBlend {
        1.5 * (1.0 - progress)
    } else {
        0.0
    };

    let deck1_lp_hz = if plan.style == MixStyle::FilterRide {
        18_000.0 - 15_500.0 * progress
    } else {
        20_000.0
    };
    let deck2_lp_hz = if plan.gradual_intro && plan.style == MixStyle::FilterRide {
        9_500.0 + 10_500.0 * progress
    } else {
        20_000.0
    };

    let deck1_hp_hz = match plan.style {
        MixStyle::FilterRide => 700.0 * progress * progress,
        MixStyle::EchoDrop if plan.light_mode => 1_400.0 * progress * progress,
        _ => 0.0,
    };
    let deck2_hp_hz = 0.0;

    let vocal_pocket_amount = match plan.style {
        MixStyle::VocalPocket => 0.68 * curve,
        MixStyle::HarmonicBlend | MixStyle::SmoothBlend | MixStyle::ClubBassSwap => 0.26 * curve,
        _ => 0.0,
    };

    let echo_wet = if plan.style == MixStyle::EchoDrop && !plan.light_mode {
        0.58 * curve
    } else {
        0.0
    };

    ChoreographySample {
        in_mix: true,
        song2_active,
        progress,
        song1_gain,
        song2_gain,
        song1_tempo,
        song2_tempo,
        loudness_match_gain: plan.loudness_match_gain,
        deck1_low_shelf_db,
        deck2_low_shelf_db,
        deck1_high_shelf_db,
        deck2_high_shelf_db,
        deck1_lp_hz,
        deck2_lp_hz,
        deck1_hp_hz,
        deck2_hp_hz,
        vocal_pocket_amount,
        echo_wet,
        phase_label,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn gradual_track(bpm: f32, key: CamelotKey) -> TrackMixFeatures {
        TrackMixFeatures {
            duration_ms: 180_000,
            bpm,
            bpm_confidence: 0.85,
            key: Some(key),
            key_confidence: 0.80,
            rms_db: -12.0,
            first_beat_offset_ms: 120,
            trim_start_ms: 600,
            trim_end_ms: 178_000,
            intro_silence_verified: true,
            intro_immediate: false,
            intro_attack_sharpness: 0.20,
            intro_bass_ratio: 0.15,
            outro_bass_ratio: 0.15,
            intro_vocal_density: 0.15,
            outro_vocal_density: 0.15,
            intro_rhythm_density: 0.45,
            outro_rhythm_density: 0.45,
            intro_brightness: 0.30,
            outro_brightness: 0.30,
            outro_fade_slope: 0.10,
            intro_rms_db: -20.0,
            outro_rms_db: -16.0,
            intro_sustained: false,
        }
    }

    fn immediate_track(bpm: f32, key: CamelotKey) -> TrackMixFeatures {
        TrackMixFeatures {
            trim_start_ms: 0,
            intro_silence_verified: false,
            intro_immediate: true,
            intro_attack_sharpness: 0.60,
            intro_rms_db: -14.0,
            ..gradual_track(bpm, key)
        }
    }

    #[test]
    fn camelot_and_half_double_bpm_helpers() {
        let k8b = CamelotKey::new(8, true).unwrap();
        let k8a = CamelotKey::new(8, false).unwrap();
        let k9b = CamelotKey::new(9, true).unwrap();
        let k2b = CamelotKey::new(2, true).unwrap();

        assert_eq!(k8b.label(), "8B");
        assert_eq!(k8a.label(), "8A");
        assert_eq!(CamelotKey::new(0, true), None);
        assert_eq!(CamelotKey::new(13, false), None);

        assert!((camelot_compatibility(Some(k8b), Some(k8b)) - 1.0).abs() < 1e-5);
        assert!((camelot_compatibility(Some(k8b), Some(k8a)) - 0.92).abs() < 1e-5);
        assert!((camelot_compatibility(Some(k8b), Some(k9b)) - 0.90).abs() < 1e-5);
        assert!((camelot_compatibility(Some(k8b), Some(k2b)) - 0.22).abs() < 1e-5);
        assert!((camelot_compatibility(None, Some(k8b)) - 0.55).abs() < 1e-5);

        assert!(effective_bpm_ratio_diff(72.0, 144.0) < 1e-5);
        assert!(effective_bpm_ratio_diff(144.0, 72.0) < 1e-5);
        assert!((effective_bpm_ratio_diff(120.0, 126.0) - 0.05).abs() < 1e-4);
    }

    #[test]
    fn immediate_zero_silence_intro_is_strictly_protected() {
        let a = gradual_track(124.0, CamelotKey::new(8, true).unwrap());
        let b = immediate_track(124.0, CamelotKey::new(8, true).unwrap());

        assert!(b.needs_intro_protection());
        let plan = plan_transition(&a, &b, &PlanOptions::default());
        assert!(plan.protected_intro);
        assert!(!plan.gradual_intro);
        assert!(plan.song2_entry_offset_ms > 0);
        assert_eq!(plan.loudness_match_gain, 1.0);

        // Before entry, Song 2 must stay completely silent.
        let before = evaluate_choreography(&plan, plan.entry_ms() - 1);
        assert!(!before.song2_active);
        assert_eq!(before.song2_gain, 0.0);

        // Frame 0 of Song 2 must be crisp near-full clarity (>= 0.90).
        let frame0 = evaluate_choreography(&plan, plan.entry_ms());
        assert!(frame0.song2_active);
        assert!(frame0.song2_gain >= 0.90, "frame0={}", frame0.song2_gain);

        // Reaches full 1.0 within 65 ms.
        let after = evaluate_choreography(&plan, plan.entry_ms() + 65);
        assert!((after.song2_gain - 1.0).abs() < 1e-5);
    }

    #[test]
    fn echo_drop_delays_entry_and_hits_full_punch_on_frame_zero() {
        let mut a = gradual_track(128.0, CamelotKey::new(8, true).unwrap());
        a.outro_rhythm_density = 0.70;
        let mut b = gradual_track(128.0, CamelotKey::new(2, true).unwrap());
        b.intro_silence_verified = false;
        b.intro_immediate = true;
        b.trim_start_ms = 0;

        let plan = plan_transition(&a, &b, &PlanOptions::default());
        assert_eq!(plan.style, MixStyle::EchoDrop);

        let ratio = plan.song2_entry_offset_ms as f32 / plan.mix_duration_ms() as f32;
        assert!(
            (0.58..=0.68).contains(&ratio),
            "echo drop entry ratio={ratio}"
        );

        let mid = evaluate_choreography(&plan, plan.mix_start_ms + plan.mix_duration_ms() / 2);
        assert!(mid.echo_wet > 0.25);
        assert!(!mid.song2_active);

        let drop = evaluate_choreography(&plan, plan.entry_ms());
        assert!(drop.song2_active);
        assert_eq!(drop.song2_gain, 1.0);
    }

    #[test]
    fn club_bass_swap_trades_smoothly_and_restores_song2_lows() {
        let mut a = gradual_track(124.0, CamelotKey::new(8, false).unwrap());
        a.outro_bass_ratio = 0.55;
        a.outro_rhythm_density = 0.65;
        let mut b = gradual_track(125.0, CamelotKey::new(8, false).unwrap());
        b.intro_bass_ratio = 0.55;
        b.intro_rhythm_density = 0.65;

        let plan = plan_transition(&a, &b, &PlanOptions::default());
        assert_eq!(plan.style, MixStyle::ClubBassSwap);
        assert!(plan.gradual_intro);

        let mut prev_d1 = 0.0_f32;
        let mut prev_d2 = -12.0_f32;
        for step in 0..=20 {
            let pos = plan.mix_start_ms + (plan.mix_duration_ms() * step) / 20;
            let s = evaluate_choreography(&plan, pos);
            // Smooth monotonic trade with no binary cliff.
            assert!(s.deck1_low_shelf_db <= prev_d1 + 1e-4);
            assert!(s.deck2_low_shelf_db >= prev_d2 - 1e-4);
            assert!(
                (s.deck1_low_shelf_db + s.deck2_low_shelf_db + 12.0).abs() < 1e-3,
                "sum={}",
                s.deck1_low_shelf_db + s.deck2_low_shelf_db
            );
            prev_d1 = s.deck1_low_shelf_db;
            prev_d2 = s.deck2_low_shelf_db;
        }

        // At midpoint lows are balanced (-6 dB / -6 dB).
        let mid = evaluate_choreography(&plan, plan.mix_start_ms + plan.mix_duration_ms() / 2);
        assert!((mid.deck1_low_shelf_db + 6.0).abs() < 0.25);
        assert!((mid.deck2_low_shelf_db + 6.0).abs() < 0.25);

        // Past the trade window, Song 2 lows return 100% cleanly to 0 dB.
        let end = evaluate_choreography(&plan, plan.mix_end_ms);
        assert_eq!(end.deck2_low_shelf_db, 0.0);
        assert!((end.deck1_low_shelf_db + 12.0).abs() < 1e-4);
    }

    #[test]
    fn all_auto_styles_trigger_cleanly_for_matching_song_pairs() {
        let k8b = CamelotKey::new(8, true).unwrap();
        let k2b = CamelotKey::new(2, true).unwrap();

        // 1. CleanHandoff (unverified/immediate neutral pair)
        let p = plan_transition(
            &immediate_track(120.0, k8b),
            &immediate_track(122.0, k8b),
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::CleanHandoff);

        // 2. SmoothBlend (gradual pair with close BPM, neutral key, low bass/vocal)
        let p = plan_transition(
            &TrackMixFeatures {
                key_confidence: 0.0,
                ..gradual_track(120.0, k8b)
            },
            &TrackMixFeatures {
                key_confidence: 0.0,
                ..gradual_track(122.0, k8b)
            },
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::SmoothBlend);

        // 3. ClubBassSwap (close BPM, strong bass & rhythm on both)
        let p = plan_transition(
            &TrackMixFeatures {
                outro_bass_ratio: 0.55,
                outro_rhythm_density: 0.65,
                ..gradual_track(124.0, k8b)
            },
            &TrackMixFeatures {
                intro_bass_ratio: 0.55,
                intro_rhythm_density: 0.65,
                ..gradual_track(124.0, k8b)
            },
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::ClubBassSwap);

        // 4. EchoDrop (key clash + rhythmic outro)
        let p = plan_transition(
            &TrackMixFeatures {
                outro_rhythm_density: 0.70,
                ..gradual_track(126.0, k8b)
            },
            &gradual_track(126.0, k2b),
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::EchoDrop);

        // 5. FilterRide (gradual pair with strong brightness contrast, unconfident BPM)
        let p = plan_transition(
            &TrackMixFeatures {
                outro_brightness: 0.95,
                bpm_confidence: 0.1,
                key_confidence: 0.0,
                ..gradual_track(120.0, k8b)
            },
            &TrackMixFeatures {
                intro_brightness: 0.05,
                intro_sustained: true,
                intro_rhythm_density: 0.10,
                key_confidence: 0.0,
                ..gradual_track(120.0, k8b)
            },
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::FilterRide);

        // 6. TailGlide (strong outro fade slope)
        let p = plan_transition(
            &TrackMixFeatures {
                outro_fade_slope: 0.85,
                ..gradual_track(120.0, k8b)
            },
            &immediate_track(120.0, k8b),
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::TailGlide);

        // 7. HarmonicBlend (close BPM, compatible key, low vocal)
        let p = plan_transition(
            &gradual_track(120.0, k8b),
            &gradual_track(122.0, k8b),
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::HarmonicBlend);

        // 8. EnergyLift (loud punchy intro after quiet outro)
        let p = plan_transition(
            &TrackMixFeatures {
                outro_rms_db: -26.0,
                ..gradual_track(120.0, k8b)
            },
            &TrackMixFeatures {
                intro_rms_db: -10.0,
                intro_attack_sharpness: 0.78,
                ..immediate_track(120.0, k8b)
            },
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::EnergyLift);

        // 9. VocalPocket (high vocal density on both sides + close BPM)
        let p = plan_transition(
            &TrackMixFeatures {
                outro_vocal_density: 0.72,
                ..gradual_track(122.0, k8b)
            },
            &TrackMixFeatures {
                intro_vocal_density: 0.72,
                ..immediate_track(122.0, k8b)
            },
            &PlanOptions::default(),
        );
        assert_eq!(p.style, MixStyle::VocalPocket);
    }

    #[test]
    fn anti_repetition_rotates_close_styles_without_breaking_intro_safety() {
        let k8b = CamelotKey::new(8, true).unwrap();
        let a = TrackMixFeatures {
            outro_fade_slope: 0.70,
            outro_rms_db: -24.0,
            ..gradual_track(120.0, k8b)
        };
        let b = TrackMixFeatures {
            intro_rms_db: -12.0,
            intro_attack_sharpness: 0.70,
            ..immediate_track(120.0, k8b)
        };

        let first = plan_transition(&a, &b, &PlanOptions::default());
        let second = plan_transition(
            &a,
            &b,
            &PlanOptions {
                recent_styles: &[first.style],
                ..PlanOptions::default()
            },
        );
        assert_ne!(first.style, second.style);
        // Intro safety must remain strictly enforced after rotation.
        assert!(second.protected_intro);
        assert!(!second.gradual_intro);
    }

    #[test]
    fn light_mode_forces_unity_tempo_skips_echo_and_caps_duration() {
        let k8b = CamelotKey::new(8, true).unwrap();
        let k2b = CamelotKey::new(2, true).unwrap();
        let a = TrackMixFeatures {
            outro_rhythm_density: 0.75,
            ..gradual_track(120.0, k8b)
        };
        let b = gradual_track(126.0, k2b);

        let auto_plan = plan_transition(
            &a,
            &b,
            &PlanOptions {
                light_mode: true,
                ..PlanOptions::default()
            },
        );
        assert_ne!(auto_plan.style, MixStyle::EchoDrop);
        assert_eq!(auto_plan.tempo_mode, TempoMode::Original);
        assert!(auto_plan.mix_duration_ms() <= 4_500);

        let forced_echo = plan_transition(
            &a,
            &b,
            &PlanOptions {
                forced_style: Some(MixStyle::EchoDrop),
                forced_tempo_mode: Some(TempoMode::BlendBoth),
                light_mode: true,
                ..PlanOptions::default()
            },
        );
        assert_eq!(forced_echo.tempo_mode, TempoMode::Original);
        assert!(forced_echo.mix_duration_ms() <= 3_600);
        let sample = evaluate_choreography(
            &forced_echo,
            forced_echo.mix_start_ms + forced_echo.mix_duration_ms() / 2,
        );
        assert_eq!(sample.song1_tempo, 1.0);
        assert_eq!(sample.song2_tempo, 1.0);
        assert_eq!(sample.echo_wet, 0.0);
    }
}
