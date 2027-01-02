//! Outgoing YouTube heart taps only. There is deliberately no library or sync input.
use crate::api::YoutubeLikeWrite;
use serde::{Deserialize, Serialize};

const LIMIT: usize = 32;
const DELAYS: [i64; 3] = [750, 5_000, 30_000];

#[derive(Serialize, Deserialize)]
struct Pending {
    video: String,
    liked: bool,
    attempts: usize,
    due: i64,
}

#[derive(Default, Serialize, Deserialize)]
pub(crate) struct Queue {
    owner: String,
    pending: Vec<Pending>,
    pub(crate) paused: bool,
}

fn valid(video: &str) -> bool {
    video.len() == 11
        && video
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
}

impl Queue {
    pub(crate) fn restore(owner: String, saved: &str) -> Self {
        if owner.is_empty() {
            return Self::default();
        }
        if let Ok(mut old) = serde_json::from_str::<Self>(saved) {
            if owner == old.owner && old.pending.len() <= LIMIT {
                old.pending
                    .retain(|p| valid(&p.video) && p.attempts < DELAYS.len());
                return old;
            }
        }
        Self {
            owner,
            ..Self::default()
        }
    }

    pub(crate) fn snapshot(&self) -> String {
        if self.pending.is_empty() && !self.paused {
            return String::new();
        }
        serde_json::to_string(self).unwrap_or_default()
    }

    pub(crate) fn tap(&mut self, track: &str, video: String, liked: bool, now: i64) {
        if self.owner.is_empty()
            || self.paused
            || !valid(&video)
            || track.strip_prefix("yt:") != Some(video.as_str())
        {
            return;
        }
        self.pending.retain(|p| p.video != video);
        if self.pending.len() == LIMIT {
            self.pending.remove(0);
        }
        self.pending.push(Pending {
            video,
            liked,
            attempts: 0,
            due: now.saturating_add(DELAYS[0]),
        });
    }

    pub(crate) fn reserve(&mut self, now: i64) -> Option<YoutubeLikeWrite> {
        if self.paused {
            return None;
        }
        let p = self.pending.iter_mut().min_by_key(|p| p.due)?;
        let wait_ms = p.due.saturating_sub(now).max(0);
        if wait_ms == 0 {
            p.attempts += 1;
            if let Some(delay) = DELAYS.get(p.attempts) {
                p.due = now.saturating_add(*delay);
            }
        }
        Some(YoutubeLikeWrite {
            video_id: p.video.clone(),
            liked: p.liked,
            wait_ms,
        })
    }

    pub(crate) fn complete(&mut self, video: &str, retry: bool, auth_failed: bool) {
        self.paused |= auth_failed;
        // A tap during HTTP replaced this entry and reset its attempt count.
        self.pending.retain(|p| {
            p.video != video || p.attempts == 0 || (retry && p.attempts < DELAYS.len())
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const VIDEO: &str = "abc-123_DEF";
    const TRACK: &str = "yt:abc-123_DEF";

    #[test]
    fn default_off_sign_out_and_account_switch_discard_work() {
        let mut q = Queue::default();
        q.tap(TRACK, VIDEO.into(), true, 0);
        assert!(q.snapshot().is_empty());
        let mut q = Queue::restore("first".into(), "");
        q.tap(TRACK, VIDEO.into(), true, 0);
        let saved = q.snapshot();
        assert!(!saved.is_empty());
        for owner in ["", "second"] {
            assert!(Queue::restore(owner.into(), &saved).snapshot().is_empty());
        }
    }

    #[test]
    fn exact_youtube_tracks_only() {
        let mut q = Queue::restore("first".into(), "");
        for track in ["spotify:abc-123_DEF", "local", "yt:other_video", "deezer:2"] {
            q.tap(track, VIDEO.into(), true, 0);
        }
        q.tap("yt:https://bad", "https://bad".into(), true, 0);
        assert!(q.snapshot().is_empty());
    }

    #[test]
    fn final_tap_wins_even_across_restart_and_late_reply() {
        let mut q = Queue::restore("first".into(), "");
        q.tap(TRACK, VIDEO.into(), true, 0);
        q.tap(TRACK, VIDEO.into(), false, 600);
        let mut q = Queue::restore("first".into(), &q.snapshot());
        assert_eq!(q.reserve(750).unwrap().wait_ms, 600);
        let write = q.reserve(1350).unwrap();
        assert_eq!(write.wait_ms, 0);
        assert!(!write.liked);
        q.tap(TRACK, VIDEO.into(), true, 1400);
        q.complete(VIDEO, false, false);
        assert!(q.reserve(2150).unwrap().liked);
        q.complete(VIDEO, false, false);
        assert!(q.reserve(9999).is_none());
    }

    #[test]
    fn bounded_retries_survive_restart() {
        let mut q = Queue::restore("first".into(), "");
        q.tap(TRACK, VIDEO.into(), true, 0);
        for time in [750, 5750, 35750] {
            q = Queue::restore("first".into(), &q.snapshot());
            assert_eq!(q.reserve(time - 1).unwrap().wait_ms, 1);
            assert_eq!(q.reserve(time).unwrap().wait_ms, 0);
            q.complete(VIDEO, true, false);
        }
        assert!(q.reserve(i64::MAX).is_none());
    }

    #[test]
    fn auth_failure_pauses_the_whole_queue() {
        let mut q = Queue::restore("first".into(), "");
        q.tap(TRACK, VIDEO.into(), true, 0);
        q.tap("yt:other_video", "other_video".into(), false, 1);
        q.reserve(750);
        q.complete(VIDEO, false, true);
        let mut q = Queue::restore("first".into(), &q.snapshot());
        assert!(q.paused && q.reserve(9000).is_none());
    }
}
