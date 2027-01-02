//! Version one is a bounded, immutable change journal. A merge produces a
//! candidate for review. It has no authority to edit a live library.
mod model;
mod projection;
pub(super) mod transport;
pub(super) mod update;

pub(super) use model::portable;
use serde::de::{self, MapAccess, SeqAccess, Visitor};
use serde::{Deserialize, Deserializer};
use serde_json::{Map, Value};
use std::collections::BTreeSet;
use std::fmt;

const MAX_BYTES: usize = 8 * 1024 * 1024;
const MAX_CHANGES: usize = 65_536;
const MAX_NODES: usize = 600_000;

fn safe_text(text: &str, key: bool) -> bool {
    if text.len() > 512 || text.chars().any(char::is_control) {
        return false;
    }
    let lower = text.to_ascii_lowercase();
    if lower.contains("://")
        || lower.contains("%3a%2f%2f")
        || lower.contains("bearer ")
        || lower.starts_with('/')
        || lower.contains('\\')
        || (lower.contains('=') && lower.contains(['?', '&']))
    {
        return false;
    }
    if !key && !lower.contains(['=', '{']) {
        return true;
    }
    let compact = lower.replace(['_', '-', ' '], "");
    // "hourly" only looks like it holds an address.
    if compact == "hourly" {
        return true;
    }
    if compact.contains("auth") && compact != "author" {
        return false;
    }
    ![
        "cookie",
        "token",
        "guestid",
        "visitor",
        "secret",
        "password",
        "apikey",
        "credential",
        "session",
        "signin",
        "signature",
        "privatekey",
        "server",
        "url",
        "uri",
        "path",
    ]
    .iter()
    .any(|fragment| compact.contains(fragment))
}

// Reject excessive nesting and tiny-node floods before allocating a JSON tree.
fn parse(text: &str) -> Option<Value> {
    if text.len() > MAX_BYTES {
        return None;
    }
    let (mut quoted, mut escaped) = (false, false);
    let (mut depth, mut nodes) = (0_usize, 1);
    for b in text.bytes() {
        match b {
            _ if escaped => escaped = false,
            b'\\' if quoted => escaped = true,
            b'"' => quoted = !quoted,
            _ if quoted => continue,
            b'[' | b'{' => {
                depth += 1;
                nodes += 1;
            }
            b']' | b'}' => depth = depth.checked_sub(1)?,
            b',' | b':' => nodes += 1,
            _ => continue,
        }
        if depth > 12 || nodes > MAX_NODES {
            return None;
        }
    }
    Some(serde_json::from_str::<Checked>(text).ok()?.0)
}

// Text from this phone's own library is trusted. An odd title is blanked here so that
// it cannot end the whole sync when the finished journal is checked.
fn local(text: &str) -> Option<Value> {
    if text.len() > MAX_BYTES * 4 {
        return None;
    }
    let mut value = serde_json::from_str(text).ok()?;
    tidy(&mut value);
    Some(value)
}

fn tidy(value: &mut Value) {
    match value {
        Value::String(text) => {
            text.retain(|c| !c.is_control());
            while text.len() > 512 {
                text.pop();
            }
            if !safe_text(text, false) {
                text.clear();
            }
        }
        Value::Array(rows) => rows.iter_mut().for_each(tidy),
        Value::Object(fields) => fields.values_mut().for_each(tidy),
        _ => {}
    }
}

// Value's normal deserializer silently overwrites duplicate keys. A repeated
// change id must never be able to replace a prior event, even inside one frame.
struct Checked(Value);

impl<'de> Deserialize<'de> for Checked {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        d.deserialize_any(JsonVisitor)
    }
}

struct JsonVisitor;

impl<'de> Visitor<'de> for JsonVisitor {
    type Value = Checked;

    fn expecting(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("bounded profile")
    }

    fn visit_map<M: MapAccess<'de>>(self, mut m: M) -> Result<Checked, M::Error> {
        let mut out = Map::new();
        while let Some(key) = m.next_key::<String>()? {
            if key.len() > 96 || !safe_text(&key, true) || out.contains_key(&key) {
                return Err(de::Error::custom("invalid field"));
            }
            out.insert(key, m.next_value::<Checked>()?.0);
        }
        Ok(Checked(Value::Object(out)))
    }

    fn visit_seq<S: SeqAccess<'de>>(self, mut s: S) -> Result<Checked, S::Error> {
        let mut out = Vec::new();
        while let Some(v) = s.next_element::<Checked>()? {
            if out.len() >= MAX_CHANGES {
                return Err(de::Error::custom("too many values"));
            }
            out.push(v.0);
        }
        Ok(Checked(Value::Array(out)))
    }

    fn visit_str<E: de::Error>(self, v: &str) -> Result<Checked, E> {
        if !safe_text(v, false) {
            return Err(E::custom("invalid text"));
        }
        Ok(Checked(v.into()))
    }

    fn visit_bool<E>(self, v: bool) -> Result<Checked, E> {
        Ok(Checked(v.into()))
    }

    fn visit_unit<E>(self) -> Result<Checked, E> {
        Ok(Checked(Value::Null))
    }

    fn visit_i64<E>(self, v: i64) -> Result<Checked, E> {
        Ok(Checked(v.into()))
    }

    fn visit_u64<E>(self, v: u64) -> Result<Checked, E> {
        Ok(Checked(v.into()))
    }

    fn visit_f64<E>(self, v: f64) -> Result<Checked, E> {
        Ok(Checked(v.into()))
    }
}

fn journal(text: &str) -> Option<Value> {
    let value = parse(text)?;
    model::changes(&value)?;
    Some(value)
}

fn encode(value: &Value) -> Option<String> {
    let result = serde_json::to_string(value).ok()?;
    journal(&result)?;
    Some(result)
}

fn union(local: &mut Map<String, Value>, other: Map<String, Value>) -> Option<()> {
    for (key, value) in other {
        if let Some(existing) = local.get(&key) {
            if existing != &value {
                return None;
            }
        } else {
            local.insert(key, value);
        }
    }
    Some(())
}

// What a later change fully replaces. Everything else is kept.
fn slot(id: &str, op: &Value) -> Option<String> {
    let text = |name: &str| op[name].as_str().unwrap_or_default();
    let of = match text("kind") {
        "setting" => text("key"),
        "rating" => text("song"),
        "move" => text("item"),
        "rename" => text("list"),
        "tally" => {
            let writer = id.get(17..)?;
            return Some(format!("{writer}:{}:{}", text("scope"), text("target")));
        }
        _ => return None,
    };
    Some(format!("{}:{of}", text("kind")))
}

// Keeps a long history small. Every device drops the same changes in any order.
fn prune(events: &mut Map<String, Value>) {
    let mut ids: Vec<String> = events.keys().cloned().collect();
    ids.sort_unstable();
    let mut newest = BTreeSet::new();
    for id in ids.into_iter().rev() {
        let Some(slot) = slot(&id, &events[&id]) else {
            continue;
        };
        if !newest.insert(slot) {
            events.remove(&id);
        }
    }
}

pub(super) fn merge(local: &str, incoming: &str) -> Option<String> {
    let mut out = journal(local)?;
    let Value::Object(mut remote) = journal(incoming)? else {
        return None;
    };
    let Value::Object(events) = remote.remove("changes")? else {
        return None;
    };
    let changes = out["changes"].as_object_mut()?;
    union(changes, events)?;
    prune(changes);
    union(out.as_object_mut()?, remote)?;
    encode(&out)
}

// A backup keeps the original writer and tick of every counter. Only include
// the song declarations those counters reference. Peers and trust stay local.
pub(super) fn history(profile: &str) -> Option<String> {
    counters(profile, None)
}

pub(super) fn undo(previous: &str, current: &str, writer: &str) -> Option<String> {
    if !model::device_id(writer) {
        return None;
    }
    merge(previous, &counters(current, Some(writer))?)
}

fn counters(profile: &str, writer: Option<&str>) -> Option<String> {
    use model::Change;
    let parsed = parse(profile)?;
    let changes = model::changes(&parsed)?;
    let mut keep = BTreeSet::new();
    for (&id, op) in &changes {
        if writer.is_some_and(|w| !id.ends_with(w)) {
            continue;
        }
        match op {
            Change::Tally { scope, target, .. } => {
                if scope == "song" {
                    keep.insert(target.as_str());
                }
            }
            Change::Legacy { song, .. } => keep.extend(song.as_deref()),
            Change::LegacyDay { .. } | Change::LegacyHour { .. } => {}
            _ => continue,
        }
        keep.insert(id);
    }
    let mut events = Map::new();
    for id in keep {
        let value = if writer.is_some() {
            // Undo rejoins the old journal. Keep extension fields byte-for-byte.
            parsed["changes"].get(id)?.clone()
        } else {
            serde_json::to_value(changes.get(id)?).ok()?
        };
        events.insert(id.to_owned(), value);
    }
    prune(&mut events);
    encode(&serde_json::json!({"formatVersion":1,"changes":events}))
}

// Logical time is one greater than every observed tick, independent of the
// wall clock. Fixed-width keys sort by tick first, then installation id.
pub(super) fn append(profile: &str, device: &str, edits: &str) -> Option<String> {
    if !model::device_id(device) {
        return None;
    }
    let mut out = journal(profile)?;
    let events = out["changes"].as_object_mut()?;
    let mut tick = match events.keys().max() {
        Some(id) => model::tick(id)?,
        None => 0,
    };
    for edit in parse(edits)?.as_array()? {
        tick = tick.checked_add(1)?;
        // A local export is always rebuilt from the typed allow-list. Only
        // already-versioned journals can carry opaque extension fields.
        let op = model::Change::deserialize(edit).ok()?;
        let value = serde_json::to_value(op).ok()?;
        if value != *edit {
            return None;
        }
        events.insert(format!("{tick:016x}-{device}"), value);
    }
    prune(events);
    encode(&out)
}

pub(super) fn view(profile: &str, library: &str) -> Option<String> {
    let profile = parse(profile)?;
    let changes = model::changes(&profile)?;
    let library = local(library)?;
    let result = projection::project(changes, library.as_array()?)?;
    let text = serde_json::to_string(&result).ok()?;
    (text.len() <= MAX_BYTES * 2).then_some(text)
}

#[cfg(test)]
mod tests;
