//! Cross-platform protocol logic for music servers (Subsonic/OpenSubsonic & Jellyfin),
//! UPnP/DLNA SSDP & AVTransport SOAP, GitHub Release SemVer updates, and DoH validation.
//!
//! Clean-room implementation using only `std`, `serde`, and `serde_json` (no network I/O).

use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::cmp::Ordering;

// ============================================================================
// Shared types, opaque references, URL & redaction helpers
// ============================================================================

/// Safe error whose message never contains server addresses or credentials.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ServerError {
    pub message: String,
}

impl ServerError {
    pub fn new(msg: impl Into<String>) -> Self {
        Self {
            message: msg.into(),
        }
    }
}

impl std::fmt::Display for ServerError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for ServerError {}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ServerKind {
    Subsonic,
    Jellyfin,
}

impl ServerKind {
    pub fn prefix(self) -> &'static str {
        match self {
            ServerKind::Subsonic => "subsonic",
            ServerKind::Jellyfin => "jellyfin",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AlbumSort {
    Newest,
    AToZ,
    Recent,
    Random,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ServerArtist {
    pub id: String,
    pub name: String,
    pub letter: String,
    pub album_count: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ServerAlbum {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub song_count: u32,
    pub year: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ServerPlaylist {
    pub id: String,
    pub name: String,
    pub song_count: u32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ServerSong {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: i64,
    pub bitrate_kbps: i32,
    pub sample_rate_hz: i32,
    pub bit_depth: i32,
    pub channels: i32,
    pub suffix: String,
    pub content_type: String,
    pub replay_gain_track_db: Option<f32>,
    pub replay_gain_album_db: Option<f32>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
pub struct ServerShelf {
    pub artists: Vec<ServerArtist>,
    pub albums: Vec<ServerAlbum>,
    pub songs: Vec<ServerSong>,
}

impl ServerShelf {
    pub fn is_empty(&self) -> bool {
        self.artists.is_empty() && self.albums.is_empty() && self.songs.is_empty()
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ServerPage<T> {
    pub items: Vec<T>,
    pub next_offset: Option<usize>,
}

/// Opaque reference that travels through queues, playlists, and logs without leaking URLs or secrets.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ServerTrackRef {
    pub kind: ServerKind,
    pub server_id: String,
    pub song_id: String,
}

const SENSITIVE_QUERY_KEYS: &[&str] = &[
    "u",
    "s",
    "t",
    "p",
    "api_key",
    "apikey",
    "access_token",
    "x-emby-token",
    "password",
    "token",
];

fn contains_sensitive_query(s: &str) -> bool {
    let lower = s.to_ascii_lowercase();
    let bytes = lower.as_bytes();
    for (i, &b) in bytes.iter().enumerate() {
        if b == b'?' || b == b'&' {
            let rest = &lower[i + 1..];
            for key in SENSITIVE_QUERY_KEYS {
                if let Some(after) = rest.strip_prefix(key) {
                    if after.starts_with('=') {
                        return true;
                    }
                }
            }
        }
    }
    false
}

/// Encodes an opaque track reference (`<kind>:<server_id>:<song_id>`), rejecting URLs or secrets.
pub fn encode_opaque_track_ref(
    kind: ServerKind,
    server_id: &str,
    song_id: &str,
) -> Result<String, String> {
    let sid = server_id.trim();
    let tid = song_id.trim();
    if sid.is_empty() || tid.is_empty() {
        return Err("Server ID and song ID must not be blank".to_string());
    }
    if sid.contains(':') {
        return Err("Server ID must not contain ':'".to_string());
    }
    let combined = format!("{}:{sid}:{tid}", kind.prefix());
    if combined.contains("://") || contains_sensitive_query(&combined) || sid.contains('@') {
        return Err("Opaque track reference must not contain URLs or credentials".to_string());
    }
    Ok(combined)
}

/// Decodes an opaque track reference, rejecting anything with schemes or credential query parameters.
pub fn decode_opaque_track_ref(id: &str) -> Option<ServerTrackRef> {
    if id.contains("://") || contains_sensitive_query(id) {
        return None;
    }
    let mut parts = id.splitn(3, ':');
    let prefix = parts.next()?;
    let server_id = parts.next()?;
    let song_id = parts.next()?;
    if server_id.is_empty() || song_id.is_empty() {
        return None;
    }
    let kind = match prefix {
        "subsonic" => ServerKind::Subsonic,
        "jellyfin" => ServerKind::Jellyfin,
        _ => return None,
    };
    Some(ServerTrackRef {
        kind,
        server_id: server_id.to_string(),
        song_id: song_id.to_string(),
    })
}

/// Redacts URLs containing credentials or embedded userinfo from diagnostic log text.
pub fn redact_sensitive_urls(text: &str) -> String {
    if !text.contains("://") {
        return text.to_string();
    }
    let mut out = String::with_capacity(text.len());
    let mut i = 0;
    let bytes = text.as_bytes();
    while i < bytes.len() {
        let slice = &text[i..];
        let lower_match = slice
            .get(..7)
            .map(|p| p.eq_ignore_ascii_case("http://"))
            .unwrap_or(false)
            || slice
                .get(..8)
                .map(|p| p.eq_ignore_ascii_case("https://"))
                .unwrap_or(false);
        if lower_match {
            let mut end = i;
            while end < bytes.len() {
                let c = bytes[end];
                if c.is_ascii_whitespace() || matches!(c, b'"' | b'\'' | b'<' | b'>') {
                    break;
                }
                end += 1;
            }
            let url = &text[i..end];
            let after_scheme = url.split_once("://").map(|(_, r)| r).unwrap_or("");
            let authority = after_scheme.split('/').next().unwrap_or(after_scheme);
            if contains_sensitive_query(url) || authority.contains('@') {
                out.push_str("[private link]");
            } else {
                out.push_str(url);
            }
            i = end;
        } else {
            let ch = slice.chars().next().unwrap();
            out.push(ch);
            i += ch.len_utf8();
        }
    }
    out
}

fn is_loopback_host(host: &str) -> bool {
    matches!(host, "localhost" | "127.0.0.1" | "::1" | "[::1]")
}

fn percent_encode_query(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for b in input.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push('%');
            let hi = b >> 4;
            let lo = b & 0x0f;
            out.push(hex_upper(hi));
            out.push(hex_upper(lo));
        }
    }
    out
}

fn hex_upper(nibble: u8) -> char {
    match nibble {
        0..=9 => (b'0' + nibble) as char,
        10..=15 => (b'A' + (nibble - 10)) as char,
        _ => unreachable!(),
    }
}

struct ParsedUrl {
    scheme: String,
    host: String,
    port: Option<u16>,
    path: String,
}

fn parse_base_url(raw_url: &str) -> Result<ParsedUrl, String> {
    let trimmed = raw_url.trim();
    if trimmed.is_empty() {
        return Err("Server URL is required".to_string());
    }
    if trimmed.chars().any(|c| c.is_control() || c.is_whitespace()) {
        return Err("URL must not contain whitespace or control characters".to_string());
    }
    if trimmed.contains('?') || trimmed.contains('#') {
        return Err("URL must not contain a query string or fragment".to_string());
    }
    let (scheme_raw, rest) = trimmed
        .split_once("://")
        .ok_or_else(|| "URL must include a scheme (https:// or http://)".to_string())?;
    let scheme = scheme_raw.to_ascii_lowercase();
    let (authority, path_raw) = match rest.find('/') {
        Some(idx) => (&rest[..idx], &rest[idx..]),
        None => (rest, ""),
    };
    if authority.is_empty() {
        return Err("URL is missing a host".to_string());
    }
    if authority.contains('@') {
        return Err("URL must not contain embedded credentials".to_string());
    }
    if authority.contains('\\') || path_raw.contains('\\') {
        return Err("URL must not contain backslashes".to_string());
    }

    let (host, port) = if authority.starts_with('[') {
        let close = authority
            .find(']')
            .ok_or_else(|| "Invalid IPv6 host literal".to_string())?;
        let ipv6 = authority[..=close].to_ascii_lowercase();
        let after = &authority[close + 1..];
        let port = if after.is_empty() {
            None
        } else if let Some(port_str) = after.strip_prefix(':') {
            if port_str.is_empty() {
                return Err("Invalid empty port".to_string());
            }
            let p: u16 = port_str
                .parse()
                .map_err(|_| "Invalid port number".to_string())?;
            if p == 0 {
                return Err("Invalid port number".to_string());
            }
            Some(p)
        } else {
            return Err("Invalid IPv6 authority".to_string());
        };
        (ipv6, port)
    } else if let Some((h, p_str)) = authority.rsplit_once(':') {
        if h.is_empty() || p_str.is_empty() {
            return Err("Invalid host or port".to_string());
        }
        if h.contains(':') {
            return Err("Unbracketed IPv6 literal is not allowed".to_string());
        }
        let p: u16 = p_str
            .parse()
            .map_err(|_| "Invalid port number".to_string())?;
        if p == 0 {
            return Err("Invalid port number".to_string());
        }
        (h.to_ascii_lowercase(), Some(p))
    } else {
        (authority.to_ascii_lowercase(), None)
    };

    if host.is_empty() {
        return Err("URL is missing a host".to_string());
    }
    if !host.starts_with('[')
        && (host.starts_with('.') || host.ends_with('.') || host.contains(".."))
    {
        return Err("URL has an invalid hostname".to_string());
    }

    Ok(ParsedUrl {
        scheme,
        host,
        port,
        path: path_raw.trim_end_matches('/').to_string(),
    })
}

fn format_normalized_url(parsed: &ParsedUrl, path_override: Option<&str>) -> String {
    let port_part = match parsed.port {
        None => String::new(),
        Some(443) if parsed.scheme == "https" => String::new(),
        Some(80) if parsed.scheme == "http" => String::new(),
        Some(p) => format!(":{p}"),
    };
    let path = path_override.unwrap_or(&parsed.path);
    format!("{}://{}{}{}", parsed.scheme, parsed.host, port_part, path)
}

// ============================================================================
// Pure-Rust MD5 (RFC 1321) for Subsonic salted token authentication
// ============================================================================

const MD5_S: [u32; 64] = [
    7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9,
    14, 20, 5, 9, 14, 20, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 6, 10, 15,
    21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
];

const MD5_K: [u32; 64] = [
    0xd76aa478, 0xe8c7b756, 0x242070db, 0xc1bdceee, 0xf57c0faf, 0x4787c62a, 0xa8304613, 0xfd469501,
    0x698098d8, 0x8b44f7af, 0xffff5bb1, 0x895cd7be, 0x6b901122, 0xfd987193, 0xa679438e, 0x49b40821,
    0xf61e2562, 0xc040b340, 0x265e5a51, 0xe9b6c7aa, 0xd62f105d, 0x02441453, 0xd8a1e681, 0xe7d3fbc8,
    0x21e1cde6, 0xc33707d6, 0xf4d50d87, 0x455a14ed, 0xa9e3e905, 0xfcefa3f8, 0x676f02d9, 0x8d2a4c8a,
    0xfffa3942, 0x8771f681, 0x6d9d6122, 0xfde5380c, 0xa4beea44, 0x4bdecfa9, 0xf6bb4b60, 0xbebfbc70,
    0x289b7ec6, 0xeaa127fa, 0xd4ef3085, 0x04881d05, 0xd9d4d039, 0xe6db99e5, 0x1fa27cf8, 0xc4ac5665,
    0xf4292244, 0x432aff97, 0xab9423a7, 0xfc93a039, 0x655b59c3, 0x8f0ccc92, 0xffeff47d, 0x85845dd1,
    0x6fa87e4f, 0xfe2ce6e0, 0xa3014314, 0x4e0811a1, 0xf7537e82, 0xbd3af235, 0x2ad7d2bb, 0xeb86d391,
];

/// Computes the 128-bit MD5 digest per RFC 1321.
pub fn md5_digest(input: &[u8]) -> [u8; 16] {
    let mut a0: u32 = 0x67452301;
    let mut b0: u32 = 0xefcdab89;
    let mut c0: u32 = 0x98badcfe;
    let mut d0: u32 = 0x10325476;

    let bit_len = (input.len() as u64).wrapping_mul(8);
    let mut msg = Vec::with_capacity(input.len() + 72);
    msg.extend_from_slice(input);
    msg.push(0x80);
    while (msg.len() % 64) != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&bit_len.to_le_bytes());

    for chunk in msg.as_chunks::<64>().0 {
        let mut m = [0u32; 16];
        for (i, slot) in m.iter_mut().enumerate() {
            let off = i * 4;
            *slot =
                u32::from_le_bytes([chunk[off], chunk[off + 1], chunk[off + 2], chunk[off + 3]]);
        }

        let (mut a, mut b, mut c, mut d) = (a0, b0, c0, d0);
        for i in 0..64 {
            let (f, g) = match i {
                0..=15 => ((b & c) | (!b & d), i),
                16..=31 => ((d & b) | (!d & c), (5 * i + 1) % 16),
                32..=47 => (b ^ c ^ d, (3 * i + 5) % 16),
                _ => (c ^ (b | !d), (7 * i) % 16),
            };
            let temp = d;
            d = c;
            c = b;
            let sum = a.wrapping_add(f).wrapping_add(MD5_K[i]).wrapping_add(m[g]);
            b = b.wrapping_add(sum.rotate_left(MD5_S[i]));
            a = temp;
        }
        a0 = a0.wrapping_add(a);
        b0 = b0.wrapping_add(b);
        c0 = c0.wrapping_add(c);
        d0 = d0.wrapping_add(d);
    }

    let mut out = [0u8; 16];
    out[0..4].copy_from_slice(&a0.to_le_bytes());
    out[4..8].copy_from_slice(&b0.to_le_bytes());
    out[8..12].copy_from_slice(&c0.to_le_bytes());
    out[12..16].copy_from_slice(&d0.to_le_bytes());
    out
}

/// Computes lowercase hex MD5 digest per RFC 1321.
pub fn md5_hex(input: &[u8]) -> String {
    let digest = md5_digest(input);
    let mut out = String::with_capacity(32);
    for byte in digest {
        use std::fmt::Write;
        let _ = write!(&mut out, "{byte:02x}");
    }
    out
}

// ============================================================================
// JSON extraction helpers (tolerant to string-encoded numbers & single objects)
// ============================================================================

fn json_text<'a>(obj: &'a serde_json::Map<String, Value>, key: &str) -> Option<&'a str> {
    obj.get(key)?.as_str().filter(|s| !s.is_empty())
}

fn json_long(obj: &serde_json::Map<String, Value>, key: &str) -> Option<i64> {
    match obj.get(key)? {
        Value::Number(n) => n.as_i64().or_else(|| n.as_f64().map(|f| f as i64)),
        Value::String(s) => s
            .trim()
            .parse::<i64>()
            .ok()
            .or_else(|| s.trim().parse::<f64>().ok().map(|f| f as i64)),
        _ => None,
    }
}

fn json_int(obj: &serde_json::Map<String, Value>, key: &str) -> Option<i32> {
    json_long(obj, key).and_then(|v| i32::try_from(v).ok())
}

fn json_float(obj: &serde_json::Map<String, Value>, key: &str) -> Option<f32> {
    match obj.get(key)? {
        Value::Number(n) => n.as_f64().map(|f| f as f32),
        Value::String(s) => s.trim().parse::<f32>().ok(),
        _ => None,
    }
}

fn json_bool(obj: &serde_json::Map<String, Value>, key: &str) -> Option<bool> {
    obj.get(key)?.as_bool()
}

fn json_objects(val: Option<&Value>) -> Vec<&serde_json::Map<String, Value>> {
    match val {
        Some(Value::Array(arr)) => arr.iter().filter_map(Value::as_object).collect(),
        Some(Value::Object(obj)) => vec![obj],
        _ => Vec::new(),
    }
}

fn dedup_by_id<T>(items: Vec<T>, id_fn: impl Fn(&T) -> &str) -> Vec<T> {
    let mut seen = std::collections::HashSet::new();
    items
        .into_iter()
        .filter(|item| seen.insert(id_fn(item).to_string()))
        .collect()
}

// ============================================================================
// 1. Subsonic / OpenSubsonic Protocol
// ============================================================================

pub const SUBSONIC_API_VERSION: &str = "1.16.1";
pub const SUBSONIC_CLIENT_NAME: &str = "Dazzit";
const SUBSONIC_RESERVED_PARAMS: &[&str] = &["u", "p", "t", "s", "v", "c", "f"];

#[derive(Clone, Serialize, Deserialize)]
pub struct SubsonicConfig {
    pub id: String,
    pub name: String,
    pub base_url: String,
    pub username: String,
    pub password: String,
    #[serde(default)]
    pub use_legacy_auth: bool,
    #[serde(default)]
    pub allow_insecure_http: bool,
}

impl std::fmt::Debug for SubsonicConfig {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("SubsonicConfig")
            .field("id", &self.id)
            .finish()
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SubsonicPingStatus {
    pub ok: bool,
    pub server_type: String,
    pub version: String,
    pub open_subsonic: bool,
    pub error_code: Option<i32>,
    pub error_message: Option<String>,
}

impl SubsonicPingStatus {
    pub fn label(&self) -> String {
        format!("{} {}", self.server_type, self.version)
            .trim()
            .to_string()
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SubsonicAlbum {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub song_count: u32,
    pub cover_art_id: Option<String>,
    pub year: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SubsonicTrack {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_sec: i32,
    pub bit_rate_kbps: i32,
    pub sample_rate_hz: i32,
    pub bit_depth: i32,
    pub channels: i32,
    pub suffix: String,
    pub content_type: String,
    pub cover_art_id: Option<String>,
    pub replay_gain_track_db: Option<f32>,
    pub replay_gain_album_db: Option<f32>,
}

/// Validates and normalizes a Subsonic server base URL.
/// Enforces `https://` for remote servers; allows `http://` for loopback or when opted in.
pub fn subsonic_normalize_base_url(
    raw_url: &str,
    allow_insecure_http: bool,
) -> Result<String, String> {
    let parsed = parse_base_url(raw_url)?;
    if parsed.scheme != "https" && parsed.scheme != "http" {
        return Err("Server URL must use https:// (or http:// when opted in or localhost)".into());
    }
    if parsed.scheme == "http" && !allow_insecure_http && !is_loopback_host(&parsed.host) {
        return Err("HTTP is only allowed for localhost or when explicitly enabled".into());
    }
    let lower_path = parsed.path.to_ascii_lowercase();
    let stripped = if lower_path == "/rest" {
        ""
    } else if lower_path.ends_with("/rest") {
        parsed.path[..parsed.path.len() - 5].trim_end_matches('/')
    } else {
        parsed.path.as_str()
    };
    Ok(format_normalized_url(&parsed, Some(stripped)))
}

/// Computes Subsonic salted MD5 auth token: `md5(password + salt)`.
pub fn subsonic_auth_token(password: &str, salt: &str) -> Result<String, String> {
    if salt.trim().is_empty() {
        return Err("Auth salt must not be blank".into());
    }
    let mut combined = String::with_capacity(password.len() + salt.len());
    combined.push_str(password);
    combined.push_str(salt);
    Ok(md5_hex(combined.as_bytes()))
}

pub fn subsonic_encode_track_ref(server_id: &str, song_id: &str) -> Result<String, String> {
    encode_opaque_track_ref(ServerKind::Subsonic, server_id, song_id)
}

pub fn subsonic_decode_track_ref(id: &str) -> Option<ServerTrackRef> {
    decode_opaque_track_ref(id).filter(|r| r.kind == ServerKind::Subsonic)
}

/// Builds a Subsonic REST endpoint URL using salted MD5 token authentication.
pub fn subsonic_build_endpoint_url(
    config: &SubsonicConfig,
    endpoint: &str,
    extra_params: &[(&str, &str)],
    salt: &str,
) -> Result<String, String> {
    if config.username.trim().is_empty() {
        return Err("Subsonic username is required".into());
    }
    if config.use_legacy_auth {
        return Err("Legacy raw-password auth is disabled; use salted MD5 token auth".into());
    }
    if salt.trim().is_empty() {
        return Err("Auth salt must not be blank".into());
    }
    let clean_endpoint = endpoint.trim();
    if clean_endpoint.is_empty()
        || clean_endpoint.contains('/')
        || clean_endpoint.contains('?')
        || clean_endpoint.contains('#')
    {
        return Err("Invalid Subsonic endpoint name".into());
    }
    for (k, _) in extra_params {
        if SUBSONIC_RESERVED_PARAMS.contains(k) {
            return Err("Reserved Subsonic auth or protocol parameter cannot be overridden".into());
        }
    }

    let root = subsonic_normalize_base_url(&config.base_url, config.allow_insecure_http)?;
    let token = subsonic_auth_token(&config.password, salt)?;
    let mut params: Vec<(&str, String)> = vec![
        ("u", config.username.clone()),
        ("t", token),
        ("s", salt.to_string()),
        ("v", SUBSONIC_API_VERSION.to_string()),
        ("c", SUBSONIC_CLIENT_NAME.to_string()),
        ("f", "json".to_string()),
    ];
    for (k, v) in extra_params {
        params.push((k, (*v).to_string()));
    }
    let query = params
        .iter()
        .map(|(k, v)| format!("{}={}", percent_encode_query(k), percent_encode_query(v)))
        .collect::<Vec<_>>()
        .join("&");
    Ok(format!("{root}/rest/{clean_endpoint}?{query}"))
}

pub fn subsonic_ping_url(config: &SubsonicConfig, salt: &str) -> Result<String, String> {
    subsonic_build_endpoint_url(config, "ping.view", &[], salt)
}

pub fn subsonic_get_artists_url(config: &SubsonicConfig, salt: &str) -> Result<String, String> {
    subsonic_build_endpoint_url(config, "getArtists.view", &[], salt)
}

pub fn subsonic_get_artist_url(
    config: &SubsonicConfig,
    artist_id: &str,
    salt: &str,
) -> Result<String, String> {
    if artist_id.trim().is_empty() {
        return Err("Artist ID is required".into());
    }
    subsonic_build_endpoint_url(config, "getArtist.view", &[("id", artist_id)], salt)
}

pub fn subsonic_get_album_url(
    config: &SubsonicConfig,
    album_id: &str,
    salt: &str,
) -> Result<String, String> {
    if album_id.trim().is_empty() {
        return Err("Album ID is required".into());
    }
    subsonic_build_endpoint_url(config, "getAlbum.view", &[("id", album_id)], salt)
}

pub fn subsonic_get_album_list2_url(
    config: &SubsonicConfig,
    sort: AlbumSort,
    size: u32,
    offset: u32,
    salt: &str,
) -> Result<String, String> {
    let sort_type = match sort {
        AlbumSort::Newest => "newest",
        AlbumSort::AToZ => "alphabeticalByName",
        AlbumSort::Recent => "recent",
        AlbumSort::Random => "random",
    };
    let size_s = size.clamp(1, 500).to_string();
    let offset_s = offset.to_string();
    subsonic_build_endpoint_url(
        config,
        "getAlbumList2.view",
        &[
            ("type", sort_type),
            ("size", &size_s),
            ("offset", &offset_s),
        ],
        salt,
    )
}

pub fn subsonic_get_playlists_url(config: &SubsonicConfig, salt: &str) -> Result<String, String> {
    subsonic_build_endpoint_url(config, "getPlaylists.view", &[], salt)
}

pub fn subsonic_get_playlist_url(
    config: &SubsonicConfig,
    playlist_id: &str,
    salt: &str,
) -> Result<String, String> {
    if playlist_id.trim().is_empty() {
        return Err("Playlist ID is required".into());
    }
    subsonic_build_endpoint_url(config, "getPlaylist.view", &[("id", playlist_id)], salt)
}

pub fn subsonic_get_starred2_url(config: &SubsonicConfig, salt: &str) -> Result<String, String> {
    subsonic_build_endpoint_url(config, "getStarred2.view", &[], salt)
}

pub fn subsonic_get_song_url(
    config: &SubsonicConfig,
    song_id: &str,
    salt: &str,
) -> Result<String, String> {
    if song_id.trim().is_empty() {
        return Err("Song ID is required".into());
    }
    subsonic_build_endpoint_url(config, "getSong.view", &[("id", song_id)], salt)
}

pub fn subsonic_search3_url(
    config: &SubsonicConfig,
    query: &str,
    song_count: u32,
    album_count: u32,
    artist_count: u32,
    salt: &str,
) -> Result<String, String> {
    let sc = song_count.to_string();
    let ac = album_count.to_string();
    let arc = artist_count.to_string();
    subsonic_build_endpoint_url(
        config,
        "search3.view",
        &[
            ("query", query),
            ("songCount", &sc),
            ("albumCount", &ac),
            ("artistCount", &arc),
        ],
        salt,
    )
}

pub fn subsonic_stream_url(
    config: &SubsonicConfig,
    song_id: &str,
    salt: &str,
) -> Result<String, String> {
    if song_id.trim().is_empty() {
        return Err("Song ID is required".into());
    }
    subsonic_build_endpoint_url(
        config,
        "stream.view",
        &[("id", song_id), ("format", "raw")],
        salt,
    )
}

pub fn subsonic_cover_art_url(
    config: &SubsonicConfig,
    cover_art_id: &str,
    size_px: u32,
    salt: &str,
) -> Result<String, String> {
    if cover_art_id.trim().is_empty() {
        return Err("Cover art ID is required".into());
    }
    let size_s = size_px.max(1).to_string();
    subsonic_build_endpoint_url(
        config,
        "getCoverArt.view",
        &[("id", cover_art_id), ("size", &size_s)],
        salt,
    )
}

fn subsonic_root_value(raw_json: &str) -> Result<Value, ServerError> {
    let val: Value = serde_json::from_str(raw_json)
        .map_err(|_| ServerError::new("That address didn't answer like a Subsonic server"))?;
    let resp = val
        .get("subsonic-response")
        .filter(|v| v.is_object())
        .cloned()
        .ok_or_else(|| ServerError::new("That address didn't answer like a Subsonic server"))?;
    Ok(resp)
}

fn subsonic_require_ok(root: &serde_json::Map<String, Value>) -> Result<(), ServerError> {
    if json_text(root, "status") == Some("ok") {
        return Ok(());
    }
    let code = root
        .get("error")
        .and_then(Value::as_object)
        .and_then(|e| json_int(e, "code"));
    let msg = match code {
        Some(40) => "Wrong username or password",
        Some(41) => "This account can't use token sign-in",
        Some(70) => "The server couldn't find that",
        _ => "The server refused the request",
    };
    Err(ServerError::new(msg))
}

fn parse_subsonic_song_obj(obj: &serde_json::Map<String, Value>) -> Option<SubsonicTrack> {
    let id = json_text(obj, "id")?.to_string();
    let rg = obj.get("replayGain").and_then(Value::as_object);
    Some(SubsonicTrack {
        id,
        title: json_text(obj, "title").unwrap_or("Untitled").to_string(),
        artist: json_text(obj, "artist")
            .unwrap_or("Unknown Artist")
            .to_string(),
        album: json_text(obj, "album").unwrap_or("Subsonic").to_string(),
        duration_sec: json_int(obj, "duration").unwrap_or(0),
        bit_rate_kbps: json_int(obj, "bitRate").unwrap_or(0),
        sample_rate_hz: json_int(obj, "samplingRate")
            .filter(|&v| v > 0)
            .unwrap_or(44_100),
        bit_depth: json_int(obj, "bitDepth").filter(|&v| v > 0).unwrap_or(16),
        channels: json_int(obj, "channelCount")
            .filter(|&v| v > 0)
            .unwrap_or(2),
        suffix: json_text(obj, "suffix").unwrap_or("flac").to_string(),
        content_type: json_text(obj, "contentType")
            .unwrap_or("audio/flac")
            .to_string(),
        cover_art_id: json_text(obj, "coverArt").map(str::to_string),
        replay_gain_track_db: rg.and_then(|r| json_float(r, "trackGain")),
        replay_gain_album_db: rg.and_then(|r| json_float(r, "albumGain")),
    })
}

fn parse_subsonic_server_songs(objs: Vec<&serde_json::Map<String, Value>>) -> Vec<ServerSong> {
    objs.into_iter()
        .filter(|obj| json_bool(obj, "isVideo") != Some(true))
        .filter_map(|obj| {
            let track = parse_subsonic_song_obj(obj)?;
            Some(ServerSong {
                id: track.id,
                title: track.title,
                artist: track.artist,
                album: track.album,
                duration_ms: i64::from(track.duration_sec) * 1000,
                bitrate_kbps: track.bit_rate_kbps,
                sample_rate_hz: track.sample_rate_hz,
                bit_depth: track.bit_depth,
                channels: track.channels,
                suffix: json_text(obj, "suffix").unwrap_or("").to_string(),
                content_type: json_text(obj, "contentType").unwrap_or("").to_string(),
                replay_gain_track_db: track.replay_gain_track_db,
                replay_gain_album_db: track.replay_gain_album_db,
            })
        })
        .collect()
}

fn parse_subsonic_artist(
    obj: &serde_json::Map<String, Value>,
    letter: &str,
) -> Option<ServerArtist> {
    let id = json_text(obj, "id")?.to_string();
    Some(ServerArtist {
        id,
        name: json_text(obj, "name")
            .unwrap_or("Unknown Artist")
            .to_string(),
        letter: letter.to_string(),
        album_count: json_int(obj, "albumCount").unwrap_or(0).max(0) as u32,
    })
}

fn parse_subsonic_album_list(objs: Vec<&serde_json::Map<String, Value>>) -> Vec<ServerAlbum> {
    let items = objs
        .into_iter()
        .filter_map(|obj| {
            let id = json_text(obj, "id")?.to_string();
            let title = json_text(obj, "name")
                .or_else(|| json_text(obj, "title"))
                .or_else(|| json_text(obj, "album"))
                .unwrap_or("Unknown Album")
                .to_string();
            Some(ServerAlbum {
                id,
                title,
                artist: json_text(obj, "artist")
                    .unwrap_or("Unknown Artist")
                    .to_string(),
                song_count: json_int(obj, "songCount").unwrap_or(0).max(0) as u32,
                year: json_int(obj, "year").filter(|&y| y > 0),
            })
        })
        .collect();
    dedup_by_id(items, |a| &a.id)
}

fn parse_subsonic_shelf(obj: Option<&serde_json::Map<String, Value>>) -> ServerShelf {
    let Some(obj) = obj else {
        return ServerShelf::default();
    };
    let artists = dedup_by_id(
        json_objects(obj.get("artist"))
            .into_iter()
            .filter_map(|a| parse_subsonic_artist(a, ""))
            .collect(),
        |a| &a.id,
    );
    let albums = parse_subsonic_album_list(json_objects(obj.get("album")));
    let songs = parse_subsonic_server_songs(json_objects(obj.get("song")));
    ServerShelf {
        artists,
        albums,
        songs,
    }
}

pub fn subsonic_parse_ping(raw_json: &str) -> Result<SubsonicPingStatus, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    let ok = json_text(root, "status") == Some("ok");
    let err = root.get("error").and_then(Value::as_object);
    let server_type = json_text(root, "type").unwrap_or("Subsonic").to_string();
    let version = json_text(root, "serverVersion")
        .or_else(|| json_text(root, "version"))
        .unwrap_or("")
        .to_string();
    Ok(SubsonicPingStatus {
        ok,
        server_type,
        version,
        open_subsonic: json_bool(root, "openSubsonic").unwrap_or(false),
        error_code: err.and_then(|e| json_int(e, "code")),
        error_message: err.and_then(|e| json_text(e, "message").map(str::to_string)),
    })
}

pub fn subsonic_parse_artists(raw_json: &str) -> Result<Vec<ServerArtist>, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    let indexes = json_objects(
        root.get("artists")
            .and_then(Value::as_object)
            .and_then(|a| a.get("index")),
    );
    let mut out = Vec::new();
    for idx in indexes {
        let letter = json_text(idx, "name").unwrap_or("#");
        for artist_obj in json_objects(idx.get("artist")) {
            if let Some(a) = parse_subsonic_artist(artist_obj, letter) {
                out.push(a);
            }
        }
    }
    Ok(dedup_by_id(out, |a| &a.id))
}

pub fn subsonic_parse_artist_albums(raw_json: &str) -> Result<Vec<ServerAlbum>, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    let albums = json_objects(
        root.get("artist")
            .and_then(Value::as_object)
            .and_then(|a| a.get("album")),
    );
    Ok(parse_subsonic_album_list(albums))
}

pub fn subsonic_parse_album_list2(
    raw_json: &str,
    offset: usize,
    size: usize,
    random: bool,
) -> Result<ServerPage<ServerAlbum>, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    let rows = json_objects(
        root.get("albumList2")
            .and_then(Value::as_object)
            .and_then(|a| a.get("album")),
    );
    let row_count = rows.len();
    let items = parse_subsonic_album_list(rows);
    let next_offset = if !random && row_count >= size {
        Some(offset + row_count)
    } else {
        None
    };
    Ok(ServerPage { items, next_offset })
}

pub fn subsonic_parse_album_songs(raw_json: &str) -> Result<Vec<ServerSong>, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    let songs = json_objects(
        root.get("album")
            .and_then(Value::as_object)
            .and_then(|a| a.get("song")),
    );
    Ok(parse_subsonic_server_songs(songs))
}

pub fn subsonic_parse_song(raw_json: &str) -> Result<Option<SubsonicTrack>, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    Ok(root
        .get("song")
        .and_then(Value::as_object)
        .and_then(parse_subsonic_song_obj))
}

pub fn subsonic_parse_playlists(raw_json: &str) -> Result<Vec<ServerPlaylist>, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    let list = json_objects(
        root.get("playlists")
            .and_then(Value::as_object)
            .and_then(|p| p.get("playlist")),
    );
    let items = list
        .into_iter()
        .filter_map(|obj| {
            let id = json_text(obj, "id")?.to_string();
            Some(ServerPlaylist {
                id,
                name: json_text(obj, "name").unwrap_or("Playlist").to_string(),
                song_count: json_int(obj, "songCount").unwrap_or(0).max(0) as u32,
            })
        })
        .collect();
    Ok(dedup_by_id(items, |p| &p.id))
}

pub fn subsonic_parse_playlist_songs(raw_json: &str) -> Result<Vec<ServerSong>, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    let entries = json_objects(
        root.get("playlist")
            .and_then(Value::as_object)
            .and_then(|p| p.get("entry")),
    );
    Ok(parse_subsonic_server_songs(entries))
}

pub fn subsonic_parse_starred2(raw_json: &str) -> Result<ServerShelf, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    Ok(parse_subsonic_shelf(
        root.get("starred2").and_then(Value::as_object),
    ))
}

pub fn subsonic_parse_search3(raw_json: &str) -> Result<ServerShelf, ServerError> {
    let val = subsonic_root_value(raw_json)?;
    let root = val.as_object().unwrap();
    subsonic_require_ok(root)?;
    Ok(parse_subsonic_shelf(
        root.get("searchResult3").and_then(Value::as_object),
    ))
}

// ============================================================================
// 2. Jellyfin Protocol
// ============================================================================

pub const JELLYFIN_CLIENT_HEADER: &str =
    r#"MediaBrowser Client="Dazzit", Device="Android", DeviceId="dazzit-android", Version="1.0.1""#;

#[derive(Clone, Serialize, Deserialize)]
pub struct JellyfinConfig {
    pub id: String,
    pub name: String,
    pub base_url: String,
    pub username: String,
    #[serde(default)]
    pub access_token: String,
    #[serde(default)]
    pub user_id: String,
    #[serde(default)]
    pub allow_insecure_http: bool,
}

impl std::fmt::Debug for JellyfinConfig {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("JellyfinConfig")
            .field("id", &self.id)
            .finish()
    }
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct JellyfinAuthResult {
    pub access_token: String,
    pub user_id: String,
    pub server_name: String,
}

impl std::fmt::Debug for JellyfinAuthResult {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("JellyfinAuthResult(redacted)")
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct JellyfinPage {
    pub items: Vec<Value>,
    pub total_record_count: usize,
}

/// Validates and normalizes a Jellyfin base URL (preserving reverse-proxy path prefixes like `/rest`).
pub fn jellyfin_normalize_base_url(
    raw_url: &str,
    allow_insecure_http: bool,
) -> Result<String, String> {
    let parsed = parse_base_url(raw_url)?;
    if parsed.scheme != "https" && parsed.scheme != "http" {
        return Err("Server URL must use https:// (or http:// when opted in or localhost)".into());
    }
    if parsed.scheme == "http" && !allow_insecure_http && !is_loopback_host(&parsed.host) {
        return Err("HTTP is only allowed for localhost or when explicitly enabled".into());
    }
    Ok(format_normalized_url(&parsed, None))
}

/// Builds the Jellyfin `MediaBrowser` `Authorization` / `X-Emby-Authorization` header value.
pub fn jellyfin_authorization_header(access_token: Option<&str>) -> String {
    match access_token.map(str::trim).filter(|t| !t.is_empty()) {
        Some(token) => format!("{JELLYFIN_CLIENT_HEADER}, Token=\"{token}\""),
        None => JELLYFIN_CLIENT_HEADER.to_string(),
    }
}

pub fn jellyfin_encode_track_ref(server_id: &str, song_id: &str) -> Result<String, String> {
    encode_opaque_track_ref(ServerKind::Jellyfin, server_id, song_id)
}

pub fn jellyfin_decode_track_ref(id: &str) -> Option<ServerTrackRef> {
    decode_opaque_track_ref(id).filter(|r| r.kind == ServerKind::Jellyfin)
}

fn jellyfin_root(config: &JellyfinConfig) -> Result<String, String> {
    jellyfin_normalize_base_url(&config.base_url, config.allow_insecure_http)
}

fn jellyfin_paging(offset: usize, limit: usize) -> String {
    format!("StartIndex={offset}&Limit={}", limit.clamp(1, 500))
}

pub fn jellyfin_auth_url(base_url: &str, allow_insecure_http: bool) -> Result<String, String> {
    let root = jellyfin_normalize_base_url(base_url, allow_insecure_http)?;
    Ok(format!("{root}/Users/AuthenticateByName"))
}

pub fn jellyfin_artists_url(
    config: &JellyfinConfig,
    offset: usize,
    limit: usize,
) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    Ok(format!(
        "{root}/Artists/AlbumArtists?userId={user}&Recursive=true&SortBy=SortName&SortOrder=Ascending&Fields=SortName&{}",
        jellyfin_paging(offset, limit)
    ))
}

pub fn jellyfin_artist_albums_url(
    config: &JellyfinConfig,
    artist_id: &str,
) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    let aid = percent_encode_query(artist_id);
    Ok(format!(
        "{root}/Items?userId={user}&IncludeItemTypes=MusicAlbum&Recursive=true&AlbumArtistIds={aid}&SortBy=ProductionYear,SortName&SortOrder=Ascending&Fields=ChildCount"
    ))
}

pub fn jellyfin_albums_url(
    config: &JellyfinConfig,
    sort: AlbumSort,
    offset: usize,
    limit: usize,
) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    let paging = jellyfin_paging(offset, limit);
    if sort == AlbumSort::Recent {
        return Ok(format!(
            "{root}/Items?userId={user}&IncludeItemTypes=Audio&Recursive=true&Filters=IsPlayed&SortBy=DatePlayed&SortOrder=Descending&{paging}"
        ));
    }
    let order = match sort {
        AlbumSort::Newest => "SortBy=DateCreated,SortName&SortOrder=Descending",
        AlbumSort::Random => "SortBy=Random",
        _ => "SortBy=SortName&SortOrder=Ascending",
    };
    Ok(format!(
        "{root}/Items?userId={user}&IncludeItemTypes=MusicAlbum&Recursive=true&{order}&Fields=ChildCount&{paging}"
    ))
}

pub fn jellyfin_album_songs_url(config: &JellyfinConfig, album_id: &str) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    let aid = percent_encode_query(album_id);
    Ok(format!(
        "{root}/Items?userId={user}&ParentId={aid}&IncludeItemTypes=Audio&Recursive=true&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending&Fields=MediaStreams,MediaSources"
    ))
}

pub fn jellyfin_items_url(
    config: &JellyfinConfig,
    start_index: usize,
    limit: usize,
) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    Ok(format!(
        "{root}/Users/{user}/Items?IncludeItemTypes=Audio&Recursive=true&Fields=MediaSources,MediaStreams,PrimaryImageAspectRatio&SortBy=SortName&SortOrder=Ascending&{}",
        jellyfin_paging(start_index, limit)
    ))
}

pub fn jellyfin_playlists_url(config: &JellyfinConfig) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    Ok(format!(
        "{root}/Items?userId={user}&IncludeItemTypes=Playlist&Recursive=true&SortBy=SortName&Fields=ChildCount"
    ))
}

pub fn jellyfin_playlist_songs_url(
    config: &JellyfinConfig,
    playlist_id: &str,
) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    let pid = percent_encode_query(playlist_id);
    Ok(format!(
        "{root}/Playlists/{pid}/Items?userId={user}&Fields=MediaStreams,MediaSources"
    ))
}

pub fn jellyfin_search_url(
    config: &JellyfinConfig,
    query: &str,
    item_type: &str,
    limit: usize,
) -> Result<String, String> {
    let root = jellyfin_root(config)?;
    let user = percent_encode_query(&config.user_id);
    let term = percent_encode_query(query);
    let itype = percent_encode_query(item_type);
    Ok(format!(
        "{root}/Items?userId={user}&IncludeItemTypes={itype}&Recursive=true&searchTerm={term}&Limit={}&Fields=MediaStreams,MediaSources,ChildCount",
        limit.clamp(1, 500)
    ))
}

/// Static stream URL with NO token in the query string (use `Authorization` header).
pub fn jellyfin_stream_url(config: &JellyfinConfig, item_id: &str) -> Result<String, String> {
    if item_id.trim().is_empty() {
        return Err("Item ID is required".into());
    }
    let root = jellyfin_root(config)?;
    let id = percent_encode_query(item_id);
    Ok(format!("{root}/Audio/{id}/stream?static=true"))
}

pub fn jellyfin_cover_art_url(
    config: &JellyfinConfig,
    item_id: &str,
    max_size_px: u32,
) -> Result<String, String> {
    if item_id.trim().is_empty() {
        return Err("Item ID is required".into());
    }
    let root = jellyfin_root(config)?;
    let id = percent_encode_query(item_id);
    let sz = max_size_px.max(1);
    Ok(format!(
        "{root}/Items/{id}/Images/Primary?maxWidth={sz}&maxHeight={sz}&quality=90"
    ))
}

fn jellyfin_first_text<'a>(obj: &'a serde_json::Map<String, Value>, key: &str) -> Option<&'a str> {
    match obj.get(key)? {
        Value::Array(arr) => arr.first()?.as_str().filter(|s| !s.is_empty()),
        Value::String(s) if !s.is_empty() => Some(s.as_str()),
        _ => None,
    }
}

pub fn jellyfin_parse_auth(raw_json: &str) -> Result<JellyfinAuthResult, ServerError> {
    let val: Value = serde_json::from_str(raw_json)
        .map_err(|_| ServerError::new("That address didn't answer like a Jellyfin server"))?;
    let obj = val
        .as_object()
        .ok_or_else(|| ServerError::new("That address didn't answer like a Jellyfin server"))?;
    let access_token = json_text(obj, "AccessToken")
        .ok_or_else(|| ServerError::new("Jellyfin auth response missing token"))?
        .to_string();
    let user_obj = obj.get("User").and_then(Value::as_object);
    let user_id = user_obj
        .and_then(|u| json_text(u, "Id"))
        .ok_or_else(|| ServerError::new("Jellyfin auth response missing user ID"))?
        .to_string();
    let server_name = user_obj
        .and_then(|u| json_text(u, "Name"))
        .unwrap_or("Jellyfin")
        .to_string();
    Ok(JellyfinAuthResult {
        access_token,
        user_id,
        server_name,
    })
}

pub fn jellyfin_parse_page(raw_json: &str) -> Result<JellyfinPage, ServerError> {
    let val: Value = serde_json::from_str(raw_json)
        .map_err(|_| ServerError::new("That address didn't answer like a Jellyfin server"))?;
    let root = val
        .as_object()
        .ok_or_else(|| ServerError::new("That address didn't answer like a Jellyfin server"))?;
    if !root.contains_key("Items") {
        return Err(ServerError::new("The server sent an unexpected reply"));
    }
    let items: Vec<Value> = match root.get("Items") {
        Some(Value::Array(arr)) => arr.iter().filter(|v| v.is_object()).cloned().collect(),
        Some(Value::Object(_)) => vec![root["Items"].clone()],
        _ => Vec::new(),
    };
    let total_record_count = json_long(root, "TotalRecordCount")
        .filter(|&v| v >= 0)
        .map(|v| v as usize)
        .unwrap_or(items.len());
    Ok(JellyfinPage {
        items,
        total_record_count,
    })
}

pub fn jellyfin_parse_artists(items: &[Value]) -> Vec<ServerArtist> {
    let out = items
        .iter()
        .filter_map(Value::as_object)
        .filter_map(|obj| {
            let id = json_text(obj, "Id")?.to_string();
            let name = json_text(obj, "Name")
                .unwrap_or("Unknown Artist")
                .to_string();
            let sort_name = json_text(obj, "SortName").unwrap_or(&name).trim();
            let letter = sort_name
                .chars()
                .next()
                .filter(|c| c.is_alphabetic())
                .map(|c| c.to_uppercase().to_string())
                .unwrap_or_else(|| "#".to_string());
            Some(ServerArtist {
                id,
                name,
                letter,
                album_count: json_int(obj, "AlbumCount").unwrap_or(0).max(0) as u32,
            })
        })
        .collect();
    dedup_by_id(out, |a| &a.id)
}

pub fn jellyfin_parse_albums(items: &[Value]) -> Vec<ServerAlbum> {
    let out = items
        .iter()
        .filter_map(Value::as_object)
        .filter_map(|obj| {
            let id = json_text(obj, "Id")?.to_string();
            let artist = json_text(obj, "AlbumArtist")
                .or_else(|| jellyfin_first_text(obj, "Artists"))
                .unwrap_or("Unknown Artist")
                .to_string();
            Some(ServerAlbum {
                id,
                title: json_text(obj, "Name")
                    .unwrap_or("Unknown Album")
                    .to_string(),
                artist,
                song_count: json_int(obj, "ChildCount").unwrap_or(0).max(0) as u32,
                year: json_int(obj, "ProductionYear").filter(|&y| y > 0),
            })
        })
        .collect();
    dedup_by_id(out, |a| &a.id)
}

pub fn jellyfin_parse_albums_of_songs(items: &[Value]) -> Vec<ServerAlbum> {
    let out = items
        .iter()
        .filter_map(Value::as_object)
        .filter_map(|obj| {
            let id = json_text(obj, "AlbumId")?.to_string();
            let artist = json_text(obj, "AlbumArtist")
                .or_else(|| jellyfin_first_text(obj, "Artists"))
                .unwrap_or("Unknown Artist")
                .to_string();
            Some(ServerAlbum {
                id,
                title: json_text(obj, "Album")
                    .unwrap_or("Unknown Album")
                    .to_string(),
                artist,
                song_count: 0,
                year: json_int(obj, "ProductionYear").filter(|&y| y > 0),
            })
        })
        .collect();
    dedup_by_id(out, |a| &a.id)
}

pub fn jellyfin_parse_playlists(items: &[Value]) -> Vec<ServerPlaylist> {
    let out = items
        .iter()
        .filter_map(Value::as_object)
        .filter(|obj| {
            !json_text(obj, "MediaType")
                .map(|m| m.eq_ignore_ascii_case("Video"))
                .unwrap_or(false)
        })
        .filter_map(|obj| {
            let id = json_text(obj, "Id")?.to_string();
            Some(ServerPlaylist {
                id,
                name: json_text(obj, "Name").unwrap_or("Playlist").to_string(),
                song_count: json_int(obj, "ChildCount").unwrap_or(0).max(0) as u32,
            })
        })
        .collect();
    dedup_by_id(out, |p| &p.id)
}

pub fn jellyfin_parse_songs(items: &[Value]) -> Vec<ServerSong> {
    items
        .iter()
        .filter_map(Value::as_object)
        .filter_map(|obj| {
            let id = json_text(obj, "Id")?.to_string();
            if let Some(t) = json_text(obj, "Type") {
                if !t.eq_ignore_ascii_case("Audio") {
                    return None;
                }
            }
            let sources = json_objects(obj.get("MediaSources"));
            let first_source = sources.first().copied();
            let mut streams = json_objects(obj.get("MediaStreams"));
            if streams.is_empty() {
                streams = json_objects(first_source.and_then(|s| s.get("MediaStreams")));
            }
            let audio = streams.into_iter().find(|s| {
                json_text(s, "Type")
                    .map(|t| t.eq_ignore_ascii_case("Audio"))
                    .unwrap_or(false)
            });
            let container = json_text(obj, "Container")
                .or_else(|| first_source.and_then(|s| json_text(s, "Container")))
                .unwrap_or("")
                .split(',')
                .next()
                .unwrap_or("")
                .to_ascii_lowercase();
            let codec_name = audio
                .and_then(|a| json_text(a, "Codec"))
                .unwrap_or("")
                .to_ascii_lowercase();
            let suffix = if codec_name == "alac" {
                "alac".to_string()
            } else if !codec_name.is_empty() {
                codec_name
            } else {
                container
            };
            let artist = jellyfin_first_text(obj, "Artists")
                .or_else(|| json_text(obj, "AlbumArtist"))
                .unwrap_or("Unknown Artist")
                .to_string();
            Some(ServerSong {
                id,
                title: json_text(obj, "Name").unwrap_or("Untitled").to_string(),
                artist,
                album: json_text(obj, "Album")
                    .unwrap_or("Unknown Album")
                    .to_string(),
                duration_ms: (json_long(obj, "RunTimeTicks").unwrap_or(0) / 10_000).max(0),
                bitrate_kbps: audio.and_then(|a| json_int(a, "BitRate")).unwrap_or(0) / 1000,
                sample_rate_hz: audio
                    .and_then(|a| json_int(a, "SampleRate"))
                    .filter(|&v| v > 0)
                    .unwrap_or(44_100),
                bit_depth: audio
                    .and_then(|a| json_int(a, "BitDepth"))
                    .filter(|&v| v > 0)
                    .unwrap_or(16),
                channels: audio
                    .and_then(|a| json_int(a, "Channels"))
                    .filter(|&v| v > 0)
                    .unwrap_or(2),
                suffix,
                content_type: String::new(),
                replay_gain_track_db: None,
                replay_gain_album_db: None,
            })
        })
        .collect()
}

// ============================================================================
// 3. UPnP / DLNA SSDP & AVTransport SOAP Builders / Parsers
// ============================================================================

pub const UPNP_SSDP_ADDRESS: &str = "239.255.255.250";
pub const UPNP_SSDP_PORT: u16 = 1900;
pub const UPNP_RENDERER_DEVICE: &str = "urn:schemas-upnp-org:device:MediaRenderer:1";
pub const UPNP_TRANSPORT_PREFIX: &str = "urn:schemas-upnp-org:service:AVTransport:";
pub const UPNP_RENDERING_PREFIX: &str = "urn:schemas-upnp-org:service:RenderingControl:";
pub const UPNP_DLNA_FEATURES: &str =
    "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000";

const UPNP_MAX_XML_BYTES: usize = 256 * 1024;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SsdpResponse {
    pub location: String,
    pub usn: Option<String>,
    pub st: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct UpnpMediaRenderer {
    pub udn: String,
    pub friendly_name: String,
    pub transport_type: String,
    pub transport_url: String,
    pub rendering_type: Option<String>,
    pub rendering_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct UpnpCastMetadata {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub mime: String,
    pub size_bytes: u64,
    pub duration_ms: i64,
}

pub fn upnp_ssdp_search_request(target: &str) -> String {
    format!(
        "M-SEARCH * HTTP/1.1\r\nHOST: {UPNP_SSDP_ADDRESS}:{UPNP_SSDP_PORT}\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: {target}\r\n\r\n"
    )
}

/// Parses an SSDP `HTTP/1.x 200` discovery reply, extracting `LOCATION`, `USN`, and `ST`.
pub fn upnp_parse_ssdp_response(reply: &str) -> Option<SsdpResponse> {
    let mut lines = reply.lines().map(str::trim);
    let status = lines.next()?;
    if !status.starts_with("HTTP/1.") || !status.contains(" 200") {
        return None;
    }
    let mut location: Option<String> = None;
    let mut usn: Option<String> = None;
    let mut st: Option<String> = None;
    for line in lines {
        if let Some((key, val)) = line.split_once(':') {
            let val = val.trim();
            if key.eq_ignore_ascii_case("location") {
                if val
                    .get(..7)
                    .map(|p| p.eq_ignore_ascii_case("http://"))
                    .unwrap_or(false)
                {
                    location = Some(val.to_string());
                }
            } else if key.eq_ignore_ascii_case("usn") && !val.is_empty() {
                usn = Some(val.to_string());
            } else if key.eq_ignore_ascii_case("st") && !val.is_empty() {
                st = Some(val.to_string());
            }
        }
    }
    Some(SsdpResponse {
        location: location?,
        usn,
        st,
    })
}

pub fn upnp_escape_xml(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for ch in text.chars() {
        let code = ch as u32;
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&apos;"),
            _ if code < 0x20 && code != 9 && code != 10 && code != 13 => {}
            _ if code == 0xFFFE || code == 0xFFFF => {}
            _ => out.push(ch),
        }
    }
    out
}

fn upnp_unescape_xml(text: &str) -> String {
    text.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}

fn contains_forbidden_xml_decl(xml: &str) -> bool {
    let upper = xml.to_ascii_uppercase();
    upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY")
}

/// Finds the inner text of the first XML element matching `local_name`, ignoring namespace prefixes.
fn xml_first_tag_text<'a>(xml: &'a str, local_name: &str) -> Option<&'a str> {
    let bytes = xml.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        let Some(rel_lt) = xml[i..].find('<') else {
            break;
        };
        let lt = i + rel_lt;
        let Some(rel_gt) = xml[lt + 1..].find('>') else {
            break;
        };
        let gt = lt + 1 + rel_gt;
        let inner = xml[lt + 1..gt].trim();
        if inner.starts_with('/')
            || inner.starts_with('?')
            || inner.starts_with('!')
            || inner.ends_with('/')
        {
            i = gt + 1;
            continue;
        }
        let full_tag = inner
            .split(|c: char| c.is_ascii_whitespace())
            .next()
            .unwrap_or("");
        let tag_local = full_tag.split(':').next_back().unwrap_or(full_tag);
        if tag_local == local_name {
            let content_start = gt + 1;
            let close_needle = format!("</{full_tag}>");
            if let Some(rel_end) = xml[content_start..].find(&close_needle) {
                return Some(xml[content_start..content_start + rel_end].trim());
            }
            return None;
        }
        i = gt + 1;
    }
    None
}

/// Iterates over inner bodies of all XML elements matching `local_name`, ignoring namespace prefixes.
fn xml_all_tag_bodies<'a>(xml: &'a str, local_name: &str) -> Vec<&'a str> {
    let mut results = Vec::new();
    let mut i = 0;
    while i < xml.len() {
        let Some(rel_lt) = xml[i..].find('<') else {
            break;
        };
        let lt = i + rel_lt;
        let Some(rel_gt) = xml[lt + 1..].find('>') else {
            break;
        };
        let gt = lt + 1 + rel_gt;
        let inner = xml[lt + 1..gt].trim();
        if inner.starts_with('/')
            || inner.starts_with('?')
            || inner.starts_with('!')
            || inner.ends_with('/')
        {
            i = gt + 1;
            continue;
        }
        let full_tag = inner
            .split(|c: char| c.is_ascii_whitespace())
            .next()
            .unwrap_or("");
        let tag_local = full_tag.split(':').next_back().unwrap_or(full_tag);
        if tag_local == local_name {
            let content_start = gt + 1;
            let close_needle = format!("</{full_tag}>");
            if let Some(rel_end) = xml[content_start..].find(&close_needle) {
                results.push(&xml[content_start..content_start + rel_end]);
                i = content_start + rel_end + close_needle.len();
                continue;
            }
        }
        i = gt + 1;
    }
    results
}

fn resolve_relative_url(base: &str, control: &str) -> String {
    let c = control.trim();
    if c.starts_with("http://") || c.starts_with("https://") {
        return c.to_string();
    }
    if let Some((scheme, rest)) = base.split_once("://") {
        let authority = rest.split('/').next().unwrap_or(rest);
        if c.starts_with('/') {
            return format!("{scheme}://{authority}{c}");
        }
        let base_dir = base.rsplit_once('/').map(|(d, _)| d).unwrap_or(base);
        return format!("{base_dir}/{c}");
    }
    c.to_string()
}

/// Parses a UPnP device description XML for a MediaRenderer exposing `AVTransport`.
pub fn upnp_parse_device_description(xml: &str, location: &str) -> Option<UpnpMediaRenderer> {
    if xml.len() > UPNP_MAX_XML_BYTES || contains_forbidden_xml_decl(xml) {
        return None;
    }
    let base = xml_first_tag_text(xml, "URLBase")
        .filter(|s| !s.is_empty())
        .unwrap_or(location);

    let devices = xml_all_tag_bodies(xml, "device");
    for device in devices {
        let mut transport: Option<(String, String)> = None;
        let mut rendering: Option<(String, String)> = None;
        for service in xml_all_tag_bodies(device, "service") {
            let stype = xml_first_tag_text(service, "serviceType").unwrap_or("");
            let control = xml_first_tag_text(service, "controlURL").unwrap_or("");
            if stype.is_empty() || control.is_empty() {
                continue;
            }
            if transport.is_none() && stype.starts_with(UPNP_TRANSPORT_PREFIX) {
                transport = Some((stype.to_string(), resolve_relative_url(base, control)));
            } else if rendering.is_none() && stype.starts_with(UPNP_RENDERING_PREFIX) {
                rendering = Some((stype.to_string(), resolve_relative_url(base, control)));
            }
        }
        if let Some((transport_type, transport_url)) = transport {
            let udn = xml_first_tag_text(device, "UDN")
                .filter(|s| !s.is_empty())
                .unwrap_or(location);
            let friendly_name = xml_first_tag_text(device, "friendlyName")
                .filter(|s| !s.is_empty())
                .unwrap_or("Speaker");
            return Some(UpnpMediaRenderer {
                udn: upnp_unescape_xml(udn),
                friendly_name: upnp_unescape_xml(friendly_name),
                transport_type,
                transport_url,
                rendering_type: rendering.as_ref().map(|(t, _)| t.clone()),
                rendering_url: rendering.map(|(_, u)| u),
            });
        }
    }
    None
}

pub fn upnp_soap_envelope(service_type: &str, action: &str, arguments: &[(&str, &str)]) -> String {
    let mut out = String::new();
    out.push_str(r#"<?xml version="1.0" encoding="utf-8"?>"#);
    out.push_str(r#"<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" "#);
    out.push_str(r#"s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>"#);
    out.push_str("<u:");
    out.push_str(action);
    out.push_str(" xmlns:u=\"");
    out.push_str(&upnp_escape_xml(service_type));
    out.push_str("\">");
    for (name, value) in arguments {
        out.push('<');
        out.push_str(name);
        out.push('>');
        out.push_str(&upnp_escape_xml(value));
        out.push_str("</");
        out.push_str(name);
        out.push('>');
    }
    out.push_str("</u:");
    out.push_str(action);
    out.push_str("></s:Body></s:Envelope>");
    out
}

pub fn upnp_soap_set_av_transport_uri(
    service_type: &str,
    uri: &str,
    metadata_didl: &str,
) -> String {
    upnp_soap_envelope(
        service_type,
        "SetAVTransportURI",
        &[
            ("InstanceID", "0"),
            ("CurrentURI", uri),
            ("CurrentURIMetaData", metadata_didl),
        ],
    )
}

pub fn upnp_soap_play(service_type: &str) -> String {
    upnp_soap_envelope(service_type, "Play", &[("InstanceID", "0"), ("Speed", "1")])
}

pub fn upnp_soap_pause(service_type: &str) -> String {
    upnp_soap_envelope(service_type, "Pause", &[("InstanceID", "0")])
}

pub fn upnp_soap_stop(service_type: &str) -> String {
    upnp_soap_envelope(service_type, "Stop", &[("InstanceID", "0")])
}

pub fn upnp_soap_seek(service_type: &str, position_ms: i64) -> String {
    let target = upnp_format_time(position_ms);
    upnp_soap_envelope(
        service_type,
        "Seek",
        &[
            ("InstanceID", "0"),
            ("Unit", "REL_TIME"),
            ("Target", &target),
        ],
    )
}

pub fn upnp_soap_get_position_info(service_type: &str) -> String {
    upnp_soap_envelope(service_type, "GetPositionInfo", &[("InstanceID", "0")])
}

/// Extracts the text of the first element named `tag_name` in a SOAP reply (ignoring prefixes).
pub fn upnp_soap_value(reply: &str, tag_name: &str) -> Option<String> {
    if reply.len() > UPNP_MAX_XML_BYTES || contains_forbidden_xml_decl(reply) {
        return None;
    }
    xml_first_tag_text(reply, tag_name).map(upnp_unescape_xml)
}

pub fn upnp_format_time(ms: i64) -> String {
    let total = ms.max(0) / 1000;
    format!(
        "{}:{:02}:{:02}",
        total / 3600,
        (total / 60) % 60,
        total % 60
    )
}

/// Parses `H:MM:SS(.fff)`. Returns `None` for `NOT_IMPLEMENTED` or malformed values.
pub fn upnp_parse_time(text: &str) -> Option<i64> {
    let mut parts = text.trim().split(':');
    let hours: i64 = parts.next()?.parse().ok()?;
    let minutes: i64 = parts.next()?.parse().ok()?;
    let seconds: f64 = parts.next()?.parse().ok()?;
    if parts.next().is_some() {
        return None;
    }
    if hours < 0 || !(0..=59).contains(&minutes) || !(0.0..60.0).contains(&seconds) {
        return None;
    }
    Some((hours * 3600 + minutes * 60) * 1000 + (seconds * 1000.0) as i64)
}

pub fn upnp_didl_lite(url: &str, item: &UpnpCastMetadata) -> String {
    let mut out = String::new();
    out.push_str(
        r#"<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">"#,
    );
    out.push_str(r#"<item id="0" parentID="-1" restricted="1">"#);
    out.push_str("<dc:title>");
    out.push_str(&upnp_escape_xml(&item.title));
    out.push_str("</dc:title><dc:creator>");
    out.push_str(&upnp_escape_xml(&item.artist));
    out.push_str("</dc:creator><upnp:artist>");
    out.push_str(&upnp_escape_xml(&item.artist));
    out.push_str("</upnp:artist><upnp:album>");
    out.push_str(&upnp_escape_xml(&item.album));
    out.push_str("</upnp:album><upnp:class>object.item.audioItem.musicTrack</upnp:class>");
    out.push_str("<res protocolInfo=\"http-get:*:");
    out.push_str(&upnp_escape_xml(&item.mime));
    out.push(':');
    out.push_str(UPNP_DLNA_FEATURES);
    out.push('"');
    if item.size_bytes > 0 {
        out.push_str(&format!(" size=\"{}\"", item.size_bytes));
    }
    if item.duration_ms > 0 {
        out.push_str(&format!(
            " duration=\"{}.{:03}\"",
            upnp_format_time(item.duration_ms),
            item.duration_ms % 1000
        ));
    }
    out.push('>');
    out.push_str(&upnp_escape_xml(url));
    out.push_str("</res></item></DIDL-Lite>");
    out
}

// ============================================================================
// 4. GitHub Release SemVer Updater
// ============================================================================

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum UpdateChannel {
    Stable,
    Beta,
    Nightly,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ReleaseAbi {
    ArmV7,
    ArmV8,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct GitHubReleaseAsset {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub browser_download_url: String,
    #[serde(default)]
    pub digest: Option<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct GitHubReleasePayload {
    #[serde(default)]
    pub tag_name: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub body: String,
    #[serde(default)]
    pub html_url: String,
    #[serde(default)]
    pub published_at: String,
    #[serde(default)]
    pub prerelease: bool,
    #[serde(default)]
    pub draft: bool,
    #[serde(default)]
    pub assets: Vec<GitHubReleaseAsset>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SelectedRelease {
    pub update_available: bool,
    pub latest_version: String,
    pub release_title: String,
    pub changelog_markdown: String,
    pub download_or_page_url: String,
    pub published_date: String,
    pub apk_sha256: String,
    pub matched_asset_name: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParsedSemver {
    pub core: Vec<u64>,
    pub pre: Vec<String>,
}

/// Parses a SemVer-style version string (e.g. `v1.0.17-nightly.2`).
pub fn semver_parse(raw: &str) -> ParsedSemver {
    let stripped = raw
        .trim()
        .strip_prefix('v')
        .or_else(|| raw.trim().strip_prefix('V'))
        .unwrap_or(raw.trim());
    let no_build = stripped.split('+').next().unwrap_or(stripped);
    let (core_str, pre_str) = match no_build.split_once('-') {
        Some((c, p)) => (c, p),
        None => (no_build, ""),
    };
    let core = core_str
        .split('.')
        .map(|part| {
            let digits: String = part.chars().filter(|c| c.is_ascii_digit()).collect();
            digits.parse::<u64>().unwrap_or(0)
        })
        .collect();
    let pre = pre_str
        .split('.')
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .collect();
    ParsedSemver { core, pre }
}

/// Compares `candidate` against `current` following SemVer precedence rules.
/// Returns `Ordering::Greater` if `candidate > current`.
fn prerelease_rank(label: &str) -> Option<u8> {
    match label {
        "nightly" => Some(0),
        "alpha" => Some(1),
        "beta" => Some(2),
        "rc" => Some(3),
        _ => None,
    }
}

pub fn semver_compare(candidate: &str, current: &str) -> Ordering {
    let a = semver_parse(candidate);
    let b = semver_parse(current);
    let max_core = a.core.len().max(b.core.len());
    for i in 0..max_core {
        let av = a.core.get(i).copied().unwrap_or(0);
        let bv = b.core.get(i).copied().unwrap_or(0);
        match av.cmp(&bv) {
            Ordering::Equal => {}
            ord => return ord,
        }
    }
    if a.pre.is_empty() || b.pre.is_empty() {
        return a.pre.is_empty().cmp(&b.pre.is_empty());
    }
    let max_pre = a.pre.len().max(b.pre.len());
    for i in 0..max_pre {
        let (Some(ap), Some(bp)) = (a.pre.get(i), b.pre.get(i)) else {
            return a.pre.len().cmp(&b.pre.len());
        };
        let a_num = ap.parse::<u64>().ok();
        let b_num = bp.parse::<u64>().ok();
        let ord = match (a_num, b_num) {
            (Some(an), Some(bn)) => an.cmp(&bn),
            (Some(_), None) => Ordering::Less,
            (None, Some(_)) => Ordering::Greater,
            (None, None) => {
                let al = ap.to_ascii_lowercase();
                let bl = bp.to_ascii_lowercase();
                match (prerelease_rank(&al), prerelease_rank(&bl)) {
                    (Some(ar), Some(br)) => ar.cmp(&br),
                    _ => al.cmp(&bl),
                }
            }
        };
        if ord != Ordering::Equal {
            return ord;
        }
    }
    Ordering::Equal
}

/// Extracts the release channel suffix (`None` for stable, `Some("beta")` or `Some("nightly")`).
/// Returns `Err(())` if the tag does not match Dazz It!'s release naming scheme.
fn parse_release_tag_kind(tag: &str) -> Result<Option<&'static str>, ()> {
    let s = tag.trim();
    let s = s
        .strip_prefix('v')
        .or_else(|| s.strip_prefix('V'))
        .unwrap_or(s);
    let (core, pre) = match s.split_once('-') {
        Some((c, p)) => (c, Some(p)),
        None => (s, None),
    };
    let core_parts: Vec<&str> = core.split('.').collect();
    if core_parts.len() != 3
        || !core_parts
            .iter()
            .all(|p| !p.is_empty() && p.bytes().all(|b| b.is_ascii_digit()))
    {
        return Err(());
    }
    match pre {
        None => Ok(None),
        Some(p) => {
            let (kind, num) = p.split_once('.').ok_or(())?;
            if num.is_empty() || !num.bytes().all(|b| b.is_ascii_digit()) {
                return Err(());
            }
            if kind.eq_ignore_ascii_case("beta") {
                Ok(Some("beta"))
            } else if kind.eq_ignore_ascii_case("nightly") {
                Ok(Some("nightly"))
            } else {
                Err(())
            }
        }
    }
}

pub fn semver_channel_allows(
    tag: &str,
    prerelease: bool,
    draft: bool,
    channel: UpdateChannel,
) -> bool {
    if draft {
        return false;
    }
    match parse_release_tag_kind(tag) {
        Ok(None) => !prerelease,
        Ok(Some("beta")) => channel != UpdateChannel::Stable,
        Ok(Some("nightly")) => channel == UpdateChannel::Nightly,
        _ => false,
    }
}

pub fn match_abi_asset(
    assets: &[GitHubReleaseAsset],
    abi: ReleaseAbi,
) -> Option<&GitHubReleaseAsset> {
    assets
        .iter()
        .filter(|a| a.name.to_ascii_lowercase().ends_with(".apk"))
        .find(|a| {
            let lower = a.name.to_ascii_lowercase();
            match abi {
                ReleaseAbi::ArmV8 => lower.contains("armv8") || lower.contains("arm64"),
                ReleaseAbi::ArmV7 => lower.contains("armv7") || lower.contains("armeabi"),
            }
        })
}

/// Selects the highest eligible release for `channel` (and steadier channels) using `semver_compare`.
pub fn select_best_release(
    releases: &[GitHubReleasePayload],
    channel: UpdateChannel,
    current_version: &str,
    abi: ReleaseAbi,
) -> Option<SelectedRelease> {
    let best = releases
        .iter()
        .filter(|r| semver_channel_allows(&r.tag_name, r.prerelease, r.draft, channel))
        .max_by(|a, b| semver_compare(&a.tag_name, &b.tag_name))?;

    let version = if best.tag_name.trim().is_empty() {
        best.name.trim()
    } else {
        best.tag_name.trim()
    };
    let update_available = semver_compare(version, current_version) == Ordering::Greater;
    let apk = match_abi_asset(&best.assets, abi);
    let apk_sha256 = apk
        .and_then(|a| a.digest.as_deref())
        .and_then(|d| {
            d.get(..7)
                .filter(|p| p.eq_ignore_ascii_case("sha256:"))
                .map(|_| d[7..].to_string())
        })
        .unwrap_or_default();
    let download_or_page_url = apk
        .map(|a| a.browser_download_url.clone())
        .filter(|u| !u.is_empty())
        .unwrap_or_else(|| best.html_url.clone());

    Some(SelectedRelease {
        update_available,
        latest_version: version.to_string(),
        release_title: if best.name.trim().is_empty() {
            version.to_string()
        } else {
            best.name.clone()
        },
        changelog_markdown: if best.body.trim().is_empty() {
            "No changelog notes provided.".to_string()
        } else {
            best.body.clone()
        },
        download_or_page_url,
        published_date: best.published_at.chars().take(10).collect(),
        apk_sha256,
        matched_asset_name: apk.map(|a| a.name.clone()),
    })
}

pub fn select_best_release_from_json(
    raw_json: &str,
    channel: UpdateChannel,
    current_version: &str,
    abi: ReleaseAbi,
) -> Result<Option<SelectedRelease>, String> {
    let releases: Vec<GitHubReleasePayload> =
        serde_json::from_str(raw_json).map_err(|e| format!("Invalid releases JSON: {e}"))?;
    Ok(select_best_release(
        &releases,
        channel,
        current_version,
        abi,
    ))
}

pub fn should_prompt_update(
    latest_version: &str,
    current_version: &str,
    never_remind_version: &str,
    snoozed_until_ms: i64,
    now_ms: i64,
) -> bool {
    semver_compare(latest_version, current_version) == Ordering::Greater
        && (never_remind_version.trim().is_empty()
            || semver_compare(latest_version, never_remind_version) == Ordering::Greater)
        && snoozed_until_ms <= now_ms
}

pub fn normalize_github_repo_slug(raw: &str) -> String {
    let s = raw.trim();
    let s = s
        .strip_prefix("https://github.com/")
        .or_else(|| s.strip_prefix("http://github.com/"))
        .unwrap_or(s)
        .trim_matches('/');
    let parts: Vec<&str> = s.split('/').filter(|p| !p.is_empty()).collect();
    if parts.len() >= 2 {
        format!("{}/{}", parts[0], parts[1])
    } else {
        String::new()
    }
}

// ============================================================================
// 5. DNS-over-HTTPS (DoH) Config Validator
// ============================================================================

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum DohPreset {
    Cloudflare,
    Quad9,
    AdGuard,
    Custom,
}

impl DohPreset {
    pub fn endpoint_url(self) -> Option<&'static str> {
        match self {
            DohPreset::Cloudflare => Some("https://cloudflare-dns.com/dns-query"),
            DohPreset::Quad9 => Some("https://dns.quad9.net/dns-query"),
            DohPreset::AdGuard => Some("https://dns.adguard-dns.com/dns-query"),
            DohPreset::Custom => None,
        }
    }

    pub fn bootstrap_ips(self) -> &'static [&'static str] {
        match self {
            DohPreset::Cloudflare => &["1.1.1.1", "1.0.0.1"],
            DohPreset::Quad9 => &["9.9.9.9", "149.112.112.112"],
            DohPreset::AdGuard => &["94.140.14.14", "94.140.15.15"],
            DohPreset::Custom => &[],
        }
    }
}

/// Strictly validates and normalizes a DNS-over-HTTPS endpoint URL (matching `DnsOverHttpsConfig.kt`).
/// Allows `https://` only and rejects credentials, queries, fragments, unspecified hosts, and traversal.
pub fn validate_doh_endpoint(raw_url: &str) -> Result<String, String> {
    let parsed = parse_base_url(raw_url)?;
    if parsed.scheme != "https" {
        return Err("DoH endpoint URL must use https://".into());
    }
    if parsed.host == "0.0.0.0" || parsed.host == "[::]" {
        return Err("DoH endpoint URL must not use an unspecified address".into());
    }
    if parsed.path.split('/').any(|seg| seg == "..") {
        return Err("DoH endpoint path must not contain traversal segments".into());
    }
    Ok(format_normalized_url(&parsed, None))
}

// ============================================================================
// Tests
// ============================================================================

#[cfg(test)]
mod tests {
    use super::*;

    fn test_subsonic_config(base_url: &str) -> SubsonicConfig {
        SubsonicConfig {
            id: "srv1".to_string(),
            name: "Navidrome".to_string(),
            base_url: base_url.to_string(),
            username: "alice".to_string(),
            password: "secret".to_string(),
            use_legacy_auth: false,
            allow_insecure_http: false,
        }
    }

    // --- RFC 1321 MD5 official test vectors ---
    #[test]
    fn md5_rfc1321_vectors() {
        assert_eq!(md5_hex(b""), "d41d8cd98f00b204e9800998ecf8427e");
        assert_eq!(md5_hex(b"a"), "0cc175b9c0f1b6a831c399e269772661");
        assert_eq!(md5_hex(b"abc"), "900150983cd24fb0d6963f7d28e17f72");
        assert_eq!(
            md5_hex(b"message digest"),
            "f96b697d7cb7938d525a2f31aaf161d0"
        );
        assert_eq!(
            md5_hex(b"abcdefghijklmnopqrstuvwxyz"),
            "c3fcd3d76192e4007dfb496cca67e13b"
        );
        assert_eq!(
            md5_hex(b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"),
            "d174ab98d277d9f5a5611c2c9f419d9f"
        );
    }

    // --- Subsonic ---
    #[test]
    fn subsonic_url_validation_and_localhost() {
        assert_eq!(
            subsonic_normalize_base_url("https://music.example.com:443/rest/", false).unwrap(),
            "https://music.example.com"
        );
        assert_eq!(
            subsonic_normalize_base_url("https://music.example.com/sub/rest", false).unwrap(),
            "https://music.example.com/sub"
        );
        assert_eq!(
            subsonic_normalize_base_url("http://localhost:4533/", false).unwrap(),
            "http://localhost:4533"
        );
        assert_eq!(
            subsonic_normalize_base_url("http://127.0.0.1:4533", false).unwrap(),
            "http://127.0.0.1:4533"
        );
        assert_eq!(
            subsonic_normalize_base_url("http://[::1]:4533", false).unwrap(),
            "http://[::1]:4533"
        );
        assert!(subsonic_normalize_base_url("http://music.example.com", false).is_err());
        assert!(subsonic_normalize_base_url("http://music.example.com", true).is_ok());
        assert!(subsonic_normalize_base_url("https://user:pass@music.example.com", false).is_err());
        assert!(subsonic_normalize_base_url("https://music.example.com?foo=bar", false).is_err());
    }

    #[test]
    fn subsonic_token_and_url_builders() {
        let cfg = test_subsonic_config("https://music.example.com");
        let stream = subsonic_stream_url(&cfg, "song-42", "abc123").unwrap();
        let expected_token = md5_hex(b"secretabc123");
        assert!(stream.starts_with("https://music.example.com/rest/stream.view?"));
        assert!(stream.contains(&format!("t={expected_token}")));
        assert!(stream.contains("s=abc123"));
        assert!(stream.contains("format=raw"));
        assert!(stream.contains("id=song-42"));

        assert!(subsonic_ping_url(&cfg, "abc123")
            .unwrap()
            .contains("ping.view?"));
        assert!(subsonic_get_artists_url(&cfg, "abc123")
            .unwrap()
            .contains("getArtists.view?"));
        assert!(subsonic_get_artist_url(&cfg, "ar1", "abc123")
            .unwrap()
            .contains("getArtist.view?"));
        assert!(subsonic_get_album_url(&cfg, "al1", "abc123")
            .unwrap()
            .contains("getAlbum.view?"));
        assert!(subsonic_get_playlists_url(&cfg, "abc123")
            .unwrap()
            .contains("getPlaylists.view?"));
        assert!(subsonic_get_playlist_url(&cfg, "pl1", "abc123")
            .unwrap()
            .contains("getPlaylist.view?"));
        assert!(subsonic_get_starred2_url(&cfg, "abc123")
            .unwrap()
            .contains("getStarred2.view?"));
        assert!(subsonic_search3_url(&cfg, "hi res", 10, 5, 2, "abc123")
            .unwrap()
            .contains("query=hi%20res"));
        assert!(subsonic_cover_art_url(&cfg, "cov1", 512, "abc123")
            .unwrap()
            .contains("size=512"));

        assert!(
            subsonic_build_endpoint_url(&cfg, "ping.view", &[("t", "override")], "abc123").is_err()
        );
        let mut legacy = cfg.clone();
        legacy.use_legacy_auth = true;
        assert!(subsonic_ping_url(&legacy, "abc123").is_err());
    }

    #[test]
    fn opaque_ref_and_redaction_never_leak_creds() {
        let r = encode_opaque_track_ref(ServerKind::Subsonic, "srv1", "song99").unwrap();
        assert_eq!(r, "subsonic:srv1:song99");
        let parsed = decode_opaque_track_ref(&r).unwrap();
        assert_eq!(parsed.kind, ServerKind::Subsonic);
        assert_eq!(parsed.server_id, "srv1");
        assert_eq!(parsed.song_id, "song99");

        assert!(decode_opaque_track_ref("subsonic:https://evil.com:123").is_none());
        assert!(decode_opaque_track_ref("subsonic:srv1:123?t=deadbeef").is_none());
        assert!(encode_opaque_track_ref(ServerKind::Jellyfin, "srv1", "id?api_key=xyz").is_err());

        let redacted = redact_sensitive_urls(
            "failed GET https://music.example.com/rest/stream.view?u=alice&t=abc&s=xyz timeout",
        );
        assert_eq!(redacted, "failed GET [private link] timeout");
        let safe = redact_sensitive_urls("ok https://music.example.com/cover.jpg");
        assert_eq!(safe, "ok https://music.example.com/cover.jpg");
    }

    #[test]
    fn subsonic_json_parsers() {
        let ping = subsonic_parse_ping(
            r#"{"subsonic-response":{"status":"ok","type":"navidrome","serverVersion":"0.53.0","openSubsonic":true}}"#,
        )
        .unwrap();
        assert!(ping.ok);
        assert!(ping.open_subsonic);
        assert_eq!(ping.label(), "navidrome 0.53.0");

        let artists = subsonic_parse_artists(
            r#"{"subsonic-response":{"status":"ok","artists":{"index":[{"name":"A","artist":{"id":"1","name":"Alpha","albumCount":2}}]}}}"#,
        )
        .unwrap();
        assert_eq!(artists.len(), 1);
        assert_eq!(artists[0].letter, "A");

        let songs = subsonic_parse_album_songs(
            r#"{"subsonic-response":{"status":"ok","album":{"song":[{"id":"s1","title":"Track 1","duration":180,"samplingRate":96000,"bitDepth":24,"suffix":"flac","replayGain":{"trackGain":-6.5}},{"id":"v1","title":"Video","isVideo":true}]}}}"#,
        )
        .unwrap();
        assert_eq!(songs.len(), 1);
        assert_eq!(songs[0].sample_rate_hz, 96_000);
        assert_eq!(songs[0].bit_depth, 24);
        assert_eq!(songs[0].replay_gain_track_db, Some(-6.5));

        let err = subsonic_parse_artists(
            r#"{"subsonic-response":{"status":"failed","error":{"code":40,"message":"bad"}}}"#,
        )
        .unwrap_err();
        assert_eq!(err.message, "Wrong username or password");
    }

    // --- Jellyfin ---
    #[test]
    fn jellyfin_header_urls_and_json_parsers() {
        let header = jellyfin_authorization_header(Some("tok-123"));
        assert!(header.starts_with("MediaBrowser Client=\"Dazzit\""));
        assert!(header.ends_with(", Token=\"tok-123\""));

        let cfg = JellyfinConfig {
            id: "jf1".to_string(),
            name: "Home JF".to_string(),
            base_url: "https://jf.example.com/".to_string(),
            username: "bob".to_string(),
            access_token: "tok-123".to_string(),
            user_id: "u1".to_string(),
            allow_insecure_http: false,
        };
        let stream = jellyfin_stream_url(&cfg, "item-9").unwrap();
        assert_eq!(
            stream,
            "https://jf.example.com/Audio/item-9/stream?static=true"
        );
        assert!(!stream.contains("tok-123"));
        assert!(jellyfin_cover_art_url(&cfg, "item-9", 512)
            .unwrap()
            .contains("maxWidth=512"));

        let page = jellyfin_parse_page(
            r#"{"TotalRecordCount":1,"Items":[{"Id":"t1","Name":"Song","Type":"Audio","Artists":["Band"],"Album":"LP","RunTimeTicks":2400000000,"Container":"mov,mp4,m4a","MediaStreams":[{"Type":"Audio","Codec":"alac","SampleRate":48000,"BitDepth":24,"Channels":2,"BitRate":1411000}]}]}"#,
        )
        .unwrap();
        assert_eq!(page.total_record_count, 1);
        let songs = jellyfin_parse_songs(&page.items);
        assert_eq!(songs.len(), 1);
        assert_eq!(songs[0].suffix, "alac");
        assert_eq!(songs[0].duration_ms, 240_000);
        assert_eq!(songs[0].sample_rate_hz, 48_000);
        assert_eq!(songs[0].bitrate_kbps, 1411);
    }

    // --- UPnP / DLNA ---
    #[test]
    fn upnp_ssdp_device_and_soap_roundtrip() {
        let req = upnp_ssdp_search_request(UPNP_RENDERER_DEVICE);
        assert!(req.contains("M-SEARCH * HTTP/1.1\r\n"));
        assert!(req.contains(UPNP_RENDERER_DEVICE));

        let reply = "HTTP/1.1 200 OK\r\n\
                     LOCATION: http://192.168.1.42:8080/desc.xml\r\n\
                     USN: uuid:1234::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\
                     ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n";
        let ssdp = upnp_parse_ssdp_response(reply).unwrap();
        assert_eq!(ssdp.location, "http://192.168.1.42:8080/desc.xml");
        assert!(ssdp.usn.unwrap().starts_with("uuid:1234"));
        assert!(upnp_parse_ssdp_response("HTTP/1.1 404 Not Found\r\n").is_none());

        let desc = r#"<root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <UDN>uuid:abc</UDN>
            <friendlyName>Living Room &amp; Studio</friendlyName>
            <serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                <controlURL>/upnp/control/AVTransport1</controlURL>
            </service></serviceList>
        </device></root>"#;
        let renderer = upnp_parse_device_description(desc, &ssdp.location).unwrap();
        assert_eq!(renderer.friendly_name, "Living Room & Studio");
        assert_eq!(
            renderer.transport_url,
            "http://192.168.1.42:8080/upnp/control/AVTransport1"
        );
        assert!(upnp_parse_device_description("<!DOCTYPE foo><root/>", &ssdp.location).is_none());

        let didl = upnp_didl_lite(
            "http://192.168.1.10:9000/track.flac",
            &UpnpCastMetadata {
                title: "A & B".to_string(),
                artist: "Artist".to_string(),
                album: "Album".to_string(),
                mime: "audio/flac".to_string(),
                size_bytes: 12345,
                duration_ms: 185_500,
            },
        );
        let set_uri = upnp_soap_set_av_transport_uri(
            &renderer.transport_type,
            "http://192.168.1.10:9000/track.flac",
            &didl,
        );
        assert!(set_uri.contains("SetAVTransportURI"));
        assert!(upnp_soap_play(&renderer.transport_type).contains("<Speed>1</Speed>"));
        assert!(upnp_soap_pause(&renderer.transport_type).contains("u:Pause"));
        assert!(upnp_soap_stop(&renderer.transport_type).contains("u:Stop"));
        assert!(upnp_soap_seek(&renderer.transport_type, 95_000).contains("0:01:35"));
        assert!(upnp_soap_get_position_info(&renderer.transport_type).contains("GetPositionInfo"));

        let pos_reply = r#"<s:Envelope><s:Body><u:GetPositionInfoResponse><RelTime>0:01:35</RelTime></u:GetPositionInfoResponse></s:Body></s:Envelope>"#;
        let rel = upnp_soap_value(pos_reply, "RelTime").unwrap();
        assert_eq!(upnp_parse_time(&rel), Some(95_000));
        assert_eq!(upnp_parse_time("NOT_IMPLEMENTED"), None);
    }

    // --- SemVer Updater ---
    #[test]
    fn semver_ordering_and_channel_gating() {
        assert_eq!(
            semver_compare("v1.0.17-nightly.1", "v1.0.16-nightly.9"),
            Ordering::Greater
        );
        assert_eq!(semver_compare("v2.0.0", "v2.0.0-beta.1"), Ordering::Greater);
        assert_eq!(
            semver_compare("v2.0.0-beta.1", "v2.0.0-nightly.9"),
            Ordering::Greater
        );
        assert_eq!(
            semver_compare("v1.0.17-nightly.2", "v1.0.17-nightly.2"),
            Ordering::Equal
        );

        let releases = r#"[
            {"tag_name":"v1.0.18-nightly.1","name":"Nightly 1","prerelease":true,"draft":false,
             "assets":[{"name":"DazzIt.-v1.0.18-nightly.1-armv8-Android8+.apk","browser_download_url":"https://example.com/v8.apk","digest":"sha256:deadbeef"},
                       {"name":"DazzIt.-v1.0.18-nightly.1-armv7-Android8+.apk","browser_download_url":"https://example.com/v7.apk"}]},
            {"tag_name":"v1.0.17-beta.1","name":"Beta 1","prerelease":true,"draft":false,"assets":[]},
            {"tag_name":"v1.0.16","name":"Stable 16","prerelease":false,"draft":false,"assets":[]},
            {"tag_name":"v2.0.0","name":"Draft 2","prerelease":false,"draft":true,"assets":[]}
        ]"#;

        let stable = select_best_release_from_json(
            releases,
            UpdateChannel::Stable,
            "v1.0.15",
            ReleaseAbi::ArmV8,
        )
        .unwrap()
        .unwrap();
        assert_eq!(stable.latest_version, "v1.0.16");
        assert!(stable.update_available);

        let beta = select_best_release_from_json(
            releases,
            UpdateChannel::Beta,
            "v1.0.16",
            ReleaseAbi::ArmV8,
        )
        .unwrap()
        .unwrap();
        assert_eq!(beta.latest_version, "v1.0.17-beta.1");

        let nightly = select_best_release_from_json(
            releases,
            UpdateChannel::Nightly,
            "v1.0.17-nightly.2",
            ReleaseAbi::ArmV8,
        )
        .unwrap()
        .unwrap();
        assert_eq!(nightly.latest_version, "v1.0.18-nightly.1");
        assert_eq!(nightly.apk_sha256, "deadbeef");
        assert_eq!(nightly.download_or_page_url, "https://example.com/v8.apk");

        let nightly_v7 = select_best_release_from_json(
            releases,
            UpdateChannel::Nightly,
            "v1.0.17-nightly.2",
            ReleaseAbi::ArmV7,
        )
        .unwrap()
        .unwrap();
        assert_eq!(
            nightly_v7.download_or_page_url,
            "https://example.com/v7.apk"
        );
    }

    // --- DoH ---
    #[test]
    fn doh_endpoint_validation() {
        assert_eq!(
            validate_doh_endpoint(DohPreset::Cloudflare.endpoint_url().unwrap()).unwrap(),
            "https://cloudflare-dns.com/dns-query"
        );
        assert_eq!(
            validate_doh_endpoint("https://dns.example.com:443/dns-query/").unwrap(),
            "https://dns.example.com/dns-query"
        );
        assert!(validate_doh_endpoint("http://dns.example.com/dns-query").is_err());
        assert!(validate_doh_endpoint("https://user:pass@dns.example.com/dns-query").is_err());
        assert!(validate_doh_endpoint("https://dns.example.com/dns-query?name=a").is_err());
        assert!(validate_doh_endpoint("https://0.0.0.0/dns-query").is_err());
        assert!(validate_doh_endpoint("https://[::]/dns-query").is_err());
        assert!(validate_doh_endpoint("https://dns.example.com/../secret").is_err());
        assert!(validate_doh_endpoint("https://.example.com/dns-query").is_err());
    }
}
