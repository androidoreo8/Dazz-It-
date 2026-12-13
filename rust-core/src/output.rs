//! Tier C. The document worker feeds a bounded ring. Only Oboe consumes it.
use crate::api::{
    AudioFormat, LocalCodec, LocalSession, PlaybackObserver, PlaybackState, PlayerError,
};
use crate::local::{render, Frame, Group, StopFade};
use oboe::{
    AudioOutputCallback, AudioOutputStreamSafe, AudioStream, AudioStreamBuilder,
    DataCallbackResult, SampleRateConversionQuality, SharingMode, Stereo,
};
use std::{
    sync::{
        atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering::*},
        Arc,
    },
    thread::sleep,
    time::{Duration, Instant},
};

#[derive(Default)]
struct Stats {
    consumed: AtomicU64,
    underruns: AtomicU32,
    failed: AtomicBool,
    eof: AtomicBool,
    faded: AtomicBool,
}
struct Sink {
    gain: Option<crate::local::MixerGain>,
    cancelled: Arc<AtomicBool>,
    fade: StopFade,
    paused: Arc<AtomicBool>,
    ramp: crate::local::PauseRamp,
    rx: rtrb::Consumer<Frame>,
    stats: Arc<Stats>,
}
impl AudioOutputCallback for Sink {
    type FrameType = (f32, Stereo);
    fn on_audio_ready(
        &mut self,
        _: &mut dyn AudioOutputStreamSafe,
        frames: &mut [Frame],
    ) -> DataCallbackResult {
        if self.cancelled.load(Acquire) {
            let done = self.fade.fill(&mut self.rx, frames);
            let gain = self.ramp.gain();
            if let Some(level) = &mut self.gain {
                level.apply(frames);
            }
            for (l, r) in frames {
                *l *= gain;
                *r *= gain;
            }
            if done {
                self.stats.faded.store(true, Release);
            }
            return DataCallbackResult::Continue;
        }
        let paused = self.paused.load(Acquire);
        let n = if paused || self.ramp.level != self.ramp.full {
            let count = if paused {
                frames.len().min(self.ramp.level as usize)
            } else {
                frames.len()
            };
            frames[count..].fill((0., 0.));
            let n = render(&mut self.rx, &mut frames[..count]);
            for (l, r) in &mut frames[..n] {
                self.ramp.advance(paused);
                let gain = self.ramp.gain();
                *l *= gain;
                *r *= gain;
            }
            n
        } else {
            render(&mut self.rx, frames)
        };
        if !paused && n < frames.len() && !self.stats.eof.load(Acquire) {
            self.stats.underruns.fetch_add(1, Relaxed);
        }
        if let Some(level) = &mut self.gain {
            level.apply(&mut frames[..n]);
        }
        self.stats.consumed.fetch_add(n as u64, Release);
        DataCallbackResult::Continue
    }
    fn on_error_after_close(&mut self, _: &mut dyn AudioOutputStreamSafe, _: oboe::Error) {
        self.stats.failed.store(true, Release);
    }
}
fn error(e: impl std::fmt::Debug) -> PlayerError {
    PlayerError::Output {
        msg: format!("Oboe: {e:?}"),
    }
}
pub fn play(
    fds: Vec<i32>,
    session: &LocalSession,
    obs: &dyn PlaybackObserver,
    eq: &crate::dsp::guard::Controls,
    mut ready: impl FnMut(LocalCodec, AudioFormat, bool),
) -> Result<String, PlayerError> {
    let groups = Group::<f32>::open(fds, session)?;
    let mut first = 0;
    let mut reports = Vec::new();
    for (index, t) in groups.into_iter().enumerate() {
        if session.cancelled.load(Acquire) {
            break;
        }
        t.begin(session, first);
        let count = t.count;
        first += count as u32;
        ready(t.codec, t.format, index > 0);
        let text = play_group(t, session, obs, eq)?;
        reports.push(format!(
            "Group {} · {count} tracks · one mixer stream · {text}",
            index + 1
        ));
    }
    Ok(reports.join("\n"))
}
fn play_group(
    mut t: Group<f32>,
    session: &LocalSession,
    obs: &dyn PlaybackObserver,
    eq: &crate::dsp::guard::Controls,
) -> Result<String, PlayerError> {
    let rate = t.format.sample_rate;
    let mut dsp = crate::dsp::guard::Chain::new(eq, rate);
    let (mut tx, rx) = rtrb::RingBuffer::new(rate as usize / 2);
    let stats = Arc::new(Stats::default());
    let mut stream = AudioStreamBuilder::default()
        .set_output()
        .set_stereo()
        .set_f32()
        .set_sharing_mode(SharingMode::Shared)
        .set_sample_rate(rate as i32)
        .set_sample_rate_conversion_quality(SampleRateConversionQuality::High)
        .set_callback(Sink {
            gain: crate::local::MixerGain::new(rate, session),
            rx,
            cancelled: session.cancelled.clone(),
            fade: StopFade::new(rate),
            paused: session.paused.clone(),
            ramp: crate::local::PauseRamp::for_start(rate, session),
            stats: stats.clone(),
        })
        .open_stream()
        .map_err(error)?;

    // Wait on the worker only. Never block the callback or Android UI.
    // A disconnected or suspended stream may never invoke the callback again.
    let stopped = |running: bool| -> Result<String, PlayerError> {
        if !running {
            return Ok("Stopped before playback".into());
        }
        let deadline = Instant::now() + Duration::from_millis(250);
        while !stats.faded.load(Acquire) && !stats.failed.load(Acquire) && Instant::now() < deadline
        {
            sleep(Duration::from_millis(2));
        }
        if !stats.faded.load(Acquire) {
            return Ok("Stopped • fade not confirmed".into());
        }
        // Keep supplying zeros while Android presents the end of the ramp.
        sleep(Duration::from_millis(70));
        Ok("Stopped • fade rendered".into())
    };
    let mut sent = 0u64;
    let mut started = false;
    let mut last = 0;
    let mut progress = Instant::now();
    let mut report = Instant::now();
    let mut tuner = session.tuned.then(crate::dsp::tuning::Tuner::default);
    let duration = if session.tuned {
        t.duration_ms.saturating_mul(55) / 54
    } else {
        t.duration_ms
    };
    let mut check = || -> Result<bool, PlayerError> {
        if session.cancelled.load(Acquire) {
            return Ok(false);
        }
        if stats.failed.load(Acquire) {
            return Err(error("device disconnected"));
        }
        let n = stats.consumed.load(Acquire);
        session.frames.store(n, Release);
        if session.paused.load(Acquire) {
            progress = Instant::now();
            return Ok(true);
        }
        if n != last {
            last = n;
            progress = Instant::now();
        }
        if progress.elapsed() > Duration::from_secs(4) {
            return Err(error("output stalled"));
        }
        if report.elapsed() >= Duration::from_secs(2) {
            obs.on_state_changed(PlaybackState::Playing {
                position_ms: n * 1000 / rate as u64,
                duration_ms: duration,
            });
            report = Instant::now();
        }
        Ok(true)
    };
    let announce = || {
        obs.on_state_changed(PlaybackState::Playing {
            position_ms: 0,
            duration_ms: duration,
        })
    };
    while !session.cancelled.load(Acquire) {
        let Some(mut samples) = t.tuned_next(&mut tuner)? else {
            break;
        };
        dsp.float(&mut samples);
        for pair in samples.as_chunks::<2>().0 {
            let clean = |v: f32| if v.is_finite() { v.clamp(-1., 1.) } else { 0. };
            let frame = (clean(pair[0]), clean(pair[1]));
            while tx.push(frame).is_err() {
                if !started {
                    if session.cancelled.load(Acquire) {
                        return stopped(started);
                    }
                    stream.start().map_err(error)?;
                    started = true;
                    announce();
                }
                if !check()? {
                    return stopped(started);
                }
                sleep(Duration::from_millis(2));
            }
            sent += 1;
        }
    }
    if session.cancelled.load(Acquire) {
        return stopped(started);
    }
    if sent == 0 {
        return Err(PlayerError::Decode {
            msg: "No decodable audio".into(),
        });
    }
    stats.eof.store(true, Release);
    if !started {
        stream.start().map_err(error)?;
        started = true;
        announce();
    }
    while stats.consumed.load(Acquire) < sent {
        if !check()? {
            return stopped(started);
        }
        sleep(Duration::from_millis(5));
    }
    // Allow the final callback to reach the managed mixer.
    sleep(Duration::from_millis(150));
    if session.cancelled.load(Acquire) {
        return stopped(started);
    }
    stream.stop().map_err(error)?;
    let underruns = stats.underruns.load(Relaxed);
    obs.on_stream_stats(0, underruns);
    Ok(format!(
        "Tier C · {:?} · {rate} Hz · {} ch · {sent} frames · {underruns} underruns",
        t.codec, t.format.channels
    ))
}
