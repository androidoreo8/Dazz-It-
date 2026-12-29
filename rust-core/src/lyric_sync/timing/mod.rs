//! Model-free lyric timing. Never open a URL or borrow a playback descriptor.
mod align;
mod check;
mod signal;
#[cfg(test)]
mod tests;

use crate::api::{LineEstimate, SongTiming, TimingBudget, TimingSource};
pub use align::{
    align_plain_lyrics_audio_aware, align_words_in_line, AlignedLineWithWords, WordTimingEstimate,
};
pub(crate) use signal::Scanner;
use signal::MS;
pub use signal::{detect_vocal_spans, Analysis};
use symphonia::core::io::MediaSourceStream;

fn source(fd: i32) -> Option<MediaSourceStream> {
    #[cfg(unix)]
    {
        use std::os::fd::FromRawFd;
        if fd < 0 {
            return None;
        }
        // SAFETY: the caller transfers a fresh detached descriptor exactly once.
        let file = unsafe { std::fs::File::from_raw_fd(fd) };
        Some(MediaSourceStream::new(Box::new(file), Default::default()))
    }
    #[cfg(not(unix))]
    {
        let _ = fd;
        None
    }
}

pub fn analyze(fd: i32, sources: &[TimingSource], budget: &dyn TimingBudget) -> Option<SongTiming> {
    let input = source(fd)?;
    if !sources_valid(sources) || !budget.can_continue() {
        return None;
    }
    let mut scanner = Scanner::new();
    let mut packets = 0;
    let stopped = crate::mix_cues::visit_audio(input, 200000, |rate, channels, samples| {
        packets += 1;
        (packets % 4 == 1 && !budget.can_continue()) || !scanner.push(rate, channels, samples)
    })?;
    if stopped || !budget.can_continue() {
        return None;
    }
    finish(scanner, sources, budget)
}

fn sources_valid(sources: &[TimingSource]) -> bool {
    (1..=3).contains(&sources.len())
        && sources.iter().all(|s| {
            (1..=512).contains(&s.lines.len())
                && s.lines.iter().all(|l| {
                    l.text.len() <= 2048
                        && l.word_starts.len() <= 128
                        && l.start_ms
                            .into_iter()
                            .chain(l.end_ms)
                            .chain(l.word_starts.iter().copied())
                            .all(|t| (0..=3_600_000).contains(&t))
                })
        })
}

pub(crate) fn finish(
    scanner: Scanner,
    sources: &[TimingSource],
    budget: &dyn TimingBudget,
) -> Option<SongTiming> {
    if !budget.can_continue() || !sources_valid(sources) {
        return None;
    }
    let alive = || budget.can_continue();
    let a = scanner.finish_while(&alive)?;
    let mut first = None;
    for (i, s) in sources.iter().enumerate() {
        if !budget.can_continue() {
            return None;
        }
        let Some(mut result) = estimate_while(&a, s, i > 0, &alive) else {
            continue;
        };
        result.candidate = i as i32;
        if i == 0 {
            if !result.wrong_version
                || !s.online
                || s.lines.iter().any(|l| !l.word_starts.is_empty())
            {
                return Some(result);
            }
            first = Some(result);
        } else if s.online && !result.wrong_version {
            return Some(result);
        }
    }
    first
}

#[cfg(test)]
fn estimate(a: &Analysis, s: &TimingSource) -> Option<SongTiming> {
    estimate_while(a, s, false, &|| true)
}

fn estimate_while(
    a: &Analysis,
    s: &TimingSource,
    alternative: bool,
    alive: &dyn Fn() -> bool,
) -> Option<SongTiming> {
    let mut out = SongTiming::default();
    if s.lines.iter().all(|l| l.start_ms.is_none()) {
        if alternative {
            return None;
        }
        out.lines = align::plain(a, &s.lines, alive)?;
    } else {
        let fit = check::check_while(a, &s.lines, alive);
        if !alive() || (alternative && fit.score < 0.55) {
            return None;
        }
        out.wrong_version = fit.wrong;
        if fit.wrong {
            return Some(out);
        }
        out.suggest_only = !s.online || s.lines.iter().any(|l| !l.word_starts.is_empty());
        out.offset_ms = fit.shift;
        out.drift_ppm = fit.ppm;
        let adjust = |t: i64| {
            if out.suggest_only {
                t
            } else {
                (t + fit.shift as i64 + t * fit.ppm as i64 / 1_000_000).max(0)
            }
        };
        for (index, l) in s.lines.iter().enumerate() {
            let start_ms = adjust(l.start_ms?);
            let end_ms = l
                .end_ms
                .into_iter()
                .chain(s.lines.get(index + 1).and_then(|n| n.start_ms))
                .map(adjust)
                .min()
                .unwrap_or(a.frames.len() as i64 * MS)
                .max(start_ms);
            out.lines.push(LineEstimate {
                index: index as i32,
                start_ms,
                end_ms,
                confidence: 1.,
                words: vec![],
                word_confidence: 0.,
            });
        }
    }
    for (i, line) in out.lines.iter_mut().enumerate() {
        if i.is_multiple_of(4) && !alive() {
            return None;
        }
        let l = &s.lines[line.index as usize];
        if l.word_starts.is_empty() {
            align::words(a, line, &l.text);
        }
    }
    Some(out)
}
