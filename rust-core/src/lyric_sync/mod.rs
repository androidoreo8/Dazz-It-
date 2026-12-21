//! On-device multi-language, multi-tier Smart Lyric Sync orchestration.
//!
//! Architectural guarantee: NEVER taps, resamples, or alters the primary
//! UAC2 USB / DSD / lossless playback path verified by `fidelity.rs`.
//! All audio entering this module is **16 kHz mono `f32` PCM** obtained from
//! either an isolated background file-reading thread or a passive cloned ring
//! buffer after Opus decoding.

use std::collections::VecDeque;

/// Fixed inference input sample rate required by Whisper, Silero VAD, and ONNX models.
pub const AI_SAMPLE_RATE_HZ: u32 = 16_000;

/// Automatic Silero VAD sidecar model ID (no user toggle; managed automatically).
pub const SILERO_VAD_MODEL_ID: &str = "ggml-silero-v5.1.2.bin";

/// Shared Korean Best / Mandarin Best ONNX model ID (stored once via ref counting).
pub const SENSE_VOICE_MODEL_ID: &str = "sensevoice-small-int8";

/// Supported language packs in the Smart Lyric Sync matrix.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum LyricLanguagePack {
    Multilingual,
    English,
    Japanese,
    Korean,
    Mandarin,
}

/// Independent quality tiers per language pack.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum LyricModelTier {
    Fastest,
    Balanced,
    Best,
}

/// Underlying inference engine kind.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum LyricBackendKind {
    WhisperGgml,
    OnnxInt8,
    SileroVad,
}

/// Metadata describing one downloadable model file in the deduplicated registry.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LyricModelSpec {
    pub model_id: String,
    pub filename: String,
    pub approx_size_mb: u32,
    pub backend: LyricBackendKind,
    pub supports_dtw: bool,
    pub shared_across_packs: bool,
}

/// A vocal segment produced by mandatory Silero VAD pre-filtering.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct VocalSegment {
    pub start_ms: u64,
    pub end_ms: u64,
    pub peak_rms: f32,
}

/// A single timestamped lyric line emitted progressively during alignment/transcription.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SyncedLyricLine {
    pub timestamp_ms: u64,
    pub text: String,
    pub language_pack: LyricLanguagePack,
    pub model_id: String,
}

/// Result of routing a single plain lyric line (Mode A) to the best installed model.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RouteDecision {
    pub language_pack: LyricLanguagePack,
    pub model_id: String,
    pub reason: String,
}

/// Callback invoked progressively with partial `[mm:ss.xx]` lines as segments finish.
#[uniffi::export(callback_interface)]
pub trait LyricProgressCallback: Send + Sync {
    fn on_progress(&self, timestamp_ms: u64, lrc_line: String, progress_fraction: f32);
}

/// Return the canonical model ID for a `(language, tier)` checkbox.
pub fn model_id_for(pack: LyricLanguagePack, tier: LyricModelTier) -> &'static str {
    match (pack, tier) {
        (LyricLanguagePack::Multilingual, LyricModelTier::Fastest) => "ggml-tiny-q5_1",
        (LyricLanguagePack::Multilingual, LyricModelTier::Balanced) => "ggml-base-q5_1",
        (LyricLanguagePack::Multilingual, LyricModelTier::Best) => "ggml-small-q5_1",
        (LyricLanguagePack::English, LyricModelTier::Fastest) => "ggml-tiny.en-q5_1",
        (LyricLanguagePack::English, LyricModelTier::Balanced) => "ggml-base.en-q5_1",
        (LyricLanguagePack::English, LyricModelTier::Best) => "parakeet-tdt-0.6b-v2-int8",
        (LyricLanguagePack::Japanese, LyricModelTier::Fastest) => "whisper-tiny-ja-q5_1",
        (LyricLanguagePack::Japanese, LyricModelTier::Balanced) => "whisper-base-ja-q5_1",
        (LyricLanguagePack::Japanese, LyricModelTier::Best) => "kotoba-whisper-v2.0-q5_1",
        (LyricLanguagePack::Korean, LyricModelTier::Fastest) => "whisper-tiny-ko-q5_1",
        (LyricLanguagePack::Korean, LyricModelTier::Balanced) => "whisper-base-ko-q5_1",
        (LyricLanguagePack::Korean, LyricModelTier::Best) => SENSE_VOICE_MODEL_ID,
        (LyricLanguagePack::Mandarin, LyricModelTier::Fastest) => "whisper-tiny-zh-q5_1",
        (LyricLanguagePack::Mandarin, LyricModelTier::Balanced) => "paraformer-zh-int8",
        (LyricLanguagePack::Mandarin, LyricModelTier::Best) => SENSE_VOICE_MODEL_ID,
    }
}

/// Resolve the full deduplicated model catalog including the automatic Silero VAD sidecar.
pub fn model_catalog() -> Vec<LyricModelSpec> {
    vec![
        LyricModelSpec {
            model_id: SILERO_VAD_MODEL_ID.into(),
            filename: SILERO_VAD_MODEL_ID.into(),
            approx_size_mb: 2,
            backend: LyricBackendKind::SileroVad,
            supports_dtw: false,
            shared_across_packs: true,
        },
        spec(
            "ggml-tiny-q5_1",
            "ggml-tiny-q5_1.bin",
            31,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "ggml-base-q5_1",
            "ggml-base-q5_1.bin",
            57,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "ggml-small-q5_1",
            "ggml-small-q5_1.bin",
            182,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "ggml-tiny.en-q5_1",
            "ggml-tiny.en-q5_1.bin",
            31,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "ggml-base.en-q5_1",
            "ggml-base.en-q5_1.bin",
            57,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "parakeet-tdt-0.6b-v2-int8",
            "parakeet-tdt-0.6b-v2-int8.onnx",
            240,
            LyricBackendKind::OnnxInt8,
            false,
            false,
        ),
        spec(
            "ggml-small.en-q5_1",
            "ggml-small.en-q5_1.bin",
            182,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "whisper-tiny-ja-q5_1",
            "whisper-tiny-ja-q5_1.bin",
            31,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "whisper-base-ja-q5_1",
            "whisper-base-ja-q5_1.bin",
            57,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "kotoba-whisper-v2.0-q5_1",
            "kotoba-whisper-v2.0-q5_1.bin",
            280,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "whisper-tiny-ko-q5_1",
            "whisper-tiny-ko-q5_1.bin",
            31,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "whisper-base-ko-q5_1",
            "whisper-base-ko-q5_1.bin",
            57,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            SENSE_VOICE_MODEL_ID,
            "sensevoice-small-int8.onnx",
            230,
            LyricBackendKind::OnnxInt8,
            false,
            true,
        ),
        spec(
            "whisper-tiny-zh-q5_1",
            "whisper-tiny-zh-q5_1.bin",
            31,
            LyricBackendKind::WhisperGgml,
            true,
            false,
        ),
        spec(
            "paraformer-zh-int8",
            "paraformer-zh-int8.onnx",
            150,
            LyricBackendKind::OnnxInt8,
            false,
            false,
        ),
    ]
}

fn spec(
    id: &str,
    filename: &str,
    size_mb: u32,
    backend: LyricBackendKind,
    supports_dtw: bool,
    shared: bool,
) -> LyricModelSpec {
    LyricModelSpec {
        model_id: id.into(),
        filename: filename.into(),
        approx_size_mb: size_mb,
        backend,
        supports_dtw,
        shared_across_packs: shared,
    }
}

/// Compute deduplicated required model IDs given user-enabled model IDs.
/// Automatically injects `ggml-silero-v5.1.2.bin` when at least one lyric model
/// is selected, and omits it only when the selection is empty.
pub fn resolve_required_models(selected_model_ids: &[String]) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    for id in selected_model_ids {
        if id == SILERO_VAD_MODEL_ID || id.trim().is_empty() {
            continue;
        }
        if !out.contains(id) {
            out.push(id.clone());
        }
    }
    if !out.is_empty() {
        out.insert(0, SILERO_VAD_MODEL_ID.into());
    }
    out
}

/// Pick the best installed model ID for a specific language pack (Best > Balanced > Fastest).
fn best_installed_for_pack(pack: LyricLanguagePack, installed: &[String]) -> Option<String> {
    for tier in [
        LyricModelTier::Best,
        LyricModelTier::Balanced,
        LyricModelTier::Fastest,
    ] {
        let id = model_id_for(pack, tier);
        if installed.iter().any(|m| m == id) {
            return Some(id.to_string());
        }
    }
    None
}

/// Mode A Unicode script router for mixed-language tracks when plain lyrics exist.
/// Routes line-by-line to the highest-quality installed matching model, falling back
/// cleanly to `SenseVoice-Small-int8` or Multilingual when needed.
pub fn route_lyric_line(line: &str, installed_model_ids: &[String]) -> RouteDecision {
    let mut has_kana = false;
    let mut has_hangul = false;
    let mut has_han = false;
    let mut has_latin = false;

    for ch in line.chars() {
        let code = ch as u32;
        if (0x3040..=0x30FF).contains(&code) || (0x31F0..=0x31FF).contains(&code) {
            has_kana = true;
        } else if (0xAC00..=0xD7AF).contains(&code) || (0x1100..=0x11FF).contains(&code) {
            has_hangul = true;
        } else if (0x4E00..=0x9FFF).contains(&code) || (0x3400..=0x4DBF).contains(&code) {
            has_han = true;
        } else if ch.is_ascii_alphabetic() {
            has_latin = true;
        }
    }

    let script_groups =
        u8::from(has_kana || (has_han && has_kana)) + u8::from(has_hangul) + u8::from(has_latin);
    let mixed_cjk_latin = script_groups > 1 && (has_kana || has_hangul || has_han);

    let (preferred_pack, reason) = if mixed_cjk_latin {
        if installed_model_ids
            .iter()
            .any(|m| m == SENSE_VOICE_MODEL_ID)
        {
            return RouteDecision {
                language_pack: LyricLanguagePack::Multilingual,
                model_id: SENSE_VOICE_MODEL_ID.to_string(),
                reason: "Mixed scripts routed to SenseVoice-Small.".into(),
            };
        }
        (
            LyricLanguagePack::Multilingual,
            "Mixed scripts routed to Multilingual fallback.",
        )
    } else if has_kana {
        (LyricLanguagePack::Japanese, "Hiragana/Katakana detected.")
    } else if has_hangul {
        (LyricLanguagePack::Korean, "Hangul script detected.")
    } else if has_han {
        (LyricLanguagePack::Mandarin, "Hanzi without Kana detected.")
    } else if has_latin {
        (LyricLanguagePack::English, "Pure Latin script detected.")
    } else {
        (
            LyricLanguagePack::Multilingual,
            "Default multilingual route.",
        )
    };

    if let Some(id) = best_installed_for_pack(preferred_pack, installed_model_ids) {
        return RouteDecision {
            language_pack: preferred_pack,
            model_id: id,
            reason: reason.into(),
        };
    }

    if let Some(id) = best_installed_for_pack(LyricLanguagePack::Multilingual, installed_model_ids)
    {
        return RouteDecision {
            language_pack: LyricLanguagePack::Multilingual,
            model_id: id,
            reason: format!("{reason} Using Multilingual fallback."),
        };
    }

    let first_available = installed_model_ids
        .iter()
        .find(|m| m.as_str() != SILERO_VAD_MODEL_ID)
        .cloned()
        .unwrap_or_else(|| "ggml-tiny-q5_1".into());

    RouteDecision {
        language_pack: preferred_pack,
        model_id: first_available,
        reason: "Using first installed model.".into(),
    }
}

/// 2-slot LRU session pool tracker keeping RAM footprint strictly bounded when
/// songs switch rapidly between languages.
pub struct LruSessionPool {
    capacity: usize,
    order: VecDeque<String>,
}

impl LruSessionPool {
    pub fn new(capacity: usize) -> Self {
        Self {
            capacity: capacity.max(1),
            order: VecDeque::new(),
        }
    }

    /// Touch or insert a model session ID; returns an evicted model ID if over capacity.
    pub fn acquire(&mut self, model_id: &str) -> Option<String> {
        if let Some(pos) = self.order.iter().position(|id| id == model_id) {
            self.order.remove(pos);
            self.order.push_back(model_id.to_string());
            return None;
        }
        let evicted = if self.order.len() >= self.capacity {
            self.order.pop_front()
        } else {
            None
        };
        self.order.push_back(model_id.to_string());
        evicted
    }

    pub fn active_ids(&self) -> Vec<String> {
        self.order.iter().cloned().collect()
    }
}

/// Energy-based VAD segmenter fallback matching Silero VAD segment boundaries when
/// native `whisper-rs` / `ort` features are disabled at build time.
pub fn segment_vocals_16k(pcm_16k_mono: &[f32]) -> Vec<VocalSegment> {
    const FRAME_SAMPLES: usize = 512; // 32 ms at 16 kHz
    const THRESHOLD: f32 = 0.018;
    const MIN_SEG_MS: u64 = 250;
    const MERGE_GAP_MS: u64 = 400;

    if pcm_16k_mono.len() < FRAME_SAMPLES {
        return Vec::new();
    }

    let mut raw: Vec<VocalSegment> = Vec::new();
    let mut in_voice = false;
    let mut start_ms = 0u64;
    let mut peak = 0.0f32;
    let mut frame_idx = 0usize;

    while (frame_idx + 1) * FRAME_SAMPLES <= pcm_16k_mono.len() {
        let slice = &pcm_16k_mono[frame_idx * FRAME_SAMPLES..(frame_idx + 1) * FRAME_SAMPLES];
        let rms = crate::quality_upgrade::compute_rms(slice);
        let t_ms = (frame_idx * FRAME_SAMPLES * 1000 / AI_SAMPLE_RATE_HZ as usize) as u64;
        if rms >= THRESHOLD {
            if !in_voice {
                in_voice = true;
                start_ms = t_ms;
                peak = rms;
            } else if rms > peak {
                peak = rms;
            }
        } else if in_voice {
            in_voice = false;
            if t_ms.saturating_sub(start_ms) >= MIN_SEG_MS {
                raw.push(VocalSegment {
                    start_ms,
                    end_ms: t_ms,
                    peak_rms: peak,
                });
            }
        }
        frame_idx += 1;
    }

    if in_voice {
        let end_ms = (pcm_16k_mono.len() * 1000 / AI_SAMPLE_RATE_HZ as usize) as u64;
        if end_ms.saturating_sub(start_ms) >= MIN_SEG_MS {
            raw.push(VocalSegment {
                start_ms,
                end_ms,
                peak_rms: peak,
            });
        }
    }

    // Merge close vocal islands so natural breaths stay inside one lyric phrase.
    let mut merged: Vec<VocalSegment> = Vec::new();
    for seg in raw {
        if let Some(last) = merged.last_mut() {
            if seg.start_ms.saturating_sub(last.end_ms) <= MERGE_GAP_MS {
                last.end_ms = seg.end_ms;
                last.peak_rms = last.peak_rms.max(seg.peak_rms);
                continue;
            }
        }
        merged.push(seg);
    }
    merged
}

/// Format a millisecond timestamp as standard `[mm:ss.xx]` LRC syntax.
pub fn format_lrc_timestamp(ms: u64) -> String {
    let total_cs = ms / 10;
    let cs = total_cs.rem_euclid(100);
    let total_sec = total_cs / 100;
    let sec = total_sec.rem_euclid(60);
    let min = total_sec / 60;
    format!("[{min:02}:{sec:02}.{cs:02}]")
}

/// Report whether native `whisper-rs` and `ort` backends were compiled into this build.
pub fn native_backends_status() -> String {
    let whisper = cfg!(feature = "ai-whisper");
    let onnx = cfg!(feature = "ai-onnx");
    format!("whisper-rs={whisper}, ort={onnx}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn silero_vad_auto_managed_with_models() {
        assert!(resolve_required_models(&[]).is_empty());
        let selected = vec![
            SENSE_VOICE_MODEL_ID.to_string(),
            SENSE_VOICE_MODEL_ID.to_string(),
            "ggml-base.en-q5_1".to_string(),
        ];
        let required = resolve_required_models(&selected);
        assert_eq!(required[0], SILERO_VAD_MODEL_ID);
        assert_eq!(required.len(), 3);
    }

    #[test]
    fn routes_mixed_language_scripts() {
        let installed = vec![
            "ggml-base.en-q5_1".to_string(),
            "whisper-base-ja-q5_1".to_string(),
            "whisper-tiny-ko-q5_1".to_string(),
            SENSE_VOICE_MODEL_ID.to_string(),
        ];
        assert_eq!(
            route_lyric_line("君の名は", &installed).language_pack,
            LyricLanguagePack::Japanese
        );
        assert_eq!(
            route_lyric_line("안녕하세요", &installed).model_id,
            SENSE_VOICE_MODEL_ID
        );
        assert_eq!(
            route_lyric_line("Midnight dreams", &installed).model_id,
            "ggml-base.en-q5_1"
        );
        assert_eq!(
            route_lyric_line("君の名は Midnight", &installed).model_id,
            SENSE_VOICE_MODEL_ID
        );
    }

    #[test]
    fn lru_pool_caps_at_two_slots() {
        let mut pool = LruSessionPool::new(2);
        assert_eq!(pool.acquire("a"), None);
        assert_eq!(pool.acquire("b"), None);
        assert_eq!(pool.acquire("a"), None);
        assert_eq!(pool.acquire("c").as_deref(), Some("b"));
        assert_eq!(pool.active_ids(), vec!["a".to_string(), "c".to_string()]);
    }
}
