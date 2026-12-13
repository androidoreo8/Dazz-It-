//! Live PEQ is confined to the decoder worker. The output callbacks never lock.
use super::peq::{changes_audio, recommended_preamp_db, PeqProcessor};
use crate::api::PeqPreset;
use std::sync::{Arc, Mutex};

use super::texture::{Settings, Texture};
type Pair = (PeqPreset, PeqPreset);
#[derive(Clone, Default)]
pub struct Controls(Arc<Mutex<(u64, Option<Pair>, Settings)>>);
impl Controls {
    pub fn set(&self, preset: Option<PeqPreset>) {
        self.replace(preset.filter(changes_audio).map(|p| (p.clone(), p)));
    }
    pub fn stereo(&self, left: PeqPreset, right: PeqPreset) {
        self.replace((changes_audio(&left) || changes_audio(&right)).then_some((left, right)));
    }
    fn replace(&self, preset: Option<Pair>) {
        let mut state = self.0.lock().unwrap();
        if state.1 != preset {
            state.0 = state.0.wrapping_add(1);
            state.1 = preset;
        }
    }
    pub fn texture(&self, vinyl: bool, tone: u8, grain: u8) {
        let mut state = self.0.lock().unwrap();
        let next = Settings { vinyl, tone, grain };
        if next != state.2 {
            state.2 = next;
            state.0 = state.0.wrapping_add(1);
        }
    }
    pub fn enabled(&self) -> bool {
        let state = self.0.lock().unwrap();
        state.1.is_some() || state.2.enabled()
    }
}

struct Processor {
    eq: Option<PeqProcessor>,
    texture: Option<Texture>,
}
impl Processor {
    fn process_interleaved(&mut self, data: &mut [f32]) {
        if let Some(eq) = &mut self.eq {
            eq.process_interleaved(data);
        }
        if let Some(t) = &mut self.texture {
            t.process(data);
        }
    }
}

/// Optional processor. No float conversion or random noise on clean bypass.
pub struct Chain {
    controls: Controls,
    generation: u64,
    rate: u32,
    current: Option<Processor>,
    previous: Option<Processor>,
    ramp: usize,
    remaining: usize,
    rng: u32,
}
impl Chain {
    pub fn new(controls: &Controls, rate: u32) -> Self {
        let mut chain = Self {
            controls: controls.clone(),
            generation: u64::MAX,
            rate,
            current: None,
            previous: None,
            ramp: (rate as usize / 100).max(1),
            remaining: 0,
            rng: 0xf147b35a,
        };
        chain.refresh();
        chain.previous = None;
        chain.remaining = 0;
        chain
    }
    fn refresh(&mut self) {
        if self.remaining != 0 {
            return;
        }
        let state = self.controls.0.lock().unwrap();
        if state.0 == self.generation {
            return;
        }
        self.generation = state.0;
        let preset = state.1.clone();
        let settings = state.2;
        drop(state);
        self.previous = self.current.take();
        let eq = preset.map(|(mut l, mut r)| {
            let guard = l
                .preamp_db
                .min(r.preamp_db)
                .min(recommended_preamp_db(&l, self.rate))
                .min(recommended_preamp_db(&r, self.rate));
            l.preamp_db = guard;
            r.preamp_db = guard;
            PeqProcessor::stereo(&l, &r, self.rate)
        });
        let texture = settings
            .enabled()
            .then(|| Texture::new(settings, self.rate));
        self.current = if eq.is_some() || texture.is_some() {
            Some(Processor { eq, texture })
        } else {
            None
        };
        self.remaining = self.ramp;
    }

    /// Returns number of modified samples. Preserve the rest on transition to bypass.
    fn process(&mut self, samples: &mut [f32]) -> usize {
        let mix = self.remaining.min(samples.len() / 2);
        let mut old = samples[..mix * 2].to_vec();
        if let Some(processor) = &mut self.previous {
            processor.process_interleaved(&mut old);
        }
        if let Some(processor) = &mut self.current {
            processor.process_interleaved(samples);
        }
        for (i, prior) in old.iter().enumerate() {
            let alpha = (self.ramp - self.remaining + i / 2 + 1) as f32 / self.ramp as f32;
            samples[i] = prior * (1. - alpha) + samples[i] * alpha;
        }
        self.remaining -= mix;
        if self.remaining == 0 {
            self.previous = None;
        }
        let changed = if self.current.is_some() {
            samples.len()
        } else {
            mix * 2
        };
        for x in &mut samples[..changed] {
            *x = if x.is_finite() { x.clamp(-1., 1.) } else { 0. };
        }
        changed
    }
    pub fn float(&mut self, data: &mut [f32]) {
        self.refresh();
        if self.current.is_some() || self.remaining != 0 {
            self.process(data);
        }
    }
    fn uniform(&mut self) -> f64 {
        self.rng ^= self.rng << 13;
        self.rng ^= self.rng >> 17;
        self.rng ^= self.rng << 5;
        f64::from(self.rng) / 4294967296.0
    }
    pub fn integer(&mut self, data: &mut [i32], bits: u8) {
        self.quantize(data, bits, false);
    }
    pub fn tuned_integer(&mut self, data: &mut [i32], bits: u8) {
        self.quantize(data, bits, true);
    }
    fn quantize(&mut self, data: &mut [i32], bits: u8, tuned: bool) {
        self.refresh();
        if !tuned && self.current.is_none() && self.remaining == 0 {
            return;
        }
        let mut floats: Vec<_> = data.iter().map(|&s| s as f32 / 2147483648.).collect();
        let processed = self.process(&mut floats);
        let n = if tuned { data.len() } else { processed };
        let scale = (1u64 << (bits - 1)) as f64;
        for (sample, value) in data[..n].iter_mut().zip(floats) {
            let noise = if (bits == 16 || bits == 24)
                && !(value == 0.
                    && *sample == 0
                    && self.current.as_ref().is_some_and(|p| p.texture.is_some()))
            {
                self.uniform() - self.uniform()
            } else {
                0.
            };
            let quantized = (f64::from(value) * scale + noise)
                .round()
                .clamp(-scale, scale - 1.);
            *sample = (quantized as i32) << (32 - bits);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn preset(db: f32) -> PeqPreset {
        PeqPreset {
            name: "test".into(),
            preamp_db: db,
            bands: vec![],
        }
    }
    #[test]
    fn bypass_preserves_every_low_bit() {
        let c = Controls::default();
        c.set(Some(preset(0.)));
        let original = [i32::MAX, i32::MIN, 123, -456];
        for bits in [16, 24, 32] {
            let mut a = original;
            Chain::new(&c, 44100).integer(&mut a, bits);
            assert_eq!(a, original);
        }
    }
    #[test]
    fn live_ramp_is_stereo_linked_and_reaches_bypass() {
        let c = Controls::default();
        let mut fx = Chain::new(&c, 48000);
        c.set(Some(preset(-6.)));
        let mut f = [0.5; 960];
        fx.float(&mut f);
        assert!(f[0] > 0.49 && f[959] < 0.26 && f[959] > 0.24);
        assert!(f.as_chunks::<2>().0.iter().all(|p| p[0] == p[1]));
        c.set(None);
        let mut a = [123456789; 1000];
        fx.integer(&mut a, 32);
        assert_eq!(&a[960..], &[123456789; 40]);
    }
    #[test]
    fn tpdf_stays_within_one_lsb_on_silence() {
        let c = Controls::default();
        c.set(Some(preset(-3.)));
        for bits in [16, 24] {
            let mut a = [0; 4096];
            Chain::new(&c, 96000).integer(&mut a, bits);
            let lsb = 1 << (32 - bits);
            assert!(a.contains(&lsb) && a.contains(&-lsb));
            assert!(a.iter().all(|&s| s.abs() <= lsb && s % lsb == 0));
        }
    }
    #[test]
    fn texture_is_independent_and_silent_at_rest() {
        for vinyl in [false, true] {
            let c = Controls::default();
            c.texture(vinyl, 100, 100);
            c.set(None);
            assert!(c.enabled());
            let mut fx = Chain::new(&c, 48000);
            let mut signal = [0.5, -0.5].repeat(4800);
            fx.float(&mut signal);
            assert!(signal.iter().all(|x| x.is_finite() && x.abs() <= 1.));
            assert!(signal.iter().any(|x| x.abs() != 0.5));
            let mut silence = [0i32; 2048];
            fx.integer(&mut silence, 16);
            assert!(silence.iter().all(|x| *x == 0));
            c.texture(false, 0, 0);
            assert!(!c.enabled());
            let mut raw = [987654321; 2048];
            fx.integer(&mut raw, 32);
            assert!(raw[960..].iter().all(|x| *x == 987654321));
        }
    }
    #[test]
    fn positive_preamp_is_guarded() {
        let c = Controls::default();
        c.set(Some(preset(20.)));
        let mut f = [0.5, -0.5];
        Chain::new(&c, 48000).float(&mut f);
        assert_eq!(f, [0.5, -0.5]);
    }
}
