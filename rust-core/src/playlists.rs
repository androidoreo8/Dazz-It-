//! Clean-room playlist parsers/exporters, multi-artist splitter,
//! edition-safe canonical song matcher, and streaming playlist link parser.

use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::{HashMap, HashSet};

/// A single parsed playlist entry.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlaylistEntry {
    pub path: String,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub duration_ms: Option<u64>,
}

/// A single track parsed from a CUE sheet.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct CueTrack {
    pub track_number: u32,
    pub file: String,
    pub title: Option<String>,
    pub performer: Option<String>,
    pub start_ms: u64,
    pub end_ms: Option<u64>,
}

/// Supported external playlist URL providers.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum PlaylistProvider {
    Spotify,
    AppleMusic,
    Qobuz,
    Deezer,
    YouTubeMusic,
}

/// Normalized playlist link extracted from a streaming service URL.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ParsedPlaylistLink {
    pub provider: PlaylistProvider,
    pub playlist_id: String,
    pub normalized_url: String,
}

/// Lightweight track descriptor for duplicate grouping.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SongIdentity {
    pub id: String,
    pub title: String,
    pub artist: String,
}

/// Group of track IDs sharing the same edition-safe canonical song key.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DuplicateGroup {
    pub canonical_key: String,
    pub track_ids: Vec<String>,
}

/// Parse an M3U or M3U8 playlist string into ordered entries.
pub fn parse_m3u(content: &str) -> Vec<PlaylistEntry> {
    let mut entries = Vec::new();
    let mut pending_title: Option<String> = None;
    let mut pending_artist: Option<String> = None;
    let mut pending_duration_ms: Option<u64> = None;

    for raw in content.trim_start_matches('\u{feff}').lines() {
        let line = raw.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(info) = line.strip_prefix("#EXTINF:") {
            let (dur_part, label_part) = info.split_once(',').unwrap_or((info, ""));
            pending_duration_ms = dur_part
                .split_whitespace()
                .next()
                .and_then(|s| s.parse::<i64>().ok())
                .filter(|&s| s >= 0)
                .map(|s| (s as u64).saturating_mul(1000));
            let label = label_part.trim();
            if label.is_empty() {
                pending_artist = None;
                pending_title = None;
            } else if let Some((a, t)) = label.split_once(" - ") {
                let a = a.trim();
                let t = t.trim();
                pending_artist = (!a.is_empty()).then(|| a.to_string());
                pending_title = (!t.is_empty()).then(|| t.to_string());
            } else {
                pending_artist = None;
                pending_title = Some(label.to_string());
            }
            continue;
        }
        if line.starts_with('#') {
            continue;
        }
        entries.push(PlaylistEntry {
            path: line.to_string(),
            title: pending_title.take(),
            artist: pending_artist.take(),
            duration_ms: pending_duration_ms.take(),
        });
    }

    entries
}

/// Export entries as a clean UTF-8 `#EXTM3U` (M3U8) playlist string.
pub fn export_m3u8(entries: &[PlaylistEntry]) -> String {
    let mut out = String::from("#EXTM3U\n");
    for entry in entries {
        let seconds = entry.duration_ms.map(|ms| (ms / 1000) as i64).unwrap_or(-1);
        let label = match (&entry.artist, &entry.title) {
            (Some(a), Some(t)) if !a.is_empty() && !t.is_empty() => format!("{a} - {t}"),
            (_, Some(t)) if !t.is_empty() => t.clone(),
            (Some(a), _) if !a.is_empty() => a.clone(),
            _ => entry.path.clone(),
        };
        out.push_str(&format!("#EXTINF:{seconds},{label}\n{}\n", entry.path));
    }
    out
}

/// Parse a PLS playlist (`File1=`, `Title1=`, `Length1=`).
pub fn parse_pls(content: &str) -> Vec<PlaylistEntry> {
    let mut files: HashMap<usize, String> = HashMap::new();
    let mut titles: HashMap<usize, String> = HashMap::new();
    let mut lengths: HashMap<usize, u64> = HashMap::new();

    for raw in content.trim_start_matches('\u{feff}').lines() {
        let line = raw.trim();
        let Some((k, v)) = line.split_once('=') else {
            continue;
        };
        let key = k.trim().to_ascii_lowercase();
        let val = v.trim();
        if let Some(idx) = key
            .strip_prefix("file")
            .and_then(|n| n.parse::<usize>().ok())
        {
            if !val.is_empty() {
                files.insert(idx, val.to_string());
            }
        } else if let Some(idx) = key
            .strip_prefix("title")
            .and_then(|n| n.parse::<usize>().ok())
        {
            if !val.is_empty() {
                titles.insert(idx, val.to_string());
            }
        } else if let Some(idx) = key
            .strip_prefix("length")
            .and_then(|n| n.parse::<usize>().ok())
        {
            if let Ok(sec) = val.parse::<i64>() {
                if sec >= 0 {
                    lengths.insert(idx, (sec as u64).saturating_mul(1000));
                }
            }
        }
    }

    let mut indices: Vec<usize> = files.keys().copied().collect();
    indices.sort_unstable();
    indices
        .into_iter()
        .map(|i| PlaylistEntry {
            path: files.remove(&i).unwrap_or_default(),
            title: titles.remove(&i),
            artist: None,
            duration_ms: lengths.remove(&i),
        })
        .collect()
}

/// Parse an XSPF XML playlist using lightweight tag extraction.
pub fn parse_xspf(content: &str) -> Vec<PlaylistEntry> {
    let mut entries = Vec::new();
    let mut cursor = content;

    while let Some(start) = find_tag_start(cursor, "track") {
        let after_open = &cursor[start..];
        let Some(end) = find_closing_tag(after_open, "track") else {
            break;
        };
        let block = &after_open[..end];
        if let Some(location) = extract_xml_tag(block, "location") {
            let duration_ms =
                extract_xml_tag(block, "duration").and_then(|d| d.parse::<u64>().ok());
            entries.push(PlaylistEntry {
                path: unescape_xml(&location),
                title: extract_xml_tag(block, "title").map(|s| unescape_xml(&s)),
                artist: extract_xml_tag(block, "creator").map(|s| unescape_xml(&s)),
                duration_ms,
            });
        }
        cursor = &after_open[end + "</track>".len()..];
    }

    entries
}

/// Parse a JSPF (JSON Shareable Playlist Format) document.
pub fn parse_jspf(content: &str) -> Result<Vec<PlaylistEntry>, String> {
    let root: Value = serde_json::from_str(content).map_err(|e| e.to_string())?;
    let tracks = root
        .get("playlist")
        .and_then(|p| p.get("track"))
        .and_then(Value::as_array)
        .ok_or_else(|| "Missing playlist.track array in JSPF".to_string())?;

    let mut entries = Vec::with_capacity(tracks.len());
    for item in tracks {
        let path = match item.get("location") {
            Some(Value::String(s)) => s.clone(),
            Some(Value::Array(arr)) => arr
                .first()
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_string(),
            _ => String::new(),
        };
        if path.is_empty() {
            continue;
        }
        entries.push(PlaylistEntry {
            path,
            title: item
                .get("title")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .map(ToOwned::to_owned),
            artist: item
                .get("creator")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .map(ToOwned::to_owned),
            duration_ms: item.get("duration").and_then(Value::as_u64),
        });
    }

    Ok(entries)
}

/// Parse a CUE sheet into tracks with exact `INDEX 01` millisecond boundaries.
/// Frames are converted at 75 frames per second (Red Book CD-DA standard).
pub fn parse_cue(content: &str) -> Vec<CueTrack> {
    let mut tracks: Vec<CueTrack> = Vec::new();
    let mut current_file = String::new();
    let mut album_performer: Option<String> = None;
    let mut current: Option<CueTrack> = None;

    for raw in content.trim_start_matches('\u{feff}').lines() {
        let line = raw.trim();
        if line.is_empty() {
            continue;
        }
        let upper = line.to_ascii_uppercase();
        if upper.starts_with("FILE ") {
            if let Some(t) = current.take() {
                tracks.push(t);
            }
            if let Some(name) = extract_cue_value(&line[5..]) {
                current_file = name;
            }
        } else if upper.starts_with("TRACK ") {
            if let Some(t) = current.take() {
                tracks.push(t);
            }
            let num = line[6..]
                .split_whitespace()
                .next()
                .and_then(|s| s.parse::<u32>().ok())
                .unwrap_or((tracks.len() + 1) as u32);
            current = Some(CueTrack {
                track_number: num,
                file: current_file.clone(),
                title: None,
                performer: album_performer.clone(),
                start_ms: 0,
                end_ms: None,
            });
        } else if upper.starts_with("TITLE ") {
            if let Some(val) = extract_cue_value(&line[6..]) {
                if let Some(t) = current.as_mut() {
                    t.title = Some(val);
                }
            }
        } else if upper.starts_with("PERFORMER ") {
            if let Some(val) = extract_cue_value(&line[10..]) {
                if let Some(t) = current.as_mut() {
                    t.performer = Some(val);
                } else {
                    album_performer = Some(val);
                }
            }
        } else if upper.starts_with("INDEX 01 ") {
            if let Some(ms) = parse_cue_timestamp(&line[9..]) {
                if let Some(t) = current.as_mut() {
                    t.start_ms = ms;
                }
            }
        }
    }

    if let Some(t) = current.take() {
        tracks.push(t);
    }

    for i in 0..tracks.len().saturating_sub(1) {
        if tracks[i].file == tracks[i + 1].file {
            tracks[i].end_ms = Some(tracks[i + 1].start_ms);
        }
    }

    tracks
}

/// Convert a CUE `MM:SS:FF` timestamp (75 frames/sec) into milliseconds.
pub fn parse_cue_timestamp(raw: &str) -> Option<u64> {
    let mut parts = raw.trim().split(':');
    let mins: u64 = parts.next()?.parse().ok()?;
    let secs: u64 = parts.next()?.parse().ok()?;
    let frames: u64 = parts.next()?.parse().ok()?;
    if secs >= 60 || frames >= 75 {
        return None;
    }
    let total_ms = (mins * 60 + secs) * 1000 + (frames * 1000) / 75;
    Some(total_ms)
}

const UNKNOWN_ARTIST: &str = "Unknown Artist";

const PROTECTED_ARTISTS: &[&str] = &[
    "Crosby, Stills, Nash & Young",
    "The Good, the Bad & the Queen",
    "King Gizzard & the Lizard Wizard",
    "Tom Petty & the Heartbreakers",
    "Nick Cave & the Bad Seeds",
    "Bob Marley & the Wailers",
    "Joan Jett & the Blackhearts",
    "Gladys Knight & the Pips",
    "Daryl Hall & John Oates",
    "Siouxsie & the Banshees",
    "Crosby, Stills & Nash",
    "Emerson, Lake & Palmer",
    "Macklemore & Ryan Lewis",
    "Prince & the Revolution",
    "Huey Lewis & the News",
    "Hootie & the Blowfish",
    "Sly & the Family Stone",
    "Blood, Sweat & Tears",
    "Peter, Paul & Mary",
    "Tyler, the Creator",
    "Earth, Wind & Fire",
    "Toots & the Maytals",
    "Angus & Julia Stone",
    "Up, Bustle & Out",
    "Simon & Garfunkel",
    "Belle & Sebastian",
    "Ike & Tina Turner",
    "Mumford & Sons",
    "Above & Beyond",
    "Chase & Status",
    "Brooks & Dunn",
    "Hall & Oates",
    "Tegan & Sara",
    "Sonny & Cher",
    "Kool & the Gang",
    "Iron & Wine",
    "Oh, Sleeper",
    "Now, Now",
    "M/A/R/R/S",
    "S/S/S",
    "AC/DC",
];

/// Split a raw artist credit string into deduplicated artist names while
/// preserving known multi-word/delimited band names.
pub fn split_artists(raw: &str) -> Vec<String> {
    let text = raw.trim();
    if text.is_empty() {
        return vec![UNKNOWN_ARTIST.to_string()];
    }

    let lower = text.to_lowercase();
    let mut protected = vec![false; text.len()];
    for name in PROTECTED_ARTISTS {
        let needle = name.to_lowercase();
        let mut search_from = 0;
        while let Some(pos) = lower[search_from..].find(&needle) {
            let start = search_from + pos;
            let end = start + needle.len();
            let left_ok = lower[..start]
                .chars()
                .next_back()
                .is_none_or(|c| !c.is_alphanumeric());
            let right_ok = lower[end..]
                .chars()
                .next()
                .is_none_or(|c| !c.is_alphanumeric());
            if left_ok && right_ok && end <= protected.len() {
                for flag in &mut protected[start..end] {
                    *flag = true;
                }
            }
            search_from = start + needle.len().max(1);
        }
    }

    let mut result = Vec::new();
    let mut seen = HashSet::new();
    let mut seg_start = 0;
    let bytes = text.as_bytes();
    let mut i = 0;

    while i < bytes.len() {
        if protected.get(i).copied().unwrap_or(false) {
            i += 1;
            continue;
        }
        if let Some(delim_len) = match_artist_delimiter(text, i) {
            push_unique_artist(&text[seg_start..i], &mut result, &mut seen);
            i += delim_len;
            seg_start = i;
            continue;
        }
        let ch_len = text[i..].chars().next().map_or(1, char::len_utf8);
        i += ch_len;
    }
    push_unique_artist(&text[seg_start..], &mut result, &mut seen);

    if result.is_empty() {
        vec![UNKNOWN_ARTIST.to_string()]
    } else {
        result
    }
}

fn match_artist_delimiter(text: &str, pos: usize) -> Option<usize> {
    let rest = &text[pos..];
    let first = rest.as_bytes().first()?;

    if matches!(first, b';' | b'/' | b'&') {
        return Some(1);
    }
    if *first == b',' {
        let after = rest[1..].trim_start().to_ascii_lowercase();
        let is_suffix = ["jr", "sr", "inc", "ltd"].iter().any(|suf| {
            after
                .strip_prefix(suf)
                .is_some_and(|rem| rem.chars().next().is_none_or(|c| !c.is_alphanumeric()))
        });
        return if is_suffix { None } else { Some(1) };
    }

    let prev_is_boundary = text[..pos]
        .chars()
        .next_back()
        .is_none_or(|c| c.is_whitespace() || c == '(' || c == '[');
    if !prev_is_boundary {
        return None;
    }

    for kw in ["featuring", "feat.", "ft.", "feat", "ft", "x"] {
        if rest.len() >= kw.len() && rest[..kw.len()].eq_ignore_ascii_case(kw) {
            let after = &rest[kw.len()..];
            let next_ok = if kw.ends_with('.') {
                after.chars().next().is_none_or(char::is_whitespace)
            } else {
                after
                    .chars()
                    .next()
                    .is_none_or(|c| c.is_whitespace() || c == ')' || c == ']')
            };
            if next_ok {
                return Some(kw.len());
            }
        }
    }

    None
}

fn push_unique_artist(raw: &str, out: &mut Vec<String>, seen: &mut HashSet<String>) {
    let cleaned = raw
        .trim()
        .trim_matches(|c: char| matches!(c, '(' | ')' | '[' | ']'))
        .trim();
    if cleaned.is_empty() {
        return;
    }
    if seen.insert(cleaned.to_lowercase()) {
        out.push(cleaned.to_string());
    }
}

/// Edition noise tokens that are safe to strip without merging distinct performances.
const EDITION_NOISE_KEYWORDS: &[&str] = &[
    "remaster",
    "single",
    "album version",
    "radio edit",
    "bonus track",
    "bonus",
    "deluxe",
    "expanded",
    "explicit",
    "clean",
    "mono",
    "stereo",
    "anniversary",
    "edition",
];

/// Meaningful qualifiers that must be preserved so distinct versions stay separate.
const PRESERVED_QUALIFIERS: &[&str] = &[
    "live",
    "acoustic",
    "remix",
    "instrumental",
    "rock version",
    "demo",
    "unplugged",
    "karaoke",
];

/// Build an edition-safe canonical matching key `"<artist>::<title>"`.
/// Strips edition noise (e.g. `(Remastered 2020)`, `[Deluxe]`) while preserving
/// meaningful qualifiers (`live`, `acoustic`, `remix`, `instrumental`, `rock version`).
pub fn canonical_song_key(title: &str, artist: &str) -> String {
    format!(
        "{}::{}",
        normalize_song_part(artist),
        normalize_song_part(title)
    )
}

fn normalize_song_part(raw: &str) -> String {
    let mut stripped = String::with_capacity(raw.len());
    let chars: Vec<char> = raw.chars().collect();
    let mut i = 0;

    while i < chars.len() {
        let ch = chars[i];
        if ch == '(' || ch == '[' {
            let closer = if ch == '(' { ')' } else { ']' };
            if let Some(rel_end) = chars[i + 1..].iter().position(|&c| c == closer) {
                let inner: String = chars[i + 1..i + 1 + rel_end].iter().collect();
                let inner_low = inner.to_lowercase();
                let keep = PRESERVED_QUALIFIERS.iter().any(|q| inner_low.contains(q));
                let is_noise = EDITION_NOISE_KEYWORDS.iter().any(|k| inner_low.contains(k));
                if is_noise && !keep {
                    stripped.push(' ');
                    i += rel_end + 2;
                    continue;
                }
            }
        }
        stripped.push(ch);
        i += 1;
    }

    let mut out = String::with_capacity(stripped.len());
    let mut last_space = true;
    for c in stripped.chars().flat_map(char::to_lowercase) {
        if c.is_alphanumeric() {
            out.push(c);
            last_space = false;
        } else if !last_space {
            out.push(' ');
            last_space = true;
        }
    }
    out.trim().to_string()
}

/// Group songs sharing the same edition-safe canonical key (only groups with 2+ tracks).
pub fn find_duplicate_groups(tracks: &[SongIdentity]) -> Vec<DuplicateGroup> {
    let mut buckets: HashMap<String, Vec<String>> = HashMap::new();
    let mut order: Vec<String> = Vec::new();

    for track in tracks {
        let key = canonical_song_key(&track.title, &track.artist);
        if key == "::" {
            continue;
        }
        let entry = buckets.entry(key.clone()).or_insert_with(|| {
            order.push(key);
            Vec::new()
        });
        entry.push(track.id.clone());
    }

    order
        .into_iter()
        .filter_map(|key| {
            let ids = buckets.remove(&key)?;
            (ids.len() >= 2).then_some(DuplicateGroup {
                canonical_key: key,
                track_ids: ids,
            })
        })
        .collect()
}

/// Parse a Spotify, Apple Music, Qobuz, Deezer, or YouTube Music playlist URL
/// using pure string parsing (no regex crate).
pub fn parse_playlist_link(raw: &str) -> Option<ParsedPlaylistLink> {
    let text = raw.trim();
    if text.is_empty() || text.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return None;
    }

    let rest = text
        .strip_prefix("https://")
        .or_else(|| text.strip_prefix("http://"))?;

    let idx = rest.find('/')?;
    let (authority, path_and_query) = (&rest[..idx], &rest[idx..]);

    if authority.contains('@') {
        return None;
    }
    let host = authority
        .split(':')
        .next()
        .unwrap_or(authority)
        .to_ascii_lowercase();

    let (raw_path, raw_query) = match path_and_query.split_once('#') {
        Some((before_hash, _)) => before_hash,
        None => path_and_query,
    }
    .split_once('?')
    .map_or_else(
        || {
            let no_hash = path_and_query
                .split_once('#')
                .map_or(path_and_query, |(b, _)| b);
            (no_hash, None)
        },
        |(p, q)| (p, Some(q)),
    );

    let segments: Vec<&str> = raw_path
        .trim_matches('/')
        .split('/')
        .filter(|s| !s.is_empty())
        .collect();
    if segments.iter().any(|&s| s == "." || s == "..") {
        return None;
    }

    match host.as_str() {
        "open.spotify.com" | "play.spotify.com" => parse_spotify(&segments),
        "music.apple.com" | "embed.music.apple.com" => parse_apple_music(&segments),
        "open.qobuz.com" | "play.qobuz.com" | "www.qobuz.com" | "qobuz.com" => {
            parse_qobuz(&segments)
        }
        "deezer.com" | "www.deezer.com" => parse_deezer(&segments),
        "music.youtube.com" => parse_youtube_music(&segments, raw_query),
        _ => None,
    }
}

fn parse_spotify(segments: &[&str]) -> Option<ParsedPlaylistLink> {
    let id = match segments {
        [p, id] if p.eq_ignore_ascii_case("playlist") => *id,
        [prefix, p, id]
            if p.eq_ignore_ascii_case("playlist")
                && (prefix.eq_ignore_ascii_case("embed") || is_spotify_intl(prefix)) =>
        {
            *id
        }
        [u, _, p, id] if u.eq_ignore_ascii_case("user") && p.eq_ignore_ascii_case("playlist") => {
            *id
        }
        _ => return None,
    };
    if id.is_empty() || !id.bytes().all(|b| b.is_ascii_alphanumeric()) {
        return None;
    }
    Some(ParsedPlaylistLink {
        provider: PlaylistProvider::Spotify,
        playlist_id: id.to_string(),
        normalized_url: format!("https://open.spotify.com/playlist/{id}"),
    })
}

fn parse_apple_music(segments: &[&str]) -> Option<ParsedPlaylistLink> {
    let (storefront, id) = match segments {
        [p, id] if p.eq_ignore_ascii_case("playlist") => (None, *id),
        [p, _, id] if p.eq_ignore_ascii_case("playlist") => (None, *id),
        [sf, p, id] if is_two_letter_alpha(sf) && p.eq_ignore_ascii_case("playlist") => {
            (Some(sf.to_ascii_lowercase()), *id)
        }
        [sf, p, _, id] if is_two_letter_alpha(sf) && p.eq_ignore_ascii_case("playlist") => {
            (Some(sf.to_ascii_lowercase()), *id)
        }
        _ => return None,
    };
    if id.len() < 4
        || !id[..3].eq_ignore_ascii_case("pl.")
        || !id[3..]
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'_' || b == b'-')
    {
        return None;
    }
    let normalized_url = match storefront {
        Some(sf) => format!("https://music.apple.com/{sf}/playlist/{id}"),
        None => format!("https://music.apple.com/playlist/{id}"),
    };
    Some(ParsedPlaylistLink {
        provider: PlaylistProvider::AppleMusic,
        playlist_id: id.to_string(),
        normalized_url,
    })
}

fn parse_qobuz(segments: &[&str]) -> Option<ParsedPlaylistLink> {
    let id = match segments {
        [p, id] if p.eq_ignore_ascii_case("playlist") => *id,
        [loc, p, id] if is_locale(loc) && p.eq_ignore_ascii_case("playlist") => *id,
        [loc, p, _, id] if is_locale(loc) && p.eq_ignore_ascii_case("playlist") => *id,
        _ => return None,
    };
    if id.is_empty() || !id.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    Some(ParsedPlaylistLink {
        provider: PlaylistProvider::Qobuz,
        playlist_id: id.to_string(),
        normalized_url: format!("https://open.qobuz.com/playlist/{id}"),
    })
}

fn parse_deezer(segments: &[&str]) -> Option<ParsedPlaylistLink> {
    let id = match segments {
        [p, id] if p.eq_ignore_ascii_case("playlist") => *id,
        [loc, p, id] if is_locale(loc) && p.eq_ignore_ascii_case("playlist") => *id,
        _ => return None,
    };
    if id.is_empty() || !id.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    Some(ParsedPlaylistLink {
        provider: PlaylistProvider::Deezer,
        playlist_id: id.to_string(),
        normalized_url: format!("https://www.deezer.com/playlist/{id}"),
    })
}

fn parse_youtube_music(segments: &[&str], query: Option<&str>) -> Option<ParsedPlaylistLink> {
    if segments.len() != 1 || !segments[0].eq_ignore_ascii_case("playlist") {
        return None;
    }
    let q = query?;
    let mut list_id: Option<&str> = None;
    for pair in q.split('&') {
        if let Some((k, v)) = pair.split_once('=') {
            if k == "list" && !v.is_empty() {
                if list_id.is_some() && list_id != Some(v) {
                    return None;
                }
                list_id = Some(v);
            }
        }
    }
    let id = list_id?;
    if id.len() < 2
        || !id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
    {
        return None;
    }
    Some(ParsedPlaylistLink {
        provider: PlaylistProvider::YouTubeMusic,
        playlist_id: id.to_string(),
        normalized_url: format!("https://music.youtube.com/playlist?list={id}"),
    })
}

fn is_two_letter_alpha(s: &str) -> bool {
    s.len() == 2 && s.bytes().all(|b| b.is_ascii_alphabetic())
}

fn is_locale(s: &str) -> bool {
    if is_two_letter_alpha(s) {
        return true;
    }
    matches!(s.split_once('-'), Some((a, b)) if is_two_letter_alpha(a) && is_two_letter_alpha(b))
}

fn is_spotify_intl(s: &str) -> bool {
    s.len() >= 7 && s[..5].eq_ignore_ascii_case("intl-") && is_locale(&s[5..])
}

fn extract_cue_value(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if let Some(rest) = trimmed.strip_prefix('"') {
        let end = rest.find('"')?;
        Some(rest[..end].to_string())
    } else {
        trimmed.split_whitespace().next().map(ToOwned::to_owned)
    }
}

fn find_tag_start(haystack: &str, tag: &str) -> Option<usize> {
    let pattern = format!("<{tag}");
    let mut offset = 0;
    while let Some(pos) = haystack[offset..].find(&pattern) {
        let abs = offset + pos;
        let after = haystack[abs + pattern.len()..].chars().next();
        if matches!(after, Some('>') | Some(' ') | Some('\n') | Some('\t')) {
            return Some(abs);
        }
        offset = abs + pattern.len();
    }
    None
}

fn find_closing_tag(haystack: &str, tag: &str) -> Option<usize> {
    haystack.find(&format!("</{tag}>"))
}

fn extract_xml_tag(block: &str, tag: &str) -> Option<String> {
    let open = format!("<{tag}>");
    let close = format!("</{tag}>");
    let start = block.find(&open)? + open.len();
    let end = block[start..].find(&close)? + start;
    let value = block[start..end].trim();
    (!value.is_empty()).then(|| value.to_string())
}

fn unescape_xml(raw: &str) -> String {
    raw.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_and_exports_m3u8() {
        let m3u = "#EXTM3U\n#EXTINF:245,Daft Punk - Voyager\n/music/voyager.flac\n#EXTINF:-1,Solo Track\nhttps://example.com/stream.flac\n";
        let entries = parse_m3u(m3u);
        assert_eq!(entries.len(), 2);
        assert_eq!(entries[0].artist.as_deref(), Some("Daft Punk"));
        assert_eq!(entries[0].title.as_deref(), Some("Voyager"));
        assert_eq!(entries[0].duration_ms, Some(245_000));
        assert_eq!(entries[1].duration_ms, None);
        let exported = export_m3u8(&entries);
        assert!(exported.starts_with("#EXTM3U\n"));
        assert!(exported.contains("#EXTINF:245,Daft Punk - Voyager\n/music/voyager.flac\n"));
    }

    #[test]
    fn parses_pls_playlist() {
        let pls = "[playlist]\nFile2=/b.flac\nTitle2=Second\nLength2=120\nFile1=/a.flac\nTitle1=First\nLength1=-1\nNumberOfEntries=2\n";
        let entries = parse_pls(pls);
        assert_eq!(entries.len(), 2);
        assert_eq!(entries[0].path, "/a.flac");
        assert_eq!(entries[0].duration_ms, None);
        assert_eq!(entries[1].path, "/b.flac");
        assert_eq!(entries[1].title.as_deref(), Some("Second"));
        assert_eq!(entries[1].duration_ms, Some(120_000));
    }

    #[test]
    fn parses_xspf_playlist() {
        let xml = r#"<playlist><trackList><track><location>file:///song%201.flac</location><title>One &amp; Two</title><creator>Artist</creator><duration>180000</duration></track></trackList></playlist>"#;
        let entries = parse_xspf(xml);
        assert_eq!(entries.len(), 1);
        assert_eq!(entries[0].title.as_deref(), Some("One & Two"));
        assert_eq!(entries[0].artist.as_deref(), Some("Artist"));
        assert_eq!(entries[0].duration_ms, Some(180_000));
    }

    #[test]
    fn parses_jspf_playlist() {
        let json = r#"{"playlist":{"track":[{"location":["/x.flac"],"title":"X","creator":"Y","duration":90000}]}}"#;
        let entries = parse_jspf(json).expect("valid jspf");
        assert_eq!(entries.len(), 1);
        assert_eq!(entries[0].path, "/x.flac");
        assert_eq!(entries[0].title.as_deref(), Some("X"));
        assert_eq!(entries[0].artist.as_deref(), Some("Y"));
        assert_eq!(entries[0].duration_ms, Some(90_000));
    }

    #[test]
    fn parses_cue_sheet_boundaries() {
        let cue = r#"
PERFORMER "Various"
FILE "album.flac" WAVE
  TRACK 01 AUDIO
    TITLE "Intro"
    INDEX 01 00:00:00
  TRACK 02 AUDIO
    TITLE "Main"
    PERFORMER "Solo"
    INDEX 01 01:30:30
"#;
        let tracks = parse_cue(cue);
        assert_eq!(tracks.len(), 2);
        assert_eq!(tracks[0].start_ms, 0);
        assert_eq!(tracks[0].end_ms, Some(90_400));
        assert_eq!(tracks[1].start_ms, 90_400);
        assert_eq!(tracks[1].end_ms, None);
        assert_eq!(tracks[1].performer.as_deref(), Some("Solo"));
    }

    #[test]
    fn splits_artists_with_protected_names() {
        assert_eq!(
            split_artists("Simon & Garfunkel"),
            vec!["Simon & Garfunkel"]
        );
        assert_eq!(split_artists("AC/DC"), vec!["AC/DC"]);
        assert_eq!(
            split_artists("Earth, Wind & Fire; Tyler, The Creator"),
            vec!["Earth, Wind & Fire", "Tyler, The Creator"]
        );
        assert_eq!(
            split_artists("Artist A feat. Artist B & Artist C"),
            vec!["Artist A", "Artist B", "Artist C"]
        );
    }

    #[test]
    fn canonical_song_matcher_preserves_meaningful_qualifiers() {
        let k_orig = canonical_song_key("Dreams", "Fleetwood Mac");
        let k_remaster = canonical_song_key("Dreams (2004 Remaster)", "Fleetwood Mac");
        let k_live = canonical_song_key("Dreams (Live)", "Fleetwood Mac");
        let k_acoustic = canonical_song_key("Dreams [Acoustic]", "Fleetwood Mac");
        assert_eq!(k_orig, k_remaster);
        assert_ne!(k_orig, k_live);
        assert_ne!(k_orig, k_acoustic);

        let groups = find_duplicate_groups(&[
            SongIdentity {
                id: "1".into(),
                title: "Dreams".into(),
                artist: "Fleetwood Mac".into(),
            },
            SongIdentity {
                id: "2".into(),
                title: "Dreams (Deluxe Remaster)".into(),
                artist: "Fleetwood Mac".into(),
            },
            SongIdentity {
                id: "3".into(),
                title: "Dreams (Live)".into(),
                artist: "Fleetwood Mac".into(),
            },
        ]);
        assert_eq!(groups.len(), 1);
        assert_eq!(groups[0].track_ids, vec!["1", "2"]);
    }

    #[test]
    fn parses_supported_playlist_links() {
        let sp =
            parse_playlist_link("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=1")
                .unwrap();
        assert_eq!(sp.provider, PlaylistProvider::Spotify);
        assert_eq!(sp.playlist_id, "37i9dQZF1DXcBWIGoYBM5M");

        let am = parse_playlist_link("https://music.apple.com/us/playlist/favorites/pl.u-abc123")
            .unwrap();
        assert_eq!(am.provider, PlaylistProvider::AppleMusic);
        assert_eq!(am.playlist_id, "pl.u-abc123");

        let qb = parse_playlist_link("https://open.qobuz.com/playlist/123456").unwrap();
        assert_eq!(qb.provider, PlaylistProvider::Qobuz);

        let dz = parse_playlist_link("https://www.deezer.com/en/playlist/987654").unwrap();
        assert_eq!(dz.provider, PlaylistProvider::Deezer);

        let yt =
            parse_playlist_link("https://music.youtube.com/playlist?list=PL12345_abc").unwrap();
        assert_eq!(yt.provider, PlaylistProvider::YouTubeMusic);

        assert!(parse_playlist_link("https://example.com/playlist/1").is_none());
    }
}
