use super::signal::{detect_vocal_spans, Analysis, MS};
use crate::api::{EstimatedWord, LineEstimate, TimingSourceLine};
use std::collections::HashMap;

/// Word-level timing estimate produced by audio-aware onset alignment.
#[derive(Debug, Clone, PartialEq)]
pub struct WordTimingEstimate {
    pub word: String,
    pub start_ms: u64,
    pub end_ms: u64,
    pub confidence: f32,
}

/// Plain lyric line aligned against verified vocal spans with word-level timings.
#[derive(Debug, Clone, PartialEq)]
pub struct AlignedLineWithWords {
    pub index: usize,
    pub text: String,
    pub start_ms: u64,
    pub end_ms: u64,
    pub confidence: f32,
    pub words: Vec<WordTimingEstimate>,
}

fn kana(c: char) -> bool {
    matches!(c,'ぁ'..='ヿ'|'ｦ'..='ﾟ')
}
fn han(c: char) -> bool {
    matches!(c,'㐀'..='鿿'|'\u{20000}'..='\u{3134f}')
}
fn small(c: char) -> bool {
    "ぁぃぅぇぉゃゅょァィゥェォャュョ".contains(c)
}

fn latin(token: &str) -> usize {
    let mut groups = 0;
    let mut prior = false;
    for c in token.chars() {
        let vowel = "aeiouyáàâãäåéèêëíìîïóòôöõúùûüæœ".contains(c.to_ascii_lowercase());
        groups += usize::from(vowel && !prior);
        prior = vowel;
    }
    let lower = token.to_ascii_lowercase();
    if groups > 1 && lower.ends_with('e') && !lower.ends_with("le") && !lower.ends_with("ee") {
        groups -= 1;
    }
    groups.max(1)
}

pub(super) fn units(text: &str, japanese: bool) -> usize {
    let mut n = 0;
    let mut word = String::new();
    for c in text.chars().chain([' ']) {
        if c.is_alphanumeric() && !kana(c) && !han(c) && !('가'..='힣').contains(&c) {
            word.push(c);
        } else {
            if !word.is_empty() {
                n += latin(&word);
                word.clear();
            }
            if han(c) {
                n += if japanese { 2 } else { 1 };
            } else if (kana(c) && !small(c)) || ('가'..='힣').contains(&c) {
                n += 1;
            }
        }
    }
    n.max(1)
}

// Mirror the display's whitespace / individual Han and kana runs. Keep
// contracted kana with their base and Korean syllables in their word.
pub(super) fn tokens(text: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut word = String::new();
    for c in text.chars().chain([' ']) {
        if c.is_whitespace() || han(c) || kana(c) {
            if word.chars().any(char::is_alphanumeric) {
                out.push(std::mem::take(&mut word));
            }
            word.clear();
            if small(c) && !out.is_empty() {
                out.last_mut().unwrap().push(c);
            } else if !c.is_whitespace() {
                out.push(c.to_string());
            }
        } else {
            word.push(c);
        }
    }
    out
}

#[derive(Default)]
struct Part {
    index: usize,
    weight: usize,
    stanza: bool,
    repeated: bool,
}

fn parts(lines: &[TimingSourceLine]) -> Vec<Part> {
    let mut out: Vec<Part> = Vec::new();
    let mut seen = HashMap::new();
    let mut key = String::new();
    let mut begin = 0;
    let japanese = lines.iter().any(|l| l.text.chars().any(kana));
    for (index, text) in lines.iter().map(|l| l.text.trim()).chain([""]).enumerate() {
        if text.is_empty() || (text.starts_with('[') && text.ends_with(']')) {
            if !key.is_empty() {
                if let Some(previous) = seen.insert(std::mem::take(&mut key), begin) {
                    out[previous].repeated = true;
                    out[begin].repeated = true;
                }
                begin = out.len();
            }
        } else {
            key.extend(text.to_lowercase().chars().filter(|c| c.is_alphanumeric()));
            key.push('\n');
            out.push(Part {
                index,
                weight: units(text, japanese),
                stanza: begin == out.len(),
                repeated: false,
            });
        }
    }
    out
}

struct Node {
    pos: usize,
    cost: f32,
    parent: usize,
}

// Banded shortest path in singing time. Removing gaps from this clock
// prevents the duration prior from assigning lines to intros and solos.
fn path(
    a: &Analysis,
    sung: &[usize],
    parts: &[Part],
    words: bool,
    alive: &dyn Fn() -> bool,
) -> Option<Vec<usize>> {
    let min = if words { 2 } else { 6 };
    if parts.is_empty() || sung.len() < parts.len() * min {
        return None;
    }
    let total: usize = parts.iter().map(|p| p.weight).sum();
    let unit = sung.len() as f32 / total as f32;
    let band = if words { 24 } else { 120 };
    let mut rows: Vec<Vec<Node>> = Vec::new();
    let mut target = 0.;
    for (i, p) in parts.iter().enumerate() {
        if !words && i.is_multiple_of(8) && !alive() {
            return None;
        }
        let center = target as usize;
        let lo = center.saturating_sub(band).max(min * i);
        let hi = (center + band).min(sung.len() - min * (parts.len() - i));
        let mut row = Vec::new();
        let salient = |j: usize| {
            let t = sung[j];
            let f = &a.frames[t];
            if words {
                return 1.45 * f.onset + 0.18 * f.voice;
            }
            let boundary = j == 0 || t - sung[j - 1] > 10;
            let beat = if a.beat_confidence > 0.42 {
                0.35 * f.beat + 0.65 * f.onset
            } else {
                0.
            };
            beat + 0.35 * f.voice
                + if boundary && p.stanza {
                    1.1
                } else if boundary {
                    0.65
                } else {
                    0.
                }
                + if p.repeated { 1.4 * f.repeat } else { 0. }
        };
        if lo > hi {
            return None;
        }
        let stride = if words { 1 } else { 5 };
        for base in (lo..=hi).step_by(stride) {
            let pos = if i == 0 && base == 0 {
                0
            } else {
                (base..(base + stride).min(hi + 1))
                    .max_by(|&x, &y| salient(x).total_cmp(&salient(y)))?
            };
            let mut node = Node {
                pos,
                cost: f32::INFINITY,
                parent: 0,
            };
            let delta = pos as f32 - target;
            let prior = if words { 20. } else { 64. };
            let local = (delta / prior).powi(2) - salient(pos);
            if let Some(prev) = rows.last() {
                let length = parts[i - 1].weight as f32 * unit;
                for (k, n) in prev.iter().enumerate() {
                    if pos < n.pos + min {
                        break;
                    }
                    let error =
                        ((pos - n.pos) as f32 - length) / length.max(if words { 6. } else { 20. });
                    let cost = n.cost + local + error.powi(2) * if words { 0.35 } else { 1.6 };
                    if cost < node.cost {
                        node.cost = cost;
                        node.parent = k;
                    }
                }
            } else {
                node.cost = local + (pos as f32 / 4.).powi(2);
            }
            if node.cost.is_finite() {
                row.push(node);
            }
        }
        if row.is_empty() {
            return None;
        }
        rows.push(row);
        target += p.weight as f32 * unit;
    }
    let length = parts.last()?.weight as f32 * unit;
    let finish = |n: &Node| {
        n.cost + (((sung.len() - n.pos) as f32 - length) / length.max(6.)).powi(2) * 0.55
    };
    let mut index = rows
        .last()?
        .iter()
        .enumerate()
        .min_by(|(_, x), (_, y)| finish(x).total_cmp(&finish(y)))?
        .0;
    let mut answer = Vec::new();
    for row in rows.iter().rev() {
        let node = &row[index];
        answer.push(node.pos);
        index = node.parent;
    }
    answer.reverse();
    Some(answer)
}

pub(super) fn plain(
    a: &Analysis,
    lines: &[TimingSourceLine],
    alive: &dyn Fn() -> bool,
) -> Option<Vec<LineEstimate>> {
    let parts = parts(lines);
    let speed = parts.iter().map(|p| p.weight).sum::<usize>() as f32 * 25. / a.sung.len() as f32;
    if !(0.55..=12.).contains(&speed) || !a.gaps.iter().any(|g| g.len() >= 12) {
        return None;
    }
    let mut positions = path(a, &a.sung, &parts, false, alive)?;
    positions.push(a.sung.len());
    let mut result = Vec::new();
    for (p, pair) in parts.iter().zip(positions.windows(2)) {
        let slice = &a.sung[pair[0]..pair[1]];
        let start = slice[0];
        // A missed boundary must not hold a highlight over an instrumental solo.
        let end = slice
            .windows(2)
            .find(|w| w[1] - w[0] >= 38)
            .map_or(*slice.last()? + 1, |w| w[0] + 1);
        let voice = slice.iter().map(|&i| a.frames[i].voice).sum::<f32>() / slice.len() as f32;
        let confidence = (0.72 * voice
            + 0.18 * a.frames[start].onset
            + 0.10 * slice.len() as f32 / (slice.last()? + 1 - start) as f32)
            .min(1.);
        result.push(LineEstimate {
            index: p.index as i32,
            start_ms: start as i64 * MS,
            end_ms: end as i64 * MS,
            confidence,
            words: Vec::new(),
            word_confidence: 0.,
        });
    }
    let mean = result.iter().map(|x| x.confidence).sum::<f32>() / result.len() as f32;
    (mean >= 0.59).then_some(result)
}

pub(super) fn words(a: &Analysis, line: &mut LineEstimate, text: &str) {
    let pieces = tokens(text);
    if !(2..=48).contains(&pieces.len()) || line.confidence < 0.55 {
        return;
    }
    let start = line.start_ms;
    let end = line.end_ms.min(start + 16000);
    let lo = a.sung.partition_point(|&i| i as i64 * MS < start);
    let hi = a.sung.partition_point(|&i| (i as i64 + 1) * MS <= end);
    if hi <= lo || a.sung[lo] as i64 * MS > start + 480 {
        return;
    }
    let mut sung = &a.sung[lo..hi];
    if let Some(i) = sung.windows(2).position(|w| w[1] - w[0] > 18) {
        sung = &sung[..=i];
    }
    let jp = text.chars().any(kana);
    let parts: Vec<_> = pieces
        .iter()
        .map(|s| Part {
            weight: units(s, jp),
            ..Default::default()
        })
        .collect();
    let Some(mut positions) = path(a, sung, &parts, true, &|| true) else {
        return;
    };
    let attacks = positions
        .iter()
        .filter(|&&j| a.frames[sung[j]].onset > 0.40)
        .count();
    let voice = sung.iter().map(|&i| a.frames[i].voice).sum::<f32>() / sung.len() as f32;
    let confidence = 0.55 * voice + 0.45 * attacks as f32 / pieces.len() as f32;
    line.word_confidence = if attacks < 2 { 0. } else { confidence };
    if line.word_confidence < 0.65 {
        return;
    }
    positions.push(sung.len());
    for (text, pair) in pieces.into_iter().zip(positions.windows(2)) {
        line.words.push(EstimatedWord {
            text,
            start_ms: sung[pair[0]] as i64 * MS,
            end_ms: (sung[pair[1] - 1] + 1) as i64 * MS,
        });
    }
}

fn clamp_monotonic_words(words: &mut [WordTimingEstimate], line_start_ms: u64, line_end_ms: u64) {
    let n = words.len();
    if n == 0 {
        return;
    }
    let can_strict = line_end_ms.saturating_sub(line_start_ms) >= n as u64;
    let mut cursor = line_start_ms;
    for (idx, w) in words.iter_mut().enumerate() {
        let min_tail = if can_strict { (n - idx) as u64 } else { 0 };
        let max_start = line_end_ms.saturating_sub(min_tail);
        w.start_ms = w.start_ms.max(cursor).min(max_start);
        let end_tail = if can_strict { (n - idx - 1) as u64 } else { 0 };
        let max_end = line_end_ms.saturating_sub(end_tail);
        let min_end = if can_strict {
            w.start_ms + 1
        } else {
            w.start_ms
        };
        w.end_ms = w.end_ms.max(min_end).min(max_end).max(w.start_ms);
        w.confidence = w.confidence.clamp(0.0, 1.0);
        cursor = w.end_ms;
    }
}

fn fallback_words(
    pieces: Vec<String>,
    weights: &[usize],
    line_start_ms: u64,
    line_end_ms: u64,
    confidence: f32,
) -> Vec<WordTimingEstimate> {
    let total_weight = weights.iter().sum::<usize>().max(1) as f64;
    let span = line_end_ms.saturating_sub(line_start_ms) as f64;
    let mut acc = 0usize;
    let mut out = Vec::with_capacity(pieces.len());
    for (word, &w) in pieces.into_iter().zip(weights) {
        let start_ms = line_start_ms + (span * acc as f64 / total_weight).round() as u64;
        acc += w;
        let end_ms = line_start_ms + (span * acc as f64 / total_weight).round() as u64;
        out.push(WordTimingEstimate {
            word,
            start_ms,
            end_ms: end_ms.max(start_ms),
            confidence,
        });
    }
    clamp_monotonic_words(&mut out, line_start_ms, line_end_ms);
    out
}

fn align_word_positions(a: &Analysis, sung: &[usize], weights: &[usize]) -> Option<Vec<usize>> {
    let count = weights.len();
    let min = if sung.len() >= count * 2 { 2 } else { 1 };
    if count == 0 || sung.len() < count * min {
        return None;
    }
    let total: usize = weights.iter().sum();
    let unit = sung.len() as f32 / total.max(1) as f32;
    let band = (sung.len() / 2).clamp(24, 120);
    let stride = if sung.len() > 400 { 2 } else { 1 };
    let mut rows: Vec<Vec<Node>> = Vec::with_capacity(count);
    let mut target = 0.0f32;
    for (i, &weight) in weights.iter().enumerate() {
        let center = target as usize;
        let lo = center.saturating_sub(band).max(min * i);
        let hi = (center + band).min(sung.len() - min * (count - i));
        if lo > hi {
            return None;
        }
        let salient = |j: usize| {
            let t = sung[j];
            let f = &a.frames[t];
            let after_breath = if j > 0 && t > sung[j - 1] + 1 {
                0.45
            } else {
                0.0
            };
            1.55 * f.onset + 0.22 * f.voice + after_breath
        };
        let mut row = Vec::new();
        for base in (lo..=hi).step_by(stride) {
            let pos = if i == 0 && base == 0 {
                0
            } else {
                (base..(base + stride).min(hi + 1))
                    .max_by(|&x, &y| salient(x).total_cmp(&salient(y)))?
            };
            let mut node = Node {
                pos,
                cost: f32::INFINITY,
                parent: 0,
            };
            let delta = pos as f32 - target;
            let local = (delta / 20.0).powi(2) - salient(pos);
            if let Some(prev) = rows.last() {
                let expected = weights[i - 1] as f32 * unit;
                for (k, n) in prev.iter().enumerate() {
                    if pos < n.pos + min {
                        break;
                    }
                    let error = ((pos - n.pos) as f32 - expected) / expected.max(4.0);
                    let cost = n.cost + local + error.powi(2) * 0.35;
                    if cost < node.cost {
                        node.cost = cost;
                        node.parent = k;
                    }
                }
            } else {
                node.cost = local + (pos as f32 / 4.0).powi(2);
            }
            if node.cost.is_finite() {
                row.push(node);
            }
        }
        if row.is_empty() {
            return None;
        }
        rows.push(row);
        target += weight as f32 * unit;
    }
    let last_len = *weights.last()? as f32 * unit;
    let finish = |n: &Node| {
        n.cost + (((sung.len() - n.pos) as f32 - last_len) / last_len.max(4.0)).powi(2) * 0.55
    };
    let mut index = rows
        .last()?
        .iter()
        .enumerate()
        .min_by(|(_, x), (_, y)| finish(x).total_cmp(&finish(y)))?
        .0;
    let mut positions = Vec::with_capacity(count);
    for row in rows.iter().rev() {
        let node = &row[index];
        positions.push(node.pos);
        index = node.parent;
    }
    positions.reverse();
    Some(positions)
}

/// Align individual words inside `[line_start_ms, line_end_ms]` using syllable/character
/// complexity weighting and bounded DP snapping to real local vocal-onset peaks.
///
/// Guarantees strictly monotonic, non-overlapping timings clamped inside line bounds
/// and holds cleanly across mid-line breaths/pauses where vocal energy drops out.
pub fn align_words_in_line(
    analysis: &Analysis,
    text: &str,
    line_start_ms: u64,
    line_end_ms: u64,
) -> Vec<WordTimingEstimate> {
    if line_end_ms <= line_start_ms || analysis.frames.is_empty() {
        return Vec::new();
    }
    let pieces = tokens(text);
    if pieces.is_empty() {
        return Vec::new();
    }
    let ms = MS as u64;
    let jp = text.chars().any(kana);
    let weights: Vec<usize> = pieces.iter().map(|s| units(s, jp)).collect();

    // Collect active sung frames overlapping [line_start_ms, line_end_ms].
    let lo = analysis
        .sung
        .partition_point(|&i| (i as u64 + 1) * ms <= line_start_ms);
    let hi = analysis
        .sung
        .partition_point(|&i| i as u64 * ms < line_end_ms);
    let sung = &analysis.sung[lo..hi];

    if sung.is_empty() {
        return fallback_words(pieces, &weights, line_start_ms, line_end_ms, 0.15);
    }

    if pieces.len() == 1 {
        let first = sung[0];
        let last = sung
            .windows(2)
            .find(|w| w[1] - w[0] >= 12)
            .map_or(*sung.last().unwrap(), |w| w[0]);
        let active: Vec<usize> = sung.iter().copied().take_while(|&i| i <= last).collect();
        let mean_voice = active
            .iter()
            .map(|&i| analysis.frames[i].voice)
            .sum::<f32>()
            / active.len() as f32;
        let attack = analysis.frames[first].onset;
        let fill = active.len() as f32 / (last + 1 - first).max(1) as f32;
        let confidence = (0.50 * mean_voice + 0.40 * attack + 0.10 * fill).clamp(0.0, 1.0);
        let mut out = vec![WordTimingEstimate {
            word: pieces.into_iter().next().unwrap(),
            start_ms: first as u64 * ms,
            end_ms: (last as u64 + 1) * ms,
            confidence,
        }];
        clamp_monotonic_words(&mut out, line_start_ms, line_end_ms);
        return out;
    }

    let Some(mut positions) = align_word_positions(analysis, sung, &weights) else {
        let mean_voice =
            sung.iter().map(|&i| analysis.frames[i].voice).sum::<f32>() / sung.len() as f32;
        return fallback_words(
            pieces,
            &weights,
            line_start_ms,
            line_end_ms,
            (0.30 * mean_voice).clamp(0.0, 1.0),
        );
    };

    positions.push(sung.len());
    let mut out = Vec::with_capacity(pieces.len());
    for (word, pair) in pieces.into_iter().zip(positions.windows(2)) {
        let slice = &sung[pair[0]..pair[1]];
        let first = slice[0];
        // Hold cleanly before a large intra-word silence/breath gap (>= 480 ms).
        let last = slice
            .windows(2)
            .find(|w| w[1] - w[0] >= 12)
            .map_or(*slice.last().unwrap(), |w| w[0]);
        let active_len = slice.iter().take_while(|&&i| i <= last).count().max(1);
        let mean_voice = slice
            .iter()
            .take(active_len)
            .map(|&i| analysis.frames[i].voice)
            .sum::<f32>()
            / active_len as f32;
        let attack = analysis.frames[first].onset;
        let fill = active_len as f32 / (last + 1 - first).max(1) as f32;
        let confidence = (0.50 * mean_voice + 0.40 * attack + 0.10 * fill).clamp(0.0, 1.0);
        out.push(WordTimingEstimate {
            word,
            start_ms: first as u64 * ms,
            end_ms: (last as u64 + 1) * ms,
            confidence,
        });
    }
    clamp_monotonic_words(&mut out, line_start_ms, line_end_ms);
    out
}

/// Align unsynced plain lyrics strictly across verified vocal spans detected by
/// `detect_vocal_spans`, skipping instrumental intros, solos, and outros, and
/// attaching per-line word-level onset alignments.
pub fn align_plain_lyrics_audio_aware(
    analysis: &Analysis,
    plain_lines: &[String],
) -> Option<Vec<AlignedLineWithWords>> {
    if plain_lines.is_empty() || analysis.sung.is_empty() {
        return None;
    }
    let vocal_spans = detect_vocal_spans(analysis);
    if vocal_spans.is_empty() {
        return None;
    }
    let source_lines: Vec<TimingSourceLine> = plain_lines
        .iter()
        .map(|text| TimingSourceLine {
            text: text.clone(),
            start_ms: None,
            end_ms: None,
            word_starts: Vec::new(),
        })
        .collect();
    let parts = parts(&source_lines);
    if parts.is_empty() {
        return None;
    }
    let total_units = parts.iter().map(|p| p.weight).sum::<usize>();
    let speed = total_units as f32 * 25.0 / analysis.sung.len() as f32;
    if !(0.25..=14.0).contains(&speed) {
        return None;
    }
    let min_frames = if analysis.sung.len() >= parts.len() * 6 {
        6
    } else if analysis.sung.len() >= parts.len() * 2 {
        2
    } else {
        return None;
    };
    let positions = align_plain_positions(analysis, &parts, min_frames)?;
    let ms = MS as u64;
    let mut result = Vec::with_capacity(parts.len());
    for (i, p) in parts.iter().enumerate() {
        let start_idx = positions[i];
        let end_idx = positions.get(i + 1).copied().unwrap_or(analysis.sung.len());
        let slice = &analysis.sung[start_idx..end_idx];
        let start_frame = slice[0];
        // Never smear a line across an instrumental interlude/solo gap (>= 480 ms).
        let end_frame = slice
            .windows(2)
            .find(|w| w[1] - w[0] >= 12)
            .map_or(*slice.last()? + 1, |w| w[0] + 1);
        let active_len = slice.iter().take_while(|&&f| f < end_frame).count().max(1);
        let voice = slice
            .iter()
            .take(active_len)
            .map(|&f| analysis.frames[f].voice)
            .sum::<f32>()
            / active_len as f32;
        let fill = active_len as f32 / (end_frame - start_frame).max(1) as f32;
        let confidence = (0.60 * voice + 0.25 * analysis.frames[start_frame].onset + 0.15 * fill)
            .clamp(0.0, 1.0);
        let start_ms = start_frame as u64 * ms;
        let end_ms = end_frame as u64 * ms;
        let text = plain_lines[p.index].clone();
        let words = align_words_in_line(analysis, &text, start_ms, end_ms);
        result.push(AlignedLineWithWords {
            index: p.index,
            text,
            start_ms,
            end_ms,
            confidence,
            words,
        });
    }
    Some(result)
}

fn align_plain_positions(a: &Analysis, parts: &[Part], min: usize) -> Option<Vec<usize>> {
    let sung = &a.sung;
    if parts.is_empty() || sung.len() < parts.len() * min {
        return None;
    }
    let total: usize = parts.iter().map(|p| p.weight).sum();
    let unit = sung.len() as f32 / total.max(1) as f32;
    let band = (sung.len() / 2).clamp(120, 240);
    let stride = if min >= 6 { 5 } else { 1 };
    let mut rows: Vec<Vec<Node>> = Vec::with_capacity(parts.len());
    let mut target = 0.0f32;
    for (i, p) in parts.iter().enumerate() {
        let center = target as usize;
        let lo = center.saturating_sub(band).max(min * i);
        let hi = (center + band).min(sung.len() - min * (parts.len() - i));
        if lo > hi {
            return None;
        }
        let salient = |j: usize| {
            let t = sung[j];
            let f = &a.frames[t];
            let boundary = j == 0 || t - sung[j - 1] > 10;
            let beat = if a.beat_confidence > 0.42 {
                0.35 * f.beat + 0.65 * f.onset
            } else {
                0.0
            };
            beat + 0.35 * f.voice
                + if boundary && p.stanza {
                    1.2
                } else if boundary {
                    0.85
                } else {
                    0.0
                }
                + if p.repeated { 1.4 * f.repeat } else { 0.0 }
        };
        let mut row = Vec::new();
        for base in (lo..=hi).step_by(stride) {
            let pos = if i == 0 && base == 0 {
                0
            } else {
                (base..(base + stride).min(hi + 1))
                    .max_by(|&x, &y| salient(x).total_cmp(&salient(y)))?
            };
            let mut node = Node {
                pos,
                cost: f32::INFINITY,
                parent: 0,
            };
            let delta = pos as f32 - target;
            let local = (delta / 64.0).powi(2) - salient(pos);
            if let Some(prev) = rows.last() {
                let length = parts[i - 1].weight as f32 * unit;
                for (k, n) in prev.iter().enumerate() {
                    if pos < n.pos + min {
                        break;
                    }
                    let error = ((pos - n.pos) as f32 - length) / length.max(12.0);
                    let cost = n.cost + local + error.powi(2) * 1.6;
                    if cost < node.cost {
                        node.cost = cost;
                        node.parent = k;
                    }
                }
            } else {
                node.cost = local + (pos as f32 / 4.0).powi(2);
            }
            if node.cost.is_finite() {
                row.push(node);
            }
        }
        if row.is_empty() {
            return None;
        }
        rows.push(row);
        target += p.weight as f32 * unit;
    }
    let length = parts.last()?.weight as f32 * unit;
    let finish = |n: &Node| {
        n.cost + (((sung.len() - n.pos) as f32 - length) / length.max(6.0)).powi(2) * 0.55
    };
    let mut index = rows
        .last()?
        .iter()
        .enumerate()
        .min_by(|(_, x), (_, y)| finish(x).total_cmp(&finish(y)))?
        .0;
    let mut answer = Vec::with_capacity(parts.len());
    for row in rows.iter().rev() {
        let node = &row[index];
        answer.push(node.pos);
        index = node.parent;
    }
    answer.reverse();
    Some(answer)
}
