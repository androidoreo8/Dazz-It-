//! One directional grant per authenticated TLS connection. The recipient's
//! random nonce identifies this session, it is neither a key nor proof of identity.
use crate::api::RemoteSignal::{self, *};

struct Direction {
    nonce: [u8; 16],
    next: u32,
    last_ms: Option<u64>,
}

impl Direction {
    fn new(nonce: &[u8]) -> Option<Self> {
        Some(Self {
            nonce: nonce.try_into().ok()?,
            next: 1,
            last_ms: None,
        })
    }

    fn advance(&mut self, now: u64) -> Option<()> {
        if let Some(last) = self.last_ms {
            if now.checked_sub(last)? < 250 {
                return None;
            }
        }
        self.last_ms = Some(now);
        self.next = self.next.checked_add(1)?;
        Some(())
    }
}

pub(crate) struct Session {
    controller: bool,
    start: u64,
    sent: Direction,
    received: Direction,
}

const SIGNALS: [(u8, RemoteSignal, bool); 5] = [
    (1, Pause, true),
    (2, Resume, true),
    (0x81, Playing, false),
    (0x82, Paused, false),
    (0x83, Idle, false),
];

impl Session {
    pub(crate) fn new(controller: bool, local: &[u8], peer: &[u8], start: u64) -> Option<Self> {
        if local == peer {
            return None;
        }
        Some(Self {
            controller,
            start,
            sent: Direction::new(peer)?,
            received: Direction::new(local)?,
        })
    }

    pub(crate) fn encode(&mut self, signal: RemoteSignal, now: u64) -> Option<Vec<u8>> {
        let (code, _, _) = SIGNALS
            .iter()
            .find(|(_, s, command)| *s == signal && *command == self.controller)?;
        let mut bytes = self.sent.nonce.to_vec();
        bytes.extend(self.sent.next.to_be_bytes());
        bytes.push(*code);
        (now.checked_sub(self.start)? < 60_000).then_some(())?;
        self.sent.advance(now)?;
        Some(bytes)
    }

    pub(crate) fn accept(&mut self, frame: &[u8], now: u64) -> Option<RemoteSignal> {
        if frame.len() != 21
            || frame[..16] != self.received.nonce
            || frame[16..20] != self.received.next.to_be_bytes()
            || now.checked_sub(self.start)? >= 60_000
        {
            return None;
        }
        let (_, signal, _) = SIGNALS
            .iter()
            .find(|(code, _, command)| *code == frame[20] && *command != self.controller)?;
        self.received.advance(now)?;
        Some(*signal)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::RemotePolicy;

    fn controller() -> RemotePolicy {
        RemotePolicy::new(true, vec![1; 16], vec![2; 16], 100)
    }

    fn player() -> RemotePolicy {
        RemotePolicy::new(false, vec![2; 16], vec![1; 16], 100)
    }

    #[test]
    fn commands_and_state_are_distinct_and_ordered() {
        let (c, p) = (controller(), player());
        assert_eq!(p.accept(c.encode(Pause, 100).unwrap(), 110), Some(Pause));
        assert_eq!(c.accept(p.encode(Paused, 110).unwrap(), 120), Some(Paused));
        assert_eq!(p.accept(c.encode(Resume, 350).unwrap(), 360), Some(Resume));
        assert_eq!(
            c.accept(p.encode(Playing, 360).unwrap(), 370),
            Some(Playing)
        );
        assert_eq!(c.accept(p.encode(Idle, 610).unwrap(), 620), Some(Idle));
        assert_eq!(p.encode(Pause, 900), None);
        assert_eq!(c.encode(Playing, 900), None);
    }

    #[test]
    fn replay_gap_and_cross_session_are_terminal() {
        let (c, p) = (controller(), player());
        let first = c.encode(Pause, 100).unwrap();
        let second = c.encode(Resume, 400).unwrap();
        assert_eq!(player().accept(second.clone(), 400), None);
        assert_eq!(p.accept(first.clone(), 100), Some(Pause));
        assert_eq!(p.accept(first.clone(), 400), None);
        assert_eq!(p.accept(second, 800), None);
        let other = RemotePolicy::new(false, vec![3; 16], vec![1; 16], 100);
        assert_eq!(other.accept(first, 100), None);
    }

    #[test]
    fn unknown_command_state_injection_and_bad_lengths_fail_closed() {
        let frame = controller().encode(Pause, 100).unwrap();
        for byte in 0..=255 {
            let mut input = frame.clone();
            input[20] = byte;
            assert_eq!(player().accept(input, 100).is_some(), matches!(byte, 1 | 2));
            input = frame.clone();
            input[..16].fill(1);
            input[20] = byte;
            assert_eq!(
                controller().accept(input, 100).is_some(),
                matches!(byte, 0x81..=0x83)
            );
        }
        for size in [0, 1, 16, 20, 22, 255] {
            let mut input = frame.clone();
            input.resize(size, 0);
            assert_eq!(player().accept(input, 100), None);
        }
    }

    #[test]
    fn expiry_rate_and_revocation_stop_both_directions() {
        let (c, p) = (controller(), player());
        let first = c.encode(Pause, 100).unwrap();
        assert_eq!(p.accept(first.clone(), 100), Some(Pause));
        assert_eq!(p.accept(c.encode(Resume, 350).unwrap(), 349), None);
        assert_eq!(p.encode(Idle, 900), None);
        assert_eq!(c.encode(Pause, 599), None);
        for time in [99, 60_100] {
            assert_eq!(player().accept(first.clone(), time), None);
            assert_eq!(controller().encode(Resume, time), None);
        }
        let revoked = player();
        revoked.revoke();
        assert_eq!(revoked.accept(first, 200), None);
        assert_eq!(revoked.encode(Idle, 200), None);
    }
}
