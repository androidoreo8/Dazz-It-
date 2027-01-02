# On-device lyric alignment candidates

Research only, 2027-01-02. **Word-by-word alignment is not included in v3.0.0. Evaluate multilingual Whisper Tiny first. No model is approved.** It has the smallest credible four-language export here. Use Base as a quality comparison if Tiny misses too many words. Neither has demonstrated reliable timing on the target phones. No weights were downloaded or run.

## Size and rights

The [upstream release](https://github.com/openai/whisper#license) explicitly includes code and weights under [MIT](https://github.com/openai/whisper/blob/main/LICENSE). Keep the copyright and permission notice with a redistributed conversion. The [tokenizer](https://github.com/openai/whisper/blob/main/whisper/tokenizer.py) includes English, Japanese, Korean and Chinese. Choose multilingual checkpoints, excluding the English-only variants. The [model card](https://github.com/openai/whisper/blob/main/model-card.md) describes 680,000 hours of web audio and transcripts without itemized licences. Training data clearance remains unresolved. Do not redistribute that data.

| Candidate | Published size or estimate | Coverage and decision |
| --- | --- | --- |
| [Tiny INT8](https://huggingface.co/onnx-community/whisper-tiny/tree/main/onnx) | 10.1 + 30.5 = **40.6 MB** | All four, MIT. First trial. |
| [Base INT8](https://huggingface.co/onnx-community/whisper-base/tree/main/onnx) | 23.2 + 53.3 = **76.5 MB** | All four, MIT. More compute and memory. |
| [Small INT8](https://huggingface.co/onnx-community/whisper-small/tree/main/onnx) | 92.3 + 156 = **248.3 MB** | All four, MIT. Exceeds budget. |
| [wav2vec2 Base 960h](https://huggingface.co/facebook/wav2vec2-base-960h) | [378 MB FP32](https://huggingface.co/facebook/wav2vec2-base-960h/tree/main), roughly 95 MB at one byte per weight | Apache-2.0. English CTC control only. [LibriSpeech](https://www.openslr.org/12/) is CC BY 4.0 read speech. |
| [wav2vec2 Large XLSR-53](https://huggingface.co/facebook/wav2vec2-large-xlsr-53) | [1.27 GB FP32](https://huggingface.co/facebook/wav2vec2-large-xlsr-53/tree/main), roughly 318 MB at one byte per weight | Apache-2.0. Multilingual pretraining with no ready lyric vocabulary or trained CTC head. Too large. |
| [HyperSync 420M](https://huggingface.co/HyperAGI/HyperSync-420M) | 1.05 GB, roughly 420 MB even at one byte per parameter | All four, specifically for singing. Apache-2.0 code, CC BY-NC-SA 4.0 weights. Exclude. |
| [SOFA](https://github.com/qiuqiao/SOFA) | [SynthGT checkpoint 1.22 GB](https://huggingface.co/Silasimo/SOFA-SynthGT/tree/main), inference size unknown | MIT tool. [SynthGT](https://huggingface.co/Silasimo/SOFA-SynthGT) and [English GTSinger](https://huggingface.co/Silasimo/SOFA-GTSinger) checkpoints are CC BY-NC-SA 4.0. No verified four-language pack here. Exclude. |

[Meta MMS](https://huggingface.co/facebook/mms-1b-all) is excluded for CC BY-NC 4.0 even in a free app. A permissive wrapper or quantization cannot remove a weight restriction.

Whisper figures add the listed INT8 encoder and plain decoder once, excluding runtime, tokenizer, activations and any extra alignment outputs. They are size references only. A release needs a reproducible export from the licensed upstream weights, verified notices for every asset and an immutable HTTPS address, exact byte count and SHA-256 for each file.

## What the phone would do

Feed known text once alongside local vocal audio. [Upstream timing](https://github.com/openai/whisper/blob/main/whisper/timing.py) uses selected decoder cross-attention heads and dynamic time warping. A normal logits-only export cannot supply that evidence. Export the heads, map subword spans to the displayed units, calibrate frame scores including silence and reject weak matches. Raw attention is not a calibrated probability. Reuse encoded windows across nearby lines to avoid paying for padding repeatedly.

Budget minutes per three-minute song on a weak CPU, charging only. As a planning assumption allow roughly one to three times song duration for Tiny and longer for Base, excluding separation. [An ARM board report](https://github.com/ggml-org/whisper.cpp/issues/599) measured Tiny transcription at 0.83 and 2.39 times clip length on four threads. Different CPU, runtime and task make that a rough scale only. Expect Small and the large encoders to be impractical there. English CTC needs one encoder pass and is worth timing alongside Base. No Android speed, memory or thermal measurements are available here.

Sustained vowels, repeated choruses, backing voices and instruments can displace or duplicate peaks. Kanji readings and mixed scripts complicate token mapping. [Pitch and line-boundary research](https://arxiv.org/abs/2202.01646) and [Mandarin singing experiments](https://arxiv.org/abs/2311.12488) support testing explicit line limits and separated vocals. Before approval compare against today's timing on licensed songs in all four languages and mixed lines, with and without separation. Measure word onset error, rejected lines, peak memory, time and package bytes on S24, Y700, A04 and Surfans. Follow the [alignment plan](LYRIC-ALIGNMENT-PLAN.md).
