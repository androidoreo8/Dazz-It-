# Stem Mixer plan (name provisional)

Planning only, 2027-01-01. Nothing here is built, downloaded or approved for building. It follows P2.5 stabilization and does not interrupt it.

**Goal:** the listener picks one of their own local songs, lets the device separate it, then sets how loud Vocals, Drums, Bass and Other play. Opt-in, on the device, original file untouched.

The idea comes from Mornye 5.6.7, which offers a four-part mixer. Mornye is LGPL-3.0. Its source was not read for this plan beyond its file list, licence notices and release notes, and no code, text, layout or weights may be taken from it.

## Short answer

Feasible on the Y700 class, unproven on the A04 and F20. The main risk is not the mixing. It is the licence of the model and the time and heat of preparing a song.

Recommended first test: **Spleeter 4-stem through the ONNX engine the app already downloads.** HTDemucs, the model Mornye uses, sounds better but its author says he cannot grant a licence for the weights.

## Models checked

| Model | Download | Licence of the weights | Fit |
|---|---|---|---|
| Spleeter 4-stem (Deezer, 2019) | about 79 MB in half precision, four files | Its paper says code **and** pre-trained models are MIT | Best first test. Older sound. Trained up to 11 kHz; a 16 kHz mode exists with more artefacts |
| HTDemucs (Demucs v4) | 84 MB | **Unclear.** The author's README: "The license of the weights is not clear… I sadly cannot help granting a license" | Better separation. Not to be shipped or linked as the default without written clarity |
| Stem Fission v1-Small (Meta, Dec 2026) | 1.8 GB, 4 GB of video memory | MIT, stated for the weights | Best licence and quality, far too large for a phone today. Watch for a smaller version |
| Open-Unmix UMX-L | not checked | CC BY-NC-SA 4.0 | Non-commercial and share-alike. Avoid |
| BS-RoFormer / SCNet community weights | varies | Code MIT; weights differ per upload, many trained on research-only data | Case by case only |

Notes:

- MIT on weights does not settle what the training songs allowed. Spleeter was trained on Deezer's internal data. Get licence advice before a stable release.
- A community ONNX conversion of Spleeter 4-stem exists and is labelled Apache-2.0. Prefer converting Deezer's own release ourselves, then comparing the result with the original, so the chain from the licensed file is clear.
- The app must keep the model notice and licence in its credits.

## What can be reused

| Existing part | Reuse | What must change |
|---|---|---|
| `OnnxRuntimePack` (6.6 MB engine, fixed size and SHA-256, resumable, private storage) | As is, and as the pattern for the model download | The vocal pack deletes the engine when its model is removed. Two users need shared ownership |
| `LocalOnnxRuntime.withSession` | Session handling | Fixed at two threads, single input and output as float arrays |
| `VocalStemPackStore` | Download states, progress, metered and Local-mode rules | It accepts any web address and only records a short hash. The mixer needs a fixed address, size and full SHA-256 |
| `VocalStemPreRenderer` | Almost nothing | It makes one instrumental track for the last 12 seconds, decodes in Kotlin, and holds the audio in memory. Without a fitting model it only lowers the middle of the stereo picture, which is not separation and must never be shown as stems |
| `rust-core` `decode.rs`, `analysis.rs` (`realfft`) | Decode, transforms, overlap, mixing | Rule 4 keeps decoding and audio decisions in Rust |
| `ort` in `rust-core` (optional, off) | Possible way to run the model from Rust | Check that it can load the same downloaded 1.20.0 engine. Do not ship two engines |
| `QuietWork`, `AppPowerPolicy`, `LowEndChipsetProfile` | Low-priority work, pausing, device limits | Whole-song work also needs heat checks and its own queue |
| `StorageCleanup` | Show and clear the cache | The present stem cache is 48 MB, less than one song needs |
| `fidelity.rs` | Already correct: changed samples mean `Processing` | No change. Pass the mixer as software processing |

## How it should work

1. **Separate once, mix live.** Preparation writes Vocals, Drums and Bass to the cache. Moving a slider only changes levels, so it responds at once and costs almost nothing.
2. **Other is the remainder:** original minus Vocals, Drums and Bass. This saves a quarter of the space, loses nothing above the model's range, and keeps the four parts adding up to the song.
3. **Output = original + (level − 1) × part**, for each part. Equal levels give back the original. When every level is 100% with no mute or solo, skip the mixer completely so the original samples go through untouched.
4. **Short segments with overlap.** Each finished segment is saved with a small index, so stopping, closing the app or running out of battery loses at most one segment.
5. **Play from where it is ready.** A song plays unprocessed until the part under the playhead is ready. Changing over uses a short fade. If playback catches up with preparation, it fades back to the original and says so.
6. **Timing is checked, not assumed.** Parts follow decoded sample positions, including encoder padding, CUE tracks and songs that are not 44.1 kHz. A song whose length does not match is refused.

### Order in the audio path

Decoder → Stem Mixer → MixxIt! → EQ and the rest → output. MixxIt! plans from the original song, so its timing does not change. When full parts exist, its vocal clearing uses them instead of its own 12-second render, never both.

- **Gapless:** the next song starts on time whether or not its parts are ready.
- **Bit-perfect:** never claimed while any level differs. Going back to the original on direct USB may need the output to reopen; measure the gap before promising a seamless A/B there.
- **Not offered:** DSD output, DAC It! receiving, casting, YouTube and other streams, and protected files. Local files the listener owns only. Downloads from connected servers need a separate decision.

### Storage

Three parts at 16-bit, 44.1 kHz stereo take about 32 MB per minute, or 127 MB for a four-minute song. Lossless compression would cut that by an amount we must measure. Suggested start: a 1 GB limit the listener can change, oldest removed first, the playing song protected, and a free-space check before starting. Cache files stay private, are left out of backup and sync, and are tied to the file's content and model version.

## Devices

| | Y700 | Samsung A04 | Surfans F20 |
|---|---|---|---|
| Chip | Snapdragon class, not read today (offline) | MT6765, 2.9 GB memory | MT6762, 4 GB memory |
| Half-precision maths in the processor | To check | No | No |
| Free space | To check | 5.2 GB | 16 GB |
| Today's vocal rendering | Allowed | Switched off as a weak device | Switched off as a weak device |
| Expectation | Candidate | Prepare-while-charging at best, or not offered | Same |

Half precision makes the download smaller everywhere. On the A04 and F20 it does not make the work faster.

The only speed figure found for Spleeter in ONNX is about 18 times faster than the song on an unnamed processor. No phone figure was found. **No speed is promised until it is measured here.**

### Measurements before any interface work

Use the same three songs on each device: preparation time against song length, peak memory, temperature status, battery used, and audio dropouts while another song plays.

Suggested limits:

- **Offer normally:** prepares in under half the song's length, no dropouts, and the device does not reach "moderate" heat in three songs in a row.
- **Offer only while charging and idle:** slower than that, but finishes and stays within memory.
- **Do not offer:** slower than three times the song's length, any memory kill, or any dropout.

Preparation pauses when the device gets hot, when battery saver is on, or when playback is at risk. Playback always wins.

## Interface

One sheet, opened from the player's existing menu. No new player design and no new button on the decks.

- **Not prepared:** "Separate this song on your device", with the download size the first time and the space needed. Nothing starts until the listener taps.
- **Preparing:** real progress by finished segments, time left only after it can be measured, and Cancel. The song keeps playing unprocessed.
- **Ready:** four sliders, each with Mute and Solo, then Reset and a hold-to-hear **Original** button. Levels reset for the next song unless the listener keeps them for the song.
- **Status:** "Mixing" while levels differ. The output label comes from `fidelity.rs` only.
- **Not possible:** one plain sentence, for example "This device is too slow to separate songs."

Uses `ui/hig/` parts, 44 dp targets, both shells, 480×640 screens, reduced motion and Deep Performance Mode. Original names, layout and artwork.

## Tradeoffs

| Choice | Gain | Cost |
|---|---|---|
| Spleeter first | Clearer licence, engine already there, parts add up to the song | Older sound: more bleed and a duller top end than HTDemucs |
| Prepare first, mix live | Instant sliders, no work during playback | Waiting and about 127 MB a song |
| Other as the remainder | Less space, nothing lost at equal levels | Any separation mistake ends up in Other |
| Three saved parts | Simple, sample-exact | More space than saving compressed audio |
| Hide on slow devices | No heat, no stutter | The A04 and F20 may not get it |

## Steps, each needing its own approval

1. **Licence and conversion check.** Confirm the model terms, convert, fix size and hash, compare with the original model.
2. **Measure.** A test-only tool, not in the public app, on the Y700, A04 and F20. Stop here if the limits fail.
3. **Rust core.** Segments, resumable cache, mixing, with tests for equal levels, seeking, gapless and cancel.
4. **Sheet and download.** Behind an off-by-default setting.
5. **MixxIt! and USB checks** on real hardware.

## Questions for the owner (not urgent)

1. Is Spleeter's older sound acceptable for a first version, or wait for a better model with a clear licence?
2. If the A04 and F20 are too slow, hide the feature there, or offer it only while charging?
3. Should levels be remembered per song, or reset each time?

## Sources

- Mornye licence, notices and release: https://github.com/mornyeapp/Mornye/tree/v5.6.7
- Spleeter paper (licence statement) and FAQ (11 and 16 kHz): https://github.com/deezer/spleeter/blob/master/paper.md, https://github.com/deezer/spleeter/wiki/5.-FAQ
- Spleeter 4-stem ONNX conversion (sizes, speed claim): https://huggingface.co/Best-Practice/spleeter-4stems-onnx
- Demucs README, licence section: https://github.com/adefossez/demucs#license
- HTDemucs weights (84,025,440 bytes): https://huggingface.co/adefossez/HTDemucs
- Stem Fission: https://huggingface.co/facebook/stem-fission
- Open-Unmix: https://github.com/sigsep/open-unmix-pytorch

**Verified:** licences, sizes and quotes above from those pages; the existing code from this repository; A04 and F20 chip, memory and free space from the devices. **Assumed:** sound quality comparisons, all device speed expectations and the suggested limits.
