//! Pure-Rust cross-platform listening recap aggregation, Dazzer Points calculator,
//! and portable backup manifest validator.
//!
//! Parity reference:
//! - `DazzerPoints.kt`
//! - `BackupBundleCodec.kt`

use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::{BTreeMap, BTreeSet};

/// Single listening event fed into recap aggregation.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct ListeningEvent {
    pub track_id: String,
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub codec: String,
    #[serde(default)]
    pub sample_rate: u32,
    #[serde(default)]
    pub listened_ms: u64,
    #[serde(default)]
    pub timestamp_ms: i64,
    /// Hour of day in local time (`0..=23`). Values >= 24 wrap modulo 24.
    #[serde(default)]
    pub hour_of_day: u8,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RankedRecapItem {
    pub key: String,
    pub label: String,
    pub secondary: String,
    pub listened_ms: u64,
    pub play_count: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MonthlyRecapBucket {
    pub year_month: String,
    pub listened_ms: u64,
    pub play_count: u64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct RecapSummary {
    pub total_listening_ms: u64,
    pub total_events: usize,
    pub unique_tracks: usize,
    pub unique_artists: usize,
    pub unique_albums: usize,
    pub top_tracks: Vec<RankedRecapItem>,
    pub top_artists: Vec<RankedRecapItem>,
    pub top_albums: Vec<RankedRecapItem>,
    pub hour_dial: [u64; 24],
    pub lossless_share_pct: f32,
    pub hi_res_share_pct: f32,
    pub dsd_share_pct: f32,
    pub monthly_buckets: Vec<MonthlyRecapBucket>,
    pub persona: String,
}

fn is_dsd_codec(codec: &str) -> bool {
    matches!(
        codec.trim().to_ascii_uppercase().as_str(),
        "DSD" | "DSF" | "DFF"
    )
}

fn is_lossless_codec(codec: &str) -> bool {
    is_dsd_codec(codec)
        || matches!(
            codec.trim().to_ascii_uppercase().as_str(),
            "FLAC" | "ALAC" | "WAV" | "AIFF" | "APE" | "WV"
        )
}

/// Converts Unix epoch milliseconds to `"YYYY-MM"` using Howard Hinnant's civil-from-days algorithm.
fn epoch_ms_to_year_month(timestamp_ms: i64) -> String {
    if timestamp_ms <= 0 {
        return "unknown".to_string();
    }
    let days = timestamp_ms.div_euclid(86_400_000);
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = (z - era * 146_097) as u64; // [0, 146096]
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365; // [0, 399]
    let y = (yoe as i64) + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100); // [0, 365]
    let mp = (5 * doy + 2) / 153; // [0, 11]
    let m = if mp < 10 { mp + 3 } else { mp - 9 }; // [1, 12]
    let year = if m <= 2 { y + 1 } else { y };
    format!("{year:04}-{m:02}")
}

fn rank_map(
    map: BTreeMap<String, (String, String, u64, u64)>,
    limit: usize,
) -> Vec<RankedRecapItem> {
    let mut items: Vec<RankedRecapItem> = map
        .into_iter()
        .map(
            |(key, (label, secondary, listened_ms, play_count))| RankedRecapItem {
                key,
                label,
                secondary,
                listened_ms,
                play_count,
            },
        )
        .collect();
    items.sort_by(|a, b| {
        b.listened_ms
            .cmp(&a.listened_ms)
            .then_with(|| b.play_count.cmp(&a.play_count))
            .then_with(|| a.label.to_lowercase().cmp(&b.label.to_lowercase()))
    });
    items.truncate(limit);
    items
}

fn deterministic_persona(
    total_ms: u64,
    dsd_pct: f32,
    hi_res_pct: f32,
    lossless_pct: f32,
    hour_dial: &[u64; 24],
    unique_artists: usize,
) -> String {
    if total_ms == 0 {
        return "Fresh Needle".to_string();
    }
    let night_ms: u64 = (0..5).chain(22..24).map(|h| hour_dial[h]).sum();
    let morning_ms: u64 = (5..10).map(|h| hour_dial[h]).sum();

    if dsd_pct >= 20.0 {
        "DSD Archivist".to_string()
    } else if hi_res_pct >= 50.0 {
        "Hi-Res Purist".to_string()
    } else if night_ms.saturating_mul(100) >= total_ms.saturating_mul(45) {
        "Night Owl Audiophile".to_string()
    } else if morning_ms.saturating_mul(100) >= total_ms.saturating_mul(40) {
        "Dawn Session Listener".to_string()
    } else if unique_artists >= 15 {
        "Crate Digger".to_string()
    } else if lossless_pct >= 75.0 {
        "Lossless Devotee".to_string()
    } else {
        "Everyday Explorer".to_string()
    }
}

/// Aggregates listening events into a deterministic `RecapSummary`.
pub fn compute_recap(events: &[ListeningEvent], top_limit: usize) -> RecapSummary {
    let mut total_listening_ms: u64 = 0;
    let mut lossless_ms: u64 = 0;
    let mut hi_res_ms: u64 = 0;
    let mut dsd_ms: u64 = 0;
    let mut hour_dial = [0u64; 24];

    let mut unique_tracks = BTreeSet::new();
    let mut unique_artists = BTreeSet::new();
    let mut unique_albums = BTreeSet::new();

    let mut track_map: BTreeMap<String, (String, String, u64, u64)> = BTreeMap::new();
    let mut artist_map: BTreeMap<String, (String, String, u64, u64)> = BTreeMap::new();
    let mut album_map: BTreeMap<String, (String, String, u64, u64)> = BTreeMap::new();
    let mut month_map: BTreeMap<String, (u64, u64)> = BTreeMap::new();

    for ev in events {
        let ms = ev.listened_ms;
        total_listening_ms = total_listening_ms.saturating_add(ms);

        let hour = (ev.hour_of_day % 24) as usize;
        hour_dial[hour] = hour_dial[hour].saturating_add(ms);

        let is_dsd = is_dsd_codec(&ev.codec);
        let is_lossless = is_lossless_codec(&ev.codec);
        let is_hi_res = is_dsd || ev.sample_rate > 48_000;

        if is_lossless {
            lossless_ms = lossless_ms.saturating_add(ms);
        }
        if is_hi_res {
            hi_res_ms = hi_res_ms.saturating_add(ms);
        }
        if is_dsd {
            dsd_ms = dsd_ms.saturating_add(ms);
        }

        if !ev.track_id.trim().is_empty() {
            unique_tracks.insert(ev.track_id.trim().to_string());
            let entry = track_map
                .entry(ev.track_id.clone())
                .or_insert_with(|| (ev.title.clone(), ev.artist.clone(), 0, 0));
            entry.2 = entry.2.saturating_add(ms);
            entry.3 = entry.3.saturating_add(1);
        }

        let artist_clean = ev.artist.trim();
        if !artist_clean.is_empty() {
            unique_artists.insert(artist_clean.to_lowercase());
            let entry = artist_map
                .entry(artist_clean.to_lowercase())
                .or_insert_with(|| (artist_clean.to_string(), String::new(), 0, 0));
            entry.2 = entry.2.saturating_add(ms);
            entry.3 = entry.3.saturating_add(1);
        }

        let album_clean = ev.album.trim();
        if !album_clean.is_empty() {
            let key = format!(
                "{}::{}",
                artist_clean.to_lowercase(),
                album_clean.to_lowercase()
            );
            unique_albums.insert(key.clone());
            let entry = album_map
                .entry(key)
                .or_insert_with(|| (album_clean.to_string(), artist_clean.to_string(), 0, 0));
            entry.2 = entry.2.saturating_add(ms);
            entry.3 = entry.3.saturating_add(1);
        }

        let ym = epoch_ms_to_year_month(ev.timestamp_ms);
        let bucket = month_map.entry(ym).or_insert((0, 0));
        bucket.0 = bucket.0.saturating_add(ms);
        bucket.1 = bucket.1.saturating_add(1);
    }

    let pct = |part: u64| -> f32 {
        if total_listening_ms == 0 {
            0.0
        } else {
            ((part as f64) * 100.0 / (total_listening_ms as f64)) as f32
        }
    };
    let lossless_share_pct = pct(lossless_ms);
    let hi_res_share_pct = pct(hi_res_ms);
    let dsd_share_pct = pct(dsd_ms);

    let persona = deterministic_persona(
        total_listening_ms,
        dsd_share_pct,
        hi_res_share_pct,
        lossless_share_pct,
        &hour_dial,
        unique_artists.len(),
    );

    let monthly_buckets = month_map
        .into_iter()
        .map(
            |(year_month, (listened_ms, play_count))| MonthlyRecapBucket {
                year_month,
                listened_ms,
                play_count,
            },
        )
        .collect();

    let limit = top_limit.max(1);
    RecapSummary {
        total_listening_ms,
        total_events: events.len(),
        unique_tracks: unique_tracks.len(),
        unique_artists: unique_artists.len(),
        unique_albums: unique_albums.len(),
        top_tracks: rank_map(track_map, limit),
        top_artists: rank_map(artist_map, limit),
        top_albums: rank_map(album_map, limit),
        hour_dial,
        lossless_share_pct,
        hi_res_share_pct,
        dsd_share_pct,
        monthly_buckets,
        persona,
    }
}

/// Input for pure Dazzer Points reward calculation.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct DazzerPointsInput {
    pub valid_listening_minutes: u64,
    pub is_lossless: bool,
    pub is_hi_res: bool,
    pub streak_days: u32,
}

/// Output breakdown for pure Dazzer Points reward calculation.
#[derive(Debug, Clone, Copy, Default, PartialEq, Serialize, Deserialize)]
pub struct DazzerPointsResult {
    pub base_points: u64,
    pub fidelity_bonus: u64,
    pub streak_multiplier: f32,
    pub total_points: u64,
}

/// Calculates Dazzer Points from valid listening minutes, lossless/hi-res bonus,
/// and streak multiplier with saturating arithmetic (zero overflow).
pub fn calculate_dazzer_points(input: DazzerPointsInput) -> DazzerPointsResult {
    // 2 base points per valid listening minute.
    let base_points = input.valid_listening_minutes.saturating_mul(2);

    // Fidelity bonus per minute: +1 lossless, +2 hi-res (mutually inclusive cap).
    let bonus_per_min = if input.is_hi_res {
        2u64
    } else if input.is_lossless {
        1u64
    } else {
        0u64
    };
    let fidelity_bonus = input.valid_listening_minutes.saturating_mul(bonus_per_min);

    // Streak multiplier scales smoothly from 1.0x up to 2.0x (10% per 7-day block, capped).
    let streak_steps = (input.streak_days / 7).min(10);
    let streak_multiplier = 1.0 + (streak_steps as f32) * 0.1;

    let subtotal = base_points.saturating_add(fidelity_bonus);
    // Integer tenths math avoids floating-point overflow for huge inputs.
    let mult_tenths = 10u64 + (streak_steps as u64);
    let total_points = subtotal.saturating_mul(mult_tenths) / 10;

    DazzerPointsResult {
        base_points,
        fidelity_bonus,
        streak_multiplier,
        total_points,
    }
}

/// Maximum accepted portable backup size (8 MiB, matching `BackupBundleCodec.MAX_BYTES`).
pub const MAX_BACKUP_BYTES: usize = 8 * 1024 * 1024;
pub const CURRENT_BACKUP_SCHEMA_VERSION: i64 = 2;

const FORBIDDEN_CREDENTIAL_KEYS: &[&str] = &[
    "cookie",
    "cookies",
    "token",
    "access_token",
    "refresh_token",
    "password",
    "passwd",
    "sapisid",
    "session",
    "sessionid",
    "credential",
    "credentials",
    "secret",
    "auth",
    "authorization",
    "signature",
];

const KNOWN_SECTIONS: &[&str] = &[
    "history",
    "appData",
    "preferences",
    "playlists",
    "eq",
    "themes",
];

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct BackupValidationReport {
    pub schema_version: Option<i64>,
    pub valid: bool,
    pub present_sections: Vec<String>,
    pub missing_sections: Vec<String>,
    pub stripped_keys: Vec<String>,
    pub sanitized_json: Option<String>,
    pub errors: Vec<String>,
}

fn is_forbidden_key(key: &str) -> bool {
    let lower = key.trim().to_ascii_lowercase();
    FORBIDDEN_CREDENTIAL_KEYS
        .iter()
        .any(|forbidden| lower == *forbidden || lower.contains(forbidden))
}

fn strip_credentials(value: &mut Value, path: &str, stripped: &mut Vec<String>, depth: usize) {
    if depth > 32 {
        return;
    }
    match value {
        Value::Object(map) => {
            let keys_to_remove: Vec<String> = map
                .keys()
                .filter(|k| is_forbidden_key(k))
                .cloned()
                .collect();
            for key in keys_to_remove {
                map.remove(&key);
                let full_path = if path.is_empty() {
                    key
                } else {
                    format!("{path}.{key}")
                };
                stripped.push(full_path);
            }
            for (k, v) in map.iter_mut() {
                let next_path = if path.is_empty() {
                    k.clone()
                } else {
                    format!("{path}.{k}")
                };
                strip_credentials(v, &next_path, stripped, depth + 1);
            }
        }
        Value::Array(items) => {
            for (idx, item) in items.iter_mut().enumerate() {
                let next_path = format!("{path}[{idx}]");
                strip_credentials(item, &next_path, stripped, depth + 1);
            }
        }
        _ => {}
    }
}

/// Validates a portable backup JSON payload:
/// - enforces 8 MiB size cap and valid JSON object structure
/// - checks `schemaVersion` in `1..=2`
/// - recursively strips forbidden credential keys (`cookie`, `token`, `password`, `sapisid`, etc.)
/// - reports present vs missing known sections
pub fn validate_backup_json(raw_json: &str) -> BackupValidationReport {
    let mut report = BackupValidationReport::default();

    if raw_json.len() > MAX_BACKUP_BYTES {
        report.errors.push("Backup exceeds 8 MB.".to_string());
        return report;
    }
    if raw_json.trim().is_empty() {
        report
            .errors
            .push("Selected backup file is empty.".to_string());
        return report;
    }

    let mut parsed: Value = match serde_json::from_str(raw_json) {
        Ok(v) => v,
        Err(_) => {
            report
                .errors
                .push("Invalid or incomplete backup JSON.".to_string());
            return report;
        }
    };

    let Some(obj) = parsed.as_object() else {
        report
            .errors
            .push("Backup root must be a JSON object.".to_string());
        return report;
    };

    let version = obj.get("schemaVersion").and_then(Value::as_i64);
    report.schema_version = version;
    match version {
        Some(v) if (1..=CURRENT_BACKUP_SCHEMA_VERSION).contains(&v) => {}
        Some(v) => {
            report.errors.push(format!(
                "Unsupported backup version {v}. Update Dazz It! to open newer backups."
            ));
            return report;
        }
        None => {
            report
                .errors
                .push("Missing or invalid schemaVersion.".to_string());
            return report;
        }
    }

    for &section in KNOWN_SECTIONS {
        let is_present = obj.get(section).is_some_and(|v| !v.is_null());
        if is_present {
            report.present_sections.push(section.to_string());
        } else {
            report.missing_sections.push(section.to_string());
        }
    }

    let mut stripped = Vec::new();
    strip_credentials(&mut parsed, "", &mut stripped, 0);
    report.stripped_keys = stripped;
    report.sanitized_json = serde_json::to_string(&parsed).ok();
    report.valid = true;
    report
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn recap_aggregates_hour_dial_top_artist_and_shares() {
        let events = vec![
            ListeningEvent {
                track_id: "t1".to_string(),
                title: "Song A".to_string(),
                artist: "Aimer".to_string(),
                album: "Album 1".to_string(),
                codec: "FLAC".to_string(),
                sample_rate: 96_000,
                listened_ms: 180_000,
                timestamp_ms: 1_735_689_600_000, // 2025-01-01
                hour_of_day: 23,
            },
            ListeningEvent {
                track_id: "t2".to_string(),
                title: "Song B".to_string(),
                artist: "Aimer".to_string(),
                album: "Album 1".to_string(),
                codec: "MP3".to_string(),
                sample_rate: 44_100,
                listened_ms: 60_000,
                timestamp_ms: 1_738_368_000_000, // 2025-02-01
                hour_of_day: 23,
            },
        ];

        let summary = compute_recap(&events, 5);
        assert_eq!(summary.total_listening_ms, 240_000);
        assert_eq!(summary.unique_tracks, 2);
        assert_eq!(summary.unique_artists, 1);
        assert_eq!(summary.hour_dial[23], 240_000);
        assert_eq!(summary.top_artists[0].label, "Aimer");
        assert_eq!(summary.top_artists[0].listened_ms, 240_000);
        assert!((summary.lossless_share_pct - 75.0).abs() < 0.1);
        assert!((summary.hi_res_share_pct - 75.0).abs() < 0.1);
        assert_eq!(summary.monthly_buckets.len(), 2);
        assert_eq!(summary.monthly_buckets[0].year_month, "2025-01");
        assert_eq!(summary.monthly_buckets[1].year_month, "2025-02");
        assert_eq!(summary.persona, "Hi-Res Purist");
    }

    #[test]
    fn dazzer_points_handles_bonuses_and_saturates_without_overflow() {
        let res = calculate_dazzer_points(DazzerPointsInput {
            valid_listening_minutes: 30,
            is_lossless: true,
            is_hi_res: true,
            streak_days: 14,
        });
        assert_eq!(res.base_points, 60);
        assert_eq!(res.fidelity_bonus, 60);
        assert!((res.streak_multiplier - 1.2).abs() < 0.001);
        assert_eq!(res.total_points, 144);

        let huge = calculate_dazzer_points(DazzerPointsInput {
            valid_listening_minutes: u64::MAX,
            is_lossless: true,
            is_hi_res: true,
            streak_days: 365,
        });
        assert!(huge.total_points > 0);
    }

    #[test]
    fn backup_validator_strips_credentials_and_reports_sections() {
        let raw = r#"{
            "schemaVersion": 2,
            "history": { "total": 10 },
            "playlists": [],
            "cookie": "secret-cookie",
            "preferences": {
                "authToken": "abc",
                "sapisid": "xyz",
                "theme": "obsidian"
            }
        }"#;

        let report = validate_backup_json(raw);
        assert!(report.valid);
        assert_eq!(report.schema_version, Some(2));
        assert!(report.present_sections.contains(&"history".to_string()));
        assert!(report.present_sections.contains(&"playlists".to_string()));
        assert!(report.present_sections.contains(&"preferences".to_string()));
        assert!(report.missing_sections.contains(&"eq".to_string()));
        assert!(report.missing_sections.contains(&"themes".to_string()));

        assert!(report.stripped_keys.contains(&"cookie".to_string()));
        assert!(report
            .stripped_keys
            .contains(&"preferences.authToken".to_string()));
        assert!(report
            .stripped_keys
            .contains(&"preferences.sapisid".to_string()));

        let sanitized = report.sanitized_json.expect("sanitized json");
        assert!(!sanitized.contains("secret-cookie"));
        assert!(!sanitized.contains("authToken"));
        assert!(!sanitized.contains("sapisid"));
        assert!(sanitized.contains("obsidian"));
    }

    #[test]
    fn backup_validator_rejects_unsupported_version() {
        let report = validate_backup_json(r#"{"schemaVersion": 99}"#);
        assert!(!report.valid);
        assert!(!report.errors.is_empty());
    }
}
