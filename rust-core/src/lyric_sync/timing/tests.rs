use super::*;
use crate::api::TimingSourceLine;

// Deterministic synthetic vowel combs and a decorrelated accompaniment.
// Time units in fixtures are 40 ms frames, never copied audio.
fn song(length: usize, bursts: &[(usize, usize, usize)], side: bool) -> Option<Analysis> {
    let mut scan = Scanner::new();
    let mut pcm = [0.; 640];
    for t in 0..length {
        let pitch = bursts
            .iter()
            .find(|&&(start, len, _)| (start..start + len).contains(&t))
            .map(|b| b.2)
            .unwrap_or(0);
        for (i, pair) in pcm.as_chunks_mut::<2>().0.iter_mut().enumerate() {
            let phase = std::f32::consts::TAU * i as f32 / 320.;
            let p = phase * pitch as f32;
            let voice = 0.5 * p.sin() + 0.22 * (2. * p).sin() + 0.16 * (3. * p).sin();
            let backing = if side { 0.07 * (phase * 13.).sin() } else { 0. };
            pair[0] = voice + backing;
            pair[1] = voice - backing;
        }
        assert!(scan.push(8000, 2, &pcm));
    }
    scan.finish()
}

fn line(text: &str, time: Option<i64>) -> TimingSourceLine {
    TimingSourceLine {
        text: text.into(),
        start_ms: time,
        end_ms: None,
        word_starts: vec![],
    }
}

fn source_lines(text: &[&str]) -> TimingSource {
    TimingSource {
        online: false,
        lines: text.iter().map(|s| line(s, None)).collect(),
    }
}

// Evaluation helper for an ordered plain + timed pair of the same edition.
// Require matching text so omitted stanzas can't silently skew the report.
fn median_line_error(
    a: &Analysis,
    plain: &TimingSource,
    synced: &[TimingSourceLine],
) -> Option<i64> {
    let result = estimate(a, plain)?;
    if result.lines.len() != synced.len() {
        return None;
    }
    let mut errors = Vec::new();
    for (entry, truth) in result.lines.iter().zip(synced) {
        if plain.lines[entry.index as usize].text.trim() != truth.text.trim() {
            return None;
        }
        errors.push((entry.start_ms - truth.start_ms?).abs());
    }
    errors.sort_unstable();
    let median = (errors[(errors.len() - 1) / 2] + errors[errors.len() / 2]) / 2;
    eprintln!("median line error: {median} ms ({} lines)", errors.len());
    Some(median)
}

#[test]
fn scripts_and_contractions() {
    assert_eq!(align::units("make music", false), 3);
    assert_eq!(align::units("きょう東京", true), 6);
    assert_eq!(align::units("你好 안녕 go", false), 5);
    assert_eq!(
        align::tokens("きゃ 君 안녕 你好"),
        ["きゃ", "君", "안녕", "你", "好"]
    );
}

#[test]
fn silence_and_instrumental_have_no_clock() {
    assert!(song(120, &[], false).is_none());
    assert!(song(120, &[], true).is_none());
    let mut scan = Scanner::new();
    let sine: Vec<_> = (0..32000)
        .map(|i| (std::f32::consts::TAU * i as f32 / 40.).sin())
        .collect();
    assert!(scan.push(8000, 1, &sine));
    assert!(scan.finish().is_none());
}

#[test]
fn repeat_and_instrumental_gaps() {
    let mut bursts = Vec::new();
    for start in [50, 250] {
        for (i, pitch) in [8, 10, 12, 9].into_iter().enumerate() {
            bursts.push((start + i * 25, 25, pitch));
        }
    }
    let a = song(425, &bursts, true).unwrap();
    assert_eq!(a.gaps, [0..50, 150..250, 350..425]);
    assert!(a.frames[50].repeat > 0.95 && a.frames[250].repeat > 0.95);
    let raw = source_lines(&[
        "[Chorus]",
        "one two three four",
        "",
        "[Chorus]",
        "one two three four",
    ]);
    let truth = [
        line("one two three four", Some(2000)),
        line("one two three four", Some(10000)),
    ];
    assert!(median_line_error(&a, &raw, &truth).unwrap() <= MS);
    let result = estimate(&a, &raw).unwrap();
    assert_eq!(result.lines[0].end_ms, 6000);
    assert_eq!(result.lines[1].end_ms, 14000);
}

#[test]
fn known_offset_ambiguous_grid_and_wrong_edit() {
    let starts = [33, 78, 147, 186, 274, 329, 390, 453, 550, 595, 655, 706];
    let bursts: Vec<_> = starts.iter().map(|&t| (t, 18, 8)).collect();
    let a = song(780, &bursts, true).unwrap();
    let mut s = TimingSource {
        online: true,
        lines: starts
            .iter()
            .map(|&t| line("voice", Some(t as i64 * MS - 400)))
            .collect(),
    };
    let fixed = estimate(&a, &s).unwrap();
    assert_eq!(fixed.offset_ms, 400);
    assert_eq!(fixed.lines[0].start_ms, 1320);
    s.lines[0].word_starts.push(920);
    let protected = estimate(&a, &s).unwrap();
    assert!(protected.suggest_only);
    assert_eq!(protected.lines[0].start_ms, 920);
    for l in &mut s.lines {
        l.start_ms = Some(l.start_ms.unwrap() + 12000);
    }
    assert!(estimate(&a, &s).unwrap().wrong_version);
    let rhythm: Vec<_> = (0..40).map(|i| (i * 12 + 6, 6, 8)).collect();
    let a = song(500, &rhythm, false).unwrap();
    assert!(a.beat_confidence > 0.75);
    let beats: Vec<_> = rhythm[5..35]
        .iter()
        .map(|&(t, _, _)| line("tap", Some(t as i64 * MS - 160)))
        .collect();
    assert_eq!(check::check(&a, &beats).shift, 0);
}

#[test]
fn dense_rap_stays_monotone() {
    let bursts: Vec<_> = (0..48).map(|i| (25 + 5 * i, 4, 9)).collect();
    let a = song(300, &bursts, false).unwrap();
    let raw = source_lines(&["da da da da"; 12]);
    let result = estimate(&a, &raw).unwrap();
    assert_eq!(result.lines.len(), 12);
    assert!(result
        .lines
        .windows(2)
        .all(|w| w[0].start_ms < w[1].start_ms && w[0].end_ms <= w[1].start_ms));
}

#[test]
fn word_attacks_held_note_and_trailing_rest() {
    let a = song(155, &[(25, 8, 8), (35, 8, 8), (45, 28, 8)], false).unwrap();
    for text in ["go go stay", "你好吗"] {
        let s = TimingSource {
            online: false,
            lines: vec![line(text, Some(1000))],
        };
        let result = estimate(&a, &s).unwrap();
        let words = &result.lines[0].words;
        assert_eq!(words.len(), 3);
        assert_eq!(words[0].start_ms, 1000);
        assert_eq!(words[1].start_ms, 1400);
        assert_eq!(words[2].start_ms, 1800);
        assert_eq!(words[2].end_ms, 2920);
    }
    let a = song(120, &[(25, 48, 8)], false).unwrap();
    let s = TimingSource {
        online: false,
        lines: vec![line("one attack", Some(1000))],
    };
    let result = estimate(&a, &s).unwrap();
    assert!(result.lines[0].words.is_empty());
    assert_eq!(result.lines[0].word_confidence, 0.);
}

#[test]
fn long_track_drift_requires_consistent_thirds() {
    // Three clusters 80s apart. The recording gains 160ms per cluster.
    let mut bursts = Vec::new();
    let mut lines = Vec::new();
    for block in 0..3 {
        for i in [25, 87, 170, 269] {
            let at = block * 2000 + i;
            bursts.push((at + 10 + 4 * block, 16, 9));
            lines.push(line("voice", Some(at as i64 * MS)));
        }
    }
    let a = song(4400, &bursts, false).unwrap();
    let fit = check::check(&a, &lines);
    assert!((fit.shift - 400).abs() <= 40);
    assert!((fit.ppm - 2000).abs() <= 100);
    for (entry, &(t, _, _)) in lines.iter_mut().zip(&bursts) {
        entry.start_ms = Some(t as i64 * MS);
    }
    let aligned = check::check(&a, &lines);
    assert_eq!((aligned.shift, aligned.ppm), (0, 0));
}

#[test]
fn unsupported_pacing_keeps_the_original_estimate() {
    let a = song(350, &[(25, 300, 9)], false).unwrap();
    assert!(estimate(&a, &source_lines(&["go"])).is_none());
}

#[test]
fn streamed_stereo_s16_keeps_packet_timing_and_rejects_partial_frames() {
    let mut scan = Scanner::new();
    assert!(!scan.push_stereo_bytes(&[1, 2, 3]));
    assert!(!scan.push_stereo_bytes(&[0; 8196]));
    let mut bytes = Vec::new();
    for t in 0..100 {
        for i in 0..320 {
            let p = std::f32::consts::TAU * i as f32 / 40.;
            let sample = if (25..55).contains(&t) {
                (16000. * p.sin() + 7000. * (2. * p).sin()) as i16
            } else {
                0
            };
            bytes.extend(sample.to_le_bytes());
            bytes.extend(sample.to_le_bytes());
        }
    }
    for chunk in bytes.chunks(4096) {
        assert!(scan.push_stereo_bytes(chunk));
    }
    let analysis = scan.finish().unwrap();
    assert_eq!(analysis.gaps, [0..25, 55..100]);
}

#[test]
fn scanner_rejects_non_finite_and_rebases_rate_changes() {
    let mut scan = Scanner::new();
    assert!(!scan.push(8000, 1, &[f32::NAN]));
    assert!(!scan.push(8000, 1, &[f32::INFINITY]));
    assert!(!scan.push(8000, 1, &[f32::MAX]));

    let mut mixed = Scanner::new();
    let voice_48k: Vec<_> = (0..48000)
        .map(|i| {
            let p = std::f32::consts::TAU * i as f32 / 240.;
            0.5 * p.sin() + 0.22 * (2. * p).sin()
        })
        .collect();
    assert!(mixed.push(48000, 1, &voice_48k));
    // Every pair of (3 @ 48 kHz, 3 @ 24 kHz) integrates to 1.5 output samples
    // when fractional phase is rebased (2.0 without rebasing).
    for _ in 0..16000 {
        assert!(mixed.push(48000, 1, &[0.; 3]));
        assert!(mixed.push(24000, 1, &[0.; 3]));
    }
    let analysis = mixed.finish().unwrap();
    assert_eq!(analysis.gaps.as_slice(), std::slice::from_ref(&(25..100)));
}

#[test]
fn trailing_line_past_audio_end_keeps_end_at_or_after_start() {
    let a = song(250, &[(25, 16, 8)], false).unwrap();
    let s = TimingSource {
        online: false,
        lines: vec![line("after end", Some(12_000))],
    };
    let result = estimate(&a, &s).unwrap();
    assert_eq!(result.lines[0].start_ms, 12_000);
    assert_eq!(result.lines[0].end_ms, 12_000);
}

#[test]
fn sources_valid_rejects_oversized_and_out_of_range_inputs() {
    assert!(!sources_valid(&[]));
    let too_long = TimingSource {
        online: false,
        lines: vec![line(&"a".repeat(2049), Some(0))],
    };
    assert!(!sources_valid(&[too_long]));
    let bad_ts = TimingSource {
        online: false,
        lines: vec![line("hi", Some(3_600_001))],
    };
    assert!(!sources_valid(&[bad_ts]));
}
