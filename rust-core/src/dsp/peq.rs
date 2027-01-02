//! Parametric EQ: text import/export (AutoEq / Equalizer APO style),
//! the real-time processor, and helper maths for the UI.
//!
//! Supported text, one item per line:
//!   Preamp: -6.2 dB
//!   Filter 1: ON PK Fc 31 Hz Gain 6.1 dB Q 1.41
//! Filter types: PK/PEQ, LS/LSC/LSQ, HS/HSC/HSQ, LP/LPQ, HP/HPQ, BP, NO.
//! Lines starting with '#' and unknown non-"Filter" lines are ignored.

use crate::api::{FilterKind, PeqBand, PeqPreset, PlayerError};
use crate::dsp::biquad::{Biquad, BiquadState};

pub const MAX_BANDS: usize = 64;
pub const MIN_TRIM_DB: f32 = -6.0;
pub const MAX_TRIM_DB: f32 = 6.0;
const MAX_ABS_GAIN_DB: f32 = 40.0;
const DEFAULT_Q: f32 = std::f32::consts::FRAC_1_SQRT_2;

/// Clamps a per-channel fine trim to `[-6.0, +6.0]` dB (non-finite maps to `0.0`).
#[inline]
pub fn trim_db_sanitized(db: f32) -> f32 {
    if db.is_finite() {
        db.clamp(MIN_TRIM_DB, MAX_TRIM_DB)
    } else {
        0.0
    }
}

/// Independent dual-channel (L/R) PEQ configuration with per-channel fine trims (`-6..+6 dB`).
#[derive(Debug, Clone, PartialEq)]
pub struct DualChannelPeqConfig {
    pub enabled: bool,
    pub left: PeqPreset,
    pub right: PeqPreset,
    pub left_trim_db: f32,
    pub right_trim_db: f32,
}

impl Default for DualChannelPeqConfig {
    fn default() -> Self {
        let empty = PeqPreset {
            name: "Flat".to_string(),
            preamp_db: 0.0,
            bands: Vec::new(),
        };
        Self {
            enabled: false,
            left: empty.clone(),
            right: empty,
            left_trim_db: 0.0,
            right_trim_db: 0.0,
        }
    }
}

impl DualChannelPeqConfig {
    pub fn from_mono(preset: PeqPreset) -> Self {
        Self {
            enabled: true,
            left: preset.clone(),
            right: preset,
            left_trim_db: 0.0,
            right_trim_db: 0.0,
        }
    }

    pub fn from_dual(
        left: PeqPreset,
        right: PeqPreset,
        left_trim_db: f32,
        right_trim_db: f32,
    ) -> Self {
        Self {
            enabled: true,
            left,
            right,
            left_trim_db: trim_db_sanitized(left_trim_db),
            right_trim_db: trim_db_sanitized(right_trim_db),
        }
    }

    /// True if enabling this config would change either Left or Right samples.
    pub fn changes_audio(&self) -> bool {
        if !self.enabled {
            return false;
        }
        changes_audio(&self.left)
            || changes_audio(&self.right)
            || trim_db_sanitized(self.left_trim_db) != 0.0
            || trim_db_sanitized(self.right_trim_db) != 0.0
    }
}

fn err(msg: impl Into<String>) -> PlayerError {
    PlayerError::InvalidPreset { msg: msg.into() }
}

/// Take the number right after `key` (case-insensitive) in a token list.
fn number_after(tokens: &[&str], key: &str) -> Result<Option<f32>, PlayerError> {
    match tokens.iter().position(|t| t.eq_ignore_ascii_case(key)) {
        None => Ok(None),
        Some(i) => {
            let raw = tokens
                .get(i + 1)
                .ok_or_else(|| err(format!("missing value after {key}")))?;
            raw.replace(',', ".")
                .parse::<f32>()
                .map(Some)
                .map_err(|_| err(format!("bad number after {key}: {raw}")))
        }
    }
}

fn kind_from_code(code: &str) -> Option<FilterKind> {
    Some(match code.to_ascii_uppercase().as_str() {
        "PK" | "PEQ" => FilterKind::Peaking,
        "LS" | "LSC" | "LSQ" => FilterKind::LowShelf,
        "HS" | "HSC" | "HSQ" => FilterKind::HighShelf,
        "LP" | "LPQ" => FilterKind::LowPass,
        "HP" | "HPQ" => FilterKind::HighPass,
        "BP" => FilterKind::BandPass,
        "NO" => FilterKind::Notch,
        _ => return None,
    })
}

fn code_from_kind(kind: FilterKind) -> &'static str {
    match kind {
        FilterKind::Peaking => "PK",
        FilterKind::LowShelf => "LSC",
        FilterKind::HighShelf => "HSC",
        FilterKind::LowPass => "LPQ",
        FilterKind::HighPass => "HPQ",
        FilterKind::BandPass => "BP",
        FilterKind::Notch => "NO",
    }
}

/// Parse AutoEq / Equalizer APO style text into a preset.
pub fn parse_text(name: &str, text: &str) -> Result<PeqPreset, PlayerError> {
    let mut preamp_db = 0.0f32;
    let mut bands: Vec<PeqBand> = Vec::new();

    for (idx, raw) in text.lines().enumerate() {
        let line = raw.trim().trim_start_matches('\u{feff}');
        let lineno = idx + 1;
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let lower = line.to_ascii_lowercase();

        if lower.starts_with("preamp") {
            let tokens: Vec<&str> = line.split_whitespace().collect();
            // "Preamp: -6.2 dB" -> tokens ["Preamp:", "-6.2", "dB"]
            let value = tokens
                .get(1)
                .ok_or_else(|| err(format!("line {lineno}: missing preamp value")))?;
            preamp_db = value
                .replace(',', ".")
                .parse::<f32>()
                .map_err(|_| err(format!("line {lineno}: bad preamp value {value}")))?;
            if !preamp_db.is_finite() || preamp_db.abs() > MAX_ABS_GAIN_DB {
                return Err(err(format!("line {lineno}: preamp out of range")));
            }
            continue;
        }

        if lower.starts_with("filter") {
            // "Filter 1: ON PK Fc 31 Hz Gain 6.1 dB Q 1.41"
            let after_colon = line.split_once(':').map(|x| x.1).unwrap_or("");
            let tokens: Vec<&str> = after_colon.split_whitespace().collect();
            if tokens.len() < 2 {
                return Err(err(format!("line {lineno}: incomplete filter line")));
            }
            let enabled = match tokens[0].to_ascii_uppercase().as_str() {
                "ON" => true,
                "OFF" => false,
                other => return Err(err(format!("line {lineno}: expected ON/OFF, got {other}"))),
            };
            let kind = kind_from_code(tokens[1]).ok_or_else(|| {
                err(format!(
                    "line {lineno}: unsupported filter type {}",
                    tokens[1]
                ))
            })?;
            let freq_hz = number_after(&tokens, "Fc")?
                .ok_or_else(|| err(format!("line {lineno}: missing Fc")))?;
            let gain_db = number_after(&tokens, "Gain")?.unwrap_or(0.0);
            let q = number_after(&tokens, "Q")?.unwrap_or(DEFAULT_Q);

            if !(10.0..=40_000.0).contains(&freq_hz) {
                return Err(err(format!("line {lineno}: frequency out of range")));
            }
            if !gain_db.is_finite() || gain_db.abs() > MAX_ABS_GAIN_DB {
                return Err(err(format!("line {lineno}: gain out of range")));
            }
            if !q.is_finite() || !(0.05..=100.0).contains(&q) {
                return Err(err(format!("line {lineno}: Q out of range")));
            }
            if bands.len() >= MAX_BANDS {
                return Err(err(format!("too many filters (max {MAX_BANDS})")));
            }
            bands.push(PeqBand {
                enabled,
                kind,
                freq_hz,
                gain_db,
                q,
            });
        }
        // anything else (Device:, Channel:, Include:...) is ignored
    }

    if bands.is_empty() {
        return Err(err("no filters found"));
    }
    Ok(PeqPreset {
        name: name.to_string(),
        preamp_db,
        bands,
    })
}

/// Write a preset back out in the same text format.
pub fn to_text(preset: &PeqPreset) -> String {
    let mut out = format!("Preamp: {:.1} dB\n", preset.preamp_db);
    for (i, b) in preset.bands.iter().enumerate() {
        out.push_str(&format!(
            "Filter {}: {} {} Fc {} Hz Gain {:.1} dB Q {:.2}\n",
            i + 1,
            if b.enabled { "ON" } else { "OFF" },
            code_from_kind(b.kind),
            b.freq_hz,
            b.gain_db,
            b.q
        ));
    }
    out
}

/// True if applying this preset would change the audio at all.
pub fn changes_audio(preset: &PeqPreset) -> bool {
    preset.preamp_db != 0.0
        || preset.bands.iter().any(|b| {
            b.enabled
                && (b.gain_db != 0.0
                    || !matches!(
                        b.kind,
                        FilterKind::Peaking | FilterKind::LowShelf | FilterKind::HighShelf
                    ))
        })
}

fn designed(preset: &PeqPreset, fs: f64) -> Vec<Biquad> {
    preset
        .bands
        .iter()
        .filter(|b| b.enabled)
        .filter_map(|b| Biquad::design(b.kind, fs, b.freq_hz as f64, b.gain_db as f64, b.q as f64))
        .collect()
}

pub fn graphic(gains: &[f32]) -> Result<PeqPreset, PlayerError> {
    let count = gains.len();
    if !(1..=MAX_BANDS).contains(&count) || gains.iter().any(|g| !g.is_finite() || g.abs() > 12.) {
        return Err(err("Use 1–64 graphic bands within ±12 dB"));
    }
    let ratio = 1000f64.powf(1. / count as f64);
    let q = (ratio.sqrt() / (ratio - 1.)).max(0.05) as f32;
    let bands = gains
        .iter()
        .enumerate()
        .map(|(i, &gain_db)| PeqBand {
            enabled: true,
            kind: FilterKind::Peaking,
            freq_hz: (20. * ratio.powf(i as f64 + 0.5)) as f32,
            gain_db,
            q,
        })
        .collect();
    Ok(PeqPreset {
        name: "Graphic EQ".into(),
        preamp_db: 0.,
        bands,
    })
}

/// Combined response (preamp + all enabled bands) in dB at `freq_hz`.
pub fn response_db(preset: &PeqPreset, sample_rate: u32, freq_hz: f32) -> f32 {
    let fs = sample_rate as f64;
    let mut total = preset.preamp_db as f64;
    for f in designed(preset, fs) {
        total += f.response_db(fs, freq_hz as f64);
    }
    total as f32
}

/// Preamp (<= 0 dB) that stops the filters alone from clipping full-scale
/// audio: minus the highest boost of the band curve, ignoring `preamp_db`.
pub fn recommended_preamp_db(preset: &PeqPreset, sample_rate: u32) -> f32 {
    let fs = sample_rate as f64;
    let filters = designed(preset, fs);
    let top = (fs * 0.5).min(20_000.0);
    let mut peak = 0.0f64;
    // log-spaced grid, 20 Hz .. 20 kHz
    for i in 0..=400 {
        let f = 20.0 * (top / 20.0).powf(i as f64 / 400.0);
        let sum: f64 = filters.iter().map(|b| b.response_db(fs, f)).sum();
        peak = peak.max(sum);
    }
    (-peak) as f32
}

/// Real-time processor. Build one per (preset, sample rate, channel count).
pub struct PeqProcessor {
    filters: Vec<Biquad>,
    // state[channel][filter]
    state: Vec<Vec<BiquadState>>,
    preamp: f32,
    channels: usize,
}

impl PeqProcessor {
    pub fn new(preset: &PeqPreset, sample_rate: u32, channels: u8) -> Self {
        let filters = designed(preset, sample_rate as f64);
        let channels = channels.max(1) as usize;
        let state = vec![vec![BiquadState::default(); filters.len()]; channels];
        PeqProcessor {
            filters,
            state,
            preamp: 10f32.powf(preset.preamp_db / 20.0),
            channels,
        }
    }

    /// Process interleaved f32 samples in place.
    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        for frame in samples.chunks_exact_mut(self.channels) {
            for (ch, s) in frame.iter_mut().enumerate() {
                let mut x = *s * self.preamp;
                for (f, st) in self.filters.iter().zip(self.state[ch].iter_mut()) {
                    x = st.process(f, x);
                }
                *s = x;
            }
        }
    }
}

/// Combined response (preamp + trim + enabled bands) in dB at `freq_hz` for channel `0` (L) or `1` (R).
pub fn response_db_for_channel(
    config: &DualChannelPeqConfig,
    sample_rate: u32,
    channel: usize,
    freq_hz: f32,
) -> f32 {
    let fs = sample_rate as f64;
    let (preset, trim) = if channel == 1 {
        (&config.right, trim_db_sanitized(config.right_trim_db))
    } else {
        (&config.left, trim_db_sanitized(config.left_trim_db))
    };
    let mut total = f64::from(if preset.preamp_db.is_finite() {
        preset.preamp_db
    } else {
        0.0
    }) + f64::from(trim);
    for f in designed(preset, fs) {
        total += f.response_db(fs, freq_hz as f64);
    }
    total as f32
}

/// Clipping-safe preamp (`<= 0 dB`) covering both Left and Right filter curves and trims.
pub fn recommended_preamp_db_dual(config: &DualChannelPeqConfig, sample_rate: u32) -> f32 {
    let fs = sample_rate as f64;
    let top = (fs * 0.5).min(20_000.0);
    let mut peak = 0.0f64;
    for (preset, trim) in [
        (&config.left, trim_db_sanitized(config.left_trim_db)),
        (&config.right, trim_db_sanitized(config.right_trim_db)),
    ] {
        let filters = designed(preset, fs);
        let trim = f64::from(trim);
        for i in 0..=400 {
            let f = 20.0 * (top / 20.0).powf(i as f64 / 400.0);
            let sum: f64 = trim + filters.iter().map(|b| b.response_db(fs, f)).sum::<f64>();
            peak = peak.max(sum);
        }
        // High-Q boosts can peak between log-sweep points.
        for band in &preset.bands {
            if band.enabled && f64::from(band.freq_hz) > 0.0 && f64::from(band.freq_hz) < fs * 0.5 {
                let sum: f64 = trim
                    + filters
                        .iter()
                        .map(|b| b.response_db(fs, band.freq_hz as f64))
                        .sum::<f64>();
                peak = peak.max(sum);
            }
        }
    }
    (-peak) as f32
}

/// Zero-allocation-hot-path Dual-Channel (L/R) stereo PEQ processor with independent
/// Left/Right biquad cascades and per-channel fine trims (`-6..+6 dB`).
pub struct DualChannelPeqProcessor {
    left_filters: Vec<Biquad>,
    right_filters: Vec<Biquad>,
    left_state: Vec<BiquadState>,
    right_state: Vec<BiquadState>,
    left_gain: f32,
    right_gain: f32,
    active: bool,
}

impl DualChannelPeqProcessor {
    /// Creates an inactive flat processor with zero heap allocations.
    pub fn flat() -> Self {
        Self {
            left_filters: Vec::new(),
            right_filters: Vec::new(),
            left_state: Vec::new(),
            right_state: Vec::new(),
            left_gain: 1.0,
            right_gain: 1.0,
            active: false,
        }
    }

    pub fn new(config: &DualChannelPeqConfig, sample_rate: u32) -> Self {
        let mut proc = Self::flat();
        proc.configure(config, sample_rate);
        proc
    }

    /// Configures filter coefficients and trims off the audio thread, reusing existing allocations.
    pub fn configure(&mut self, config: &DualChannelPeqConfig, sample_rate: u32) {
        self.active = config.changes_audio();
        if !self.active {
            self.left_filters.clear();
            self.right_filters.clear();
            self.left_state.clear();
            self.right_state.clear();
            self.left_gain = 1.0;
            self.right_gain = 1.0;
            return;
        }
        let fs = sample_rate.max(1) as f64;
        self.left_filters.clear();
        self.left_filters.extend(designed(&config.left, fs));
        self.right_filters.clear();
        self.right_filters.extend(designed(&config.right, fs));
        self.left_state.clear();
        self.left_state
            .resize(self.left_filters.len(), BiquadState::default());
        self.right_state.clear();
        self.right_state
            .resize(self.right_filters.len(), BiquadState::default());

        let preamp_l = if config.left.preamp_db.is_finite() {
            config.left.preamp_db
        } else {
            0.0
        };
        let preamp_r = if config.right.preamp_db.is_finite() {
            config.right.preamp_db
        } else {
            0.0
        };
        let total_l = preamp_l + trim_db_sanitized(config.left_trim_db);
        let total_r = preamp_r + trim_db_sanitized(config.right_trim_db);
        self.left_gain = 10f32.powf(total_l / 20.0);
        self.right_gain = 10f32.powf(total_r / 20.0);
    }

    #[inline]
    pub fn is_active(&self) -> bool {
        self.active
    }

    pub fn reset(&mut self) {
        self.left_state.fill(BiquadState::default());
        self.right_state.fill(BiquadState::default());
    }

    /// Process stereo interleaved `f32` samples in place with zero heap allocations.
    /// Exact bit-transparent no-op when inactive.
    pub fn process_interleaved(&mut self, samples: &mut [f32]) {
        if !self.active {
            return;
        }
        self.process_channels(samples, 2);
    }

    pub(super) fn process_channels(&mut self, samples: &mut [f32], channels: usize) {
        let left_gain = self.left_gain;
        let right_gain = self.right_gain;
        for frame in samples.chunks_exact_mut(channels) {
            let mut l = (if frame[0].is_finite() { frame[0] } else { 0.0 }) * left_gain;
            for (f, st) in self.left_filters.iter().zip(self.left_state.iter_mut()) {
                l = st.process(f, l);
            }
            frame[0] = super::peak_guard(l);
            if channels == 1 {
                continue;
            }

            let mut r = (if frame[1].is_finite() { frame[1] } else { 0.0 }) * right_gain;
            for (f, st) in self.right_filters.iter().zip(self.right_state.iter_mut()) {
                r = st.process(f, r);
            }
            frame[1] = super::peak_guard(r);
        }
    }
}

#[test]
fn studio_graphic_limits() {
    for count in [1, 10, 32, 64] {
        let preset = graphic(&vec![0.; count]).unwrap();
        assert_eq!(preset.bands.len(), count);
        assert!(!changes_audio(&preset));
    }
    assert!(graphic(&[0.; 65]).is_err());
    assert!(graphic(&[f32::NAN]).is_err());
}

#[cfg(test)]
mod tests {
    use super::*;

    const AUTOEQ: &str = "\
Preamp: -6.2 dB
Filter 1: ON LSC Fc 105 Hz Gain 5.0 dB Q 0.70
Filter 2: ON PK Fc 2400 Hz Gain -3.5 dB Q 2.10
Filter 3: ON HSC Fc 10000 Hz Gain -2.0 dB Q 0.70
";

    #[test]
    fn parses_autoeq_text() {
        let p = parse_text("Test", AUTOEQ).unwrap();
        assert_eq!(p.name, "Test");
        assert_eq!(p.preamp_db, -6.2);
        assert_eq!(p.bands.len(), 3);
        assert_eq!(p.bands[0].kind, FilterKind::LowShelf);
        assert_eq!(p.bands[1].freq_hz, 2400.0);
        assert_eq!(p.bands[1].gain_db, -3.5);
        assert_eq!(p.bands[2].kind, FilterKind::HighShelf);
    }

    #[test]
    fn round_trips_through_text() {
        let p = parse_text("Test", AUTOEQ).unwrap();
        let again = parse_text("Test", &to_text(&p)).unwrap();
        assert_eq!(p, again);
    }

    #[test]
    fn tolerates_comments_bom_decimal_comma_and_off() {
        let txt = "\u{feff}# my preset\nDevice: Foo\nPreamp: -1,5 dB\nFilter 1: OFF PEQ Fc 1000 Hz Gain 3,0 dB Q 1,0\nFilter 2: ON LP Fc 18000 Hz\n";
        let p = parse_text("x", txt).unwrap();
        assert_eq!(p.preamp_db, -1.5);
        assert!(!p.bands[0].enabled);
        assert_eq!(p.bands[0].gain_db, 3.0);
        assert_eq!(p.bands[1].kind, FilterKind::LowPass);
        assert!((p.bands[1].q - DEFAULT_Q).abs() < 1e-6);
    }

    #[test]
    fn rejects_bad_input_with_clear_errors() {
        assert!(parse_text("x", "").is_err());
        assert!(parse_text("x", "Preamp: -3 dB\n").is_err());
        assert!(parse_text("x", "Filter 1: ON PK Fc abc Hz Gain 1 dB Q 1").is_err());
        assert!(parse_text("x", "Filter 1: ON ZZ Fc 100 Hz Gain 1 dB Q 1").is_err());
        assert!(parse_text("x", "Filter 1: ON PK Fc 100 Hz Gain 99 dB Q 1").is_err());
        assert!(parse_text("x", "Filter 1: ON PK Fc 100 Hz Gain 1 dB Q 0").is_err());
        assert!(parse_text("x", "Filter 1: ON PK Fc 5 Hz Gain 1 dB Q 1").is_err());
        assert!(parse_text("x", "Filter 1: MAYBE PK Fc 100 Hz Gain 1 dB Q 1").is_err());
        assert!(parse_text("x", "Filter 1: ON PK Gain 1 dB Q 1").is_err());
    }

    #[test]
    fn rejects_too_many_filters() {
        let mut txt = String::new();
        for i in 0..=MAX_BANDS {
            txt.push_str(&format!(
                "Filter {}: ON PK Fc 1000 Hz Gain 1 dB Q 1\n",
                i + 1
            ));
        }
        assert!(parse_text("x", &txt).is_err());
    }

    #[test]
    fn combined_response_matches_expectation() {
        let p = parse_text(
            "t",
            "Preamp: -2 dB\nFilter 1: ON PK Fc 1000 Hz Gain 6 dB Q 1\n",
        )
        .unwrap();
        let at_center = response_db(&p, 48_000, 1000.0);
        assert!((at_center - 4.0).abs() < 0.02, "{at_center}");
        let far = response_db(&p, 48_000, 40.0);
        assert!((far + 2.0).abs() < 0.3, "{far}");
    }

    #[test]
    fn recommended_preamp_prevents_clipping() {
        let p = parse_text("t", "Filter 1: ON PK Fc 1000 Hz Gain 8 dB Q 1\n").unwrap();
        let pre = recommended_preamp_db(&p, 48_000);
        assert!(pre < -7.5 && pre > -8.5, "{pre}");
        let flat = parse_text("t", "Filter 1: ON PK Fc 1000 Hz Gain -4 dB Q 1\n").unwrap();
        assert!(recommended_preamp_db(&flat, 48_000).abs() < 0.05);
    }

    #[test]
    fn changes_audio_detects_flat_presets() {
        let flat = parse_text("t", "Filter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1\n").unwrap();
        assert!(!changes_audio(&flat));
        let off = parse_text(
            "t",
            "Preamp: 0 dB\nFilter 1: OFF PK Fc 1000 Hz Gain 5 dB Q 1\n",
        )
        .unwrap();
        assert!(!changes_audio(&off));
        let pre = parse_text(
            "t",
            "Preamp: -1 dB\nFilter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1\n",
        )
        .unwrap();
        assert!(changes_audio(&pre));
        let real = parse_text("t", AUTOEQ).unwrap();
        assert!(changes_audio(&real));
    }

    #[test]
    fn processor_applies_preamp_only_and_keeps_channels_independent() {
        let p = parse_text(
            "t",
            "Preamp: -6.0206 dB\nFilter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1\n",
        )
        .unwrap();
        let mut proc = PeqProcessor::new(&p, 48_000, 2);
        // left = 1.0 constant, right = 0.0 constant
        let mut buf: Vec<f32> = (0..2000).flat_map(|_| [1.0f32, 0.0]).collect();
        proc.process_interleaved(&mut buf);
        let last = buf.len() - 2;
        assert!((buf[last] - 0.5).abs() < 1e-3);
        assert_eq!(buf[last + 1], 0.0);
    }

    #[test]
    fn processor_boosts_a_sine_by_the_band_gain() {
        let p = parse_text("t", "Filter 1: ON PK Fc 1000 Hz Gain 6 dB Q 1\n").unwrap();
        let mut proc = PeqProcessor::new(&p, 48_000, 1);
        let mut buf: Vec<f32> = (0..48_000)
            .map(|n| {
                (2.0 * std::f64::consts::PI * 1000.0 * n as f64 / 48_000.0).sin() as f32 * 0.25
            })
            .collect();
        proc.process_interleaved(&mut buf);
        let peak = buf[24_000..].iter().fold(0.0f32, |m, v| m.max(v.abs()));
        let db = 20.0 * (peak / 0.25).log10();
        assert!((db - 6.0).abs() < 0.05, "{db}");
    }

    #[test]
    fn bands_above_nyquist_are_skipped_not_fatal() {
        let p = parse_text(
            "t",
            "Filter 1: ON PK Fc 30000 Hz Gain 6 dB Q 1\nFilter 2: ON PK Fc 1000 Hz Gain 6 dB Q 1\n",
        )
        .unwrap();
        // at 44.1 kHz the 30 kHz band cannot exist, the other still works
        let r = response_db(&p, 44_100, 1000.0);
        assert!((r - 6.0).abs() < 0.05, "{r}");
        let _ = PeqProcessor::new(&p, 44_100, 2);
    }

    #[test]
    fn dual_channel_bypass_is_bit_transparent() {
        let flat = parse_text("Flat", "Filter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1\n").unwrap();
        let cfg = DualChannelPeqConfig::from_dual(flat.clone(), flat, 0.0, -0.0);
        assert!(!cfg.changes_audio());
        let mut proc = DualChannelPeqProcessor::new(&cfg, 48_000);
        assert!(!proc.is_active());
        let mut samples = [-0.0f32, 1.5, f32::from_bits(0x7fc0_0001), -0.5];
        let bits = samples.map(f32::to_bits);
        proc.process_interleaved(&mut samples);
        assert_eq!(samples.map(f32::to_bits), bits);

        // Disabled config with active bands & trims must stay inactive
        let hot = parse_text(
            "Hot",
            "Preamp: 3 dB\nFilter 1: ON PK Fc 1000 Hz Gain 6 dB Q 1\n",
        )
        .unwrap();
        let disabled = DualChannelPeqConfig {
            enabled: false,
            left: hot.clone(),
            right: hot,
            left_trim_db: 4.0,
            right_trim_db: -4.0,
        };
        assert!(!disabled.changes_audio());
        proc.configure(&disabled, 48_000);
        assert!(!proc.is_active());
    }

    #[test]
    fn dual_channel_keeps_left_and_right_independent_with_clamped_trims() {
        let left = parse_text("L", "Filter 1: ON PK Fc 1000 Hz Gain 6 dB Q 1\n").unwrap();
        let right = parse_text("R", "Filter 1: ON PK Fc 1000 Hz Gain -6 dB Q 1\n").unwrap();
        let cfg = DualChannelPeqConfig::from_dual(left, right, 12.0, -12.0);
        assert_eq!(cfg.left_trim_db, MAX_TRIM_DB);
        assert_eq!(cfg.right_trim_db, MIN_TRIM_DB);
        assert!(cfg.changes_audio());

        // Check response helper reflects trim + band per channel
        let resp_l = response_db_for_channel(&cfg, 48_000, 0, 1000.0);
        let resp_r = response_db_for_channel(&cfg, 48_000, 1, 1000.0);
        assert!((resp_l - 12.0).abs() < 0.05, "resp_l={resp_l}");
        assert!((resp_r + 12.0).abs() < 0.05, "resp_r={resp_r}");

        let rec = recommended_preamp_db_dual(&cfg, 48_000);
        assert!(rec < -11.8 && rec > -12.2, "rec={rec}");

        let mut proc = DualChannelPeqProcessor::new(&cfg, 48_000);
        assert!(proc.is_active());
        let mut buf: Vec<f32> = (0..48_000)
            .flat_map(|n| {
                let s =
                    (2.0 * std::f64::consts::PI * 1000.0 * n as f64 / 48_000.0).sin() as f32 * 0.1;
                [s, s]
            })
            .collect();
        proc.process_interleaved(&mut buf);
        let tail = &buf.as_chunks::<2>().0[24_000..];
        let peak_l = tail.iter().fold(0.0f32, |m, f| m.max(f[0].abs()));
        let peak_r = tail.iter().fold(0.0f32, |m, f| m.max(f[1].abs()));
        let db_l = 20.0 * (peak_l / 0.1).log10();
        let db_r = 20.0 * (peak_r / 0.1).log10();
        assert!((db_l - 12.0).abs() < 0.1, "db_l={db_l}");
        assert!((db_r + 12.0).abs() < 0.1, "db_r={db_r}");

        proc.reset();
        let mut zeros = [0.0f32; 8];
        proc.process_interleaved(&mut zeros);
        assert!(zeros.iter().all(|&s| s == 0.0));
    }

    #[test]
    fn dual_channel_trim_only_activates_processor() {
        let flat = parse_text("Flat", "Filter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1\n").unwrap();
        let cfg = DualChannelPeqConfig::from_dual(flat.clone(), flat, 0.0, -6.0);
        assert!(cfg.changes_audio());
        let mut proc = DualChannelPeqProcessor::new(&cfg, 48_000);
        assert!(proc.is_active());
        let mut buf = [0.5f32, 0.5, 0.5, 0.5];
        proc.process_interleaved(&mut buf);
        assert_eq!(buf[0], 0.5);
        assert!((buf[1] - 0.5 * 10f32.powf(-6.0 / 20.0)).abs() < 1e-6);
    }
}
