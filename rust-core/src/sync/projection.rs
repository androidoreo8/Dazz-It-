use super::model::{Change, Changes, Song};
use crate::playlists::canonical_song_key;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::{BTreeMap, BTreeSet};

// Like Recording.matches, reject unknown performers and allow two seconds
// of encoder padding. Keep the album and disc/track tags to avoid substituting
// another edition. A local index is meaningful only to this call's caller.
#[derive(Eq, Ord, PartialEq, PartialOrd)]
pub(super) struct Recording(String, String, Option<u16>, Option<u16>);

pub(super) fn key(tags: &Song) -> Option<Recording> {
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

pub(super) type Index<T> = BTreeMap<Recording, BTreeMap<u64, T>>;

pub(super) fn nearby<T>(durations: &BTreeMap<u64, T>, ms: u64) -> impl Iterator<Item = &T> {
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

    fn add(&mut self, other: &Self) {
        self.plays += other.plays;
        self.listen_ms += other.listen_ms;
        self.lossless_ms += other.lossless_ms;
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
    /// Pin targets as they were written. The pins themselves ignore case.
    names: BTreeMap<String, &'a str>,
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

#[derive(Default)]
struct Library {
    near: Index<Vec<usize>>,
    exact: BTreeMap<String, Vec<usize>>,
}

impl Library {
    /// Every copy of this recording here. Songs with too few tags need equal tags.
    fn find(&self, tags: &Song) -> Option<Vec<usize>> {
        let text = serde_json::to_string(tags).ok()?;
        let mut out = self.exact.get(&text).cloned().unwrap_or_default();
        if let Some(durations) = key(tags).and_then(|k| self.near.get(&k)) {
            out.extend(nearby(durations, tags.duration_ms).flatten());
        }
        out.sort_unstable();
        out.dedup();
        Some(out)
    }
}

fn library_index(library: &[Value]) -> Option<Library> {
    let mut index = Library::default();
    for (i, value) in library.iter().enumerate() {
        let tags = Song::deserialize(value).ok()?;
        if !tags.valid() {
            continue;
        }
        let text = serde_json::to_string(&tags).ok()?;
        index.exact.entry(text).or_default().push(i);
        if let Some(k) = key(&tags) {
            let durations = index.near.entry(k).or_default();
            durations.entry(tags.duration_ms).or_default().push(i);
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
        let mut canonical = id;
        if let Some(k) = key(tags) {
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
            let here = local.find(tags)?;
            out.songs.insert(id, json!({"tags": tags, "local": here}));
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
                    _ => {
                        let name = target.trim();
                        out.names.insert(name.to_lowercase(), name);
                        name.to_lowercase()
                    }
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
            Change::Song { .. } | Change::Remove { .. } | Change::Tally { .. } => {}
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
    let mut tallies = BTreeMap::new();
    for (id, event) in &events {
        if let Change::Tally {
            scope,
            target,
            plays,
            listen_ms,
            lossless_ms,
        } = event
        {
            let count = Totals {
                plays: u64::from(*plays),
                listen_ms: *listen_ms,
                lossless_ms: *lossless_ms,
            };
            tallies.insert((id.get(17..), scope.as_str(), target.as_str()), count);
        }
    }
    for ((_, scope, target), count) in tallies {
        match scope {
            "song" => out
                .tracks
                .entry(out.aliases[target])
                .or_default()
                .add(&count),
            "day" => out.daily.entry(target).or_default().add(&count),
            "hour" => {
                let hour = out.hourly.get_mut(target.parse::<usize>().ok()?)?;
                *hour = hour.saturating_add(u32::try_from(count.plays).ok()?);
            }
            _ => out.totals.add(&count),
        }
    }
    serde_json::to_value(out).ok()
}
