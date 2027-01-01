//! One-time conversion from a pre-sync library. All references are positions
//! in this snapshot. No filesystem or streaming identifier crosses the wire.
use super::model::{device_id, Change, Song};
use super::{encode, parse, MAX_CHANGES};
use serde::Deserialize;
use serde_json::{json, Map};
use std::collections::BTreeMap;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Track {
    tags: Song,
    liked: bool,
    pinned: bool,
    quarters: u8,
    plays: u32,
    listen_ms: u64,
    lossless_ms: u64,
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct List {
    name: String,
    pinned: bool,
    songs: Vec<usize>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Facts {
    tracks: Vec<Track>,
    playlists: Vec<List>,
    artists: Vec<String>,
    albums: Vec<String>,
    shelf: Vec<String>,
    settings: BTreeMap<String, String>,
    plays: u32,
    listen_ms: u64,
    lossless_ms: u64,
    daily: BTreeMap<String, (u32, u64)>,
    hourly: [u32; 24],
}

pub(crate) fn import(device: &str, facts: &str) -> Option<String> {
    if !device_id(device) {
        return None;
    }
    let data = Facts::deserialize(parse(facts)?).ok()?;
    let mut events = Map::new();
    let mut emit = |op: Change| {
        if events.len() >= MAX_CHANGES {
            return None;
        }
        let id = format!("{:016x}-{device}", events.len() + 1);
        events.insert(id.clone(), serde_json::to_value(op).ok()?);
        Some(id)
    };
    let mut ids = Vec::new();
    for row in data.tracks {
        let song = emit(Change::Song { tags: row.tags })?;
        if row.liked {
            emit(Change::Like {
                song: song.clone(),
            })?;
        }
        if row.pinned {
            emit(Change::Pin {
                category: "song".into(),
                target: song.clone(),
            })?;
        }
        if row.quarters > 0 {
            emit(Change::Rating {
                song: song.clone(),
                quarters: row.quarters,
            })?;
        }
        if row.plays > 0 || row.listen_ms > 0 {
            emit(Change::Legacy {
                song: Some(song.clone()),
                plays: row.plays,
                listen_ms: row.listen_ms,
                lossless_ms: row.lossless_ms,
            })?;
        }
        ids.push(song);
    }
    for row in data.playlists {
        let list = emit(Change::Playlist { name: row.name })?;
        if row.pinned {
            emit(Change::Pin {
                category: "playlist".into(),
                target: list.clone(),
            })?;
        }
        for (position, index) in row.songs.into_iter().enumerate() {
            emit(Change::Item {
                list: list.clone(),
                song: ids.get(index)?.clone(),
                position: u32::try_from(position).ok()?,
            })?;
        }
    }
    for (category, targets) in [
        ("artist", data.artists),
        ("album", data.albums),
        ("shelf", data.shelf),
    ] {
        for target in targets {
            emit(Change::Pin {
                category: category.into(),
                target,
            })?;
        }
    }
    for (key, value) in data.settings {
        emit(Change::Setting { key, value })?;
    }
    for (date, (plays, listen_ms)) in data.daily {
        emit(Change::LegacyDay {
            date,
            plays,
            listen_ms,
        })?;
    }
    for (hour, plays) in data.hourly.into_iter().enumerate() {
        if plays > 0 {
            emit(Change::LegacyHour {
                hour: u8::try_from(hour).ok()?,
                plays,
            })?;
        }
    }
    emit(Change::Legacy {
        song: None,
        plays: data.plays,
        listen_ms: data.listen_ms,
        lossless_ms: data.lossless_ms,
    })?;
    encode(&json!({"formatVersion":1, "changes":events}))
}
