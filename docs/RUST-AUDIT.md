# Rust audit: audio paths and what else could move

Audited `origin/candidate/nightly-8` at `0eb8c940`. Read only: nothing was built, run or tried on a device.
Paths are under `app/src/main/java/app/dazzit/player/` unless they start with `rust-core/`.

## DSP follow-up: candidate nightly-9 at `dd0bfab6`

Source and equation comparison before routing changes. The older inventory below describes nightly-8.
Reference: `core/dsp/PcmEffects.kt` and its processors. Native local AAudio already used
`rust-core/src/dsp/chain.rs`; the other PCM routes called `PcmEffects`. No listening measurements yet.

| Stage, in playback order | Reference and differences found |
|---|---|
| Parametric, graphic, tone, speaker, EasyEQ | Kotlin composes these into bands first. Both use RBJ peaking, low/high shelf, low/high pass, notch and constant-peak band-pass, α = sin(ω)/(2Q), double transposed form II, float between bands. Both skip disabled, nonfinite, Q ≤ 0 and out-of-Nyquist bands. Import allows 64 bands, ±40 dB and Q 0.05–100; Kotlin accepts 1–40,000 Hz and defaults Q to 1.41, Rust text import starts at 10 Hz and defaults to 0.707. Playback receives explicit values; keep Kotlin import. |
| Preamp and trims | Multiply before filtering by 10^((preamp + trim)/20). Kotlin rounds each ±6 dB trim to tenths. The native bridge flattened both ears into one cascade and lost trims. Send separate channels, including shared overlays once per ear. Rust lacked Kotlin's post-EQ 0.98 knee (over/(1+over) in 0.02 units); restored it. No ramp. Avoid resetting EQ on unrelated native changes. |
| Convolution | Same mono, L/R or LL/LR/RL/RR taps, 3 s limit, 32-zero Blackman sinc with pre-ring, worst output summed-magnitude headroom and 1024/2048/4096/8192 frames at ≤50/100/200/>200 kHz. Packed complex Kotlin vs separate real Rust FFTs: expect rounding differences. Prepare off the PCM loop. Kotlin drained max(block, lookahead), cutting off stacked delays and longer impulses. Keep Rust's block + taps − 1 + lookahead at EOF. |
| Tube / R-2R | All four tube and three ladder parameter sets and nonlinear curves match. Controls 0–1, wet > 0.005; independent 12 Hz DC filters, tube 115 Hz/Q .68 then silk Q .65 (≤.44 Fs); ladder settling .35 × (.04 + .14 × rolloff), NOS Q .58 (≤.45 Fs) then 145 Hz/Q .66. Both mix dry/wet then guard at .98. Rebuild on settings change. Rust-only texture between IR and tube stays off. |
| ReplayGain | Kotlin resolves tags (−24…+18 dB, optional .995 peak guard). Kotlin clamps active gain to ±1 and glides in float by .00005 per sample, snapping within .0015 × max(1,g). Rust left headroom and advanced per frame with a 100 ms time constant. Use Kotlin math, jump on start, preserve ongoing ramps on repeat updates. Stop clamping once unity is reached even mid-buffer; otherwise output depends on chunk size. All-off must stop processing immediately. |
| Crossfeed | Stereo L−R one-pole 1−exp(−2π700/Fs), .24/.31/.37 blend, 1/(1+blend) headroom, flush below 1e−15. Rust kept memory across level changes; clear it like Kotlin. |
| Concert tuning | Android varispeed is outside DSP. Non-unit residual shift uses Kotlin waveform matching, 4 ms ratio smoothing, Hermite reads and transient-aware splices. Rust `tuning.rs` is fixed 54:55 varispeed, so **the entire chain stays Kotlin for residual pitch shifts**. |
| Compressor / soft limiter | Same linked peak envelope, no reset between modes. Light: −14 dB, 2.5:1, 12/180 ms, +1.5 dB; Night: −22 dB, 4:1, 6/260 ms, +3 dB. Separate symmetric tanh knee at .92 with .08 headroom. |
| ISO 226 | Same 100 Hz/+10 and (Fs ≥ 22050) 10 kHz/+4 shelves, Q = 1/√2, impulse-bound headroom and 15 ms linear mix ramp. Reference 65–90 dB, attenuation −48 to below −.5, strength (0,1]. Disable immediately. Native bridge omitted reference; avoid restarting ramps on unrelated updates. |
| Lookahead / balance | Same linked two-block peak hold, moving average, −6…−.1 dB ceiling, rounded 1–6 ms delay and exponential 20–300 ms release. Bridge only passed ceiling. Balance last, linear attenuation ±1 outside .005 dead zone. |

Rust was stereo only. Mono now uses left EQ, single-channel dynamics, loudness and limiter;
crossfeed, balance and IR are stereo only. Keep the whole Kotlin chain for >2 channels,
rates outside 8–768 kHz and missing native library. Rebuild for format changes; clear filter, delay and
envelope history on seek. Active Rust processing zeros non-finite/subnormal inputs before recursive
filters (Kotlin can poison subsequent audio). Flat/disabled skips even that pass.
Sink volume, fades, mix effects, sample packing and dither are outside `PcmEffects`. Native volume
has a 15 ms frame ramp; Kotlin uses its output glide. Kotlin integer dither uses float math and Rust
uses double; both have TPDF and 1.62/−.68 noise shaping. Leave sink-specific processing in place.

### Routing after the comparison

`RustPcmEffects` sends changed controls and uses the existing JNA library to copy primitive floats
to/from a single Rust-owned block (8192 frames) per output. UniFFI owns the handle, length checks,
processing, reset and drain. No byte-array round trip or new PCM buffer per normal DSP call.
The pointer is borrowed only on the owning thread; reads finish before close. A separate worker
prepares the IR, and its history transfers once. Audio starts without correction while it loads.
AAudio processes in Rust directly. MediaCodec (including streams, MixxIt! and processed USB),
the Rust decoder/AudioTrack fallback, decimated DSD and peer receive use the adapter.
Raw USB, granted direct PCM and encoded DSD skip it. Existing `setEq`, non-EQ activity and
processed-output facts still feed `fidelity.rs`.

`dsp/chain/kotlin_reference.rs` pins impulses, gain, dynamics, analog models, loudness and
delays at 44.1/48/96/192 kHz (absolute tolerance 0.000002), plus exact bypass and split blocks.
Pending: run CI with regenerated bindings; compare an identical local file and stream, verify
mono/dual trims, live switches, seeks, IR endings and USB status. Profile JNA call overhead,
allocations and underruns on both ARM widths; the reuse guarantee covers the PCM storage.

## The short answer

1. **No, the audio is not all Rust.** Ordinary local songs on the phone's own output usually are.
2. **Streams, USB DACs, MixxIt!, 432 Hz, DSD files, receiving from another player and sound effects** go through Android decoders or Kotlin code.
3. **So no "Bit-Perfect" path is Rust from file to output today.** Android decodes the song and Kotlin hands it over. Rust still decides the label.
4. **Yes, much more could be Rust,** and a lot is already written: about a third of the Rust code is not used by the app.
5. **Keep screens, Android services, sign-in and small glue in Kotlin.** Moving those gains nothing.

Size: about 232,000 lines of Kotlin in the app, 54,000 lines of Rust (tests and comments included).

---

## Part 1: audio paths (verified in code)

"USB Direct" below means Exclusive USB (Tier B). "Android mixer API" means Tier A.

### When is a local song all Rust?

`hardware/LocalAudioEngine.kt:593` and `:1823-1826` send a song to Rust only if **all** of these are true: a local file, not DSD, no USB Direct, no Android bit-perfect mixer, no 432 Hz, MixxIt! off, not being sent to another player. Then Rust decodes (Symphonia/Opus), processes and writes the sound (AAudio). Otherwise the Android decoder (`MediaCodec`) takes over at `:594`.

### Main playback

| Source or route | Decodes | Processes | Writes output | Evidence | Status |
|---|---|---|---|---|---|
| Local FLAC, WAV, ALAC, AAC, MP3, OGG, Opus on normal output | Rust | Rust | Rust | `hardware/RustAudioEngineBridge.kt` `tryPlayNativeAaudio`; `hardware/LocalAudioEngine.kt:1827` | Main path |
| Same, if the Rust output will not open | Rust | Kotlin | Kotlin `AudioTrack` | `LocalAudioEngine.kt:1871-2015` | Fallback |
| Same, if the Rust path declines | Android `MediaCodec` | Kotlin | Kotlin `AudioTrack` | `LocalAudioEngine.kt:594`, `:996-1026`; `hardware/LocalDeckDecoder.kt:95-117` | Fallback |
| **USB Direct (bit-perfect)** | Android `MediaCodec` | Kotlin repacks every sample; Kotlin software volume if on | Rust USB driver | `LocalAudioEngine.kt:1589`; `hardware/UsbMixRoute.kt:110`; `hardware/UsbDirectPcmSink.kt:73-113` | Main path for USB |
| **Android mixer API (bit-perfect)** | Android `MediaCodec` | none | Kotlin `AudioTrack` | `LocalAudioEngine.kt:1651` | Main path where offered |
| YouTube, cached/progressive songs, music servers, add-on catalogs | Android `MediaCodec` | Kotlin | Kotlin `AudioTrack` or Rust USB | `ui/DazzitPlaybackStart.kt:274`; `LocalAudioEngine.kt:1823` | Main path |
| DSD file, native or DoP to USB | Kotlin reads the file and packs DoP | none | Rust for direct USB | `core/dsd/DsdContainerParser.kt`, `core/dsd/DopPacker.kt`; `hardware/DirectDsdOutput.kt:38`; `LocalAudioEngine.kt:2224` | Main path |
| DSD file, DoP through Android | Kotlin | none | Kotlin `AudioTrack` | `LocalAudioEngine.kt:2237-2272` | Main path |
| DSD file, converted to PCM | Rust filter | Kotlin | Kotlin `AudioTrack` | `LocalAudioEngine.kt:2037` onward | Main path |
| 432 Hz on | Android `MediaCodec` | Kotlin | Kotlin / Rust USB | `LocalAudioEngine.kt:1824` | Optional |

"Radio" in the app builds a queue of songs (`ui/DazzitDiscovery.kt:25`), so it uses the rows above. I found no separate internet-radio player.

### Mixing, effects and volume

| Job | Where it happens | Evidence |
|---|---|---|
| Gapless, local Rust path | Rust | `RustAudioEngineBridge.kt` `RustGaplessQueue` |
| Gapless, other paths | Kotlin, Android decoder | `LocalAudioEngine.kt:594` onward |
| MixxIt! / crossfade | Android decodes both songs. Rust blends. Kotlin runs the loop and output | `hardware/MixDeck.kt:74`; `hardware/MixLiveProcessor.kt`; `LocalAudioEngine.kt:994` onward |
| EQ and effects | **Two full copies.** Rust for the local path; Kotlin `core/dsp/` for every other path | `RustAudioEngineBridge.kt` `syncRustDspDiff`; `core/dsp/PcmEffects.kt` |
| ReplayGain / loudness | Kotlin reads the tags; applied by whichever copy is playing | `core/dsp/ReplayGainEngine.kt:99-102` |
| Dither | Kotlin on Android output | `LocalAudioEngine.kt:1010-1023` |
| Rate conversion in mixes | Rust | `hardware/MixOutputHold.kt`, `UsbMixRoute.kt:118` |
| 432 Hz speed change | Kotlin, plus Android playback rate | `core/dsp/PcmEffects.kt`; `LocalAudioEngine.kt:1985` |
| Volume | Rust on the local path; Kotlin gain elsewhere and on USB | `hardware/UsbPlaybackVolume.kt:34`; `core/usb/UsbSoftwareVolume.kt:16` |

### Other players and devices

| Route | Decodes | Writes output | Evidence |
|---|---|---|---|
| Cast / UPnP | The other device | The other device. Kotlin serves the file | `stream/cast/CastMediaServer.kt`, `CastSources.kt` |
| DACIt send, local FLAC/WAV/ALAC file | Rust | sent over the link | `ui/DacSession.kt:31-34`, `:102` |
| DACIt send, sending what the player plays | Android `MediaCodec` | sent over the link | `ui/PlayerPcmFeed.kt:48` |
| DACIt / Widdit receive | Rust (Opus, ADPCM); PCM as is | Kotlin `AudioTrack` or Rust USB, with Kotlin effects | `stream/dacit/DacItReceiver.kt:541-572`; `hardware/PcmReceiverOutput.kt:407-532` |

### Previews, sounds, games

| Feature | Uses | Evidence | Status |
|---|---|---|---|
| Cue preview (PreDazz) | Rust | `ui/components/PreDazzSheet.kt:533` | Live |
| Song-guess game clips | Rust, then `AudioTrack`, then `MediaPlayer` | `ui/screens/IzDazzItViewModel.kt:407`, `:1184`, `:1236` | Live + 2 fallbacks |
| Song-guess effects and silence skip | `SoundPool`; `MediaCodec` | `IzDazzItViewModel.kt:235`, `:1568` | Live |
| Interface sounds | `SoundPool` | `hardware/UiSoundEngine.kt:174` | Live |
| dazu! hit sounds | `ToneGenerator`, Kotlin-made `AudioTrack` tones | `ui/screens/DazuOsuVisualizerScreen.kt:713`; `ui/screens/DazuSoundSynth.kt:70` | Live |
| dazu! / dazhu music | Main player (rows above); no decoder of their own found | | |
| Splash sound | `MediaPlayer` | `ui/components/IzDazzItSplashOverlay.kt:115` | Live |
| Spotify Canvas video | `MediaPlayer`, muted | `ui/components/SpotifyCanvasLayer.kt:382-385` | Live, silent |
| DJ voice | Android text-to-speech | `hardware/SmartDjVoice.kt:118` | Live if enabled |
| USB test tone | `AudioTrack` | `hardware/UsbProbe.kt:433-497` | Diagnostics screen |
| Speaker auto-EQ | `AudioRecord` (microphone) + `AudioTrack` | `core/SpeakerAutoEqEngine.kt:251-297` | Live |

No Media3/ExoPlayer and no Android `AudioEffect` use was found.

### Analysis and models

| Job | Decodes | Maths | Evidence |
|---|---|---|---|
| Visualizer | taps whatever is playing | Kotlin FFT | `core/LiveAudioTelemetryBus.kt:528` |
| Mix BPM / key / energy | Kotlin `MediaCodec` | Rust | `core/AnalysisDecoder.kt`, `core/AutomixEngine.kt`, `rust-core/src/analysis/mix.rs` |
| Mix silence and intro cues | Rust | Rust | `core/MixCueCache.kt:106`; `stream/RangeSource.kt:55` |
| Detailed analysis sheet | Kotlin `MediaCodec` | Rust | `core/SpectrumWindows.kt`, `core/DetailedAudioAnalyzer.kt`, `rust-core/src/analysis/report.rs` |
| Static spectrogram | Kotlin `MediaCodec` | Rust | `core/SpectrumWindows.kt`, `core/TrackSpectrogramAnalyzer.kt`, `rust-core/src/analysis/spectrum.rs` |
| Vocal stems | Kotlin `MediaCodec` | Kotlin + ONNX model | `core/VocalStemPreRenderer.kt:136`, `:204` |
| Auto lyrics (model) | Kotlin `MediaCodec` | Kotlin + ONNX model | `core/AutoLyricsPipeline.kt:212-267` |
| Lyric timing | Kotlin `MediaCodec` | Rust | `core/SongLyricTiming.kt:109` |
| Live visual score | taps playback | Rust | `ui/screens/VisualScore.kt:156` |

### Offline analysis update against `candidate/nightly-9` at `dd0bfab6`

Android still selects and decodes the audio. The unused `rustAnalyzePcmJson` took a whole window and returned different measurements. The app now sends interleaved little-endian floats to two UniFFI scans. Results are records, with packed float matrices to avoid boxing each bin. Live telemetry and rhythm charts keep their existing paths.

| Area | Earlier Rust implementation | Android reference retained in Rust |
|---|---|---|
| Tempo | Two seconds minimum, rounded period, phase relative to excerpt | Require 300 complete 10 ms hops, stop at 1,800. Use the original float products, tempo prior and truncated period. Include the quarter-track seek in the beat offset. |
| Key and energy | 36 semitones, partial final Goertzel window, all-channel downmix, wider RMS range | Use the first pair or mono, 24 semitones and complete 30-hop windows. Match the centered Camelot templates and clamp mix RMS to -36 to 0 dB. |
| Spectra | Compact 8-bit output, -96 dB floor, up to 2,048 samples and 256 columns | Share a Hann-windowed real FFT. The card averages all channels at 1,024 samples and -72 dB. The sheet uses 4,096 samples and -120 dB for All/L/R. Keep each view's interpolation threshold, peak bands and average-dB cutoff. FFT rounding can differ near the floor. |
| Detail sheet | K-weighted loudness and mono dynamics | Preserve the sampled stereo RMS approximation, block percentiles, peak and clip counts, bands, silence, gap and gain estimates. These measurements cannot establish source provenance, absence of clipping between seeks or output fidelity. |

Two corrections apply. Without a positive onset match the old search could return its first lag as 90.9 BPM, even for silence. New scans decline that profile. Cache v3 stays in place and only that zero-confidence placeholder is ignored. Measured 90.9 BPM entries remain valid. Cubic peak interpolation now stops at each seek boundary because samples on opposite sides can be seconds apart. Both spectrogram caches are memory-only.

The mix scan keeps a bounded envelope and filter state. The card processes one seek at a time. The sheet retains up to 768 windows of 4,096 stereo frames (24 MiB) to preserve column spacing when seeks are short. Kotlin checks cancellation between decoder calls and every eight detail columns. Incomplete scans are discarded. Unsupported PCM formats and missing native code produce no report. The Android codec calls themselves can block.

Source review only. CI still needs to generate bindings, compile both variants and run the signal and mapping tests. Compare fresh and cached mix cues, mono/stereo matrices, clip and gap estimates, cancellation and peak memory on long high-rate files on device.

### Dead audio code (no caller found by text search)

| File | What it is |
|---|---|
| `core/Mp3ToM4aConverter.kt` | Kotlin decode and re-encode |
| `core/PcmToDsdModulator.kt` | Kotlin DSD modulator (a Rust one exists, also unused) |
| `core/usb/UsbPcmStreamSession.kt`, `UsbPcmStreamPlanner.kt` | Old Kotlin USB streaming |
| `hardware/HdmiArcOutput.kt` | HDMI ARC helper |

## Rule check

Rule 4: no decoding or output in Kotlin. Rule 5: only `fidelity.rs` produces `OutputStatus`.

### Rule 4 breaches

| # | Breach | Where | How serious |
|---|---|---|---|
| 1 | Android decode + Kotlin output for streams, fallbacks and both bit-perfect routes | `hardware/LocalAudioEngine.kt:594`, `:682`, `:996-1026`, `:1651`; `hardware/LocalDeckDecoder.kt:95-117` | High |
| 2 | Kotlin touches every USB Direct sample and applies volume | `hardware/UsbDirectPcmSink.kt:73-113` | High |
| 3 | DSD file reading, DoP packing, DSD output | `core/dsd/DsdContainerParser.kt`, `core/dsd/DopPacker.kt`; `LocalAudioEngine.kt:2037-2272` | Medium |
| 4 | Fallback output after a Rust decode | `LocalAudioEngine.kt:1871-2015` | Low (fallback) |
| 5 | Receiver output | `hardware/PcmReceiverOutput.kt:491-532` | Medium |
| 6 | Song-guess playback and decode | `ui/screens/IzDazzItViewModel.kt:235`, `:1184`, `:1236`, `:1568` | Low |
| 7 | Sounds and tones | `hardware/UiSoundEngine.kt:174`; `ui/screens/DazuSoundSynth.kt:70`; `DazuOsuVisualizerScreen.kt:713`; `IzDazzItSplashOverlay.kt:115`; `hardware/UsbProbe.kt:444`; `core/SpeakerAutoEqEngine.kt:282` | Low |
| 8 | Decoding for analysis and models | `core/AnalysisDecoder.kt:73`; `core/SpectrumWindows.kt`; `VocalStemPreRenderer.kt:121`; `AutoLyricsPipeline.kt:254` | Low (not playback) |
| 9 | Unused converter | `core/Mp3ToM4aConverter.kt:20` | Delete |

Suggestion: reword rule 4 to say whether it covers short sounds and analysis. As written it does.

### Rule 5 breaches

None of these can show a false "Bit-Perfect". They break the letter of the rule.

| Breach | Where |
|---|---|
| Kotlin fallback returns `LOSSY` / `PROCESSING` / `IDLE` when the Rust library is missing | `core/FidelityEngine.kt:20-27`; `core/RustFidelityBridge.kt:303-322` |
| Kotlin writes `IDLE` itself | `hardware/PlaybackService.kt:85`; `ui/DazzitCast.kt:118`; `ui/DazzitStreaming.kt:55`, `:349`; `ui/DazzitViewModel.kt:852` |

**Worth a look (wording, not a status):** the Settings badge reads "Bit-Perfect" whenever the switch is on, whatever is playing (`ui/screens/SettingsAudioAndDspSections.kt:142`).

Rules 3 and 6: no system audio capture and no hand-written JNI found. The microphone use above records the room, not other apps.

`BRIEF.md` section 5 says YouTube is "Rust resolve+decode, Rust output". Only the resolve part is true.

### Assumed, not verified

- The Android decoder may return 16-bit sound for 24-bit files, because no higher depth is requested (`LocalDeckDecoder.kt:118`). The label logic would then refuse "Bit-Perfect" (`UsbMixRoute.kt:142`), so the risk is lost quality, not a false label. Test on the owner's DAC with a 24-bit FLAC.
- The two EQ/effect copies may sound slightly different between a local file and a stream. Not compared.
- The shipped APK contains the Rust library, so Kotlin fallbacks for a missing library do not run on real phones.
- "Dead" means no reference found in the app's source. A build was not run to prove it.

## Part 2: outside audio (and audio work that could move)

Line counts are whole Kotlin files, so the movable part is often smaller.

| Candidate | Kotlin now | Rust ready but unused? | User benefit | Cost and risk | Verdict |
|---|---|---|---|---|---|
| Rust decode straight into Rust USB, for local FLAC/WAV/ALAC | `UsbDirectPcmSink.kt` 301, part of `LocalAudioEngine.kt` | Mostly: decoder and USB writer both exist and are exported | Same decoder on every phone, true 24-bit, less memory churn, honest rule 4 | Medium-large. Needs DAC testing; gapless and volume must not regress | **Move** |
| One EQ/effects engine | `core/dsp` processors, about 2,000 | Yes: `RustDspChainHandle`, never called | Same sound everywhere, less battery, each fix made once | Medium. Sound must be compared first | **Move** |
| Analysis maths (BPM, key, spectrogram, detail sheet) | Android decoder, cache and UI mapping | `MixPcmScan` and `SpectrumScan` | One offline FFT | Compare on device before claiming speed or battery savings | **Moved, checks pending** |
| Tag and header reading/writing | `AudioTagWriter` 720, `AudioHeaderReader` 626, tag patchers about 670 | Yes: `lofty` engine, `inspectMusic`, `tagCopy` | Fewer tag bugs, more formats, ready for Windows/iOS | Medium. **A writing bug damages the user's files**; keep copy-then-replace | **Move**, reading first |
| Lyric parsing and matching | parsers inside `LyricsResolver.kt` 2,327 (roughly 700 movable) | Partly: `parseLrc` (plain LRC only) | Fewer bugs, shared with ports | Medium. Rust lacks TTML, YRC, SRT, word tags | Maybe |
| DSD file reading and DoP packing | `DsdContainerParser` 356, `DopPacker` 196 | Partly: `dsd.rs` | Fewer copies, steadier high rates | Small-medium. Needs DSD hardware test | Move, with the USB work |
| Streams decoded by Rust | Android decoder path | Decoder yes; a network data source no | One path for everything | Large. Android decoding works and uses phone hardware support | Maybe, later |
| Playlist files | `data/PlaylistCodec.kt` | Yes, without WPL/ASX: `rustParsePlaylistText` | Ports only | Small-medium, little gain today | Maybe |
| EQ solving, AutoEq text | `core/dsp/SquigAutoEq.kt` 236, `GeqToPeqConverter` 135, `PeqEngine` 281 | Yes: `fitEqualizer`, `parsePeqText`, `rustSolveGeqToPeq` | Same results on every platform | Small each | Maybe, with the DSP work |
| Music servers (Subsonic, Jellyfin, UPnP) | `SubsonicClient` 481, `JellyfinClient` 221, `UpnpDlnaClient` 269 | Yes: `servers.rs`, about 2,700 | Ports only | Android networking and TLS would still be Kotlin | Maybe, only with a port |
| YouTube | `stream/Tube.kt` 730 | Player request and parsing **already Rust** | Little more | Planned add-on app changes this anyway | Leave |
| Spotify, Discord, scrobbling | about 3,500 | Partly: `online_parsers.rs` | Little | Sign-in and Android glue | Leave |
| Library scanning | `LibraryScanner.kt` 931 | No | Little (assumed): most time should be in Android's media database and folder access | Crossing per file costs | Leave (tag reading aside) |
| Search and sorting | `LibrarySearch.kt` 11, `PlaylistSorter` 105 | Yes: `library_views.rs` | None noticeable; already off the screen thread | Copying the whole library across costs more | Leave |
| Queue | `ui/PlaybackQueue.kt` | Yes: `queue.rs` | Ports only | Tied closely to screen state | Leave |
| Backups, recap, leaderboard codes | `BackupBundleCodec` 229, `RecapRankings` 1,296 | Partly: `recap.rs`, `social_recap.rs` | Ports only | **Format changes could break old backups and codes** | Leave |
| Romanizing lyrics | `LyricsRomanizer` 577, `JapaneseDictionary` 248 | No | Little | May depend on Android's own converters | Leave |
| Palette / image maths | artwork and theme files | No | Little | Android already does bitmap work natively | Leave |
| Screens, services, permissions, widgets | most of the app | n/a | None | n/a | Leave |

### Top five, in order

1. Rust decode to Rust USB for local lossless files.
2. One EQ/effects engine, in Rust, for every path.
3. Analysis maths in Rust (implemented, awaiting CI and device comparison).
4. Tag and header reading in Rust, then writing.
5. DSD reading and DoP packing in Rust, alongside item 1.

Each new Rust function also needs a line in the hand-kept stand-in `app/src/uniffiFallback/kotlin/uniffi/dazzit_core/DazzitCoreFallback.kt`. Send sound across the boundary in large blocks or not at all.

## Rust written but not used by the app

No caller found in the app. Code the Rust engine uses internally is not listed.

### Whole modules with no route from the app

`ab_compare.rs`, `library_views.rs`, `metadata_engine.rs`, `net_transport.rs`, `online_parsers.rs`, `queue.rs`, `recap.rs`, `servers.rs`.

Reachable only through exports that nothing calls: `beatmap.rs`, `dsd_modulator.rs`, `eq_solver.rs`, `playlists.rs`, `rhythm_engine.rs`, `social_recap.rs`.

Together these 14 files are about 17,800 lines with tests. Either connect them or remove them; today they can drift from the Kotlin that really runs.

### Exports never called (`rust-core/src/api.rs`)

| Area | Functions and objects |
|---|---|
| EQ | `parsePeqText`, `exportPeqText`, `peqResponseDb`, `peqRecommendedPreampDb`, `graphicEq`, `eqBandLimit`, `measurementCurve`, `fitEqualizer`, `eqPreview`, `rustSolveGeqToPeq`, `RustDspChainHandle` |
| USB | `parseUsbDescriptors`, the `uac2*` requests and parsers, `usbPlayTestTone`, `usbSetHardwareVolume`, `usbSetHardwareMute` |
| Tags, lyrics, playlists | `inspectMusic`, `tagCopy`, `parseLrc`, `rustParsePlaylistText` |
| Smart lyric | `smartLyricModelCatalog`, `smartLyricRequiredModels`, `smartLyricRouteLine`, `smartLyricSegmentVocals`, `smartLyricFormatTimestamp`, `smartLyricBackendsStatus`, `smartLyricAlignPlainLyrics` |
| Mixing and analysis | `AutomixWsola`, `AutomixDualDeck`, `rustChooseMixStyleJson`, `verifyQualityUpgradeAlignment` |
| Games and extras | `BeatmapEngine`, `analyzeBeatmapAudio`, `generateCompiledBeatmap`, `rustParseOsuBeatmapJson`, `rustExportRecapCode`, `rustDecodeRecapCode`, `RustDsdModulator`, `RustTelemetryBus` |
