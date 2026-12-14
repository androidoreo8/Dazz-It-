# Status

Reconciliation of #14 and #15 into #26 is partial. The catalog backend and BYOS extractor adapter, private-copy tagging, LRC parsing, texture and varispeed modules are restored. Gemini source management, tag editing and live effect controls still need wiring. Preserve current DSD, streaming and USB policies. Do not replace the app with an older branch.

PR #26 restores Squig · GEQ from the PEQ header. Global and custom sources, saved local targets, AIME credit, graph controls, stereo fitting and 1–64 graphic bands are ported from the lab. Studio Apply uses the PEQ slot. The separate ten-band rack remains independent. Validate on hardware before merge.

Playback uses a process-owned transport so removing a task cannot clear the queue or stop the foreground service. Check active playback, reopening, focus loss and explicit Stop on Android 15. Process death and force-stop remain distinct. Device validation pending.

Home restores the pre-streaming layout from a4a740f. YouTube Music uses the same ranked rows and artwork dimensions. Streaming uses shared settings controls. The optional external browser flow requires a deployed HTTPS callback and Google web client. See [setup](docs/p4-playback.md). Actions uploads only the APK. DSD references stay available to tests.

Playback defaults to Android audio without an exclusive USB prompt. Direct USB is opt-in. Once enabled, permission can be requested on open, on DAC connection, or on playback. Existing saved preferences are preserved. Ask on connect works while the app is visible or on return after an observed connection. Use Open on connect for a cold USB launch. PCM decimation is the default for DSD files. Native DSD still requires separate volume consent.

Android 12+ uses the wave background and a transparent system splash icon. Startup uses a silent wave overlay on fresh launches. Libraries and playlists exclude the old built-in track. Manual probe tones remain available.

Verified the ARM64 debug APK signature and bundled audio library, 48 Android unit tests, 109 Rust tests on rerun, and three mocked OAuth tests. The USB timing test was intermittent during concurrent compilation. Physical DAC, splash appearance and Google account authorization still need device checks.

**Current phase** P4.1 YouTube Music and Opus verification.

Home uses guest browsing and optional OAuth liked music. Settings → Streaming offers Auto (default), Ahead and Full Song. Byte ranges load on demand and only complete songs enter Saved. Live provider availability, Google OAuth registration, decoder output, and USB behavior require device verification. The Opus report updates on the first decoded buffer.

See [P4 playback checks](docs/p4-playback.md) for provider limits, signing and on-device validation. Local policy and USB checks passed. The first CI build passed. The cloud network rejected live guest discovery.

**P3.5** native DSD. The owner confirmed 44.1 kHz, 16-bit PCM through the USB probe with matching CRC32, no resampling, no DSP, zero packet errors and zero underruns. This verifies the software path for that track.

USB settings default to manual launch, Direct USB off (ask on open if enabled), and immediate release on pause. Approval happens before playback. Audio interfaces are claimed only when needed. A paused stream drains before its idle claim is released or retained. Automatic launch needs Android USB routing approval. Another app is detected via audio focus. Never automatically retains the claim until manual release, an incompatible route, disconnection or session teardown.

Native DSD requires an exclusive stereo UAC2 raw route. After the user lowers DAC volume and consents for that connection, Android grants access and Rust checks the raw alternate and clock. App gain and EQ are bypassed. An unavailable route stops playback with a reason. Automatic retains optional DoP and PCM fallback. Physical native playback remains unverified.

The Hardware & DAC Probe now has an isolated Rust path for stereo integer WAV, FLAC and ALAC. The software check compares decoded PCM with submitted USB payloads using CRC32 and frame counts. The physical DAC output remains unverified. Host tests and ARM64 Rust build passed.

## Test hardware
- Tablet: Lenovo TB321FU (Legion Y700 line), **Android 15 (API 35)** as reported by the probe
- USB DAC: USB DAC, UAC 1.0 and 2.0
- Bluetooth/speaker: not a target for bit-perfect

## Done and verified
- **P0 complete on a real device.** CI builds the APK, it installs, and "Ping Rust" shows the hello line, `Stopped` and `Idle`. Kotlin to Rust and Rust to Kotlin both work.
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`, `dsp/` parametric EQ with AutoEq/APO import.
- 91 Rust unit tests pass; `cargo fmt` and `cargo clippy -D warnings` clean.

## Rate query result (verified on the device)
- Confirmed: control requests fail until the app claims the interface; with the "take over" button they work.
- The test DAC supports **44.1, 48, 88.2, 96, 176.4, 192, 352.8, 384, 705.6, 768 kHz** (fixed rates). Android hides 44.1 kHz and the rates above 384 kHz. Native 44.1 kHz bit-perfect playback therefore needs our own USB path.
- The DAC was left at 768 kHz when queried. After the takeover it re-appeared to Android with a new device id.
- Question for the owner: did normal sound to the DAC come back by itself after the takeover button, or only after unplugging and replugging?

## P1c-a result (verified on the device)
- The USB probe worked. The USB DAC is a UAC 2.0 DAC with four alt settings: 16, 24 and 32-bit PCM plus native DSD, async endpoint with feedback endpoint, host-writable clock, hardware volume on the left and right channels.
- `rust-core/src/usb/descriptors.rs` parses these descriptors, tested against the real captured bytes (`usb/fixtures/uac2.hex`). Shown on the device screen and matches (verified).

## P1a result (verified on the device)
- Android 15 lists the test DAC with 48/88.2/96/176.4/192/352.8/384 kHz at 16, 24 and 32 bit, stereo.
- **All formats have behavior DEFAULT; none are BIT_PERFECT.** The system bit-perfect mode (Tier A) is not offered for this DAC on this firmware. Tier B (our own USB path) is the way to bit-perfect here.
- Getting a bit-perfect label will therefore require P1c.

## First direct-USB test tone (verified on the device, with a defect)
- Verified: the clock accepted 44.1 kHz and 96 kHz, Dazzit took over the DAC, 3,200 transfers each were accepted with **zero packet errors**, and the DAC handed back to Android cleanly. **Native 44.1 kHz works.**
- Defect reported by the owner: a clean tone for the first 0.5 to 1 s, then static, in both formats (volume was safe). The tone generator is unit-tested (frequency, level, fades), so the cause is most likely on the streaming side: either no feedback from the DAC (it was paced at the exact nominal rate) or scheduling hiccups (Android thread not woken in time; this would not show as packet errors). The Rust library was also a slow debug build.
- This build: follows the DAC's **feedback endpoint**, 48 ms of queue instead of 16 ms, audio thread priority, an optimized release build, and new diagnostics in the report (build type, feedback values and the rate they imply, longest wait between completions, late completions). A diagnostic button turns feedback OFF to compare.

## Written and tested in Rust only (not yet run on the device)
- Feedback-driven pacing, feedback endpoint polling, release build. Mock-DAC tests cover feedback handling, clamping to the endpoint limit and statistics.
- Host checks passed on Rust 1.100.1 (formatting, Clippy, 99 tests and workspace build). USB volume rounding tests cover both sides of the midpoint. Hardware verification remains pending.

## Implemented Across Roadmap Phases
- **P1.5 DSP & Fidelity Chain:** Parametric EQ (`PeqScreen`), 10-band graphic EQ, Bass/Treble tone shelves, AutoEQ/APO import/export, device-pinned presets, headroom limiter guard, and TPDF dither (`DitherEngine`, `DspChain`, `DspRackComponents`) integrated with `FidelityEngine` (flat/disabled EQ preserves `BitPerfect` eligibility; non-flat EQ or dither forces `Processing`). Awaits live hardware & AutoEq export verification.
- **P2 Library UI, Motion & Adaptive Chrome:**
  - **Motion & Wave Sync:** Apple-calibrated easing (`AppleEase`, `AppleIceGlideEasing`, `iceGlideKeyframes`, global animation toggle + 0.4×–2.0× speed slider) and shared `XmbWaveState` clock syncing the startup `LaunchWave` splash into directional background ribbons (`XmbSilkWaveBackdrop`) during tab changes.
  - **Chrome, Startup Persistence & Concise UI:** Re-tap tab transition flicker removed; miniplayer reopen pill removed; active arrived navigation button morphs smoothly into a Music Player trigger; persistent `lastSettingsCategory`, `lastNavTab`, and customizable `StartupPageMode` (`Last Opened`, `Home`, `Library`, `Settings`); verbose setting subtitles and redundant Library UI adjective badges trimmed.
  - **Library Themes & Physics:** `Default`/Arcs (`RIGHT_ARC`, `LEFT_ARC`, `TOP_ARC`, `BOTTOM_ARC`, `POV_HORIZONTAL`, `POV_VERTICAL`), `Card Deck` (finger-tracked throw + top-anchored backward return), `Cluster` (uncapped sorted hex spiral with `Pinch Zoom` toggle, velocity coast, and viewport culling), `Door Flip` (`Continuous` vs `One Door` scroll toggle, corridor slam, camera shake), `3D Wall` (uncapped sorted grid, viewport culling, 4-way camera-follow skew with `0°` default), and `Cover Flow` — all with enlarged default card sizing, `Swipe Sensitivity` (`0.25×–1.80×`, `0.68×` default), independent art resolution, gradient treatments, and per-theme reset.
  - **Adaptive Layout & Controls:** Window-width classes (`DazzitAdaptive`), search + A-Z rails, expandable sub-track sheets, custom local playlists, synced Lyrics (`LyricsComponents`), and `PerformanceTelemetry`.
- **P3 Tier B USB Hardware & Control:** UAC2 descriptor parser, feedback-driven `usbdevfs` isochronous engine (`usbfs.rs`), `start_usb_pcm_stream` API (`api.rs`), wired `UsbPcmStreamSession` -> `UsbDirectPcmSink` live PCM path with automatic Android `AudioTrack` + user notice fallback when DAC lock fails, UAC2 Feature Unit volume/mute (`Uac2Control`), USB hot-plug monitor, live stream telemetry, same-format gapless continuity (`GaplessPolicy`), and USB launch policy toggle (`UsbPolicy`, disabled by default in `AndroidManifest.xml`).
- **P3.5 Native & DoP DSD:** Rust `dsd.rs` + `api/direct_dsd.rs` + `api/dsd_filter.rs` plus Kotlin `DsdContainerParser`, `DopPacker`, `DirectDsdOutput`, lazy `DsdFilter` initialization in `LocalAudioEngine.playDsdStream`, and conservative `Verification.ASSUMED` (`Processing`) status until live DSD hardware playback is verified.
- **P4.1 YouTube Music, Cache & Opus (`stream/`):** Guest browsing & optional OAuth flows (`Tube.kt`, `MusicLogin.kt` wired through `Streaming.kt` and `MainActivity.onCreate`/`onNewIntent` for browser PKCE + Play Services fallback), metadata matching (`Policy.kt`), range-based streaming (`ReadAhead.kt`, `RangeSource.kt`), disk cache with `Auto`/`Ahead`/`Full` modes (`SongCache.kt`), and `ArtworkLoader.resolveSongCacheCoverFile` preserving cover resolution across `.part-<id>` -> `<id>` atomic publish renames (`ArtworkCachePathTest`).

## Code Review Findings & Open Notes
1. **CI Unit Tests Wired (`.github/workflows/ci.yml`):** `./gradlew :app:testDebugUnitTest` runs on CI after `scripts/gen-bindings.sh`.
2. **Resolved Runtime/Path & Unit Test Gaps:** `UsbDirectPcmSink` is wired for Tier B live USB PCM with `AudioTrack` fallback notice; `DsdFilter` instantiates lazily only when software DSD decimation runs; `DirectDsd` remains conservatively `Verification.ASSUMED` until device confirmation; `ArtworkLoader` resolves `SongCache` artwork reliably after atomic publish; `Streaming.kt` & `MainActivity.kt` updated from removed `musicAccessToken` to `DazzitViewModel.musicLogin` (fixing `:app:compileDebugKotlin`); `DsdOutputMode.fromStoredName(null)` now falls back to `PCM_DECIMATE` matching `UserSettings`; and `DazzitCoreTests.libraryBehaviorAndDisplayDefaultsMatchSpec` now asserts `LibraryScrollMode.EXPONENTIAL.badge == null` matching the trimmed badge UI.
3. **Minor Docs & Modularity Maintenance:** `BRIEF.md` references `.github/workflows/android.yml` instead of `.github/workflows/ci.yml`. `DazzitViewModel.kt` and `SettingsScreen.kt` remain large and can be modularized incrementally alongside P5.

## Verified vs. Pending Checks
- **Verified in container:** `./gradlew :app:compileDebugKotlin --console=plain` shows zero Kotlin compiler errors outside the 4 Rust UniFFI-binding callers (`DirectDsdOutput.kt`, `LocalAudioEngine.kt`, `UsbDirectPcmSink.kt`, `DirectCheck.kt`), which require generated `uniffi.dazzit_core` bindings. All 5 Kotlin unit test files under `app/src/test/java/app/dazzit/player/` were audited against current `main` sources.
- **Assumed / Unverified in container:** Rust host checks (`scripts/check.sh`), UniFFI binding generation (`scripts/gen-bindings.sh`), and live Kotlin JVM test execution (`./gradlew :app:testDebugUnitTest`, including `DazzitCoreTests`, `ArtworkCachePathTest`, `UsbPolicyTest`, `ReadAheadTest`, and `StreamPolicyTest`) require `cargo`/`rustc` in CI/host toolchain. Physical Android + USB DAC verification remains pending for Tier B live PCM, `P3.5` DSD64 Native/DoP, and `P4.1` YT Music/Opus playback.

## Next steps
1. Run CI (`.github/workflows/ci.yml`) or host `scripts/check.sh` + `scripts/gen-bindings.sh` + `./gradlew :app:testDebugUnitTest` to compile generated UniFFI bindings and execute the updated unit test suite.
2. Verify `P3` live Tier B USB PCM + `AudioTrack` fallback notice, `P3.5` stereo DSD64 DSF/DFF Native & DoP, and `P4.1` (`docs/p4-playback.md`: YT Music guest/OAuth, Opus buffer report, `SongCache` complete-save cover behavior) on physical Android + USB DAC hardware; only promote `DirectDsd` verification after hardware confirmation, then proceed to **P5 (player-to-player BPA1 streaming)**.

## Expected for now
Live local PCM via Android `AudioTrack` fallback and `DirectDsd` (`Verification.ASSUMED`) report **Processing**; YouTube Music always reports **Lossy**.

## Decisions log
- 2026-12: Rate query confirmed the test DAC has 44.1 kHz and 705.6/768 kHz that Android hides. Streaming layer will be Rust over usbdevfs (Android's Java API has no isochronous support).
- 2026-12: P1a showed Tier A unavailable on the TB321FU + test DAC. Tier B promoted from P3 to P1c; Tier C engine (P1b) still comes first so audio plays.
- 2026-12: V3.4. DSP chain (P1.5) and DSD (P3.5) added. Clean-room policy: no decompiled or proprietary code.
- 2026-12: P1 split into P1a (probe real hardware first) and P1b (engine), so the riskiest assumption is tested before the engine is built.
- 2026-12: P2/P4.1 fixes & library polish: CI runs `:app:testDebugUnitTest`, Tier B `UsbDirectPcmSink` falls back gracefully to `AudioTrack`, `DirectDsd` stays conservative (`ASSUMED`) pending hardware tests, `LaunchWave` syncs into directional background waves, active nav button morphs into Player trigger with customizable startup page persistence, UI verbosity is trimmed, and all 6 Library UIs use uncapped sorted layouts (where spatial), enlarged defaults, lower swipe sensitivity, and icy settle curves.
