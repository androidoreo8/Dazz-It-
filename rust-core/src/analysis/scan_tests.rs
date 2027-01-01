//! Exercise the same block boundaries and little-endian records as Android.
use super::{ks_correlate_camelot, read_sample, KS_MAJOR_RAW, KS_MINOR_RAW};
use crate::api::{MixPcmScan, SpectrumScan};
use std::f32::consts::TAU;

fn bytes(samples: impl IntoIterator<Item = f32>) -> Vec<u8> {
    samples.into_iter().flat_map(f32::to_le_bytes).collect()
}

fn tone(i: usize, hz: f32, rate: i32) -> f32 {
    (TAU * hz * i as f32 / rate as f32).sin()
}

#[test]
fn click_tracks_keep_phase_across_packets_and_include_seek_offset() {
    for (rate, channels, hops, bpm) in [
        (44_100_i32, 1, 75, 80.0),
        (48_000, 2, 60, 100.0),
        (96_000, 1, 50, 120.0),
        (192_000, 2, 40, 150.0),
    ] {
        let scan = MixPcmScan::new(30_123);
        let hop = rate / 100;
        for start in (0..rate * 5).step_by(4087) {
            let count = (rate * 5 - start).min(4087);
            let packet = bytes((start..start + count).flat_map(|i| {
                let click = (i / hop) % hops == 7 && i % hop < 16;
                std::iter::repeat_n(if click { 0.8 } else { 0.0 }, channels as usize)
            }));
            assert!(scan.push(packet, count, rate, channels));
        }
        assert!(
            scan.finish(false).is_none(),
            "partial decode must not be cached"
        );
        let result = scan.finish(true).unwrap();
        assert_eq!(result.bpm, bpm);
        assert_eq!(result.first_beat_offset_ms, 30_193 % i64::from(hops * 10));
        assert!(result.bpm_confidence > 0.7);
    }
}

#[test]
fn full_window_stops_without_eof_and_ignores_unused_tail() {
    let scan = MixPcmScan::new(0);
    let mut packet = bytes((0..8000).map(|i| if i % 4000 == 0 { 1.0 } else { 0.0 }));
    packet.extend_from_slice(&f32::NAN.to_le_bytes());
    for i in 1..=18 {
        assert_eq!(scan.push(packet.clone(), 8000, 8000, 1), i < 18);
    }
    let result = scan.finish(false).unwrap();
    assert_eq!(result.bpm, 120.0);
    assert_eq!(result.rms_db, -36.0);
}

#[test]
fn flat_spectra_and_silence_do_not_invent_a_key_or_tempo() {
    let major = KS_MAJOR_RAW.map(f64::from);
    let minor = std::array::from_fn(|i| f64::from(KS_MINOR_RAW[(i + 3) % 12]));
    for (profile, key) in [(major, "8B"), (minor, "8A")] {
        let (label, confidence) = ks_correlate_camelot(&profile);
        assert_eq!(label.as_deref(), Some(key));
        assert!(confidence >= 0.15);
    }
    assert_eq!(ks_correlate_camelot(&[1.0; 12]), (None, 0.0));
    let scan = MixPcmScan::new(0);
    for _ in 0..15 {
        assert!(scan.push(vec![0; 9600 * 4], 9600, 48_000, 1));
    }
    assert!(scan.finish(true).is_none());
}

#[test]
fn major_and_minor_chords_survive_stereo_packet_boundaries() {
    for (freqs, key) in [
        ([261.6256, 329.6276, 391.9954], "8B"),
        ([220.0, 261.6256, 329.6276], "8A"),
    ] {
        let scan = MixPcmScan::new(0);
        for start in (0_usize..144_000).step_by(4093) {
            let end = (start + 4093).min(144_000);
            let packet = bytes((start..end).flat_map(|i| {
                // A regular pulse keeps the tempo meaningful too.
                let gain = if i % 24_000 < 4800 { 0.25 } else { 0.15 };
                let sample = freqs.iter().map(|&hz| tone(i, hz, 48_000)).sum::<f32>() * gain;
                [sample, sample]
            }));
            assert!(scan.push(packet, (end - start) as i32, 48_000, 2));
        }
        let result = scan.finish(true).unwrap();
        assert_eq!(result.camelot_key.as_deref(), Some(key));
        assert!(result.key_confidence > 0.1);
    }
}

#[test]
fn logarithmic_sweep_rises_in_column_major_card() {
    for rate in [44_100, 48_000, 96_000, 192_000] {
        let scan = SpectrumScan::new(8, 256, false);
        // A continuous exponential sine sweep with one octave every two windows.
        let slope = std::f32::consts::LN_2 / 2048.0;
        for col in 0..8 {
            let pcm = bytes((0..1024).map(|i| {
                let t = (col * 1024 + i) as f32;
                (TAU * 750.0 * (slope * t).exp_m1() / (rate as f32 * slope)).sin()
            }));
            assert!(scan.push(pcm, 1024, rate, 1));
        }
        let result = scan.finish_spectrum().unwrap();
        assert_eq!(result.matrix.len(), 8 * 256 * 4);
        let mut previous = 0;
        for column in result.matrix.as_chunks::<{ 256 * 4 }>().0 {
            let (peak, level) = column
                .as_chunks::<4>()
                .0
                .iter()
                .map(|b| read_sample(b))
                .enumerate()
                .max_by(|a, b| a.1.total_cmp(&b.1))
                .unwrap();
            assert!(peak > previous && level > -30.0);
            previous = peak;
        }
    }
}

#[test]
fn static_card_averages_channels_and_skips_missing_seeks() {
    let scan = SpectrumScan::new(32, 48, false);
    assert!(scan.push(vec![], 0, 48_000, 2));
    let pcm = bytes((0..1024).flat_map(|i| {
        let v = 0.45 * tone(i, 1200.0, 48_000) + 0.30 * tone(i, 6000.0, 48_000);
        [v, v]
    }));
    for _ in 1..32 {
        assert!(scan.push(pcm.clone(), 1024, 48_000, 2));
    }
    let result = scan.finish_spectrum().unwrap();
    assert_eq!(result.matrix.len(), 32 * 48 * 4);
    assert!(result.matrix[..48 * 4]
        .as_chunks::<4>()
        .0
        .iter()
        .all(|v| read_sample(v) == -72.0));
    assert!((result.cutoff_hz.unwrap() - 6000.0).abs() < 150.0);

    let cancelled = SpectrumScan::new(1, 64, false);
    let pcm = bytes((0..1024).flat_map(|i| {
        let v = tone(i, 1000.0, 48_000);
        [v, -v]
    }));
    assert!(cancelled.push(pcm, 1024, 48_000, 2));
    assert!(cancelled.finish_spectrum().unwrap().cutoff_hz.is_none());
}

#[test]
fn sampled_stereo_levels_and_three_spectra() {
    let scan = SpectrumScan::new(24, 32, true);
    for _ in 0..24 {
        let pcm = bytes(
            (0..4096).flat_map(|i| [0.5 * tone(i, 440.0, 44_100), 0.25 * tone(i, 4000.0, 44_100)]),
        );
        assert!(scan.push(pcm, 4096, 44_100, 2));
    }
    assert!(scan.step(18000));
    assert!(scan.step(18000));
    assert!(!scan.step(18000));
    let result = scan.finish_report(18000, Some(-2.0)).unwrap();
    for matrix in [
        &result.left_matrix,
        &result.right_matrix,
        &result.spectrum.matrix,
    ] {
        assert_eq!(matrix.len(), 24 * 32 * 4);
        assert!(matrix
            .as_chunks::<4>()
            .0
            .iter()
            .any(|b| read_sample(b) > -30.0));
    }
    assert_ne!(result.left_matrix, result.right_matrix);
    assert!((result.left.rms_db + 9.03).abs() < 0.1);
    assert!((result.right.rms_db + 15.05).abs() < 0.1);
    assert!((result.balance_db + 6.02).abs() < 0.1);
    assert!(result.stereo_correlation.abs() < 0.02);
    assert_eq!(result.clipping_events, 0);
    assert_eq!(
        result.after_tag_gain_dbtp,
        Some(result.true_peak_dbtp - 2.0)
    );
}

#[test]
fn mono_clips_gaps_and_silence_are_sampled_only() {
    let scan = SpectrumScan::new(5, 64, true);
    for value in [0.0, 1.0, 0.0, -1.0, 0.0] {
        assert!(scan.push(bytes([value; 1024]), 1024, 96_000, 1));
    }
    assert!(!scan.step(10000));
    let result = scan.finish_report(10000, None).unwrap();
    assert_eq!(result.clipping_events, 2048);
    assert_eq!(result.leading_sec, 2.0);
    assert_eq!(result.trailing_sec, 2.0);
    assert_eq!(result.gaps.len(), 1);
    assert_eq!(
        (result.gaps[0].start_ms, result.gaps[0].end_ms),
        (4000, 6000)
    );
    assert_eq!(result.peak_at_ms, 2000);
    assert_eq!(result.true_peak_dbtp, 0.0, "no interpolation across seeks");
    assert_eq!(result.left_matrix, result.right_matrix);
    assert_eq!(result.spectrum.matrix, result.left_matrix);

    let silence = SpectrumScan::new(1, 64, true);
    assert!(silence.push(vec![0; 4096 * 4], 4096, 192_000, 1));
    assert!(!silence.step(3000));
    let report = silence.finish_report(3000, None).unwrap();
    assert_eq!(report.rms_db, -120.0);
    assert_eq!(report.integrated_lufs, -70.0);
    assert_eq!(report.clipping_events, 0);
    assert_eq!(report.spectrum.cutoff_hz, None);
    assert!(report
        .spectrum
        .matrix
        .as_chunks::<4>()
        .0
        .iter()
        .all(|v| (read_sample(v) + 120.0).abs() < 0.001));
}

#[test]
fn reject_bad_blocks_and_interrupted_reports() {
    assert!(!SpectrumScan::new(i32::MAX, 1, true).push(vec![], 0, 48_000, 2));
    assert!(!MixPcmScan::new(0).push(vec![0; 4], 1, 48_000, 2));
    let scan = SpectrumScan::new(9, 32, true);
    for _ in 0..9 {
        assert!(scan.push(vec![0; 512], 128, 44_100, 1));
    }
    assert!(scan.step(1000));
    assert!(scan.finish_report(1000, None).is_none());
}
