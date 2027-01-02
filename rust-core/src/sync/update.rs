//! Capture without playback hooks. The facts saved after the last sync are compared
//! with the facts now. Local IDs stay in this comparison and never enter the journal.
use super::model::{self, device_id, tick, Change, Song};
use super::projection::{key, nearby, project, Index};
use super::{append, encode, local, parse, prune, view};
use serde::Deserialize;
use serde_json::{json, Map, Value};
use std::collections::{BTreeMap, BTreeSet, VecDeque};

/// The journal's playlist id for each private local id.
pub(crate) type Links = BTreeMap<String, String>;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Track {
    id: String,
    tags: Song,
    placeholder: Option<String>,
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
    id: String,
    name: String,
    pinned: bool,
    songs: Vec<usize>,
}

#[derive(Default, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Facts {
    tracks: Vec<Track>,
    playlists: Vec<List>,
    artists: BTreeSet<String>,
    albums: BTreeSet<String>,
    shelf: BTreeSet<String>,
    settings: BTreeMap<String, String>,
    plays: u32,
    listen_ms: u64,
    lossless_ms: u64,
    daily: BTreeMap<String, (u32, u64)>,
    hourly: [u32; 24],
}

impl Facts {
    fn read(text: &str, journal: &Value) -> Option<Self> {
        let mut facts = Self::deserialize(local(text)?).ok()?;
        for track in &mut facts.tracks {
            if let Some(tags) = track
                .placeholder
                .as_ref()
                .and_then(|song| journal["changes"][song].get("tags"))
            {
                track.tags = Song::deserialize(tags).ok()?;
            }
        }
        Some(facts)
    }

    /// Local ids in order. A bad position ends the sync instead of guessing.
    fn rows(&self, list: &List) -> Option<Vec<&str>> {
        let row = |i: &usize| self.tracks.get(*i).map(|t| t.id.as_str());
        list.songs.iter().map(row).collect()
    }
}

#[derive(Clone, Copy, Default, PartialEq)]
struct Count(u32, u64, u64);

impl Count {
    fn since(self, old: Self) -> Self {
        Self(
            self.0.saturating_sub(old.0),
            self.1.saturating_sub(old.1),
            self.2.saturating_sub(old.2),
        )
    }

    fn plus(self, more: Self) -> Self {
        Self(
            self.0.saturating_add(more.0),
            self.1.saturating_add(more.1),
            self.2.saturating_add(more.2),
        )
    }
}

struct Editor<'a> {
    device: &'a str,
    tick: u64,
    events: Map<String, Value>,
    songs: Index<String>,
    exact: BTreeMap<String, String>,
    own: BTreeMap<(String, String), Count>,
}

impl<'a> Editor<'a> {
    fn open(journal: &Value, device: &'a str) -> Option<Self> {
        let raw = journal["changes"].as_object()?;
        let mut out = Self {
            device,
            tick: raw.keys().filter_map(|id| tick(id)).max().unwrap_or(0),
            events: Map::new(),
            songs: Index::new(),
            exact: BTreeMap::new(),
            own: BTreeMap::new(),
        };
        for (id, op) in model::changes(journal)? {
            match op {
                Change::Song { tags } => out.index(&tags, id),
                Change::Tally {
                    scope,
                    target,
                    plays,
                    listen_ms,
                    lossless_ms,
                } if id.ends_with(device) => {
                    let count = Count(plays, listen_ms, lossless_ms);
                    out.own.insert((scope, target), count);
                }
                _ => {}
            }
        }
        Some(out)
    }

    fn index(&mut self, tags: &Song, id: &str) {
        let text = serde_json::to_string(tags).unwrap_or_default();
        self.exact.entry(text).or_insert_with(|| id.to_owned());
        if let Some(k) = key(tags) {
            let durations = self.songs.entry(k).or_default();
            if nearby(durations, tags.duration_ms).next().is_none() {
                durations.insert(tags.duration_ms, id.to_owned());
            }
        }
    }

    // Limits are checked once, when the finished journal is encoded.
    fn emit(&mut self, op: &Change) -> String {
        self.tick = self.tick.saturating_add(1);
        let id = format!("{:016x}-{}", self.tick, self.device);
        let value = serde_json::to_value(op).unwrap_or_default();
        self.events.insert(id.clone(), value);
        id
    }

    fn song(&mut self, tags: &Song) -> Option<String> {
        if !tags.valid() {
            return None;
        }
        let text = serde_json::to_string(tags).ok()?;
        if let Some(id) = self.exact.get(&text) {
            return Some(id.clone());
        }
        if let Some(durations) = key(tags).and_then(|k| self.songs.get(&k)) {
            let mut near = nearby(durations, tags.duration_ms);
            if let (Some(id), None) = (near.next(), near.next()) {
                return Some(id.clone());
            }
        }
        let id = self.emit(&Change::Song { tags: tags.clone() });
        self.index(tags, &id);
        Some(id)
    }

    fn list(&mut self, list: &List, tags: &[Song]) -> Option<Vec<String>> {
        let mut out = Vec::new();
        for i in &list.songs {
            out.extend(self.song(tags.get(*i)?));
        }
        Some(out)
    }

    fn remove(&mut self, seen: &Value) {
        for id in seen.as_array().into_iter().flatten() {
            if let Some(id) = id.as_str() {
                self.emit(&Change::Remove { target: id.into() });
            }
        }
    }

    fn pin(&mut self, category: &str, target: &str, on: bool, pins: &Value) {
        let name = match category {
            "song" | "playlist" => target.to_owned(),
            _ => target.trim().to_lowercase(),
        };
        let seen = &pins[category][&name];
        if !on {
            self.remove(seen);
        } else if seen.is_null() && !name.is_empty() {
            self.emit(&Change::Pin {
                category: category.into(),
                target: target.into(),
            });
        }
    }

    fn tally(&mut self, scope: &str, target: &str, more: Count) {
        if more == Count::default() {
            return;
        }
        let slot = (scope.to_owned(), target.to_owned());
        let total = self.own.get(&slot).copied().unwrap_or_default().plus(more);
        self.emit(&Change::Tally {
            scope: scope.into(),
            target: target.into(),
            plays: total.0,
            listen_ms: total.1,
            lossless_ms: total.2.min(total.1),
        });
        self.own.insert(slot, total);
    }

    /// Reuse the journal's rows so an edit here joins edits made elsewhere. Songs that
    /// were never in this phone's copy keep their place after their old neighbour.
    fn arrange(&mut self, list: &str, rows: &Value, before: &BTreeSet<String>, now: Vec<String>) {
        let empty = Vec::new();
        let rows = rows.as_array().unwrap_or(&empty);
        let text = |i: usize, name: &str| rows[i][name].as_str().unwrap_or_default();
        let mut free: BTreeMap<&str, VecDeque<usize>> = BTreeMap::new();
        for i in 0..rows.len() {
            if before.contains(text(i, "song")) {
                free.entry(text(i, "song")).or_default().push_back(i);
            }
        }
        let mut order: Vec<(Option<usize>, String)> = Vec::new();
        for song in now {
            let old = free.get_mut(song.as_str()).and_then(VecDeque::pop_front);
            order.push((old, song));
        }
        for i in free.into_values().flatten() {
            self.emit(&Change::Remove {
                target: text(i, "id").into(),
            });
        }
        for i in (0..rows.len()).filter(|i| !before.contains(text(*i, "song"))) {
            let place = (0..i)
                .rev()
                .find_map(|old| order.iter().position(|row| row.0 == Some(old)))
                .map_or(0, |at| at + 1);
            order.insert(place, (Some(i), String::new()));
        }
        for (position, (old, song)) in (0_u32..).zip(order) {
            if let Some(i) = old {
                if rows[i]["position"] != position {
                    self.emit(&Change::Move {
                        item: text(i, "id").into(),
                        position,
                    });
                }
            } else {
                self.emit(&Change::Item {
                    list: list.into(),
                    song,
                    position,
                });
            }
        }
    }
}

/// Without `base` this is the first import. Its counters are floors shared with any
/// device restored from the same backup, and its settings stay where they are.
pub(crate) fn update(
    profile: &str,
    device: &str,
    base: Option<&str>,
    now: &str,
    mut links: Links,
) -> Option<(String, Links)> {
    if !device_id(device) {
        return None;
    }
    let mut journal = parse(profile)?;
    let first = base.is_none();
    let base = match base {
        Some(text) => Facts::read(text, &journal)?,
        None => Facts::default(),
    };
    let now = Facts::read(now, &journal)?;
    let seen = project(model::changes(&journal)?, &[])?;
    let pins = &seen["pins"];
    let mut ed = Editor::open(&journal, device)?;
    let old: BTreeMap<_, _> = base.tracks.iter().map(|t| (t.id.as_str(), t)).collect();
    let present: BTreeSet<_> = now.tracks.iter().map(|t| t.id.as_str()).collect();

    // An unmounted card hides a file's tags. Only real edits make a new recording.
    let known = |row: &Track| match old.get(row.id.as_str()) {
        Some(t) if row.tags.duration_ms == 0 => t.tags.clone(),
        _ => row.tags.clone(),
    };
    let tags: Vec<Song> = now.tracks.iter().map(known).collect();

    for (row, tags) in now.tracks.iter().zip(&tags) {
        let mut was = old.get(row.id.as_str()).copied();
        if was.is_some_and(|t| t.tags != *tags) {
            was = None;
        }
        let (liked, pinned, quarters) =
            was.map_or((false, false, 0), |t| (t.liked, t.pinned, t.quarters));
        let count = Count(row.plays, row.listen_ms, row.lossless_ms);
        let more = count.since(was.map_or(Count::default(), |t| {
            Count(t.plays, t.listen_ms, t.lossless_ms)
        }));
        let same = (liked, pinned, quarters) == (row.liked, row.pinned, row.quarters);
        if same && more == Count::default() {
            continue;
        }
        let Some(song) = ed.song(tags) else {
            continue;
        };
        if row.liked != liked {
            let likes = &seen["likes"][&song];
            if !row.liked {
                ed.remove(likes);
            } else if likes.is_null() {
                ed.emit(&Change::Like { song: song.clone() });
            }
        }
        if row.pinned != pinned {
            ed.pin("song", &song, row.pinned, pins);
        }
        if row.quarters != quarters {
            ed.emit(&Change::Rating {
                song: song.clone(),
                quarters: row.quarters,
            });
        }
        if !first {
            ed.tally("song", &song, more);
        } else if more != Count::default() {
            ed.emit(&Change::Legacy {
                song: Some(song),
                plays: more.0,
                listen_ms: more.1,
                lossless_ms: more.2.min(more.1),
            });
        }
    }
    for row in base
        .tracks
        .iter()
        .filter(|t| !present.contains(t.id.as_str()))
    {
        if !row.liked && !row.pinned && row.quarters == 0 {
            continue;
        }
        let Some(song) = ed.song(&row.tags) else {
            continue;
        };
        if row.liked {
            ed.remove(&seen["likes"][&song]);
        }
        if row.pinned {
            ed.pin("song", &song, false, pins);
        }
        if row.quarters > 0 {
            ed.emit(&Change::Rating { song, quarters: 0 });
        }
    }

    let lists: BTreeMap<_, _> = base.playlists.iter().map(|l| (l.id.as_str(), l)).collect();
    for list in &now.playlists {
        let linked = links.get(&list.id).cloned();
        let linked = linked.filter(|id| !seen["playlists"][id].is_null());
        let name = Some(list.name.trim()).filter(|n| !n.is_empty());
        let name = name.unwrap_or("Playlist").to_owned();
        if let (Some(id), Some(was)) = (&linked, lists.get(list.id.as_str())) {
            if was.name != list.name {
                ed.emit(&Change::Rename {
                    list: id.clone(),
                    name,
                });
            }
            if base.rows(was)? != now.rows(list)? {
                let mut before = BTreeSet::new();
                for i in &was.songs {
                    before.extend(ed.song(&base.tracks.get(*i)?.tags));
                }
                let songs = ed.list(list, &tags)?;
                ed.arrange(id, &seen["playlists"][id]["items"], &before, songs);
            }
            if was.pinned != list.pinned {
                ed.pin("playlist", id, list.pinned, pins);
            }
            continue;
        }
        let songs = ed.list(list, &tags)?;
        let id = ed.emit(&Change::Playlist { name });
        ed.arrange(&id, &Value::Null, &BTreeSet::new(), songs);
        if list.pinned {
            ed.pin("playlist", &id, true, pins);
        }
        links.insert(list.id.clone(), id);
    }
    let kept: BTreeSet<_> = now.playlists.iter().map(|l| l.id.as_str()).collect();
    for list in base
        .playlists
        .iter()
        .filter(|l| !kept.contains(l.id.as_str()))
    {
        if let Some(id) = links.remove(&list.id) {
            if !seen["playlists"][&id].is_null() {
                ed.pin("playlist", &id, false, pins);
                ed.remove(&json!([id]));
            }
        }
    }

    for (category, was, is) in [
        ("artist", &base.artists, &now.artists),
        ("album", &base.albums, &now.albums),
        ("shelf", &base.shelf, &now.shelf),
    ] {
        for target in was.difference(is) {
            ed.pin(category, target, false, pins);
        }
        for target in is.difference(was) {
            ed.pin(category, target, true, pins);
        }
    }
    for (key, value) in now.settings {
        // Two phones that never met have no later choice to prefer.
        if !first && base.settings.get(&key) != Some(&value) {
            ed.emit(&Change::Setting { key, value });
        }
    }

    for (date, &(plays, listen_ms)) in &now.daily {
        let was = base.daily.get(date).copied().unwrap_or_default();
        let more = Count(plays, listen_ms, 0).since(Count(was.0, was.1, 0));
        if !first {
            ed.tally("day", date, more);
        } else if more != Count::default() {
            ed.emit(&Change::LegacyDay {
                date: date.clone(),
                plays,
                listen_ms,
            });
        }
    }
    for (hour, (plays, was)) in (0_u8..).zip(now.hourly.into_iter().zip(base.hourly)) {
        if !first {
            let more = Count(plays.saturating_sub(was), 0, 0);
            ed.tally("hour", &hour.to_string(), more);
        } else if plays > 0 {
            ed.emit(&Change::LegacyHour { hour, plays });
        }
    }
    let total = Count(now.plays, now.listen_ms, now.lossless_ms);
    if first {
        ed.emit(&Change::Legacy {
            song: None,
            plays: total.0,
            listen_ms: total.1,
            lossless_ms: total.2.min(total.1),
        });
    } else {
        let was = Count(base.plays, base.listen_ms, base.lossless_ms);
        ed.tally("total", "", total.since(was));
    }

    let events = journal["changes"].as_object_mut()?;
    events.append(&mut ed.events);
    prune(events);
    Some((encode(&journal)?, links))
}

/// Phones restored from one backup each bring the same playlists. Keep the oldest.
pub(crate) fn collapse(profile: &str, device: &str, mut links: Links) -> Option<(String, Links)> {
    let seen: Value = serde_json::from_str(&view(profile, "[]")?).ok()?;
    let mut kept: BTreeMap<(String, Vec<&str>), &str> = BTreeMap::new();
    let mut twins = Vec::new();
    for (id, list) in seen["playlists"].as_object()? {
        let rows = list["items"].as_array()?;
        let songs: Vec<_> = rows.iter().filter_map(|row| row["song"].as_str()).collect();
        let name = list["name"].as_str()?.trim().to_lowercase();
        if songs.is_empty() {
            continue;
        }
        let first = *kept.entry((name, songs)).or_insert(id);
        // Copies made on one phone were made on purpose.
        if first.get(17..) != id.get(17..) {
            twins.push((id.clone(), first.to_owned()));
        }
    }
    let edits: Vec<_> = twins
        .iter()
        .map(|(id, _)| json!({"kind":"remove","target":id}))
        .collect();
    for target in links.values_mut() {
        if let Some((_, survivor)) = twins.iter().find(|(id, _)| id == target) {
            target.clone_from(survivor);
        }
    }
    if edits.is_empty() {
        return Some((profile.to_owned(), links));
    }
    let profile = append(profile, device, &Value::from(edits).to_string())?;
    Some((profile, links))
}
