//! Fixed values evaluated from the Kotlin formulas, independent of the Rust
//! coefficient designers. Allow float rounding, libm and real vs complex FFT.
#![allow(clippy::excessive_precision)]

use super::*;
use crate::api::{FilterKind, PeqBand};

const RATES: [u32; 4] = [44_100, 48_000, 96_000, 192_000];

fn near(actual: f32, expected: f32) {
    assert!((actual - expected).abs() < 2e-6, "{actual} vs {expected}");
}

fn preset(kind: FilterKind) -> PeqPreset {
    PeqPreset {
        name: "Reference".into(),
        preamp_db: 0.0,
        bands: vec![PeqBand {
            enabled: true,
            kind,
            freq_hz: 3000.0,
            gain_db: 6.0,
            q: 1.0,
        }],
    }
}

#[test]
fn rbj_impulses_and_independent_trims() {
    // Biquad.kt: first two outputs for x = [0.5, 0], i.e. b0/2
    // and (b1 - a1*b0)/2 after normalizing by a0.
    use FilterKind::*;
    let expected = [
        [
            [0.5636755, 0.1010645],
            [0.5446231, 0.0982419],
            [0.9158914, -0.1652132],
            [0.0186299, 0.0653461],
            [0.3955292, -0.1947597],
            [0.4141591, -0.1294135],
            [0.0858409, 0.1294135],
        ],
        [
            [0.5593671, 0.0966094],
            [0.5405404, 0.0892503],
            [0.9228091, -0.1523680],
            [0.0159737, 0.0567224],
            [0.4037212, -0.1812749],
            [0.4196949, -0.1245525],
            [0.0803051, 0.1245525],
        ],
        [
            [0.5321450, 0.0589815],
            [0.5188220, 0.0405789],
            [0.9614388, -0.0751975],
            [0.0043768, 0.0165758],
            [0.4511854, -0.0959967],
            [0.4555621, -0.0794209],
            [0.0444379, 0.0794209],
        ],
        [
            [0.5166866, 0.0320988],
            [0.5089895, 0.0188378],
            [0.9800116, -0.0362705],
            [0.0011476, 0.0044726],
            [0.4754930, -0.0487944],
            [0.4766405, -0.0443218],
            [0.0233595, 0.0443218],
        ],
    ];
    let kinds = [
        Peaking, LowShelf, HighShelf, LowPass, HighPass, Notch, BandPass,
    ];
    for (rate, row) in RATES.into_iter().zip(expected) {
        for (kind, [first, second]) in kinds.into_iter().zip(row) {
            let mut chain = RustDspChain::new(rate);
            let mut left = preset(kind);
            left.preamp_db = -3.0;
            let mut right = left.clone();
            right.bands.clear();
            let config = DualChannelPeqConfig::from_dual(left, right, 3.0, -3.0);
            chain.set_peq(&config);
            let mut x = [0.5, 0.5, 0.0, 0.0];
            chain.process(&mut x[..2]);
            chain.set_peq(&config); // unrelated control update
            chain.process(&mut x[2..]);
            near(x[0], first);
            near(x[1], 0.2505936);
            near(x[2], second);
            near(x[3], 0.0);
        }
    }
}

#[test]
fn analog_crossfeed_compression_and_loudness() {
    // AudiophileDspProcessors.kt first sample at defaults, Crossfeed.kt
    // opposite ear, PcmEffects Night envelope at frame 1024, then
    // Iso226Loudness.kt first impulse after settling at 80 - 20 phon.
    let expected = [
        [0.7407345, 0.6465114, 0.0112311, 0.2030660, 0.2336761],
        [0.7354947, 0.6412713, 0.0103598, 0.2042750, 0.2335963],
        [0.7071919, 0.6141384, 0.0052985, 0.2296536, 0.2349272],
        [0.6923098, 0.5997140, 0.0026796, 0.2973403, 0.2353191],
    ];
    for (rate, [tube, dac, bleed, night, iso]) in RATES.into_iter().zip(expected) {
        let mut chain = RustDspChain::new(rate);
        chain.set_tube_amp(TubeAmpSettings::new(true, 0, 0.35, 0.4, 0.45, 0.7));
        let mut x = [0.8, 0.0];
        chain.process(&mut x);
        near(x[0], tube);
        chain.set_tube_amp(Default::default());
        chain.set_r2r_dac(R2rDacSettings::new(true, 1, 0.45, 0.55, 0.45, 0.75));
        x = [0.8, 0.0];
        chain.process(&mut x);
        near(x[0], dac);
        chain.set_r2r_dac(Default::default());
        chain.set_crossfeed(CrossfeedLevel::Light);
        chain.process(&mut x);
        chain.set_crossfeed(CrossfeedLevel::Medium);
        x = [0.5, 0.0];
        chain.process(&mut x);
        near(x[1], bleed);
        chain.set_crossfeed(CrossfeedLevel::Off);
        chain.set_dynamics(DynamicsSettings::new(2, false, 0.0));
        let mut loud = [0.8, -0.2].repeat(1024);
        chain.process(&mut loud);
        near(loud[2046], night);
        chain.set_dynamics(Default::default());
        chain.set_loudness(Iso226LoudnessSettings {
            enabled: true,
            attenuation_db: -20.0,
            ..Default::default()
        });
        chain.process(&mut [0.0; 6000]);
        x = [0.5, 0.0];
        chain.process(&mut x);
        near(x[0], iso);
    }
}

#[test]
fn gain_knees_glide_and_mono() {
    for rate in RATES {
        let mut chain = RustDspChain::with_channels(rate, 1);
        chain.set_crossfeed(CrossfeedLevel::Strong);
        chain.set_dynamics(DynamicsSettings::new(0, false, 1.0));
        assert!(!chain.is_active());
        let mut pre = preset(FilterKind::Peaking);
        pre.bands.clear();
        pre.preamp_db = 6.0206;
        chain.set_peq_preset(&pre);
        let mut samples = [0.5, -0.5];
        chain.process(&mut samples);
        near(samples[0], 0.99);
        near(samples[1], -0.99);
        chain.set_peq(&DualChannelPeqConfig::default());
        chain.set_replay_gain(true, 6.0206, false);
        let mut hot = [0.9, -0.9];
        chain.process(&mut hot);
        assert_eq!(hot, [1.0, -1.0]);
        // With a limiter after it the peak keeps its shape instead of being cut flat.
        chain.set_limiter(LookaheadLimiterSettings {
            enabled: true,
            ..Default::default()
        });
        let mut peak = vec![0.0_f32; 8192];
        peak[0] = 0.9;
        peak[1] = 0.45;
        chain.process(&mut peak);
        let at = peak.iter().position(|x| x.abs() > 0.1).unwrap();
        assert!((peak[at] / peak[at + 1] - 2.0).abs() < 0.01);
        chain.set_limiter(Default::default());
        chain.set_replay_gain(true, -6.0206, false);
        chain.set_replay_gain(true, 0.0, true);
        let mut glide = [1.0; 4];
        chain.process(&mut glide);
        for (x, y) in glide.into_iter().zip([0.500025, 0.50005, 0.500075, 0.5001]) {
            near(x, y);
        }
    }
}

#[test]
fn true_stereo_then_linked_limiter_drains_both_delays() {
    // LL/LR/RL/RR = .5/.25/0/.5, worst summed magnitude < 1.
    // A left impulse of 4 reaches the -1 dB ceiling with a 2:1 image.
    for (rate, delay) in RATES.into_iter().zip([1156, 1168, 2336, 4672]) {
        let mut chain = RustDspChain::new(rate);
        let taps = vec![vec![0.5], vec![0.25], vec![0.0], vec![0.5]];
        let wave = ImpulseWave::from_channels(rate, taps).unwrap();
        chain.set_convolver(Convolver::from_wave(&wave, rate));
        chain.set_limiter(LookaheadLimiterSettings {
            enabled: true,
            ceiling_db: -1.0,
            ..Default::default()
        });
        assert_eq!(chain.tail_frames(), delay);
        let mut x = [4.0, 0.0];
        chain.process(&mut x);
        assert_eq!(x, [0.0; 2]);
        let mut tail = vec![0.0; delay * 2];
        for block in tail.chunks_mut(134) {
            assert_eq!(chain.drain_tail(block), block.len());
        }
        near(tail[delay * 2 - 2], 0.8912509);
        near(tail[delay * 2 - 1], 0.4456255);
        assert_eq!(chain.drain_tail(&mut x), 0);
    }
}

#[test]
fn disabled_bits_active_bad_samples_seek_and_partitioning() {
    for rate in RATES {
        let mut chain = RustDspChain::new(rate);
        let mut bad = [f32::NAN, f32::from_bits(1), f32::INFINITY, -0.0];
        let bits = bad.map(f32::to_bits);
        chain.process(&mut bad);
        assert_eq!(bits, bad.map(f32::to_bits));
        chain.set_peq_preset(&preset(FilterKind::LowPass));
        chain.process(&mut bad);
        assert_eq!(bad, [0.0; 4]);
        chain.set_crossfeed(CrossfeedLevel::Strong);
        chain.set_dynamics(DynamicsSettings::new(1, true, -0.15));
        chain.set_limiter(LookaheadLimiterSettings {
            enabled: true,
            ..Default::default()
        });
        let wave = ImpulseWave::from_channels(rate, vec![vec![0.5, -0.1]]).unwrap();
        chain.set_convolver(Convolver::from_wave(&wave, rate));
        let input = [0.95, -0.4, 0.8, 0.1].repeat(4100);
        let mut whole = input.clone();
        chain.process(&mut whole);
        assert!(whole.iter().any(|x| x.abs() > 0.1));
        for frames in [1, 127, 1024, 4093] {
            chain.reset();
            let mut silence = vec![0.0; input.len()];
            chain.process(&mut silence);
            assert!(silence.iter().all(|&x| x == 0.0));
            chain.reset();
            let mut split = input.clone();
            for block in split.chunks_mut(frames * 2) {
                chain.process(block);
            }
            assert_eq!(split, whole);
        }
    }
}
