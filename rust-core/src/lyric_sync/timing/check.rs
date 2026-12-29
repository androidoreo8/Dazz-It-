use super::signal::{Analysis, MS};
use crate::api::TimingSourceLine;

#[derive(Default)]
pub(super) struct Fit {
    pub shift: i32,
    pub ppm: i32,
    pub wrong: bool,
    pub score: f32,
}

#[cfg(test)]
pub(super) fn check(a: &Analysis, lines: &[TimingSourceLine]) -> Fit {
    check_while(a, lines, &|| true)
}

pub(super) fn check_while(
    a: &Analysis,
    lines: &[TimingSourceLine],
    alive: &dyn Fn() -> bool,
) -> Fit {
    let mut anchors: Vec<_> = lines
        .iter()
        .filter(|l| l.text.chars().any(char::is_alphanumeric))
        .filter_map(|l| l.start_ms)
        .collect();
    anchors.sort_unstable();
    anchors.dedup();
    if anchors.len() < 6 {
        return Fit::default();
    }
    let end = a.frames.len() as i64 * MS;
    if anchors.iter().filter(|&&t| t > end + 5000).count() >= 2 {
        return Fit {
            wrong: true,
            ..Default::default()
        };
    }
    let words: Vec<_> = lines
        .iter()
        .flat_map(|l| l.word_starts.iter().copied())
        .take(2048)
        .collect();

    // Broaden peaks by 120 ms to allow for vowel attack and LRC rounding.
    let mut onset = vec![0f32; a.frames.len()];
    for &i in &a.sung {
        for d in -3i32..=3 {
            if let Some(v) = onset.get_mut((i as i32 + d) as usize) {
                *v = v.max(a.frames[i].onset * (1. - d.abs() as f32 * 0.23));
            }
        }
    }
    let score = |times: &[i64], shift: i32, ppm: i32| {
        times
            .iter()
            .map(|&t| {
                let at = (t + shift as i64 + t * ppm as i64 / 1_000_000 + MS / 2).div_euclid(MS);
                onset.get(at as usize).copied().unwrap_or(0.)
            })
            .sum::<f32>()
            / times.len() as f32
    };
    let combined = |shift: i32, ppm: i32| {
        let s = score(&anchors, shift, ppm);
        if words.len() < 6 {
            s
        } else {
            0.72 * s + 0.28 * score(&words, shift, ppm)
        }
    };
    let offsets = || {
        (-5000..=5000)
            .step_by(MS as usize)
            .enumerate()
            .take_while(|(i, _)| !i.is_multiple_of(16) || alive())
            .map(|(_, d)| d)
    };
    let peaks = |times: &[i64]| {
        offsets()
            .map(|d| (d, score(times, d, 0)))
            .max_by(|x, y| x.1.total_cmp(&y.1))
            .unwrap_or_default()
    };
    let zero = combined(0, 0);
    let (mut best, mut quality) = offsets()
        .map(|d| (d, combined(d, 0)))
        .max_by(|x, y| x.1.total_cmp(&y.1))
        .unwrap_or_default();
    let mut drift = 0;
    let mut incompatible = false;
    let mut consistent = true;
    if anchors.len() >= 12 {
        let n = anchors.len() / 3;
        let first = &anchors[..n];
        let last = &anchors[anchors.len() - n..];
        let (early, es) = peaks(first);
        let (late, ls) = peaks(last);
        let span = last[n / 2] - first[n / 2];
        let slope = (late - early) as i64 * 1_000_000 / span.max(1);
        incompatible = es > 0.62
            && ls > 0.62
            && (late - early).abs() > 800
            && slope.abs() > 4000
            && quality < 0.48;
        if span >= 60000 && es > 0.65 && ls > 0.65 && (400..=3000).contains(&slope.abs()) {
            let intercept = early - (first[n / 2] * slope / 1_000_000) as i32;
            let ppm = slope as i32;
            let adjusted = combined(intercept, ppm);
            if intercept.abs() <= 5000
                && adjusted > quality + 0.10
                && adjusted > 0.68
                && anchors
                    .chunks(n)
                    .take(3)
                    .all(|part| score(part, intercept, ppm) > 0.55)
            {
                best = intercept;
                quality = adjusted;
                drift = ppm;
            }
        }
        consistent = [first, last].iter().all(|part| {
            score(part, best, drift) > 0.42 && score(part, best, drift) + 0.04 >= score(part, 0, 0)
        });
    }
    let rival = offsets()
        .filter(|d| (d - best).abs() > 240)
        .map(|d| combined(d, drift))
        .fold(0f32, f32::max);
    let confident = consistent
        && quality >= 0.60
        && quality > zero + 0.16
        && quality > rival + 0.08
        && (best.abs() >= 120 || drift != 0);
    let wrong = incompatible
        || (anchors.len() >= 10
            && quality < 0.21
            && a.gaps.iter().any(|g| g.len() > 50)
            && anchors
                .iter()
                .filter(|&&t| a.gaps.iter().any(|g| g.contains(&((t / MS) as usize))))
                .count()
                * 2
                > anchors.len());
    Fit {
        shift: if confident && !wrong { best } else { 0 },
        ppm: if confident && !wrong { drift } else { 0 },
        wrong,
        score: if confident { quality } else { zero },
    }
}
