//! Dynamic noise compensation. Only the microphone worker ever sees mic PCM.
//! Its 50 ms frames are independent. Between calls we retain only band levels.
//! The output thread exchanges levels without waiting for analysis or the UI.

use super::biquad::{Biquad, BiquadState};
use super::unit_control;
use crate::api::{DazzhhhReading, FilterKind};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

const N: usize = 12;
type Bands = [f32; N];
const HZ: Bands = [
    80.0, 125.0, 200.0, 315.0, 500.0, 800.0, 1250.0, 2000.0, 3150.0, 4000.0, 5000.0, 6300.0,
];
const QUIET: Bands = [-100.0; N];
const FRAME: usize = 800;
const WINDOW: usize = 24;
const LAGS: usize = 16;

#[cfg(test)]
mod tests;

fn filters(rate: u32) -> [Option<Biquad>; N] {
    HZ.map(|hz| Biquad::design(FilterKind::BandPass, rate.into(), hz.into(), 0.0, 2.8))
}

fn db(power: f32) -> f32 {
    10.0 * power.max(1e-10).log10()
}

fn power(level: f32) -> f32 {
    10f32.powf(level / 10.0)
}

/// Relative levels, not a calibrated sound level meter. Reject impulses and
/// sustained voiced harmonics in addition to the longer modulation test.
fn measure(pcm: &[u8]) -> (Bands, bool) {
    if pcm.len() != FRAME * 2 {
        return (QUIET, false);
    }
    let bank = filters(16_000);
    let mut memory = [BiquadState::default(); N];
    let mut levels = [0.0; N];
    let mut energy = 0.0;
    let mut peak = 0.0_f32;
    for bytes in pcm.as_chunks::<2>().0 {
        let x = f32::from(i16::from_le_bytes(*bytes)) / 32768.0;
        energy += x * x;
        peak = peak.max(x.abs());
        for (i, filter) in bank.iter().enumerate() {
            let y = memory[i].process(filter.as_ref().unwrap(), x);
            levels[i] += y * y;
        }
    }
    let levels = levels.map(|p| db(p / FRAME as f32));
    let transient = peak * peak * FRAME as f32 > 32.0 * energy;
    let strongest = levels.iter().copied().fold(-100.0, f32::max);
    let speech = levels[1..=3].iter().any(|v| *v > strongest - 10.0)
        && levels[4..=8].iter().any(|v| *v > strongest - 12.0)
        && levels[9..].iter().all(|v| *v < strongest - 16.0);
    (levels, !transient && !speech && strongest > -78.0)
}

struct Exchange {
    music: Bands,
    target: Bands,
    help: Bands,
    audio_time: Option<Instant>,
    mic_time: Option<Instant>,
}

impl Default for Exchange {
    fn default() -> Self {
        Self {
            music: QUIET,
            target: [0.0; N],
            help: [0.0; N],
            audio_time: None,
            mic_time: None,
        }
    }
}

#[derive(Default)]
pub struct Link {
    exchange: Mutex<Exchange>,
    stopped: AtomicBool,
}

impl Link {
    pub fn playing(&self) -> bool {
        !self.stopped.load(Ordering::Acquire)
            && self
                .exchange
                .lock()
                .unwrap()
                .audio_time
                .is_some_and(|t| t.elapsed() < Duration::from_millis(750))
    }

    pub fn stop(&self) {
        self.stopped.store(true, Ordering::Release);
        *self.exchange.lock().unwrap() = Exchange::default();
    }
}

/// Zwicker & Terhardt (1980) Bark scale and absolute threshold fit.
/// Spreading function after Schroeder, Atal & Hall (1979), in dB.
fn bark(khz: f32) -> f32 {
    13.0 * (0.76 * khz).atan() + 3.5 * (khz / 7.5).powi(2).atan()
}

fn threshold(khz: f32) -> f32 {
    3.64 * khz.powf(-0.8) - 6.5 * (-0.6 * (khz - 3.3).powi(2)).exp() + 0.001 * khz.powi(4)
}

fn spread(delta: f32) -> f32 {
    let x = delta + 0.474;
    15.81 + 7.5 * x - 17.5 * (1.0 + x * x).sqrt()
}

fn targets(
    noise: Bands,
    music: Bands,
    strength: f32,
    isolation: f32,
    shadow: f32,
    volume: f32,
) -> Bands {
    let mut gains = [0.0; N];
    let volume = unit_control(volume);
    if volume == 0.0 {
        return gains;
    }
    // Conservative nominal full-scale references, not measured SPL. Tips
    // isolate less in the bass. The shared head shadow affects the upper bands.
    let isolation = if isolation.is_finite() {
        isolation.clamp(0.0, 32.0)
    } else {
        18.0
    };
    let reference = 100.0 + 20.0 * volume.log10();
    let z = HZ.map(|hz| bark(hz / 1000.0));
    for (i, gain) in gains.iter_mut().enumerate() {
        if music[i] <= -85.0 || music[i] >= -18.0 {
            continue;
        }
        let mut mask = 0.0;
        for (j, level) in noise.iter().enumerate() {
            if *level <= -78.0 {
                continue;
            }
            let seal = isolation * (0.45 + 0.55 * (HZ[j] / 1500.0).min(1.0));
            let head = unit_control(shadow) * 3.0 * (HZ[j] / 4000.0).min(1.0);
            mask += power(100.0 + level - seal - head + spread(z[i] - z[j]));
        }
        let floor = threshold(HZ[i] / 1000.0);
        if db(mask) > floor {
            let deficit = db(mask) - (reference + music[i]).max(floor);
            let cap = if HZ[i] <= 200.0 { 3.0 } else { 9.0 };
            *gain = unit_control(strength) * (deficit * 0.6).clamp(0.0, cap);
        }
    }
    gains
}

/// Compare the changing spectral envelopes across plausible output delays.
/// A constant fan sharing one frequency with the song is insufficient.
fn follows_music(mic: &[Bands; WINDOW], music: &[Bands; WINDOW + LAGS]) -> bool {
    (0..=LAGS).any(|lag| {
        let mut dot = 0.0;
        let mut aa = 0.0;
        let mut bb = 0.0;
        let mut similar = 0;
        for (t, frame) in mic.iter().enumerate() {
            let song = music[t + lag];
            let a = frame.iter().copied().fold(-100.0, f32::max);
            let b = song.iter().copied().fold(-100.0, f32::max);
            if a <= -75.0 || b <= -75.0 {
                continue;
            }
            let mut error = 0.0;
            for (i, level) in frame.iter().enumerate() {
                error += ((level - a).max(-30.0) - (song[i] - b).max(-30.0)).abs();
                if t >= 3 {
                    let x = level.max(-75.0) - mic[t - 3][i].max(-75.0);
                    let y = song[i].max(-75.0) - music[t + lag - 3][i].max(-75.0);
                    dot += x * y;
                    aa += x * x;
                    bb += y * y;
                }
            }
            if error < 7.0 * N as f32 {
                similar += 1;
            }
        }
        similar >= 18 && aa > 250.0 && bb > 250.0 && dot > 0.72 * (aa * bb).sqrt()
    })
}

pub struct Listener {
    mic: [Bands; WINDOW],
    music: [Bands; WINDOW + LAGS],
    steady: Bands,
    accepted: usize,
    frames: usize,
}

impl Default for Listener {
    fn default() -> Self {
        Self {
            mic: [QUIET; WINDOW],
            music: [QUIET; WINDOW + LAGS],
            steady: QUIET,
            accepted: 0,
            frames: 0,
        }
    }
}

impl Listener {
    fn sort(&mut self, levels: Bands, accepted: bool) {
        self.mic.rotate_left(1);
        self.mic[WINDOW - 1] = levels;
        self.accepted = if accepted { self.accepted + 1 } else { 0 };
        // Require 1.2 s of sustained, low-modulation energy. Use the lower
        // quartile to keep syllables and passing noises out of the estimate.
        for (i, steady) in self.steady.iter_mut().enumerate() {
            let mut band = self.mic.map(|frame| frame[i]);
            band.sort_unstable_by(f32::total_cmp);
            let target = if self.accepted >= WINDOW && band[20] - band[3] < 9.0 {
                band[6]
            } else {
                -100.0
            };
            let speed = if target > *steady { 0.035 } else { 0.009 };
            *steady += speed * (target - *steady);
        }
    }

    pub fn listen(
        &mut self,
        link: &Link,
        pcm: &[u8],
        strength: f32,
        isolation_db: f32,
        shadow: f32,
        volume: f32,
    ) -> DazzhhhReading {
        let (levels, accepted) = measure(pcm);
        let music = link.exchange.lock().unwrap().music;
        self.music.rotate_left(1);
        self.music[WINDOW + LAGS - 1] = music;
        self.sort(levels, accepted);
        self.frames += 1;
        let leakage = self.frames >= WINDOW && follows_music(&self.mic, &self.music);
        if leakage {
            link.stop();
        }
        let target = targets(self.steady, music, strength, isolation_db, shadow, volume);
        let mut bus = link.exchange.lock().unwrap();
        if !link.stopped.load(Ordering::Acquire) {
            bus.target = target;
            bus.mic_time = Some(Instant::now());
        }
        DazzhhhReading {
            noise_db: levels.to_vec(),
            help_db: bus.help.to_vec(),
            leakage,
        }
    }
}

/// Independent filter memory per output. Linked gains preserve the stereo image.
pub struct Compensator {
    pub link: Arc<Link>,
    bank: [Option<Biquad>; N],
    memory: [[BiquadState; N]; 2],
    rate: f32,
    energy: Bands,
    gain: Bands,
    target: Bands,
    mix: f32,
}

impl Compensator {
    pub fn new(rate: u32, link: Arc<Link>) -> Self {
        Self {
            link,
            bank: filters(rate),
            memory: Default::default(),
            rate: rate as f32,
            energy: [0.0; N],
            gain: [0.0; N],
            target: [0.0; N],
            mix: 1.0,
        }
    }

    pub fn reset(&mut self) {
        self.memory = Default::default();
        self.energy.fill(0.0);
        self.gain.fill(0.0);
        self.target.fill(0.0);
        self.mix = 1.0;
    }

    pub fn process(&mut self, samples: &mut [f32], channels: usize) {
        let stopped = self.link.stopped.load(Ordering::Acquire);
        if samples.is_empty() || (stopped && self.gain.iter().all(|g| *g < 1e-3)) {
            return;
        }
        if stopped {
            self.target = [0.0; N];
        }
        if let (false, Ok(mut bus)) = (stopped, self.link.exchange.try_lock()) {
            bus.audio_time = Some(Instant::now());
            bus.music = self.energy.map(db);
            bus.help = self.gain.map(|g| 20.0 * (1.0 + g * self.mix).log10());
            let fresh = bus
                .mic_time
                .is_some_and(|t| t.elapsed() < Duration::from_millis(300));
            self.target = if fresh {
                bus.target.map(|g| 10f32.powf(g / 20.0) - 1.0)
            } else {
                [0.0; N]
            };
        }
        for chunk in samples.chunks_mut(512) {
            let seconds = chunk.len() as f32 / channels as f32 / self.rate;
            let mut wet = [0.0; 512];
            let mut input = 0.0_f32;
            let mut sum = [0.0; N];
            let mut added = 0.0;
            for (k, x) in chunk.iter().enumerate() {
                input += x * x;
                let memory = &mut self.memory[k % channels];
                for (i, filter) in self.bank.iter().enumerate() {
                    if let Some(filter) = filter {
                        let y = memory[i].process(filter, *x);
                        sum[i] += y * y;
                        wet[k] += self.gain[i] * y;
                    }
                }
                added += wet[k] * wet[k];
            }
            // Triangle inequality: limiting the *entire* added signal to
            // 0.41 x dry RMS guarantees < +3 dB, including overlapping bands.
            let limit = if added > 0.0 {
                0.41 * (input / added).sqrt()
            } else {
                1.0
            };
            self.mix = (self.mix + seconds * 0.8).min(limit).min(1.0);
            for (x, extra) in chunk.iter_mut().zip(wet) {
                *x += self.mix * extra;
            }
            let follow = 1.0 - (-seconds / 0.08).exp();
            for (i, power) in sum.iter().enumerate() {
                self.energy[i] += follow * (power / chunk.len() as f32 - self.energy[i]);
                let tau = if stopped {
                    0.04 // Quick enough to finish before the stage is removed, without a click.
                } else if self.target[i] > self.gain[i] {
                    0.5
                } else {
                    1.2
                };
                self.gain[i] += (1.0 - (-seconds / tau).exp()) * (self.target[i] - self.gain[i]);
            }
        }
    }
}
