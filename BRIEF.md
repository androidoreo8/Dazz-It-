# Dazzit: Project Brief V3.4

*Canonical design document, December 2026. Merges V1 (DeepSeek), V2 (Gemini), V3 (Claude) and V3.2 (Gemini), plus the DSP/DSD additions in V3.4. Every AI or human session starts by reading this file and `STATUS.md`. If you change a decision, change it here in the same commit.*

## 1. What this is

A native Android music player whose core promise is **bit-perfect lossless local playback**. Around that core:

- **YouTube Music** as a catalog-expansion source (`Mixed` / `Online` / `Local` Home feed switch). Lossy, never labeled bit-perfect.
- **Player-to-player bit-perfect streaming** between two instances of this app (USB cable or local network).
- **Seven selectable Library UIs & five Now Playing themes** over one shared data layer.

The audio engine, streaming protocol, library scanner and YouTube client are written in **Rust**. Everything that touches an Android framework API is **Kotlin**. **UniFFI** connects them.

## 2. Core principles

1. **Bit-perfect means lossless local files (FLAC, WAV, ALAC) and native peer PCM only.** Nothing lossy (MP3, AAC, OGG, Opus, YouTube Music), nothing mixed, nothing resampled or volume-scaled in software ever carries the "Bit-Perfect" label.
2. **Fidelity truth model.** Whether Android actually granted bit-perfect output is a framework fact only Kotlin can observe. Kotlin reports **facts** through `report_output_facts`. Rust **decides** in `fidelity.rs` and emits `OutputStatus`. The UI shows the status read-only and can never set it. Missing or `Assumed` facts degrade the label, never raise it.
3. **Rust owns the fidelity model and supported local playback.** Only `rust-core/src/fidelity.rs` produces `OutputStatus`. Kotlin reports framework facts and degrades conservatively when native bindings are unavailable. Tier C local playback uses Rust Symphonia decoding (plus the Opus backend), a stereo DSP chain and AAudio. Tube Amp, R-2R DAC, compression, soft limiting, balance and planar impulse correction join EQ, crossfeed, loudness, ReplayGain and limiting. UniFFI forwards changed settings. The producer rebuilds rate-dependent filters when the sample rate changes and passes PCM through the ring buffer to the output callback. CUE ranges use absolute start and end times with track-relative seeks. Gapless playback requires matching sample rate, bit depth and channels. The UI advances when the sink consumes the boundary. Managed playback never qualifies as bit-perfect. The 432 Hz option, MixxIt!, Tier A, direct USB/DSD, HTTP sources and remote PCM retain their specialized paths, with fallback for unavailable native output. Direct UAC2 PCM, DoP/native DSD and DSD FIR decimation remain in Rust. Deterministic allocation helps prevent underruns and does not change DAC clock jitter.
4. **Kotlin owns every Android framework API.** `UsbManager`, AOA transport, Wi-Fi Direct, hotspot and QR, `MediaSession`, foreground service, notification, media buttons, permission flows, and `AudioManager` mixer-attribute queries.
5. **UniFFI is the boundary.** Defined in Rust first (`rust-core/src/api.rs`); Kotlin is generated from it (`app/src/generated/kotlin`, with compile-time fallback stubs used only in Android-only environments without a Rust toolchain). No hand-written JNI.
6. **Prove risk first, batch remaining checks when requested.** Core USB UAC2/PCM/FLAC/DSD64 bit-perfect output on real hardware was validated early; remaining hardware endurance, DoP, live YouTube/Opus, and visual UI checks are batched into the final P8 verification gate before release so P5–P7 implementation can proceed.

## 3. Output strategy: three tiers

- **Tier A, Android system bit-perfect (optional, device-dependent).** *Probe result: not offered on the owner's Lenovo TB321FU with the USB DAC, so it is not the default.* On Android 14 (API 34)+, request bit-perfect mixer behavior for supported USB audio devices through `AudioManager.setPreferredMixerAttributes` with `AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT`, used with AAudio (Oboe on the Rust side). Enabled at runtime only when `Build.VERSION.SDK_INT >= 34`. Some OEM builds may not honor it or may omit high sample rates, so Tier A must fail gracefully to Tier C. Verify the exact API surface against current Android docs and on real hardware before building on it.
- **Tier B, direct USB exclusive (P3).** Kotlin opens the device and claims the UAC2 interface, then passes the raw `fileDescriptor` to Rust (`usb_dac.rs`) for USBDEVFS isochronous transfers. SELinux blocks Rust from opening `/dev/bus/usb` itself. Covers API 26 to 33 and devices where Tier A is unavailable. This is a large project of its own (descriptor parsing, clock sources, feedback endpoints, isochronous scheduling, hardware volume).
- **Tier C, managed fallback.** Oboe/AAudio through the normal Android mixer. Always `Processing` (or `Lossy` for lossy sources). Used for speakers, Bluetooth and any device where A and B are unavailable.

The engine picks the highest available tier per output device and reports the result through the observer.

## 3b. DSP chain, DSD and clean-room policy (V3.4)

**Clean-room policy.** Do not decompile proprietary apps (including USB Audio Player PRO and Poweramp), or copy their source code, assets or presets. Learn from visible behavior and implement from public specifications (RBJ Audio EQ Cookbook, the USB Audio Class specs, the DoP specification, AutoEq and Equalizer APO text formats, Android documentation). Dazz It's own implementation is distinct from the separately documented third-party components and explicitly attributed related-project code. See [Inspirations, credits and provenance](docs/INSPIRATIONS.md) for the evidence and scope of our attribution review, and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for component licenses.

**DSP chain (P1.5, engine already started).** Implemented and tested in `rust-core/src/dsp/`:
- Biquad filters (peaking, low/high shelf, low/high pass, notch, band pass), f64 math, f32 audio.
- Parametric EQ preset with preamp and up to 32 bands.
- Import and export of AutoEq / Equalizer APO style text (`parse_peq_text`, `export_peq_text`). Poweramp compatibility is a *goal to test* with real exported files, not an assumed fact.
- Combined response for drawing the EQ curve (`peq_response_db`) and a clipping-safe preamp suggestion (`peq_recommended_preamp_db`).
- `Player::set_eq` feeds the fidelity model: an EQ that changes the audio forces `Processing`; a flat or disabled EQ does not.

Planned on the same engine: graphic EQ (fixed-frequency bands), bass/treble tone controls (shelves), per-output-device preset auto-switching (Kotlin reports the device, the UI picks the preset), preset library and file import through the Android file picker (Kotlin reads the file, Rust parses the text), a headroom/limiter guard, and TPDF dither when converting float to 16 or 24 bit. Wiring the processor into the real-time output path happens in P1.5, after P1 produces audio.

**DSD (P3.5, after Tier B).**
- DSD files (DSF, DFF) played untouched via **DoP**: each 24-bit PCM word carries 16 DSD bits under an alternating marker byte (0x05, 0xFA), so DSD64 travels as 176.4 kHz PCM, DSD128 as 352.8 kHz. This needs a DAC and path that keep the data exact (Tier A or B). For stereo native playback, try the raw 32-bit UAC2 alternate at DSD rate / 32 first. Verify the clock and packet capacity. DoP requires explicit support confirmation because PCM descriptors alone cannot establish it. Automatic can use PCM when direct routes are unavailable. Native DSD requires a confirmed exclusive connection and stops if raw output fails.
- PCM-to-DSD conversion with a sigma-delta modulator is an optional, off-by-default feature. It changes the audio, so the label is `Processing`.
- Playing a DSD file untouched can be `BitPerfect` only once `LocalCodec` gains DSD variants and `fidelity.rs` is updated with tests.

**Test DAC facts from real descriptors (2026-12).** Interface 2 has four playback alternate settings: 16-bit (2-byte slots), 24-bit (3-byte), 32-bit (4-byte) PCM, and a fourth **raw-data (native DSD) format** in 4-byte slots. Data endpoint 0x07, asynchronous, max packet 776 bytes per microframe; explicit **feedback endpoint** 0x83 (4 bytes). The clock source (ID 1) is host-programmable. **Hardware volume exists on channels 1 and 2** (left, right), not on the master. Sample rates are not in the descriptors; they come from a clock-source control request (next step). The captured bytes live in `rust-core/src/usb/fixtures/uac2.hex` and are used by the parser's tests.

**Confirmed on the owner's hardware (2026-12).**
- Android's audio driver holds the DAC's audio control interface. Control requests to it fail (`-1`) until the app claims the interface (with force, which detaches the driver and silences Android audio to the DAC). After the interface is released the DAC re-enumerates and returns to Android.
- The test DAC's clock reports **ten fixed rates: 44.1, 48, 88.2, 96, 176.4, 192, 352.8, 384, 705.6 and 768 kHz.** Android's own list omits 44.1 kHz and everything above 384 kHz, so **native 44.1 kHz (CD) and 705.6/768 kHz playback are only possible through Tier B.** Real answer saved as `rust-core/src/usb/fixtures/uac2_rates.hex`.
- 768 kHz with 4-byte stereo slots needs 776 bytes per microframe, exactly the endpoint's maximum packet size (tested in `usb/pacing.rs`).
- Android's Java USB API does not offer isochronous transfers (to the best of my knowledge), so the streaming layer is written in Rust against Linux `usbdevfs` ioctls on the file descriptor that Kotlin obtains from `UsbDeviceConnection`.

**Bit-exact packing rule (implemented in `usb/pcm.rs`).** Internal PCM is `i32`, MSB-justified. A sample is only ever widened with zero bits or written as-is; it is never rounded, dithered or scaled. The DAC alternate setting is the smallest one whose bit resolution holds the source bits (`usb/format.rs`). Packet sizes come from an exact integer scheduler until the DAC's feedback value arrives (`usb/pacing.rs`).

**Tier B design notes (original).** Two candidate routes, to be compared in a spike: (a) libusb through Rust bindings, wrapping the file descriptor Kotlin obtained from `UsbManager`; (b) direct USBDEVFS ioctls. Either way: parse UAC1/UAC2 descriptors, pick the matching alternate setting per format, handle the clock and feedback endpoint, schedule isochronous transfers from the ring buffer, and expose hardware volume through the feature unit when present. Neither route is verified yet.

## 4. Scope decisions (locked)

- **SDK targets:** `minSdk = 26`, `targetSdk = 36`.
- **Gapless vs. rate switching:** true gapless only between tracks with identical sample rate and bit depth. On any format change the engine enters `RenegotiatingHardware` (transition table below; implemented and tested in `rust-core/src/engine/state.rs`).
- **Streaming sender:** player-to-player only. Sends native-rate little-endian interleaved PCM from the Rust output path to a peer running this app. Never resamples.
- **Streaming receiver:** accepts peer streams into the same Rust output path as local files, reconfiguring output to the stream's native format.
- **USB cable topology:** sender is USB Host, receiver is USB Accessory (AOA). AOA bulk endpoints are a raw byte pipe. AOA native audio is deprecated since Android 8.0 and not used.
- **System audio capture:** dropped permanently.
- **YouTube Music:** metadata and stream extraction are separate (section 8). Lossy, never bit-perfect.
- **Library & Player UIs:** seven Library themes (`Default`/Arcs, `Card Deck`, `Cluster`, `Door Flip`, `3D Wall`, `Cover Flow`, `Book Spread`) and nine Now Playing themes (`Default`, `Cover Flow`, `Cassette` incl. Walkman & Open Reel, `Vinyl` incl. Edge Zoomed, `CD Discman`, `CD Tray`, `dazu!`, `dazhu`, `Apple Music`) over one shared data layer; optional foreground-key `DapControls` is implemented and awaits physical hardware verification.
- **Library organization & playlists:** compilation `"Various Artists"` (`VA`) auto-grouping, separate customizable `Recently Added` limits (`50` default) for local vs. streamed tracks, `Saved` Library tab between `Playlists` and `Folders`, and playlist import/export (`M3U`, `M3U8`, `PLS`, `XSPF`, `WPL`, `ASX`, `JSPF`, `CUE` with start/end boundaries).
- **Exclusive vs. mixing:** exclusive is default (one source at a time). Mixing is explicit opt-in and drops the label to `Processing`.
- **Modules:** uses a single Gradle module (`app`) for now; splitting into `player-ui`, `media`, and `transport` remains deferred until P5/cleanup.

### RenegotiatingHardware transition table

| Trigger | From | To | Engine behavior |
|---|---|---|---|
| Next track has a different format | `Playing` | `RenegotiatingHardware { target_format }` | Pause ring-buffer drain, tear down output, request new format, emit state change |
| Hardware locks the new format (within 2000 ms) | `RenegotiatingHardware` | `Playing { position_ms: 0 }` | Re-run `fidelity.rs` with fresh facts, emit status and state, resume drain |
| Hardware rejects it, or 2000 ms timeout, and fallback exists | `RenegotiatingHardware` | `Playing` (Tier C) | Resample in software, status becomes `Processing` |
| Rejected or timeout, no fallback | `RenegotiatingHardware` | `Stopped` | Emit `PlayerError::Output`, status `Idle` |
| Stop pressed or DAC unplugged | `RenegotiatingHardware` | `Stopped` | Abort immediately, status `Idle` |

## 5. Architecture

```
dazzit/
├── BRIEF.md, STATUS.md, AGENTS.md, README.md, LICENSE
├── Cargo.toml                       workspace root
├── rust-core/src/
│   ├── lib.rs                       UniFFI scaffolding
│   ├── api.rs                       THE boundary, written first (`Player`, `LocalCheck`, `UsbPcmStream`, `DirectDsd`, `DsdFilter`, `Bpa1StreamSession`)
│   ├── fidelity.rs                  facts + source -> OutputStatus (only place that decides)
│   ├── local.rs                     isolated Symphonia -> usbfs CRC32 integrity path
│   ├── decode.rs                    unified Symphonia + libopus PCM decoder (CUE ranges, zero-alloc reads)
│   ├── dsd.rs                       DSD packing & native/DoP helpers
│   ├── dsd_modulator.rs             5th-order CRFB sigma-delta PCM-to-DSD modulator
│   ├── usb/                         UAC2 descriptor parser, rate/volume controls, pacing, usbfs worker
│   ├── dsp/                         biquad, dual L/R PEQ, crossfeed, ISO 226, limiter, texture, convolver, gain, dither, `chain.rs`
│   ├── output/                      lock-free SPSC ring buffer & dynamic Android `libaaudio.so` sink
│   ├── automix.rs                   MixxIt! dual-deck WSOLA, rate policy, live FX (`MixDeckFilter`, vocal pocket, beat echo)
│   ├── mix_planner.rs               song-aware MixxIt! style scoring & transition choreography
│   ├── lyric_sync/                  model-free center-vs-side audio-aware word/line timing
│   ├── analysis.rs, telemetry.rs    BPM/key/LUFS/STFT spectrogram, delay matcher, live 2048-pt FFT telemetry
│   ├── eq_solver.rs, ab_compare.rs  GEQ<->PEQ & Auto-EQ solver, blind A/B & DazzU Bradley-Terry solver
│   ├── queue.rs, library_views.rs   queue/Smart Shuffle, sorting, combined filters, ratings
│   ├── metadata_engine.rs           `lofty` tag/header reader & writer, embedded art extraction
│   ├── playlists.rs, recap.rs       M3U/M3U8/PLS/XSPF/JSPF/CUE, artist splitting, recap/Dazzer Points
│   ├── social_recap.rs              privacy-safe checksummed Friends Recap codes & leaderboard merging
│   ├── rhythm_engine.rs             pure `.osu`/`.osb`/`dazhu` beatmap, storyboard & rhythm-grid math
│   ├── servers.rs, net_transport.rs Subsonic/Jellyfin/UPnP/SemVer/DoH logic & LAN SSDP/HTTP range relay
│   ├── online_parsers.rs            InnerTube/Spotify/ListenBrainz parsers & AI-label filter
│   ├── yt_resolver.rs               clean-room non-GPL InnerTube `/youtubei/v1/player` builder/parser/selector
│   ├── stream/                      BPA1 wire codec & receiver ring buffer (`bpa1.rs`)
│   └── engine/                      `playback.rs` (Decode -> DSP -> AAudio/mock + gapless) & `state.rs`
├── uniffi-bindgen/                  helper that generates Kotlin from api.rs
├── app/                             Gradle Android application module (Compose UI, hardware probes, MediaSession, streaming)
├── scripts/                         build-rust.sh, gen-bindings.sh, check.sh
└── .github/workflows/ci.yml         CI: Rust checks, ARM64 UniFFI build, debug APK & Kotlin unit tests
```

Audio paths (mutually exclusive for bit-perfect):

```
Local file -> Rust decode          -> Rust output -> DAC  (Bit-Perfect if lossless and Tier A/B verified)
Peer PCM   -> Rust receiver        -> Rust output -> DAC  (Bit-Perfect, rate-negotiated)
YT Music   -> Rust resolve+decode  -> Rust output -> DAC  (Lossy, always)
```

## 6. UniFFI boundary

The current, compiling definition is `rust-core/src/api.rs`. That file is authoritative; this section is a summary.

- **Handles:** `Player` now; `StreamSender`, `StreamReceiver`, `Library`, `YtClient` when their phases start.
- **Kotlin to Rust:** `report_output_facts(OutputFacts)`, `load_source(TrackSource, AudioFormat)`, `set_observer(...)`; Tier B adds `attach_usb_dac(fd, name)` and `detach_usb_dac()`.
- **`OutputFacts`:** device id and type, mixer behavior granted (`BitPerfect`, `ExclusiveDirect`, `Default`, `Unspecified`), actual format, effects active, volume mode, verification (`Verified` or `Assumed`).
- **`TrackSource`:** `LocalFile { path, codec }`, `PeerStream { peer_id }`, `YouTubeMusic { video_id }`. Only `Flac`, `Wav`, `Alac` qualify for `BitPerfect`.
- **Errors:** one `PlayerError` enum (`Decode`, `Output`, `UsbHardware`, `Network`, `Auth`, `Extractor`, `Io`).
- **Observer:** `on_state_changed`, `on_track_ended`, `on_output_status_changed`, `on_stream_stats`, `on_error`. One channel, no polling.

## 7. Player-to-player wire protocol (BPA1)

**7.1 Audio frame (locked).** 16-byte header, all integers little-endian:

| Bytes | Field |
|---|---|
| `[0..4]` | magic `0x42 0x50 0x41 0x31` ("BPA1") |
| `[4..8]` | sample rate, u32 |
| `[8]` | bit depth, u8 (16, 24, 32) |
| `[9]` | channel count, u8 |
| `[10..12]` | payload byte length, u16 |
| `[12..16]` | sequence number, u32 |

Payload is interleaved PCM at the track's native rate and depth. Payload length must be a whole multiple of the frame size (channels x bytes per sample).

**7.2 Sample packing.** 16-bit: signed LE. 24-bit: packed 3 bytes, signed LE. 32-bit: signed LE integer. Channel order: WAVE order (stereo is L then R). Float sources are converted only if the file is float, and that conversion is flagged `Processing`.

**7.3 Control channel.** Separate logical channel (second TCP connection, or second AOA endpoint pair). Length-prefixed messages (u16 length, u8 type, body): `Hello`/`HelloAck` (version, pairing token, capabilities), `TrackStart` (format, duration, metadata, starting sequence number), `TrackEnd`, `Pause`, `Resume`, `Flush`, `Stop`, `BufferReport`, `Error`. No receiver-side volume in v1 (it implies processing).

**7.4 Flow control.** The sender's source is a file, so drift needs no resampling: the receiver is clock master and the sender is paced by backpressure, decoding ahead only to a watermark. `BufferReport` keeps the receiver buffer in a target window. No sample dropping, repeating or resampling in the bit-perfect path; on failure report an underrun and re-buffer.

**7.5 Discovery and security.** mDNS on the network transport, QR for hotspot pairing, pairing token in `Hello` so arbitrary LAN devices cannot push audio.

## 8. YouTube Music

- **Metadata & Auth:** direct InnerTube (including `FEmusic_listening_overview` Rewind and home shelves) plus multi-client InnerTube Rust resolver fallback (`ANDROID_MUSIC` / `IOS_MUSIC` / `WEB_REMIX` in `rust-core/src/yt_resolver.rs`). P4.1 supports cookie-based InnerTube login (`EncryptedInnerTubeSessionStore` + `SAPISIDHASH` / `X-Goog-PageId`) and PKCE / Play Services OAuth for liked music. See [setup](docs/p4-playback.md).
- **Home feed switch:** Home app-logo dropdown toggles `Mixed` (local + YouTube interleaved recommendations), `Online` (YouTube Rewind & shelves), or `Local` (`"Dazz wazz it!"` + local mixes). When YouTube Rewind is available in `Mixed`/`Online`, it leads page 1 and shifts `"Dazz wazz it!"` to page 2.
- **Stream resolution:** clean-room InnerTube `/youtubei/v1/player` builder/parser/selector behind a `StreamResolver` trait (`rust-core/src/yt_resolver.rs`). GPL `NewPipeExtractor` has been removed; cipher-only videos need a clean-room solver if encountered.
- **Fragility and policy:** extractors break when YouTube changes, and this sits in a terms-of-service gray zone. Keep it off the critical path, make failure a non-event, consider an optional module.
- **Opus gate:** streams are typically Opus or AAC. Symphonia does not natively include an Opus decoder (verify). Evaluate a libopus binding or an Android `MediaCodec` bridge in a standalone spike. Verify the first decoded Opus buffer during P4.1.
- **Labeling:** every YT track is `Lossy`. `fidelity.rs` already makes `BitPerfect` unreachable for `YouTubeMusic`, enforced by a unit test.

## 9. Roadmap

Sorted sequentially by phase. Each phase produces something runnable; fidelity is proven before streaming work.

- **P0 — Boundary & toolchain spike (done).** `api.rs`, UniFFI bindings, CI scripts (`.github/workflows/ci.yml`) verified on real hardware.
- **P1a — Hardware probe (done).** Confirmed on Lenovo TB321FU (Android 15) + EPZ TP65: Android offers **no** system bit-perfect mixer behavior (`Tier A`), making **Tier B** the primary bit-perfect route.
- **P1b — Engine on Tier C (implemented via transitional Kotlin `MediaCodec`/`AudioTrack`).** Audio plays with Rust `fidelity.rs` enforcing `Processing` on managed mixer paths; unified Rust Symphonia/Oboe migration remains open.
- **P1c — Tier B spike (verified on bench hardware).** UAC2 descriptor parser, rate queries, alt-setting selection, bit-exact packing, `usbfs.rs` isochronous worker, and 44.1 kHz/16-bit Direct USB PCM verified on TB321FU + EPZ TP65.
- **P1.5 — DSP chain (implemented, awaiting AutoEq/device preset hardware check).** Parametric EQ, 10-band graphic EQ, tone shelves, AutoEq/APO import/export, device presets, headroom guard, and TPDF dither wired to Rust `Player` fidelity gating (`set_eq`, `set_dither_active`).
- **P2 — Library, playlists & UX overhaul (implemented in code; visual check batched into P8).** Parallel library scanner, `VA` album grouping, customizable local/streaming `Recently Added` limits (default `50`), `M3U`/`M3U8`/`PLS`/`XSPF`/`WPL`/`ASX`/`JSPF`/`CUE` playlists, synced + offline-Romanized lyrics, `PlaybackService`/`MediaSession`, OneUI Home/Settings/Player overhaul, battery indicator bar, and scroll-driven miniplayer morphing.
- **P2.5 — Dazz It! stabilization follow-up (open, 2027-01-01).** The following are pending, not completed or released. Exact verified baseline: candidate 199 (`9c78a82659dddc330e72a7103671e0167da008ca`), CI [53008343171](https://github.com/androidoreo8/Dazz-It-/actions/runs/53008343171). Last published nightly: 198. Preserve each checkpoint and resume with the next authorized available model; do not discard partial work or imply hardware verification. **Updated 2027-01-01:** candidates 200 (`0f4b3a24`, CI [53068487560](https://github.com/androidoreo8/Dazz-It-/actions/runs/53068487560)) and 201 (`cfe87f1c`, CI [53070657516](https://github.com/androidoreo8/Dazz-It-/actions/runs/53070657516)) are green including Rust, both APKs and Kotlin tests; candidate 202 (`v2.0.5-nightly.4`, this branch) adds the missing-artwork shimmer code pending its exact-branch CI. Nightly 198 remains the last published release; no tag or release for 200–202 yet, and physical/device verification below stays open.
  - [x] **Candidate 200 integration:** interrupted by free-model quota during Dazhu cherry-pick, with a `STATUS.md` conflict and seven staged code/test files. Inspect and preserve that worktree first, resolve documentation accurately, then integrate independently reviewed Dazhu (`59e6583a`), design audit (`42dcb943`), Dazz Off offline contract tests (`d3d7ef8`, 12/12 Node tests passed), and persistent pill (`fd50eeeb` + `21975424`). Correct retired shared-layout field handling in notes (ignored, not forced to Default). Update stale official release link to actual published 198. Verify unique build number and dispatch exact branch CI for Rust/Kotlin/ARM64/ARMv7 (a review-branch push alone does not trigger CI); no tag or release before required verification and approval. **Done in code:** 200/201 integrated and green (see header); Dazhu player route/selection retired with fallback, design audit preserved in `DESIGN.md` §14, official link points to published 198. Device checks remain under Device-only gates.
  - [x] **Expanded status pill:** checkpoint `21975424` on `cloud/datwo-expanded-pill`; expanded message stays until manual dismissal/collapse, action buttons do not dismiss, stale actions disable, and compact timer remains unchanged. Independent static review found dismissal compares status text, so a new event with identical text can be lost. Guard dismissal with event identity, test repeated same-text distinct events/offers and lifecycle, then compile/test and confirm on device. **Done in code:** integrated in 200 (pinned expanded status `c9e9e30b`, nonce committed after processing the response and retried on Back); confirm repeated/expired messages on device below.
  - [x] **Navigation, Settings and Library swipebar consistency:** checkpoint `d9cbcc9` on `cloud/datwo-bar-consistency`; shared geometry and regression tests added. Static review found Settings opt-in also switches the 3.25-item viewport and gap to three slots/zero gap, changing the fourth-item peek and swipe/snap stride. Preserve existing outer/touch/scroll geometry while aligning the visual pill; add viewport/stride regression coverage. Run Android CI and compare Daxx/Obby on phone, portrait Y700 and compact Surfans. **Done in code:** navigation geometry (`2f92787c`) integrated in 200 with the Settings peek retained; green in 200/201 CI. Daxx/Obby device comparison remains below.
  - [x] **Library search wait-time fix (#1 only):** prior agent quota exhausted; preserve the local search worktree, confirm actual git state, and finish debounced off-main filtering with cancellation of stale results and unchanged result semantics. Reconcile with the actual Library design reference before integrating. Wait-time proposals #2 and #3 remain unapproved. **Done in code (#1 only):** integrated in 200 and green in 200/201 CI; #2/#3 stay unapproved and untouched.
  - [x] **Home return regression:** prior agent identified plain remembered feed state being destroyed on artist/album detail navigation; quota exhausted before editing. Trace and fix actual ownership/recomposition and scroll state. Back from either detail should restore the existing feed/content/order and exact scroll item/index + offset, while legitimate explicit refresh and real library changes remain functional. Existing Home already uses a remembered list state, but the composition-scoped feed, pages/continuation and initial-load effect reset on remount. Retain a stable item ID and offset plus accumulated pages independently; prevent fetches solely on Back. Test both detail routes after paging beyond the first batch, explicit refresh, mode/session changes and real library invalidation. **Done in code:** Home return fix (`1ab79172`) integrated in 200; device route checks remain below.
  - [ ] **Missing artwork shimmer:** reuse the shared artwork placeholder for a short shimmer sweep on confirmed missing artwork, then settle to a static note/gradient; keep ongoing loading visually distinct. The current loading-only shimmer explicitly excludes confirmed misses, so simply reusing it unchanged is not a fix. Preserve aspect ratio, shape, accessibility and available images, avoid per-item animation overhead, and use static placeholders for reduced-motion, deep-performance or low-end DAP modes. Do not repeatedly retry permanently missing artwork or trigger feed refresh. Check artwork loading, absent, and available cases across Home/Library/player as applicable. **Code integrated in candidate 202 (`5645ff0`, one bounded ~900 ms-base sweep, draw-phase only), pending exact-branch CI; loading sweep, ready art and static reduced-motion/DeepPerf/weak-DAP behavior unchanged. Visual device check remains below.**
  - [ ] **Device-only gates:** QR scan/consent and local Draw, compact navigation, expanded status and Home-return visual checks; keep actual USB/TP65, Surfans, Y700 performance and MixxIt validation distinct from CI. No live matches or P3 expansion in this follow-up. **Still open (2027-01-01):** no device run for 200–202 — QR/Draw (code integrated in 200, `cc30b144`), compact navigation, expanded pill, Home return, artwork shimmer visuals, USB/TP65, Surfans/Y700 performance and MixxIt all need physical checks. Also add a new item: **Draw** is integrated in code (local-only, user-started preview); its device audio-ownership/saved-picks check is open here.
- **P2.5 follow-on — Stem Mixer (name provisional, planning only, not approved for building).** Opt-in, on-device separation of the listener's own local songs into Vocals, Drums, Bass and Other, with separate levels, mute, solo, reset and an Original comparison. Plays unprocessed until ready, never changes the original file, never Bit-Perfect while mixing. Not the same as MixxIt!'s 12-second outro vocal clearing. Starts only after P2.5 stabilization, with a licence check and device measurements first. See [docs/STEM-MIXER-PLAN.md](docs/STEM-MIXER-PLAN.md).
- **P3 — Tier B production hardening (core verified on bench; remaining endurance checks batched into P8).** High-rate PCM (up to 768 kHz), FLAC Bit-Perfect, and UAC2 hardware volume verified on TB321FU + EPZ TP65; multi-rate change renegotiation, 10-minute drift endurance, hot-plug, and AudioTrack fallback checks move to the final P8 hardware pass.
- **P3.5 — DSD output (Native DSD64 verified on bench; DoP check batched into P8).** Native raw DSD and DoP64/128 output (`DirectDsd`), plus Rust `DsdFilter` PCM decimation. Native DSD64 is verified on TB321FU + EPZ TP65; `DirectDsd` remains conservative (`Assumed`/`Processing`) until full DoP/hardware validation runs in P8.
- **P4 / P4.1 — YouTube Music & Opus integration (implemented in code; live device check batched into P8).** Cookie-based InnerTube auth (`SAPISIDHASH`), `FEmusic_listening_overview` YouTube Rewind (page 1), `"Dazz wazz it!"` Home showcase (`Mixed`/`Online`/`Local`), clean-room Rust InnerTube multi-client fallback, PKCE/OAuth Liked, range streaming, `SongCache` (`Auto`/`Ahead`/`Full`) synced to Library `Saved` tab, and Opus decode telemetry; live cookie/Opus/`Saved` verification runs in the final P8 check.
- **P5 — Streaming receiver (implemented & reviewed; Rust CI & hardware check batched).** Rust `stream/bpa1.rs` (`Bpa1StreamSession`), `Bpa1Protocol`, `Bpa1ReceiverServer` (TCP + mDNS + pairing token + USB AOA), `PcmReceiverOutput`, and `StreamReceiverScreen` implemented and unit/loopback-verified; Rust CI (`cargo test`/`clippy`/UniFFI codegen) and live peer-to-DAC verification await CI / P6–P8. **Exit:** a peer streams native-rate BPA1 PCM and this device plays it bit-perfect.
- **P6 — Streaming sender (implemented in code; Rust CI & two-device check pending).** Persistent TCP/USB AOA/paired RFCOMM sender (`Bpa1Sender`, `DacSession`, `DacItSender`, `WidditHub`, `RateAdapter`, `Bpa1FileSource`, `LinkEncoder`/`LinkDecoder`) and reconnect/lease handling are implemented and unit-tested. **Exit:** two devices, bit-perfect end to end over USB and Wi-Fi.
- **P7 — Extra UI themes & DAP controls (implemented in code; device verification pending).** Library `Cluster`, `3D Wall`, `Cover Flow`, `Door Flip`, `Card Deck`, `Book Spread`, nine Now Playing themes (`Default`, `Cover Flow`, `Cassette` incl. Portable Deck & Open Reel, `Vinyl` incl. Edge Zoomed, `CD Discman`, `CD Tray`, `dazu!`, `dazhu`, `Dazzle`), **`Daxx` & `Obby` dual app shells** with all-shell parity, HIG motion/controls (`HigProgressBar`, `HigProgressArc`, `HigSegmentedControl`, `HigArmAndConfirmButton`), 10-slide **`Dazz Wazz It!`** recap with screenshot save/share, **`DazzU`** adaptive A/B sound profile, ISO constant-Q **GEQ → PEQ** converter, **`Karaoke`** & **`Melody Karaoke`** lyrics modes, and optional foreground-key `DapControls` are implemented.
- **P8 — Polish, hardening & final device verification gate (active).** Cross-codec gapless verification, underrun counters, permission audit, multi-ABI CI (ARMv7 + ARMv8), **permanent-signed releases & OkHttp HTTP/2 in-app updater** (SemVer `maxWithOrNull` + `per_page=50`, auto-defaulting `NIGHTLY`/`BETA`/`STABLE`), **upgraded home-screen widgets** (Player, Home, Library, Volume, Rive + 10 surface textures), `Play Alongside Other Apps` audio-focus bypass, canonical duplicate play-count merging, package ID & license finalization, plus batched hardware/visual checks (rate renegotiation, 10-min drift endurance, DoP, live YouTube/Opus/`Saved` cache, and 120+ Hz UI visual check).
  - **Release Naming Scheme:** `v<major>.<minor>.<patch>-nightly.<1..9>` (rolls patch at `.9`), `v<major>.<minor>.<patch>-beta.<1..9>` on major bumps, `v<major>.<minor>.<patch>` on stable promotions.
- **P9 — Future.** Optional PCM-to-DSD sigma-delta modulator (`Off / 64 / 128 / 256 / 512 / 1024` picker wired; DSP integration pending), Wear OS companion, interactive coach-mark spotlight tutorial, customizable Library sub-page bar, 4-direction transport button swipe animations, ListenBrainz + Friends Recap Code leaderboards UI, and optional Jellyfin server settings card. *(Remote receiver controls are already implemented via `controlDacIt`.)*

## 10. Bit-perfect verification checklist

No "Bit-Perfect" claim ships without evidence.

- Play a test file with known content and compare the digital output with the source (digital loopback capture, or a DAC that displays the incoming format).
- Confirm the granted format with `adb shell dumpsys media.audio_flinger` / `dumpsys audio` and the platform's reported mixer attributes.
- Confirm no volume scaling, effects or resampling in the path.
- Test 44.1, 48, 88.2, 96, 176.4 and 192 kHz at 16 and 24 bit, and the transitions between them.
- Repeat on at least two phones and two DACs.

## 11. Risk register

| Risk | Phase | Mitigation |
|---|---|---|
| Userspace UAC2 driver is months of work | P3 | Tier A first; Tier B isolated with own exit criteria |
| OEM builds disable or limit Android's USB bit-perfect path | P1 | **Confirmed on the owner's TB321FU (P1a).** Tier B promoted to P1c; Tier C is the fallback |
| Vendor audio stacks alter output regardless of API | P1 | Facts-based status that degrades to `Processing` |
| YouTube extractor breakage and ToS exposure | P4 | `StreamResolver` isolation, optional module |
| Opus decoding missing from Symphonia | P4 | Verify during P4.1 |
| Toolchain friction (cargo-ndk, UniFFI, Oboe) | P0 | Hello-world spike and CI from day one |
| EQ clipping or audible artifacts (gain, denormals, Q extremes) | P1.5 | Headroom guard, dither, range limits in the parser, tests with real AutoEq files |
| Clock drift and underruns when streaming | P5, P6 | Receiver-master backpressure, `BufferReport` |
| Hardware validation blind spots | P1, P3, P5 | Section 10 on the owner's real devices |

## 12. Open decisions

- **Test hardware:** list the owner's phones, DAPs and DACs in `STATUS.md`.
- **Network stream security:** plain TCP with pairing token, or TLS/Noise.
- **YouTube module:** inside the main APK or an optional build.
- **License:** Future versions are source-available under **PolyForm Noncommercial License 1.0.0** ([LICENSE](LICENSE)) with separate donation and commercial terms ([COMMERCIAL_LICENSE.md](COMMERCIAL_LICENSE.md)) — not OSI-approved open source. Pre-cutover releases (through `v1.0.17-nightly.3`) remain under MIT ([LICENSE-MIT-HISTORICAL](LICENSE-MIT-HISTORICAL)).
- **Package name:** `app.dazzit.player` (finalized package ID).
- **Poweramp preset compatibility:** collect real exported files from the owner and add them as test fixtures.
- **Release signing and distribution** (GitHub Releases, F-Droid, Play): decide before P2 ends.
