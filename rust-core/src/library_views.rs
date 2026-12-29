//! Pure-Rust cross-platform library filtering, sorting, star ratings, and saved views.
//!
//! Parity reference:
//! - `LibrarySavedViews.kt`
//! - `PlaylistSorter.kt`
//! - `ReleaseDateSort.kt`

use serde::{Deserialize, Serialize};
use std::cmp::Ordering;
use std::collections::{BTreeMap, BTreeSet};

/// Lightweight cross-platform track metadata used for filtering and sorting.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct LibraryTrackSummary {
    pub id: String,
    #[serde(default)]
    pub rating_key: Option<String>,
    pub title: String,
    #[serde(default)]
    pub artist: String,
    #[serde(default)]
    pub album_artist: String,
    #[serde(default)]
    pub album: String,
    #[serde(default)]
    pub genres: Vec<String>,
    #[serde(default)]
    pub folder_path: String,
    #[serde(default)]
    pub codec: String,
    #[serde(default)]
    pub is_lossless: bool,
    #[serde(default)]
    pub is_dsd: bool,
    #[serde(default)]
    pub sample_rate_hz: u32,
    #[serde(default)]
    pub bit_depth: u16,
    #[serde(default)]
    pub bitrate_kbps: Option<u32>,
    #[serde(default)]
    pub duration_ms: u64,
    #[serde(default)]
    pub added_at_ms: i64,
    #[serde(default)]
    pub release_date: Option<String>,
    #[serde(default)]
    pub play_count: u64,
    #[serde(default)]
    pub stream_unavailable: bool,
}

impl LibraryTrackSummary {
    /// Returns the lookup key used in star rating maps.
    pub fn effective_rating_key(&self) -> &str {
        self.rating_key
            .as_deref()
            .filter(|k| !k.trim().is_empty())
            .unwrap_or(&self.id)
    }

    /// True if the codec or explicit flag represents DSD audio (DSF/DFF/DSD).
    pub fn effective_is_dsd(&self) -> bool {
        if self.is_dsd {
            return true;
        }
        matches!(
            self.codec.trim().to_ascii_uppercase().as_str(),
            "DSD" | "DSF" | "DFF"
        )
    }

    /// True if the codec or explicit flag represents lossless audio.
    pub fn effective_is_lossless(&self) -> bool {
        if self.is_lossless || self.effective_is_dsd() {
            return true;
        }
        matches!(
            self.codec.trim().to_ascii_uppercase().as_str(),
            "FLAC" | "ALAC" | "WAV" | "AIFF" | "APE" | "WV" | "DSD" | "DSF" | "DFF"
        )
    }

    /// Matches Kotlin's hi-res check: `sampleRate > 48_000 || bitDepth >= 24 || isDsd`.
    pub fn is_hi_res(&self) -> bool {
        self.sample_rate_hz > 48_000 || self.bit_depth >= 24 || self.effective_is_dsd()
    }
}

/// All active filters must match. Within `codecs`, any selected format qualifies.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct LibraryFilterQuery {
    #[serde(default)]
    pub min_stars: u8,
    #[serde(default)]
    pub only_lossless: bool,
    #[serde(default)]
    pub only_hi_res: bool,
    #[serde(default)]
    pub only_dsd: bool,
    #[serde(default)]
    pub only_liked: bool,
    #[serde(default)]
    pub codecs: BTreeSet<String>,
    #[serde(default)]
    pub min_sample_rate_hz: u32,
    #[serde(default)]
    pub artist_contains: String,
    #[serde(default)]
    pub album_contains: String,
    #[serde(default)]
    pub folder_contains: String,
    #[serde(default)]
    pub text_contains: String,
    #[serde(default)]
    pub exclude_unavailable: bool,
}

impl LibraryFilterQuery {
    /// Returns a normalized copy with clamped stars, uppercased codecs, and trimmed queries.
    pub fn normalized(&self) -> Self {
        let codecs = self
            .codecs
            .iter()
            .map(|c| c.trim().to_ascii_uppercase())
            .filter(|c| !c.is_empty())
            .collect();
        Self {
            min_stars: self.min_stars.min(5),
            only_lossless: self.only_lossless,
            only_hi_res: self.only_hi_res,
            only_dsd: self.only_dsd,
            only_liked: self.only_liked,
            codecs,
            min_sample_rate_hz: self.min_sample_rate_hz,
            artist_contains: self.artist_contains.trim().to_string(),
            album_contains: self.album_contains.trim().to_string(),
            folder_contains: self.folder_contains.trim().to_string(),
            text_contains: self.text_contains.trim().to_string(),
            exclude_unavailable: self.exclude_unavailable,
        }
    }

    pub fn is_empty(&self) -> bool {
        self == &Self::default()
    }
}

/// Named, persisted filter preset.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SavedLibraryView {
    pub id: String,
    pub name: String,
    pub query: LibraryFilterQuery,
    pub created_at_ms: i64,
}

/// Built-in starter views matching `LibrarySavedViews.kt`.
pub fn starter_library_views() -> Vec<SavedLibraryView> {
    vec![
        SavedLibraryView {
            id: "top".to_string(),
            name: "Top Rated (4★+)".to_string(),
            query: LibraryFilterQuery {
                min_stars: 4,
                ..Default::default()
            },
            created_at_ms: 0,
        },
        SavedLibraryView {
            id: "hires".to_string(),
            name: "Hi-Res Lossless".to_string(),
            query: LibraryFilterQuery {
                only_hi_res: true,
                only_lossless: true,
                ..Default::default()
            },
            created_at_ms: 0,
        },
        SavedLibraryView {
            id: "favorites".to_string(),
            name: "Favorites & 5★".to_string(),
            query: LibraryFilterQuery {
                only_liked: true,
                min_stars: 5,
                ..Default::default()
            },
            created_at_ms: 0,
        },
    ]
}

fn contains_ci(haystack: &str, needle: &str) -> bool {
    if needle.is_empty() {
        return true;
    }
    haystack.to_lowercase().contains(&needle.to_lowercase())
}

/// Filters `tracks` according to `query`, `ratings`, `liked_ids`, and `unavailable_ids`.
pub fn filter_tracks(
    tracks: &[LibraryTrackSummary],
    query: &LibraryFilterQuery,
    ratings: &BTreeMap<String, u8>,
    liked_ids: &BTreeSet<String>,
    unavailable_ids: &BTreeSet<String>,
) -> Vec<LibraryTrackSummary> {
    let q = query.normalized();
    if q.is_empty() {
        return tracks.to_vec();
    }

    tracks
        .iter()
        .filter(|track| {
            let is_dsd = track.effective_is_dsd();
            let is_lossless = track.effective_is_lossless();
            let codec_upper = track.codec.trim().to_ascii_uppercase();
            let rating = ratings
                .get(track.effective_rating_key())
                .copied()
                .unwrap_or(0)
                .min(5);

            (!q.exclude_unavailable
                || (!track.stream_unavailable && !unavailable_ids.contains(&track.id)))
                && (!q.only_liked || liked_ids.contains(&track.id))
                && (q.min_stars == 0 || rating >= q.min_stars)
                && (!q.only_lossless || is_lossless)
                && (!q.only_dsd || is_dsd)
                && (!q.only_hi_res || track.is_hi_res())
                && (q.min_sample_rate_hz == 0 || track.sample_rate_hz >= q.min_sample_rate_hz)
                && (q.codecs.is_empty()
                    || q.codecs.contains(&codec_upper)
                    || (is_dsd && q.codecs.contains("DSD")))
                && (q.artist_contains.is_empty()
                    || contains_ci(&track.artist, &q.artist_contains)
                    || contains_ci(&track.album_artist, &q.artist_contains))
                && (q.album_contains.is_empty() || contains_ci(&track.album, &q.album_contains))
                && (q.text_contains.is_empty()
                    || contains_ci(&track.title, &q.text_contains)
                    || contains_ci(&track.artist, &q.text_contains)
                    || contains_ci(&track.album_artist, &q.text_contains)
                    || contains_ci(&track.album, &q.text_contains)
                    || track
                        .genres
                        .iter()
                        .any(|g| contains_ci(g, &q.text_contains)))
                && (q.folder_contains.is_empty()
                    || contains_ci(&track.folder_path, &q.folder_contains))
        })
        .cloned()
        .collect()
}

/// Supported deterministic library sort orders.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum LibrarySortOrder {
    Manual,
    Title,
    Artist,
    Album,
    AddedDate,
    ReleaseDate,
    Duration,
    SampleRate,
    Bitrate,
    Rating,
    PlayCount,
}

fn is_leap_year(year: i32) -> bool {
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
}

fn days_in_month(year: i32, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap_year(year) {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

fn parse_ascii_digits(s: &str) -> Option<u32> {
    if s.is_empty() || !s.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    s.parse::<u32>().ok()
}

/// Parses `YYYY`, `YYYY-MM`, `YYYY-MM-DD`, or `YYYY-MM-DD` with an ISO timestamp
/// into a sortable `YYYYMMDD` integer key (`00` for missing month/day).
/// Returns `None` for blank or invalid date strings.
pub fn parse_release_date_sort_key(raw: &str) -> Option<i32> {
    let text = raw.trim();
    if text.len() < 4 {
        return None;
    }

    let bytes = text.as_bytes();
    let year_str = text.get(0..4)?;
    let year = parse_ascii_digits(year_str)? as i32;
    if !(1000..=9999).contains(&year) {
        return None;
    }

    if text.len() == 4 {
        return Some(year * 10_000);
    }

    if bytes.get(4) != Some(&b'-') {
        return None;
    }
    let month_str = text.get(5..7)?;
    let month = parse_ascii_digits(month_str)?;
    if !(1..=12).contains(&month) {
        return None;
    }

    if text.len() == 7 {
        return Some(year * 10_000 + (month as i32) * 100);
    }

    if bytes.get(7) != Some(&b'-') {
        return None;
    }
    let day_str = text.get(8..10)?;
    let day = parse_ascii_digits(day_str)?;
    if day < 1 || day > days_in_month(year, month) {
        return None;
    }

    // Optional ISO time/timezone suffix after YYYY-MM-DD.
    if text.len() > 10 {
        let sep = bytes[10];
        let rest = &text[11..];
        if sep == b'Z' || sep == b'z' {
            if !rest.is_empty() {
                return None;
            }
        } else if sep == b'T' || sep == b't' || sep == b' ' {
            if rest.len() < 5 || rest.as_bytes().get(2) != Some(&b':') {
                return None;
            }
            let hour = parse_ascii_digits(&rest[0..2])?;
            let minute = parse_ascii_digits(&rest[3..5])?;
            if hour > 23 || minute > 59 {
                return None;
            }
            let mut idx = 5;
            if rest.as_bytes().get(idx) == Some(&b':') {
                let sec_str = rest.get(idx + 1..idx + 3)?;
                let second = parse_ascii_digits(sec_str)?;
                if second > 59 {
                    return None;
                }
                idx += 3;
                if rest.as_bytes().get(idx) == Some(&b'.') {
                    idx += 1;
                    let frac_start = idx;
                    while rest.as_bytes().get(idx).is_some_and(|b| b.is_ascii_digit()) {
                        idx += 1;
                    }
                    if idx == frac_start {
                        return None;
                    }
                }
            }
            let tz = &rest[idx..];
            if !tz.is_empty() && tz != "Z" && tz != "z" {
                let tz_bytes = tz.as_bytes();
                if tz_bytes[0] != b'+' && tz_bytes[0] != b'-' {
                    return None;
                }
                let offset = &tz[1..];
                if offset.len() == 4 {
                    let oh = parse_ascii_digits(&offset[0..2])?;
                    let om = parse_ascii_digits(&offset[2..4])?;
                    if oh > 23 || om > 59 {
                        return None;
                    }
                } else if offset.len() == 5 && offset.as_bytes()[2] == b':' {
                    let oh = parse_ascii_digits(&offset[0..2])?;
                    let om = parse_ascii_digits(&offset[3..5])?;
                    if oh > 23 || om > 59 {
                        return None;
                    }
                } else {
                    return None;
                }
            }
        } else {
            return None;
        }
    }

    Some(year * 10_000 + (month as i32) * 100 + (day as i32))
}

fn compare_text_missing_last(a: &str, b: &str, descending: bool) -> Ordering {
    let clean_a = a.trim();
    let clean_b = b.trim();
    match (clean_a.is_empty(), clean_b.is_empty()) {
        (true, true) => Ordering::Equal,
        (true, false) => Ordering::Greater,
        (false, true) => Ordering::Less,
        (false, false) => {
            let cmp = clean_a.to_lowercase().cmp(&clean_b.to_lowercase());
            if descending {
                cmp.reverse()
            } else {
                cmp
            }
        }
    }
}

fn compare_opt_ord_missing_last<T: Ord>(a: Option<T>, b: Option<T>, descending: bool) -> Ordering {
    match (a, b) {
        (None, None) => Ordering::Equal,
        (None, Some(_)) => Ordering::Greater,
        (Some(_), None) => Ordering::Less,
        (Some(va), Some(vb)) => {
            let cmp = va.cmp(&vb);
            if descending {
                cmp.reverse()
            } else {
                cmp
            }
        }
    }
}

/// Sorts `tracks` deterministically. Missing, blank, or zero/non-positive values
/// sort last in both directions, with case-insensitive ascending title tie-breaking.
pub fn sort_tracks(
    tracks: &[LibraryTrackSummary],
    order: LibrarySortOrder,
    ascending: bool,
    ratings: &BTreeMap<String, u8>,
) -> Vec<LibraryTrackSummary> {
    let mut out = tracks.to_vec();
    if out.len() <= 1 {
        return out;
    }
    if order == LibrarySortOrder::Manual {
        if !ascending {
            out.reverse();
        }
        return out;
    }

    let descending = !ascending;
    out.sort_by(|a, b| {
        let primary = match order {
            LibrarySortOrder::Manual => Ordering::Equal,
            LibrarySortOrder::Title => compare_text_missing_last(&a.title, &b.title, descending),
            LibrarySortOrder::Artist => compare_text_missing_last(&a.artist, &b.artist, descending),
            LibrarySortOrder::Album => compare_text_missing_last(&a.album, &b.album, descending),
            LibrarySortOrder::AddedDate => {
                let va = (a.added_at_ms > 0).then_some(a.added_at_ms);
                let vb = (b.added_at_ms > 0).then_some(b.added_at_ms);
                compare_opt_ord_missing_last(va, vb, descending)
            }
            LibrarySortOrder::ReleaseDate => {
                let ka = a
                    .release_date
                    .as_deref()
                    .and_then(parse_release_date_sort_key);
                let kb = b
                    .release_date
                    .as_deref()
                    .and_then(parse_release_date_sort_key);
                compare_opt_ord_missing_last(ka, kb, descending)
            }
            LibrarySortOrder::Duration => {
                let va = (a.duration_ms > 0).then_some(a.duration_ms);
                let vb = (b.duration_ms > 0).then_some(b.duration_ms);
                compare_opt_ord_missing_last(va, vb, descending)
            }
            LibrarySortOrder::SampleRate => {
                let va = (a.sample_rate_hz > 0).then_some(a.sample_rate_hz);
                let vb = (b.sample_rate_hz > 0).then_some(b.sample_rate_hz);
                compare_opt_ord_missing_last(va, vb, descending)
            }
            LibrarySortOrder::Bitrate => {
                let va = a.bitrate_kbps.filter(|&v| v > 0);
                let vb = b.bitrate_kbps.filter(|&v| v > 0);
                compare_opt_ord_missing_last(va, vb, descending)
            }
            LibrarySortOrder::Rating => {
                let ra = ratings
                    .get(a.effective_rating_key())
                    .copied()
                    .unwrap_or(0)
                    .min(5);
                let rb = ratings
                    .get(b.effective_rating_key())
                    .copied()
                    .unwrap_or(0)
                    .min(5);
                let va = (ra > 0).then_some(ra);
                let vb = (rb > 0).then_some(rb);
                compare_opt_ord_missing_last(va, vb, descending)
            }
            LibrarySortOrder::PlayCount => {
                let va = (a.play_count > 0).then_some(a.play_count);
                let vb = (b.play_count > 0).then_some(b.play_count);
                compare_opt_ord_missing_last(va, vb, descending)
            }
        };

        if primary != Ordering::Equal {
            primary
        } else {
            compare_text_missing_last(&a.title, &b.title, false)
        }
    });
    out
}

/// Clamps any integer star rating to `0..=5`.
pub fn clamp_rating(stars: i32) -> u8 {
    stars.clamp(0, 5) as u8
}

/// Sets a star rating for `key`. Tapping the same non-zero star toggles it off (removes it).
/// Returns the resulting rating (`0..=5`).
pub fn toggle_star_rating(map: &mut BTreeMap<String, u8>, key: &str, stars: i32) -> u8 {
    let clamped = clamp_rating(stars);
    let current = map.get(key).copied().unwrap_or(0);
    if clamped == 0 || clamped == current {
        map.remove(key);
        0
    } else {
        map.insert(key.to_string(), clamped);
        clamped
    }
}

/// Exports star ratings as compact JSON, dropping any zero entries.
pub fn export_ratings_json(map: &BTreeMap<String, u8>) -> Result<String, serde_json::Error> {
    let cleaned: BTreeMap<&str, u8> = map
        .iter()
        .filter_map(|(k, &v)| {
            let clamped = v.min(5);
            (clamped > 0).then_some((k.as_str(), clamped))
        })
        .collect();
    serde_json::to_string(&cleaned)
}

/// Imports star ratings from JSON. When `merge` is true, existing entries not present in the
/// imported payload are preserved; otherwise existing entries are replaced.
pub fn import_ratings_json(
    existing: &BTreeMap<String, u8>,
    raw_json: &str,
    merge: bool,
) -> Result<BTreeMap<String, u8>, serde_json::Error> {
    let incoming: BTreeMap<String, i32> = serde_json::from_str(raw_json)?;
    let mut out = if merge {
        existing.clone()
    } else {
        BTreeMap::new()
    };
    for (k, v) in incoming {
        let clamped = clamp_rating(v);
        if clamped == 0 {
            out.remove(&k);
        } else {
            out.insert(k, clamped);
        }
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn track(
        id: &str,
        title: &str,
        artist: &str,
        codec: &str,
        sr: u32,
        bits: u16,
    ) -> LibraryTrackSummary {
        LibraryTrackSummary {
            id: id.to_string(),
            title: title.to_string(),
            artist: artist.to_string(),
            album: format!("{artist} Album"),
            codec: codec.to_string(),
            sample_rate_hz: sr,
            bit_depth: bits,
            ..Default::default()
        }
    }

    #[test]
    fn filter_tracks_combines_all_active_predicates() {
        let mut t1 = track("1", "Midnight", "Aimer", "FLAC", 96_000, 24);
        t1.folder_path = "/Music/HiRes/JP".to_string();
        t1.genres = vec!["J-Pop".to_string()];

        let mut t2 = track("2", "Dawn", "Aimer", "MP3", 44_100, 16);
        t2.folder_path = "/Music/Lossy".to_string();

        let mut t3 = track("3", "Echo", "Sade", "DSF", 2_822_400, 1);
        t3.stream_unavailable = true;

        let tracks = vec![t1.clone(), t2, t3];
        let mut ratings = BTreeMap::new();
        ratings.insert("1".to_string(), 5);
        ratings.insert("2".to_string(), 4);
        ratings.insert("3".to_string(), 5);

        let mut liked = BTreeSet::new();
        liked.insert("1".to_string());
        liked.insert("3".to_string());

        let query = LibraryFilterQuery {
            min_stars: 4,
            only_lossless: true,
            only_hi_res: true,
            only_liked: true,
            codecs: ["flac", "dsd"].into_iter().map(String::from).collect(),
            folder_contains: "hires".to_string(),
            text_contains: "j-pop".to_string(),
            exclude_unavailable: true,
            ..Default::default()
        };

        let result = filter_tracks(&tracks, &query, &ratings, &liked, &BTreeSet::new());
        assert_eq!(result.len(), 1);
        assert_eq!(result[0].id, "1");
    }

    #[test]
    fn release_date_sort_parses_full_and_partial_and_puts_undated_last() {
        assert_eq!(parse_release_date_sort_key("2024"), Some(20_240_000));
        assert_eq!(parse_release_date_sort_key("2024-03"), Some(20_240_300));
        assert_eq!(parse_release_date_sort_key("2024-02-29"), Some(20_240_229));
        assert_eq!(parse_release_date_sort_key("2023-02-29"), None);
        assert_eq!(
            parse_release_date_sort_key("2024-05-12T18:30:00Z"),
            Some(20_240_512)
        );
        assert_eq!(parse_release_date_sort_key("unknown"), None);

        let mut a = track("a", "Old", "X", "FLAC", 44_100, 16);
        a.release_date = Some("1999-11-01".to_string());
        let mut b = track("b", "New", "X", "FLAC", 44_100, 16);
        b.release_date = Some("2025-01-15".to_string());
        let mut c = track("c", "Undated", "X", "FLAC", 44_100, 16);
        c.release_date = None;

        let asc = sort_tracks(
            &[c.clone(), b.clone(), a.clone()],
            LibrarySortOrder::ReleaseDate,
            true,
            &BTreeMap::new(),
        );
        assert_eq!(
            asc.iter().map(|t| t.id.as_str()).collect::<Vec<_>>(),
            vec!["a", "b", "c"]
        );

        let desc = sort_tracks(
            &[c, a, b],
            LibrarySortOrder::ReleaseDate,
            false,
            &BTreeMap::new(),
        );
        assert_eq!(
            desc.iter().map(|t| t.id.as_str()).collect::<Vec<_>>(),
            vec!["b", "a", "c"]
        );
    }

    #[test]
    fn star_rating_toggle_and_json_round_trip() {
        let mut map = BTreeMap::new();
        assert_eq!(toggle_star_rating(&mut map, "track-1", 4), 4);
        assert_eq!(toggle_star_rating(&mut map, "track-1", 4), 0);
        assert!(!map.contains_key("track-1"));

        assert_eq!(toggle_star_rating(&mut map, "track-2", 9), 5);
        assert_eq!(toggle_star_rating(&mut map, "track-3", 3), 3);

        let json = export_ratings_json(&map).expect("export json");
        let replaced = import_ratings_json(&map, r#"{"track-9": 2, "track-2": 0}"#, false)
            .expect("import replace");
        assert_eq!(replaced.len(), 1);
        assert_eq!(replaced.get("track-9"), Some(&2));

        let merged = import_ratings_json(&map, &json, true).expect("import merge");
        assert_eq!(merged.get("track-2"), Some(&5));
        assert_eq!(merged.get("track-3"), Some(&3));
    }
}
