//! Pure-Rust Friends Recap Code & Privacy-Safe Leaderboard Pack engine.
//!
//! Uses only `std`, `serde`, `serde_json`, and `crc32fast` so it compiles on
//! Android, iOS, and desktop with zero platform dependencies.
//!
//! Privacy guarantee: exported codes carry only sanitized summary stats.
//! Credentials, file paths, URIs, emails, and device IDs are never stored
//! or serialized by this module.

use std::collections::HashMap;

use serde::{Deserialize, Serialize};

/// Prefix for checksummed Friends Recap share codes.
pub const RECAP_CODE_PREFIX: &str = "DZ1-";

/// Maximum allowed size (in bytes) of a decoded recap payload.
pub const MAX_RECAP_PAYLOAD_BYTES: usize = 4096;

/// Maximum characters allowed for sanitized display names.
pub const MAX_DISPLAY_NAME_CHARS: usize = 24;

/// Maximum characters allowed for sanitized period labels.
pub const MAX_PERIOD_LABEL_CHARS: usize = 32;

/// Maximum characters allowed for sanitized artist names.
pub const MAX_ARTIST_CHARS: usize = 40;

/// Maximum characters allowed for sanitized track titles.
pub const MAX_TRACK_CHARS: usize = 48;

/// Default display name when input sanitizes to empty.
const DEFAULT_DISPLAY_NAME: &str = "Listener";

/// Default period label when input sanitizes to empty.
const DEFAULT_PERIOD_LABEL: &str = "All Time";

/// Errors returned by [`encode_recap_code`] and [`decode_recap_code`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum RecapCodeError {
    /// Input did not start with the expected `DZ1-` prefix.
    InvalidPrefix,
    /// Payload was empty or exceeded [`MAX_RECAP_PAYLOAD_BYTES`].
    InvalidPayloadSize,
    /// Payload was not valid unpadded URL-safe base64.
    InvalidBase64,
    /// CRC32 checksum did not match the payload bytes.
    ChecksumMismatch,
    /// Payload bytes were not valid UTF-8 or JSON.
    InvalidJson,
    /// A text field contained disallowed ASCII/Unicode control characters.
    ControlCharacter,
}

impl std::fmt::Display for RecapCodeError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::InvalidPrefix => write!(f, "recap code must start with {RECAP_CODE_PREFIX}"),
            Self::InvalidPayloadSize => {
                write!(f, "recap payload exceeds {MAX_RECAP_PAYLOAD_BYTES} bytes")
            }
            Self::InvalidBase64 => write!(f, "recap code contains invalid base64url data"),
            Self::ChecksumMismatch => write!(f, "recap code CRC32 checksum mismatch"),
            Self::InvalidJson => write!(f, "recap code payload is not valid JSON"),
            Self::ControlCharacter => write!(f, "recap code contains disallowed control chars"),
        }
    }
}

impl std::error::Error for RecapCodeError {}

/// Privacy-safe summary stats carried by a Friends Recap code.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RecapCodePayload {
    pub display_name: String,
    pub period_label: String,
    pub total_minutes: u32,
    pub top_artist: String,
    pub top_track: String,
    pub lossless_pct: u8,
    pub streak_days: u32,
    pub dazzer_points: u64,
}

/// Compact wire representation serialized into the `DZ1-` JSON payload.
#[derive(Debug, Clone, Serialize, Deserialize)]
struct WireRecap {
    n: String,
    p: String,
    m: u32,
    a: String,
    t: String,
    l: u8,
    s: u32,
    d: u64,
}

/// Input entry for [`merge_leaderboard_entries`].
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LeaderboardEntry {
    /// Optional stable handle or recap-code fingerprint used for deduplication.
    pub fingerprint: Option<String>,
    pub display_name: String,
    pub total_minutes: u32,
    pub streak_days: u32,
    pub lossless_pct: u8,
    pub dazzer_points: u64,
    /// Optional prior 1-based rank used to compute `rank_delta` (positive = moved up).
    pub previous_rank: Option<u32>,
}

/// Ranked output entry produced by [`merge_leaderboard_entries`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct RankedLeaderboardEntry {
    pub rank: u32,
    /// Positive means the friend moved up relative to `previous_rank`.
    pub rank_delta: Option<i32>,
    /// Percentile in `[0.0, 100.0]`, where `100.0` is the top rank.
    pub percentile: f32,
    pub key: String,
    pub display_name: String,
    pub total_minutes: u32,
    pub streak_days: u32,
    pub lossless_pct: u8,
    pub dazzer_points: u64,
}

/// Encodes a [`RecapCodePayload`] into a compact, CRC32-checksummed `DZ1-...` code.
pub fn encode_recap_code(payload: &RecapCodePayload) -> Result<String, RecapCodeError> {
    let wire = WireRecap {
        n: sanitize_text(
            &payload.display_name,
            MAX_DISPLAY_NAME_CHARS,
            DEFAULT_DISPLAY_NAME,
        ),
        p: sanitize_text(
            &payload.period_label,
            MAX_PERIOD_LABEL_CHARS,
            DEFAULT_PERIOD_LABEL,
        ),
        m: payload.total_minutes,
        a: sanitize_text(&payload.top_artist, MAX_ARTIST_CHARS, ""),
        t: sanitize_text(&payload.top_track, MAX_TRACK_CHARS, ""),
        l: payload.lossless_pct.min(100),
        s: payload.streak_days,
        d: payload.dazzer_points,
    };

    let json_bytes = serde_json::to_vec(&wire).map_err(|_| RecapCodeError::InvalidJson)?;
    if json_bytes.len() + 4 > MAX_RECAP_PAYLOAD_BYTES {
        return Err(RecapCodeError::InvalidPayloadSize);
    }

    let crc = crc32fast::hash(&json_bytes);
    let mut framed = Vec::with_capacity(json_bytes.len() + 4);
    framed.extend_from_slice(&json_bytes);
    framed.extend_from_slice(&crc.to_be_bytes());

    Ok(format!("{RECAP_CODE_PREFIX}{}", base64url_encode(&framed)))
}

/// Decodes and strictly validates a `DZ1-...` Friends Recap code.
pub fn decode_recap_code(raw: &str) -> Result<RecapCodePayload, RecapCodeError> {
    let trimmed = raw.trim();
    let encoded = trimmed
        .strip_prefix(RECAP_CODE_PREFIX)
        .ok_or(RecapCodeError::InvalidPrefix)?;

    if encoded.is_empty() {
        return Err(RecapCodeError::InvalidPayloadSize);
    }
    // Conservative upper bound on encoded length before allocating.
    if encoded.len() > MAX_RECAP_PAYLOAD_BYTES * 2 {
        return Err(RecapCodeError::InvalidPayloadSize);
    }

    let framed = base64url_decode(encoded)?;
    if framed.len() <= 4 || framed.len() > MAX_RECAP_PAYLOAD_BYTES {
        return Err(RecapCodeError::InvalidPayloadSize);
    }

    let split_at = framed.len() - 4;
    let (json_bytes, crc_bytes) = framed.split_at(split_at);
    let expected_crc = u32::from_be_bytes([crc_bytes[0], crc_bytes[1], crc_bytes[2], crc_bytes[3]]);
    let actual_crc = crc32fast::hash(json_bytes);
    if actual_crc != expected_crc {
        return Err(RecapCodeError::ChecksumMismatch);
    }

    let wire: WireRecap =
        serde_json::from_slice(json_bytes).map_err(|_| RecapCodeError::InvalidJson)?;

    reject_control_chars(&wire.n)?;
    reject_control_chars(&wire.p)?;
    reject_control_chars(&wire.a)?;
    reject_control_chars(&wire.t)?;

    Ok(RecapCodePayload {
        display_name: sanitize_text(&wire.n, MAX_DISPLAY_NAME_CHARS, DEFAULT_DISPLAY_NAME),
        period_label: sanitize_text(&wire.p, MAX_PERIOD_LABEL_CHARS, DEFAULT_PERIOD_LABEL),
        total_minutes: wire.m,
        top_artist: sanitize_text(&wire.a, MAX_ARTIST_CHARS, ""),
        top_track: sanitize_text(&wire.t, MAX_TRACK_CHARS, ""),
        lossless_pct: wire.l.min(100),
        streak_days: wire.s,
        dazzer_points: wire.d,
    })
}

/// Deduplicates, merges, and deterministically ranks leaderboard entries.
///
/// Deduplication uses the trimmed, lowercased `fingerprint` when present, or
/// the trimmed, lowercased sanitized `display_name` otherwise. When duplicate
/// entries appear, the higher stat wins per field (CRDT max-merge).
///
/// Ranking order:
/// 1. `dazzer_points` descending
/// 2. `total_minutes` descending
/// 3. `streak_days` descending
/// 4. `display_name` ascending (case-insensitive, then exact)
pub fn merge_leaderboard_entries(
    existing: &[LeaderboardEntry],
    incoming: &[LeaderboardEntry],
) -> Vec<RankedLeaderboardEntry> {
    let mut merged: HashMap<String, LeaderboardEntry> = HashMap::new();

    for entry in existing.iter().chain(incoming.iter()) {
        let sanitized_name = sanitize_text(
            &entry.display_name,
            MAX_DISPLAY_NAME_CHARS,
            DEFAULT_DISPLAY_NAME,
        );
        let key = entry_key(entry, &sanitized_name);

        merged
            .entry(key)
            .and_modify(|prev| {
                prev.total_minutes = prev.total_minutes.max(entry.total_minutes);
                prev.streak_days = prev.streak_days.max(entry.streak_days);
                prev.lossless_pct = prev.lossless_pct.max(entry.lossless_pct.min(100));
                prev.dazzer_points = prev.dazzer_points.max(entry.dazzer_points);
                if prev.previous_rank.is_none() {
                    prev.previous_rank = entry.previous_rank;
                }
            })
            .or_insert_with(|| LeaderboardEntry {
                fingerprint: entry.fingerprint.clone(),
                display_name: sanitized_name,
                total_minutes: entry.total_minutes,
                streak_days: entry.streak_days,
                lossless_pct: entry.lossless_pct.min(100),
                dazzer_points: entry.dazzer_points,
                previous_rank: entry.previous_rank,
            });
    }

    let mut rows: Vec<(String, LeaderboardEntry)> = merged.into_iter().collect();
    rows.sort_by(|(key_a, a), (key_b, b)| {
        b.dazzer_points
            .cmp(&a.dazzer_points)
            .then_with(|| b.total_minutes.cmp(&a.total_minutes))
            .then_with(|| b.streak_days.cmp(&a.streak_days))
            .then_with(|| {
                a.display_name
                    .to_ascii_lowercase()
                    .cmp(&b.display_name.to_ascii_lowercase())
            })
            .then_with(|| a.display_name.cmp(&b.display_name))
            .then_with(|| key_a.cmp(key_b))
    });

    let total = rows.len();
    rows.into_iter()
        .enumerate()
        .map(|(idx, (key, entry))| {
            let rank = (idx + 1) as u32;
            let rank_delta = entry.previous_rank.map(|prev| prev as i32 - rank as i32);
            let percentile = if total <= 1 {
                100.0
            } else {
                ((total - 1 - idx) as f32 / (total - 1) as f32) * 100.0
            };

            RankedLeaderboardEntry {
                rank,
                rank_delta,
                percentile,
                key,
                display_name: entry.display_name,
                total_minutes: entry.total_minutes,
                streak_days: entry.streak_days,
                lossless_pct: entry.lossless_pct,
                dazzer_points: entry.dazzer_points,
            }
        })
        .collect()
}

fn entry_key(entry: &LeaderboardEntry, sanitized_name: &str) -> String {
    if let Some(fp) = &entry.fingerprint {
        let cleaned = fp.trim().to_ascii_lowercase();
        if !cleaned.is_empty() {
            return cleaned;
        }
    }
    sanitized_name.trim().to_ascii_lowercase()
}

fn sanitize_text(input: &str, max_chars: usize, fallback: &str) -> String {
    let cleaned: String = input
        .chars()
        .filter(|c| !c.is_control())
        .take(max_chars)
        .collect();
    let trimmed = cleaned.trim();
    if trimmed.is_empty() {
        fallback.to_string()
    } else {
        trimmed.to_string()
    }
}

fn reject_control_chars(input: &str) -> Result<(), RecapCodeError> {
    if input.chars().any(char::is_control) {
        Err(RecapCodeError::ControlCharacter)
    } else {
        Ok(())
    }
}

const B64_URL_ALPHABET: &[u8; 64] =
    b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

fn base64url_encode(input: &[u8]) -> String {
    let mut out = String::with_capacity((input.len() * 4).div_ceil(3));
    for chunk in input.chunks(3) {
        let b0 = chunk[0] as u32;
        let b1 = if chunk.len() > 1 { chunk[1] as u32 } else { 0 };
        let b2 = if chunk.len() > 2 { chunk[2] as u32 } else { 0 };
        let n = (b0 << 16) | (b1 << 8) | b2;

        out.push(B64_URL_ALPHABET[((n >> 18) & 0x3F) as usize] as char);
        out.push(B64_URL_ALPHABET[((n >> 12) & 0x3F) as usize] as char);
        if chunk.len() > 1 {
            out.push(B64_URL_ALPHABET[((n >> 6) & 0x3F) as usize] as char);
        }
        if chunk.len() > 2 {
            out.push(B64_URL_ALPHABET[(n & 0x3F) as usize] as char);
        }
    }
    out
}

fn base64url_val(byte: u8) -> Option<u8> {
    match byte {
        b'A'..=b'Z' => Some(byte - b'A'),
        b'a'..=b'z' => Some(byte - b'a' + 26),
        b'0'..=b'9' => Some(byte - b'0' + 52),
        b'-' => Some(62),
        b'_' => Some(63),
        _ => None,
    }
}

fn base64url_decode(input: &str) -> Result<Vec<u8>, RecapCodeError> {
    let bytes = input.as_bytes();
    if bytes.len() % 4 == 1 {
        return Err(RecapCodeError::InvalidBase64);
    }

    let mut out = Vec::with_capacity((bytes.len() * 3) / 4);
    for chunk in bytes.chunks(4) {
        let v0 = base64url_val(chunk[0]).ok_or(RecapCodeError::InvalidBase64)? as u32;
        let v1 = base64url_val(chunk[1]).ok_or(RecapCodeError::InvalidBase64)? as u32;
        let v2 = if chunk.len() > 2 {
            base64url_val(chunk[2]).ok_or(RecapCodeError::InvalidBase64)? as u32
        } else {
            0
        };
        let v3 = if chunk.len() > 3 {
            base64url_val(chunk[3]).ok_or(RecapCodeError::InvalidBase64)? as u32
        } else {
            0
        };

        let n = (v0 << 18) | (v1 << 12) | (v2 << 6) | v3;
        out.push(((n >> 16) & 0xFF) as u8);
        if chunk.len() > 2 {
            out.push(((n >> 8) & 0xFF) as u8);
        }
        if chunk.len() > 3 {
            out.push((n & 0xFF) as u8);
        }
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_payload() -> RecapCodePayload {
        RecapCodePayload {
            display_name: "AudiophileKai".to_string(),
            period_label: "2026 Q4".to_string(),
            total_minutes: 1842,
            top_artist: "Nujabes".to_string(),
            top_track: "Feather".to_string(),
            lossless_pct: 94,
            streak_days: 19,
            dazzer_points: 12_450,
        }
    }

    #[test]
    fn round_trip_encode_decode() {
        let payload = sample_payload();
        let code = encode_recap_code(&payload).expect("encode should succeed");
        assert!(code.starts_with(RECAP_CODE_PREFIX));
        let decoded = decode_recap_code(&code).expect("decode should succeed");
        assert_eq!(decoded, payload);
    }

    #[test]
    fn rejects_bad_prefix_and_tampered_crc() {
        let code = encode_recap_code(&sample_payload()).expect("encode should succeed");
        assert_eq!(
            decode_recap_code(&format!("BAD-{}", &code[4..])),
            Err(RecapCodeError::InvalidPrefix)
        );

        let mut chars: Vec<char> = code.chars().collect();
        let target = chars.len() - 2;
        chars[target] = if chars[target] == 'A' { 'B' } else { 'A' };
        let tampered: String = chars.into_iter().collect();
        assert_eq!(
            decode_recap_code(&tampered),
            Err(RecapCodeError::ChecksumMismatch)
        );
    }

    #[test]
    fn rejects_oversized_payload_and_control_chars() {
        let huge = format!(
            "{}{}",
            RECAP_CODE_PREFIX,
            "A".repeat(MAX_RECAP_PAYLOAD_BYTES * 3)
        );
        assert_eq!(
            decode_recap_code(&huge),
            Err(RecapCodeError::InvalidPayloadSize)
        );

        let raw_json = r#"{"n":"Bad\nName","p":"2026","m":10,"a":"X","t":"Y","l":50,"s":1,"d":5}"#;
        let crc = crc32fast::hash(raw_json.as_bytes());
        let mut framed = raw_json.as_bytes().to_vec();
        framed.extend_from_slice(&crc.to_be_bytes());
        let crafted = format!("{RECAP_CODE_PREFIX}{}", base64url_encode(&framed));
        assert_eq!(
            decode_recap_code(&crafted),
            Err(RecapCodeError::ControlCharacter)
        );
    }

    #[test]
    fn sanitizes_on_encode() {
        let payload = RecapCodePayload {
            display_name: "  VeryLongDisplayNameWith\tControlChars123456789  ".to_string(),
            period_label: "   ".to_string(),
            total_minutes: 42,
            top_artist: "A".repeat(60),
            top_track: "T".repeat(60),
            lossless_pct: 150,
            streak_days: 3,
            dazzer_points: 99,
        };
        let code = encode_recap_code(&payload).expect("encode should succeed");
        let decoded = decode_recap_code(&code).expect("decode should succeed");
        assert!(decoded.display_name.chars().count() <= MAX_DISPLAY_NAME_CHARS);
        assert!(!decoded.display_name.chars().any(char::is_control));
        assert_eq!(decoded.period_label, DEFAULT_PERIOD_LABEL);
        assert_eq!(decoded.lossless_pct, 100);
        assert_eq!(decoded.top_artist.chars().count(), MAX_ARTIST_CHARS);
        assert_eq!(decoded.top_track.chars().count(), MAX_TRACK_CHARS);
    }

    #[test]
    fn merges_deduplicates_and_ranks_deterministically() {
        let existing = vec![
            LeaderboardEntry {
                fingerprint: Some("fp-alice".to_string()),
                display_name: "Alice".to_string(),
                total_minutes: 500,
                streak_days: 5,
                lossless_pct: 80,
                dazzer_points: 1000,
                previous_rank: Some(2),
            },
            LeaderboardEntry {
                fingerprint: Some("fp-bob".to_string()),
                display_name: "Bob".to_string(),
                total_minutes: 900,
                streak_days: 10,
                lossless_pct: 90,
                dazzer_points: 2000,
                previous_rank: Some(1),
            },
        ];
        let incoming = vec![
            LeaderboardEntry {
                fingerprint: Some("FP-ALICE".to_string()),
                display_name: "Alice".to_string(),
                total_minutes: 1200,
                streak_days: 12,
                lossless_pct: 95,
                dazzer_points: 2000,
                previous_rank: None,
            },
            LeaderboardEntry {
                fingerprint: None,
                display_name: "Cara".to_string(),
                total_minutes: 400,
                streak_days: 3,
                lossless_pct: 60,
                dazzer_points: 500,
                previous_rank: Some(3),
            },
        ];

        let ranked = merge_leaderboard_entries(&existing, &incoming);
        assert_eq!(ranked.len(), 3);
        // Alice and Bob tie on 2000 points; Alice wins on total_minutes (1200 > 900).
        assert_eq!(ranked[0].display_name, "Alice");
        assert_eq!(ranked[0].rank, 1);
        assert_eq!(ranked[0].rank_delta, Some(1));
        assert!((ranked[0].percentile - 100.0).abs() < f32::EPSILON);
        assert_eq!(ranked[0].lossless_pct, 95);

        assert_eq!(ranked[1].display_name, "Bob");
        assert_eq!(ranked[1].rank, 2);
        assert_eq!(ranked[1].rank_delta, Some(-1));
        assert!((ranked[1].percentile - 50.0).abs() < f32::EPSILON);

        assert_eq!(ranked[2].display_name, "Cara");
        assert_eq!(ranked[2].rank, 3);
        assert_eq!(ranked[2].rank_delta, Some(0));
        assert!((ranked[2].percentile - 0.0).abs() < f32::EPSILON);
    }
}
