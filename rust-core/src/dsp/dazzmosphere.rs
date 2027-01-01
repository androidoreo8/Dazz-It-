//! Symmetric virtual speakers with first-order wall images. All times are
//! relative to the nearer ear, so the direct path adds no latency.
use rustfft::num_complex::Complex32;
use std::f32::consts::TAU;

const SPEED: f32 = 343.0;

#[derive(Clone, Copy, Default, PartialEq)]
pub struct Settings {
    pub(crate) enabled: bool,
    angle: f32,
    distance: f32,
    room: f32,
    radius: f32,
    shadow: f32,
}

impl Settings {
    /// Degrees per side, metres, reflections and shadow in [0,1], head width in cm.
    pub fn new(
        enabled: bool,
        angle: f32,
        distance: f32,
        room: f32,
        head: f32,
        shadow: f32,
    ) -> Self {
        if !enabled {
            return Self::default();
        }
        let finite = |x: f32, default| if x.is_finite() { x } else { default };
        Self {
            enabled,
            angle: finite(angle, 30.0).clamp(15.0, 45.0).to_radians(),
            distance: finite(distance, 1.5).clamp(0.6, 3.0),
            room: super::unit_control(room),
            radius: finite(head, 17.5).clamp(14.0, 22.0) * 0.005,
            shadow: super::unit_control(shadow),
        }
    }
}

#[derive(Clone, Copy, Default)]
struct Tap {
    lag: usize,
    fraction: f32,
    gain: f32,
}

impl Tap {
    fn new(frames: f32, gain: f32) -> Self {
        Self {
            lag: frames as usize,
            fraction: frames.fract(),
            gain,
        }
    }

    fn response(self, omega: f32, z: Complex32) -> Complex32 {
        let integer = Complex32::from_polar(self.gain, -omega * self.lag as f32);
        integer * (1.0 - self.fraction + z * self.fraction)
    }
}

fn pole(hz: f32, rate: f32) -> f32 {
    1.0 - (-TAU * hz / rate).exp()
}

#[inline]
fn low_pass(state: &mut f32, input: f32, amount: f32) -> f32 {
    let next = *state + amount * (input - *state);
    *state = if next.abs() < 1e-25 { 0.0 } else { next };
    *state
}

#[derive(Clone, Copy, Default)]
struct Model {
    far: Tap,
    wall: Tap,
    front: Tap,
    cutoff: f32,
    shadow: f32,
    gain: f32,
}

impl Model {
    fn new(s: Settings, rate: f32) -> Self {
        // Woodworth's spherical head, frontal hemisphere: r(theta + sin theta)/c.
        let (sin, cos) = s.angle.sin_cos();
        let itd = s.radius * (s.angle + sin) / SPEED;
        let x = s.distance * sin;
        let y = s.distance * cos;
        let image = |length: f32, reflectivity: f32| {
            Tap::new(
                (length - s.distance) * rate / SPEED,
                reflectivity * s.room * s.distance / length,
            )
        };
        // The acoustic scale ka = 1 sets the shadow knee. At wider angles
        // more of the head occludes the other ear. The near ear is the reference.
        let knee = SPEED / (TAU * s.radius * (0.55 + sin) * (0.68 + 0.64 * s.shadow));
        let mut model = Self {
            far: Tap::new(itd * rate, 0.55 - 0.22 * sin - 0.06 / s.distance),
            wall: image((4.8 - x).hypot(y), 0.105),
            front: image(x.hypot(7.2 - y), 0.085),
            cutoff: pole(knee, rate),
            ..Self::default()
        };
        model.gain = model.match_level(rate);
        model
    }

    // Integrate squared responses in log-frequency bins (pink spectrum).
    // Approximate loudness weighting with bass rolloff and a +4 dB high shelf.
    // A common gain keeps the far ear silent until the wave reaches it.
    fn match_level(self, rate: f32) -> f32 {
        let mut reference = 0.0;
        let mut energy = [0.0; 2];
        let ratio = (20_000.0_f32.min(rate * 0.46) / 20.0).powf(1.0 / 192.0);
        let mut hz = 20.0 * ratio.sqrt();
        for _ in 0..192 {
            let omega = TAU * hz / rate;
            let z = Complex32::from_polar(1.0, -omega);
            let lp = |a: f32| a / (1.0_f32 - z * (1.0 - a));
            let high = 1.0_f32 - lp(pole(45.0, rate));
            let shelf = 1.58_f32 - lp(pole(1_600.0, rate)) * 0.58;
            let weight = high.norm_sqr() * shelf.norm_sqr();
            let air = lp(pole(4_800.0, rate)) * (1.0_f32 - lp(pole(240.0, rate)));
            let wall = self.wall.response(omega, z) * air;
            let front = self.front.response(omega, z) * air;
            let far = self.far.response(omega, z) * lp(self.cutoff);
            reference += weight;
            energy[0] += weight * (1.0_f32 + front + wall).norm_sqr();
            energy[1] += weight * (1.0_f32 + front - wall - far).norm_sqr();
            hz *= ratio;
        }
        (2.0 * reference / (energy[0] + energy[1])).sqrt()
    }

    #[inline]
    fn render(&mut self, history: &History, mid: f32, side: f32) -> [f32; 2] {
        let delayed = history.read(self.far, 0);
        let far = low_pass(&mut self.shadow, delayed, self.cutoff);
        // Subtract the equal common-path contribution of the far speakers.
        // This leaves the opposite-ear delay, but no comb on a centred vocal.
        let centre = mid + history.read(self.front, 1) + history.read(self.wall, 1);
        let difference = side - far + history.read(self.front, 2) - history.read(self.wall, 2);
        [centre * self.gain, difference * self.gain]
    }
}

#[derive(Default)]
struct History {
    frames: Vec<[f32; 3]>,
    cursor: usize,
    bass: [f32; 2],
    air: [f32; 2],
    high_pass: f32,
    low_pass: f32,
}

impl History {
    fn new(rate: f32) -> Self {
        // The longest image path is under 7.2 m. Keep 26 ms including filter decay.
        Self {
            frames: vec![[0.0; 3]; (rate * 0.026).ceil() as usize],
            high_pass: pole(240.0, rate),
            low_pass: pole(4_800.0, rate),
            ..Self::default()
        }
    }

    #[inline]
    fn push(&mut self, mid: f32, side: f32) {
        self.cursor += 1;
        if self.cursor == self.frames.len() {
            self.cursor = 0;
        }
        let frame = &mut self.frames[self.cursor];
        frame[0] = side;
        for (i, sample) in [mid, side].into_iter().enumerate() {
            let high = sample - low_pass(&mut self.bass[i], sample, self.high_pass);
            frame[i + 1] = low_pass(&mut self.air[i], high, self.low_pass);
        }
    }

    #[inline]
    fn read(&self, tap: Tap, index: usize) -> f32 {
        let len = self.frames.len();
        let mut i = self.cursor + len - tap.lag;
        if i >= len {
            i -= len;
        }
        let j = if i == 0 { len - 1 } else { i - 1 };
        let a = self.frames[i][index];
        (a + tap.fraction * (self.frames[j][index] - a)) * tap.gain
    }
}

pub(super) struct Room {
    settings: Settings,
    rate: f32,
    history: History,
    current: Model,
    next: Model,
    queued: Option<Model>,
    blend: f32,
    step: f32,
}

impl Room {
    pub fn new(rate: u32) -> Self {
        Self {
            settings: Settings::default(),
            rate: rate as f32,
            history: History::default(),
            current: Model::default(),
            next: Model::default(),
            queued: None,
            blend: 1.0,
            step: 1.0 / (0.012 * rate as f32),
        }
    }

    pub fn active(&self) -> bool {
        self.settings.enabled
    }

    pub fn tail_frames(&self) -> usize {
        self.history.frames.len()
    }

    pub fn configure(&mut self, settings: Settings) {
        if self.settings == settings {
            return;
        }
        let was_active = self.active();
        self.settings = settings;
        if !settings.enabled {
            *self = Self::new(self.rate as u32);
            return;
        }
        let target = Model::new(settings, self.rate);
        if !was_active {
            self.history = History::new(self.rate);
            self.current = Model {
                gain: 1.0,
                ..Model::default()
            };
        }
        // Crossfade fixed taps rather than sweeping delay (which bends pitch).
        // While dragging, only keep the newest pending position.
        if self.blend < 1.0 {
            self.queued = Some(target);
        } else {
            self.start(target);
        }
    }

    fn start(&mut self, target: Model) {
        self.next = target;
        self.next.shadow = self.current.shadow;
        self.blend = 0.0;
    }

    pub fn reset(&mut self) {
        self.history.frames.fill([0.0; 3]);
        self.history.bass = [0.0; 2];
        self.history.air = [0.0; 2];
        if self.blend < 1.0 {
            self.current = self.queued.take().unwrap_or(self.next);
            self.blend = 1.0;
        }
        self.current.shadow = 0.0;
    }

    pub fn process(&mut self, samples: &mut [f32], channels: usize) {
        for frame in samples.chunks_exact_mut(channels) {
            // The chain already scrubs NaN and denormals. Bound corrupt but
            // finite frames too, before they can overflow a feedback state.
            let left = frame[0].clamp(-64.0, 64.0);
            let right = frame[channels - 1].clamp(-64.0, 64.0);
            let mid = left * 0.5 + right * 0.5;
            let side = left * 0.5 - right * 0.5;
            self.history.push(mid, side);
            let [mut m, mut s] = self.current.render(&self.history, mid, side);
            if self.blend < 1.0 {
                let [a, b] = self.next.render(&self.history, mid, side);
                self.blend = (self.blend + self.step).min(1.0);
                m += self.blend * (a - m);
                s += self.blend * (b - s);
                if self.blend >= 1.0 {
                    self.current = self.next;
                    if let Some(target) = self.queued.take() {
                        self.start(target);
                    }
                }
            }
            frame[0] = m + s;
            if channels == 2 {
                frame[1] = m - s;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::dsp::chain::RustDspChain;
    use crate::dsp::crossfeed::CrossfeedLevel;

    fn enabled() -> Settings {
        Settings::new(true, 30.0, 1.5, 0.4, 17.5, 0.5)
    }

    #[test]
    fn impulse_follows_woodworth_and_shadow_at_each_rate() {
        for rate in [44_100, 48_000, 96_000, 192_000, 384_000] {
            for degrees in [15.0_f32, 30.0, 45.0] {
                let mut room = Room::new(rate);
                room.configure(Settings::new(true, degrees, 1.5, 0.0, 17.5, 0.5));
                room.reset();
                let mut x = vec![0.0; rate as usize / 50];
                x[0] = 1.0;
                room.process(&mut x, 2);
                let angle = degrees.to_radians();
                let delay = rate as f32 * 0.0875 * (angle + angle.sin()) / 343.0;
                let corner = 343.0 / (TAU * 0.0875 * (0.55 + angle.sin()));
                let alpha = 1.0 - (-TAU * corner / rate as f32).exp();
                let coupling = 0.55 - 0.22 * angle.sin() - 0.06 / 1.5;
                let first = delay.floor() as usize;
                let expected = (x[0] - x[1]) * 0.5 * coupling * alpha;
                assert!(x[1..2 * first].iter().step_by(2).all(|&v| v == 0.0));
                let onset = expected * (1.0 - delay.fract());
                assert!((x[2 * first + 1] - onset).abs() < 1e-5);
                let second = onset * (1.0 - alpha) + expected * delay.fract();
                assert!((x[2 * first + 3] - second).abs() < 1e-5);
            }
        }
    }

    #[test]
    fn mirrored_speakers_centre_and_mono_agree_after_reset() {
        let mut room = Room::new(48_000);
        room.configure(enabled());
        let impulse = |room: &mut Room, l, r| {
            room.reset();
            let mut x = vec![0.0; 3000];
            x[0] = l;
            x[1] = r;
            room.process(&mut x, 2);
            x
        };
        let left = impulse(&mut room, 0.5, 0.0);
        let right = impulse(&mut room, 0.0, 0.5);
        let centre = impulse(&mut room, 0.5, 0.5);
        let mut mono = vec![0.0; 1500];
        mono[0] = 0.5;
        room.reset();
        room.process(&mut mono, 1);
        assert!(mono[200..].iter().any(|x| x.abs() > 1e-6));
        for (i, sample) in mono.into_iter().enumerate() {
            assert_eq!(left[i * 2], right[i * 2 + 1]);
            assert_eq!(right[i * 2], left[i * 2 + 1]);
            assert_eq!(centre[i * 2], sample);
            assert_eq!(centre[i * 2 + 1], sample);
        }
    }

    #[test]
    fn bypass_precedence_peak_guard_and_invalid_samples() {
        let mut chain = RustDspChain::new(48_000);
        let mut input = [-0.0, 1.0, f32::NAN, f32::INFINITY, 0.1, -0.2];
        let bits = input.map(f32::to_bits);
        chain.process(&mut input);
        assert_eq!(input.map(f32::to_bits), bits);
        let mut reference = RustDspChain::new(48_000);
        chain.set_crossfeed(CrossfeedLevel::Strong);
        for target in [&mut chain, &mut reference] {
            target.set_dazzmosphere(enabled());
        }
        let mut plain = input;
        chain.process(&mut input);
        reference.process(&mut plain);
        assert_eq!(input, plain);
        assert!(input.iter().all(|x| x.is_finite() && x.abs() <= 1.0));
        chain.set_dazzmosphere(Settings::default());
        assert!(chain.is_active());
        chain.set_crossfeed(CrossfeedLevel::Off);
        assert!(!chain.is_active());
    }

    // Independent pink channels from octave-spaced random sample-and-holds.
    fn pink(seed: &mut u32) -> Vec<f32> {
        let mut rows = [0.0; 12];
        (1_u32..=96_000)
            .map(|i| {
                *seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
                rows[i.trailing_zeros().min(11) as usize] = *seed as i32 as f32 * 1e-11;
                rows.iter().sum()
            })
            .collect()
    }

    fn loudness(samples: &[f32]) -> f64 {
        let mut total = 0.0;
        for ch in 0..2 {
            let mut bass = 0.0;
            let mut shelf = 0.0;
            for &sample in samples[ch..].iter().step_by(2) {
                let high = sample - low_pass(&mut bass, sample, pole(45.0, 48_000.0));
                let low = low_pass(&mut shelf, high, pole(1600.0, 48_000.0));
                let weighted = high * 1.58 - 0.58 * low;
                total += f64::from(weighted).powi(2);
            }
        }
        10.0 * total.log10()
    }

    #[test]
    fn pink_noise_stays_within_half_a_db() {
        let mut seed = 42;
        let mut samples: Vec<_> = pink(&mut seed)
            .into_iter()
            .zip(pink(&mut seed))
            .flat_map(|(l, r)| [l, r])
            .collect();
        let before = loudness(&samples);
        let mut chain = RustDspChain::new(48_000);
        chain.set_dazzmosphere(enabled());
        chain.process(&mut samples);
        assert!((loudness(&samples) - before).abs() < 0.5);
    }
}
