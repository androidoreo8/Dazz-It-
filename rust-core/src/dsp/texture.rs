//! Optional character effects for PCM only. Run on the decoder thread.
#[derive(Clone, Copy, Default, PartialEq)]
pub(super) struct Settings {
    pub vinyl: bool,
    pub tone: u8,
    pub grain: u8,
}
impl Settings {
    pub fn enabled(self) -> bool {
        self.tone != 0 || self.grain != 0
    }
}
pub(super) struct Texture {
    vinyl: bool,
    tone: f32,
    grain: f32,
    low: [f32; 2],
    pole: f32,
    rumble: [f32; 2],
    dc: f32,
    prev: [f32; 2],
    click: f32,
    decay: f32,
    probability: f32,
    rng: u32,
}
impl Texture {
    pub fn new(settings: Settings, rate: u32) -> Self {
        let coefficient = |hz: f32| (-std::f32::consts::TAU * hz / rate as f32).exp();
        let tone = settings.tone.min(100) as f32 / 100.;
        let grain = settings.grain.min(100) as f32 / 100.;
        Self {
            vinyl: settings.vinyl,
            tone,
            grain,
            low: [0.; 2],
            pole: coefficient(11000. - tone * 6000.),
            rumble: [0.; 2],
            dc: coefficient(if settings.vinyl { 32. } else { 8. }),
            prev: [0.; 2],
            click: 0.,
            decay: coefficient(1200.),
            probability: grain * 5. / rate as f32,
            rng: 0x619ac347,
        }
    }
    fn random(&mut self) -> f32 {
        self.rng ^= self.rng << 13;
        self.rng ^= self.rng >> 17;
        self.rng ^= self.rng << 5;
        self.rng as f32 / 4294967296.
    }
    pub fn process(&mut self, samples: &mut [f32]) {
        for frame in samples.as_chunks_mut::<2>().0 {
            if self.vinyl && self.grain > 0. {
                self.click *= self.decay;
                if self.random() < self.probability {
                    self.click = (self.random() - 0.5) * 0.012;
                }
            }
            for (i, sample) in frame.iter_mut().enumerate() {
                let x = if sample.is_finite() {
                    sample.clamp(-1., 1.)
                } else {
                    0.
                };
                if x == 0. {
                    self.low[i] *= self.pole;
                    self.rumble[i] *= self.dc;
                    self.prev[i] = 0.;
                    *sample = 0.;
                    continue;
                }
                let wet = if self.vinyl {
                    // Gentle bass roll-off, soft treble and slight attenuation.
                    self.rumble[i] += (1. - self.dc) * (x - self.rumble[i]);
                    self.low[i] += (1. - self.pole) * (x - self.rumble[i] - self.low[i]);
                    0.96 * self.low[i]
                } else {
                    // Soft asymmetry adds even harmonics. Block bias with a DC servo.
                    let drive = 1. + self.tone * 2.;
                    let shape = |v: f32| {
                        let a = drive * v;
                        (v / (1. + a * a).sqrt()) * (1. + 0.14 * a / (1. + a.abs()))
                    };
                    let value = 0.5 * (shape((x + self.prev[i]) * 0.5) + shape(x));
                    self.prev[i] = x;
                    self.rumble[i] += (1. - self.dc) * (value - self.rumble[i]);
                    value - self.rumble[i]
                };
                let hiss = if self.grain > 0. {
                    (self.random() - self.random()) * if self.vinyl { 0.0015 } else { 0.00045 }
                } else {
                    0.
                };
                let gate = (x.abs() * 1500.).min(1.);
                *sample = (x + (wet - x) * self.tone + gate * self.grain * (hiss + self.click))
                    .clamp(-1., 1.);
            }
        }
    }
}
