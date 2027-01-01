use super::model::{Change, Changes, Song};
use crate::playlists::canonical_song_key;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::{BTreeMap, BTreeSet};

// Like Recording.matches, reject unknown performers and allow two seconds
// of encoder padding. Keep the album and disc/track tags to avoid substituting
// another edition. A local index is meaningful only to this call's caller.
#[derive(Eq, Ord, PartialEq, PartialOrd)]
struct Recording(String, String, Option<u16>, Option<u16>);

fn key(tags: &Song) -> Option<Recording> {
    let artist = tags.artist.trim().trim_end_matches(" - Topic");
    let name = canonical_song_key(&tags.title, artist);
    let (who, title) = name.split_once("::")?;
    let unknown = matches!(who, "" | "unknown" | "unknown artist");
    if tags.duration_ms == 0 || title.is_empty() || unknown {
        return None;
    }
    Some(Recording(
        name,
        tags.album.trim().to_lowercase(),
        tags.disc,
        tags.track,
    ))
}

type Index<T> = BTreeMap<Recording, BTreeMap<u64, T>>;

fn nearby<T>(durations: &BTreeMap<u64, T>, ms: u64) -> impl Iterator<Item = &T> {
    durations
        .range(ms.saturating_sub(2000)..=ms + 2000)
        .map(|(_, value)| value)
}

#[derive(Default, Serialize)]
#[serde(rename_all = "camelCase")]
struct Totals {
    plays: u64,
    listen_ms: u64,
    lossless_ms: u64,
}

impl Totals {
    fn include(&mut self, other: &Self) {
        self.plays = self.plays.max(other.plays);
        self.listen_ms = self.listen_ms.max(other.listen_ms);
        self.lossless_ms = self.lossless_ms.max(other.lossless_ms);
    }

    fn play(&mut self, ms: u64, lossless: bool) {
        self.plays += 1;
        self.listen_ms += ms;
        if lossless {
            self.lossless_ms += ms;
        }
    }
}

#[derive(Default, Serialize)]
#[serde(rename_all = "camelCase")]
struct View<'a> {
    songs: BTreeMap<&'a str, Value>,
    aliases: BTreeMap<&'a str, &'a str>,
    likes: BTreeMap<&'a str, Vec<&'a str>>,
    pins: BTreeMap<&'a str, BTreeMap<String, Vec<&'a str>>>,
    ratings: BTreeMap<&'a str, u8>,
    playlists: BTreeMap<&'a str, Playlist<'a>>,
    settings: BTreeMap<&'a str, &'a str>,
    totals: Totals,
    tracks: BTreeMap<&'a str, Totals>,
    daily: BTreeMap<&'a str, Totals>,
    hourly: [u32; 24],
    removals: BTreeSet<&'a str>,
}

#[derive(Serialize)]
struct Playlist<'a> {
    name: &'a str,
    items: Vec<Item<'a>>,
}

#[derive(Serialize)]
struct Item<'a> {
    position: u32,
    id: &'a str,
    song: &'a str,
}

fn library_index(library: &[Value]) -> Option<Index<Option<usize>>> {
    let mut index = Index::new();
    for (i, value) in library.iter().enumerate() {
        let tags = Song::deserialize(value).ok()?;
        if !tags.valid() {
            return None;
        }
        if let Some(k) = key(&tags) {
            index
                .entry(k)
                .or_default()
                .entry(tags.duration_ms)
                .and_modify(|v| *v = None)
                .or_insert(Some(i));
        }
    }
    Some(index)
}

fn resolve<'a>(events: &'a Changes<'a>, library: &[Value]) -> Option<View<'a>> {
    let local = library_index(library)?;
    let mut groups = Index::new();
    let mut out = View::default();
    for (&id, op) in events {
        let Change::Song { tags } = op else {
            continue;
        };
        let mut found = None;
        let mut canonical = id;
        if let Some(k) = key(tags) {
            if let Some(durations) = local.get(&k) {
                let mut matches = nearby(durations, tags.duration_ms);
                if let Some(&Some(i)) = matches.next() {
                    if matches.next().is_none() {
                        found = Some(i);
                    }
                }
            }
            // Always group against an anchor, never chain fuzzy matches.
            let anchors = groups.entry(k).or_default();
            let previous = anchors.get(&tags.duration_ms).copied().or_else(|| {
                let mut candidates = nearby(anchors, tags.duration_ms);
                match (candidates.next(), candidates.next()) {
                    (Some(&one), None) => Some(one),
                    _ => None,
                }
            });
            if let Some(anchor) = previous {
                canonical = anchor;
            } else {
                anchors.insert(tags.duration_ms, id);
            }
        }
        out.aliases.insert(id, canonical);
        if id == canonical {
            out.songs.insert(
                id,
                json!({"tags": tags, "localIndex": found, "missing": found.is_none()}),
            );
        }
    }
    Some(out)
}

pub(super) fn project(events: Changes<'_>, library: &[Value]) -> Option<Value> {
    let mut out = resolve(&events, library)?;
    let mut items = BTreeMap::new();
    for op in events.values() {
        if let Change::Remove { target } = op {
            out.removals.insert(target);
        }
    }

    // Frozen pre-sync counters are floors. Restores keep the original journal
    // ids. A restored aggregate is never turned into new play events.
    for (&id, op) in &events {
        if out.removals.contains(id) {
            continue;
        }
        match op {
            Change::Like { song } => {
                let key = out.aliases[song.as_str()];
                out.likes.entry(key).or_default().push(id);
            }
            Change::Pin { category, target } => {
                let target = match category.as_str() {
                    "song" => out.aliases[target.as_str()].to_owned(),
                    "playlist" => target.clone(),
                    _ => target.trim().to_lowercase(),
                };
                out.pins
                    .entry(category)
                    .or_default()
                    .entry(target)
                    .or_default()
                    .push(id);
            }
            Change::Rating { song, quarters } => {
                out.ratings.insert(out.aliases[song.as_str()], *quarters);
            }
            Change::Playlist { name } => {
                out.playlists.insert(
                    id,
                    Playlist {
                        name,
                        items: Vec::new(),
                    },
                );
            }
            Change::Rename { list, name } => {
                if let Some(playlist) = out.playlists.get_mut(list.as_str()) {
                    playlist.name = name;
                }
            }
            Change::Item {
                list,
                song,
                position,
            } => {
                let row = Item {
                    position: *position,
                    id,
                    song: out.aliases[song.as_str()],
                };
                items.insert(id, (list.as_str(), row));
            }
            Change::Move { item, position } => {
                if let Some((_, row)) = items.get_mut(item.as_str()) {
                    row.position = *position;
                }
            }
            Change::Setting { key, value } => {
                out.settings.insert(key, value);
            }
            Change::LegacyDay {
                date,
                plays,
                listen_ms,
            } => {
                out.daily.entry(date).or_default().include(&Totals {
                    plays: u64::from(*plays),
                    listen_ms: *listen_ms,
                    lossless_ms: 0,
                });
            }
            Change::LegacyHour { hour, plays } => {
                let count = &mut out.hourly[usize::from(*hour)];
                *count = (*count).max(*plays);
            }
            Change::Legacy {
                song,
                plays,
                listen_ms,
                lossless_ms,
            } => {
                let baseline = Totals {
                    plays: u64::from(*plays),
                    listen_ms: *listen_ms,
                    lossless_ms: *lossless_ms,
                };
                if let Some(song) = song {
                    let key = out.aliases[song.as_str()];
                    out.tracks.entry(key).or_default().include(&baseline);
                } else {
                    out.totals.include(&baseline);
                }
            }
            Change::Song { .. } | Change::Remove { .. } | Change::Play { .. } => {}
        }
    }
    for (list, row) in items.into_values() {
        if let Some(playlist) = out.playlists.get_mut(list) {
            playlist.items.push(row);
        }
    }
    for playlist in out.playlists.values_mut() {
        playlist
            .items
            .sort_unstable_by_key(|row| (row.position, row.id));
    }
    // The global legacy counter already covers track and day breakdowns.
    // Summing those would count the same restored history again under new tags.
    for event in events.values() {
        if let Change::Play {
            song,
            date,
            hour,
            listen_ms,
            lossless,
        } = event
        {
            let key = out.aliases[song.as_str()];
            out.totals.play(*listen_ms, *lossless);
            out.tracks
                .entry(key)
                .or_default()
                .play(*listen_ms, *lossless);
            out.daily
                .entry(date)
                .or_default()
                .play(*listen_ms, *lossless);
            out.hourly[usize::from(*hour)] += 1;
        }
    }
    serde_json::to_value(out).ok()
}
