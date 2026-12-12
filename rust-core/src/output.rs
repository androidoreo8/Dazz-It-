//! Tier C. The document worker feeds a bounded ring. Only Oboe consumes it.
use crate::api::{
    AudioFormat, LocalCodec, LocalSession, PeqPreset, PlaybackObserver, PlaybackState, PlayerError,
};
use crate::local::{render, Frame, StopFade, Track};
use oboe::{
    AudioOutputCallback, AudioOutputStreamSafe, AudioStream, AudioStreamBuilder,
    DataCallbackResult, SampleRateConversionQuality, SharingMode, Stereo,
};
use std::{
    fs::File,
    os::fd::FromRawFd,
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
    cancelled: Arc<AtomicBool>,
    fade: StopFade,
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
            if self.fade.fill(&mut self.rx, frames) {
                self.stats.faded.store(true, Release);
            }
            return DataCallbackResult::Continue;
        }
        let n = render(&mut self.rx, frames);
        if n < frames.len() && !self.stats.eof.load(Acquire) {
            self.stats.underruns.fetch_add(1, Relaxed);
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
    fd: i32,
    session: &LocalSession,
    obs: &dyn PlaybackObserver,
    eq: Option<&PeqPreset>,
    ready: impl FnOnce(LocalCodec, AudioFormat),
) -> Result<String, PlayerError> {
    // SAFETY: Kotlin owns the original through this call. Only the duplicate
    // is owned by File. Invalid descriptors fail before construction.
    let copy = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 0) };
    if copy < 0 {
        return Err(PlayerError::Io {
            msg: std::io::Error::last_os_error().to_string(),
        });
    }
    let file = unsafe { File::from_raw_fd(copy) };
    let mut t = Track::<f32>::open(Box::new(file))?;
    let rate = t.format.sample_rate;
    let mut dsp = eq.map(|preset| crate::dsp::peq::PeqProcessor::new(preset, rate, 2));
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
            rx,
            cancelled: session.cancelled.clone(),
            fade: StopFade::new(rate),
            stats: stats.clone(),
        })
        .open_stream()
        .map_err(error)?;
    ready(t.codec, t.format);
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
    let duration = t.duration_ms;
    let mut check = || -> Result<bool, PlayerError> {
        if session.cancelled.load(Acquire) {
            return Ok(false);
        }
        if stats.failed.load(Acquire) {
            return Err(error("device disconnected"));
        }
        let n = stats.consumed.load(Acquire);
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
        let Some(mut samples) = t.next()? else {
            break;
        };
        if let Some(eq) = &mut dsp {
            eq.process_interleaved(&mut samples);
        }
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
