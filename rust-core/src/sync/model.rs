use super::MAX_CHANGES;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::BTreeMap;

pub(super) type Changes<'a> = BTreeMap<&'a str, Change>;

pub(super) fn device_id(s: &str) -> bool {
    s.len() == 32 && s.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))
}

pub(super) fn tick(id: &str) -> Option<u64> {
    let (clock, device) = id.split_once('-')?;
    if clock.len() != 16 || !device_id(device) {
        return None;
    }
    let time = u64::from_str_radix(clock, 16).ok()?;
    ((1..u64::MAX).contains(&time) && format!("{time:016x}") == clock).then_some(time)
}

#[derive(Clone, Deserialize, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct Song {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub disc: Option<u16>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub track: Option<u16>,
}

impl Song {
    pub fn valid(&self) -> bool {
        !self.title.trim().is_empty() && self.duration_ms <= 604_800_000
    }
}

#[derive(Deserialize, Serialize)]
#[serde(
    tag = "kind",
    rename_all = "camelCase",
    rename_all_fields = "camelCase"
)]
pub(super) enum Change {
    Song {
        tags: Song,
    },
    Like {
        song: String,
    },
    Pin {
        category: String,
        target: String,
    },
    Rating {
        song: String,
        quarters: u8,
    },
    Playlist {
        name: String,
    },
    Rename {
        list: String,
        name: String,
    },
    Item {
        list: String,
        song: String,
        position: u32,
    },
    Move {
        item: String,
        position: u32,
    },
    Remove {
        target: String,
    },
    Setting {
        key: String,
        value: String,
    },
    /// One writer's running count since its first import.
    Tally {
        scope: String,
        target: String,
        plays: u32,
        listen_ms: u64,
        lossless_ms: u64,
    },
    LegacyDay {
        date: String,
        plays: u32,
        listen_ms: u64,
    },
    LegacyHour {
        hour: u8,
        plays: u32,
    },
    Legacy {
        song: Option<String>,
        plays: u32,
        listen_ms: u64,
        lossless_ms: u64,
    },
}

fn valid_date(text: &str) -> bool {
    if text.len() != 10 || !text.is_ascii() || &text[4..5] != "-" || &text[7..8] != "-" {
        return false;
    }
    let year = text[..4].parse::<u32>().unwrap_or(0);
    let month = text[5..7].parse::<u8>().unwrap_or(0);
    let day = text[8..].parse::<u8>().unwrap_or(0);
    let leap = year.is_multiple_of(400) || (year.is_multiple_of(4) && !year.is_multiple_of(100));
    let days = match month {
        2 if leap => 29,
        2 => 28,
        4 | 6 | 9 | 11 => 30,
        1..=12 => 31,
        _ => 0,
    };
    year > 0 && (1..=days).contains(&day)
}

// Keep this narrower than BackupPreferenceSchema. Never admit arbitrary
// strings, JSON blobs, output, layout, network, account or device choices.
pub(crate) fn portable(key: &str, value: &str) -> bool {
    match key {
        "auto_play_on_library_select"
        | "first_tap_insta_play"
        | "smart_transitions"
        | "smart_dj_voice"
        | "merge_listening_stats"
        | "dark_theme"
        | "online_lyrics_enabled"
        | "translate_lyrics"
        | "auto_romanize_lyrics"
        | "translation_on_top"
        | "prefer_cd_quality"
        | "online_metadata_and_art_enabled"
        | "queue_auto_continue_enabled"
        | "download_include_art"
        | "download_include_metadata"
        | "download_include_lyrics"
        | "gapless_playback_enabled"
        | "swap_romanization_as_main"
        | "cover_colours_enabled"
        | "seamless_quality_upgrade_enabled"
        | "smart_lyric_sync_enabled"
        | "mixxit.auto"
        | "mixxit.pick_style"
        | "mixxit.match_loudness"
        | "mixxit.smart_queue"
        | "mixxit.skip_silence"
        | "draw.sounds" => matches!(value, "true" | "false"),
        "local_recently_added_limit" | "streaming_recently_added_limit" => {
            value.parse::<u16>().is_ok_and(|n| (10..=500).contains(&n))
        }
        "library_sort_by" => matches!(
            value,
            "TITLE"
                | "ARTIST"
                | "ALBUM"
                | "DATE_ADDED"
                | "DURATION"
                | "SAMPLE_RATE"
                | "BITRATE"
                | "CODEC"
                | "TRACK_COUNT"
                | "PLAY_COUNT"
        ),
        "detail_sort_option" => matches!(
            value,
            "RELEVANCE" | "ALPHABET" | "DATE_ADDED" | "YEAR" | "PLAY_COUNT"
        ),
        "mixxit.preset" => matches!(
            value,
            "SMOOTH_BLEND"
                | "CLUB_BASS_SWAP"
                | "ECHO_DROP"
                | "FILTER_RIDE"
                | "CLEAN_HANDOFF"
                | "TAIL_GLIDE"
                | "HARMONIC_BLEND"
                | "ENERGY_LIFT"
                | "VOCAL_POCKET"
        ),
        "custom_accent_argb" => value.parse::<u32>().is_ok(),
        "lyric_language" => {
            (2..=12).contains(&value.len())
                && value.bytes().all(|b| b.is_ascii_alphabetic() || b == b'-')
        }
        _ => false,
    }
}

impl Change {
    fn valid(&self, id: &str, past: &Changes<'_>) -> bool {
        let prior = |key: &str| past.get(key).filter(|_| key.get(..16) < id.get(..16));
        let recording = |key: &str| matches!(prior(key), Some(Self::Song { .. }));
        let playlist = |key: &str| matches!(prior(key), Some(Self::Playlist { .. }));
        match self {
            Self::Song { tags } => tags.valid(),
            Self::Like { song } => recording(song),
            Self::Pin { category, target } => match category.as_str() {
                "artist" | "album" | "shelf" => !target.trim().is_empty(),
                "song" => recording(target),
                "playlist" => playlist(target),
                _ => false,
            },
            Self::Rating { song, quarters } => recording(song) && *quarters <= 20,
            Self::Playlist { name } => !name.trim().is_empty(),
            Self::Rename { list, name } => playlist(list) && !name.trim().is_empty(),
            Self::Item { list, song, .. } => playlist(list) && recording(song),
            Self::Move { item, .. } => matches!(prior(item), Some(Self::Item { .. })),
            Self::Remove { target } => matches!(
                prior(target),
                Some(
                    Self::Like { .. }
                        | Self::Pin { .. }
                        | Self::Item { .. }
                        | Self::Playlist { .. }
                )
            ),
            Self::Setting { key, value } => portable(key, value),
            Self::Tally {
                scope,
                target,
                plays,
                listen_ms,
                lossless_ms,
            } => {
                let known = match scope.as_str() {
                    "song" => recording(target),
                    "day" => valid_date(target),
                    "hour" => (0..24).any(|hour: u8| hour.to_string() == *target),
                    "total" => target.is_empty(),
                    _ => false,
                };
                known
                    && *plays <= 100_000_000
                    && *listen_ms <= 10_000_000_000_000
                    && lossless_ms <= listen_ms
            }
            Self::LegacyDay {
                date,
                plays,
                listen_ms,
            } => valid_date(date) && *plays <= 100_000_000 && *listen_ms <= 10_000_000_000_000,
            Self::LegacyHour { hour, plays } => *hour < 24 && *plays <= 100_000_000,
            Self::Legacy {
                song,
                plays,
                listen_ms,
                lossless_ms,
            } => {
                song.as_deref().is_none_or(recording)
                    && *plays <= 100_000_000
                    && *listen_ms <= 10_000_000_000_000
                    && lossless_ms <= listen_ms
            }
        }
    }
}

pub(super) fn changes(profile: &Value) -> Option<Changes<'_>> {
    if profile.get("formatVersion")?.as_u64()? != 1 {
        return None;
    }
    let raw = profile.get("changes")?.as_object()?;
    if raw.len() > MAX_CHANGES || profile.as_object()?.len() > 64 {
        return None;
    }
    let mut events = Changes::new();
    for (id, value) in raw {
        tick(id)?;
        events.insert(id.as_str(), Change::deserialize(value).ok()?);
    }
    events
        .iter()
        .all(|(id, op)| op.valid(id, &events))
        .then_some(events)
}
