use super::*;
use crate::dsp::chain::RustDspChain;
use std::f32::consts::TAU;

fn frame(signal: impl Fn(f32) -> f32) -> Vec<u8> {
    (0..FRAME)
        .flat_map(|i| ((signal(i as f32 * TAU / 16000.0) * 8000.0) as i16).to_le_bytes())
        .collect()
}

#[test]
fn known_tones_peak_in_the_right_bands() {
    for (i, hz) in HZ.iter().enumerate() {
        let (levels, _) = measure(&frame(|t| (t * hz).sin()));
        assert_eq!(levels[i], levels.into_iter().fold(-100.0, f32::max));
    }
}

#[test]
fn silence_and_loud_passages_need_no_help() {
    let music = [-50.0; N];
    assert_eq!(targets(QUIET, music, 1.0, 0.0, 0.5, 0.5), [0.0; N]);
    for passage in [QUIET, [-12.0; N]] {
        assert_eq!(targets(music, passage, 1.0, 0.0, 0.5, 0.5), [0.0; N]);
    }
    assert_eq!(targets(music, music, 1.0, 0.0, 0.5, 0.0), [0.0; N]);
}

#[test]
fn voices_and_bangs_do_not_establish_a_noise_floor() {
    let mut ear = Listener::default();
    for i in 0..100 {
        let pitch = 125.0 + (i % 8) as f32 * 10.0;
        let vowel = frame(|t| {
            let x = pitch * t;
            x.sin() + 0.8 * (4.0 * x).sin() + 0.6 * (8.0 * x).sin()
        });
        let (levels, accepted) = measure(&vowel);
        ear.sort(levels, accepted);
    }
    let (bang, accepted) = measure(&frame(|t| if t == 0.0 { 1.0 } else { 0.0 }));
    assert!(!accepted);
    ear.sort(bang, accepted);
    assert_eq!(ear.steady, QUIET);
    let (fan, accepted) = measure(&frame(|t| (80.0 * t).sin()));
    for _ in 0..160 {
        ear.sort(fan, accepted);
    }
    assert!(ear.steady[0] > -25.0);
}

#[test]
fn isolation_reduces_help_and_caps_hold() {
    let target = |seal| targets([-36.0; N], [-56.0; N], 2.0, seal, 0.5, 1.0);
    let open = target(0.0);
    assert_eq!(&open[..3], &[3.0; 3]);
    assert_eq!(&open[3..], &[9.0; N - 3]);
    assert!(target(30.0)[8] < open[8]);
}

#[test]
fn matching_music_with_output_delay_stops_listening() {
    let mut music = [QUIET; WINDOW + LAGS];
    for (i, bands) in music.iter_mut().enumerate() {
        bands[i % N] = -20.0;
    }
    let mic = std::array::from_fn(|i| music[i + 9].map(|v| v - 18.0));
    assert!(follows_music(&mic, &music));
    assert!(!follows_music(&[mic[0]; WINDOW], &music));
}

#[test]
fn linked_total_limit_peak_guard_and_exact_off() {
    let link = Arc::new(Link::default());
    let mut chain = RustDspChain::new(48000);
    chain.set_dazzhhh(Some(link.clone()));
    assert!(chain.is_active());
    let dry: Vec<_> = (0..960)
        .flat_map(|i| [0.08 * (i as f32 * TAU / 60.0).sin(); 2])
        .collect();
    let energy = |pcm: &[f32]| pcm.iter().map(|x| x * x).sum::<f32>();
    let mut out = dry.clone();
    for _ in 0..100 {
        {
            let mut exchange = link.exchange.lock().unwrap();
            exchange.mic_time = Some(Instant::now());
            exchange.target = [9.0; N];
        }
        out.copy_from_slice(&dry);
        chain.process(&mut out);
        assert!(energy(&out) <= 2.0 * energy(&dry));
    }
    assert!(energy(&out) > energy(&dry));
    link.stop();
    out.copy_from_slice(&dry);
    chain.process(&mut out);
    assert!(
        energy(&out) > energy(&dry),
        "help must fade instead of clicking off"
    );
    for _ in 0..20 {
        out.copy_from_slice(&dry);
        chain.process(&mut out);
    }
    assert!((energy(&out) / energy(&dry) - 1.0).abs() < 0.001);
    out.fill(1.2);
    chain.process(&mut out);
    assert!(out.iter().all(|x| x.abs() <= 1.0));
    chain.set_dazzhhh(None);
    assert!(!chain.is_active());
    let mut input = [f32::from_bits(1), -0.0, f32::NAN, 1.2];
    let bits = input.map(f32::to_bits);
    chain.process(&mut input);
    assert_eq!(input.map(f32::to_bits), bits);
}
