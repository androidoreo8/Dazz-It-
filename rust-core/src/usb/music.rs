//! Direct local playback. Only the producer touches files or decoder memory.
use super::stream::StereoSource;
use crate::api::{AudioFormat, LocalCodec, LocalSession, PlayerError};
use crate::local::Group;
use std::{
    sync::atomic::{AtomicBool, Ordering::Acquire},
    thread::{self, sleep},
    time::Duration,
};

struct Music<'a> {
    rx: rtrb::Consumer<[i32; 2]>,
    stop: &'a AtomicBool,
    paused: &'a AtomicBool,
    pause: crate::local::PauseRamp,
    lead: u32,
    tail: u32,
    clock: Option<&'a std::sync::atomic::AtomicU64>,
    played: u64,
    missing: u64,
    ramp: u32,
    gain: Option<crate::local::MixerGain>,
    fading: Option<u32>,
    ended: bool,
}

impl StereoSource for Music<'_> {
    fn next_stereo(&mut self) -> Option<[i32; 2]> {
        if self.lead > 0 && !self.stop.load(Acquire) {
            self.lead -= 1;
            return Some([0; 2]);
        }
        if !self.ended {
            if self.stop.load(Acquire) && self.fading.is_none() {
                self.fading = Some(if self.pause.level == 0 {
                    0
                } else {
                    self.ramp.min(self.rx.slots() as u32)
                });
            }
            if self.fading != Some(0) {
                if self.fading.is_none() && !self.pause.advance(self.paused.load(Acquire)) {
                    return Some([0; 2]);
                }
                let frame = self.rx.pop().ok().or_else(|| {
                    // Re-check after producer exit to include its final push.
                    if self.rx.is_abandoned() {
                        self.rx.pop().ok()
                    } else {
                        self.missing += 1;
                        Some([0; 2])
                    }
                });
                if let Some(mut pair) = frame {
                    self.played += 1;
                    if let Some(clock) = self.clock.filter(|_| self.played.is_multiple_of(128)) {
                        clock.store(
                            self.played - self.missing,
                            std::sync::atomic::Ordering::Release,
                        );
                    }
                    if self.pause.level < self.pause.full {
                        pair = pair.map(|v| {
                            (i64::from(v) * i64::from(self.pause.level)
                                / i64::from(self.pause.full)) as i32
                        });
                    }
                    if let Some(left) = &mut self.fading {
                        *left -= 1;
                        pair = pair.map(|v| {
                            (i64::from(v) * i64::from(*left) / i64::from(self.ramp)) as i32
                        });
                    }
                    if let Some(gain) = &mut self.gain {
                        pair = gain.direct(pair);
                    }
                    return Some(pair);
                }
            }
            self.ended = true;
        }
        self.tail = self.tail.checked_sub(1)?;
        Some([0; 2])
    }
}

pub(crate) fn play(
    fds: Vec<i32>,
    usb_fd: i32,
    raw: &[u8],
    session: &LocalSession,
    eq: crate::dsp::guard::Controls,
    mut ready: impl FnMut(LocalCodec, AudioFormat, u64, bool),
) -> Result<String, PlayerError> {
    let groups = Group::<i32>::open(fds, session)?;
    let mut first = 0;
    let mut reports = Vec::new();
    for (index, track) in groups.into_iter().enumerate() {
        if session.cancelled.load(Acquire) {
            break;
        }
        track.begin(session, first);
        let count = track.count;
        first += count as u32;
        let text = play_group(track, usb_fd, raw, session, &eq, |c, f, d| {
            ready(c, f, d, index > 0)
        })?;
        reports.push(format!(
            "Group {} · {count} tracks · one USB stream\n{text}",
            index + 1
        ));
    }
    Ok(reports.join("\n"))
}
fn play_group(
    mut track: Group<i32>,
    usb_fd: i32,
    raw: &[u8],
    session: &LocalSession,
    eq: &crate::dsp::guard::Controls,
    ready: impl FnOnce(LocalCodec, AudioFormat, u64),
) -> Result<String, PlayerError> {
    let fmt = track.format;
    let rate = fmt.sample_rate;
    if fmt.channels != 2
        || track.floating
        || !matches!(rate, 44100 | 48000 | 88200 | 96000 | 176400 | 192000)
    {
        return Err(PlayerError::Output {
            msg: "Choose stereo integer FLAC, ALAC or WAV at 44.1–192 kHz".into(),
        });
    }
    // Preserve all significant bits even if MP4 omits the source precision.
    let bits = match fmt.bit_depth {
        1..=16 => 16,
        17..=24 => 24,
        _ => 32,
    };
    let codec = track.codec;
    let tuned = session.tuned;
    let mut tuner = session.tuned.then(crate::dsp::tuning::Tuner::default);
    let duration = if session.tuned {
        track.duration_ms.saturating_mul(55) / 54
    } else {
        track.duration_ms
    };
    let (mut tx, rx) = rtrb::RingBuffer::new(rate as usize / 2);
    let stop = &session.cancelled;
    let cancel = stop.clone();
    let mut chain = crate::dsp::guard::Chain::new(eq, rate);
    let worker = thread::Builder::new()
        .name("dazzit-decode".into())
        .spawn(move || -> Result<(), PlayerError> {
            while !cancel.load(Acquire) && !tx.is_abandoned() {
                let Some(mut data) = track.tuned_next(&mut tuner)? else {
                    break;
                };
                if tuned {
                    chain.tuned_integer(&mut data, bits);
                } else {
                    chain.integer(&mut data, bits);
                }
                for pair in data.as_chunks::<2>().0 {
                    while tx.push(*pair).is_err() {
                        if cancel.load(Acquire) || tx.is_abandoned() {
                            return Ok(());
                        }
                        sleep(Duration::from_millis(2));
                    }
                }
            }
            Ok(())
        })
        .map_err(|e| PlayerError::Io { msg: e.to_string() })?;
    while rx.slots() < rate as usize / 4 && !rx.is_abandoned() && !stop.load(Acquire) {
        sleep(Duration::from_millis(2));
    }
    if stop.load(Acquire) {
        return Ok("Stopped before USB start".into());
    }
    let mut source = Music {
        rx,
        stop,
        paused: &session.paused,
        pause: crate::local::PauseRamp::for_start(rate, session),
        lead: rate / 10,
        tail: rate / 10,
        clock: Some(&session.frames),
        played: 0,
        missing: 0,
        ramp: rate * 12 / 1000,
        gain: crate::local::MixerGain::new(rate, session),
        fading: None,
        ended: false,
    };
    ready(codec, fmt, duration);
    let report = super::usbfs::play_source(usb_fd, raw, rate, bits, true, None, &mut source)?;
    let (played, missing) = (source.played - source.missing, source.missing);
    drop(source);
    if !stop.load(Acquire) {
        worker.join().map_err(|_| PlayerError::Decode {
            msg: "Decoder thread failed".into(),
        })??;
    }
    let end = if stop.load(Acquire) {
        "Stopped"
    } else {
        "Finished"
    };
    Ok(format!(
        "{report}{end} · {codec:?} · {played} source frames · {missing} underrun frames"
    ))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn direct_session_live_gain_and_exact_unity() {
        let session = LocalSession::playback_session(123, 1., 0, true);
        assert!(session.tuned);
        assert_eq!(session.offset, 123);
        let mut gain = crate::local::MixerGain::new(1000, &session).unwrap();
        let pair = [i32::MAX, i32::MIN + 1];
        assert_eq!(gain.direct(pair), pair);
        session.set_mixer_gain(0.5);
        for _ in 0..11 {
            gain.direct(pair);
        }
        assert_eq!(gain.direct([1024, -512]), [512, -256]);
        session.set_mixer_gain(0.);
        for _ in 0..11 {
            gain.direct(pair);
        }
        assert_eq!(gain.direct(pair), [0, 0]);
        let fade = LocalSession::playback_session(0, 1., 10, false);
        let mut gain = crate::local::MixerGain::new(1000, &fade).unwrap();
        assert_eq!(gain.direct(pair), [0, 0]);
        assert!(crate::local::MixerGain::new(1000, &LocalSession::new()).is_none());
    }

    #[test]
    fn invalid_document_never_claims_output() {
        assert!(play(
            vec![-1],
            -1,
            &[],
            &LocalSession::new(),
            Default::default(),
            |_, _, _, _| panic!()
        )
        .is_err());
    }
    #[test]
    fn music_preserves_stereo_padding_and_eof() {
        let (mut tx, rx) = rtrb::RingBuffer::new(4);
        let stop = AtomicBool::new(false);
        let mut s = Music {
            rx,
            stop: &stop,
            paused: &AtomicBool::new(false),
            pause: crate::local::PauseRamp::new(400),
            lead: 1,
            tail: 1,
            clock: None,
            played: 0,
            missing: 0,
            ramp: 3,
            gain: None,
            fading: None,
            ended: false,
        };
        assert_eq!(s.next_stereo(), Some([0, 0]));
        assert_eq!(s.next_stereo(), Some([0, 0]));
        tx.push([i32::MIN, 12345]).unwrap();
        drop(tx);
        assert_eq!(s.next_stereo(), Some([i32::MIN, 12345]));
        assert_eq!(s.next_stereo(), Some([0, 0]));
        assert_eq!(s.next_stereo(), None);
        assert_eq!(s.missing, 1);
    }
    #[test]
    fn pause_keeps_usb_active_without_draining_or_counting_underruns() {
        let (mut tx, rx) = rtrb::RingBuffer::new(6);
        for _ in 0..6 {
            tx.push([100, -100]).unwrap();
        }
        let session = LocalSession::new();
        let mut s = Music {
            rx,
            stop: &session.cancelled,
            paused: &session.paused,
            pause: crate::local::PauseRamp::new(400),
            lead: 0,
            tail: 1,
            clock: None,
            played: 0,
            missing: 0,
            ramp: 2,
            gain: None,
            fading: None,
            ended: false,
        };
        session.set_paused(true);
        assert_eq!(s.next_stereo(), Some([50, -50]));
        for _ in 0..1000 {
            assert_eq!(s.next_stereo(), Some([0, 0]));
        }
        assert_eq!((s.played, s.missing), (2, 0));
        session.set_paused(false);
        assert_eq!(s.next_stereo(), Some([50, -50]));
        assert_eq!(s.next_stereo(), Some([100, -100]));
        session.set_paused(true);
        s.next_stereo();
        s.next_stereo();
        session.stop();
        assert_eq!(s.next_stereo(), Some([0, 0]));
        assert_eq!(s.next_stereo(), None);
    }
    #[test]
    fn direct_stop_emits_only_ramp_and_tail() {
        let (mut tx, rx) = rtrb::RingBuffer::new(8);
        for _ in 0..8 {
            tx.push([300, -300]).unwrap();
        }
        let stop = AtomicBool::new(true);
        let mut s = Music {
            rx,
            stop: &stop,
            paused: &AtomicBool::new(false),
            pause: crate::local::PauseRamp::new(400),
            lead: 0,
            tail: 1,
            clock: None,
            played: 0,
            missing: 0,
            ramp: 3,
            gain: None,
            fading: None,
            ended: false,
        };
        let out: Vec<_> = std::iter::from_fn(|| s.next_stereo()).collect();
        assert_eq!(out, [[200, -200], [100, -100], [0, 0], [0, 0]]);
    }
}
