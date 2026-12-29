//! Cross-platform Playback Queue & Smart Shuffle Engine.
//!
//! Pure `std` implementation shared conceptually with Android Kotlin (`PlaybackQueue.kt`),
//! future iOS Swift, and Windows Rust targets.
//!
//! Guarantees:
//! - Deterministic seeded PRNG (`SplitMix64`) for reproducible tests and runtime reseeding.
//! - `peek_next()` reserves the next candidate so `advance_next()` always plays the exact
//!   song that was announced.
//! - Recording deduplication by `canonical_key` (preferring lossless copies) so a song listed
//!   multiple times plays only once per shuffle cycle.
//! - `SmartShuffle` remembers recently played `canonical_key`s and avoids repeating any until
//!   at least 90% of distinct recordings in the queue have played.
//! - Queue edits and reorders cleanly invalidate any stale reserved next candidate.

use std::collections::{HashMap, HashSet, VecDeque};

/// Repeat behavior for the playback queue.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum QueueRepeatMode {
    /// Stop after the last track (or exhausted shuffle cycle).
    #[default]
    Off,
    /// Wrap around when reaching the end of the queue or cycle.
    All,
    /// Repeat the currently active track on automatic advance.
    One,
}

/// Shuffle behavior for the playback queue.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum QueueShuffleMode {
    /// Sequential order.
    #[default]
    Off,
    /// Shuffled order, one copy per distinct recording per cycle.
    Shuffle,
    /// Shuffled order that avoids repeating any recording until 90% of distinct
    /// recordings in the queue have played.
    SmartShuffle,
}

/// A single track entry managed by [`PlaybackQueueEngine`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct QueueEntry {
    pub id: String,
    pub canonical_key: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    pub is_lossless: bool,
}

impl QueueEntry {
    /// Returns the effective deduplication key for this entry.
    /// Falls back to `id` when `canonical_key` is empty.
    #[inline]
    pub fn dedupe_key(&self) -> &str {
        if self.canonical_key.is_empty() {
            &self.id
        } else {
            &self.canonical_key
        }
    }
}

/// Reserved next track source so `peek_next()` and `advance_next()` always agree.
#[derive(Debug, Clone, PartialEq, Eq)]
enum ReservedNext {
    /// Entry from the `up_next` priority queue, identified by `id`.
    UpNext { id: String },
    /// Entry from the main `entries` queue, identified by `id`.
    Queue { id: String },
}

/// Minimal deterministic `SplitMix64` PRNG.
#[derive(Debug, Clone)]
struct SplitMix64 {
    state: u64,
}

impl SplitMix64 {
    fn new(seed: u64) -> Self {
        Self { state: seed }
    }

    fn set_seed(&mut self, seed: u64) {
        self.state = seed;
    }

    fn next_u64(&mut self) -> u64 {
        self.state = self.state.wrapping_add(0x9e37_79b9_7f4a_7c15);
        let mut z = self.state;
        z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        z ^ (z >> 31)
    }

    fn next_index(&mut self, len: usize) -> usize {
        if len <= 1 {
            return 0;
        }
        (self.next_u64() as usize) % len
    }
}

/// Pure-Rust playback queue engine with Up Next priority queue, recording deduplication,
/// and 90% Smart Shuffle memory.
#[derive(Debug, Clone)]
pub struct PlaybackQueueEngine {
    entries: Vec<QueueEntry>,
    up_next: VecDeque<QueueEntry>,
    current_index: Option<usize>,
    /// Tracks played from `up_next` are held here so `current()` can still reference them.
    active_override: Option<QueueEntry>,
    /// History of previously active entries for `previous()`.
    history: Vec<QueueEntry>,
    repeat_mode: QueueRepeatMode,
    shuffle_mode: QueueShuffleMode,
    /// Canonical keys already played in the current `Shuffle` cycle.
    cycle_played_keys: HashSet<String>,
    /// Most-recently-played distinct canonical keys (oldest at front, newest at back).
    recent_keys: VecDeque<String>,
    /// Cached next candidate so `peek_next()` never disagrees with `advance_next()`.
    reserved_next: Option<ReservedNext>,
    rng: SplitMix64,
}

impl Default for PlaybackQueueEngine {
    fn default() -> Self {
        Self::new(0xda22_1700_0000_0001)
    }
}

impl PlaybackQueueEngine {
    /// Creates a new engine with the given deterministic PRNG seed.
    pub fn new(seed: u64) -> Self {
        Self {
            entries: Vec::new(),
            up_next: VecDeque::new(),
            current_index: None,
            active_override: None,
            history: Vec::new(),
            repeat_mode: QueueRepeatMode::Off,
            shuffle_mode: QueueShuffleMode::Off,
            cycle_played_keys: HashSet::new(),
            recent_keys: VecDeque::new(),
            reserved_next: None,
            rng: SplitMix64::new(seed),
        }
    }

    /// Updates the runtime PRNG seed and invalidates any stale reserved pick.
    pub fn set_seed(&mut self, seed: u64) {
        self.rng.set_seed(seed);
        self.reserved_next = None;
    }

    /// Returns the current repeat mode.
    pub fn repeat_mode(&self) -> QueueRepeatMode {
        self.repeat_mode
    }

    /// Sets the repeat mode and invalidates any stale reserved pick.
    pub fn set_repeat_mode(&mut self, mode: QueueRepeatMode) {
        if self.repeat_mode != mode {
            self.repeat_mode = mode;
            self.reserved_next = None;
        }
    }

    /// Returns the current shuffle mode.
    pub fn shuffle_mode(&self) -> QueueShuffleMode {
        self.shuffle_mode
    }

    /// Sets the shuffle mode and invalidates any stale reserved pick.
    pub fn set_shuffle_mode(&mut self, mode: QueueShuffleMode) {
        if self.shuffle_mode != mode {
            self.shuffle_mode = mode;
            self.reserved_next = None;
            if mode == QueueShuffleMode::Shuffle {
                self.cycle_played_keys.clear();
                if let Some(key) = self.current().map(|e| e.dedupe_key().to_owned()) {
                    self.cycle_played_keys.insert(key);
                }
            }
        }
    }

    /// Replaces the main queue and positions playback at `start_index`.
    /// Clears shuffle cycle state, history, and any reserved next candidate.
    pub fn set_queue(&mut self, entries: Vec<QueueEntry>, start_index: usize) {
        self.entries = entries;
        self.active_override = None;
        self.history.clear();
        self.cycle_played_keys.clear();
        self.recent_keys.clear();
        self.reserved_next = None;

        if self.entries.is_empty() {
            self.current_index = None;
        } else {
            let idx = start_index.min(self.entries.len() - 1);
            self.current_index = Some(idx);
            let key = self.entries[idx].dedupe_key().to_owned();
            self.record_played_key(&key);
        }
    }

    /// Returns the main queue entries.
    pub fn entries(&self) -> &[QueueEntry] {
        &self.entries
    }

    /// Returns the active index in the main queue, if playing from the main queue.
    pub fn current_index(&self) -> Option<usize> {
        self.current_index
    }

    /// Returns the number of entries waiting in the Up Next priority queue.
    pub fn up_next_len(&self) -> usize {
        self.up_next.len()
    }

    /// Returns the currently active entry, if any.
    pub fn current(&self) -> Option<&QueueEntry> {
        if let Some(ref entry) = self.active_override {
            return Some(entry);
        }
        self.current_index.and_then(|i| self.entries.get(i))
    }

    /// Enqueues an entry at the front of the Up Next priority queue (LIFO priority).
    /// Removes any existing Up Next entry with the same `id` to avoid duplicates.
    pub fn enqueue_next(&mut self, entry: QueueEntry) {
        self.up_next.retain(|e| e.id != entry.id);
        self.up_next.push_front(entry);
        self.reserved_next = None;
    }

    /// Enqueues an entry at the back of the Up Next priority queue (FIFO order).
    /// Removes any existing Up Next entry with the same `id` to avoid duplicates.
    pub fn enqueue_last(&mut self, entry: QueueEntry) {
        self.up_next.retain(|e| e.id != entry.id);
        self.up_next.push_back(entry);
        self.reserved_next = None;
    }

    /// Clears the Up Next priority queue and invalidates any stale reserved pick.
    pub fn clear_up_next(&mut self) {
        self.up_next.clear();
        self.reserved_next = None;
    }

    /// Removes the entry at `idx` from the main queue while keeping `current_index` stable.
    /// Invalidates any stale reserved next candidate.
    pub fn remove_at(&mut self, idx: usize) -> Option<QueueEntry> {
        if idx >= self.entries.len() {
            return None;
        }
        let removed = self.entries.remove(idx);
        self.reserved_next = None;

        if self.active_override.is_none() {
            if let Some(cur) = self.current_index {
                if self.entries.is_empty() {
                    self.current_index = None;
                } else if idx < cur {
                    self.current_index = Some(cur - 1);
                } else if idx == cur {
                    self.current_index = Some(cur.min(self.entries.len() - 1));
                }
            }
        }
        Some(removed)
    }

    /// Moves the entry at `from` to `to` within the main queue while keeping `current_index`
    /// pointing at the same active song. Invalidates any stale reserved next candidate.
    pub fn move_item(&mut self, from: usize, to: usize) -> bool {
        let len = self.entries.len();
        if from >= len || to >= len || from == to {
            return false;
        }
        let item = self.entries.remove(from);
        self.entries.insert(to, item);
        self.reserved_next = None;

        if self.active_override.is_none() {
            if let Some(cur) = self.current_index {
                self.current_index = Some(if cur == from {
                    to
                } else if from < cur && to >= cur {
                    cur - 1
                } else if from > cur && to <= cur {
                    cur + 1
                } else {
                    cur
                });
            }
        }
        true
    }

    /// Peeks the next entry that [`advance_next`](Self::advance_next) will play without
    /// advancing playback state. The chosen entry is reserved so subsequent calls to
    /// `peek_next()` and the next `advance_next()` return the exact same item.
    pub fn peek_next(&mut self) -> Option<&QueueEntry> {
        if self.reserved_next.is_none() {
            self.reserved_next = self.compute_next();
        }
        match self.reserved_next.as_ref()? {
            ReservedNext::UpNext { id } => self.up_next.iter().find(|e| e.id == *id),
            ReservedNext::Queue { id } => self.entries.iter().find(|e| e.id == *id),
        }
    }

    /// Advances playback to the next entry and returns it.
    /// Guaranteed to return the exact same entry previously returned by `peek_next()`
    /// unless the queue was modified in between.
    pub fn advance_next(&mut self) -> Option<&QueueEntry> {
        let next = self.reserved_next.take().or_else(|| self.compute_next())?;

        if let Some(cur) = self.current().cloned() {
            self.history.push(cur);
        }

        match next {
            ReservedNext::UpNext { id } => {
                let pos = self.up_next.iter().position(|e| e.id == id)?;
                let entry = self.up_next.remove(pos)?;
                let key = entry.dedupe_key().to_owned();
                self.record_played_key(&key);
                self.active_override = Some(entry);
                self.active_override.as_ref()
            }
            ReservedNext::Queue { id } => {
                let idx = self.entries.iter().position(|e| e.id == id)?;
                self.active_override = None;
                self.current_index = Some(idx);
                let key = self.entries[idx].dedupe_key().to_owned();
                self.record_played_key(&key);
                self.entries.get(idx)
            }
        }
    }

    /// Steps back to the previously played entry, or the previous sequential entry when
    /// history is empty.
    pub fn previous(&mut self) -> Option<&QueueEntry> {
        self.reserved_next = None;
        if let Some(prev) = self.history.pop() {
            if let Some(idx) = self.entries.iter().position(|e| e.id == prev.id) {
                self.active_override = None;
                self.current_index = Some(idx);
                return self.entries.get(idx);
            }
            self.active_override = Some(prev);
            return self.active_override.as_ref();
        }

        if self.entries.is_empty() {
            return None;
        }
        let cur = self.current_index.unwrap_or(0);
        let target = if cur > 0 {
            cur - 1
        } else if self.repeat_mode == QueueRepeatMode::All {
            self.entries.len() - 1
        } else {
            0
        };
        self.active_override = None;
        self.current_index = Some(target);
        self.entries.get(target)
    }

    fn record_played_key(&mut self, key: &str) {
        self.cycle_played_keys.insert(key.to_owned());
        self.recent_keys.retain(|k| k != key);
        self.recent_keys.push_back(key.to_owned());
    }

    fn compute_next(&mut self) -> Option<ReservedNext> {
        if self.repeat_mode == QueueRepeatMode::One {
            if let Some(cur) = self.current() {
                if self.active_override.is_some() {
                    return Some(ReservedNext::UpNext { id: cur.id.clone() });
                }
                return Some(ReservedNext::Queue { id: cur.id.clone() });
            }
            return None;
        }

        if let Some(front) = self.up_next.front() {
            return Some(ReservedNext::UpNext {
                id: front.id.clone(),
            });
        }

        if self.entries.is_empty() {
            return None;
        }

        match self.shuffle_mode {
            QueueShuffleMode::Off => self.compute_next_sequential(),
            QueueShuffleMode::Shuffle => self.compute_next_shuffle(),
            QueueShuffleMode::SmartShuffle => self.compute_next_smart_shuffle(),
        }
    }

    fn compute_next_sequential(&self) -> Option<ReservedNext> {
        let len = self.entries.len();
        let next_idx = match self.current_index {
            None => 0,
            Some(cur) if cur + 1 < len => cur + 1,
            Some(_) if self.repeat_mode == QueueRepeatMode::All => 0,
            Some(_) => return None,
        };
        Some(ReservedNext::Queue {
            id: self.entries[next_idx].id.clone(),
        })
    }

    /// Returns one representative index per distinct `canonical_key`, preferring lossless copies.
    fn distinct_recording_indices(&self) -> Vec<usize> {
        let mut best: HashMap<&str, usize> = HashMap::new();
        let mut order: Vec<&str> = Vec::new();
        for (idx, entry) in self.entries.iter().enumerate() {
            let key = entry.dedupe_key();
            match best.get(key) {
                None => {
                    best.insert(key, idx);
                    order.push(key);
                }
                Some(&existing_idx) => {
                    if entry.is_lossless && !self.entries[existing_idx].is_lossless {
                        best.insert(key, idx);
                    }
                }
            }
        }
        order.into_iter().map(|k| best[k]).collect()
    }

    fn compute_next_shuffle(&mut self) -> Option<ReservedNext> {
        let distinct = self.distinct_recording_indices();
        if distinct.is_empty() {
            return None;
        }

        let current_key = self.current().map(|e| e.dedupe_key().to_owned());
        let mut candidates: Vec<usize> = distinct
            .iter()
            .copied()
            .filter(|&i| {
                !self
                    .cycle_played_keys
                    .contains(self.entries[i].dedupe_key())
            })
            .collect();

        if candidates.is_empty() {
            if self.repeat_mode == QueueRepeatMode::Off {
                return None;
            }
            self.cycle_played_keys.clear();
            candidates = distinct
                .iter()
                .copied()
                .filter(|&i| current_key.as_deref() != Some(self.entries[i].dedupe_key()))
                .collect();
            if candidates.is_empty() {
                candidates = distinct;
            }
        }

        let pick = candidates[self.rng.next_index(candidates.len())];
        Some(ReservedNext::Queue {
            id: self.entries[pick].id.clone(),
        })
    }

    fn compute_next_smart_shuffle(&mut self) -> Option<ReservedNext> {
        let distinct = self.distinct_recording_indices();
        let total = distinct.len();
        if total == 0 {
            return None;
        }

        // Require at least 90% of distinct recordings to have played before repeating any.
        let threshold = (total * 9).div_ceil(10); // ceil(0.9 * total)

        let recent_in_queue: Vec<&str> = self
            .recent_keys
            .iter()
            .map(|s| s.as_str())
            .filter(|key| {
                distinct
                    .iter()
                    .any(|&i| self.entries[i].dedupe_key() == *key)
            })
            .collect();

        let excluded_count = recent_in_queue.len().min(threshold.saturating_sub(1));
        let excluded: HashSet<&str> = if recent_in_queue.len() < threshold {
            // Fewer than 90% played: exclude every recently played recording.
            recent_in_queue.iter().copied().collect()
        } else {
            // At least 90% played: keep the newest (threshold - 1) excluded so the
            // oldest recordings become eligible again without immediate repeats.
            recent_in_queue
                .iter()
                .rev()
                .take(excluded_count)
                .copied()
                .collect()
        };

        let mut candidates: Vec<usize> = distinct
            .iter()
            .copied()
            .filter(|&i| !excluded.contains(self.entries[i].dedupe_key()))
            .collect();

        if candidates.is_empty() {
            candidates = distinct;
        }

        let pick = candidates[self.rng.next_index(candidates.len())];
        Some(ReservedNext::Queue {
            id: self.entries[pick].id.clone(),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    fn entry(id: &str, canonical_key: &str, is_lossless: bool) -> QueueEntry {
        QueueEntry {
            id: id.to_owned(),
            canonical_key: canonical_key.to_owned(),
            title: format!("Title {id}"),
            artist: "Artist".to_owned(),
            album: "Album".to_owned(),
            duration_ms: 180_000,
            is_lossless,
        }
    }

    fn make_queue(count: usize) -> Vec<QueueEntry> {
        (0..count)
            .map(|i| entry(&format!("t{i}"), &format!("k{i}"), i % 2 == 0))
            .collect()
    }

    #[test]
    fn peek_next_always_equals_advance_next_across_all_modes() {
        let modes = [
            (QueueShuffleMode::Off, QueueRepeatMode::Off),
            (QueueShuffleMode::Off, QueueRepeatMode::All),
            (QueueShuffleMode::Off, QueueRepeatMode::One),
            (QueueShuffleMode::Shuffle, QueueRepeatMode::Off),
            (QueueShuffleMode::Shuffle, QueueRepeatMode::All),
            (QueueShuffleMode::SmartShuffle, QueueRepeatMode::Off),
            (QueueShuffleMode::SmartShuffle, QueueRepeatMode::All),
        ];

        for (shuffle, repeat) in modes {
            let mut engine = PlaybackQueueEngine::new(42);
            engine.set_shuffle_mode(shuffle);
            engine.set_repeat_mode(repeat);
            engine.set_queue(make_queue(8), 0);

            for step in 0..20 {
                let peeked = engine.peek_next().map(|e| e.id.clone());
                let peeked_again = engine.peek_next().map(|e| e.id.clone());
                assert_eq!(
                    peeked, peeked_again,
                    "peek_next unstable at step {step} ({shuffle:?}, {repeat:?})"
                );
                let advanced = engine.advance_next().map(|e| e.id.clone());
                assert_eq!(
                    peeked, advanced,
                    "peek_next != advance_next at step {step} ({shuffle:?}, {repeat:?})"
                );
                if advanced.is_none() {
                    break;
                }
            }
        }
    }

    #[test]
    fn shuffle_skips_duplicate_recordings_and_prefers_lossless() {
        let entries = vec![
            entry("a_lossy", "song_a", false),
            entry("a_flac", "song_a", true),
            entry("b_lossy", "song_b", false),
            entry("b_flac", "song_b", true),
            entry("c_flac", "song_c", true),
        ];
        let mut engine = PlaybackQueueEngine::new(99);
        engine.set_shuffle_mode(QueueShuffleMode::Shuffle);
        engine.set_repeat_mode(QueueRepeatMode::Off);
        engine.set_queue(entries, 0);

        let mut seen_keys = HashSet::new();
        seen_keys.insert(engine.current().unwrap().canonical_key.clone());

        let mut played_ids = vec![engine.current().unwrap().id.clone()];
        while let Some(next) = engine.advance_next() {
            assert!(
                seen_keys.insert(next.canonical_key.clone()),
                "duplicate recording played in same shuffle cycle: {}",
                next.canonical_key
            );
            assert!(
                next.is_lossless,
                "expected lossless copy to be preferred, got {}",
                next.id
            );
            played_ids.push(next.id.clone());
        }
        assert_eq!(played_ids.len(), 3, "should play each distinct song once");
    }

    #[test]
    fn smart_shuffle_waits_until_90_percent_played() {
        // 10 distinct recordings -> 90% threshold is 9 distinct recordings.
        let mut engine = PlaybackQueueEngine::new(12345);
        engine.set_shuffle_mode(QueueShuffleMode::SmartShuffle);
        engine.set_repeat_mode(QueueRepeatMode::All);
        engine.set_queue(make_queue(10), 0);

        let mut seen = HashSet::new();
        seen.insert(engine.current().unwrap().canonical_key.clone());

        // Steps 1..=8 (total 9 distinct recordings including index 0) must never repeat.
        for step in 1..9 {
            let next = engine.advance_next().expect("smart shuffle should advance");
            assert!(
                seen.insert(next.canonical_key.clone()),
                "repeated {} at step {step} before 90% played",
                next.canonical_key
            );
        }
        assert_eq!(seen.len(), 9);

        // Step 9 reaches the 10th distinct recording before any repeat is even possible.
        let tenth = engine.advance_next().unwrap();
        seen.insert(tenth.canonical_key.clone());
        assert_eq!(seen.len(), 10);
    }

    #[test]
    fn up_next_precedes_regular_queue() {
        let mut engine = PlaybackQueueEngine::new(7);
        engine.set_queue(make_queue(5), 0);
        engine.enqueue_last(entry("u1", "ku1", true));
        engine.enqueue_last(entry("u2", "ku2", true));
        engine.enqueue_next(entry("u0", "ku0", true));

        assert_eq!(engine.peek_next().unwrap().id, "u0");
        assert_eq!(engine.advance_next().unwrap().id, "u0");
        assert_eq!(engine.advance_next().unwrap().id, "u1");
        assert_eq!(engine.advance_next().unwrap().id, "u2");
        assert_eq!(engine.advance_next().unwrap().id, "t1");
    }

    #[test]
    fn clear_up_next_invalidates_reserved_pick() {
        let mut engine = PlaybackQueueEngine::new(7);
        engine.set_queue(make_queue(4), 0);
        engine.enqueue_next(entry("u0", "ku0", true));
        assert_eq!(engine.peek_next().unwrap().id, "u0");
        engine.clear_up_next();
        assert_eq!(engine.peek_next().unwrap().id, "t1");
        assert_eq!(engine.advance_next().unwrap().id, "t1");
    }

    #[test]
    fn repeat_modes_off_all_one() {
        let mut engine = PlaybackQueueEngine::new(1);
        engine.set_queue(make_queue(2), 0);

        engine.set_repeat_mode(QueueRepeatMode::One);
        assert_eq!(engine.advance_next().unwrap().id, "t0");
        assert_eq!(engine.advance_next().unwrap().id, "t0");

        engine.set_repeat_mode(QueueRepeatMode::All);
        assert_eq!(engine.advance_next().unwrap().id, "t1");
        assert_eq!(engine.advance_next().unwrap().id, "t0");

        engine.set_repeat_mode(QueueRepeatMode::Off);
        assert_eq!(engine.advance_next().unwrap().id, "t1");
        assert!(engine.advance_next().is_none());
    }

    #[test]
    fn remove_and_move_keep_active_index_stable() {
        let mut engine = PlaybackQueueEngine::new(1);
        engine.set_queue(make_queue(5), 2);
        assert_eq!(engine.current().unwrap().id, "t2");

        // Removing before current decrements current_index.
        assert_eq!(engine.remove_at(0).unwrap().id, "t0");
        assert_eq!(engine.current().unwrap().id, "t2");
        assert_eq!(engine.current_index(), Some(1));

        // Moving active item updates current_index to follow it.
        assert!(engine.move_item(1, 3));
        assert_eq!(engine.current().unwrap().id, "t2");
        assert_eq!(engine.current_index(), Some(3));

        // Moving an item from before current to after current decrements current_index.
        assert!(engine.move_item(0, 3));
        assert_eq!(engine.current().unwrap().id, "t2");
        assert_eq!(engine.current_index(), Some(2));
    }

    #[test]
    fn previous_uses_history_then_falls_back() {
        let mut engine = PlaybackQueueEngine::new(1);
        engine.set_queue(make_queue(3), 0);
        assert_eq!(engine.advance_next().unwrap().id, "t1");
        assert_eq!(engine.previous().unwrap().id, "t0");
        assert_eq!(engine.previous().unwrap().id, "t0");
    }
}
