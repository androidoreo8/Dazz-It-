//! Clean-room InnerTube `/youtubei/v1/player` protocol foundation for YouTube Music
//! audio stream resolution.
//!
//! Pure `std` + `serde` + `serde_json` only (zero network I/O, zero external crates).
//! Designed behind the pluggable [`StreamResolver`] trait so callers supply their own
//! HTTP transport or substitute an alternative backend.
//!
//! The `VISIONOS` and `WEB` client values come from YouTube.js, MIT License,
//! Copyright (c) 2021 LuanRT, <https://github.com/LuanRT/YouTube.js>.

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::cmp::Ordering;
use std::fmt;

/// Default InnerTube player endpoint URL for YouTube Music.
pub const DEFAULT_PLAYER_ENDPOINT_URL: &str =
    "https://music.youtube.com/youtubei/v1/player?prettyPrint=false";

const YOUTUBE_ORIGIN: &str = "https://www.youtube.com";

/// Default YouTube Music origin header value.
const DEFAULT_YTM_ORIGIN: &str = "https://music.youtube.com";

/// Default YouTube Music referer header value.
const DEFAULT_YTM_REFERER: &str = "https://music.youtube.com/";

/// Supported InnerTube client identities for `/youtubei/v1/player`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum InnerTubeClient {
    AndroidMusic,
    IosMusic,
    WebRemix,
    /// Answers guests with direct links, but only alongside a guest ID (`visitor_data`).
    VisionOs,
}

impl InnerTubeClient {
    /// Parses a client identifier leniently, defaulting to [`InnerTubeClient::AndroidMusic`].
    pub fn from_str_lossy(raw: &str) -> Self {
        match raw.trim().to_ascii_lowercase().replace('-', "_").as_str() {
            "ios_music" | "iosmusic" | "ios" => Self::IosMusic,
            "web_remix" | "webremix" | "web" => Self::WebRemix,
            "visionos" => Self::VisionOs,
            "android_music" | "androidmusic" | "android" => Self::AndroidMusic,
            _ => Self::AndroidMusic,
        }
    }

    /// InnerTube `context.client.clientName` value.
    pub fn client_name(self) -> &'static str {
        match self {
            Self::AndroidMusic => "ANDROID_MUSIC",
            Self::IosMusic => "IOS_MUSIC",
            Self::WebRemix => "WEB_REMIX",
            Self::VisionOs => "VISIONOS",
        }
    }

    /// InnerTube `context.client.clientVersion` value.
    pub fn client_version(self) -> &'static str {
        match self {
            Self::AndroidMusic => "7.21.50",
            Self::IosMusic => "7.21.1",
            Self::WebRemix => "1.20250101.01.00",
            Self::VisionOs => "1.02",
        }
    }

    /// Numeric `X-YouTube-Client-Name` header ID.
    pub fn client_id_header(self) -> &'static str {
        match self {
            Self::AndroidMusic => "21",
            Self::IosMusic => "26",
            Self::WebRemix => "67",
            Self::VisionOs => "101",
        }
    }

    /// HTTP `User-Agent` matching the client profile.
    pub fn user_agent(self) -> &'static str {
        match self {
            Self::AndroidMusic => {
                "com.google.android.apps.youtube.music/7.21.50 (Linux; U; Android 14) gzip"
            }
            Self::IosMusic => {
                "com.google.ios.youtubemusic/7.21.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X)"
            }
            Self::WebRemix => {
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            Self::VisionOs => {
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
            }
        }
    }

    /// Default `/youtubei/v1/player` endpoint URL.
    pub fn endpoint_url(self) -> &'static str {
        match self {
            Self::VisionOs => "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
            _ => DEFAULT_PLAYER_ENDPOINT_URL,
        }
    }
}

/// Serialized HTTP request specification for an InnerTube player call.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlayerRequestSpec {
    pub url: String,
    pub body_json: String,
    pub headers: Vec<(String, String)>,
}

/// Errors produced during InnerTube request construction, response parsing, or stream selection.
///
/// Error messages never echo auth tokens, cookies, visitor data, or page IDs.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum ResolverError {
    InvalidVideoId,
    Unplayable { status: String, reason: String },
    AgeRestricted,
    CipherRequired,
    NoAudioStreams,
    MalformedJson { message: String },
    AllStreamsExpired,
}

impl fmt::Display for ResolverError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::InvalidVideoId => f.write_str("Invalid video ID"),
            Self::Unplayable { status, reason } => {
                if reason.is_empty() {
                    write!(f, "Stream unplayable ({status})")
                } else {
                    write!(f, "Stream unplayable ({status}): {reason}")
                }
            }
            Self::AgeRestricted => f.write_str("Content is age-restricted"),
            Self::CipherRequired => {
                f.write_str("Only cipher-protected audio streams are available")
            }
            Self::NoAudioStreams => f.write_str("No audio streams available"),
            Self::MalformedJson { message } => write!(f, "Malformed player JSON: {message}"),
            Self::AllStreamsExpired => f.write_str("All available audio streams have expired"),
        }
    }
}

impl std::error::Error for ResolverError {}

/// Single resolved media stream parsed from `streamingData`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ResolvedAudioStream {
    pub itag: u32,
    pub mime_type: String,
    pub codec: String,
    pub bitrate_bps: u32,
    pub sample_rate_hz: Option<u32>,
    pub channels: Option<u8>,
    pub content_length: Option<u64>,
    pub duration_ms: Option<u64>,
    pub url: String,
    pub expires_epoch_s: Option<u64>,
    pub is_opus: bool,
    pub is_aac: bool,
    pub is_audio_only: bool,
    pub loudness_db: Option<f32>,
}

/// Selection rules applied by [`select_best_audio_stream`].
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct StreamSelectionPolicy {
    pub prefer_opus: bool,
    /// Maximum target bitrate in bits per second. `0` means unlimited.
    pub max_bitrate_bps: u32,
    /// Current Unix timestamp in seconds for expiry checks, if known.
    pub now_epoch_s: Option<u64>,
}

impl Default for StreamSelectionPolicy {
    fn default() -> Self {
        Self {
            prefer_opus: true,
            max_bitrate_bps: 0,
            now_epoch_s: None,
        }
    }
}

/// Parsed player metadata and direct-URL streams from `/youtubei/v1/player`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ResolvedPlayerResponse {
    pub video_id: String,
    pub title: String,
    pub author: String,
    pub duration_ms: Option<u64>,
    pub streams: Vec<ResolvedAudioStream>,
    /// `true` when one or more audio-only formats used `signatureCipher` / `cipher`.
    pub has_cipher_only_streams: bool,
}

/// Pluggable resolver interface for fetching and selecting an audio stream.
pub trait StreamResolver {
    fn resolve_stream(
        &self,
        video_id: &str,
        policy: &StreamSelectionPolicy,
        transport: &mut dyn FnMut(&PlayerRequestSpec) -> Result<String, ResolverError>,
    ) -> Result<ResolvedAudioStream, ResolverError>;
}

/// Default InnerTube `/youtubei/v1/player` implementation of [`StreamResolver`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct InnerTubeResolver {
    pub client: InnerTubeClient,
    pub visitor_data: Option<String>,
    pub sapisidhash_auth: Option<String>,
    pub page_id: Option<String>,
}

impl InnerTubeResolver {
    pub fn new(client: InnerTubeClient) -> Self {
        Self {
            client,
            visitor_data: None,
            sapisidhash_auth: None,
            page_id: None,
        }
    }
}

impl StreamResolver for InnerTubeResolver {
    fn resolve_stream(
        &self,
        video_id: &str,
        policy: &StreamSelectionPolicy,
        transport: &mut dyn FnMut(&PlayerRequestSpec) -> Result<String, ResolverError>,
    ) -> Result<ResolvedAudioStream, ResolverError> {
        let req = build_player_request(
            video_id,
            self.client,
            self.visitor_data.as_deref(),
            self.sapisidhash_auth.as_deref(),
            self.page_id.as_deref(),
        )?;
        let response_json = transport(&req)?;
        let parsed = parse_player_response(&response_json)?;
        select_best_audio_stream(&parsed.streams, policy).cloned()
    }
}

/// Validates a YouTube video ID strictly: 6..=20 ASCII bytes in `[A-Za-z0-9_-]`.
fn is_valid_video_id(video_id: &str) -> bool {
    let bytes = video_id.as_bytes();
    (6..=20).contains(&bytes.len())
        && bytes
            .iter()
            .all(|b| b.is_ascii_alphanumeric() || *b == b'_' || *b == b'-')
}

/// Trims an optional string and returns `None` if blank.
fn non_empty_trimmed(opt: Option<&str>) -> Option<&str> {
    opt.map(str::trim).filter(|s| !s.is_empty())
}

/// Builds a `/youtubei/v1/player` POST request specification without performing network I/O.
pub fn build_player_request(
    video_id: &str,
    client: InnerTubeClient,
    visitor_data: Option<&str>,
    sapisidhash_auth: Option<&str>,
    page_id: Option<&str>,
) -> Result<PlayerRequestSpec, ResolverError> {
    if !is_valid_video_id(video_id) {
        return Err(ResolverError::InvalidVideoId);
    }

    let visitor_data = non_empty_trimmed(visitor_data);
    let sapisidhash_auth = non_empty_trimmed(sapisidhash_auth);
    let page_id = non_empty_trimmed(page_id);

    let mut client_obj = json!({
        "clientName": client.client_name(),
        "clientVersion": client.client_version(),
        "hl": "en",
        "gl": "US",
    });

    if let Some(map) = client_obj.as_object_mut() {
        match client {
            InnerTubeClient::AndroidMusic => {
                map.insert("osName".to_string(), json!("Android"));
                map.insert("osVersion".to_string(), json!("14"));
                map.insert("androidSdkVersion".to_string(), json!(34));
                map.insert("platform".to_string(), json!("MOBILE"));
            }
            InnerTubeClient::IosMusic => {
                map.insert("deviceMake".to_string(), json!("Apple"));
                map.insert("deviceModel".to_string(), json!("iPhone16,2"));
                map.insert("osName".to_string(), json!("iOS"));
                map.insert("osVersion".to_string(), json!("17.5.1.21F90"));
                map.insert("platform".to_string(), json!("MOBILE"));
            }
            InnerTubeClient::WebRemix => {
                map.insert("platform".to_string(), json!("MOBILE"));
            }
            InnerTubeClient::VisionOs => {
                map.insert("deviceMake".to_string(), json!("Apple"));
                map.insert("deviceModel".to_string(), json!("RealityDevice17,1"));
                map.insert("osName".to_string(), json!("visionOS"));
                map.insert("osVersion".to_string(), json!("26.5.23O471"));
                map.insert("platform".to_string(), json!("MOBILE"));
            }
        }
        if let Some(vd) = visitor_data {
            map.insert("visitorData".to_string(), json!(vd));
        }
    }

    let mut context = json!({ "client": client_obj });
    if let Some(pid) = page_id {
        if let Some(ctx_map) = context.as_object_mut() {
            ctx_map.insert("user".to_string(), json!({ "onBehalfOfUser": pid }));
        }
    }

    let body = json!({
        "context": context,
        "videoId": video_id,
        "contentCheckOk": true,
        "racyCheckOk": true,
    });

    let (origin, referer) = match client {
        InnerTubeClient::VisionOs => (YOUTUBE_ORIGIN, "https://www.youtube.com/"),
        _ => (DEFAULT_YTM_ORIGIN, DEFAULT_YTM_REFERER),
    };
    let mut headers = vec![
        ("Content-Type".to_string(), "application/json".to_string()),
        ("User-Agent".to_string(), client.user_agent().to_string()),
        (
            "X-YouTube-Client-Name".to_string(),
            client.client_id_header().to_string(),
        ),
        (
            "X-YouTube-Client-Version".to_string(),
            client.client_version().to_string(),
        ),
        ("Origin".to_string(), origin.to_string()),
        ("Referer".to_string(), referer.to_string()),
    ];

    if let Some(vd) = visitor_data {
        headers.push(("X-Goog-Visitor-Id".to_string(), vd.to_string()));
    }
    if let Some(auth) = sapisidhash_auth {
        headers.push(("Authorization".to_string(), auth.to_string()));
    }
    if let Some(pid) = page_id {
        headers.push(("X-Goog-PageId".to_string(), pid.to_string()));
    }

    Ok(PlayerRequestSpec {
        url: client.endpoint_url().to_string(),
        body_json: body.to_string(),
        headers,
    })
}

/// Asks YouTube for a fresh guest ID. It carries no account and no device details.
pub fn build_visitor_request() -> PlayerRequestSpec {
    PlayerRequestSpec {
        url: "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false".to_string(),
        body_json: json!({
            "context": {
                "client": {
                    "clientName": "WEB",
                    "clientVersion": "2.20260623.01.00",
                    "hl": "en",
                    "gl": "US",
                }
            }
        })
        .to_string(),
        headers: vec![
            ("Content-Type".to_string(), "application/json".to_string()),
            ("Origin".to_string(), YOUTUBE_ORIGIN.to_string()),
        ],
    }
}

/// The guest ID in a [`build_visitor_request`] answer.
pub fn parse_visitor(response_json: &str) -> Option<String> {
    let root: Value = serde_json::from_str(response_json).ok()?;
    let id = root
        .pointer("/responseContext/visitorData")?
        .as_str()?
        .trim();
    // It goes into a header, so only plain characters may pass.
    (!id.is_empty() && id.len() <= 1024 && id.bytes().all(|b| b.is_ascii_graphic()))
        .then(|| id.to_string())
}

/// Parses an InnerTube `/youtubei/v1/player` JSON response into metadata and streams.
pub fn parse_player_response(response_json: &str) -> Result<ResolvedPlayerResponse, ResolverError> {
    parse_response(response_json, false)
}

fn parse_response(
    response_json: &str,
    casting: bool,
) -> Result<ResolvedPlayerResponse, ResolverError> {
    let root: Value =
        serde_json::from_str(response_json).map_err(|e| ResolverError::MalformedJson {
            message: e.to_string(),
        })?;

    if !root.is_object() {
        return Err(ResolverError::MalformedJson {
            message: "expected top-level JSON object".to_string(),
        });
    }

    // Check playability status before inspecting streamingData.
    let playability = root.get("playabilityStatus");
    let raw_status = playability
        .and_then(|p| p.get("status"))
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or("");
    let reason = playability
        .and_then(|p| p.get("reason"))
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or("")
        .to_string();

    if !raw_status.eq_ignore_ascii_case("OK") {
        let status_upper = raw_status.to_ascii_uppercase();
        let reason_lower = reason.to_ascii_lowercase();
        if status_upper == "AGE_VERIFICATION_REQUIRED"
            || status_upper == "AGE_CHECK_REQUIRED"
            || (status_upper == "LOGIN_REQUIRED" && reason_lower.contains("age"))
        {
            return Err(ResolverError::AgeRestricted);
        }
        let status = if raw_status.is_empty() {
            "UNKNOWN".to_string()
        } else {
            raw_status.to_string()
        };
        return Err(ResolverError::Unplayable { status, reason });
    }

    let video_details = root.get("videoDetails");
    let video_id = video_details
        .and_then(|v| v.get("videoId"))
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();
    let title = video_details
        .and_then(|v| v.get("title"))
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();
    let author = video_details
        .and_then(|v| v.get("author"))
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();
    let duration_ms = video_details
        .and_then(|v| v.get("lengthSeconds"))
        .and_then(parse_u64_flexible)
        .map(|s| s.saturating_mul(1000));

    let mut streams = Vec::new();
    // Evened-out loudness ("DRC") and dubbed copies. Used only when nothing else exists.
    let mut altered = Vec::new();
    let mut saw_cipher_audio = false;
    let mut direct_audio_count = 0usize;

    if let Some(streaming_data) = root.get("streamingData") {
        for array_key in ["adaptiveFormats", "formats"] {
            if let Some(formats) = streaming_data.get(array_key).and_then(Value::as_array) {
                for entry in formats {
                    if casting
                        && (entry.get("drmFamilies").is_some()
                            || entry.get("drmTrackType").is_some()
                            || entry.get("licenseInfos").is_some()
                            || entry.get("signatureCipher").is_some()
                            || entry.get("cipher").is_some())
                    {
                        continue;
                    }
                    let full_mime = entry
                        .get("mimeType")
                        .and_then(Value::as_str)
                        .map(str::trim)
                        .unwrap_or("");
                    let (mime_type, codec) = parse_mime_and_codec(full_mime);
                    let is_audio_only = mime_type.to_ascii_lowercase().starts_with("audio/");

                    let direct_url = entry
                        .get("url")
                        .and_then(Value::as_str)
                        .map(str::trim)
                        .filter(|s| !s.is_empty());

                    let has_cipher = entry
                        .get("signatureCipher")
                        .or_else(|| entry.get("cipher"))
                        .and_then(Value::as_str)
                        .map(str::trim)
                        .is_some_and(|s| !s.is_empty());

                    let Some(url) = direct_url else {
                        if has_cipher && is_audio_only {
                            saw_cipher_audio = true;
                        }
                        continue;
                    };

                    if is_audio_only {
                        direct_audio_count += 1;
                    }

                    let codec_lower = codec.to_ascii_lowercase();
                    let is_opus = codec_lower.contains("opus");
                    let is_aac = codec_lower.contains("mp4a") || codec_lower.contains("aac");

                    let itag = entry
                        .get("itag")
                        .and_then(parse_u64_flexible)
                        .and_then(|v| u32::try_from(v).ok())
                        .unwrap_or(0);
                    let bitrate_bps = entry
                        .get("bitrate")
                        .or_else(|| entry.get("averageBitrate"))
                        .and_then(parse_u64_flexible)
                        .and_then(|v| u32::try_from(v).ok())
                        .unwrap_or(0);
                    let sample_rate_hz = entry
                        .get("audioSampleRate")
                        .and_then(parse_u64_flexible)
                        .and_then(|v| u32::try_from(v).ok());
                    let channels = entry
                        .get("audioChannels")
                        .and_then(parse_u64_flexible)
                        .and_then(|v| u8::try_from(v).ok());
                    let content_length = entry.get("contentLength").and_then(parse_u64_flexible);
                    let stream_duration_ms =
                        entry.get("approxDurationMs").and_then(parse_u64_flexible);
                    let loudness_db = entry.get("loudnessDb").and_then(parse_f32_flexible);
                    let expires_epoch_s = parse_expire_param(url);

                    let drc = entry.get("isDrc").and_then(Value::as_bool);
                    let main_track = entry
                        .pointer("/audioTrack/audioIsDefault")
                        .and_then(Value::as_bool);
                    let is_altered = drc == Some(true) || main_track == Some(false);
                    let list = if is_audio_only && is_altered {
                        &mut altered
                    } else {
                        &mut streams
                    };
                    list.push(ResolvedAudioStream {
                        itag,
                        mime_type,
                        codec,
                        bitrate_bps,
                        sample_rate_hz,
                        channels,
                        content_length,
                        duration_ms: stream_duration_ms,
                        url: url.to_string(),
                        expires_epoch_s,
                        is_opus,
                        is_aac,
                        is_audio_only,
                        loudness_db,
                    });
                }
            }
        }
    }

    if direct_audio_count == 0 {
        if saw_cipher_audio {
            return Err(ResolverError::CipherRequired);
        }
        return Err(ResolverError::NoAudioStreams);
    }
    if !streams.iter().any(|s| s.is_audio_only) {
        streams.append(&mut altered);
    }

    Ok(ResolvedPlayerResponse {
        video_id,
        title,
        author,
        duration_ms,
        streams,
        has_cipher_only_streams: saw_cipher_audio,
    })
}

/// Cast can't switch containers or byte layouts under a receiver's seek table.
pub(crate) fn cast_stream(
    response: &str,
    video_id: &str,
    allow_webm: bool,
    required_itag: u32,
    max_bitrate_bps: u32,
    now_epoch_s: u64,
) -> Option<ResolvedAudioStream> {
    let mut parsed = parse_response(response, true).ok()?;
    if parsed.video_id != video_id {
        return None;
    }
    parsed.streams.retain(|s| {
        let aac = s.mime_type == "audio/mp4" && s.codec.starts_with("mp4a.40.");
        let opus = allow_webm && s.mime_type == "audio/webm" && s.codec == "opus";
        (aac || opus)
            && !s.codec.contains(',')
            && s.itag != 0
            && (required_itag == 0 || s.itag == required_itag)
            && matches!(s.content_length, Some(1..=256_000_000))
    });
    let policy = StreamSelectionPolicy {
        prefer_opus: false,
        max_bitrate_bps,
        now_epoch_s: Some(now_epoch_s),
    };
    select_best_audio_stream(&parsed.streams, &policy)
        .ok()
        .cloned()
}

/// Selects the best audio-only stream matching `policy`.
///
/// - Filters strictly to `is_audio_only` streams.
/// - Excludes streams where `expires_epoch_s <= now_epoch_s` when both are present.
/// - When `max_bitrate_bps > 0`, prefers streams `<= max_bitrate_bps` and falls back
///   to the lowest-bitrate available stream if every candidate exceeds the cap.
/// - Ranks candidates by codec preference (`prefer_opus`), highest bitrate, highest
///   sample rate, and highest itag.
pub fn select_best_audio_stream<'a>(
    streams: &'a [ResolvedAudioStream],
    policy: &StreamSelectionPolicy,
) -> Result<&'a ResolvedAudioStream, ResolverError> {
    let audio_only: Vec<&'a ResolvedAudioStream> =
        streams.iter().filter(|s| s.is_audio_only).collect();
    if audio_only.is_empty() {
        return Err(ResolverError::NoAudioStreams);
    }

    let valid: Vec<&'a ResolvedAudioStream> = match policy.now_epoch_s {
        Some(now) => audio_only
            .into_iter()
            .filter(|s| s.expires_epoch_s.is_none_or(|exp| exp > now))
            .collect(),
        None => audio_only,
    };

    if valid.is_empty() {
        return Err(ResolverError::AllStreamsExpired);
    }

    if policy.max_bitrate_bps > 0 {
        let within_cap: Vec<&'a ResolvedAudioStream> = valid
            .iter()
            .copied()
            .filter(|s| s.bitrate_bps <= policy.max_bitrate_bps)
            .collect();

        if !within_cap.is_empty() {
            return within_cap
                .into_iter()
                .max_by(|a, b| compare_preferred_streams(a, b, policy.prefer_opus))
                .ok_or(ResolverError::NoAudioStreams);
        }

        // All streams exceed the bitrate cap: fall back to the lowest bitrate stream.
        return valid
            .into_iter()
            .max_by(|a, b| compare_fallback_lowest_bitrate(a, b, policy.prefer_opus))
            .ok_or(ResolverError::NoAudioStreams);
    }

    valid
        .into_iter()
        .max_by(|a, b| compare_preferred_streams(a, b, policy.prefer_opus))
        .ok_or(ResolverError::NoAudioStreams)
}

fn codec_rank(stream: &ResolvedAudioStream, prefer_opus: bool) -> u8 {
    if prefer_opus {
        if stream.is_opus {
            2
        } else if stream.is_aac {
            1
        } else {
            0
        }
    } else if stream.is_aac {
        2
    } else if stream.is_opus {
        1
    } else {
        0
    }
}

fn compare_preferred_streams(
    a: &ResolvedAudioStream,
    b: &ResolvedAudioStream,
    prefer_opus: bool,
) -> Ordering {
    codec_rank(a, prefer_opus)
        .cmp(&codec_rank(b, prefer_opus))
        .then_with(|| a.bitrate_bps.cmp(&b.bitrate_bps))
        .then_with(|| {
            a.sample_rate_hz
                .unwrap_or(0)
                .cmp(&b.sample_rate_hz.unwrap_or(0))
        })
        .then_with(|| a.itag.cmp(&b.itag))
}

fn compare_fallback_lowest_bitrate(
    a: &ResolvedAudioStream,
    b: &ResolvedAudioStream,
    prefer_opus: bool,
) -> Ordering {
    b.bitrate_bps
        .cmp(&a.bitrate_bps)
        .then_with(|| codec_rank(a, prefer_opus).cmp(&codec_rank(b, prefer_opus)))
        .then_with(|| {
            a.sample_rate_hz
                .unwrap_or(0)
                .cmp(&b.sample_rate_hz.unwrap_or(0))
        })
        .then_with(|| a.itag.cmp(&b.itag))
}

/// Splits a MIME type string such as `audio/webm; codecs="opus"` into `(mime_type, codec)`.
fn parse_mime_and_codec(raw: &str) -> (String, String) {
    let mut parts = raw.split(';');
    let mime = parts.next().unwrap_or("").trim().to_string();
    let mut codec = String::new();
    for part in parts {
        let trimmed = part.trim();
        if let Some((key, val)) = trimmed.split_once('=') {
            if key.trim().eq_ignore_ascii_case("codecs") {
                codec = val.trim().trim_matches('"').trim_matches('\'').to_string();
                break;
            }
        }
    }
    (mime, codec)
}

/// Extracts the numeric `expire` query parameter from a stream URL.
fn parse_expire_param(url: &str) -> Option<u64> {
    let without_fragment = url.split('#').next().unwrap_or(url);
    let (_, query) = without_fragment.split_once('?')?;
    for pair in query.split('&') {
        if let Some((key, val)) = pair.split_once('=') {
            if key == "expire" {
                return val.trim().parse::<u64>().ok();
            }
        }
    }
    None
}

fn parse_u64_flexible(val: &Value) -> Option<u64> {
    match val {
        Value::Number(n) => n.as_u64(),
        Value::String(s) => s.trim().parse::<u64>().ok(),
        _ => None,
    }
}

fn parse_f32_flexible(val: &Value) -> Option<f32> {
    match val {
        Value::Number(n) => n.as_f64().map(|v| v as f32).filter(|v| v.is_finite()),
        Value::String(s) => s.trim().parse::<f32>().ok().filter(|v| v.is_finite()),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cast_requires_clear_audio_and_preserves_the_original_format() {
        let audio = |itag: u32, mime: &str| {
            serde_json::json!({
                "itag": itag, "mimeType": mime, "contentLength": "128",
                "url": "https://example.invalid/audio?expire=123"
            })
        };
        let mut protected = audio(141, "audio/mp4; codecs=\"mp4a.40.2\"");
        protected["drmFamilies"] = serde_json::json!(["protected"]);
        let raw = serde_json::json!({
            "playabilityStatus": {"status": "OK"}, "videoDetails": {"videoId": "song"},
            "streamingData": {"adaptiveFormats": [
                audio(140, "audio/mp4; codecs=\"mp4a.40.2\""),
                audio(251, "audio/webm; codecs=\"opus\""),
                audio(252, "audio/mp4; codecs=\"opus\""),
                audio(253, "video/mp4; codecs=\"mp4a.40.2\""), protected
            ]}
        })
        .to_string();
        let pick = |webm, itag, now| cast_stream(&raw, "song", webm, itag, 0, now);
        assert_eq!(pick(true, 0, 122).unwrap().itag, 140);
        assert_eq!(pick(true, 251, 122).unwrap().itag, 251);
        assert!(pick(false, 251, 122).is_none());
        assert!(pick(true, 0, 123).is_none());
        for itag in [141, 252, 253] {
            assert!(pick(true, itag, 122).is_none());
        }
    }

    fn sample_player_json() -> String {
        json!({
            "playabilityStatus": {
                "status": "OK"
            },
            "videoDetails": {
                "videoId": "dQw4w9WgXcQ",
                "title": "Sample Track",
                "author": "Sample Artist",
                "lengthSeconds": "212"
            },
            "streamingData": {
                "adaptiveFormats": [
                    {
                        "itag": 137,
                        "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                        "bitrate": 2400000,
                        "url": "https://example.invalid/videoplayback?itag=137&expire=2000000000"
                    },
                    {
                        "itag": 251,
                        "mimeType": "audio/webm; codecs=\"opus\"",
                        "bitrate": 138421,
                        "audioSampleRate": "48000",
                        "audioChannels": 2,
                        "contentLength": "3650000",
                        "approxDurationMs": "212000",
                        "loudnessDb": -1.5,
                        "url": "https://example.invalid/videoplayback?itag=251&expire=2000000100"
                    },
                    {
                        "itag": 250,
                        "mimeType": "audio/webm; codecs=\"opus\"",
                        "bitrate": 72000,
                        "audioSampleRate": "48000",
                        "audioChannels": 2,
                        "contentLength": "1900000",
                        "approxDurationMs": "212000",
                        "url": "https://example.invalid/videoplayback?expire=2000000200&itag=250#frag"
                    },
                    {
                        "itag": 140,
                        "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                        "bitrate": 129500,
                        "audioSampleRate": "44100",
                        "audioChannels": 2,
                        "contentLength": "3420000",
                        "approxDurationMs": "212000",
                        "url": "https://example.invalid/videoplayback?itag=140&expire=2000000300"
                    }
                ],
                "formats": [
                    {
                        "itag": 18,
                        "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                        "bitrate": 512000,
                        "url": "https://example.invalid/videoplayback?itag=18&expire=2000000400"
                    }
                ]
            }
        })
        .to_string()
    }

    #[test]
    fn client_from_str_lossy_and_metadata() {
        assert_eq!(
            InnerTubeClient::from_str_lossy("android_music"),
            InnerTubeClient::AndroidMusic
        );
        assert_eq!(
            InnerTubeClient::from_str_lossy("IOS-MUSIC"),
            InnerTubeClient::IosMusic
        );
        assert_eq!(
            InnerTubeClient::from_str_lossy("webRemix"),
            InnerTubeClient::WebRemix
        );
        assert_eq!(
            InnerTubeClient::from_str_lossy("unknown"),
            InnerTubeClient::AndroidMusic
        );
        assert_eq!(
            InnerTubeClient::AndroidMusic.endpoint_url(),
            DEFAULT_PLAYER_ENDPOINT_URL
        );
        assert_eq!(InnerTubeClient::WebRemix.client_name(), "WEB_REMIX");
        assert!(!InnerTubeClient::IosMusic.user_agent().is_empty());
    }

    #[test]
    fn build_request_valid_and_rejects_invalid_video_id() {
        let req = build_player_request(
            "dQw4w9WgXcQ",
            InnerTubeClient::AndroidMusic,
            Some("visitor-123"),
            Some("SAPISIDHASH 12345_secret"),
            Some("page-999"),
        )
        .expect("valid request");
        assert_eq!(req.url, DEFAULT_PLAYER_ENDPOINT_URL);

        let body: Value = serde_json::from_str(&req.body_json).expect("valid json body");
        assert_eq!(body["videoId"], "dQw4w9WgXcQ");
        assert_eq!(body["context"]["client"]["clientName"], "ANDROID_MUSIC");
        assert_eq!(body["context"]["client"]["visitorData"], "visitor-123");
        assert_eq!(body["context"]["user"]["onBehalfOfUser"], "page-999");

        assert!(req
            .headers
            .iter()
            .any(|(k, v)| k == "Authorization" && v == "SAPISIDHASH 12345_secret"));
        assert!(req
            .headers
            .iter()
            .any(|(k, v)| k == "X-Goog-Visitor-Id" && v == "visitor-123"));
        assert!(req
            .headers
            .iter()
            .any(|(k, v)| k == "X-Goog-PageId" && v == "page-999"));

        for bad in [
            "",
            "abc",
            "12345",
            "a".repeat(21).as_str(),
            "bad id!",
            "id/../../x",
        ] {
            assert_eq!(
                build_player_request(
                    bad,
                    InnerTubeClient::AndroidMusic,
                    Some("SECRET_VISITOR"),
                    Some("SAPISIDHASH SECRET_TOKEN"),
                    Some("SECRET_PAGE"),
                ),
                Err(ResolverError::InvalidVideoId)
            );
        }
    }

    #[test]
    fn vision_os_request_carries_the_guest_id_and_youtube_origin() {
        let client = InnerTubeClient::from_str_lossy("VISIONOS");
        let guest = Some("guest%3D%3D");
        let req = build_player_request("aqz-KE-bpKQ", client, guest, None, None).unwrap();
        assert!(req.url.starts_with("https://www.youtube.com/"));
        let body: Value = serde_json::from_str(&req.body_json).unwrap();
        assert_eq!(body["context"]["client"]["clientName"], "VISIONOS");
        assert_eq!(body["context"]["client"]["visitorData"], "guest%3D%3D");
        let header = |name: &str| {
            req.headers
                .iter()
                .find(|(k, _)| k == name)
                .map(|(_, v)| v.as_str())
        };
        assert_eq!(header("X-Goog-Visitor-Id"), guest);
        assert_eq!(header("Origin"), Some("https://www.youtube.com"));
        assert_eq!(header("Authorization"), None);
    }

    #[test]
    fn guest_id_is_read_and_checked() {
        let answer = |id: &str| json!({ "responseContext": { "visitorData": id } }).to_string();
        assert_eq!(
            parse_visitor(&answer("Cgt4%3D%3D")).as_deref(),
            Some("Cgt4%3D%3D")
        );
        assert_eq!(parse_visitor(&answer("a\r\nCookie: x")), None);
        assert_eq!(parse_visitor(&answer("")), None);
        assert_eq!(parse_visitor("{}"), None);
        assert_eq!(parse_visitor("not json"), None);
    }

    #[test]
    fn original_mix_wins_over_louder_ranked_copies() {
        let entry = |itag: u32, rate: u32, extra: Value| {
            let mut entry = json!({
                "itag": itag,
                "mimeType": "audio/webm; codecs=\"opus\"",
                "bitrate": rate,
                "url": "https://example.invalid/x?expire=2000000000",
            });
            let extra = extra.as_object().unwrap().clone();
            entry.as_object_mut().unwrap().extend(extra);
            entry
        };
        let parse = |entries: Vec<Value>| {
            let root = json!({
                "playabilityStatus": { "status": "OK" },
                "streamingData": { "adaptiveFormats": entries },
            });
            parse_player_response(&root.to_string()).unwrap().streams
        };
        let drc = entry(1, 144_327, json!({ "isDrc": true }));
        let dub = entry(
            2,
            150_000,
            json!({ "audioTrack": { "audioIsDefault": false } }),
        );
        let original = entry(
            3,
            144_306,
            json!({ "audioTrack": { "audioIsDefault": true } }),
        );
        let found = parse(vec![drc.clone(), dub, original]);
        assert_eq!(found.iter().map(|s| s.itag).collect::<Vec<_>>(), [3]);
        assert_eq!(parse(vec![drc]).len(), 1);
    }

    #[test]
    fn parse_valid_player_response_and_expire_params() {
        let parsed = parse_player_response(&sample_player_json()).expect("valid player response");
        assert_eq!(parsed.video_id, "dQw4w9WgXcQ");
        assert_eq!(parsed.title, "Sample Track");
        assert_eq!(parsed.author, "Sample Artist");
        assert_eq!(parsed.duration_ms, Some(212_000));
        assert!(!parsed.has_cipher_only_streams);
        assert_eq!(parsed.streams.len(), 5);

        let opus_hi = parsed.streams.iter().find(|s| s.itag == 251).unwrap();
        assert!(opus_hi.is_audio_only);
        assert!(opus_hi.is_opus);
        assert!(!opus_hi.is_aac);
        assert_eq!(opus_hi.mime_type, "audio/webm");
        assert_eq!(opus_hi.codec, "opus");
        assert_eq!(opus_hi.sample_rate_hz, Some(48_000));
        assert_eq!(opus_hi.channels, Some(2));
        assert_eq!(opus_hi.content_length, Some(3_650_000));
        assert_eq!(opus_hi.duration_ms, Some(212_000));
        assert_eq!(opus_hi.expires_epoch_s, Some(2_000_000_100));
        assert_eq!(opus_hi.loudness_db, Some(-1.5));

        let opus_lo = parsed.streams.iter().find(|s| s.itag == 250).unwrap();
        assert_eq!(opus_lo.expires_epoch_s, Some(2_000_000_200));

        let video_only = parsed.streams.iter().find(|s| s.itag == 137).unwrap();
        assert!(!video_only.is_audio_only);
    }

    #[test]
    fn select_opus_vs_aac_preference() {
        let parsed = parse_player_response(&sample_player_json()).unwrap();

        let opus_best = select_best_audio_stream(
            &parsed.streams,
            &StreamSelectionPolicy {
                prefer_opus: true,
                max_bitrate_bps: 0,
                now_epoch_s: Some(1_900_000_000),
            },
        )
        .unwrap();
        assert_eq!(opus_best.itag, 251);

        let aac_best = select_best_audio_stream(
            &parsed.streams,
            &StreamSelectionPolicy {
                prefer_opus: false,
                max_bitrate_bps: 0,
                now_epoch_s: Some(1_900_000_000),
            },
        )
        .unwrap();
        assert_eq!(aac_best.itag, 140);
    }

    #[test]
    fn select_data_saver_cap_and_fallback() {
        let parsed = parse_player_response(&sample_player_json()).unwrap();

        let capped = select_best_audio_stream(
            &parsed.streams,
            &StreamSelectionPolicy {
                prefer_opus: true,
                max_bitrate_bps: 96_000,
                now_epoch_s: None,
            },
        )
        .unwrap();
        assert_eq!(capped.itag, 250);

        // Cap below every stream falls back to lowest bitrate audio stream.
        let fallback = select_best_audio_stream(
            &parsed.streams,
            &StreamSelectionPolicy {
                prefer_opus: false,
                max_bitrate_bps: 32_000,
                now_epoch_s: None,
            },
        )
        .unwrap();
        assert_eq!(fallback.itag, 250);
    }

    #[test]
    fn select_rejects_expired_streams() {
        let parsed = parse_player_response(&sample_player_json()).unwrap();

        // Only itag 140 (expire 2_000_000_300) remains valid at 2_000_000_250.
        let still_valid = select_best_audio_stream(
            &parsed.streams,
            &StreamSelectionPolicy {
                prefer_opus: true,
                max_bitrate_bps: 0,
                now_epoch_s: Some(2_000_000_250),
            },
        )
        .unwrap();
        assert_eq!(still_valid.itag, 140);

        let all_expired = select_best_audio_stream(
            &parsed.streams,
            &StreamSelectionPolicy {
                prefer_opus: true,
                max_bitrate_bps: 0,
                now_epoch_s: Some(2_000_000_300),
            },
        );
        assert_eq!(all_expired, Err(ResolverError::AllStreamsExpired));
    }

    #[test]
    fn parse_playability_and_cipher_errors() {
        let unplayable = json!({
            "playabilityStatus": {
                "status": "UNPLAYABLE",
                "reason": "Video unavailable"
            }
        })
        .to_string();
        assert_eq!(
            parse_player_response(&unplayable),
            Err(ResolverError::Unplayable {
                status: "UNPLAYABLE".to_string(),
                reason: "Video unavailable".to_string(),
            })
        );

        let age_restricted = json!({
            "playabilityStatus": {
                "status": "LOGIN_REQUIRED",
                "reason": "Sign in to confirm your age"
            }
        })
        .to_string();
        assert_eq!(
            parse_player_response(&age_restricted),
            Err(ResolverError::AgeRestricted)
        );

        let cipher_only = json!({
            "playabilityStatus": { "status": "OK" },
            "streamingData": {
                "adaptiveFormats": [
                    {
                        "itag": 251,
                        "mimeType": "audio/webm; codecs=\"opus\"",
                        "bitrate": 130000,
                        "signatureCipher": "s=abc&url=https://example.invalid/x"
                    }
                ]
            }
        })
        .to_string();
        assert_eq!(
            parse_player_response(&cipher_only),
            Err(ResolverError::CipherRequired)
        );

        let mixed = json!({
            "playabilityStatus": { "status": "OK" },
            "streamingData": {
                "adaptiveFormats": [
                    {
                        "itag": 251,
                        "mimeType": "audio/webm; codecs=\"opus\"",
                        "bitrate": 130000,
                        "signatureCipher": "s=abc&url=https://example.invalid/x"
                    },
                    {
                        "itag": 140,
                        "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                        "bitrate": 128000,
                        "url": "https://example.invalid/direct?expire=2000000000"
                    }
                ]
            }
        })
        .to_string();
        let parsed = parse_player_response(&mixed).expect("direct URL should succeed");
        assert!(parsed.has_cipher_only_streams);
        assert_eq!(parsed.streams.len(), 1);
        assert_eq!(parsed.streams[0].itag, 140);
    }

    #[test]
    fn resolver_errors_never_leak_secrets() {
        let secret_auth = "SAPISIDHASH 9999_supersecret_token";
        let secret_visitor = "visitor_supersecret_id";
        let secret_page = "page_supersecret_id";

        let err = build_player_request(
            "bad!",
            InnerTubeClient::WebRemix,
            Some(secret_visitor),
            Some(secret_auth),
            Some(secret_page),
        )
        .unwrap_err();
        let msg = err.to_string();
        assert!(!msg.contains(secret_auth));
        assert!(!msg.contains(secret_visitor));
        assert!(!msg.contains(secret_page));
    }

    #[test]
    fn stream_resolver_trait_works_with_mock_transport() {
        let resolver = InnerTubeResolver::new(InnerTubeClient::AndroidMusic);
        let policy = StreamSelectionPolicy {
            prefer_opus: true,
            max_bitrate_bps: 0,
            now_epoch_s: Some(1_900_000_000),
        };
        let mut called = false;
        let stream = resolver
            .resolve_stream("dQw4w9WgXcQ", &policy, &mut |spec| {
                called = true;
                assert_eq!(spec.url, DEFAULT_PLAYER_ENDPOINT_URL);
                Ok(sample_player_json())
            })
            .expect("resolved stream");
        assert!(called);
        assert_eq!(stream.itag, 251);
    }
}
