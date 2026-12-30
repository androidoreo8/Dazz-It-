//! Short, silent AAudio route trial. Never opens a decoder or Direct USB.
//! Frame counters and callback reads do not measure acoustic presentation.
use super::{AaudioSink, AudioOutputConfig, AudioOutputSink, OutputBackendKind};
use crate::api::DualDazzResult::{self, *};
use std::time::{Duration, Instant};

const RATE: u32 = 48_000;
const QUEUE: usize = 3840; // 80 ms per stereo ring
static SILENCE: [f32; QUEUE * 2] = [0.0; QUEUE * 2];

struct Leg {
    id: i32,
    sink: Box<dyn AudioOutputSink>,
    submitted: u64,
}

impl Leg {
    fn routed(&self) -> bool {
        let facts = self.sink.granted_facts();
        !self.sink.is_disconnected()
            && facts.backend == OutputBackendKind::Aaudio
            && facts.device_id == self.id
            && facts.sample_rate == RATE
            && facts.channels == 2
            && facts.sharing_mode == 1
            && (1..=7200).contains(&facts.buffer_size_frames) // 150 ms max
    }

    fn refill(&mut self) -> Option<u64> {
        let ring = self.sink.ring();
        let queued = ring.queued_frames();
        let consumed = self.submitted.checked_sub(queued as u64)?;
        let missing = QUEUE.checked_sub(queued)? * 2;
        // Both gains are permanently muted. No user PCM ever enters these rings.
        if ring.push(&SILENCE[..missing]) != missing {
            return None;
        }
        self.submitted += (missing / 2) as u64;
        Some(consumed)
    }
}

impl Drop for Leg {
    fn drop(&mut self) {
        let _ = self.sink.stop();
    }
}

pub(crate) struct Trial {
    legs: [Leg; 2],
    start: Instant,
    baseline: Option<[u64; 4]>,
}

impl Trial {
    pub(crate) fn open(wired: i32, bluetooth: i32) -> Option<Self> {
        if !AaudioSink::can_enumerate_routes() {
            return None;
        }
        Self::start(wired, bluetooth, |config| {
            Some(Box::new(AaudioSink::open(config).ok()?))
        })
    }

    fn start(
        wired: i32,
        bluetooth: i32,
        mut open: impl FnMut(AudioOutputConfig) -> Option<Box<dyn AudioOutputSink>>,
    ) -> Option<Self> {
        if wired <= 0 || bluetooth <= 0 || wired == bluetooth {
            return None;
        }
        let mut make = |id| {
            let mut config = AudioOutputConfig::new(RATE, 2);
            config.device_id = Some(id);
            config.ring_buffer_ms = Some(80);
            Some(Leg {
                id,
                sink: open(config)?,
                submitted: 0,
            })
        };
        let mut legs = [make(wired)?, make(bluetooth)?];
        for leg in &mut legs {
            if !leg.routed() {
                return None;
            }
            leg.refill()?;
        }
        for leg in &mut legs {
            leg.sink.start().ok()?;
        }
        Some(Self {
            legs,
            start: Instant::now(),
            baseline: None,
        })
    }

    pub(crate) fn sample(&mut self) -> DualDazzResult {
        self.observe(self.start.elapsed())
    }

    fn observe(&mut self, elapsed: Duration) -> DualDazzResult {
        let mut now = [0; 4];
        for (i, leg) in self.legs.iter_mut().enumerate() {
            if !leg.routed() {
                return Unavailable;
            }
            if leg.sink.underrun_count() != 0 {
                return Unstable;
            }
            let Some(consumed) = leg.refill() else {
                return Unstable;
            };
            now[i] = consumed;
            now[i + 2] = leg.sink.frames_played();
        }
        let ms = elapsed.as_millis() as u64;
        if ms > 950 {
            return Unstable;
        }
        // Allow up to 300 ms to prime both streams. Then compare two independent
        // ring drains and two framework counters for another 500 ms.
        if ms < 300 {
            return Checking;
        }
        if now.contains(&0) || now[0].abs_diff(now[1]) > 7200 || now[2].abs_diff(now[3]) > 7200 {
            return Unstable;
        }
        let base = self.baseline.get_or_insert(now);
        let mut delta = [0; 4];
        for i in 0..4 {
            let Some(n) = now[i].checked_sub(base[i]) else {
                return Unstable;
            };
            delta[i] = n;
        }
        // Reject more than 40 ms relative drift or clocks outside a 60 ms
        // scheduling tolerance. A delayed observer cannot report success.
        if delta[0].abs_diff(delta[1]) > 1920
            || delta[2].abs_diff(delta[3]) > 1920
            || delta.iter().any(|n| n.abs_diff((ms - 300) * 48) > 2880)
        {
            return Unstable;
        }
        if ms >= 800 {
            SilentProgress
        } else {
            Checking
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::{DualDazzProbe, PlayerError};
    use crate::output::{AudioRing, GrantedOutputFacts, MockAudioSink};
    use std::sync::{Arc, Mutex};

    #[derive(Clone)]
    struct Device(Arc<Mutex<MockAudioSink>>);
    impl AudioOutputSink for Device {
        fn start(&mut self) -> Result<(), PlayerError> {
            self.0.lock().unwrap().start()
        }
        fn pause(&mut self) -> Result<(), PlayerError> {
            unreachable!()
        }
        fn resume(&mut self) -> Result<(), PlayerError> {
            unreachable!()
        }
        fn flush(&mut self) -> Result<(), PlayerError> {
            unreachable!()
        }
        fn stop(&mut self) -> Result<(), PlayerError> {
            self.0.lock().unwrap().stop()
        }
        fn ring(&self) -> Arc<AudioRing> {
            self.0.lock().unwrap().ring()
        }
        fn granted_facts(&self) -> GrantedOutputFacts {
            self.0.lock().unwrap().granted_facts()
        }
        fn underrun_count(&self) -> u32 {
            self.0.lock().unwrap().underrun_count()
        }
        fn frames_played(&self) -> u64 {
            self.0.lock().unwrap().frames_played()
        }
        fn is_disconnected(&self) -> bool {
            self.0.lock().unwrap().is_disconnected()
        }
    }

    fn pair() -> (Trial, Vec<Device>) {
        let mut devices = vec![];
        let trial = Trial::start(11, 22, |cfg| {
            assert!(!cfg.prefer_exclusive);
            let mut mock = MockAudioSink::new(cfg);
            mock.granted.backend = OutputBackendKind::Aaudio;
            mock.granted.sharing_mode = 1;
            let dev = Device(Arc::new(Mutex::new(mock)));
            devices.push(dev.clone());
            Some(Box::new(dev))
        })
        .unwrap();
        (trial, devices)
    }

    #[test]
    fn two_silent_callbacks_must_progress_and_remain_bounded() {
        for (bt_frames, expected) in [
            (480, SilentProgress),
            (420, Unstable),
            (0, Unstable),
            (4000, Unstable),
        ] {
            let (mut trial, devices) = pair();
            let mut result = Checking;
            for tick in 1..=80 {
                for (dev, n) in devices.iter().zip([480, bt_frames]) {
                    assert!(dev
                        .0
                        .lock()
                        .unwrap()
                        .render_frames(n)
                        .iter()
                        .all(|v| *v == 0.0));
                    assert!(dev.ring().queued_frames() <= QUEUE);
                }
                result = trial.observe(Duration::from_millis(tick * 10));
                if result != Checking {
                    break;
                }
            }
            assert_eq!(result, expected);
            drop(trial);
            assert!(devices
                .iter()
                .all(|dev| !dev.0.lock().unwrap().is_started()));
        }
    }

    #[test]
    fn loss_redirect_or_excessive_buffer_stops_both_through_api() {
        for fault in 0..4 {
            let (trial, devices) = pair();
            {
                let mut bt = devices[1].0.lock().unwrap();
                match fault {
                    0 => bt.set_disconnected(true),
                    1 => bt.granted.device_id = 11,
                    2 => bt.granted.device_id = -1,
                    _ => bt.granted.buffer_size_frames = 7201,
                }
            }
            let api = DualDazzProbe {
                trial: Mutex::new(Some(trial)),
            };
            assert_eq!(api.sample(), Unavailable);
            assert!(devices
                .iter()
                .all(|dev| !dev.0.lock().unwrap().is_started()));
            assert_eq!(api.sample(), Unavailable);
        }
    }

    #[test]
    fn no_duplicate_route_or_partial_open_leak() {
        assert!(Trial::start(11, 11, |_| panic!()).is_none());
        assert!(Trial::start(0, 11, |_| panic!()).is_none());
        let mut ring = None;
        assert!(Trial::start(11, 22, |cfg| {
            if cfg.device_id == Some(22) {
                return None;
            }
            let sink = MockAudioSink::new(cfg);
            ring = Some(Arc::downgrade(&sink.ring()));
            Some(Box::new(sink))
        })
        .is_none());
        assert!(ring.unwrap().upgrade().is_none());
        #[cfg(not(target_os = "android"))]
        assert_eq!(DualDazzProbe::new(11, 22).sample(), Unavailable);
    }
}
