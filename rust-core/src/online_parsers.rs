//! Pure cross-platform parsers and payload builders for online music integrations:
//! - YouTube Music InnerTube (FIPS 180-4 SHA-1, `SAPISIDHASH`, cookie parsing,
//!   request body builders, and resilient shelf/track JSON extraction)
//! - Spotify Web API paginated playlist track JSON parser
//! - ListenBrainz API v1 scrobble payload builder (`playing_now`, `single`, `import`)
//! - Opt-in deterministic AI-music explicit-label filter with artist allowlist

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

// ============================================================================
// 1. Pure-Rust SHA-1 (FIPS 180-4) & YouTube Music InnerTube Helpers
// ============================================================================

/// Default InnerTube `WEB_REMIX` client version used when none is supplied.
pub const DEFAULT_INNERTUBE_CLIENT_VERSION: &str = "1.20250101.01.00";

/// Default YouTube Music origin for `SAPISIDHASH`.
pub const DEFAULT_YTM_ORIGIN: &str = "https://music.youtube.com";

/// Computes a raw 20-byte SHA-1 digest per FIPS 180-4.
pub fn sha1_bytes(input: &[u8]) -> [u8; 20] {
    let mut h0: u32 = 0x6745_2301;
    let mut h1: u32 = 0xEFCD_AB89;
    let mut h2: u32 = 0x98BA_DCFE;
    let mut h3: u32 = 0x1032_5476;
    let mut h4: u32 = 0xC3D2_E1F0;

    let bit_len = (input.len() as u64).wrapping_mul(8);
    let mut msg = Vec::with_capacity(input.len() + 72);
    msg.extend_from_slice(input);
    msg.push(0x80);
    while (msg.len() % 64) != 56 {
        msg.push(0x00);
    }
    msg.extend_from_slice(&bit_len.to_be_bytes());

    let mut w = [0u32; 80];
    for chunk in msg.as_chunks::<64>().0 {
        for (i, word) in chunk.as_chunks::<4>().0.iter().enumerate() {
            w[i] = u32::from_be_bytes([word[0], word[1], word[2], word[3]]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }

        let mut a = h0;
        let mut b = h1;
        let mut c = h2;
        let mut d = h3;
        let mut e = h4;

        for (i, &wi) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | ((!b) & d), 0x5A82_7999u32),
                20..=39 => (b ^ c ^ d, 0x6ED9_EBA1u32),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8F1B_BCDCu32),
                _ => (b ^ c ^ d, 0xCA62_C1D6u32),
            };
            let temp = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = temp;
        }

        h0 = h0.wrapping_add(a);
        h1 = h1.wrapping_add(b);
        h2 = h2.wrapping_add(c);
        h3 = h3.wrapping_add(d);
        h4 = h4.wrapping_add(e);
    }

    let mut out = [0u8; 20];
    out[0..4].copy_from_slice(&h0.to_be_bytes());
    out[4..8].copy_from_slice(&h1.to_be_bytes());
    out[8..12].copy_from_slice(&h2.to_be_bytes());
    out[12..16].copy_from_slice(&h3.to_be_bytes());
    out[16..20].copy_from_slice(&h4.to_be_bytes());
    out
}

/// Computes a lowercase hexadecimal SHA-1 digest per FIPS 180-4.
pub fn sha1_hex(input: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let digest = sha1_bytes(input);
    let mut out = String::with_capacity(40);
    for byte in digest {
        out.push(HEX[(byte >> 4) as usize] as char);
        out.push(HEX[(byte & 0x0f) as usize] as char);
    }
    out
}

/// Computes the YouTube InnerTube `Authorization` header value:
/// `SAPISIDHASH <timestamp_sec>_<sha1("<timestamp_sec> <sapisid> <origin>")>`.
pub fn compute_sapisidhash(timestamp_sec: u64, sapisid: &str, origin: &str) -> String {
    let payload = format!("{timestamp_sec} {sapisid} {origin}");
    let digest = sha1_hex(payload.as_bytes());
    format!("SAPISIDHASH {timestamp_sec}_{digest}")
}

/// Parses an HTTP `Cookie` header (`k1=v1; k2=v2`) into ordered `(name, value)` pairs
/// without discarding embedded `=` characters inside cookie values.
pub fn innertube_parse_cookie_header(cookie_header: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    for segment in cookie_header.split(';') {
        let trimmed = segment.trim();
        if let Some(eq_idx) = trimmed.find('=') {
            let name = trimmed[..eq_idx].trim();
            let mut value = trimmed[eq_idx + 1..].trim();
            if value.len() >= 2 && value.starts_with('"') && value.ends_with('"') {
                value = &value[1..value.len() - 1];
            }
            if !name.is_empty() && !value.is_empty() {
                if let Some(existing) = out.iter_mut().find(|(k, _)| k == name) {
                    existing.1 = value.to_string();
                } else {
                    out.push((name.to_string(), value.to_string()));
                }
            }
        }
    }
    out
}

/// Extracts `SAPISID` from a `Cookie` header, falling back to `__Secure-3PAPISID`
/// and `__Secure-1PAPISID`.
pub fn innertube_extract_sapisid(cookie_header: &str) -> Option<String> {
    let cookies = innertube_parse_cookie_header(cookie_header);
    for key in ["SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID"] {
        if let Some((_, val)) = cookies.iter().find(|(k, _)| k == key) {
            if !val.trim().is_empty() {
                return Some(val.clone());
            }
        }
    }
    None
}

fn innertube_context(client_version: &str) -> Value {
    let version = if client_version.trim().is_empty() {
        DEFAULT_INNERTUBE_CLIENT_VERSION
    } else {
        client_version.trim()
    };
    json!({
        "client": {
            "clientName": "WEB_REMIX",
            "clientVersion": version,
            "hl": "en",
            "gl": "US"
        }
    })
}

/// Builds a generic InnerTube `browse` JSON request body.
pub fn innertube_browse_body(
    browse_id: &str,
    continuation: Option<&str>,
    client_version: &str,
) -> String {
    let mut body = serde_json::Map::new();
    body.insert("context".to_string(), innertube_context(client_version));
    if let Some(cont) = continuation.filter(|s| !s.trim().is_empty()) {
        body.insert("continuation".to_string(), Value::String(cont.to_string()));
    } else {
        body.insert("browseId".to_string(), Value::String(browse_id.to_string()));
    }
    Value::Object(body).to_string()
}

/// Builds an InnerTube `browse` request body for `FEmusic_home`.
pub fn innertube_home_body(client_version: &str) -> String {
    innertube_browse_body("FEmusic_home", None, client_version)
}

/// Builds an InnerTube `browse` request body for `FEmusic_listening_overview`.
pub fn innertube_listening_overview_body(client_version: &str) -> String {
    innertube_browse_body("FEmusic_listening_overview", None, client_version)
}

/// Builds an InnerTube `search` JSON request body.
pub fn innertube_search_body(query: &str, params: Option<&str>, client_version: &str) -> String {
    let mut body = serde_json::Map::new();
    body.insert("context".to_string(), innertube_context(client_version));
    body.insert("query".to_string(), Value::String(query.to_string()));
    if let Some(p) = params.filter(|s| !s.trim().is_empty()) {
        body.insert("params".to_string(), Value::String(p.to_string()));
    }
    Value::Object(body).to_string()
}

/// Builds an InnerTube `next` JSON request body for queue/radio continuation.
pub fn innertube_next_body(
    video_id: &str,
    playlist_id: Option<&str>,
    client_version: &str,
) -> String {
    let mut body = serde_json::Map::new();
    body.insert("context".to_string(), innertube_context(client_version));
    body.insert("videoId".to_string(), Value::String(video_id.to_string()));
    if let Some(pl) = playlist_id.filter(|s| !s.trim().is_empty()) {
        body.insert("playlistId".to_string(), Value::String(pl.to_string()));
    }
    Value::Object(body).to_string()
}

/// Parsed track metadata extracted from an InnerTube shelf/list JSON response.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct InnerTubeTrack {
    pub video_id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: Option<u64>,
    pub thumbnail_url: Option<String>,
}

/// Extracts `(video_id, title, artist, album, duration_ms, thumbnail_url)` records
/// from an InnerTube `browse`/`search`/`next` JSON response by resiliently scanning
/// `musicResponsiveListItemRenderer` and `musicTwoRowItemRenderer` nodes.
pub fn innertube_parse_shelves(json_str: &str) -> Result<Vec<InnerTubeTrack>, String> {
    let root: Value = serde_json::from_str(json_str).map_err(|e| format!("invalid JSON: {e}"))?;
    let mut out = Vec::new();
    collect_innertube_tracks(&root, &mut out);
    Ok(out)
}

fn collect_innertube_tracks(node: &Value, out: &mut Vec<InnerTubeTrack>) {
    match node {
        Value::Object(map) => {
            if let Some(renderer) = map.get("musicResponsiveListItemRenderer") {
                if let Some(track) = parse_responsive_list_item(renderer) {
                    out.push(track);
                }
                return;
            }
            if let Some(renderer) = map.get("musicTwoRowItemRenderer") {
                if let Some(track) = parse_two_row_item(renderer) {
                    out.push(track);
                }
                return;
            }
            for v in map.values() {
                collect_innertube_tracks(v, out);
            }
        }
        Value::Array(arr) => {
            for item in arr {
                collect_innertube_tracks(item, out);
            }
        }
        _ => {}
    }
}

fn parse_responsive_list_item(node: &Value) -> Option<InnerTubeTrack> {
    let video_id = node
        .pointer("/playlistItemData/videoId")
        .and_then(Value::as_str)
        .or_else(|| {
            node.pointer("/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint/videoId")
                .and_then(Value::as_str)
        })
        .or_else(|| {
            node.pointer("/navigationEndpoint/watchEndpoint/videoId")
                .and_then(Value::as_str)
        })?
        .trim()
        .to_string();
    if video_id.is_empty() {
        return None;
    }

    let cols = node.get("flexColumns").and_then(Value::as_array)?;
    let title = cols
        .first()
        .and_then(|c| c.pointer("/musicResponsiveListItemFlexColumnRenderer/text"))
        .map(extract_runs_text)
        .unwrap_or_default();
    if title.is_empty() {
        return None;
    }

    let mut artist = String::new();
    let mut album = String::new();
    let mut duration_ms = None;

    if let Some(meta_runs) = cols
        .get(1)
        .and_then(|c| c.pointer("/musicResponsiveListItemFlexColumnRenderer/text/runs"))
        .and_then(Value::as_array)
    {
        let parts: Vec<&str> = meta_runs
            .iter()
            .filter_map(|r| r.get("text").and_then(Value::as_str))
            .map(str::trim)
            .filter(|s| !s.is_empty() && *s != "•" && *s != "·" && *s != "&")
            .collect();
        for part in parts {
            if let Some(ms) = parse_duration_text_ms(part) {
                duration_ms = Some(ms);
            } else if artist.is_empty() {
                artist = part.to_string();
            } else if album.is_empty() {
                album = part.to_string();
            }
        }
    }

    if duration_ms.is_none() {
        if let Some(fixed_cols) = node.get("fixedColumns").and_then(Value::as_array) {
            for col in fixed_cols {
                let text = col
                    .pointer("/musicResponsiveListItemFixedColumnRenderer/text")
                    .map(extract_runs_text)
                    .unwrap_or_default();
                if let Some(ms) = parse_duration_text_ms(&text) {
                    duration_ms = Some(ms);
                    break;
                }
            }
        }
    }

    let thumbnail_url = extract_best_thumbnail(
        node.pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails"),
    );

    Some(InnerTubeTrack {
        video_id,
        title,
        artist,
        album,
        duration_ms,
        thumbnail_url,
    })
}

fn parse_two_row_item(node: &Value) -> Option<InnerTubeTrack> {
    let video_id = node
        .pointer("/navigationEndpoint/watchEndpoint/videoId")
        .and_then(Value::as_str)?
        .trim()
        .to_string();
    if video_id.is_empty() {
        return None;
    }

    let title = node.get("title").map(extract_runs_text).unwrap_or_default();
    if title.is_empty() {
        return None;
    }

    let subtitle_text = node
        .get("subtitle")
        .map(extract_runs_text)
        .unwrap_or_default();
    let mut artist = String::new();
    let mut album = String::new();
    let mut duration_ms = None;

    for raw in subtitle_text.split(['•', '·']) {
        let part = raw.trim();
        if part.is_empty() {
            continue;
        }
        if let Some(ms) = parse_duration_text_ms(part) {
            duration_ms = Some(ms);
        } else if artist.is_empty() {
            artist = part.to_string();
        } else if album.is_empty() {
            album = part.to_string();
        }
    }

    let thumbnail_url = extract_best_thumbnail(
        node.pointer("/thumbnailRenderer/musicThumbnailRenderer/thumbnail/thumbnails"),
    );

    Some(InnerTubeTrack {
        video_id,
        title,
        artist,
        album,
        duration_ms,
        thumbnail_url,
    })
}

fn extract_runs_text(node: &Value) -> String {
    if let Some(s) = node.get("simpleText").and_then(Value::as_str) {
        return s.trim().to_string();
    }
    if let Some(runs) = node.get("runs").and_then(Value::as_array) {
        let mut buf = String::new();
        for run in runs {
            if let Some(t) = run.get("text").and_then(Value::as_str) {
                buf.push_str(t);
            }
        }
        return buf.trim().to_string();
    }
    String::new()
}

fn extract_best_thumbnail(thumbs: Option<&Value>) -> Option<String> {
    let arr = thumbs?.as_array()?;
    arr.iter()
        .rev()
        .filter_map(|t| t.get("url").and_then(Value::as_str))
        .map(str::trim)
        .find(|u| !u.is_empty())
        .map(ToString::to_string)
}

fn parse_duration_text_ms(text: &str) -> Option<u64> {
    let t = text.trim();
    if t.is_empty() || !t.contains(':') {
        return None;
    }
    let parts: Vec<&str> = t.split(':').collect();
    if parts.len() != 2 && parts.len() != 3 {
        return None;
    }
    let mut total_sec: u64 = 0;
    for part in parts {
        let n: u64 = part.trim().parse().ok()?;
        total_sec = total_sec.checked_mul(60)?.checked_add(n)?;
    }
    total_sec.checked_mul(1000)
}

// ============================================================================
// 2. Spotify Web API Playlist Track JSON Parser
// ============================================================================

/// Structured track record parsed from a Spotify Web API playlist items response.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SpotifyTrackRecord {
    pub spotify_id: String,
    pub title: String,
    pub artists: Vec<String>,
    pub album: String,
    pub duration_ms: u64,
    pub isrc: Option<String>,
    pub cover_url: Option<String>,
}

/// A single page of Spotify playlist tracks with pagination metadata.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SpotifyPlaylistPage {
    pub items: Vec<SpotifyTrackRecord>,
    pub next_page_url: Option<String>,
    pub total: Option<u64>,
}

/// Parses a Spotify Web API playlist items JSON payload into structured track records
/// along with `next_page_url` for pagination.
pub fn parse_spotify_playlist_tracks(json_str: &str) -> Result<SpotifyPlaylistPage, String> {
    let root: Value = serde_json::from_str(json_str).map_err(|e| format!("invalid JSON: {e}"))?;
    let next_page_url = root
        .get("next")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToString::to_string);
    let total = root.get("total").and_then(Value::as_u64);

    let mut items = Vec::new();
    if let Some(arr) = root.get("items").and_then(Value::as_array) {
        for entry in arr {
            let track = entry.get("track").unwrap_or(entry);
            if track.is_null() {
                continue;
            }
            let spotify_id = track
                .get("id")
                .and_then(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty());
            let title = track
                .get("name")
                .and_then(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty());
            let (Some(spotify_id), Some(title)) = (spotify_id, title) else {
                continue;
            };

            let artists = track
                .get("artists")
                .and_then(Value::as_array)
                .map(|list| {
                    list.iter()
                        .filter_map(|a| a.get("name").and_then(Value::as_str))
                        .map(str::trim)
                        .filter(|s| !s.is_empty())
                        .map(ToString::to_string)
                        .collect()
                })
                .unwrap_or_default();

            let album = track
                .pointer("/album/name")
                .and_then(Value::as_str)
                .map(str::trim)
                .unwrap_or("")
                .to_string();

            let duration_ms = track
                .get("duration_ms")
                .and_then(Value::as_u64)
                .unwrap_or(0);

            let isrc = track
                .pointer("/external_ids/isrc")
                .and_then(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToString::to_string);

            let cover_url = track
                .pointer("/album/images")
                .and_then(Value::as_array)
                .and_then(|imgs| {
                    imgs.iter()
                        .filter_map(|img| img.get("url").and_then(Value::as_str))
                        .map(str::trim)
                        .find(|u| !u.is_empty())
                        .map(ToString::to_string)
                });

            items.push(SpotifyTrackRecord {
                spotify_id: spotify_id.to_string(),
                title: title.to_string(),
                artists,
                album,
                duration_ms,
                isrc,
                cover_url,
            });
        }
    }

    Ok(SpotifyPlaylistPage {
        items,
        next_page_url,
        total,
    })
}

// ============================================================================
// 3. ListenBrainz API v1 Scrobble Payload Builder
// ============================================================================

/// ListenBrainz `listen_type` per API v1 specification.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ListenBrainzKind {
    PlayingNow,
    Single,
    Import,
}

impl ListenBrainzKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::PlayingNow => "playing_now",
            Self::Single => "single",
            Self::Import => "import",
        }
    }
}

/// Track payload input for ListenBrainz API v1 submissions.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ListenBrainzTrack {
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
    pub duration_ms: Option<u64>,
    pub listened_at_epoch_sec: Option<u64>,
}

/// Builds a ListenBrainz API v1 `/1/submit-listens` JSON payload.
pub fn build_listenbrainz_payload(
    kind: ListenBrainzKind,
    tracks: &[ListenBrainzTrack],
) -> Result<String, String> {
    if tracks.is_empty() {
        return Err("at least one track is required".to_string());
    }
    if matches!(
        kind,
        ListenBrainzKind::PlayingNow | ListenBrainzKind::Single
    ) && tracks.len() != 1
    {
        return Err(format!(
            "listen_type '{}' requires exactly 1 track, got {}",
            kind.as_str(),
            tracks.len()
        ));
    }

    let mut payload = Vec::with_capacity(tracks.len());
    for track in tracks {
        let mut metadata = serde_json::Map::new();
        metadata.insert(
            "artist_name".to_string(),
            Value::String(track.artist.clone()),
        );
        metadata.insert("track_name".to_string(), Value::String(track.title.clone()));
        if let Some(album) = track.album.as_deref().filter(|s| !s.trim().is_empty()) {
            metadata.insert(
                "release_name".to_string(),
                Value::String(album.trim().to_string()),
            );
        }
        if let Some(dur) = track.duration_ms.filter(|&d| d > 0) {
            metadata.insert("additional_info".to_string(), json!({ "duration_ms": dur }));
        }

        let mut item = serde_json::Map::new();
        if kind != ListenBrainzKind::PlayingNow {
            if let Some(ts) = track.listened_at_epoch_sec {
                item.insert("listened_at".to_string(), Value::from(ts));
            }
        }
        item.insert("track_metadata".to_string(), Value::Object(metadata));
        payload.push(Value::Object(item));
    }

    Ok(json!({
        "listen_type": kind.as_str(),
        "payload": payload,
    })
    .to_string())
}

// ============================================================================
// 4. Deterministic AI-Music Explicit-Label Filter
// ============================================================================

const AI_EXPLICIT_MARKERS: &[&str] = &[
    "[ai]",
    "(ai)",
    "[ai music]",
    "(ai music)",
    "[ai cover]",
    "(ai cover)",
    "[ai generated]",
    "(ai generated)",
    "[ai-generated]",
    "(ai-generated)",
    "ai-generated",
    "ai generated",
    "ai music",
    "ai cover",
    "made with suno",
    "made with udio",
    "suno ai",
    "udio ai",
];

/// Returns `true` when `title`, `album`, or `tags` contain an explicit AI-music label
/// and `artist` is NOT present in the case-insensitive `allowlist`.
pub fn is_labeled_ai_upload(
    title: &str,
    album: &str,
    artist: &str,
    tags: &[&str],
    allowlist: &[&str],
) -> bool {
    let artist_norm = artist.trim().to_ascii_lowercase();
    if !artist_norm.is_empty()
        && allowlist
            .iter()
            .any(|allowed| allowed.trim().to_ascii_lowercase() == artist_norm)
    {
        return false;
    }

    if contains_ai_marker(title) || contains_ai_marker(album) {
        return true;
    }

    tags.iter().any(|tag| {
        let norm = tag.trim().to_ascii_lowercase();
        norm == "ai"
            || norm == "suno"
            || norm == "udio"
            || AI_EXPLICIT_MARKERS.iter().any(|m| norm.contains(m))
    })
}

fn contains_ai_marker(text: &str) -> bool {
    let norm = text.trim().to_ascii_lowercase();
    if norm.is_empty() {
        return false;
    }
    AI_EXPLICIT_MARKERS.iter().any(|m| norm.contains(m))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sha1_matches_fips_180_4_vectors() {
        assert_eq!(sha1_hex(b""), "da39a3ee5e6b4b0d3255bfef95601890afd80709");
        assert_eq!(sha1_hex(b"abc"), "a9993e364706816aba3e25717850c26c9cd0d89d");
        assert_eq!(
            sha1_hex(b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
            "84983e441c3bd26ebaae4aa1f95129e5e54670f1"
        );
    }

    #[test]
    fn sapisidhash_format_is_correct() {
        let header = compute_sapisidhash(1_700_000_000, "test_sapisid", DEFAULT_YTM_ORIGIN);
        let expected_hash = sha1_hex(b"1700000000 test_sapisid https://music.youtube.com");
        assert_eq!(header, format!("SAPISIDHASH 1700000000_{expected_hash}"));
    }

    #[test]
    fn cookie_parser_handles_embedded_equals_and_fallbacks() {
        let header = "SID=abc==; __Secure-3PAPISID=\"fallback_id\"; PREF=f1=500";
        let pairs = innertube_parse_cookie_header(header);
        assert_eq!(pairs.len(), 3);
        assert_eq!(pairs[0], ("SID".to_string(), "abc==".to_string()));
        assert_eq!(pairs[2], ("PREF".to_string(), "f1=500".to_string()));
        assert_eq!(
            innertube_extract_sapisid(header).as_deref(),
            Some("fallback_id")
        );

        let with_primary = "SAPISID=primary_id; __Secure-3PAPISID=fallback_id";
        assert_eq!(
            innertube_extract_sapisid(with_primary).as_deref(),
            Some("primary_id")
        );
    }

    #[test]
    fn innertube_body_builders_emit_valid_json() {
        let home: Value = serde_json::from_str(&innertube_home_body("")).unwrap();
        assert_eq!(home["browseId"], "FEmusic_home");
        assert_eq!(home["context"]["client"]["clientName"], "WEB_REMIX");

        let overview: Value =
            serde_json::from_str(&innertube_listening_overview_body("1.2.3")).unwrap();
        assert_eq!(overview["browseId"], "FEmusic_listening_overview");
        assert_eq!(overview["context"]["client"]["clientVersion"], "1.2.3");

        let search: Value = serde_json::from_str(&innertube_search_body(
            "miles davis",
            Some("EgWKAQIIAWoKEAkQBRAKEAMQBA=="),
            "1.2.3",
        ))
        .unwrap();
        assert_eq!(search["query"], "miles davis");
        assert_eq!(search["params"], "EgWKAQIIAWoKEAkQBRAKEAMQBA==");

        let next: Value =
            serde_json::from_str(&innertube_next_body("dQw4w9WgXcQ", Some("RDAMVM"), "1.2.3"))
                .unwrap();
        assert_eq!(next["videoId"], "dQw4w9WgXcQ");
        assert_eq!(next["playlistId"], "RDAMVM");
    }

    #[test]
    fn innertube_shelf_parser_extracts_tracks() {
        let sample = json!({
            "contents": {
                "singleColumnBrowseResultsRenderer": {
                    "tabs": [{
                        "items": [
                            {
                                "musicResponsiveListItemRenderer": {
                                    "playlistItemData": { "videoId": "vid123" },
                                    "flexColumns": [
                                        {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                                "text": { "runs": [{ "text": "So What" }] }
                                            }
                                        },
                                        {
                                            "musicResponsiveListItemFlexColumnRenderer": {
                                                "text": {
                                                    "runs": [
                                                        { "text": "Miles Davis" },
                                                        { "text": " • " },
                                                        { "text": "Kind of Blue" },
                                                        { "text": " • " },
                                                        { "text": "9:22" }
                                                    ]
                                                }
                                            }
                                        }
                                    ],
                                    "thumbnail": {
                                        "musicThumbnailRenderer": {
                                            "thumbnail": {
                                                "thumbnails": [
                                                    { "url": "https://img.example/small.jpg" },
                                                    { "url": "https://img.example/large.jpg" }
                                                ]
                                            }
                                        }
                                    }
                                }
                            },
                            {
                                "musicTwoRowItemRenderer": {
                                    "navigationEndpoint": { "watchEndpoint": { "videoId": "vid456" } },
                                    "title": { "runs": [{ "text": "Blue in Green" }] },
                                    "subtitle": { "runs": [{ "text": "Miles Davis • Kind of Blue • 5:37" }] },
                                    "thumbnailRenderer": {
                                        "musicThumbnailRenderer": {
                                            "thumbnail": {
                                                "thumbnails": [{ "url": "https://img.example/bg.jpg" }]
                                            }
                                        }
                                    }
                                }
                            }
                        ]
                    }]
                }
            }
        })
        .to_string();

        let tracks = innertube_parse_shelves(&sample).unwrap();
        assert_eq!(tracks.len(), 2);
        assert_eq!(tracks[0].video_id, "vid123");
        assert_eq!(tracks[0].title, "So What");
        assert_eq!(tracks[0].artist, "Miles Davis");
        assert_eq!(tracks[0].album, "Kind of Blue");
        assert_eq!(tracks[0].duration_ms, Some(562_000));
        assert_eq!(
            tracks[0].thumbnail_url.as_deref(),
            Some("https://img.example/large.jpg")
        );
        assert_eq!(tracks[1].video_id, "vid456");
        assert_eq!(tracks[1].duration_ms, Some(337_000));
    }

    #[test]
    fn spotify_playlist_parser_handles_pagination_and_null_tracks() {
        let sample = json!({
            "total": 25,
            "next": "https://api.spotify.com/v1/playlists/abc/tracks?offset=100",
            "items": [
                { "track": null },
                {
                    "track": {
                        "id": "sp123",
                        "name": "Time",
                        "duration_ms": 413000,
                        "artists": [{ "name": "Pink Floyd" }],
                        "album": {
                            "name": "The Dark Side of the Moon",
                            "images": [{ "url": "https://i.scdn.co/image/cover1" }]
                        },
                        "external_ids": { "isrc": "GBN9Y1100084" }
                    }
                }
            ]
        })
        .to_string();

        let page = parse_spotify_playlist_tracks(&sample).unwrap();
        assert_eq!(page.total, Some(25));
        assert_eq!(
            page.next_page_url.as_deref(),
            Some("https://api.spotify.com/v1/playlists/abc/tracks?offset=100")
        );
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].spotify_id, "sp123");
        assert_eq!(page.items[0].title, "Time");
        assert_eq!(page.items[0].artists, vec!["Pink Floyd"]);
        assert_eq!(page.items[0].album, "The Dark Side of the Moon");
        assert_eq!(page.items[0].duration_ms, 413_000);
        assert_eq!(page.items[0].isrc.as_deref(), Some("GBN9Y1100084"));
        assert_eq!(
            page.items[0].cover_url.as_deref(),
            Some("https://i.scdn.co/image/cover1")
        );
    }

    #[test]
    fn listenbrainz_payload_builder_matches_v1_spec() {
        let track = ListenBrainzTrack {
            title: "Naima".to_string(),
            artist: "John Coltrane".to_string(),
            album: Some("Giant Steps".to_string()),
            duration_ms: Some(261_000),
            listened_at_epoch_sec: Some(1_700_000_123),
        };

        let now_playing: Value = serde_json::from_str(
            &build_listenbrainz_payload(ListenBrainzKind::PlayingNow, std::slice::from_ref(&track))
                .unwrap(),
        )
        .unwrap();
        assert_eq!(now_playing["listen_type"], "playing_now");
        assert!(now_playing["payload"][0].get("listened_at").is_none());
        assert_eq!(
            now_playing["payload"][0]["track_metadata"]["artist_name"],
            "John Coltrane"
        );

        let single: Value = serde_json::from_str(
            &build_listenbrainz_payload(ListenBrainzKind::Single, std::slice::from_ref(&track))
                .unwrap(),
        )
        .unwrap();
        assert_eq!(single["listen_type"], "single");
        assert_eq!(single["payload"][0]["listened_at"], 1_700_000_123);
        assert_eq!(
            single["payload"][0]["track_metadata"]["additional_info"]["duration_ms"],
            261_000
        );

        let import: Value = serde_json::from_str(
            &build_listenbrainz_payload(ListenBrainzKind::Import, &[track.clone(), track]).unwrap(),
        )
        .unwrap();
        assert_eq!(import["listen_type"], "import");
        assert_eq!(import["payload"].as_array().unwrap().len(), 2);
    }

    #[test]
    fn ai_label_filter_respects_markers_and_allowlist() {
        assert!(is_labeled_ai_upload(
            "Midnight Rain [AI Generated]",
            "Singles",
            "Unknown Creator",
            &[],
            &[]
        ));
        assert!(is_labeled_ai_upload(
            "Normal Title",
            "AI Cover Album",
            "Bot",
            &[],
            &[]
        ));
        assert!(is_labeled_ai_upload(
            "Normal Title",
            "Normal Album",
            "Creator",
            &["Suno"],
            &[]
        ));
        assert!(!is_labeled_ai_upload(
            "Midnight Rain [AI Generated]",
            "Singles",
            "Trusted Artist",
            &["ai"],
            &["trusted artist"]
        ));
        assert!(!is_labeled_ai_upload(
            "Brain Damage",
            "The Dark Side of the Moon",
            "Pink Floyd",
            &["rock"],
            &[]
        ));
    }
}
