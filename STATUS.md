# Status

## v1.0.13-nightly.7 - Recap, Speed & Pitch, Iz Dazz It?, Pixel shell & Surfans fixes (nightly, code 122)

### Personal recap and playback controls

- Dazz Wazz It now has six chapters, a 24-hour listening dial, format and persona reveals, and a standalone finale poster. Added calendar year and monthly trend buckets. Limited periods merge daily counters and session history without showing lifetime rankings. Top-song preview uses exact local IDs and playback snapshots.
- Speed & Pitch is a default swipebar button after Equalizer. Saved custom layouts remain unchanged. Six pitch processor tests passed using synthetic inputs.
- Integrated debug APK built. All 383 Android unit tests and 153 Rust tests passed. Windows Clippy failures below remain. Device visuals, playback restoration and listening quality need hardware verification.

## Unreleased - Iz Dazz It?

- Added deterministic daily song selection, streak scoring, round history and multilingual title matching. The game launch skips the animated splash in Performance Mode.
- Integrated daily replay and best score, clue timeline, guess history and spoiler-free share. After lifecycle, contrast and compact layout fixes the debug APK built and all 371 Android tests passed. Device checks remain pending. Windows Clippy still reports the six existing unused-code errors listed below.
- Online quiz timers now wait for the selected track to report playback. Quiz exit cancels pending streams. Equal-width clue labels and a portable Latin script regex address compact screens and older Android compatibility. The debug build and unit suite passed again. Verify buffering and playback on hardware.
- Planned follow-ups are in [the upgrade backlog](docs/AGY-UPGRADE-PLAN.md). No backlog changes have been started.

## Unreleased - Surfans playback and shell updates

- Wired output picker now targets Android media port IDs and updates live local playback. Separate physical sockets require distinct ports exposed by firmware.
- Mixxit selects the existing transition path for supported lossless tracks and reserves shuffle candidates. Added pre-roll, stereo silence trim, decoder format updates and buffered handoff through the existing PCM writer. Requires two available decoders for overlap. Enable before starting a track. The phase pill follows active playback and overlap only.
- Added Pixel desktop chrome, stationary tab fades and a folding surface picker. Liquid Glass, Acrylic, Frosted, Prism, Material 3, Matte, Brushed metal and Y2K share theme colors. Surface effects off uses solid controls. Updated Obby contrast, system bars, theme defaults, volume and labels.
- Verification: debug APK built, 354 Android unit tests and 153 Rust tests passed. Windows scripts/check.sh stops at existing Clippy errors in local.rs, api.rs, dsd.rs and library.rs. Physical Surfans routing, silence, overlap, screen contrast and animation checks remain outstanding.


## v1.0.13-nightly.6 - Multi-PO DAP routing & Mixxit! fixes (nightly, code 121)

- **Multi-PO DAP routing (`DapDirectOutput.kt`):** On DAPs exposing multiple wired/line outputs (e.g. 3.5 mm SE + 4.4 mm / 2.5 mm balanced), `findPreferredInternalDapDevice` no longer pins `AudioTrack` to `firstOrNull()` (which locked output to 3.5 mm). It now returns `null` when `wiredOutputs.size > 1` so the DAP HAL routes to whichever physical phone out is active.
- **Mixxit! trailing silence & deck-2 format handling (`LocalAudioEngine.kt`):**
  - Added trailing-silence early advance fallback even when a second simultaneous `MediaCodec` decoder cannot open (`mixReady == null`) on single-codec DAPs.
  - Handled `MediaCodec.INFO_OUTPUT_FORMAT_CHANGED` in the Mixxit! deck-2 producer thread so sample rate / channel count changes rebuild `AutomixResampler` cleanly.

## v1.0.13-nightly.5 - Surfans F20 Pro Plus fixes (nightly, code 120)

- **Lyrics edition matching (`LyricsResolver.kt`):** Blocked the ±3s duration bypass (`allowTvSizeOverride`) when edition qualifiers differ (`rock`, `acoustic`, `live`, `remix`, `version`, `edit`, `demo`, `instrumental`, etc.), preventing mismatched studio cuts (e.g. `Ghost (Rock version) - muque`) from pulling shifted LRC timestamps.
- **Artwork fallback (`ArtworkLoader.kt`):** Added `MediaStore` fallback for `content://media/...` URIs (common on Android 8–10 DAPs like Surfans F20 Pro Plus): resolves sibling cover files via `_DATA` first, then falls back to `content://media/external/audio/albumart/<albumId>`.
- **Poweramp-style flat folders (`FolderFileManager.kt`):** Flattened `buildFolderLevel(...)` at root so every folder directly containing audio appears on one equal top-level layer regardless of subfolder nesting.

## v1.0.13-nightly.4 - Liquid Glass across Daxx and Obby (nightly, code 119)

- Added `app/src/main/java/app/dazzit/player/ui/hig/HigLiquidGlass.kt` with `LiquidGlassStyle` (`NavPill`, `MiniPlayer`, `Overlay`), `Modifier.higLiquidGlass(...)` (Haze frosted blur, curved inner luminance sheen, diagonal Fresnel specular rim), `LocalLiquidGlassEnabled`, and standalone API 33+ `LiquidGlassAgsl` refraction/dispersion shader source.
- Added a persisted **Liquid Glass** toggle (default on) under **Settings → Advanced** below Performance Mode (`SettingsRepository.liquidGlassEnabled`, `DazzitViewModel.setLiquidGlassEnabled`, `testTag = "liquid_glass_toggle"`). Turning it off drops blur, curved sheen, and Fresnel rim in favor of a flat translucent tint + hairline border.
- Wired Liquid Glass into both app shells: `ObbyShellChrome.kt` (floating nav pill, miniplayer bar, first-launch picker) and `StitchChrome.kt` (`StitchMiniplayerCard`, `StitchPrimaryNavBar`).
- Gated cleanly behind `LocalDeepPerformanceMode.current` and `LowEndChipsetProfile.disableHeavyBlur`.
- Documented Astra 6.3 upgrade path in `docs/LIQUID-GLASS-HANDOFF.md`.

## v1.0.13-nightly.3 - Fluid interface overhaul (nightly, code 118)

- Added Cluster physics (`ClusterPhysics.kt`), `ClusterLaunch.kt`, progressive swipe blur and layered depth (`HigDepth.kt`), `SliderFeedback.kt`, `BrowsePolish.kt`, and spring/haptic updates across Daxx and Obby controls and navigation.
- Fixed `ClusterPhysicsTest.cascadeFieldStaysAnchoredAtCenterAndTrailsOutwardThenSettles` where `maxLagPx = 120f` clamped all three spring bands on the first 16 ms step toward `200f`; now checks uncapped ordering with `240f` and verifies clamping at `120f`.
- Fixed Home `Dazz Wazzit!` clipping in `HomeScreen.kt` by sizing `heroCardHeight` against the actual feed `BoxWithConstraints` slot (`minOf(fullHeight * 0.65f, maxHeight * 0.94f)`), and removed the mismatched dark edge overlay from the Library tab row in `LibraryScreen.kt`.
- Verified: 344/344 Android unit tests pass, `DazzIt.-v1.0.13-nightly.3-armv8-Android8+.apk` rebuilt and reinstalled on `Medium_Phone_API_37.0` with zero crashes; updated Home and Library screenshots confirm both visual fixes. Verified `LocalDeepPerformanceMode` gates all new `nightly.3` blur, Haze, ambient tint, telemetry, and animation paths.
- Pending: debug OpenGL `gfxinfo` on emulator showed 61.30% janky frames (p50 57 ms, p90 77 ms) across tab switches; physical DAP/device playback, release-build frame pacing, and Cluster with real library tracks remain unverified.

## v1.0.13-nightly.2 - Cluster and layer motion (local build, code 117)

- Cluster uses viewport-relative edge taper, midpoint-anchored pinch zoom and elastic settling. The honeycomb layout and activation rules remain intact.
- Daxx and Obby share progressive background focus for player dismissal, sheets, dialogs and popovers. Android 12+ uses GPU blur. Older versions use dimming and scale. Reduced motion and deep performance modes bypass the effect.
- ARM64 APK built and signature verified. All 336 Android unit tests passed with one Gradle worker. Live device motion and GPU performance remain unverified.

## v1.0.13-nightly.1 - Lyrics, PEQ profiles and concert tuning (nightly, code 116)

- Settings > Audio > Equalizer now previews APO-compatible TXT and supported JSON filters, preserves quieter preamps, accounts for active tone controls, and saves profiles. Manage, export and link profiles under Saved profiles. Specific links take priority over output-type pins.
- Now Playing > More provides quick profile selection and Speed & Pitch. Shared tuning controls include six presets, custom A4, tempo lock, independent speed and varispeed.
- Lyrics now supports simultaneous original, romanized and translated text. Translation is opt-in via the lyrics language sheet or Settings > Player UI > Lyrics & Romanization. Google ML Kit downloads language models on Wi-Fi. Live model delivery and translation quality have not been device-tested.
- Nine selectable layouts include Paper and Nocturne. Restored persisted mini styles, side-by-side and minimal layouts. Updated multilingual line tracking, karaoke cues, reading controls, empty state and style previews.
- Android debug build passed 333 tests on Java 21. Verified ARM64 core packaging and APK signature. No emulator or hardware playback checks. Passive wired devices may share a jack identity and identical DACs may share a model identity. Windows Rust Clippy warnings from the previous build remain outside this change.

## v1.0.12-nightly.9: Navigation and segmented controls

- Daxx and Obby share a draw-time selection capsule with interruptible springs. Obby tabs have 44 dp targets. Daxx bar and rail icons respond without a delay.
- Segmented controls track drag deltas independently of frame updates, mirror RTL gestures and cancel to the latest selection.
- Debug APK built. Inspected Daxx Settings and Obby Library on the API 37 phone emulator. Compact hardware and tablet layouts were not verified.
- All 153 Rust tests passed. Clippy stopped scripts/check.sh on unused Rust code. Fixed the artwork cache prefix on Windows using File.separator. All 317 Android tests passed with Java 21 and one Gradle worker. Rebuilt the debug APK.

## v1.0.12-nightly.8: Fix `MixxIt!` Scrubbing, Electric-Fan Clicks, Handover Gap & Transient ReChord-Style Pill

- **Fixed scrub/seek killing `MixxIt!` (`LocalAudioEngine.kt`):** Called `resetAutomixState()` inside `if (seekTo != null)` *before* releasing `preloaded`, stopping `dazzit-automix-deck2` cleanly so scrubbing into the outro no longer destroys Deck 2's codec under a live background thread.
- **Fixed clicking / "electric fan" flutter (`LocalAudioEngine.kt`):** Removed the stateless per-buffer Hann `AutomixWsolaStretcher` call that reset its overlap window every audio buffer (causing periodic ~22–44 Hz amplitude dips/clicks). Transitions now blend cleanly through `AutomixResampler` + smooth biquad filters + equal-power gains.
- **Fixed audible playback gap on handoff (`LocalAudioEngine.kt`):** Drains every unread pre-decoded Deck 2 sample from `mixDeck2Buf` and `mixRingBuf` directly to `AudioTrack` right at handover instead of discarding ~450 ms of buffered audio.
- **Transient ReChord-style **`MixxIt!`** pill (`AutomixPhasePill.kt`, `AutomixEngine.kt`):** Renamed UI branding strictly to **`MixxIt!`** (case-sensitive). Pill is no longer persistent — appears only when analysing the next track, briefly on armed preview, inside the final `12 s` countdown / active transition phases, and briefly as **`Handed off`** (~2.6 s) before auto-hiding.

## v1.0.12-nightly.7: Fix `Mixxit!` Live Toggle Sync, Tier-A Bypass & Always-Visible Armed Pill

- **Fixed silent toggle bug (`DazzitViewModel.kt`):** Collected `DixxitMixStore.autoEnabledFlow` so toggling **Live Mixxit!** ON immediately updates `uiState.automixStatus.enabled`, runs BPM/Key/loudness profiling right away (instead of waiting until the next track), and populates the pill with `BPM → BPM · Key → Key`.
- **Fixed Tier-A Bit-Perfect silently skipping `Mixxit!` (`LocalAudioEngine.kt`):** Bypassed Tier-A direct write when `automixBridge.isEnabled()` is true so `Mixxit!` always executes in the float DSP path (fidelity status remains honest), and reset `lastAutomixReport = -1L` inside `resetAutomixState()`.
- **Always-visible Dynamic Island `Mixxit!` pill (`AutomixPhasePill.kt`):** Pill now stays visible whenever `Mixxit!` is enabled (`Mixxit! on` → `Analysing next` → `Mixxit! armed` → `Mix in Xs` → `Filter sweep` / `Clearing vocals` / `Swapping bass` / `Handing over`).

## v1.0.12-nightly.6: Optimization Checkpoint — Reusable ONNX Sessions & Zero-Alloc WSOLA Loop

- **`LocalOnnxRuntime.kt`:** Added `withSession(modelFile)` and `runOnSession(env, session, ...)` so multi-frame STFT and multi-segment ASR pipelines open the `.onnx` graph **once** per file instead of recreating `OrtSession` on every frame.
- **`VocalStemPreRenderer.kt`:** Reuses a single `OrtSession` across the entire 12 s outro and **latches the detected tensor mode** (`[1, 4, 512, 1]` spectrogram vs `[1, 2, 1024]` waveform vs fallback) on frame 0 instead of re-probing failing shapes on every frame.
- **`LocalAudioEngine.kt`:** Hoisted `AutomixWsolaStretcher` out of the hot PCM loop (cached per `(sampleRate, channels)`) to eliminate per-buffer heap allocations and GC churn during `Mixxit!` transitions.

## v1.0.12-nightly.5: Cached Vocal Stem Read-Back, MDX-Net STFT Adapter, Auto-Lyrics Log-Mel/CTC Decoder & Studio UI Cleanup

- **`Mixxit!` cached stem read-back (`VocalStemPreRenderer.kt`, `LocalAudioEngine.kt`):** Added `readCachedOutroStem(context, uri)` and wired it into `LocalAudioEngine` so pre-rendered instrumental `.stem` files blend directly during transitions (falling back cleanly to `AutomixVocalDucker` if missing/mismatched).
- **Complex FFT / STFT spectrogram adapter (`VocalStemPreRenderer.kt`):** Added iterative radix-2 Cooley-Tukey FFT/iFFT (`FFT_SIZE = 1024`, `512` bins) feeding MDX-Net / UVR `[1, 4, 512, 1]` complex spectrogram tensors into `LocalOnnxRuntime`, with `[1, 2, 1024]` waveform and Mid-band attenuation fallbacks.
- **Auto-Lyrics 80-bin log-Mel + ONNX CTC greedy decoder (`AutoLyricsPipeline.kt`):** Decodes mono 16 kHz audio, extracts `[1, T, 80]` log-Mel spectrogram frames per VAD segment, runs CTC greedy argmax decoding with optional sibling `tokens.txt` vocabulary (falling back cleanly to VAD-timed `♪` markers when unavailable), and tags output **`[by:DazzIt-AutoLyrics-v1]`**.
- **Player UI Studio cleanup (`PlayerUiStudioScreen.kt`):** Removed all 6 duplicated per-deck `* UI Sounds` rows (keeping global `Player UI Sounds (Master)`).

## v1.0.12-nightly.4: End-to-End ONNX Vocal Stem Pre-Renderer, Auto-Lyrics VAD Pipeline, `Mixxit!` Beat-Phase Snapping & Cached-Stream Mixing

- **Vocal stem pre-renderer (`VocalStemPreRenderer.kt`, `DazzitViewModel.kt`):** Background Hann-windowed STFT pre-renderer for the trailing 12 s outro window using `LocalOnnxRuntime.runFloatModel` when a compatible `.onnx` vocal model is installed (clean Mid-band attenuation fallback otherwise), stored in the 48 MB LRU `cacheDir/vocal_stems/` cache.
- **Auto-Lyrics last-resort pipeline (`AutoLyricsPipeline.kt`, `DazzitViewModel.kt`):** Decodes local tracks, runs 100 ms RMS voice-activity segmentation, verifies installed ONNX speech packs via `LocalOnnxRuntime`, tags output with **`[by:DazzIt-AutoLyrics-v1]`**, caches `.lrc`, and fires strictly **last** in `DazzitViewModel` only when local `.lrc`, embedded tags, and all online providers return `null`.
- **`Mixxit!` beat-phase snapping & cached streams (`AutomixEngine.kt`, `DazzitViewModel.kt`):** Computed `firstBeatOffsetMs` by folding onset flux modulo beat period and added `snapToNearestBeatMs(...)` so `mixStartMs` snaps onto the nearest musical beat. Enabled `Mixxit!` & gapless bridging on **cached** streaming tracks (`track.uri != null`) as well as local files.

## v1.0.12-nightly.3: Shared ONNX Runtime, Spotify→YT Video Fallback, `Mixxit!` WSOLA & Direct USB Gain Reset, Studio Dedupe

- **Shared ONNX Runtime (`app/build.gradle.kts`, `LocalOnnxRuntime.kt`, `VocalStemPackStore.kt`, `SmartLyricSyncSettingsCard.kt`):** Linked `com.microsoft.onnxruntime:onnxruntime-android:1.20.0` behind one shared background helper (`inspectModel`, `runFloatModel`) powering **`Mixxit!` ML Vocal Clearing**, **`Smart Lyric Sync`**, and **`Auto-Lyrics`** (models stay downloaded on demand).
- **YouTube video/audio upload fallback (`Tube.kt`):** Added `ServiceList.YouTube.getSearchExtractor` fallback inside `searchCatalogueRanked` whenever InnerTube YouTube Music returns empty, unlocking more playable tracks in Spotify playlists and search.
- **`Mixxit!` v2 (`AutomixEngine.kt`, `LocalAudioEngine.kt`):** Added clean-room **`AutomixWsolaStretcher`** pitch-preserving overlap-add time-stretcher (engaged on full-tier devices when `|song2TempoRatio - 1| > 1.5%`, skipped on weak DAPs / after underrun) and `firstBeatOffsetMs` field on `TrackMixProfile`. Reset `currentSmoothedGain` cleanly during Direct USB → Android `AudioTrack` fallback for smooth volume handoff.
- **Player UI Studio cleanup (`PlayerUiStudioScreen.kt`):** Removed duplicated global **`Show Codec Badge`** row (already lives in **Settings → Player UI**).

## v1.0.12-nightly.2: Auto-Lyrics Tag-Aware Local-First Resolution

- **`LyricsResolver.kt`:** Confirmed lookup order is **already strict local-first** (1. custom LRC override → 2. sibling `.elrc`/`.lrc`/`.ttml`/`.srt`/`.vtt`/`.txt` → 3. embedded tags → 4. cached online → 5. live online waterfall). Updated `resolveForTrack` so any local `.lrc` tagged with **`[by:DazzIt-AutoLyrics-v1]`** yields to real local/embedded or real online lyrics whenever available.

## v1.0.12-nightly.1: Auto-Lyrics `.lrc` Marker Tag (`[by:DazzIt-AutoLyrics-v1]`)

- **Patch roll (`AGENTS.md` scheme):** Rolled `v1.0.11-nightly.9` → **`v1.0.12-nightly.1`** (`versionCode = 107`).
- **`SmartLyricSyncManager.kt`:** Added `AUTO_LYRICS_LRC_TAG` (`[by:DazzIt-AutoLyrics-v1]`), `tagAutoGeneratedLrc(lrcBody, modelId)`, and `isAutoGeneratedLrc(rawLrc)` so generated/embedded fallback lyrics are cleanly distinguishable and can be replaced whenever real plain or synced lyrics are discovered later.

## v1.0.11-nightly.9: `Auto-Lyrics` (Last-Resort Fallback) Inside Smart Lyric Sync Download Manager

- **`SmartLyricSyncSettingsCard.kt` & `SettingsSearchIndex.kt`:** Added **`Auto-Lyrics (Last-Resort Fallback)`** toggle inside **Settings → Player UI → Lyrics → Smart Lyric Sync**, reusing the existing Whisper / SenseVoice / Silero VAD model download manager (and noting optional vocal stem pack reuse). Strictly scoped as the very last fallback after local `.lrc`, embedded tags, and all online lyric providers fail. Indexed in Settings search (`"autolyrics"`, `"whisper"`, `"transcribe"`). Native `onnxruntime`/`whisper.cpp` inference binary remains pending.

## v1.0.11-nightly.8: Optional On-Demand ML Vocal Clearing Pack Manager (0 MB APK Overhead)

- **`VocalStemPackStore.kt` & `DixxitMixerSheet.kt`:** Added **ML Vocal Clearing (Optional Pack)** toggle, HTTPS `.onnx` model pack downloader (with SHA-256 verification and size readout into `filesDir/vocal_models/`), removal button, and 48 MB rolling stem cache helper (`cacheDir/vocal_stems/`) right inside **Settings → Player UI → Mixxit!** below **Skip fading silences**. Keeps base APK overhead at **0 MB** and cleanly falls back to Mid-band vocal ducking until an ONNX runtime/model pack is installed.

## v1.0.11-nightly.7: Bundle B — `Stan Shelf`, `Source Packs` & Hardware Volume Key Fix

- **`Stan Shelf` — Favorite Local Artists (`StanShelfStore.kt`, `StanShelfRow.kt`, `LibraryScreen.kt`, `BackupBundleCodec.kt`, `DazzitViewModel.kt`):** Added offline pinned local-artist shelf at the top of **Library → Artists** with one-tap `★` pinning/unpinning, circular artwork, and track count. Included in portable JSON backups (`pinnedArtistsJson` under `BackupSection.APP_DATA`).
- **`Source Packs` (`AddonSourceManager.kt`, `Streaming.kt`):** Added `dazzit-pack://<base64url>` share code encoder and bulk importer (supports share codes or newline/comma/space-separated URLs) with **Copy Source Pack** and **Import Pack** buttons inside **Settings → Streaming → Web Modules**.
- **Hardware volume key fix inside sheets (`MainActivity.kt`):** Removed the overly strict `hasWindowFocus()` gate on `CustomVolumeHud` key interception so hardware volume buttons keep driving the full-bleed Apple Control Center volume capsule while browsing and inside in-window sheets.

## v1.0.11-nightly.6: Axis-Locked Vertical Volume Drag on Dazzle Seekbar (All-Deck Parity)

- **`AppleMusicNowPlayingScreen.kt` (Dazzle):** Added axis-locked vertical volume drag over the seekbar (`PointerEventPass.Initial`) displaying the full-bleed `CustomVolumeHudOverlay` capsule while ignoring horizontal drift once locked into volume.
- **Verified parity across all other player UIs:** `XmbNowPlayingScreen` (Default), `CoverFlowNowPlayingScreen`, and `AnalogPlayerChrome` (`dazu!`, `dazhu!`, Cassette, Vinyl, CD Player, CD Tray) all share `InteractiveWaveformSeekbar`, which already received axis-locked vertical volume drag in `v1.0.11-nightly.5`.

## v1.0.11-nightly.5: Axis-Lock Seekbar Volume Gestures Against Horizontal Drift

- **`NowPlayingComponents.kt` (`seekbar_zone_centered`, `seekbar_zone_linear`):** Locked drag axis (`horizontal = seek`, `vertical = volume`) after `8 px` of accumulated movement for the entire gesture, and only invoked `onSeekScrubEnd` when releasing a seek drag. Slight horizontal wobble while sliding volume vertically never moves the seekbar.

## v1.0.11-nightly.4: Apple Control Center Full-Bleed Volume Capsule

- **`CustomVolumeHudOverlay.kt`:** Rebuilt the in-app volume pill as a full-bleed Apple Control Center-style capsule (`56×176.dp`, `22.dp` continuous corner radius, dark translucent obsidian backing with subtle specular rim). The pure-white fill spans edge-to-edge across the entire pill width and fills 100% of the capsule at max volume, with spring-smoothed animation and automatic dark/light contrast flip on the percentage label.

## v1.0.11-nightly.3: Enable Drag-Only Volume Sliders by Default

- **`AudioUiEnhancementPrefs.kt`:** Changed `dragOnlyVolumeSliders` default from `false` to `true` (data class default and `SharedPreferences` fallback) so stray taps never spike volume on fresh installs or unset preferences.

## v1.0.11-nightly.2: Reindexed Ranked Settings Search Engine

- **Replaced giant bucket-based search with ranked multi-token search (`SettingsSearchIndex.kt`, `SettingsScreen.kt`):** ~360 lines fewer in `SettingsScreen.kt`. Uses strict AND matching across multi-word queries, weighted exact/prefix/title/keyword/subtitle scoring, relative-score noise elimination (`>= 42%` of top score), and direct jumps to the exact setting category or action (`Mixxit!`, `Player UI Studio`, `USB DAC Probe`, `Add & Scan`).
- **Indexed missing settings:** Added `Mixxit!` (plus aliases `automix`, `dixxit`, `camelot`, `bpm`, `bass swap`), `Custom Volume HUD (Replace System Popup)` (plus `volume bar`, `volume pill`, `volume popup`), `Drag-Only Volume Sliders`, `Seekbar Volume Drag Distance`, `Fit Artwork (No Crop)`, `EasyEQ & Compressor`, `Seamless Quality Upgrade`, `Backup & Restore`, and `App Updates`.

## v1.0.11-nightly.1: Dynamic Island `Mixxit!` & Volume Pills + All-Deck Pill Coverage

- **Patch roll (`AGENTS.md` scheme):** Rolled `v1.0.10-nightly.9` → **`v1.0.11-nightly.1`** (`versionCode = 98`).
- **Apple Dynamic Island-style `Mixxit!` capsule (`AutomixPhasePill.kt`, `AutomixEngine.kt`, `LocalAudioEngine.kt`):** Redesigned from a small Material-outlined chip into a larger, obsidian specular-rimmed morphing capsule (`44.dp` min height, spring `animateContentSize`, `AnimatedContent` text morphs) with a new pre-mix **`Mixxit! ready` / `Mix in Xs`** countdown state showing live `BPM → BPM · Key → Key`.
- **All-deck pill coverage (`AppleMusicNowPlayingScreen.kt`, `AnalogPlayerChrome.kt`):** Added `AutomixPhasePill` to `AppleMusicNowPlayingScreen` (Dazzle) and `AnalogPlayerChrome` (Cassette/Vinyl/CD) alongside `XmbNowPlayingScreen` and `CoverFlowNowPlayingScreen`.
- **Dynamic Island-style Volume HUD (`CustomVolumeHudOverlay.kt`):** Widened to `60.dp` obsidian capsule with subtle specular white rim and crisp white `14.dp` bar (replacing the Material tinted border). Note: toggle **Custom Volume HUD** ON in Settings (`customVolumeHudEnabled` defaults to `false`).

## v1.0.10-nightly.9: `Mixxit!` Fade-Out & Leading Silence Skipping + Track-Start Analysis Fix

- **Trailing fade-out & leading silence trimming (`LocalAudioEngine.kt`, `DixxitMixStore.kt`, `DixxitMixerSheet.kt`):** Added **`Skip fading silences`** toggle (ON by default when Live Mixxit! is enabled). Preloads Deck 2 `28 s` early, monitors live outgoing RMS in the final `28 s` and triggers Mixxit! immediately when audio stays below `~-34 dBFS` for `380 ms` (instead of waiting through dead fade-out tails), and skips up to `6 s` of near-zero leading silence on Deck 2 before mixing.
- **Fixed first-track BPM/Key analysis (`DazzitViewModel.kt`):** Called `scheduleAutomixBpmAnalysis(track)` on normal track starts (`selectTrackAndPlay`), not only after gapless transitions.
- **Fixed Mixxit! preload gate (`LocalAudioEngine.kt`):** Allowed `maybePreloadNext()`, early preload, and handover whenever `gaplessEnabled || automixEnabled` (even if gapless is toggled off).

## v1.0.10-nightly.8: `Mixxit!` (Auto Mode, Camelot Harmonic Key, Loudness Match, Smart Queue Order) & `Curtain Call` (Stop After Track)

- **Renamed Automix → `Mixxit!` (`DixxitMixerSheet.kt`, `SettingsScreen.kt`, `AutomixPhasePill.kt`):** Added **Auto transition style**, **Loudness matching** (±6 dB RMS level-matching inside `LocalAudioEngine.kt` / `AutomixEngine.kt`), and **Smart queue order** toggles plus detected `BPM · Key` readout right inside **Settings → Player UI → Mixxit!**.
- **Clean-room Camelot harmonic key detection (`AutomixEngine.kt`):** Single-pass Goertzel-style 12-bin chroma + Krumhansl-Schmuckler major/minor profiles cached per URI (`TrackMixProfile(bpm, key, rmsDb)`). Auto mode selects `Club Bass Swap` / `Smooth Blend` / `Filter Ride` / `Echo Drop` from Camelot wheel distance and BPM gap. `AutomixPhasePill` now shows `Mixxit! · 122 → 128 BPM · 8A → 8A`.
- **Harmonic queue sorting (`DazzitViewModel.kt`, `NowPlayingComponents.kt`):** Added **`Match`** button in the `Up Next` sheet header (`sortUpNextByAutomixHarmony()`) ordering queued tracks by BPM proximity & Camelot compatibility.
- **`Curtain Call` — Stop after this track (`DazzitUiState.kt`, `DazzitViewModel.kt`, `NowPlayingComponents.kt`, `NowPlayingDeckHost.kt`):** Added stop-marker button on every `Up Next` queue row across all player decks (via `LocalToggleStopAfterTrack`). Stops cleanly in both `onTrackFinished()` and `gaplessBridge.peekNextCandidate(...)` so Automix/gapless never runs past the armed track.
- **Surfans `"Later" (Rock ver.)` investigation (`checked`):** Pulled the first 2 MB of `/storage/38FC-CF19/Music/That Vibe/Later.flac` via `adb` and confirmed it contains only `STREAMINFO (0)`, `PADDING (1)`, and `VORBIS_COMMENT (4)` — **no embedded FLAC `PICTURE` block (`type=6`)** on the Surfans copy.

## v1.0.10-nightly.7: Cross-Sample-Rate Automix, Background Deck 2 Thread, Mid-Channel Vocal Ducking, Resonant Sweep & Echo Tail

- **Dedicated Deck 2 producer thread & ring buffer (`AutomixEngine.kt`, `LocalAudioEngine.kt`):** Decoupled Deck 2 `MediaCodec` decoding into a low-priority daemon thread (`dazzit-automix-deck2`) feeding a pre-allocated ~450 ms `AutomixRingBuffer`, preventing audio thread stalls and GC spikes.
- **Cross-sample-rate & mono/stereo Automix (`AutomixResampler`):** Allows Automix preloading across mismatched sample rates (`44.1 kHz → 96 kHz`), channels, and PCM encodings using 4-point Hermite cubic interpolation on phones/tablets and linear interpolation on weak DAPs (`LowEndChipsetProfile.isWeakChipset`). Tracks exact consumed source frames so handover resumes Track 2 seamlessly at its true native sample rate.
- **Upgraded DJ FX & live underrun circuit-breaker:** Added Mid-channel vocal pocket ducking (`AutomixVocalDucker`, 300 Hz–3.5 kHz, <1% CPU), resonant LPF sweep (`Q = 1.85` on full tier, `0.7071` on weak DAPs), beat-synced stereo `AutomixEchoTail` on `ECHO_DROP`, **`"Clearing vocals"`** phase pill state, and automatic FX shedding if `AudioTrack.underrunCount` increments mid-transition.

## v1.0.10-nightly.6: Live `Dixxit! Automix` Dual-Deck Engine, BPM Analyzer, Surfans Album Art Refresh & `BesLoudness ON` Notice

- **Live `Dixxit! Automix` dual-deck engine (`AutomixEngine.kt`, `LocalAudioEngine.kt`, `DixxitMixStore.kt`, `DazzitViewModel.kt`):** Wired real-time dual-decoder PCM crossfade with stereo 2-pole Butterworth **bass swap** (~180 Hz HPF), **swept low-pass filter sweep**, equal-power gains + soft `tanh` headroom limiting, and zero-restart handoff into the existing gapless preload loop (never alters Bit-Perfect USB exclusive mode). Added global **`Live Automix`** `HigToggleRow` inside `DixxitMixerSheet.kt`.
- **Clean-room BPM analyzer & phase pill (`AutomixEngine.kt`, `AutomixPhasePill.kt`, `XmbNowPlayingScreen.kt`, `CoverFlowNowPlayingScreen.kt`):** Estimates track BPM via onset-flux autocorrelation on `Dispatchers.IO` (cached per URI) and renders a live Apple-style transition pill (`Filter sweep` / `Swapping bass` / `Handing over` + `BPM → BPM`) over Now Playing.
- **Surfans local album art refresh (`EmbeddedArtCache.kt`, `StitchChrome.kt`, `DazzitViewModel.kt`):** Verified on Surfans F20 Pro+ (`6B7ED8EA3409455`) that several SD card FLACs (`NIGHT DANCER`, `BIRIKEN`) have no embedded FLAC `PICTURE` block or sibling `cover.jpg` and previously stopped enriching at `take(40)`. Raised auto-enrich cap to `take(250)` and added `EmbeddedArtCache.revision` so newly downloaded online auto-cached covers appear immediately in Compose.
- **Audio Pipeline readout (`XmbAudioPipeline.kt`):** Displays **`BesLoudness ON`** when `persist.vendor.audiohal.besloudness_state = 1` on `ES9018` DAPs, and shows **`Automix On`** dynamically when Live Automix is enabled.

## v1.0.10-nightly.5: Fix `dazu!` Hit Sounds Unexpectedly Enabled, Surfans `ES9018 HW vol` Pipeline Readout & Volume Sync

- **Fixed `dazu!` hit sounds playing when switch was OFF (`PlayerUiConfig.kt`, `DazuOsuVisualizerScreen.kt`):** Moved `DazuFeedbackSoundMode.OFF` to ordinal `0` (previously `BOTH`), gated `playHitSound` and `playMissSound` on `cfg.hitSoundsEnabled`, and skipped allocating `ToneGenerator` when hit sounds are off (battery win too).
- **Fixed Surfans `ES9018 HW vol` in Audio Pipeline (`XmbAudioPipeline.kt`):** Moved `es9018HwVol` detection above Processing calculation so hardware-volume DAPs show **`ES9018 HW vol <n>`** instead of falsely showing amber `Volume 25%`.
- **Synced `localEngine.setVolume(vol01)` in `DazzitViewModel.syncSystemStreamVolume()`.**

## v1.0.10-nightly.4: `Iz Dazz It?` Zero-Silence Audible Start Detection for Local Previews

- **`IzDazzItGameScreen.kt`:** Added `findFirstAudibleOffsetMs` (`MediaExtractor` + `MediaCodec`, scans up to `12 s` from `0:00` or `30%` hook until peak amplitude ≥ `-36 dBFS`, cached per `uri|start` for instant replay) so `0.01s` / `0.1s` local snippets never begin on dead silence.

## v1.0.10-nightly.3: `Iz Dazz It?` 10-Second Buffering Auto-Reroll Watchdog & Hide `Start/Preview` on Online 30s Clips

- **`IzDazzItGameScreen.kt`:** Keeps remaining fetched songs in `reservePool`. If a track buffers `> 10 s` without preparing, cancels/releases the stalled `MediaPlayer` and swaps in a unique replacement guaranteed not to match any `title|artist` in the current 5-song game.
- **Hidden `Start / Preview` pill on online 30s preview URLs:** Only displayed on local full-length tracks where seeking between `0:00` and `30%` actually changes playback.

## v1.0.10-nightly.2: Reference-Inspired OLED Home Redesign & `Iz Dazz It?` Thumb-Zone Mode List

- **Reference-inspired Home Page shelves (`HomeReferenceShelves.kt`, `Streaming.kt`):** Added pure-OLED `Geist Sans` shelves matching the user's 3 reference screenshots: **`Recents`** 4-row horizontal paging grid, hairline **`Explore` / `Radio`** quick-nav rows, original vector geometric **`Find Your Mood`** cards (`Energy`, `Relax`, `Feeling Blue`, `Feel Good`), **`Listen again`** 4-row shelf, and **`Forgotten favorites`** square carousel — all wired to live tracks/radio/overflow menus and preserving the `Iz Dazz It?` long-press logo trigger.
- **`Iz Dazz It?` thumb-reach mode picker (`IzDazzItGameScreen.kt`):** Moved the mode list down to mid-screen (`top = 180.dp` on phones/tablets, `12.dp` compact fallback) and placed the **`×` Close** button directly above the mode list row for effortless one-handed reachability.

## v1.0.10-nightly.1: `Geist Sans` + `Geist Mono`, Poweramp Flat Folder Hierarchy, 3-Line Drilldown Header & One UI Half-Screen Folders

- **Patch Roll (`AGENTS.md` scheme):** Rolled `v1.0.9-nightly.9` → **`v1.0.10-nightly.1`** (`versionCode = 89`).
- **Official SIL OFL `Geist Sans` + `Geist Mono` (`app/src/main/res/font/geist.ttf`, `geist_mono.ttf`, `Theme.kt`):** Remapped `InterFontFamily` → `R.font.geist` and `SourceCodeProFontFamily` → `R.font.geist_mono` so every screen, `DazzitTypography`, `HigType`, `MonoMdStyle`, and `MonoSmStyle` inherit Geist seamlessly.
- **Poweramp-style flat equal Folder Hierarchy (`StitchChrome.kt`):** Decodes SAF/URI paths cleanly so every nested folder with audio appears as its own equal folder entry displaying its real folder name, directory path, song count, and total playback time.
- **3-line Album / Folder / Playlist drilldown header (`LibraryScreen.kt`):** Shows bold **Title**, non-bold **Directory / Subtitle**, and smaller non-bold **`X songs · Y:ZZ` total playback time**.
- **One UI half-screen thumb-reach Folders list (`FolderFileManager.kt`):** Begins at `maxHeight * 0.36f` on phones/tablets and degrades safely to `6.dp` on `480×640` DAPs.
- **4× parallel HTTP `Range:` APK updater (`InAppApkInstaller.kt`):** Resolves the GitHub CDN redirect once and downloads 4 parallel chunk slices into a pre-allocated `RandomAccessFile` (matching ~5s update speeds) with automatic single-stream fallback.

## v1.0.9-nightly.9: Online Artwork `coverUrl` Fallback Across All Views, Playlist Missing-Track Cards, `Stack|Freeform` Edit Layout & Live `EasyEQ`/`Speaker EQ` DSP

- **Fixed blank artwork on available online/streamed songs (`StitchChrome.kt`, `LibraryCardVisuals.kt`, `LibraryArcViews.kt`, `LibrarySpatialViews.kt`, `LibraryWall3DView.kt`, `CoverFlowCarousel.kt`, `XmbNowPlayingScreen.kt`):** Added `coverUrl: String = ""` with Coil `AsyncImage(upgradeYouTubeArtworkUrl(coverUrl))` fallback whenever embedded local art is `null` and `!isUnavailable`.
- **Synced online playlist missing-track cards (`UnavailableTracksStore.kt`, `DazzitViewModel.kt`, `LibraryScreen.kt`):** Dead streams are checked against local library + enabled addon sources before marking unavailable, excluded from `queue`/`upNextQueue`, and shown inside synced playlist drilldown cards with `?` artwork (`MissingTrackArtwork`) and `"Missing from all fetched sources"`.
- **Unified `Stack | Freeform` Edit Layout across all 7 music Player UIs (`FreeformLayoutPrefs.kt`, `FreeformLayoutOverlay.kt`, `PlayerDeckFrame.kt`, `AnalogPlayerChrome.kt`, `AppleMusicNowPlayingScreen.kt`, `SettingsScreen.kt`, `PlayerUiStudioScreen.kt`):** Ordered stack + normalized `(x%, y%)` floating windows, centered artwork, pinch-to-resize, 1:1 drag tracking, theme-colored guide lines, generous 200-step Undo/Redo with Apple-smooth `higSmoothSpring` glide animation, `Apply`/`Done` unsaved prompt, and moved `Edit Layout` into Player UI Settings & Studio.
- **Live `EasyEQ` & `Speaker EQ` DSP (`DspChain.kt`, `PlaybackDsp.kt`, `PcmEffects.kt`, `EasyEqTab.kt`, `DazzitViewModel.kt`):** Wired live biquad filters + headroom limiting for all `EasyEQ` moods/sliders and `Speaker EQ` PEQ/GEQ bands, added a **real stereo-linked single-band soft compressor/limiter** (`PcmEffects.kt`: `OFF` / `LIGHT` `-14 dBFS 2.5:1` / `NIGHT` `-22 dBFS 4.0:1` + `tanh` soft-clip ceiling above `0.92f`), and removed the unwired `IR Convolver` slot so every visible control in `EasyEQ` is 100% live.
- **Surfans F20 Pro+ fix (`XmbNowPlayingScreen.kt`, `AnalogPlayerChrome.kt`):** Shifted `PlayerNavTargetButton` (Home) `56.dp` clear of `PlayerMinimizeButton` so it sits beside the close button instead of behind it.
- **`Iz Dazz It?` SongSpot-accurate overhaul (`IzDazzItGameScreen.kt`):** Local `file://`/`content://` tracks now play through direct `MediaPlayer.prepareAsync()` with `OnPreparedListener`-anchored `System.nanoTime()` hard cutoff (fixes local snippets running past limit & bleeding into main player). Steps updated to **`0.01s / 0.1s / 1s / 3s / 5s / 10s`** with proportional timeline segments; **Skip** continues from where the previous slice ended while **Play** restarts from `0:00`. Removed the **Hint** button and expanded Public Song DB to **40 queries × 3 random seeds × 50 results** (~100+ tracks/session).

## v1.0.9-nightly.8: Intuitive "Edit Layout" Customization Across All Music Player UIs

- **Per-style `FreeformLayoutPrefs.kt`:** Stores independent drag offsets, scale (`0.65×–1.35×`), collapse/hide flags, and presets (`Default`, `Compact`, `Minimal`, plus custom user-saved presets) keyed by `PlayerUiStyle.name` in `dazzit_freeform_layout_prefs` (with legacy single-style migration).
- **Shared `FreeformDeckEditHost` (`FreeformLayoutOverlay.kt`, `NowPlayingDeckHost.kt`):** Wired across all 7 music Player UIs (`Default`, `Dazzle`, `Cover Flow`, `Cassette Tape`, `Vinyl Turntable`, `CD Player`, `CD Tray`), adding a subtle top-left customize pill when idle and subtle gridlines + bright yellow vertical center-snap guide + floating dark OLED HIG toolbar (`Save`, `Reset`, `Done`, preset pills) when editing. Leaves `dazu!` and `dazhu` rhythm games untouched.
- **Draggable modules (`XmbNowPlayingScreen.kt`, `CoverFlowNowPlayingScreen.kt`):** Wrapped `Cover / Stage`, `Title & Artist`, `Tools Dock`, `Progress Bar`, and `Controls` in `FreeformEditableModule` for 1-finger drag, haptic center-snap, resize (`−`/`+`), collapse, and hide controls.
- **Skipped `LyricsWindowHost` swap:** `CanvasLyricsStage` already renders richer viewports (`CINEMA`, `KARAOKE_STAGE`, `MINIMAL_SINGLE_LINE`, `APPLE_MUSIC_SIDE_BY_SIDE`, `SPOTIFY`, `YOUTUBE_MUSIC`) with romanization, `lyricsBehavior`, and auto-scroll yield/resume, so swapping to the simpler `LyricsWindowHost` would have regressed existing behavior.

## v1.0.9-nightly.7: Fix `SpotifyPlaylistSyncCard` Compile Errors, Add `DESIGN.md` & Anti-Slop Token Polish

- **Fixed `StorageAndSyncSettingsCards.kt` CI error (`51738875143`):** Replaced `vm.spotifyLogin` → `vm.spotify` and `Surface` → `androidx.compose.material3.Surface`.
- **Added unified `DESIGN.md` (repo root):** Apple HIG + Material Design 3 adaptive tokens (`HigSpacing`, `HigRadius`, `HigType`, `DazzitAdaptiveMetrics`), top-right badge hierarchy, visual inspection checklist, and distilled Anti-Slop / Self-Review rules.
- **Token polish pass (`EasyEqTab.kt`, `SpeakerAutoEqCard.kt`, `IzDazzItGameScreen.kt`):** Unified `ContinuousRoundedShape(HigRadius.*)`, `higHairline()`, `HigSpacing`, and single-primary-CTA hierarchy (`Filled` paired with `Tinted` / `Gray`).

## v1.0.9-nightly.6: Fix `Local` Library Filter Being Wiped by `HomeFeedMode.ONLINE` & Add Spotify Sync Card

- **Fixed `Local` Library showing 0 tracks after scanning (`StitchChrome.kt`):** Explicit Library source pills (**Local / YouTube / Spotify**) now override `HomeFeedMode` instead of filtering *after* `HomeFeedMode.ONLINE` discarded all local files. Local tracks (`file://` / `content://` or `videoId == null`) now always appear in **Local** and play locally instead of falling back to streamed `OPUS` copies.
- **Added `SpotifyPlaylistSyncCard` (`StorageAndSyncSettingsCards.kt`, `Streaming.kt`):** Mirrors the YouTube Music Playlist Sync card directly below it with **Import**, **Auto-Sync** toggle (`spotifyAutoSyncPlaylists`), and honest `Export (Soon)` status.

## v1.0.9-nightly.5: Wire `AlbumTagEditorSheet`, `ArtistDiscographySheet`, `Iz Dazz It?` Grade Badge & Fix `EasyEqTab`

- **Fixed `EasyEqTab.kt` CI error (`51737445452`):** Added `@OptIn(ExperimentalMaterial3Api::class)`.
- **Wired `AlbumTagEditorSheet` (`AlbumDetailScreen.kt`):** Added top-right **Edit Tags** icon button launching non-destructive album tag overrides.
- **Wired `ArtistDiscographySheet` (`ArtistDetailScreen.kt`):** Added **Discography** pill button in the action bar launching All Songs / Discography / Other Versions.
- **Wired `Iz Dazz It?` Grade into Friend Leaderboards (`LeaderboardPackCodec.kt`, `DazzWazzitLeaderboardTab.kt`):** Added optional `izDazzItGrade` field and displays your `IZ <Grade>` (`S+`–`D`) badge beside `YOU` on the Leaderboard tab.

## v1.0.9-nightly.4: New `EasyEQ` First Tab, `DazzU` Wired Live & ViPER-Inspired Clean-Room Controls

- **New `EasyEQ` pill tab (`EasyEqPrefs.kt`, `EasyEqTab.kt`, `PeqScreen.kt`):** Added as the **first tab** right before **`Graphic EQ`** in the Equalizer/DSP screen. Includes:
  - **Wired `DazzU · Find My Target Graph`** (`DazzUSoundProfileScreen` previously existed in the repo without any navigation route — now launched directly from `EasyEQ` and imports saved profiles cleanly via `onImportText`).
  - **Per-Device Output Profiles** (`Auto-Switch by Output` toggle + **Speaker / Wired / Bluetooth** route profiles persisted in `dazzit_easy_eq_prefs`).
  - **7 One-Tap Consumer Sound Moods** (`Balanced`, `Bass Punch`, `Vocal Focus`, `Warm & Smooth`, `Bright & Airy`, `Late Night`, `Podcast / Clear`).
  - **4 Simple Tuning Sliders** (`Bass Depth`, `Clarity & Air`, `Room & Width`, `Smooth Loudness`).
  - **Dynamics & Room FX** (`Output Limiter`, `Loudness Leveling / AGC`, `5-Band Soft Compressor` `Off/Light/Night`, and `IR Room / Convolver` file picker slot).
  - **Long-press plain-English docs** (`HigSheet`) on every slider and effect row.

## v1.0.9-nightly.3: Classic Minimalist Song-Guessing Layout for `Iz Dazz It?`

- **Redesigned `IzDazzItGameScreen.kt` (clean-room):** Replaced the barebones single-input layout with the classic 6-row stacked guess history (`✓` / `✕` / `SKIPPED`), docked segmented audio timeline bar (`1.5s`–`28s`) with buffering spinner & central play trigger, **live autocomplete dropdown** across track titles & artists, and bottom `Skip / Submit / Hint` action bar. Includes all `v1.0.9-nightly.2` playback fixes (`pauseIfPlaying()`, `OnPreparedListener`-anchored snippet timer, direct iTunes 30s previews first for Public Song DB).

## v1.0.9-nightly.2: Fix `Iz Dazz It?` Playback Bugs, Public Song DB Previews & Stage UI Overhaul

- **Fixed snippet auto-stop & main player bleed-through (`DazzitViewModel.kt`, `Streaming.kt`, `IzDazzItGameScreen.kt`):**
  - Added live-state **`pauseIfPlaying()`** on `DazzitViewModel` (replaces stale Compose closure `if (uiState.isPlaying) vm.togglePlayPause()`, which previously failed to stop snippets at `1.5s` and accidentally resumed the main player's previous track on top of the game).
  - Strictly separated `MediaPlayer` URL previews from library playback so stopping a preview never triggers main-player pause/resume.
- **Fixed `Public Song DB` silence:** Switched back to fast direct HTTPS **iTunes 30s studio previews** first with `prepareAsync()` + **`OnPreparedListener`-anchored timer** (so the `1.5s` countdown only starts *after* audio begins playing!), keeping YouTube Music as fallback.
- **Upgraded `Iz Dazz It?` UI:** Rich radial spotlight stage, pulsing central **Play Orb** with live countdown arc & buffering spinner, SongSpot-style **6-segment snippet progress bar** (`1.5s / 3s / 5.5s / 9s / 14s / 28s`), accented mode cards with badges, **`GRADE / STREAK / BEST`** HUD, and animated reveal card.

## v1.0.9-nightly.1: Direct FLAC `PICTURE` Block (Type 6) Artwork Fallback

- **Patch Roll (`AGENTS.md` scheme):** Rolled `v1.0.8-nightly.9` → **`v1.0.9-nightly.1`** (`versionCode = 80`).
- **Fixed missing embedded art on large/SAF FLAC files (`ArtworkLoader.kt`):** Added a pure-Kotlin RFC 9639 FLAC `PICTURE` (block type 6) stream parser fallback after `MediaMetadataRetriever.embeddedPicture` returns `null`, working cleanly for both `file://` and SAF `content://` URIs (verified on `175 - SawanoHiroyuki[nZk] - Avid.flac`, `30 MB`, `297,848-byte` `PICTURE` block).

## v1.0.8-nightly.9: Dedicated `Speaker EQ` Tab, 20Hz–20kHz Display Sweep & Full Squig PEQ Controls

- **Dedicated `Speaker EQ` pill tab (`PeqScreen.kt`, `SettingsScreen.kt`):** Moved `SpeakerAutoEqCard` out of Settings into its own **`Speaker EQ`** tab right beside **`Tone & DSP`** inside the DSP & Equalizer screen.
- **Extended `20 Hz – 20 kHz` display sweep (`SpeakerAutoEqEngine.kt`):** Added 12-point `SPEAKER_DISPLAY_BANDS_HZ` (`20 Hz` to `20 kHz`) for full-range curve visualization while keeping AutoEQ corrections safely weighted to `40 Hz – 12 kHz`.
- **Full Squig PEQ interactivity (`SpeakerAutoEqCard.kt`, `PeqScreen.kt`):** Made `PeqNumericField` `internal` for direct reuse across all Speaker PEQ bands (`Freq Hz`, `Gain dB`, `Q` with `−`/`+` steppers, scrub & exact typing) and added **`Open Fullscreen Speaker PEQ Curve`** reusing `FullscreenPeqCurveDialog` (`View Drag` / `Touch Edit`, pinch-zoom, node dragging, `Reset Flat`).

## v1.0.8-nightly.8: Persist Dazzer Points Badge, Top-Right Badge Hierarchy & Play Counts Pill

- **Fixed Dazzer Points badge resetting on every update (`DazzerPoints.kt`):** Audited all `core/` state objects — **`DazzerPointsState`** was the **only** preference object missing `SharedPreferences` persistence (`AudioUiEnhancementPrefs`, `CustomPlayerBarsPrefs`, `GamingModePrefs`, `PitchPreservingTempoPrefs`, `SpeakerAutoEqEngine`, `KeepScreenOnPrefs`, `PlaybackAutoRulesPrefs`, and `CustomLayoutStudioPrefs` all persist properly). Persisted both `display_mode` and new `show_play_count_pill` in `dazzit_dazzer_points_prefs`.
- **Top-right badge hierarchy & Play Counts pill (`AudioCodecBadge.kt`, `XmbNowPlayingScreen.kt`, `SettingsScreen.kt`):** Reordered `FidelityStatusWithCodecBadge` to: **Fidelity badge → Codec badge → `[Dazzer Points badge | Play Counts pill]`** side by side, with a new **Play Counts Pill** switch right beside **Dazzer Points Badge** in Settings.

## v1.0.8-nightly.7: Fix Dead-Center `Home` + `Queue` Overlap on ~360dp Phones (`anchor == 2`)

- **Fixed `XmbNowPlayingScreen.kt`:** Replaced the hardcoded `maxWidth >= 316.dp + gap * 2` check for `navAlign = Alignment.Center` with **`maxWidth >= (rightGroupWidth + gap) * 2 + navBtnSize + 16.dp`**, mathematically preventing `Home` from ever colliding with `QueueFlickButton` on ~360–412 dp phones (and keeping it cleanly pinned to `CenterStart`).

## v1.0.8-nightly.6: Ear-Safe Mixing for `Iz Dazz It?` Warp SFX

- Measured `res/raw/iz_dazz_it_warp.wav` (`-5.2 dBFS` peak, `-23.3 dBFS` RMS) and attenuated playback to `0.45f` (`-6.9 dB`, effective **`-12.1 dBFS` peak / `-30.2 dBFS` RMS**) so it feels deep and cinematic without blasting sensitive IEMs.

## v1.0.8-nightly.5: Bundled Studio Hyperspeed Warp SFX (`res/raw/iz_dazz_it_warp.wav`)

- Replaced procedural synth in `IzDazzItSplashOverlay.kt` with the user-supplied 48 kHz stereo studio WAV (`app/src/main/res/raw/iz_dazz_it_warp.wav`, `2000 ms`, synced splash duration) played via `MediaPlayer` with automatic release on completion/dispose.

## v1.0.8-nightly.4: Fix `IzDazzItGameScreen` Visibility & Y700 Re-Inspection

- Marked `IzDazzItGameScreen` as `internal` so it matches `internal class InnerTubeSession`.
- **Y700 (`v1.0.8-nightly.2`) Re-Inspection:** Verified `0` crashes and `0` `ArtworkLoader` exceptions — confirming blank `OPUS 16/48` Library tiles have no embedded art/sibling `cover.jpg` inside the files, while `Cinderella Step — DAOKO` shows auto-cached online art. Refreshed Home (`y9_02_home.png`) and Settings (`y9_03_settings.png`) showcase screenshots look spotless.

## v1.0.8-nightly.3: YouTube Music Public Song DB & Dimensional Hyperspeed Warp SFX

- **Built-in YouTube Music `Public Song DB` (`IzDazzItGameScreen.kt`, `Streaming.kt`):** Switched `Iz Dazz It?` Public Song DB mode to use existing `searchCatalogueRanked` (guest/signed-in InnerTube search, `coverUrl` artwork) with automatic iTunes 30s preview fallback.
- **Procedural Hyperspeed Warp SFX (`IzDazzItSplashOverlay.kt`):** Added clean-room `AudioTrack` static PCM synth (`44.1 kHz`, `1.65s`) tuned for a deep, dark cinematic *"VRRRRRM"*: detuned beating sub-bass drone (`28–56 Hz`), 2-pole low-passed pressure roar (`38–233 Hz`, no poppy/high pitch), heavy sub-drop (`82→26 Hz`), warm master low-pass, and `tanh()` saturation.

## v1.0.8-nightly.2: Fix CI Compile Errors in `IzDazzItGameScreen` & `SpeakerAutoEqCard`

- Replaced `UserPlaylist` → `CustomPlaylist`, `HigType.subhead` → `HigType.subheadline`, and made `uri?.scheme` null-safe.

## v1.0.8-nightly.1: "Iz Dazz It?" Game, Hyperspeed Ripple Splash, Grade Ranks & Speaker AutoEQ

- **New `"Iz Dazz It?"` Music Guessing Game (`IzDazzItGameScreen.kt`, `Streaming.kt`):**
  - Accessible by **long-pressing the top-left Dazz It! logo** on the Home screen.
  - 4 modes: **Local Library**, **Mixed Playlists**, **Online Playlists**, and **Public Song DB** (clean-room iTunes Search API 30s previews).
  - **Fair Grade / Rank System (`S+`, `S`, `A+`, `A`, `B`, `C`, `D`):** Computed from accuracy + snippet-speed efficiency (persisted best grade) instead of raw score across different library sizes.
- **Hyperspeed Power-Ripple Splash (`IzDazzItSplashOverlay.kt`):** Launches from the exact coordinates of the long-pressed top-left Home logo with concentric energy rings, radial Star Wars-style star streaks, and flash reveal. Respects `LocalDazzitMotion` and `LocalDeepPerformanceMode` (reduced streak count, zero blur).
- **Speaker AutoEQ & Independent Custom Speaker PEQ/GEQ (`SpeakerAutoEqEngine.kt`, `SpeakerAutoEqCard.kt`, `AndroidManifest.xml`, `SettingsScreen.kt`):**
  - Added opt-in runtime `RECORD_AUDIO` permission (separate from system audio capture — allowed per `AGENTS.md` rule #3).
  - Runs a gentle 10-octave log-sine tone sweep via `AudioTrack` + `AudioRecord` Goertzel magnitude measurement, computes conservative corrections focused on **60–500 Hz room modes** (heavier damping >4 kHz, labeled as uncalibrated mic estimate), and stores independent **Speaker PEQ & 10-band GEQ profiles** under **Settings → DSP / PEQ**.

## v1.0.7-nightly.9: Fix Now Playing `Home` + `Queue` Button Overlap on Compact Screens

- **Fixed `XmbNowPlayingScreen.kt` transport row collision:** Computed exact `rightGroupWidth` (`QueueFlickButton` + `ModeFlickButton` + `PlayButton` + spacing) and `fitsSideBySide` threshold so `PlayerNavTargetButton` (`Home`) can no longer render directly over `QueueFlickButton` on narrow `480×640` DAP screens (Surfans F20 Pro+) or centered anchors (`anchor == 1`).
- **Y700 Background Exit Investigation:** Verified via `dumpsys activity exit-info com.aistudio.dazzit.kxmpzq` (`0` crashes, empty `logcat -b crash`). Previous `nightly.7` background kills were caused by Lenovo ZUI's **`ZuiMemoryCleaner_Recents`** (`FORCE STOP` at `importance=125`) and missing battery whitelist entry (now whitelisted via `dumpsys deviceidle whitelist +com.aistudio.dazzit.kxmpzq`).

## v1.0.7-nightly.8: Artwork Miss-TTL Retry, Small-DAP Settings Header & A–Z Rail Fixes

- **Fixed permanent blank artwork lockout (`EmbeddedArtCache.kt`):** Changed `misses` cache from permanent `Boolean` entries to a `15s` TTL (`Long` timestamp) so a single transient decode/permission failure on cold launch never locks tracks to the dark-teal fallback gradient for the entire session.
- **Fixed `480×640` Settings header clipping (`SettingsScreen.kt`):** Switched `OneUiSettingsCategoryHeader` from fixed `.height(height)` to `.heightIn(min = height)` with compact typography/padding on short DAP screens (`height < 96.dp`), and increased `LazyColumn` bottom clearance (`96.dp` when `maxHeight < 520.dp`) so the last card clears the miniplayer dock.
- **Fixed Library A–Z scrubber overflow (`LibraryArcViews.kt`):** Lowered `maxVisibleLetters` floor from `7` to `2` so short DAP screens (Surfans F20 Pro+ `480×640`) no longer overflow or clip the bottom letter (`Y`).

## v1.0.7-nightly.7: Fix Bluetooth Playback Stopping on Screen-Off/Lock (`PARTIAL_WAKE_LOCK`)

- **Fixed `PlaybackService.kt`:** `WAKE_LOCK` permission was declared in `AndroidManifest.xml`, but `PlaybackService` never held a `PowerManager.PARTIAL_WAKE_LOCK` during playback — causing Android Doze/deep sleep to stall the audio thread over Bluetooth when the screen locked and resume on unlock.
- Acquired non-reference-counted `DazzIt:PlaybackWakeLock` (6 h safety timeout) while `snapshot.isPlaying == true`, and released cleanly when paused, stopped, or destroyed.
- Builds on **`v1.0.7-nightly.6`** (`DapControlsTest` 314/314 fix + PR #37 merged + `LibraryIndexRepository` backup/fsync + `EmbeddedArtCache.clearMisses()`).

## v1.0.7-nightly.3: Fix Scanned Library Disappearing on Immediate Exit/Reopen

- **Hardened `LibraryIndexRepository.kt`:**
  - Replaced per-instance mutex with process-wide `sharedIndexMutex` to prevent concurrent write races when closing & immediately reopening during playback.
  - Added `fd.sync()` + automatic `library_index.json.bak` backup on every save.
  - `load()` now automatically recovers from `library_index.json.bak` if primary is empty/corrupted instead of silently wiping scanned tracks to `emptyList()`.

## v1.0.7-nightly.1: Interactive Right-Thumb Volume HUD, DAP Home Launcher Mode, SurFi Controls, Dazzle Seekbar & Locked Game Fullscreen

- **Patch Roll (`AGENTS.md` scheme):** Rolled `v1.0.6-nightly.9` → **`v1.0.7-nightly.1`** (`versionCode = 62`).
- **Interactive Right-Thumb Volume HUD (`CustomVolumeHudOverlay.kt`, `MainActivity.kt`):** Opt-in vertical right-edge pill (`customVolumeHudEnabled`, default `false`) that intercepts `KEYCODE_VOLUME_UP/DOWN` in `Media` mode, supports direct vertical thumb drag, yields to `DapControls` in `Nav` mode, and auto-suppresses during seekbar volume drags.
- **Seekbar Volume Drag Distance & Sensitivity (`NowPlayingComponents.kt`, `AudioUiEnhancementPrefs.kt`, `AudioUiEnhancementsCards.kt`):** Raised default vertical drag distance from `260 px` → **`620 px`** with customizable presets (`Short 360 / Normal 620 / Long 900 / Very Long 1200 px`) and sensitivity (`0.5× / 1.0× / 1.5×`).
- **SurFi-Inspired `DapControls.kt` + `DapRadialQuickMenu.kt`:** Added `Nav ↔ Media` dual mode, `15 ms` rapid-wheel safety debounce (Surfans F20 Pro+ Android 12), `Play/Pause (hold)` mode switch, `Reverse/Forward (hold)` 10s seek, and `Center (hold)` zero-blur quick menu (`Play/Pause`, `Like`, `Lyrics`, `Queue`, `Switch Mode`, `Exit to Android Settings`).
- **DAP Home Screen Launcher Mode (`AndroidManifest.xml`, `DapLauncherManager.kt`, `DapLauncherStatusStrip.kt`, `SettingsScreen.kt`):** Disabled-by-default `.DapLauncherAlias` toggled under **Settings → Advanced**, with `Open Default Home Picker` safety escape and zero-blur Clock / Battery % / Wi-Fi / BT / Apps status strip.
- **Locked `dazu!` & `dazhu` Fullscreen (`DazuOsuVisualizerScreen.kt`, `DazhuGdVisualizerScreen.kt`):** Consumes all stray touches on `PointerEventPass.Final` + `BackHandler(enabled = true) {}` so only the floating fullscreen button exits.
- **Dazzle Seekbar (`DazzleSeekbar.kt`):** Clean, thumb-less pill seekbar that spring-expands while scrubbing with buffered segment and zero blur.
- **Enlarged In-App Notification Pill (`MainActivity.kt`):** Widened to `420.dp` max for all in-app events (no system notification listening per `AGENTS.md` rule #3).

## v1.0.6-nightly.9: Independent Bar Customization & Themes, Settings Right-Thumb Polish & Perf Pass

- **Independent Custom Bottom Player UI & Miniplayer UI (`CustomPlayerBarsPrefs.kt`, `CustomPlayerBarsSettingsCard.kt`):**
  - Separate styles, toggles, and 5 visual themes (`Match Shell`, `Obby · Dazzle`, `OLED Minimal`, `Artwork Tint`, `Frosted Glass`) for both bars.
  - Refactored duplicate theme chip loops into shared `BarThemePicker(...)`.
  - Wired `ObbyFloatingMiniplayer` (`ObbyShellChrome.kt`) live to `miniplayer` theme, style (`CLASSIC_BAR`, `FLOATING_PILL`, `ARTWORK_FOCUS`), and toggles (`showArtwork`, `showArtist`, `showProgressBar`, `showBufferedSegment`, `showOutputDot`).
- **Settings HIG & Right-Thumb Polish (`SettingsScreen.kt`):** Widened right-side scroll gutter (`+28.dp`), balanced header height (`34%`, `104–210 dp`), and increased section breathing room (`14.dp`).
- **Performance Optimization Pass:** Wrapped `LowEndChipsetProfile.detect(...)` in `remember(ctx)` across `ObbyShellChrome.kt`, `HigTokens.kt`, and `HigNavigation.kt` to avoid repeated checks during hot recomposition frames.

## v1.0.6-nightly.7: Complete Modular Lyrics UI Overhaul (5 Distinct Main Views + 4 Mini Windows)

- **Shared Contract (`LyricsRenderState.kt`):** Clean read-only state decoupled from the lyrics fetching/caching backend with automatic `skipHeavyBlur` on weak DAP chipsets (`LowEndChipsetProfile`) and Performance Mode.
- **5 Distinct Main Lyrics Renderers (`ui/components/lyrics/`):**
  - `DefaultAppleLyricsView.kt` — huge left-aligned editorial type, spring lock, optional GPU depth blur.
  - `KaraokeStageLyricsView.kt` — centered dual-line stage with live horizontal phrase progress bar.
  - `SpotifyEditorialLyricsView.kt` — bold solid dimmed dominant-color card, zero blur.
  - `YoutubeCleanLyricsView.kt` — compact hairline active bar built for high density & small DAPs (Surfans F20 Pro+).
  - `CinemaFocusLyricsView.kt` — single centered line with slow filmic cross-dissolve & display letter-spacing.
- **4 Distinct Mini Lyrics Windows (`MiniLyricsRenderer.kt`):** Borderless 2-line caption, Karaoke pill with progress bar, Spotify accent card, and ultra-compact hairline strip for 2.8" DAPs.
- **Dispatcher & Clean Selector (`LyricsWindowHost.kt`, `LyricsConfig.kt`, `SettingsLyricsSection.kt`):** Replaced old duplicate clone options with the 5 genuinely distinct styles.

## v1.0.6-nightly.5: Weak-DAP Performance Optimizations, Notification Pill Fix, Obby Miniplayer Parity & TB321FU Verification

- **Device Verification (`LENOVO TB321FU`, Android API 35):** **`10 passed · 0 failed · 3 pending`**. Rust `fidelity.rs` authority active (`dazzit-core v0.0.1`). Pending: P3 AudioTrack fallback & user notice, P4.1 Offline Saved & eviction (`0 saved tracks`), P4.1 Prefer Local & Mixed Queue.
- **Weak-DAP / Performance Mode Optimizations (`LowEndChipsetProfile.kt`, `HigTokens.kt`, `HigNavigation.kt`, `ObbyShellChrome.kt`, `StitchChrome.kt`):**
  - Added `LowEndChipsetProfile` detecting Surfans F20 Pro+ (`MT6762 / k62v1 / PowerVR GE8320`), Galaxy A04 (`MT6765`), and other entry-level/low-RAM chipsets.
  - Skips Haze Gaussian blurs automatically when either `LocalDeepPerformanceMode` is on or a weak chipset is detected.
  - Eliminates `18.dp` `shadowElevation` GPU pass on `ObbyFloatingMiniplayer` in Performance Mode / weak chipsets.
  - Caps `StitchTrackArtwork` decode size to `256 px` in Performance Mode / weak chipsets (4×–16× less bitmap RAM).
- **Notification Pill Fix (`MainActivity.kt`):** Preserves `lastPillText` during exit so it no longer collapses into a circle icon while sliding up; tapping expands into a rounded card showing full text + `Dismiss` + contextual bottom-right issue button (`Audio Settings` / `Sources` / `Settings`).
- **Obby Shell Parity (`ObbyShellChrome.kt`):** Added optional `bufferedMs` + 3-segment buffered progress edge to `ObbyFloatingMiniplayer`.

## v1.0.6-nightly.4: Home Revamp & CI Fixes

- Removed mood pills (`All`/`Focus`/etc.), top-right `History` button, `Trip Playlist` chip, and generated taglines from `HomeScreen.kt` / `Streaming.kt`.
- Fixed `HdmiArcOutput.kt` (`encodings.toList().mapNotNull`) and `PeqScreen.kt` (`defaultMinSize` import).

## v1.0.6-nightly.3: Resonāda Parity Modules & CI Fix

- Fixed `HigListRow` `leadingIcon` parameter in `ArtistDiscographySheet.kt`.
- Added `HdmiArcOutput.kt`, `CustomLayoutStudioPrefs.kt`, `PitchPreservingTempoPrefs.kt`, `AlbumTagOverridesStore.kt`, and `AlbumTagEditorSheet.kt`.

## v1.0.6-nightly.2: Surfans ES9018, FiiO DSD Native, Gaming Mode, TIDAL, Serein, Nested Folders, Faster Squig & PEQ Controls

- Added verified Surfans F20 Pro+ (`ES9018` HW volume/gain, BesLoudness, wired direct focus) detection & pipeline reporting.
- Added FiiO `FiiODPA` DSD Native guide implementation (`FiioDapDsdNative.kt`).
- Added Gaming Mode (`GamingModePrefs.kt`, `GamingModeCard`) with per-app background trigger list & Valorant Mobile preset.
- Added `TidalClient.kt` + `TidalStreamingSettingsCard` and `SereinAddonSetupCard`.
- Fixed nested folder hierarchy in `FolderFileManager.kt`, boosted Squig.link crawler to 24 workers with streaming results, replaced all PEQ sliders with `PeqNumericField` (`−`/`+` steppers + scrub-to-adjust + exact typing), and added `View Drag` / `Touch Edit` mode buttons to `FullscreenPeqCurveDialog.kt`.

## v1.0.6-nightly.1: Direct USB Auto-Takeover & Accurate Pipeline Transport Label

- **Patch Roll (`AGENTS.md` scheme):** Rolled `v1.0.5-nightly.9` → **`v1.0.6-nightly.1`** (`versionCode = 53`).
- **Fixed Direct USB Clock Takeover (`DazzitViewModel.kt`):** Turning on **`Direct USB`** (`tierBUsbExclusiveEnabled`) now automatically enables `lockClockWithTakeover` for non-DSD playback instead of staying stuck on `usbTakeoverEnabled = false` and falling back to Android's system mixer.
- **Accurate Pipeline Label (`XmbAudioPipeline.kt`):** Show **`USB Direct`** only when `OutputStatus.BIT_PERFECT` or `MixerBehavior.BIT_PERFECT` is actually active; otherwise show **`USB Audio`** so the pipeline never claims `USB Direct · system mixer`.

## v1.0.5-nightly.7: Fix `uiState.showLyrics` Ref for Keep-Screen-On in Player Decks

- **Fixed `.6` CI Error:** Changed `showLyrics` → `uiState.showLyrics` in `AnalogPlayerChrome.kt` and `XmbNowPlayingScreen.kt`.

## v1.0.5-nightly.6: Fix `dazu!` Fullscreen Lock + 3 Keep-Screen-On Toggles (All Default Off)

- **Fixed `dazu!` Fullscreen Lock (`DazuOsuVisualizerScreen.kt`, `PlayerUiStudioScreen.kt`):**
  - Changed `isFullscreen = cfg.fullscreenPlayable` (no longer requires `interactiveMode == true` to enter fullscreen).
  - Tapping the visualizer in fullscreen no longer exits fullscreen — only pressing the fullscreen button exits.
  - Turning off Playable mode no longer kicks the user out of fullscreen.
- **3 New Keep-Screen-On / Prevent-Sleep Toggles (`KeepScreenOnPrefs.kt`, `SettingsScreen.kt`):**
  - **Prevent Sleep in Player UI** (default `false`)
  - **Prevent Sleep in Player Fullscreen** (default `false`)
  - **Prevent Sleep in Lyrics Fullscreen** (default `false`)
  - Added `KeepScreenOnEffect(...)` wired into `DazuOsuVisualizerScreen`.

## v1.0.5-nightly.5: Fix Startup Auto-Update Check (Exact Same Path as "Check for Updates")

- **Fixed Startup Auto-Update (`MainActivity.kt`):**
  - Removed splash/tutorial gating & `delay(900L)` cancellation race so the check fires reliably on every cold startup keyed by `uiState.settings.githubUpdaterRepoSlug` (with fallback `"androidoreo8/Dazz-It-"`).
  - Removed the extra `&& !checked.suppressedByPreference` gate so startup now behaves identically to tapping **Check for Updates** in Settings (`if (checked.updateAvailable) launchPendingUpdate = checked`).

## v1.0.5-nightly.4: Fix `.3` Imports (`PlayerUiStyle`, `Fullscreen`/`FullscreenExit`) (Release-Only)

- **Fixed `.3` CI Errors:** Fully qualified `app.dazzit.player.data.PlayerUiStyle` in `AnalogPlayerChrome`, `CoverFlowNowPlayingScreen`, and `XmbNowPlayingScreen`; added `Fullscreen`/`FullscreenExit` icon imports in `DazhuGdVisualizerScreen`.

## v1.0.5-nightly.3: Buffered Seekbar, Live `DownloadingQueueCard`, `dazu!`/`dazhu` Fullscreen & Close-Gesture Locks, `dazhu` Import/Export Moved to `dazhu` Settings (Release-Only)

- **3-Segment Buffered Seekbar (`NowPlayingComponents.kt`, all 3 decks):** Renders **Played / Buffered / Remaining** using live `uiState.streamBufferMs` ahead of `positionMs`.
- **Live `DownloadingQueueCard` (`DownloadingQueueCard.kt`):** Dark HIG download queue card (`DOWNLOADING (N)`, `Cancel all`, artwork, status, progress bar, `%`, per-item cancel) + `DownloadingQueueBus`.
- **`dazu!` & `dazhu` Fullscreen & Close-Gesture Fixes:**
  - Moved both fullscreen buttons to **bottom-left next to the close/minimize player button**.
  - Pressing fullscreen in **`dazu!`** no longer forces `interactiveMode = true` — respects the Playable switch in `dazu!` settings.
  - Disabled vertical drag-to-close gestures in `AnalogPlayerChrome`, `XmbNowPlayingScreen`, and `CoverFlowNowPlayingScreen` while `dazu!` or `dazhu` is active.
- **Moved `dazhu` Imports/Exports (`PlayerUiStudioScreen.kt`):** Relocated `Import dazhu Course (.json / .csv)` out of `dazu!` into **`dazhu`'s own settings card**, and added **`Export dazhu Course (.json)`** right below it.
- **Also includes all of `v1.0.5-nightly.2`:** Audio Analysis parity + `768×384` bitmap spectrogram, redundant lyrics dedupe, `Play Alongside` moved to Audio with bit-perfect notice, 3-item scrollable Settings tabs, and responsive artwork Now Playing widget.

## v1.0.5-nightly.2: Audio Analysis Parity + `768×384` Bitmap Spectrogram, Lyrics Dedupe, `Play Alongside` Moved to Audio, 3-Item Scrollable Settings Tabs & Responsive Artwork Widget

- **Audio Analysis & Spectrogram Upgrade (`DetailedAudioAnalyzer.kt`, `AudioAnalysisSheet.kt`):**
  - Added **`Subsonic`**, **`Peak` (`dBFS at mm:ss.t`)**, **`True Peak` (`dBTP at mm:ss.t` via 4× Catmull-Rom cubic oversampling)**, **`DC Offset` (`%`)**, and real **internal gap detection (`≥ 1.0 s`)**.
  - Updated `PLR`, `Headroom`, `After Suggested Gain`, and `After Tag Gain` to use **`truePeakDbtp`**.
  - Replaced the 131k-`drawRect` loop with a **cached `768×384` `ARGB_8888` `ImageBitmap`**, **512-entry Magma/Inferno ARGB LUT**, smooth log-frequency interpolation down to `20 Hz`, and `FilterQuality.High`.
- **Removed Redundant Lyrics Styles (`LyricsConfig.kt`, `LyricsComponents.kt`, `AppleMusicNowPlayingScreen.kt`):** Merged `SMOOTH_FADE` → `PROGRESSIVE_FADE` and `TRANSLUCENT_GLASS` → `FROSTED_CARD` with safe legacy `fromStoredName` mapping.
- **Moved `Play Alongside Other Apps` (`SettingsLyricsSection.kt`, `SettingsScreen.kt`):** Moved from Player UI into **Audio → Output & USB** with the notice **"Does not work with bit-perfect output."**
- **3-Item Scrollable Settings Tab Bar (`SettingsScreen.kt`):** Updated `XmbSettingsCategoryBar` to match `LibraryCategoryTabs` (`maxWidth / 3.25f` + `horizontalScroll` + live horizontal swipe progress bar + gradient edge fade).
- **Responsive Now Playing Widget (`DazzitCompanionWidgets.kt`, `widget_dazzit_player.xml`):** Added **track artwork**, size-responsive visibility across **Compact / Medium / Large** sizes (`artist`, `codec`, `progress`, `prev`), and live playback controls.

## v1.0.5-nightly.1: Rolled Patch After `.9` — Fix Last 2 Imports (`fillMaxWidth`, `applePressScale`)

- **Patch Roll (`AGENTS.md` scheme):** Rolled `v1.0.4-nightly.9` → **`v1.0.5-nightly.1`** (`versionCode = 44`).
- **Fixed `.9` CI Errors (Only 2 imports across 21 files!):** Added `fillMaxWidth` in `AudioCodecBadge.kt` and `applePressScale` in `NowPlayingComponents.kt`. (`Rust checks (host)` including `usb::dual_dac` already passed `fmt`, `clippy`, and tests on the first try!)

## v1.0.4-nightly.9: Complete TODO Roll-Up — Zero Stock Material Controls/Dialogs/Sheets, Live `QueueFlickButton`, `seekbarFollowPlayhead`, Dual Play Counts, History Search/Swipe, Edge Fades & Rust `usb::dual_dac`

- **Stock Material UI Sweep Complete:** `0` `Switch(`, `0` `Checkbox(`, `0` `RadioButton(`, `0` `DropdownMenu(`, `0` `AlertDialog(`, and `1` `ModalBottomSheet(` (only internal wrapper inside `HigSheet.kt`). Converted final 5 `AlertDialog`s (`AudioCodecBadge.kt`, `NowPlayingComponents.kt`, `LibraryScreen.kt` ×2, `DapSettings.kt` ×2) and all 19 `ModalBottomSheet` call sites across 6 files to `HigSheet`.
- **Fixed `.8` CI Compile Errors:** `HigButtonStyle.Destructive` → `HigButtonStyle.Tinted` (`OutputCastWidditSheet`, `LibraryScreen`, `LocalCurves`) and `Alignment.CenterVertically` (`LocalCurves`).
- **Transport Gestures Complete:** Added `TransportTapAction` (`Shuffle · Tap` & `Queue · Tap`, `Play/Pause` locked), standalone `QueueFlickButton` with live 4-dir swipe & tap dispatch (`XmbNowPlayingScreen`, `AnalogPlayerChrome`), and live `shuffleTapAction` dispatch across all 3 decks.
- **`seekbarFollowPlayhead` Threaded:** Wired into `SeekbarWithVolumeHud` → `CenteredPlayheadSeekbar` across all 4 deck call sites.
- **Track Info, Home & History Polish:** Dual play counts (`This Track` + `Library Total`) in `FileInfoSheet`, Home 1-tap `History` shortcut, live History search, and swipe-left-to-delete on History rows.
- **Navigation Edge Fades:** Horizontal `Offscreen` + `BlendMode.DstIn` gradient masks on `XmbSettingsCategoryBar` and `LibraryCategoryTabs`.
- **Rust Dual-DAC Module (`rust-core/src/usb/dual_dac.rs`):** Pure, zero-unsafe `DualDacMode`, `DualDacHandoffPlan`, `DualDacState`, and equal-power crossfade gains with 3 unit tests (`fidelity.rs` untouched).

## v1.0.4-nightly.8: Massive `AlertDialog` → `HigSheet` Sweep (19 of 24 Converted — Only 5 Left!)

- **Converted 11 More Stock `AlertDialog`s to `HigSheet` + `HigButton`:** `LocalCurves.kt`, `SquigViewport.kt`, `GraphLines.kt`, `LibraryActionSheets.kt`, `LyricsComponents.kt`, `Streaming.kt`, `PeqScreen.kt` (×2), `NowPlayingComponents.kt` (`SleepTimerDialog`), `LibraryScreen.kt` (`Delete Playlist`), and `BatchSelectionComponents.kt`.
- **Total overlay progress:** `AlertDialog(` dropped from `24` → **`5` left** across the entire repository (`0` stock `Switch`, `Checkbox`, `RadioButton`, or `DropdownMenu`).

## v1.0.4-nightly.7: Batch `AlertDialog` → `HigSheet` Migration (8 Total Converted Since `.4`)

- **Converted 4 More Stock `AlertDialog`s to `HigSheet` + `HigButton`:** `OutputCastWidditSheet.kt`, `AudioAnalysisSheet.kt`, `FolderFileManager.kt`, and `StreamingScrobblingCard.kt`. (Down from `24` → **`16`** `AlertDialog(` left across the app; `0` stock `Switch`, `Checkbox`, `RadioButton`, or `DropdownMenu`.)

## v1.0.4-nightly.6: More `AlertDialog` → `HigSheet` Migrations (`StreamingDiscordCard`, `StreamingConnectCards`)

- **Migrated 2 More Stock `AlertDialog`s to `HigSheet` + `HigButton`:** Converted **Discord Gateway Token** (`StreamingDiscordCard.kt`) and **Connect Spotify with `sp_dc`** (`StreamingConnectCards.kt`). (Drops remaining `AlertDialog(` count from `24` → **`20`** including `.5`'s two in `DazzWazzitLeaderboardTab`.)

## v1.0.4-nightly.5: HIG Sheet Migration on `DazzWazzitLeaderboardTab` (Zero Stock `AlertDialog` / `TextButton` in Leaderboards)

- **Replaced Both Stock `AlertDialog(`s (`DazzWazzitLeaderboardTab.kt`):** Converted **Import Group Pack** and **Global Leaderboard Server** dialogs to **`HigSheet`** + **`HigButton`** with updated Cloudflare placeholder (`https://dazzit-leaderboards.jjjbal123-323.workers.dev`).

## v1.0.4-nightly.4: All 10/10 `PlaybackAutoRules` Live, Built-In Cloudflare Leaderboard URL & Full `Queue · Up/Down/Left/Right` Settings UI

- **All 10/10 `PlaybackAutoRules` Live (`PlaybackService.kt`):** Added `onFocusGained()` + `autoRules.resumeOnOtherMediaStop` guard on `resumeOnFocusGain`.
- **Zero-Setup Global Leaderboards (`CloudflareLeaderboardClient.kt`, `leaderboard-worker/wrangler.toml`):** Deployed live Cloudflare Worker + D1 database (`b9cf6fcc-a169-486f-b631-f48fbb78da0c`) and set `https://dazzit-leaderboards.jjjbal123-323.workers.dev` as the built-in default endpoint.
- **Full `Queue · Up / Down / Left / Right` Remapping UI (`SettingsDialogs.kt`, `SettingsScreen.kt`, `PlayerSettingsModel.kt`):** Extended `GestureSlot` & `GesturePickerSheet` with all 4 `QueueSwipeAction` directions and added all 4 rows in Settings → Transport Gestures.

## v1.0.4-nightly.3: Fix `AbCompareCandidate.track` Unwrap in `AbCompareSheetHost`

- **Fixed `.2` CI Error (`AbCompareSheet.kt`):** Unwrapped `?.track` on `AbCompareCandidate` before calling `AbCompareSessionBus.onSwapTrackAtPosition`. (Only error across `.9`, `.1`, and `.2`!)

## v1.0.4-nightly.2: Live Other-Media Audio Focus Auto Rules, Full `QueueSwipeAction` DataStore Persistence & Spotlight Tutorial Halo

- **Live `PlaybackAutoRules` Audio Focus / Becoming-Noisy Hooks (`DazzitViewModel.kt`):** Wired `pauseOnOtherMediaStart` in `onFocusLost()` and honored disconnect rules in `onBecomingNoisy()`. *(Now Volume `0%`/`>0%`, BT, USB DAC, Wired, Becoming Noisy, and Other Media Focus are all live.)*
- **Full `QueueSwipeAction` Persistence (`SettingsRepository.kt`):** Added `QUEUE_SWIPE_UP/DOWN/LEFT/RIGHT` DataStore keys, `UserSettings` fields, and `setQueueSwipe*` setters.
- **Spotlight Tutorial Halo (`FirstLaunchGesturesTutorial.kt`):** Added spring-pulsing spotlight coach-mark halo + `1 / 4` step counter to every onboarding card.

## v1.0.4-nightly.1: Rolled Patch After `.9`, Live BT/DAC/Wired Auto Rules, Cloudflare Server URL Config, `QueueSwipeAction` & Dual-DAC Handoff Coordinator

- **Patch Roll (`AGENTS.md` scheme):** Rolled `v1.0.3-nightly.9` → **`v1.0.4-nightly.1`** (`versionCode = 35`).
- **Live `PlaybackAutoRules` Device Hooks (`DazzitViewModel.kt`):** `audioDeviceCallback` now executes `pauseOnBtDisconnect`, `resumeOnBtConnect`, `pauseOnDacDisconnect`, `resumeOnDacConnect`, `pauseOnWiredDisconnect`, and `resumeOnWiredConnect` on live hot-plug/disconnect events. *(Pairs with live Volume `0%`/`>0%`.)*
- **Cloudflare Global Leaderboard Server Config (`DazzWazzitLeaderboardTab.kt`):** Added **`Configure Global Server (Cloudflare)`** dialog wired directly to `CloudflareLeaderboardClient.getEndpointUrl` / `setEndpointUrl`.
- **`QueueSwipeAction` Schema (`SettingsRepository.kt`):** Added 4-direction `QueueSwipeAction` enum (`None` default) alongside `PlaySwipeAction` and `ModeSwipeAction`.
- **Dual-DAC Master-Clock Handoff Coordinator (`AbCompareEngine.kt`):** Added `DualDacMasterClockCoordinator.planHandoff(...)` for phase-aligned glitch-free swaps between two USB DACs (`fidelity.rs` untouched).

## v1.0.3-nightly.9: Fixes `.8` CI (`TextButton`), Live `A/B` Audio Hooks & Spoiler Shields, 4-Direction Elastic Transport Tracking & **DazzU "Find My Target Graph"**

- **Fixed `.8` CI Compile Error (`XmbAudioPipeline.kt`):** Replaced unresolved `TextButton` with `HigButton` in the Pipeline Blind Spoiler Shield.
- **#1 — 4-Direction Apple-Style Elastic Transport Tracking (`NowPlayingComponents.kt`, `XmbNowPlayingScreen.kt`, `AnalogPlayerChrome.kt`, `CoverFlowNowPlayingScreen.kt`):** Added `transportRubberBand(...)` + `higSnappySpring()` `graphicsLayer { translationX; translationY }` tracking across all 3 Now Playing decks (`Daxx` & `Obby` parity).
- **#2 — Live `A/B` / `ABX` Audio Path Wiring & Complete Spoiler Shields (`AbCompareEngine.kt`, `AbCompareSheet.kt`, `DazzitViewModel.kt`, `LyricsComponents.kt`, `NowPlayingComponents.kt`):** Wired live `Bypass All EQ & DSP` (save & restore PEQ/GEQ), position-locked Slot A ↔ Slot B track swap, and route hook in `AbCompareSessionBus`; shielded **Lyrics** (`BottomLyricsCaptionStrip` & `CanvasLyricsStage`), **Audio Info** (`FileInfoSheet`), and **Pipeline** (`XmbAudioPipelineSheet`) with random `BlindSpoilerMessages` quips.
- **#4 — DazzU "Find My Target Graph" (`SoundProfilePreferenceEngine.kt`, `DazzUSoundProfileScreen.kt`):** Required starting FR reference graph selector (5 clean-room curves), adaptive A/B test relative to that reference, mini FR curve preview, and persistent **Save Target Graph** library (`SharedPreferences`) for one-tap reuse.

## v1.0.3-nightly.8: Zero Stock `DropdownMenu`s Left (`HigPopoverMenu`) & Account-Menu `Friend Leaderboards` Entry

- **Zero Stock `DropdownMenu(` Left:** Replaced all 6 remaining `DropdownMenu(...)` calls (`DapSettings.kt`, `LinkSettings.kt`, `PlayerControlOptions.kt`, `PlayerUiStudioScreen.kt`, `Streaming.kt` ×2) with **`HigPopoverMenu`**. (Now **0** stock `Switch`, `Checkbox`, `RadioButton`, or `DropdownMenu` left across the entire app!)
- **Account Circle Entry Point (`Streaming.kt`):** Added **`Friend Leaderboards`** directly inside the YouTube Music account menu (`onOpenLeaderboards = onRecap`).

## v1.0.3-nightly.7: Live `PlaybackAutoRules` Volume `0%`/`>0%`, `AbCompareSessionBus` Spoiler Shield & `DAZZC1/DAZZL1` Import Dialog

- **Live Auto Pause/Resume on Volume (`DazzitViewModel.kt`):** `setVolume(...)` now executes `PlaybackAutoRulesPrefs.pauseOnVolumeZero` and `resumeOnVolumeUpFromZero` live.
- **Live Spoiler Shield (`AbCompareSessionBus` in `AbCompareEngine.kt`, `AbCompareSheet.kt`, `XmbAudioPipeline.kt`):** `XmbAudioPipelineSheet` hides the pipeline behind a random `BlindSpoilerMessages` quip while Blind A/B is active and unrevealed.
- **Group Leaderboard Import UI (`DazzWazzitLeaderboardTab.kt`):** Added **`Import Group Pack (DAZZC1 / DAZZL1)`** paste & CRDT merge dialog (merges both `Dazz Wazzit!` stats and `ABX %`).

## v1.0.3-nightly.6: Strip Decorative `"New"`/Style Badges, Wire `PlaybackAutoRulesCard`, `Share Group Leaderboard (DAZZC1)` & Clarify Play Swipe Default

- **Removed Decorative Badges (`LyricsConfig.kt`, `SettingsRepository.kt`, `SettingsLyricsSection.kt`):** Stripped `"New"`, `"Default"`, `"Contrast"`, `"Editorial"`, `"Stage"`, `"Widescreen"`, `"Zen"`, `"Crisp"`, `"Glass"`, `"Soft"`, and `"Color"` tags from Lyrics, Mini-Lyrics, and Seekbar cards.
- **Auto Pause/Resume Settings UI (`PlaybackAutoRulesCard.kt`, `SettingsScreen.kt`):** Exposed all 10 toggles covering Volume (`0%` / `>0%`), Bluetooth, USB DAC, Wired headset, and Other Media / Audio Focus.
- **Group Leaderboard Share (`DazzWazzitLeaderboardTab.kt`):** Added **`Share Group Leaderboard (DAZZC1)`** exporting up to ~100 friends in one compact deflated code across `Dazz Wazzit!` + `ABX %`.
- **Transport Gesture Clarity (`SettingsRepository.kt`):** Updated `PlaySwipeAction.UNASSIGNED` label/subtitle to `"Default"` / `"Left/Right skip tracks · Up/Down none"` so it no longer looks unassigned.

## v1.0.3-nightly.5: Fix `setValue` Import in `AbCompareSheet.kt`

- **Fixed `.4` CI Error:** Added `import androidx.compose.runtime.setValue` for `AbCompareSheetHost` delegated state properties.

## v1.0.3-nightly.4: Fix Interactive **`A/B`** Button Across All Decks & Default Next to `Info`

- **Default Placement (`PlayerUiConfig.kt`):** Moved `PlayerDockAction.AB_COMPARE` right next to `INFO` inside `DEFAULT_IDS` (`8 → 9` default actions; updated `CrateDiggingAndPolishTest.kt`).
- **Interactive Fix (`AbCompareSheet.kt`, `XmbNowPlayingScreen.kt`, `AnalogPlayerChrome.kt`, `CoverFlowNowPlayingScreen.kt`):** Added shared `AbCompareSheetHost` and wired `"ab_compare"` inside `executeDockActionId(...)` across all player decks so tapping **`A/B`** opens the live HIG `AbCompareSheet` & `AbCompareResultsCard`.

## v1.0.3-nightly.3: Pipeline SW-Volume Label & Volume-Scaled Pulse, `PlaybackAutoRulesPrefs` & Seekbar Volume Tutorial Card

- **Audio Pipeline (`XmbAudioPipeline.kt`):** Explicitly displays `"SW vol XX% (not bit-perfect)"` in amber when software volume attenuation is active; scales the pipeline pulse directly with volume (`0%` stopped → `1%` whisper → `100%` full glow).
- **Auto Pause/Resume Rules (`PlaybackAutoRulesPrefs.kt`):** Added all 10 toggles covering Volume (`0%` / `>0%`), Bluetooth, USB DAC, Wired headset, and Other Media / Audio Focus.
- **Onboarding Tutorial (`FirstLaunchGesturesTutorial.kt`):** Added the **`Volume on the Seekbar`** card (4 cards total).

## v1.0.3-nightly.2: Fix `CrateDiggingAndPolishTest` (21 → 22), Animated `67%` Seesaw Hands, `DAZZC1:` Compact QR, `AbCompareQuips` & Cloudflare Worker Scaffold

- **Fixed `CrateDiggingAndPolishTest`:** Updated `PlayerDockAction.entries.size` assertion from `21` → **`22`** (only failure out of 305 tests in `v1.0.3-nightly.1` CI).
- **Animated `67%` Easter Egg (`AbCompareResultsCard.kt`):** Emoji-only **`🫴  🫴`** seesaw (right hand flipped horizontally with `scaleX = -1f`, right rises first and left rises as it drops).
- **`DAZZC1:` Compact QR + 5,000-Entry `.dazzl` File Pack (`LeaderboardPackCodec.kt`).**
- **Cloudflare Workers + D1 Global Leaderboard Scaffold (`leaderboard-worker/`, `CloudflareLeaderboardClient.kt`, `docs/LEADERBOARDS-SETUP.md`).**
- **Expanded Quips & Suffixes (`AbCompareQuips.kt`, `AbCompareEngine.kt`):** 50 lines each for spoiler/perfect/zero + 28 extra mode/difficulty suffix lines.

## v1.0.3-nightly.1: Rolled Patch After `.9`, Shareable A/B Results Card, `ABX %` Leaderboard & `DAZZL1:` Group QR Pack

- **Patch Roll (`AGENTS.md` scheme):** Rolled `v1.0.2-nightly.9` → **`v1.0.3-nightly.1`** (`versionCode = 26`).
- **Shareable A/B & ABX Results Card (`AbCompareResultsCard.kt`):** HIG squircle report card with accuracy `%`, animated `HigProgressArc`, Rank Title & XP, exact binomial p-value & verdict, `BlindResultTaunts.pickContextual(...)`, and gallery **Save / Share** buttons reusing `ShareStatCardExporter`.
- **Unified `Dazz Wazzit!` + `ABX %` Leaderboard (`RecapLeaderboardStore.kt`):** Added `LeaderboardMetric.ABX_ACCURACY("ABX %")` and local best-score persistence.
- **Serverless Group-Leaderboard QR Codec (`LeaderboardPackCodec.kt`):** Compact deflated `DAZZL1:` format carrying up to 40 friends across **`Dazz Wazzit!`**, **`A/B & ABX`**, **`dazu!`**, and **`dazhu`** with order-independent CRDT max-merge.

## v1.0.2-nightly.9: Easter-Egg Taunts & Context-Aware `BlindResultTaunts.pickContextual`

- **Exact Score Easter Eggs (`AbCompareEngine.kt`):** `67%` → `"Six🫴 Seven🫳"`, `6%` → `"7️⃣"`, `68%` → `"68±"`, `69%` → `"nice"`, `42%` → `"🅾️"`.
- **Context-Aware Taunts (`BlindResultTaunts.pickContextual`):** Factors in `EQ ON`, `Loudness Match OFF`, `PRO 7s blitz`, `HARD locked controls`, `EASY 100%`, `Dual-DAC`, and `ABX`.

## v1.0.2-nightly.8: Fix `AbCompareSheet` Compile Issues + `Bypass All EQ & DSP` + 57 Spoiler Quips & Taunts

- **Fixed `.7` CI Errors (`AbCompareSheet.kt`):** Added `@OptIn(ExperimentalMaterial3Api::class)` for `HigSheet` and replaced `.background(higHairline())` with `.background(colors.separator.copy(alpha = 0.45f))`.
- **`Bypass All EQ & DSP` Toggle (`AbCompareEngine.kt`, `AbCompareSheet.kt`):** Default **ON** — turns off PEQ, GEQ, DazzU & DSP while keeping A/B loudness trim & route controls active.
- **Expanded Quips & Taunts (`AbCompareEngine.kt`):** Added 24 more lines across all tiers (now **57 total** spoiler quips & passive-aggressive taunts).

## v1.0.2-nightly.7: Fix `Dazz Wazzit!` Test Assertion + Passive-Aggressive `BlindResultTaunts` & `0%` `zeroTaunts`

- **Fixed `ExperienceOverhaulTests`:** Updated 3 assertions from `"Dazz wazz it!"` → **`"Dazz Wazzit!"`** (the only failure out of 302 tests in `.4` CI).
- **Added `BlindResultTaunts` & `zeroTaunts` (`AbCompareEngine.kt`):** Added `"Graphs won't help you now."`, passive-aggressive score-tiered win/loss taunts (including playful cheating accusations on `100%` scores), and a dedicated **`0%` tier** (*"0%? Uninstall the app lmaoo."*, *"Stick to streaming."*, etc.).

## v1.0.2-nightly.6: Scientific & Gamified **A/B / ABX Compare** Hub (Fixes `.5` Build, Spoiler Shield, Binomial p-Value, Difficulty Tiers, XP/Ranks & Lives)

- **Fixed `.5` CI compile issues (`AbCompareSheet.kt`, `NowPlayingComponents.kt`):** Corrected `Modifier.higPressable(onClick = ..., pressedScale = ...)` and swapped `CompareArrows` → `Icons.Outlined.GraphicEq`.
- **Persistent A/B Session Toggle (`AbCompareSheet.kt`):** Explicit **On/Off** switch at top so you can close the sheet and keep full playback controls while toggling A ↔ B.
- **Anti-Cheat Spoiler Shield (`BlindSpoilerMessages`):** `shouldMaskAudioSpoilers` (`active && blindMode && !revealed`) with 10 random cheeky quips for hiding specs, visualizers, lyrics, Audio Info, and Pipeline.
- **True ABX Testing & Binomial Statistics (`AbCompareEngine.kt`):** `AbxChoice.A / B / X`, exact one-tailed **binomial p-value** (`binomialTailPValue`), `confidenceLabel`, `scoreVerdict`, and per-trial `AbTrialRecord` history.
- **Challenge Modes & Gamification:** **`Short · 6 | Medium · 12 | Long · 20`** lengths (matching DazzU), **`Easy | Normal (25s) | Hard (12s, auto clip, controls locked) | Pro (7s blitz)`**, random clip offset (`pickRandomClipStartMs`), **XP, Rank Tiers (`Listener → Studio Master`), Streak Multiplier (`1×–3×`), and 3 Lives (`♥`)** in Hard/Pro.

## v1.0.2-nightly.5: HIG **A/B Compare** Hub (Format, Route, Dual-DAC & Full Blind Mode)

- **`PlayerDockAction.AB_COMPARE` (`PlayerUiConfig.kt`, `NowPlayingComponents.kt`):** Added the compact `A/B` swipebar action (also updated `"Trip"` → `"Rive"`).
- **Clean-Room A/B Engine (`AbCompareEngine.kt`, `AbCompareEngineTest.kt`):** Matches duplicate songs across formats/bitrates/sample rates via `CanonicalSongMatcher`, supports **`DualDacMode`** (`Single DAC` | `Dual-DAC A/B` | `Dual-DAC Mirror` *clock-locked*), **`AbRouteTarget`** (`Wired` | `USB DAC` | `Bluetooth` | `Wi-Fi / Cast`), **hands-free Auto-Switch Loop** (`Manual | 4s | 8s | 16s`), and **full Blind A/B masking** across Format, Route, and Dual-DAC labels with reveal & accuracy scoring.
- **HIG-Polished `AbCompareSheet.kt`:** Continuous squircle corners (`ContinuousRoundedShape`), obsidian grouped surfaces (`rememberHigColors()`), `0.5.dp` `higHairline()` separators, `HigType` typography, `higSnappySpring()` animated selection cards, `higPressable()` + haptics, and 5s red-shake double-tap `HigArmAndConfirmButton` blind score reset.

## v1.0.2-nightly.4: Monolith Refactors (−2,203 lines), Auto-Reopen After Update, HIG Standardization, Right-Side Scroll Margin & Conditional Leaderboards

- **Monolith Refactors (−2,203 lines, zero behavior change):**
  - **`SettingsScreen.kt` (`4,830 → 3,968`, −862 lines):** Extracted `SettingsDiagnosticsCards.kt` (`DiagnosticsActionRow`, `DiagnosticsOverviewCard`, `DiagnosticsLocationCard`, `DiagnosticsOperationsCard`) and `SettingsLyricsSection.kt` (`LyricsFontScaleSliderCard`, `UiSoundVolumeSliderCard`, `LyricsCustomizationSection`).
  - **`Streaming.kt` (`3,443 → 2,300`, −1,143 lines):** Extracted `StreamingScrobblingCard.kt`, `StreamingDiscordCard.kt`, and `StreamingConnectCards.kt` (`MuzoConnectCard`, `SpotifyConnectCard`).
  - **`DazzWazzItScreen.kt` (`1,690 → 1,492`, −198 lines):** Extracted `DazzWazzitLeaderboardTab.kt`.
- **Auto-Reopen After In-App Update (`PackageReplacedReceiver.kt`, `InAppApkInstaller.kt`, `AndroidManifest.xml`):** Listens for `MY_PACKAGE_REPLACED` after an in-app install (10-minute scoped flag), attempts direct `MainActivity` relaunch, and posts a high-priority 1-tap **"Dazz It! updated"** notification fallback for Android 10–15 background launch restrictions.
- **Settings Right-Side Scroll Margin (`SettingsScreen.kt`):** Added extra right-side padding on the category list and `36.dp` end padding on all 5 inline sliders, plus a non-blocking `SettingsRightEdgeScrollRail` fade-in scroll pill so thumb-scrolling on the right edge never accidentally drags sliders.
- **Standardized `Switch` & `Checkbox` → `ui/hig/`:** Replaced all remaining stock `Switch(...)` calls with `HigSwitch` and added `HigCheckbox` (circular animated fill + `HigCheckmark` + haptic tick) replacing all 4 stock `Checkbox(...)` sites. (**0** stock `Switch` or `Checkbox` left.)
- **Renamed `"Dazz Wazz It!"` → `"Dazz Wazzit!"` & Conditional Friend Leaderboards (`RecapLeaderboardStore.kt`, `DazzWazzItScreen.kt`, `DazzWazzitLeaderboardTab.kt`):** Added zero-server local `DAZZ1:...` competitor store; the **`Ranking`** tab appears inside `Dazz Wazzit!` **only when `competitors.isNotEmpty()`** with a Wrapped-style `"Top XX.X% Listener"` hero card, `HigProgressArc`, `HigSegmentedControl` (`Minutes | Streak | Lossless %`), and 5s red-shake double-tap `HigArmAndConfirmButton` remove.
- **Karaoke & Melody Karaoke 30–185 Hz Vsync Upgrade (`KaraokeSyncPrefs.kt`, `LyricsComponents.kt`, `SettingsLyricsSection.kt`, `KaraokeSyncPrefsTest.kt`):** Replaced discrete ~15fps ViewModel polling with `withFrameNanos` interpolation (`DEFAULT_LATENCY_LEAD_MS = 40`), pace-adaptive bounce speed, zero-relayout `graphicsLayer` ball motion, draw-phase-only playhead & wipe rendering, inline `−25ms / +25ms` nudge bar, and a Global Karaoke Offset slider in Settings.
- **Optional `dazu!` & `dazhu` Global Offsets (`RhythmSyncPrefs.kt`, `DazuOsuVisualizerScreen.kt`, `DazhuGdVisualizerScreen.kt`, `SettingsLyricsSection.kt`):** Added `-500 ms` to `+500 ms` global offset sliders (both default **`0 ms`** — existing `dazu!` timing completely unchanged).
- **`dazhu` Clean-Room Physics & Visual Juice Upgrade (`DazhuGdVisualizerScreen.kt`):** Added **240 Hz fixed-timestep physics accumulator** (monotonic `dt`, consistent across 30–185 Hz displays), **110 ms jump buffer**, **75 ms coyote time**, **jump pad auto-bounce & ±90 ms orb forgiveness**, Ship/UFO wall-velocity zeroing, UFO edge-only tap hop, tighter spike hitboxes, pre-allocated reusable `Path` instances, mirrored ceiling deck & neon rail, world-synced foreground speed ticks, 2-pass glowing neon spikes, tapered triangular sawblade teeth, beat-kick camera zoom pulse & crash screen shake, dual-pass glow trail, and velocity-tilted Wave/Ship/UFO vehicles.
- **BPM-Aware Phrase Map Generator & Real Map Imports (`DazhuLevelGenerator`, `ImportedOsuStore.kt`, `DazhuCourseImporter.kt`, `DazuOsuVisualizerScreen.kt`, `PlayerUiStudioScreen.kt`):** Replaced hardcoded `500 ms` fallback beats with real BPM spacing + phrase-aware energy curves (verse/build/drop/breather); wired `.osu`/`.osz` imports to persist and actually drive `dazu!`; added open JSON/CSV custom course importer that persists and drives `dazhu`.

## v1.0.2-nightly.3: 4 New Seekbar Styles & `seekbarFollowPlayhead` Toggle

- **4 New Audiophile Seekbar Styles (`SettingsRepository.kt`, `NowPlayingComponents.kt`, `PlayerUiStudioScreen.kt`):** Added **`Glow Beam`** (luminous gradient line + halo), **`Tape Ruler`** (analog tick marks + marker needle), **`Dot Matrix`** (LED dot array), and **`Curve Arc`** (gentle U-curve ribbon), all with 1:1 tap/drag seeking.
- **`Follow Playhead` Toggle (`SettingsRepository.kt`, `DazzitViewModel.kt`):** Added independent `seekbarFollowPlayhead` preference (default `true`) so any seekbar style can be paired with either scrolling or fixed playhead behavior.
- **PEQ → GEQ Converter & Compatibility Rounding (`PeqToGeqConverter.kt`):** Samples summed `Biquad` magnitude response at ISO 10-band octave or 31-band 1/3-octave centers with auto-preamp and rounded `GraphicEQ:` / APO export (default 1 decimal).

## v1.0.2-nightly.2: Play Alongside Other Apps, Upgraded Widgets + Volume/Rive, `HigArmAndConfirmButton` & Pipeline Pulse

- **Play Alongside Other Apps (`PlaybackService.kt`, `SettingsRepository.kt`, `DazzitViewModel.kt`, `SettingsScreen.kt`, `MainActivity.kt`):** Off-by-default toggle that abandons/skips exclusive `AudioFocusRequest` so Dazz It! keeps playing without pausing or ducking when other apps play audio.
- **Nightly Updater Default (`GitHubReleaseUpdater.kt`):** Auto-defaults `loadChannel(...)` to `UpdateChannel.NIGHTLY` when `BuildConfig.VERSION_NAME` contains `"nightly"`.
- **Release Naming Scheme (`AGENTS.md`):** Documented permanently for posterity (`v1.x.x-nightly.1..9` rolling patch at `.9`, `vN.x.x-beta.1..9` on major bumps, `vX.Y.Z` for stable promotions).
- **Library Polish (`LibraryScreen.kt`):** Removed redundant top-right `Mixed / Online / Local` pill switcher; updated sub-page switcher to show ~3 full tabs with left/right edge gradient fade slivers (`maxWidth / 3.25f`).
- **Safety Controls (`HigArmAndConfirmButton.kt`):** Added Apple-style 5s red-shake double-tap button and Poweramp-style `HigTrackDeleteDialog` (`Delete File` far left vs `Remove Entry`).
- **Rive Rename:** Renamed `"Trip"` → **`"Rive"`** (*Ride + Drive*) with a `Generate` button on the Rive Playlist widget.
- **Upgraded Home-Screen Widgets (`DazzitCompanionWidgets.kt`, `DazzitVolumeWidgetProvider.kt`, `DazzitWidgetPrefs.kt`, `widget_dazzit_*.xml`, `bg_widget_obby.xml`, `AndroidManifest.xml`):**
  - Replaced static stub companion widgets with **live Now Playing Player widget** (title, artist, format badge, live progress bar, real Prev / Play-Pause / Next controls), **Home Hub widget** (live track + Play/Pause & Recap pills), **Library quick-jump widget** (Songs / Albums / Artists / Playlists), and **interactive Volume widget** (live `%`, bar fill, `−` / `Mute` / `+` buttons).
  - Added `bg_widget_obby.xml` (OLED obsidian glass) and `DazzitWidgetPrefs.kt` per-widget customization store (`shellTheme`, `accentHex`, `backgroundAlphaPercent`, `cornerRadiusDp`, `showCodecBadge`, `showProgressBar`, `targetLabel`).

## v1.0.2-beta.1: New Naming Scheme, **DazzU** Adaptive A/B Sound Profile & GEQ → PEQ Converter

- **New Version Scheme:** Rolled patch version cleanly to **`v1.0.2-beta.1`** (`v1.0.2-beta.1 → .9 → v1.0.3-beta.1`) so GitHub Releases and SemVer always sort newest first.
- **DazzU Clean-Room Adaptive A/B Sound Profile (`SoundProfilePreferenceEngine.kt`, `DazzUSoundProfileScreen.kt`):** Blind A/B listening test with configurable depth (**`Quick` 6 / `Standard` 12 / `Deep` 20 rounds**), 7 psychoacoustic bands, equal-loudness gain compensation, binary-search step narrowing, neutral **"Same"** convergence, live APO preview callback, and auto negative preamp (`-maxBoostDb - 0.5 dB`). Shared across **`Daxx`** & **`Obby`**.
- **ISO Constant-Q GEQ → PEQ Converter (`GeqToPeqConverter.kt`):** Computes standard constant-Q (`sqrt(2^(1/N)) / (2^(1/N) - 1)`), merges adjacent same-direction bands to reduce ringing, assigns low/high shelves at extremes, calculates safe negative preamp headroom, and outputs import-ready Equalizer APO text.

## v1.0.1-beta.15: Canonical Play-Count Duplicate Merging, `LibrarySortBy.PLAY_COUNT`, Updater `per_page=50` & Unit Test Fix

- **Canonical Duplicate Song Matcher (`CanonicalSongMatcher.kt`):** Normalizes `(title, artist)` across case, punctuation, and release qualifiers (`(Remastered)`, `(Single Version)`, `[Live]`, etc.) to merge play counts across local files, streamed tracks, and alternate album editions while preserving isolated per-file play counts.
- **`LibrarySortBy.PLAY_COUNT` (`LibraryUiConfig.kt`):** Added `PLAY_COUNT` to the main Library sort picker.
- **GitHub Updater Hardening (`GitHubReleaseUpdater.kt`):** Fixed root cause where **`beta.9` reported "up to date"** even with `beta.12` published — GitHub's `/releases` API sorted `v1.0.1-beta.9` ahead of `v1.0.1-beta.12` lexicographically (`'9' > '1'`), and `list.firstOrNull()` picked `beta.9`! Now uses `list.maxWithOrNull { a, b -> compareSemver(a.tag_name, b.tag_name) }` with `per_page=50`.
- **Subtle Gradient Battery Bar (`StitchChrome.kt`):** Replaced the hard-edged nav bar battery box with a soft horizontal gradient aura (`0.11f → 0.05f → transparent`) and sleek 2dp rounded gradient capsule strip.
- **Tutorial Copy Polish (`FirstLaunchGesturesTutorial.kt`):** Updated `"Make the Bar Yours"` → **`"Raise the bar yourself!"`**.
- **Unit Test Fix (`OverhaulFeaturesTest.kt`):** Updated `swapRomanizationAsMain` default assertion to `assertTrue` matching `v1.0.1-beta.13` (fixes the single failing test out of 299 in `beta.13` CI).

## v1.0.1-beta.14: `"Karaoke"` Rename & New `"Melody Karaoke"` Pitch-Guide Mode

- **Renamed `"Japanese Karaoke"` → `"Karaoke"` (`LibraryUiConfig.kt`):** Kept enum ID `JAPANESE_KARAOKE` untouched so saved user preferences never reset.
- **New `"Melody Karaoke"` Mode (`LibraryUiConfig.kt`, `LyricsComponents.kt`):** Added `MELODY_KARAOKE("Melody Karaoke", "Guide")` featuring horizontal staff lines with orange melody note bars & gliding white playhead, secondary ruby text rendered above the main line, stacked 2-line stanza, and left-to-right red highlight wipe.

## v1.0.1-beta.13: De-Branded UI Labels, `Stage Overlap` Lyric Mode & Romanized-as-Main Default ON

- **De-Branded User-Facing Labels (`LibraryUiConfig.kt`, `LyricsConfig.kt`, `PlayerUiConfig.kt`, `AppUiShellHost.kt`):** Replaced third-party brand labels in UI copy while keeping enum IDs/DataStore keys unchanged so saved settings never reset (`"Apple Flow"` → **`"Dazzle Flow"`**, `"Apple Music"` → **`"Dazzle"`**, `"Apple-Style Blurred"` → **`"Dazzle Blurred"`**, `"Portable Walkman"` → **`"Portable Deck"`**, `"XMB Crystal"` → **`"Daxx Crystal"`**, removed `"Sony PS3 / PSP Go"`).
- **New `Stage Overlap` Lyric Style Entry (`LibraryUiConfig.kt`):** Added `STAGE_OVERLAP("Stage Overlap", "Layer")` for the stacked crossfade karaoke-overlap look from the reference clip.
- **Romanized as Main Text Default ON (`SettingsRepository.kt`):** Flipped `swapRomanizationAsMain` default from `false` → **`true`** so romanized lyrics display large on top when available.

## v1.0.1-beta.12: First-Launch Gestures Tutorial & 1-Tap Bottom Bar Slot Remap Picker

- **First-Launch Swipe Gestures Tutorial (`FirstLaunchGesturesTutorial.kt`, `MainActivity.kt`):** Added a sleek, skippable 3-card onboarding sheet (using `HigMaterial.Thick`, `HigButton`, and `Dazzit!` voice) shown once after the shell picker across both `Daxx` and `Obby`. Teaches Play/Pause swipe skip, Queue & Shuffle shortcuts, and Player UI Studio customization.
- **1-Tap Slot Remap Picker (`PlayerUiStudioScreen.kt`):** Tap any active button label (including **`Queue`**) inside `PlayerDockActionsCustomizerCard` to swap it in place with any other `PlayerDockAction` without losing its position.
- **Faster In-App APK Downloader (`InAppApkInstaller.kt`):** Replaced raw `HttpURLConnection` (HTTP/1.1, 32 KB unbuffered writes) with **OkHttp (HTTP/2)** + **256 KB buffered streaming** (`BufferedOutputStream`) + `80ms`-throttled progress callbacks.

## v1.0.1-beta.11: Auto-Update `BETA` Default Fix, `Up Next | History` in QueueSheet, Dock Button Sizing & Recap Leaderboard Codes

- **Auto-Update Popup Fix (`GitHubReleaseUpdater.kt`, `MainActivity.kt`):** Default `loadChannel(...)` to `UpdateChannel.BETA` when running a `beta` build (fixes pre-releases being ignored by `STABLE` default), and re-trigger launch update check on `(splashOverlayActive, showFirstLaunchShellPicker)`.
- **Apple Music-Style `Up Next | History` inside `QueueSheet` (`NowPlayingComponents.kt`):** Added a draggable `HigSegmentedControl` (`Up Next` / `History`) at the top of `QueueSheet` (shared across **every** player deck), showing recent `playLog` entries with lossless codec coloring, and upgraded the Auto-Continue `Switch` to `HigSwitch`.
- **Bottom Player Dock Button Sizing (`SettingsRepository.kt`, `DazzitViewModel.kt`, `PlayerUiStudioScreen.kt`):** Added `playerDockButtonScale` (`75% → 140%`) slider inside Player UI Studio alongside customizable `PlayerDockAction` reordering (which already includes `Queue` & `Up Next`).
- **Zero-Server Friends Leaderboard Code (`RecapLeaderboardCode.kt`):** Added compact Base64 JSON encoder/decoder (`DAZZ1:...`) for anonymized recap comparison `(handle, totalMinutes, streakDays, losslessPct, topArtist, topTrack)`.

## v1.0.1-beta.10: Seamless Nav & Morphing Pills (`Daxx`/`Obby`), Artwork Video Toggle, Stream Quality & Dazz Wazz It! Overhaul

- **Seamless Navigation & Liquid Morphing Pill (`MainActivity.kt`, `ObbyShellChrome.kt`, `StitchChrome.kt`):** Added `saveState = true` + `restoreState = true` to `navigateTopLevel(...)` so tab switching preserves scroll/state. Upgraded Home / Library / Settings transitions to directional spring glide (`±6%` / `∓5%`) + subtle depth scale (`0.985f → 1f`). Added a **dual-edge liquid morphing selection capsule** to both `ObbyFloatingIconNavBar` and `StitchPrimaryNavBar` and removed the boxy Android ripple from `Daxx`.
- **Track Artwork Video Playback (default OFF) (`SpotifyCanvasLayer.kt`, `SettingsRepository.kt`, `SettingsScreen.kt`):** Added `trackArtworkVideoEnabled` (default `false`) supporting local `.mp4` `content://` / `file://` loops, Spotify Canvas (`canvaz-cache`), and muted YouTube Music fallback URLs.
- **Streaming Quality Pickers (`SettingsRepository.kt`, `DazzitViewModel.kt`, `SettingsScreen.kt`):** Added separate **Wi-Fi** (`High` default) and **Cellular** (`Med` default) `StreamQuality` pickers (`Auto / Low / Med / High / Best`) using draggable `HigSegmentedControl`.
- **Dazz Wazz It! Overhaul (`DazzWazzItScreen.kt`, `ShareStatCardExporter.kt`):** Animated breathing/drifting hero cover (correlated strictly by `title` + `artist` to the featured track, never mismatched artwork/names) with `Obby` OLED `#000000` parity, draggable `HigSegmentedControl` tab switcher, **All-Time vs Last 30 Days** compare toggle, expanded **4 → 10 story slides** (Discovery vs Loyalty, 24h Rhythm & Streak, Sonic Archetype, Top Genres, Artist Sprint, Collector's Card), and one-tap **Save Image** (`Pictures/DazzIt`) + **Share Screenshot** of any page!

## v1.0.1-beta.9: Persistent Update Download Tracker, Apple `HigProgressBar` / `HigProgressArc` & Refactoring Pass

- **Apple Progress Primitives (`HigProgressBar.kt`):** Added spring-animated capsule linear `HigProgressBar` (downloads, updates, scans, backups) and semicircle `HigProgressArc` (meters/gauges), plus semantic **`HigProgressTone`** (`Accent` = theme `primary`, `Success` = `#30D158`, `Warning` = `#FF9F0A`, `Critical` = `#FF453A`). Wired semantic health-bar tones into Audio Fidelity Score (`XmbAudioPipeline.kt`) and Stream Receiver Buffer Health (`StreamReceiverScreen.kt`).
- **Persistent In-Window Update Download Tracker (`BackupAndUpdaterCards.kt`, `MainActivity.kt`, `SettingsScreen.kt`):** Upgraded `GitHubUpdateChangelogDialog` to `HigAlertDialog`. Tapping **Update** keeps the dialog open and morphs it into a live download tracker with percentage readout and spring-animated `HigProgressBar`, then hands off cleanly to Android's package installer.
- **Refactoring Pass (`NowPlayingDeckHost.kt`, `MainActivity.kt`, `ObbyShellChrome.kt`):** Extracted duplicated `when (uiState.settings.playerUiStyle)` blocks (route host + shared-element overlay) into a single `NowPlayingDeckHost.kt`, cutting **845 lines** from `MainActivity.kt` (`2,870 → 2,025`) while preserving every mechanical gate and `dazu!` drag-to-dismiss guard.
- **App-Wide `HigProgressBar` & Obby Parity (`ObbyShellChrome.kt`, `SmartLyricSyncSettingsCard.kt`, `XmbAudioPipeline.kt`, `DiagnosticsToolsSheets.kt`, `InnerTubeLoginScreen.kt`, `SpotifyLoginScreen.kt`, `StreamReceiverScreen.kt`, `AGENTS.md`):** Replaced all 6 determinate `LinearProgressIndicator` calls plus `ObbyFloatingMiniplayer`'s raw progress bar with spring-animated `HigProgressBar`, and documented the **all-shell parity rule** (`Daxx` & `Obby` updated together) in `AGENTS.md`.

## v1.0.1-beta.8: Launch Update Popup, Max-Res Spectrogram & Faster Live Spectrograph, and Dazzer Points v2

- **Launch Update Popup (`MainActivity.kt`):** Runs a silent once-per-launch `GitHubReleaseUpdater.checkLatestRelease(...)` after splash (respecting saved Update Channel, Later snooze, and Never Remind) and pops up `GitHubUpdateChangelogDialog` with direct **in-app APK download + install**.
- **Max-Res Spectrogram & Faster Live Spectrograph (`DetailedAudioAnalyzer.kt`, `AudioPipelineVisualizers.kt`):** Upgraded static analysis spectrogram from `96×80` @ `1024-pt FFT` → **`512×256` @ `4096-pt FFT`** (~17× more pixels, 4× finer frequency separation). Upgraded live Audio Pipeline spectrum from `160` → **`320` bins**, static pipeline spectrogram from `64` → **`256` bins**, doubled rolling column update rate (`% 2 == 0`), and sharpened transient attack/decay ballistics.
- **Dazzer Points v2 (`DazzerPoints.kt`):** Kept `S+ / S / A+ / A / B+ / B / C / D` labels, eliminated sr/bit-depth double-counting, added real codec efficiency weighting (`Opus ×1.45`, `AAC ×1.20`, `OGG ×1.15`), raised mastering dynamics weight to `45/100`, and increased clipping penalty to `−12 pts`.

## v1.0.1-beta.7: `dazu!` Game Sounds (`Both/Hit/Miss/Off`), Miss `X` & Burst Animations, and `PCM → DSD64` Settings Toggle

- **Clean-Room `dazu!` Sound Synth (`DazuSoundSynth.kt`, `PlayerUiConfig.kt`, `PlayerUiStudioScreen.kt`, `DazuOsuVisualizerScreen.kt`):** Replaced `ToneGenerator` beep with off-thread synthesized PCM hit click + soft descending miss thud (100% original clean-room audio). Renamed **"Hit Sounds"** to **"Game Sounds"** with a 4-way draggable `HigSegmentedControl` (**`Both` / `Hit` / `Miss` / `Off`**).
- **`dazu!` Visual Hit/Miss Animations (`DazuOsuVisualizerScreen.kt`):** Added animated falling/shaking red **`X`** miss indicator and punchy double hit-burst rings for manual & autoplay feedback.
- **PCM → DSD64 Settings Toggle (`SettingsScreen.kt`, `PcmToDsdModulator.kt`):** Added an off-by-default **`PCM → DSD64`** toggle inside **Settings → DAC / Audio Output → DSD Output Mode** (honestly labeled `Processing`; `rust-core/src/fidelity.rs` untouched). *Owner hardware note: DSD up to **DSD512** is confirmed supported, with possible support up to **DSD1024** (`PcmToDsdModulator.oversamplingRatio` is already parameterized).*

## v1.0.1-beta.6: `dazu!` Fitts's-Law Aim Mistakes & Autoplay Scoring, Segmented Discord Status & Roadmap Sync

- **`dazu!` Auto-Cursor Aim & Timing (`PlayerUiConfig.kt`, `OsuBeatmapEngine.kt`, `DazuOsuVisualizerScreen.kt`):** Added deterministic Fitts's-Law **overshoot**, **undershoot**, **lateral arc drift**, visible **miss pull-off** outside the circle radius on lower tiers, and `autoCursorHitTimingDeltaMs(...)` wired directly into autoplay **`300 / 100 / 50 / MISS`** popups. **Pro** stays 95–100% accurate with subtle late-click bias; **Danser** & **Dacker** stay 100% SS autoplay.
- **Segmented Controls (`Streaming.kt`):** Upgraded Discord Playing & Paused status selectors to draggable `HigSegmentedControl`.
- **Roadmap Sync (`BRIEF.md`):** Moved remote receiver controls (`controlDacIt`) out of P9 since they are already implemented.

## v1.0.1-beta.5: In-App APK Updater, Audio Pipeline Pull-Up Sheet & YouTube Avatar Fix

- **In-App APK Downloader & Installer (`InAppApkInstaller.kt`, `AndroidManifest.xml`, `file_paths.xml`, `SettingsScreen.kt`):** Downloads the ABI-matched `.apk` directly into `cacheDir/updates/` with live `%` progress, handles `REQUEST_INSTALL_PACKAGES` permission prompt on Android 8+, and launches Android's package installer via `FileProvider`. *(For any future Google Play flavor, exclude `REQUEST_INSTALL_PACKAGES`.)*
- **Audio Pipeline Pull-Up Sheet (`XmbAudioPipeline.kt`):** Changed `skipPartiallyExpanded = true → false` so the Audio Pipeline opens as a compact half-height pull-up window first (like Info).
- **YouTube Sign-In Avatar (`MusicLogin.kt`, `Streaming.kt`):** Normalized protocol-relative `//lh3...` avatar URLs to `https://...`, auto-retried `refreshAccountProfile()` when signed in with a blank avatar, and kept the initial letter underneath `AsyncImage` so the pill never renders blank.

## v1.0.1-beta.4: `dazu!` Stability, Stream Cache Slider, Discord/Libre.fm Fixes, Segmented Controls & Apple Settings Margins

- **`dazu!` Mid-Song Jump Fix (`DazuOsuVisualizerScreen.kt`):** Locked `osuBeatmap` per `(track, duration, tier, approachSpeed, circleScale)` so live `measured` telemetry updates never wipe, renumber, or teleport visible circles/sliders mid-song (first scan upgrades only future objects past `sourceMs + 1600ms`).
- **Stream Cache Limit Slider (`Policy.kt`, `SongCache.kt`, `StorageAndSyncSettingsCards.kt`):** Replaced broken GB chips with a smooth slider (`50 MB → 10 GB → ∞ Unlimited`), editable custom MB number box, and `∞` chip.
- **Discord & Libre.fm Fixes (`DiscordPresenceClient.kt`, `Streaming.kt`):** Fixed Discord status/button updates when linked/connected; added editable **Activity Name (`"Listening to ..."`)** input bound to `config.appName`; removed unnecessary `Shared Secret` field for **Libre.fm** (kept for Last.fm).
- **Update Channel & Apple Margins (`BackupAndUpdaterCards.kt`, `SettingsScreen.kt`):** Upgraded Update Channel (`Stable / Beta / Nightly`, persisted via `SharedPreferences`) to draggable `HigSegmentedControl`, and applied Apple inset-grouped spacing (`20dp` horizontal, `18dp` section gaps, airy `SectionHeader` padding).

## v1.0.1-beta.3: `Obby` Full-App Shell (`Daxx` / `Obby`), Floating Chrome & Clean-Room Foundations

- **Shell Registry & First-Launch Picker (`AppUiShellHost.kt`, `ObbyShellChrome.kt`, `MainActivity.kt`):** Renamed `XROSS_MEDIA_BAR` display title to **`"Daxx"`** and added **`AppUiShell.OBBY` (`"Obby"`)**. Added `FirstLaunchShellPickerDialog` (`ObbyShellPrefs`) shown once after splash; picking **`Obby`** on first startup auto-pairs Player UI with **Dazzle (`APPLE_MUSIC`)**.
- **Obby Floating Capsule Chrome (`ObbyShellChrome.kt`, `StitchChrome.kt`):** Added icon-only frosted-glass `ObbyFloatingIconNavBar` (`HigMaterial.Thin` + root `HazeState` blur + haptics) and floating `ObbyFloatingMiniplayer` (`HigMaterial.Regular`, live bottom progress edge, `VelocityTracker` swipe-skip / flick-dismiss) wired cleanly inside `StitchPrimaryNavBar` and `StitchMiniplayerCard` while keeping `Daxx` untouched.
- **Obby OLED Obsidian Chrome (`HomeScreen.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`, `AlbumDetailScreen.kt`, `ArtistDetailScreen.kt`):** Pure OLED `#000000` backgrounds under `Obby` (dropping `XmbSilkWaveBackdrop` on Settings), plus `HigLargeTitleBar` on Home and Library — all 9 Player decks, 7 Library renderers, `rust-core/`, `OutputStatus`, Open Reel swipe-pause rules, and `dazu!` stay untouched.

## v1.0.1-beta.2: Apple Fluid Motion, 1:1 Momentum & HIG Chrome Pass

- **Core Motion & HIG Primitives (`DazzitMotion.kt`, `HigTokens.kt`, `HigCheckmark.kt`, `HigSwitch.kt`, `HigNavigation.kt`, `HigMenu.kt`, `HigSheet.kt`):** Added `projectMomentumPx`, `rubberBandPx`, and `momentumSpringSpec`; replaced `HigCheckmark`'s fixed `tween(260)` with `higSnappySpring()`; upgraded `HigSwitch` to `graphicsLayer { translationX }` with haptic ticks; added 1:1 horizontal drag-scrubbing with velocity handoff and haptics to `HigSegmentedControl`; added haptics to `HigMenuItem`; and added `HigAlertDialog` / `HigSimpleAlertDialog` + optional `modifier` on `HigSheet`.
- **Root Chrome, Haze Blur & Miniplayer (`MainActivity.kt`, `StitchChrome.kt`):** Wired root `HazeState` via `LocalHigHazeState` + `.higBlurSource(...)` so frosted-glass blur activates app-wide (auto-disabled under `LocalDeepPerformanceMode`); replaced `NavHost` tab `tween` fades with directional spring slide+fade; upgraded player overlay drag-dismiss with upward `rubberBandPx`, exponential-decay momentum projection, and `initialVelocity` spring handoff; replaced 2 root `AlertDialog`s with `HigSimpleAlertDialog`; and added `VelocityTracker` + `10.dp` hysteresis + haptics + spring fades to `StitchMiniplayerCard`.
- **Library UI Feel Only (`LibraryArcViews.kt`, `CoverFlowCarousel.kt`, `LibrarySpatialViews.kt`, `LibraryScrollbar.kt`):** Replaced fixed-duration `iceGlideKeyframes` settles with `momentumSpringSpec` + `initialVelocity` handoff, replaced hard one-step/edge clamps with `rubberBandPx`, and added thumb spring scaling + haptic ticks on `LibraryWrapScrollbar` — zero visual layout changes.
- **Player UI Feel Only (`CdPlayerNowPlayingScreen.kt`, `CdTrayNowPlayingScreen.kt`, `CassetteNowPlayingScreen.kt`, `VinylNowPlayingScreen.kt`, `OpenReelNowPlayingScreen.kt`, `AppleMusicNowPlayingScreen.kt`, `LyricsComponents.kt`, `MorphingPill.kt`):** Upgraded swap/transition `tween`s to interruptible damped/momentum springs. Strictly preserved all visual layouts, `rust-core/`, `OutputStatus` fidelity logic, Open Reel unmounted swipe-pause rules, and `dazu!` / `dazhu`.
- **De-Androidified Chrome (`SettingsDialogs.kt`, `Streaming.kt`, `DspRackComponents.kt`, `PeqScreen.kt`, `ProbeScreen.kt`, `OfflinePanel.kt`, `StorageAndSyncSettingsCards.kt`, `BackupAndUpdaterCards.kt`, `SmartLyricSyncSettingsCard.kt`, `LibrarySettingsComponents.kt`, `DacItPanel.kt`, `StreamReceiverScreen.kt`, `DiagnosticsToolsSheets.kt`, `DixxitMixerSheet.kt`, `OutputCastWidditSheet.kt`):** Replaced 43 stock `Switch`es, 3 `RadioButton`s, and 12 `ModalBottomSheet`s with `HigSwitch`, `HigCheckmark`, and `HigSheet` (keeping Dazz It!'s dark audiophile identity and theme-blue accent).

## v1.0.0-beta.2 (Started): DAP Direct Output (Internal Wired DAC Rate-Match & Vendor HAL Hint)

- **Permanent Apple Motion & Polish Rules (`AGENTS.md`):** Added an `Apple Motion & Polish` section translating `.agents/skills/apple-design/SKILL.md` and `docs/HIG-AUDIT.md` into idiomatic Kotlin + Jetpack Compose (`spring`, `Animatable`, `AnchoredDraggable`, `pointerInput` + `VelocityTracker`, `graphicsLayer`, `ui/hig/` primitives, `DazzitMotion.kt`), locking boundaries around `rust-core/`, `OutputStatus` fidelity, Open Reel swipe-pause rules, `dazu!`, and Player/Library layouts, and defining guidelines for de-Androidifying general app chrome while preserving Dazz It!'s dark audiophile identity. (Note: only `apple-design` was present under `.agents/skills/`; `apple-design-hig` was not found, so existing repo HIG specs in `docs/HIG-AUDIT.md` and `ui/hig/` were referenced.)
- **Automatic Updater Repo & Pill Preview Cleanup (`GitHubReleaseUpdater.kt`, `SettingsRepository.kt`, `SettingsScreen.kt`):** Defaulted `githubUpdaterRepoSlug` to `androidoreo8/Dazz-It-` (with fallback to `DEFAULT_REPO_SLUG` when blank) so updates work automatically without manual repo entry, and removed the **Update Pill Preview** toggle from Settings.
- **DAP Direct Output (`DapDirectOutput.kt`, `LocalAudioEngine.kt`, `SettingsScreen.kt`):** Added clean-room internal DAC direct-output helper targeting Android DAPs (including **Surfans F20 Pro+**, FiiO, HiBy, Shanling, iBasso, Cayin, Walkman). Routes `AudioTrack` explicitly to wired/line outputs when no USB DAC is connected, keeps track-matched sample rate & bit depth, exposes an opt-in safe `AudioManager.setParameters(key=value)` vendor hint hook, and surfaces a live diagnostic report under **Settings → DAC / Audio Output → DAP Direct Output** (searchable via `dap`, `surfans`, `fiio`, `hiby`, `shanling`, `ibasso`, `rate-match`, `internal dac`). Keeps `rust-core/src/fidelity.rs` strictly honest (never fakes `"Bit-Perfect"`).

## Beta 1 Patch: Dazzer Points Breakdown Window, Theme-Blue Toggles & Unit Test Sync

- **Dazzer Points Breakdown Window (`DazzerPoints.kt`, `AudioCodecBadge.kt`, `NowPlayingComponents.kt`):** Enriched `DazzerPointsResult` with structured breakdown scores (`sourceScore`, `headroomScore`, `dynamicsScore`, `clippingPenalty`, technical metadata, and mastering notes). Added `DazzerPointsBreakdownDialog` with score bars, technical details, mastering notes, and inline **Off / Number / Grade / Both** display-mode chips — opened both by **tapping the Dazzer Points circle/pill** below the fidelity pill and from the new **Dazzer Points** card at the top of the player **Audio Info** (`FileInfoSheet`).
- **Theme-Blue Toggles (`HigSwitch.kt`):** Changed `HigSwitch`'s default `onColor` from iOS green (`rememberHigColors().systemGreen`) to `MaterialTheme.colorScheme.primary` so toggles match the app's main theme blue.
- **Update Channel Picker (`GitHubReleaseUpdater.kt`, `BackupAndUpdaterCards.kt`, `SettingsScreen.kt`):** Added **Stable / Beta / Nightly** channel selector (default **`Stable`**, persisted in `dazzit_updater_prefs`), wiring `/releases/latest` for Stable and `/releases?per_page=15` for Beta/Nightly.
- **Unit Test Sync (`CrateDiggingAndPolishTest.kt`, `DazuV3Test.kt`, `WaveLyricsVinylReelOverhaulTest.kt`):** Updated dock action count (`19` → `21`), `DazuProficiencyPreset` cycle (`PERFECT_SS_DACKER`), and Edge Deck landscape geometry expectations.

## Beta Prep: R8 Release Compaction (`62.64 MB → 25.60 MB`), Instant Indexing, Legal Docs, Player UI Audit Fixes & `Dac It` Swipebar Action

- **R8 Release APK Compaction (`app/proguard-rules.pro`, `app/build.gradle.kts`, `gradle.properties`):** Enabled `isMinifyEnabled = true` and `isShrinkResources = true` (keeping all ABIs/features and `-dontobfuscate` for readable beta stacks), added keep rules for UniFFI/JNA, `kotlinx.serialization`, Discord AIDL `com.discord.socialsdk.rpc.**`, Firebase, NewPipe/Rhino, Kuromoji, Coil, and MediaSession, excluded redundant META-INF/proto files, removed unused `img_splash_logo_1797308624502.jpg`, and converted the 2 largest drawables to WebP (`img_dac_artwork_1797111307415` 580 KB → 43.6 KB, `ic_dazzit_foreground` lossless 213 KB → 116.6 KB). Result: **`app-debug.apk` 62.64 MB → `app-release.apk` 25.60 MB (−37.04 MB / −59.1%)**.
- **Instant Indexing & Cold-Start Speed (`AudioHeaderReader.kt`, `LocalAudioEngine.kt`, `LibraryScanner.kt`, `LibraryIndexRepository.kt`, `DsdContainerParser.kt`, `DazzitViewModel.kt`, `MainActivity.kt`):** Added clean-room binary header reader (`FLAC`, `WAV`, `MP3/ID3v2`, `MP4/M4A/ALAC`, `OGG Opus/Vorbis`) wired as fast path in `LocalAudioEngine.inspectUri(...)`; made MediaStore + `.cue` + SAF scans genuinely parallel in `LibraryScanner.kt`; added `indexMutex.withLock` + single JSON encode with `encodeDefaults = false` in `LibraryIndexRepository.kt`; added O(1) `FileChannel.position(...)` seek for DSF ID3 tags in `DsdContainerParser.kt`; moved startup track/playlist/stats mapping off Main thread onto `Dispatchers.Default`; guarded `muzoConnect`/`handleDiscordOAuthRedirect` behind `intent?.data?.let { ... }`.
- **Open Reel Bottom-Player Skip Fix (`OpenReelNowPlayingScreen.kt`):** Tracks `lastKnownPlaying`; bottom-player skips auto-mount/thread/play **only** when playback was already playing (manual unmounted swipes stay paused).
- **Discord Artwork Fallback (`DiscordSocialRpcBridge.kt`):** Uses HTTP(S) `coverUrl` first, else fetches public artwork via `AnimatedArtworkResolver.fetchPublicArtworkUrl` with in-flight/cooldown/stale-track guards, else falls back to Dazz It! icon.
- **Player UI Settings Audit Fixes:** Reused singleton `Coil.imageLoader(context)` in `ArtworkColorStyling.kt`; gated `dazu!` combo HUD behind `cfg.interactiveMode && cfg.showComboHud`; fixed `XmbNowPlayingScreen.kt` `Silk Wave Overlay` & codec badge gates; wired `vinylCfg.tonearmFinish` in both Vinyl decks; wired real `rememberArtworkPalette(...)` colors for `MATCH_ALBUM_ART` in `VinylEdgeNowPlayingScreen.kt`; wired `backdropStyle` in `CoverFlowNowPlayingScreen.kt` & `AnalogPlayerChrome.kt`; widened Cover Flow `uiSize` clamp (`0.65f` → `0.50f`); made `dazu!` / `dazhu` obey `uiSoundsEnabled` in `UiSoundEngine.kt`.
- **Optional `Dac It` Swipebar Action (`PlayerUiConfig.kt`, `NowPlayingComponents.kt`, `MainActivity.kt`, `AnalogPlayerChrome.kt`, `CoverFlowNowPlayingScreen.kt`, `XmbNowPlayingScreen.kt`, `PlaybackNotificationFactory.kt`):** Added `PlayerDockAction.DAC_IT("dac_it", "Dac It")` (excluded from `DEFAULT_IDS`, navigates to `StreamReceiverRoute`).
- **Legal, Privacy & Docs (`PRIVACY.md`, `TERMS.md`, `README.md`, `SettingsScreen.kt`, `LyricsResolver.kt`, `MetadataAndArtResolver.kt`, `WidditAuthAndErrors.kt`):** Created `PRIVACY.md` and `TERMS.md` (maintainer `androidoreo8`, `jjjbal123@gmail.com`); updated `README.md` and resolver `User-Agent` URLs; removed PII from `WidditAuthAndErrors.kt` error logs; added **Privacy Policy / Terms / Report Issue** links and version/contact info in Settings → Security & Privacy.
- **Verified locally:** `:app:assembleRelease` **`BUILD SUCCESSFUL` in 17m 5s** (`25.60 MB`) and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`adb-HA29SVDN-jO8Rkm (2)._adb-tls-connect._tcp`, `Success`).

## Final Polish: Silent Full Platter Arm Drag, No Right-Limit Wrap Teleport & Trip Playlist Placements

- **Full Platter tonearm drag SFX (`VinylNowPlayingScreen.kt`):** Removed lift/drop sound effects during tonearm dragging over the vinyl grooves.
- **Edge Deck right-limit wraparound fix (`VinylEdgeNowPlayingScreen.kt`):** Unwrapped drag angle continuously around `outerAngleDeg` (`[-180..+180]`) before clamping so dragging past the right-side limit never snaps/teleports to the inner groove.
- **Trip Playlist placements (`PlayerUiConfig.kt`, `NowPlayingComponents.kt`, `HomeScreen.kt`):** Added **`TRIP_PLAYLIST`** (`"Trip"`) as an optional non-default swipebar action alongside the compact **`Trip Playlist`** pill on Home and the dialog inside **Library → Playlists**.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 6m 18s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C Complete: Widgets, Trip Playlist UI, Beatmap Picker, Local Canvas Picker & Cold-Start Defer

- **Cold-start smoothing (`DiscordSocialRpcBridge.kt`):** Deferred RPC IPC `bindService` by `650ms` past the first frame so the splash screen animation plays cleanly.
- **Styled Companion Widgets (`widget_dazzit_companion.xml`, `bg_widget_dazzit.xml`, `dazzit_*_widget_info.xml`, `DazzitCompanionWidgets.kt`, `AndroidManifest.xml`):** Added rounded dark companion widgets for **Home**, **Player**, and **Library** and registered all 3 receivers.
- **`.osu` / `.osz` Beatmap Picker (`PlayerUiStudioScreen.kt`):** Wired `Import Beatmap (.osu / .osz)` directly inside **dazu!** settings using `OsuBeatmapImporter`.
- **No-Login Local Canvas Picker (`PlayerUiStudioScreen.kt`):** Wired `Pick .mp4 / .gif` + `Clear` inside the **Theme Pack** tab using `AnimatedArtworkResolver`.
- **Trip Playlist UI (`LibraryScreen.kt`):** Added the **Trip Playlist** dialog inside **Library → Playlists** supporting free **OpenStreetMap/OSRM** Origin/Destination routing plus an offline manual minutes slider.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 2m 2s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.6: Smooth Edge Deck Tonearm Tracking & Faster Folder Scanning

- **Edge Deck tonearm drag tracking (`VinylEdgeNowPlayingScreen.kt`):** Added `isDraggingArmDirect` / `draggingArmAngleDeg` so dragging the tonearm from its parked position smoothly tracks the exact angle from the pivot to your finger (clamped between parked limit and inner groove) with zero teleporting to the vinyl edge.
- **Faster folder rescans (`LibraryScanner.kt`):** Tightened `collectCueFilesFromDirectory` `walkTopDown().maxDepth(6)` → `maxDepth(2)`.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 6s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.5: Tonearm Styles Fix, Dazzer Points Default Off & Settings Search Index

- **Vinyl Tonearm Styles (`PlayerStudioAppearanceCards.kt`, `PlayerUiStudioScreen.kt`, `VinylNowPlayingScreen.kt`, `VinylEdgeNowPlayingScreen.kt`):** Moved **Tonearm Styles** inside the bordered `VinylAppearanceCard` window, capitalized `"Tonearm finish"` → **`"Tonearm Finish"`**, and wired `vinylCfg.tonearmStyle` into **both** renderers so **Style 1** draws the S-curve bezier arm and **Style 2** draws the straight machined arm on both Full Platter and Edge Deck.
- **Dazzer Points Default Off & Settings Search (`DazzerPoints.kt`, `SettingsScreen.kt`):** Changed default `DazzerPointsState.displayMode` from `BOTH` → **`OFF`**, and added `dazzer`, `points`, `score`, `grade`, `badge`, `crash`, `log` to the Settings search matcher with a **Dazzer Points Badge** row in search results.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 20s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.4: Discord Reconnect Fix, Redundant Pill Prompt Cleanup, No-Login Canvas & Companion Widgets

- **Discord `"broken pipe"` reconnect (`DiscordSocialRpcBridge.kt`):** On `DeadObjectException` / broken pipe during `sendFrame`, silently unbinds, clears `connection`, queues the latest frame, and rebinds without surfacing error spam.
- **Removed redundant pill prompts (`DazzitViewModel.kt`):** Removed `transientStatus` banners on playback/shuffle mode cycling, like/unlike, gapless track advance, and Smart Sync toggle where the button/screen itself already reflects state.
- **No-login Canvas (`AnimatedArtworkResolver.kt`):** Added local per-track `.mp4`/`.gif` Canvas URI storage plus unauthenticated Apple/iTunes public high-res artwork URL lookup.
- **Companion Widgets (`DazzitCompanionWidgets.kt`):** Added `DazzitHomeWidgetProvider`, `DazzitPlayerWidgetProvider`, and `DazzitLibraryWidgetProvider` quick-launch `AppWidgetProvider`s.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 56s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.3b: Full Discord Rich Presence Metadata, Artwork & Immediate Idle Activity

- **Rich Presence Upgrade (`DiscordSocialRpcBridge.kt`, `DiscordPresenceClient.kt`):** Starts Rich Presence immediately when the app opens (displaying `"Navigating Dazz It!"` / `"Browsing library"` with elapsed timer before any song plays), includes customized `details`, `state`, `large_text` (`{album} · {codec} {sampleRate}`), `Paused ·` prefix when paused, real-time `start`/`end` playback timestamps, and `assets.large_image` when `track.coverUrl` is an HTTP(S) URL. Cleanly disconnects when toggled off.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 53s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.3: Official Discord Social SDK Native RPC Integration (`IDiscordRpcService`)

- **Discord Social SDK RPC (`app/libs/discord_partner_sdk.jar`, `DiscordSocialRpcBridge.kt`, `DiscordPresenceClient.kt`, `AndroidManifest.xml`, `app/build.gradle.kts`):** Extracted only the 59 KB official `discord_partner_sdk.jar` AIDL stub from `DiscordSocialSdk-1.11.25943.zip` (no 30 MB C++ voice library or microphone permissions). Added `DiscordSocialRpcBridge` binding directly to `com.discord/.socialrpc.DiscordRpcService` (verified live on Y700 Gen 3) to send official `SET_ACTIVITY` (`type = 2` Listening + details/state/timestamps) Rich Presence frames whenever playback updates. Logs connect/frame/close/error events to `PlaybackDiagnosticsLog`.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 2m 10s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.2c: Official Discord Social SDK PKCE Redirect & Token Exchange

- **Official Mobile Redirect URI & PKCE (`DiscordPresenceClient.kt`, `AndroidManifest.xml`, `DazzitViewModel.kt`, `MainActivity.kt`):** Switched to Discord Social SDK's required mobile redirect URI `discord-1585184957175963750:/authorize/callback` with `S256` PKCE (`code_challenge` / `code_verifier`). Wired `MainActivity.onCreate` / `onNewIntent` → `DazzitViewModel.handleDiscordOAuthRedirect` → `DiscordPresenceClient.exchangeOAuthCode` to exchange the authorization code at `/api/v10/oauth2/token`, store the access token encrypted, fetch `/api/v10/users/@me`, and display `Connected · <username>`.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 2m 7s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.2b: Official Discord App-First OAuth2 Deep Link (`discord://action/oauth2/authorize`)

- **Discord App-First Launch (`Streaming.kt`, `AndroidManifest.xml`):** Added `<package android:name="com.discord" />` and `<intent><action android:name="android.intent.action.VIEW"/><category android:name="android.intent.category.BROWSABLE"/><data android:scheme="https"/></intent>` to `<queries>`, registered `dazzit://discord/callback` intent filter on `MainActivity`, and switched **Sign in with Discord** to launch `discord://action/oauth2/authorize?...` directly into the installed Discord app first (verified via `dumpsys package com.discord` on Y700 Gen 3), with browser/Brave/Chrome/clipboard fallbacks.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 1s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.2: Discord OAuth2 Sign-In Button, `.osu`/`.osz` Importer & Trip Playlist Engine

- **Discord OAuth2 (`Streaming.kt`):** Replaced the old `Set Gateway Token` button with **Sign in with Discord**, launching Discord's official OAuth2 authorize URL using App ID `1585184957175963750` and redirect URI `dazzit://discord/callback`.
- **`.osu`/`.osz` Importer (`OsuBeatmapImporter.kt`):** Added clean-room parser for plain-text `.osu` beatmaps (`[Metadata]`, `[Difficulty]`, `[HitObjects]` circles, sliders, spinners) and `.osz` zip archives.
- **Trip Playlist Engine (`TripPlaylistEngine.kt`):** Added free **OpenStreetMap Nominatim + OSRM** route duration estimator (zero API keys) plus duration-matched playlist generator with offline manual-minutes fallback.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 54s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice C.1: Tonearm Styles, Dazzer Points & Official Discord Application ID

- **Tonearm Styles (`PlayerUiConfig.kt`, `PlayerUiStudioScreen.kt`):** Added `VinylTonearmStyle` (**Style 1 — S-Curve** default, **Style 2 — Straight**) picker inside **Vinyl Turntable** Player UI Studio settings.
- **Dazzer Points (`DazzerPoints.kt`, `AudioCodecBadge.kt`, `SettingsScreen.kt`):** Added honest composite audio quality scoring (lossless/lossy, sample rate, bit depth, bitrate, waveform dynamic range & clipping) rendered directly below the audio fidelity pill in **Off / Number (circle) / Grade (circle) / Both (pill)** modes. Tap the badge or toggle under **Settings → Advanced & Diagnostics → Dazzer Points Badge** to cycle modes.
- **Official Discord OAuth2 (`DiscordPresenceClient.kt`, `Streaming.kt`):** Configured the user's real Discord Application ID (`1585184957175963750`), added `OAUTH2_REDIRECT_URI = "dazzit://discord/callback"` and `buildOAuth2AuthorizeUrl(...)`, and updated the Discord settings card instructions.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 3m 23s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice B.4: `dazu!` Hit Sounds Volume, Dedicated Theme Pack Tab & Edge Deck Tonearm/Landscape Parity

- **`dazu!` Hit Sounds Volume (`PlayerUiConfig.kt`, `PlayerUiStudioScreen.kt`, `DazuOsuVisualizerScreen.kt`):** Added `hitSoundVolume: Float = 0.35f` with a slider under **Hit Sounds** in Player UI Studio; `ToneGenerator` now uses the configured volume while continuing to execute off the main draw thread.
- **Dedicated `Theme Pack` Tab (`PlayerUiStudioScreen.kt`):** Moved **Custom UI Theme & Layout Pack (JSON)** out of every individual player UI tab into its own always-last **Theme Pack** tab right beside **dazhu**.
- **Edge Deck Tonearm Gestures & Landscape Bottom UI (`VinylEdgeNowPlayingScreen.kt`, `VinylNowPlayingScreen.kt`):** Switched Edge Deck to `unclippedFullScreenStage = false` so landscape matches Full Platter's split side-by-side layout (left vinyl + right title/controls/waveform), and added full platter tonearm hit-testing (tap to play/pause, drag across grooves to seek live, drag off the vinyl to pause with lift/drop sound cues).
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL`** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice B.3: Edge Deck Unified Finishes, Pill Removal & Landscape Left Alignment

- **Unified Vinyl Finishes (`PlayerUiConfig.kt`, `AnalogCustomizationRenderer.kt`, `PlayerUiStudioScreen.kt`, `VinylEdgeNowPlayingScreen.kt`):** Added `FROSTED_CLEAR` and `GLOSS_BLACK` directly to `VinylRecordFinish` (rendered across both Default Full Platter and Edge Deck in `drawCustomizedVinylDisc`), removed the separate `Vinyl Edge Disc Finish` category from `PlayerUiStudioScreen`, and removed the top-left `vinyl_edge_material_toggle` pill from `VinylEdgeNowPlayingScreen`.
- **Edge Deck Landscape Left Alignment (`VinylEdgeNowPlayingScreen.kt`):** Anchored `discCenter.x` firmly to the left edge (`discRadiusPx * 0.42f`) in landscape (`wPx > hPx * 1.1f`) with `pivot.x = (discCenter.x + discRadiusPx * 1.24f).coerceAtMost(wPx * 0.56f)` so the right half stays clear for title, lyrics, and controls.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 3m 24s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice B.2: Edge Deck Routing Fix, Default Vinyl Scaling, `dazu!` `Dacker` Preset & Async Hit Sounds

- **Edge Deck routing (`VinylNowPlayingScreen.kt`):** Routed `VinylDeckVariation.EDGE_ZOOMED` directly to `VinylEdgeNowPlayingScreen` so selecting Edge Deck actually renders the oversized left-cropped disc with the bottom-right tonearm sweeping outer → inner grooves.
- **Default Vinyl size (`VinylNowPlayingScreen.kt`):** Scaled up the Default Vinyl platter (`maxSafeRadiusPx = min((stageW - margin) * 0.49f, (stageH - margin) / 2.12f)`, cap `460dp`) to fill the stage as generously as the second screenshot.
- **`dazu!` preset renames & `Dacker` (`PlayerUiConfig.kt`, `OsuBeatmapEngine.kt`, `PlayerUiStudioScreen.kt`, `DazuOsuVisualizerScreen.kt`):** Removed the standalone `Straight Robotic SS` toggle; added **`Dacker`** (`PERFECT_SS_DACKER`, 100% straight robotic point-to-point aim) beside **`Danser`**; renamed **`SS Human` → `Pro`** (`PRO` → **`Advanced`**) and **`SS Danser` → `Danser`**; renamed **`osu! Hit Sounds` → `Hit Sounds`** (removed `"osu!"` from visible UI); and moved `ToneGenerator.startTone(...)` onto a dedicated background single-thread executor to eliminate per-hit draw lag.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 2m 22s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice B: Edge Deck Bottom-Right Tonearm, EQ L/R Balance & `dazu!` Polish + Luminous Skin

- **Edge Deck Vinyl (`VinylEdgeNowPlayingScreen.kt`):** Moved the tonearm gimbal to the **bottom-right** (`0.88w, 0.80h`), sweeping cleanly up-left from the outer lead-in groove at `0:00` to the inner run-out groove at track end (`parkedDeg = outerDeg + 14f` swinging away when paused), and repositioned the invisible radial seek strip above/beside the arm.
- **EQ Left / Right Balance (`PcmEffects.kt`, `SettingsRepository.kt`, `PlaybackDsp.kt`, `EqualizerCommands.kt`, `DazzitViewModel.kt`, `PeqScreen.kt`, `MainActivity.kt`):** Added a persistent `L ↔ Center ↔ R` balance slider inside **EQ → Tone & DSP** (with quick Center reset). Off-center balance applies smooth stereo attenuation in `PcmEffects` and forces `ditherActive = true` so Rust `fidelity.rs` reports `Processing` (never `Bit-Perfect`).
- **`dazu!` Polish, Luminous Skin & Swipe-Close Disable (`PlayerUiConfig.kt`, `PlayerUiStudioScreen.kt`, `DazuOsuVisualizerScreen.kt`, `MainActivity.kt`):**
  - Disabled swipe/drag-down minimize gestures inside `DAZU_OSU` (`onSheetDrag* = null`) so slider drags never accidentally close the player.
  - Moved the fullscreen icon vertically to sit above the song title on the same X axis.
  - Playable mode now shrinks/fades expired unhit circles gray rapidly without playing a hit-burst ripple.
  - Added **Fail on 0% HP (Visual)** toggle (default **No Fail**; visual `FAILED — Tap to Retry` overlay without ever stopping audio), **osu! Hit Sounds** toggle (default Off, works in both Autoplay and Playable), **Straight Robotic SS** toggle, stronger miss/scatter calibration for `Beginner` / `Average`, and the **Luminous** 2nd skin variation (dark void, hollow dark-filled glowing thin-rim circles, glowing cyan-green cursor core, yellow `300` popups).
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 4m 51s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Slice A: Background Playback Stability, Diagnostic Log & Open Reel Swipe Pause Fix

- **Background playback stop / FGS crash (`PlaybackService.kt`):** Kept foreground service priority while paused with an active track (instead of calling `stopForeground(STOP_FOREGROUND_DETACH)` on brief pauses/track transitions), and wrapped both `startForeground(...)` calls in `try/catch` to handle Android 12+/15 `ForegroundServiceStartNotAllowedException` gracefully without crashing or dropping the notification.
- **On-device Playback & Crash Log (`PlaybackDiagnosticsLog.kt`, `MainActivity.kt`, `SettingsScreen.kt`):** Added a local `filesDir/last_playback_diagnostics.txt` log recording uncaught crashes, `AUDIOFOCUS_LOSS`, `AUDIOFOCUS_LOSS_TRANSIENT`, `AUDIO_BECOMING_NOISY`, `startForeground_blocked`, `onTaskRemoved`, and `PlaybackService.onDestroy`, viewable with Copy/Clear under **Settings → Advanced & Diagnostics → Playback & Crash Log**.
- **Open Reel swipe-away auto-resume fix (`CassetteNowPlayingScreen.kt`):** Guarded the cassette door's `LaunchedEffect(uiState.mechanicalGateToken, uiState.isMechanicalGatePending)` with `cassetteCfg.deckLayout != CassetteDeckLayout.OPEN_REEL` so manually swiping away unmounted reels no longer triggers `closeDoor(resumeAfter = true)` → `onCommitMechanicalPlayback()`, and routed `OpenReelDeckStage.onPlaybackReady` through the pending gate commit.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 2m 22s** and installed via wireless TLS ADB to Lenovo Y700 Gen 3 (`Success`).

## Open Reel & Vinyl Edge Screenshot Bug Fixes

Fixed issues reported from on-device Y700 Gen 3 screenshots:
- **Open Reel (`OpenReelNowPlayingScreen.kt`):** Switched to a non-overlapping diagonal NAB layout (`baseReelR` capped to `centerDist * 0.455f`), upgraded spools to skeuomorphic brushed-aluminum conic sweep gradients with dark recessed cutout backing & 10-ring tape sheen, made the unthreaded tape sag clearly below the reels with a generous tap/drag zone (single tap re-threads), and explicitly passed `autoMountAndThread = false` on manual swipe skips so playback stays paused.
- **Vinyl Edge (`VinylNowPlayingScreen.kt`):** Fixed `EDGE_ZOOMED` disc clipping (`platterRadiusPx = min(stageH * 0.40f, stageW * 0.40f)`, positive `topMarginPx`) and fixed the tonearm pointing off-screen right by aligning `pivot` to the exact `VINYL_PIVOT_REL_X_REF` / `VINYL_PIVOT_REL_Y_REF` reference coordinates used by `vinylArmAngleForGrooveRadius()`.
- **Verified locally:** `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 2s**. Ready for on-device visual verification once Y700 Gen 3 reconnects to ADB.

## P1b Slices 1–3: Unified Rust Symphonia `RustDecoder` Wired Into Tier C Local Playback

Added `rust-core/src/decode.rs` (`DecodeSession` with `open_fd`, chunk-aligned `f32` PCM FIFO, accurate `seek_ms`, EOF tracking) and exported `DecodedTrackFormat` + `RustDecoder` via UniFFI in `rust-core/src/api.rs`. Rebuilt release `arm64-v8a` `libdazzit_core.so` and regenerated Kotlin UniFFI bindings. Wired `tryPlayViaRustDecoder` into `LocalAudioEngine.kt` for Tier C local `FLAC` / `WAV` / `ALAC` playback (with live `PcmEffects` EQ, `LiveAudioTelemetryBus` telemetry, smooth volume/fade/seek, and safe fallback to `MediaCodec`). Tier C strictly reports `isBitPerfect = false` (`Processing`); `fidelity.rs` untouched. Verified locally:
- Rust: `cargo test -p dazzit-core decode` — **3/3 passed** (zero warnings in `decode.rs`).
- Native build & bindings: `./scripts/build-rust.sh && ./scripts/gen-bindings.sh` succeeded (`arm64-v8a` release `.so` in 16.7s).
- Kotlin & APK: `DazuV3Test` passed and `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 35s**.

## Dazu! measured rhythm follow-up

Preserve V4.2 motifs. Use separate bass and transient windows and carry measured spectral accents into the tier generator. Invalidate placeholder maps on scan completion. Protect rests, vary Expert+ fills and avoid retroactive misses after seeking. Verify on-device sync and scan cost before merging.


## `dazu!` v4.2: Rhythm/Melody Motif Similarity Engine & Geometric Jump Shapes

Upgraded `OsuBeatmapEngine.kt` with a `PhraseSignature`-based **Rhythm & Melody Similarity Engine** (`similarityMotifBank` matching phrase energy, sub/mid/high balance, fast ratio, and sustain ratio; scaling recalled motifs by `intensityRatio` `0.85×–1.45×` when repeated sections grow louder/more intense) and authentic osu! **geometric jump motifs** (`BACK_AND_FORTH_12` ±162°, `TRIANGLE` 120°, `SQUARE` 90°, `STAR_5` 144°), building on the straighter least-effort Pro+ cursor trajectories (`211ba10`) and varied 4-bar `Expert+` phrase rotation with 1–4 repeat sliders (`55b714a`). Verified locally: `DazuV3Test` **10/10 passed** and `:app:assembleDebug` **`BUILD SUCCESSFUL` in 1m 38s**. Audio playback and `fidelity.rs` untouched.

## `dazu!` v4: Unchained Extreme `Expert+` (Option B), Settings Relocation, Bottom-Right Fullscreen Icon & osu! HP Drain

Completed 7-agent parallel music/DSP/mapping research swarm + DeepSeek check (synthesized in `dazu_v4_music_spec.md`), then implemented the core `dazu! v4` slice across Rust & Kotlin:
- **Unchained `Expert+` (Option B "Go Wild"):** Removed the `200 BPM` clamp (`45–360 BPM`), `280 ms` `beatMs` floor (`≥ 166.7 ms`), fake `+30 ms` circle tail (`0 ms` duration), and `75 ms` `minGap` (`25 ms` on `EXPERT_PLUS`); unlocked `AR 11.0` (`300 ms` preempt); widened jumps up to `340 px` & spaced streams up to `68 px` (velocity-safe); and added Option B onset expansion in `OsuBeatmapEngine.kt` so slow/chill tracks also erupt into `1/2` jumps and `1/4` streams on `Expert+`.
- **Clean UI & Gameplay Upgrades:** Moved `Difficulty`, `Auto-Cursor Skill`, `Playable dazu!`, and new `Health Drain (HP)` toggles into `PlayerUiStudioScreen.kt` under **dazu!**; removed top text pills from `DazuOsuVisualizerScreen.kt`; added a minimal icon-only fullscreen toggle in the bottom-right corner (`dazu_fullscreen_icon_btn`); hid the auto-cursor & trail completely when `Playable` is ON; and added osu!-style HP drain (`HP 2.0–7.0` scaled by tier, paused in intro/outro, `0.35×` during spinners, `+5%/+2%/+0.3%` recovery on `300/100/50`, `MISS` detection for unhit scrolled notes, visual-only `HP 0% • NO FAIL` badge so audio playback is never interrupted).
- **Verified locally:**
  - Rust: `cargo test -p dazzit-core beatmap` — **6/6 passed** (zero warnings in `beatmap.rs`).
  - Kotlin: `DazuV3Test` — **10/10 passed** (including `expertPlusBreaksOld143BpmCeilingAndUnlocksAr11` proving `<70 ms` 240+ BPM streams and `300 ms` `AR 11.0` preempt); `DazuDazhuAudiophileAndJpLyricsTest` — **8/8 passed**.
  - APK & Device: `./gradlew :app:assembleDebug --no-daemon` succeeded and `adb -s 192.168.1.152:35721 install -r app-debug.apk` returned **`Success`** on Lenovo Y700 Gen 3. Audio playback and `fidelity.rs` untouched.

## `dazu!` v3 Slices 2–3 (Rust + Kotlin Parity): True Curves, Arc-Length LUT, Stacking, Audio Analysis & Danser Sweep

Upgraded `rust-core/src/beatmap.rs` (keeping all UniFFI record/enum signatures unchanged): added true 3-point `PerfectCircle` circumcircle arcs, red-anchor segmented De Casteljau `Bezier` curves, 64-step uniform arc-length resampling, `StackLeniency` (`0.7`) post-pass, 5-band STFT (`20–150`, `150–400`, `400–2500`, `2500–6000`, `6000–16000 Hz`) with Wiener spectral flatness, 64-bin beat-phase + 4-beat downbeat alignment (`beat_offset_ms`), ternary meter gate (`e_tri > 1.18 * e_bin`), Foote checkerboard section novelty sharpening, spinner exit keyframe fix, and final-leg reverse arrow hiding. Mirrored true `PerfectCircle`, De Casteljau `Bezier`, 64-step arc-length LUT, `StackLeniency`, phrase-anchored PRNG, `MotifBank` replay, note-1 stream/burst lookahead, soft center-seeking steering, `buildAnalysisFromScan` (so local scanned tracks respect `Easy..Expert+`), and sweeping `PERFECT_SS_DANSER` cursor-dance arcs in `OsuBeatmapEngine.kt` and `DazuOsuVisualizerScreen.kt`. Verified locally:
- **Rust:** `cargo test -p dazzit-core beatmap` — **6/6 passed** (zero warnings in `beatmap.rs`; `cargo clippy --workspace --all-targets -- -D warnings` surfaced 6 pre-existing Windows-only warnings in `local.rs`, `api.rs`, `dsd.rs`, and `library.rs`).
- **Kotlin:** `./gradlew :app:testDebugUnitTest --tests app.dazzit.player.DazuV3Test --tests app.dazzit.player.DazuDazhuAudiophileAndJpLyricsTest --no-daemon` — `DazuV3Test` **9/9 passed**, `DazuDazhuAudiophileAndJpLyricsTest` **8/8 passed**.
- **APK & Device:** `./gradlew :app:assembleDebug --no-daemon` built `app-debug.apk` (55.17 MB) and installed cleanly (`Success`) on Lenovo Y700 Gen 3 (`192.168.1.152:35721`). Audio playback and `fidelity.rs` untouched. *(Note: the Rust `beatmap.rs` upgrade was verified via host `cargo test`; Android `arm64-v8a` `libdazzit_core.so` was not rebuilt locally, while the Kotlin runtime engine already runs the full upgraded curves, stacking, tiers, and Danser physics.)*

## `dazu!` v3 Slice 1: Difficulty, Proficiency, Fullscreen Playable & Visual Fixes

Added `DazuDifficultyTier` (`Easy`..`Expert+`), `DazuProficiencyPreset` (`Beginner`, `Average`, `Pro`, `Perfect SS (Human)`, `Perfect SS (Danser)`), and `fullscreenPlayable` to `DazuVisualizerConfig`; upgraded `OsuBeatmapEngine.kt` with per-song LRU caching, deterministic tier-based onset thinning & burst caps, spinner exit keyframe fix (no teleport), `fromScan` empty guard, `timeMs` on `OsuVisibleObjectState`, final-leg reverse arrow hiding, and minimum-jerk + proficiency-driven cursor physics; upgraded `DazuOsuVisualizerScreen.kt` with top `Diff` / `Skill` / `Playable` / `Fullscreen` pills, touch-blocking fullscreen playable mode, signed hit-timing delta (`300/100/50/MISS`), live no-fail score/accuracy HUD, decoupled cursor rendering, `4.0R → 1.0R` approach circles, staggered follow-point dots, `2.4R` follow circles, and smooth tapered cursor trail. Also fixed `MainActivity.kt` missing `pointerInput` import and wired `onPauseForSwap` on `OpenReelDeckStage` (`OpenReelNowPlayingScreen.kt`, `CassetteNowPlayingScreen.kt`). Verified locally via `./gradlew :app:testDebugUnitTest --tests app.dazzit.player.DazuV3Test --tests app.dazzit.player.DazuDazhuAudiophileAndJpLyricsTest --no-daemon`: `DazuV3Test` (5/5) and `DazuDazhuAudiophileAndJpLyricsTest` (8/8) passed. Audio playback and `fidelity.rs` untouched.

## App-wide crisp Apple spring motion tuning

Retuned global motion springs in `DazzitMotion.kt` and `HigMotion.kt` for snappier, more fluid iOS-like feel (`microSpringSpec` / `higSnappySpring`: `0.22s` response, `0.82` damping; `smoothSpringSpec` / `higSmoothSpring`: `0.34s` response, `0.86` damping; `higToggleSpring`: `0.26s` response, `0.78` damping; `springSpec` base stiffness `480f`, damping `0.84f`) and tightened tab slide offsets (`10%`/`8%`). Applies across non-player UI, sheets, menus, tabs, and the bottom miniplayer without touching individual mechanical player decks. Verified locally via diff review; rebuild/retest on device pending.

## Vinyl Edge north-side clearance & turntable immersive scaling

Added top inset (`6%` height) and lowered tonearm pivot (`x = 88%`, `y = 14%`) in `VinylEdgeNowPlayingScreen.kt` so neither the vinyl disc nor tonearm gimbal clips on the north edge, and increased `discRadiusPx` to `42%` height with `rOuterGroove = 0.94R` for a cleaner edge landing. Raised `VinylNowPlayingScreen.kt` `maxSafeRadiusPx` cap (`360dp` → `420dp`) and `effectiveScale` upper cap (`1.15f` → `1.22f`) for larger, more immersive turntable scaling on tablets. Verified locally via diff review; rebuild/retest on device pending.

## Open Reel unmount scale lift

Changed `leftMountAnim` and `rightMountAnim` in `OpenReelNowPlayingScreen.kt` so unmounted reels scale up (`1.18f`) instead of shrinking (`0.72f`), giving the illusion of lifting a reel toward the user. Verified locally via diff review; rebuild/retest on device pending.

## Open Reel swipe playback gating

Updated `runSwapAnimation` in `OpenReelNowPlayingScreen.kt` so manual swipes/skips pause playback immediately and leave the incoming tape unmounted and unthreaded (`leftReelMounted = false`, `rightReelMounted = false`, `tapeThreaded = false`). Playback only begins once the user mounts both reels and threads the tape—or presses Play, which runs the ordered mount → thread → play animation sequence first. Natural `AUTO_ADVANCE` keeps auto-mount/thread enabled. Verified locally via diff review; rebuild/retest on device pending.

## Block touch pass-through behind all player UIs

Added a `PointerEventPass.Final` touch-absorbing `pointerInput` modifier to the expanded player overlay `Box` in `MainActivity.kt` so unconsumed taps and scrolls on empty areas of **any** player UI (including Cassette Walkman, Open Reel, Vinyl, CD, XMB, Cover Flow, Apple Music, dazu!, and dazhu) can never leak through to Home/Library/Settings behind it, while preserving all internal player gestures. Verified locally via diff review; rebuild/retest on device pending.

## Fix stale seek on track switch

Cleared `seekRequestMs.set(null)` in `LocalAudioEngine.stop()` (also invoked at the start of `play()`) so a pending seek from the previous track (e.g., Cassette FF/REW/scrub) cannot leak into and seek the newly started next track. Verified locally via diff review; rebuild/retest on device pending.

## Restore instant first-time file scanning

Gated the synchronous `collectCueFilesFromDirectory` (`File.walkTopDown().maxDepth(6)`) walk added in `ea5d888` behind `depth != LibraryScanDepth.QUICK` in `LibraryScanner.kt` so `QUICK` / first-time launch scans return immediately from `MediaStore` while `FULL` / `FORCE_REBUILD` still collect sidecar `.cue` sheets. Verified locally via diff review; rebuild/retest on device pending.

## Apple HIG polish (Y700 Gen 3 hardware feedback)

Based on on-device testing on Lenovo Y700 Gen 3 (`TB321FU`): raised `HigMaterial` opacity (`Regular` `0.92/0.90`, `Thick` `0.96/0.94`) and blur radii (`14–32dp`) so popover menus and bottom sheets stay legible without distracting bleed-through; moved `HigPopoverMenu`'s shadow onto an outer `graphicsLayer` wrapper to eliminate the thick translucent inner border artifact; and slightly increased list/menu padding (`20dp` section margin, `18dp`/`12dp` row padding, `48dp` min row height, `256dp` menu width). Verified locally via diff review; rebuild/retest on device pending.

## Apple HIG rollout (SettingsScreen controls)

Converted the shared building blocks in `SettingsScreen.kt` (`SettingsSwitchRow`, `SettingsNavRow`, `SectionHeader`), both `RadioButton` sites, and the lyrics provider `Switch` to Apple HIG primitives (`HigSwitch`, `HigCheckmark`, `HigType`, `ContinuousRoundedShape(HigRadius.group)`, `higPressable`, and `rememberHigColors`). No player UI, audio engine, or theme files were modified. Verified locally via diff review; Kotlin compilation and unit tests are assumed pending GitHub Actions CI.

## Apple HIG rollout (Library sheets, dialogs, and checkmarks)

Upgraded `LibraryActionSheets.kt` (`TrackActionsSheet` → `HigSheet`, `SheetActionRow` → `higPressable` / `HigType.body` / `ContinuousRoundedShape`, `PlaylistNameDialog` → `HigMaterial.Thick` + `HigButton`), `BatchSelectionComponents.kt` (`BatchSelectionCheckBadge` → animated `HigCheckmark` inside a 22dp circle, playlist picker `AlertDialog` → `HigMaterial.Thick` + `HigButton`), and the `FileInfoSheet` `ModalBottomSheet` in `LibraryScreen.kt` → `HigSheet`. No player UI, audio engine, or theme files were modified. Verified locally via `git status` and diff review; Kotlin compilation and unit tests are assumed pending GitHub Actions CI.

## Apple HIG primitives (Phase 1)

Added an isolated Apple HIG token and Compose primitive layer under `app/src/main/java/app/dazzit/player/ui/hig/` (`HigTokens`, `HigShape`, `HigMotion`, `HigSwitch`, `HigCheckmark`, `HigMenu`, `HigSheet`, `HigButton`, `HigList`, `HigNavigation`, plus debug-only `HigGalleryScreen`), integrated `dev.chrisbanes.haze:haze:1.6.10` for real frosted-glass backdrop blur (falling back to translucent tint + hairline when no `HazeState` is active or deep performance mode is on), and wired **Settings → Advanced → Diagnostics → Apple HIG Gallery (Debug)** behind `BuildConfig.DEBUG`. Added the player boundary/control audit and rollout plan in `docs/HIG-AUDIT.md` and pure JVM tests in `HigPrimitivesTest`. No non-player screens have been converted and no player UI, theme (`Theme.kt`/`DazzitMotion.kt`), or audio/playback files were modified. Verified locally via `git status`, diff review, and import/symbol checks; Kotlin compilation and unit test execution are assumed pending GitHub Actions CI.

## Draft · Local rhythm analysis

Dazu! and Dazhu share a cancellable Rust scan for supported local tracks up to 15 minutes. Online, Widdit and other live sources project recurring patterns from recent playback telemetry. The existing generator covers startup and missing telemetry. Verify sync after seeking, frame pacing and battery use on both tablets before release. Playback and fidelity are unchanged.

## Smart Lyric Sync, Seamless Quality Upgrade (Pidazz It!), PS3 XMB single-sine ribbon, PEQ fullscreen, FPS/Performance, Updater, Backup & Settings overhaul

Added feature-gated Rust backends (`ai-whisper` with `whisper-rs = "0.16.0"` and `ai-onnx` with `ort = "2.0.0-rc.15"` in `rust-core/Cargo.toml`), `rust-core/src/lyric_sync/mod.rs` (deduplicated model registry, ref-counted `SenseVoice-Small-int8`, automatic `ggml-silero-v5.1.2.bin` sidecar with no UI toggle, 2-slot LRU session pool, Unicode script mixed-language router, VAD segmenter, UniFFI streaming callback), and `rust-core/src/quality_upgrade.rs` (normalized cross-correlation waveform alignment, sample offset solver, peak margin gate, RMS loudness-match gain delta), exported via `rust-core/src/api.rs` with `rust-core/src/fidelity.rs` untouched. Built Kotlin mirrors & UI: `QualityUpgradeCoordinator` + `QualityUpgradeCacheStore` (unified local lossy/lower-res & YouTube Music Opus upgrade across higher-quality local `FLAC`/`WAV`/`ALAC`/`DSD` copies excluding self and priority-ranked addons; ISRC/version-veto/`±2.5 s` gate), `QualityUpgradeSettingsCard` (`Seamless Quality Upgrade` and `Direct Source Stream` both default OFF), non-default `PIDAZZ_IT` swipebar action across XMB/CoverFlow/Analog decks, and `PidazzingStatusPill` morphing directly below `FidelityStatusPill` inside `FidelityStatusWithCodecBadge` on every Player UI. Replaced `XmbSilkWaveBackdrop` with 5 pure single-sine-wave white silk ribbons (`y = A * sin(k * x - speed * t)`, `k` in `0.0023..0.0037`, soft top/bottom vertical linear gradient fade, optional deep royal blue radial backdrop, frozen statically under `LocalDeepPerformanceMode`). Added `MorphingPill`, `LandscapeLeftShiftContainer` (shifts landscape/wide-screen Player UIs left except Cassette Walkman), `FullscreenPeqCurveDialog` (gesture-locked inline preview with portrait/landscape drag Hz/dB & pinch Q `0.1–12.0` editor), `DisplayRefreshRateTarget.HZ_30` (30–185 Hz + Auto), deep Performance Mode pausing frame telemetry and motion, `GitHubReleaseUpdater` + changelog dialog (`Update`/`Later`/`Never Remind`), `BackupBundleCodec` (single selectable JSON backup via SAF pickers), Custom Theme JSON import, and swapped `SettingsCategory` tabs (`LIBRARY_UI` before `AUDIO_DAC`, matching tab icons via `.ordinal`). Verified: `compile_applet` build succeeded, `./gradlew :app:testDebugUnitTest` passed (including `SmartLyricQualityAndSettingsTest`), and Python line-length/modulo check passed on touched Rust files. Assumed / pending: Rust `cargo fmt`/`clippy`/`test`, UniFFI binding regeneration (`scripts/gen-bindings.sh`), live HTTPS model download URLs/SHA-256 manifests, addon stream endpoint probing for remote Seamless Quality Upgrade audio windows, and on-device visual/hardware verification.

## Dixxit! automix, instant scanner, Widdit usernames, duplicate guard, Audio Analysis, PS3 XMB waves & dazu! upgrades

Added **Dixxit!** custom automix designer (`DixxitMixStore`, `DixxitMixerSheet`, non-default swipebar actions `OPEN_DIXXIT` across XMB/CoverFlow/Analog decks plus a button in Smart Transitions settings) with draggable ms-precision Song 1/Song 2 waveform handles, Song 2 entry offset, 4 presets + custom fade curve editor, 4 BPM tempo modes, and per-song overlap band mutes; refactored `LocalAudioEngine.inspectUri` (single `ParcelFileDescriptor`, lossy `MediaExtractor` skip) and `LibraryScanner` (SAF tree-to-path mapping + deduplicated `MediaStore.DATA` query, USB OTG/virtual fallback, `FORCE_REBUILD` depth, delta `lastModifiedMs` caching on both `QUICK` and `FULL`, removed blocking 2.5s wait); added editable local/shared Widdit display names and **Already Downloaded** duplicate blocking (`DuplicateDownloadGuard`); built `DetailedAudioAnalyzer` + `AudioAnalysisSheet` with Magma/Inferno (`-120..0 dB`) `All / L / R` spectrogram, silence stats, LUFS/LRA/PLR/DR/per-channel dynamics, gain headroom, and clipping info; upgraded `XmbSilkWaveBackdrop` to broad-period translucent PS3 XMB silk ribbon waves; and updated `dazu!` to always display the glowing auto-cursor when enabled, remove the top-left/top-right HUD chips, drive live beat tracking with multi-band frequency peaks, and add anti-half-time octave locking in both `OsuBeatmapEngine.kt` and `rust-core/src/beatmap.rs`. `rust-core/src/fidelity.rs` is untouched. Android compilation and unit tests verified locally; Rust CI (`cargo fmt`/`clippy`/`test`) and on-device hardware feel/visuals remain pending.

## YouTube auth/search, cassette physics, waves, miniplayer & dazu! polish

Fixed YouTube Music `Origin` / `SAPISIDHASH` signing (`https://music.youtube.com` default with fallback), avoided wiping freshly captured sessions during initial profile refresh, added HTTP 400/read-endpoint fallback and playlist browse fallback, ranked exact artist matches first in Explore search with empty-result cache suppression + one retry, made Settings rows auto-stack vertically on narrow widths, smoothed `XmbSilkWaveBackdrop` with periodic sine curves, added Walkman prev/next long-press seek, switched classic cassette ribbon line to exact external common tangent with smooth white-to-brown splice blending on ribbon and spools, gated miniplayer auto-scroll on consumed scroll (`onPostScroll`) with an opt-in floating manual toggle button in Settings, and added a balanced melody-vs-percussion `PhraseMode` decision layer in both `rust-core/src/beatmap.rs` and `OsuBeatmapEngine.kt`. `rust-core/src/fidelity.rs` is untouched. Android unit tests and build verify locally; Rust `cargo fmt`/`clippy`/`test` and on-device YouTube sign-in, Walkman hold-seek, and wave/cassette visuals await GitHub CI and hardware testing.

## DAC It! reconnect and system controls

Use the shared playback owner for system and legacy transport actions. Test both the lock screen and notification shade on Y700 and A04. Auto-reconnect, startup restore and USB attach are separate opt-ins. Retry is cancellable and excludes Widdit rooms. USB needs Android permission and the correct accessory role. Unidentified USB devices still require setup. The last confirmed route and panel selection are separate. Widdit guests can opt into 48 kHz, 96 kbps Opus on host fallback. Local and independent online playback are unaffected. Performance mode suppresses motion, animated artwork waves, ambient player mesh and lyric backdrops without changing audio settings.

Device verification outstanding for media controls, reconnect and timing. No measured latency claim.

## Widdit room and media session follow-up

Host discovery now precedes admission. Up to four guests can join mid-track, with optional password and approval, host removal and synced mute. The LAN password checks admission only. Use trusted Wi-Fi. Guest decoding tries matching local files, known catalog entries or the same video ID before switching away from host PCM. Clock messages drive guest-source frame deadlines. No pitch shifting or claim of sample-locked hardware clocks. Low buffer is the room default.

Also checks MediaSession state changes, foreground playback, per-track lyrics and AOA control polling and 16 KiB accessory reads (owner's DACIt v6 UsbLink and AccStream). CI #125 passed both ABIs before the accessory adapter, notification regression test and final source selection changes. Verify on Y700 and A04, including idle USB play, track switch, lock screen, wrong room, late join, mute, kick and source fallback.

## Receiver and controls branch

Compact only. Includes the recovery handoff below, separate receiver underrun diagnostics, aligned sender packets, single USB setup, optional session cover frames and disconnect routing. Player UI Studio adds swipe margins, placement and two notification shortcuts. Faded controls should consume the wake gesture. Squig comparisons survive search and list recycling. Tube and R2R have reset actions.

Wi-Fi Send → Multiple receivers selects up to four discovered devices. Widdit Offline already supports up to four guests. All members join before playback. Auto targets 480 ms and Low targets 100 ms. Neither setting locks device clocks.

Device checks outstanding on this branch, especially strict USB errors, Android media controls, A04 gestures and peer timing. Prior listening confirmed receiver EQ and ordinary USB playback. No multi-device clock synchronization claim.

## Receiver recovery checkpoint

PRs 28–30 merged. The next pass on codex/receiver-recovery keeps the .bridge test identity and Compact default. Auto buffering ignores intentional pauses and packet gaps while the queue still has its target lead. Actual underruns still increase margin. Fixed modes are unchanged.

Local tests: a Java 21 translation of the timing logic and packet gate passed pause, jitter, starvation, bounded recovery and fixed-mode checks. The gate initially accepted unexpected audio during an ordered pause when space was available. It now rejects that packet before measuring lead or writing PCM. Kotlin and Android integration checks remain pending. Device checks include TCP pause/resume and 192 kHz playback under competing network traffic.

## Default APK and rollback

Use :app:assemblePlayer for Compact. The usual CI artifact names now contain Compact. CI publishes only Compact. Keep the same application ID, ABI and signing certificate for an in-place update. Patch isolated shrinker issues with scoped keep rules. Retain the offline dictionary and native parity check.

## Receiver diagnostics

DazzItReceiver logcat lines distinguish cumulative ring starvation, AudioTrack and USB underruns. The existing stream underrun field now reports the ring only. Sequence gaps, maximum packet interval and the most recent non-EOF empty drain to first available data interval are separate. A pause or flush cancels an unfinished interval. These counters cannot prove a network cause or the number of audible glitches.

Local Java 21 synthetic checks passed. Kotlin, Android, Rust ring integration and device playback are unverified for this change.

## Player overhead

Kept Android context names distinct from the app package in extracted commands. Moved EQ, appearance and storage commands behind the existing ViewModel API. Saved-library refreshes coalesce on IO and merge sources in one pass. Spectrum bin positions are reused until analyzer settings change. Android CI trials ThinLTO for the native library. Compare APK bytes and check startup, large library refreshes, settings, EQ and streaming on a low-memory device.

## Display timing and Squig graph navigation

Dazu! and Dazhu now follow a shared visual timing algorithm driven by live RMS attacks. Fallback is 120 BPM. See docs/VISUALIZERS.md for limitations. Squig supports focal pinch, two-finger pan, X/Y controls and a common Hz/dB reference. Hz alignment applies to the active AutoEQ pair. dB is a display reference only and protective preamp remains in force. Verify touch handling, visual timing and large library performance on device.

## Squig overlays

Add simultaneous local or online measurements and targets. Select the active AutoEQ pair using graph chips. Lines & colors saves visibility, color and target stroke separately. Local copies can be reopened from Saved. Both search fields submit on Enter. Device checks pending.

## Wall and Cluster

Both views share zoom-sized thumbnails, prefetch beyond their edges and warm small overviews while stationary. Embedded and folder covers persist as atomic disk cache entries. New thumbnail buckets trim at 48 MiB. Wall traverses visible strips. Cluster uses an axial row index. Measure first-load, repeat swipes and cold restarts on hardware.

## Lyric memory

The offline Japanese dictionary remains in the APK. Release the tokenizer when the UI is hidden, and keep a bounded LRU of romanized lines instead of duplicating Auto entries and clearing the whole cache at capacity.

## Queue and audio consolidation

The same next-track policy now serves manual skip, natural completion, sender auto-advance and gapless preview. Shuffle is resolved only on selection. Queue changes invalidate stale preloads. Contiguous CUE slices reuse their decoder.

Local PCM, decimated DSD and receiver PCM use one effects implementation with independent state per output. Pitch-shift state is allocated only when needed. ReplayGain uses track or album tags according to playback order and updates on gapless transitions. Direct path decisions include active ReplayGain. Verify on-device handover, skip, DSD and receiver EQ before merging.

## Compact build trial

The compact variant runs R8 and resource shrinking alongside the normal test build. CI compares native libraries and the eight Japanese dictionary files byte for byte. No obfuscation. Test playback, USB, online integrations, Japanese lyrics and restoring settings before considering it for distribution.

## Paused playback and memory pressure

Local and receiver playback, BPA1 and DACIt senders now block during pause until resume, skip or stop. A parked direct USB claim keeps its release-policy checks. Android memory callbacks trim cached artwork without recycling visible images. CI device builds omit Compose preview tooling. Physical wake-up, DAC release and memory measurements pending.

## Playback overhead and architecture

MediaSession position continues updating, while unchanged Android notifications and metadata skip rebuilding. Session artwork is released when playback ends. Settings commands, listening duration tracking and resume checkpoints now live outside DazzitViewModel. Checkpoints retain CUE bounds and ReplayGain and skip transient peer streams. Verify notification controls, resume after restart and memory use on hardware.

## Older Android devices

Android 8.0 (API 26) remains the declared minimum. Playback uses audio focus requests and notification channels. Cache handling uses java.nio.file. Native builds target API 26 for both the Rust core and libopus. Use DAZZIT_ABI=armeabi-v7a for 32-bit ARM across the Rust, binding and Gradle steps. The default is arm64-v8a. CI checks the ELF architecture of Rust and JNA in each separate APK. Physical Android 8 and 32-bit testing are pending.

## Optional DAP mode

Settings → Scroll & Smart DJ → DAP controls (or search DAP). Buttons work independently of Home registration. All mappings and the Home alias default off. Android owns the default Home choice. Choose another launcher before disabling the alias. Press Home while the player already has focus for the app list, or open Apps in DAP controls.

The [SurFí](https://github.com/androidoreo8/SurFi-a-Surfans-F20-Pro-Plus-navigation-upgrade-app) F20 key families informed the preset. This implementation uses foreground Android key dispatch only. No Shizuku, accessibility filter, raw input or system-wide interception. Android may consume keys first. The firmware crash workaround in SurFí is not included. Physical F20 navigation, Home return and OEM media key handling need device tests.

## Library and player state

Moved player state models, playlist edits, lookup and radio selection out of DazzitViewModel. Playlist writes run serially after state changes. Queue merges avoid temporary concatenated lists. Radio samples other artists without shuffling the entire library. Existing player controls and screen layouts are unchanged. Large-library device measurements pending.

## Resource use

Artwork cache size follows the heap limit (8–40 MiB), with a bounded miss list. Scrolling no longer copies the whole cache to look up one cover. Concurrent requests for a cover share a decode. The receiver reuses float buffers and reads ring telemetry in a single Rust call. CPU, memory and underruns still require measurement on a device.

## Stream settings and Widdit Offline

PR #30 adds shared PCM rate selection, Opus bitrate, buffer profiles and Wi-Fi performance settings. PC / OBS uses DACIt TCP over LAN or USB tethering. Direct USB and HAL requests are strict. The public direct playback probe cannot verify vendor SRC bypass.

Widdit Offline uses a six-digit discovery code and the DACIt session protocol. Host playback is enabled by default. Host mute and guest control are independent. One to four guests join before playback. Use only a trusted LAN. Device sync, PC routing, direct output and underruns under load still need hardware tests.

## Transport codecs

Added a per-track Rust sample-rate converter and Opus codec through UniFFI. Matching integer PCM bypasses conversion. Android links checksum-pinned libopus 1.6.1. The debug APK now uses an optimized Rust engine. Device and interoperability tests pending.

## Connect before playback

Dazz It sessions connect and start the device service without opening a song. The live queue waits for player selections and stays connected between tracks. Local stereo 16/24-bit FLAC, WAV and ALAC retain the Rust path. Other player sources use the existing decoder and a bounded PCM handoff, including prepared streams, CUE segments and DSD converted to PCM. Lossy and converted sources cannot claim bit-perfect output. No system capture. Test idle connection, navigation, switching and playback on the target devices.

## Wi-Fi playback follow-up

TCP stutter reported on physical hardware. Quick Wi-Fi uses receiver acknowledgements to refill after jitter, bounded in-flight audio, complete AudioTrack writes and a rate-scaled device buffer. One Send/Receive panel covers Wi-Fi and BPA1. Tap Receive on a trusted LAN, then Send and the receiver name on the source. No sender IP required. DZS2 requires both devices to update. Confirm steady playback and underrun counts on the A04.

## Two-way playback sessions

Dazz It peers default to persistent TCP, USB or paired RFCOMM sessions. The sender stays silent. Both screens offer playback, previous/next and absolute seek. Bluetooth uses independent lossy Rust IMA ADPCM blocks. The optional USB-only receiver stops on DSP or direct path failure. Original DACIt framing remains selectable. BPA1 still provides pairing tokens, receiver credits and the shared PCM buffer. Volume steps affect only managed receiver audio. Direct output keeps hardware volume. Verify hardware rate changes, controls and radio performance on both devices before merging.

## DACIt compatibility

Opt-in playback transport for Dazz It local files. TCP and UDP support a persistent silent sender, queue and up to four receivers. USB AOA and paired Bluetooth RFCOMM use single-track DAC2 framing. Includes LAN discovery, metadata, round trip, remote playback and network seek commands. No system capture, notification access, global volume control or system mute. The first build passed Android assembly, Kotlin tests and host Rust CI. Follow-up changes limit UDP bursts and match DACIt’s accessory identity. Device interoperability, latency and throughput need testing. See [transport notes](docs/DACIT.md).

## Library and player follow-up

User confirmed the persistent DAC test works. No bit-perfect measurement inferred. The reported phantom track has no literal match in the source. Folder scans now require audio evidence on inspection, skip playlist containers and discard URI-less index rows. Automatic tag enrichment rejects ambiguous or weak matches. Full rescan and verify on the original folder.

Removed the top fade on the 3D Wall. The two rhythm views pause with playback and restrict per-frame work to a local time window. Apple Music style uses a single aligned artwork blur. Check the three themes on hardware.

## Galaxy A04 receiver and persistent routing

A04 user reports repeated buffering on af9501d. Previous LAN pacing waited on each packet (at most 25 ms of audio), and the Android receiver decoded each packet twice. Test the new negotiated eight-packet LAN window, bulk PCM drain, single decode and 480 ms target. Record source buffer vs output underruns and longest packet interval on hardware. Neither network nor CPU is confirmed as the cause.

Send now holds the Dazz It route across selections, with Continue queue on by default. Local output stops at handoff. Use Disconnect to return to local mode. Retest on two devices before merge.

## P5/P6 sender and receiver integration

CI passed for Rust and Android, including TCP loopback and AOA pipe tests. No physical verification yet. Initial backend for single local stereo WAV (integer PCM), FLAC or ALAC over paired LAN and USB AOA. See docs/BPA1-SENDER.md. Rust builds packets under receiver credit. Short streams now drain below the priming threshold. Send is available inside the current Stream Receiver screen. Added NSD browsing, pause/resume, next, paired queue continuation, connection retries and opt-in DACIt v6 TCP output. Retest on two devices. Queue transitions re-open the audio sink. Physical USB and Wi-Fi fidelity, sustained throughput and DACIt interop are unverified.

## EQ and playback follow-up

Y700 user report on the previous bridge build: gapless passed, swiping away the task stopped playback. Keep the media service and player during buffering and publish foreground state before requesting focus. Retest Recents during playback and track changes. Device-specific cause still unknown.

Graphic EQ now supports 1–64 bands (legacy default 10). Squig starts without a target. Search public target listings separately in Targets. Models includes Dart and follows published reviewer links in All. Unlinked sites may still need Custom.

## Reconciliation of #14 and #15

Keep the current USB/DSD transport, streaming receiver and Gemini controls. Y700 retest still stops playback on task removal. Cause unknown. Restored the 64-band limit and native catalog, tag, LRC and EQ interfaces. Use the existing Web Modules install flow with a raw HTTPS dazzit-source.json or static M3U link. Probe reloads tracks into the session library. Range requests share the module allowlist and audit stack. The older Oboe renderer remains separate. Verify swipe-away, resume, USB handback and Squig fitting before closing the legacy PRs.

*Last reviewed: 2026-12-21. One page. Update the table and the "Next steps" list whenever something is verified; move old detail into the decisions log, not into new sections.*

**Current phase:** **P6 / P8 — Streaming sender & P7 UI/DAP features implemented in code; Rust CI, Y700 swipe-away fix, & multi-device hardware verification gate pending.** Core USB PCM, high-rate PCM/FLAC Bit-Perfect, UAC2 hardware volume, and native DSD64 paths remain verified on the Deveci Bench target, with remaining on-device endurance/DoP/YouTube/UI/multi-device checks batched into **P8**.

## Test hardware (Confirmed Deveci Bench Targets)
- Tablet: Lenovo TB321FU (Legion Y700 line), Android 15 (API 35)
- DAC: EPZ TP65 (dual CS43198), USB Audio Class 2.0. Rates 44.1, 48, 88.2, 96, 176.4, 192, 352.8, 384, 705.6 and 768 kHz; 16/24/32-bit PCM and native-DSD alternate setting; asynchronous with a feedback endpoint; host-writable clock; hardware volume on left and right channels.

## What is proven, and how

| Item | State | Evidence |
|---|---|---|
| Kotlin and Rust talk to each other (UniFFI) | **Verified on the device** | Hello call and callback worked (P0) |
| Android's own bit-perfect mode (Tier A) | **Verified: not available** | All DAC formats reported as DEFAULT on this firmware. Tier B is required |
| UAC2 descriptors, sample-rate list | **Verified on the device** | Parser output matches captured descriptors across 44.1–768 kHz |
| Direct USB PCM (44.1/16 & high-rate 96/192/384/768) | **Verified on the device** | Tested and verified on Lenovo TB321FU + EPZ TP65 bench hardware |
| FLAC Bit-Perfect over Direct USB | **Verified on the device** | Confirmed Bit-Perfect when flat/bypassed and Processing when DSP alters audio |
| Hardware volume (UAC2 feature unit) | **Verified on the device** | Tested and verified on EPZ TP65 L/R channels |
| Native DSD64 over Direct USB | **Verified on the device** | Tested and verified on Lenovo TB321FU + EPZ TP65 native DSD alt setting |
| Rust fidelity authority (`fidelity.rs`) decides the label | **Verified by tests & bench** | `OutputStatus` originates exclusively in `rust-core/src/fidelity.rs`; Kotlin UI ribbons/fallbacks remain read-only/conservative |
| P5 BPA1 Streaming Receiver (`bpa1.rs`, `Bpa1Protocol`, `Bpa1ReceiverServer`, `PcmReceiverOutput`, `StreamReceiverScreen`) | **Verified by unit & loopback tests** | `./gradlew :app:testDebugUnitTest` (`Bpa1ReceiverTests`, `ExperienceOverhaulTests`) and `compile_applet` verify locked 16B header/control codecs, non-blocking handshake timeout, AOA `'B','P'`-length framing & pre-`Hello` rejection, token auth rejection/acceptance, bit-exact 24-bit loopback TCP streaming, `BufferReport` backpressure, ring underrun/gap tracking, and `TrackSource.PeerStream` fidelity rules; Rust CI build (`cargo test`/`clippy`/UniFFI codegen) and live peer-to-DAC hardware test await CI + P6/P8 |
| YouTube Music, Opus, OAuth, offline Saved cache | Not yet verified | Requires live provider session, Google OAuth verification, and on-device check |
| Rate change renegotiation & 10-min drift endurance | Not yet verified | Needs multi-track rate switch + long pause/resume hardware run |
| UX overhaul (Book Spread UI, HIG springs, infinite scrollbar, fast scanner, offline Romanization, 10-Band GEQ / OneUI Home & Settings half-screen, full-bleed player + pipeline sheet, EQ back-to-player) | **Verified by unit tests & build** | Verified via JVM + Robolectric unit tests (`./gradlew :app:testDebugUnitTest`) and `compile_applet`; visual 120/185fps feel awaits streaming emulator / hardware check |
| Cookie-based InnerTube auth (`InnerTubeLoginScreen`, `EncryptedInnerTubeSessionStore`, `SAPISIDHASH` + `X-Goog-PageId` interceptor, `hl`/`gl` context) | **Verified by unit tests; live auth pending** | Cookie parser, Brand Account `pageId`, SHA-1 `SAPISIDHASH`, locale fallback, and session reset verified in unit tests; live WebView Google login & feeds await device check |
| 12-item UI/Audio Analysis/Spatial Polish + Diagnostics metadata/duplicate/batch tag tools (`MetadataConflictsSheet`, `PotentialDuplicatesSheet`, `BatchEnrichSheet`, `CoverAndMetadataRepairSheet`) | **Verified by unit tests & build** | `compile_applet`, `./gradlew :app:compileDebugKotlin`, and `./gradlew :app:testDebugUnitTest` (incl. `MetadataAndTagToolsTest`, `DazzitCoreTests`, & `ExperienceOverhaulTests`) pass; streaming FLAC/MP3/WAV tag patching, peer PCM analysis, and real SHA-256 verified by tests while runtime/UI/device & Rust checks await streaming emulator / hardware + host toolchain |
| Unified bottom alphabet scrollbar, Update-Pill notification banner (zero `Toast`s), InnerTube sign-in backstack fix, and Library `Liked` tab migration | **Verified by unit tests & build** | Verified via `compile_applet`, `./gradlew :app:compileDebugKotlin`, and `./gradlew :app:testDebugUnitTest` (incl. `likedTabSitsBetweenSavedAndFoldersAndBuildsFilteredItems` & `bottomAlphabetScrollbarSamplingAndScrubbingCoverFullSpan`); WebView login & live UI scrubbing await streaming emulator / device check |
| Splash wave sync & seamless launch, right-edge English-prioritized A–Z scrollbar, seamless miniplayer-to-player art/gradient morph, EQ/AutoEQ off defaults, 3D Wall card taps, collapsed nav back-tab shortcut, and slow curved Book Spread page turn | **Verified by unit tests & build** | Verified via `./gradlew :app:testDebugUnitTest` and `compile_applet` (incl. `splashWaveSyncAcceleratesWithPulseAndDeceleratesAfterSplash`, `eqAndAutoEqDefaultOffAcrossModelsAndViewModel`, `bookSpreadMidTurnMaintainsHandDraggedPaperCurvatureAndScrollbarPrioritizesEnglishAtoZ`, `collapsedNavLeftButtonShowsPreviousVisitedTabAndBookSlicesCurveSmoothly`); OS splash transition speed, live hero morph feel, 3D Wall touch feel, and physical page-flip motion await streaming emulator / device check |
| Vinyl & Cassette/Walkman mechanical player UIs + 25 bundled foley SFX cues & 4 independent UI sound controls (Library on/off + Media/System output, Player on/off + Media/System output) | **Verified by unit tests & build** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (`uiSoundChannelRoutingAndFourSettingsTogglesPersistAndUpdateViewModel`, `settingsScreenRendersAndTogglesLibraryAndPlayerUiSoundControls`, `cassetteMechanicalHelpersAndWalkmanUiEmitCorrectFoleySfx`, `vinylTonearmGeometryAndRobolectricCompositionWorkAcrossPlayAndPause`); live Android `SoundPool` Media vs Notification/System mixing and touch-foley latency await streaming emulator / hardware check |
| Updated Cassette UI, CD Player (Discman) & CD Tray (Hi-Fi Deck) UIs + 15 CD SFX cues, Full-Disc Artwork toggle (Vinyl/CD/CD Tray), Vinyl Disable Tonearm Seekbar, and dedicated Player UI & Library UI Studio pages with live previews and per-UI customization | **Verified by unit tests & build** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (106/106 tests passing, incl. `playerUiConfigsPerStyleSoundTogglesAndViewModelSyncWorkCleanly`, `cdPlayerCdTrayVinylFullDiscAndStudioScreensRenderAndRespondToInteractions`, and `manualEjectAndHorizontalSwipeAcrossCassetteAndCdCompletesWithoutHanging`); live visual polish, motorized tray pan feel, and real-time `SoundPool` audio latency await streaming emulator / hardware check |
| Cassette manual-eject + tape-swipe crash fix & strict HTML design alignment across Cassette, Vinyl, CD Player, CD Tray, and Player UI Studio previews | **Verified by unit tests & build** | Fixed main-thread `awaitEachGesture` busy-spin, stale `rememberUpdatedState` lag, pre-`pointerInput` offset feedback loop, and `zIndex` modifier ordering across all 4 Player UIs; verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (106/106 passing, incl. manual eject + horizontal left/right swipe regression tests on Cassette, CD Player, and CD Tray); live visual fidelity and gesture feel await streaming emulator / hardware check |
| Library Studio overlap fix & Settings dedup, subtle XMB waves & Home wave removal, live Apple-style miniplayer-to-player artwork morph, HTML-faithful Vinyl/Cassette/CD/CD Tray mechanics, Cassette Simulation Mode, strict local-first & verified multi-provider Lyrics + metadata retry popup, Shuffle previous fix, and offline JP Kanji + ZH Hanzi Romanizer | **Verified by unit tests & build** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (115/115 tests passing, incl. `PlayerOverhaulAndLyricsTest` & `ExperienceOverhaulTests`); live streaming emulator / hardware visual feel, spring morph smoothness, touch feel, and live online lyrics API responses await on-device / P8 check |
| Mechanical playback gating across Vinyl, Cassette, CD Discman, CD Tray & Miniplayer (silent track prepare, full closing/tonearm-drop completion before audio start, hardware button bypass) | **Verified by unit & Robolectric tests** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (118/118 passing, incl. `viewModelMechanicalGateBlocksImmediatePlayForMechanicalStylesAndAllowsHardwareBypass`, `vinylTonearmDelaysPlaybackUntilSwingAndDropFinishAndCancelsOnSecondTap`, and `cassetteCdDiscmanAndCdTrayDelayPlaybackUntilCoverLidOrTrayCloses`); real hardware audio buffer latency and physical gesture feel await streaming emulator / device check |
| Seek-boundary resistance & CC0 foley (Cassette/CD/CD Tray), exact Law-of-Cosines Vinyl tonearm edge precision, stage-only Size & Scale + max safe enlargement across all 6 Player UIs, Settings Style & Seekbar dedup, and Spotify (`sp_dc` + `client-token`, Pathfinder GraphQL, `canvaz-cache`) playlists/account sync & Canvas | **Verified by unit & Robolectric tests** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (125/125 passing, incl. `PlayerPrecisionAndSpotifyTest` & updated `ExperienceOverhaulTests`); live Spotify WebView/cookie exchange, live `canvaz-cache` video streaming, visual player sizing, and live `SoundPool` foley playback await streaming emulator / device check |
| CI unit-test stabilization, offline library Lyrics Romanizer (Kuromoji/KoreanRomanizer/TinyPinyin), Paint Droplet & Refined Z-Index miniplayer transitions, Audio Pipeline Stereo dBFS Meter + Log FFT Spectrum, per-UI Center Artwork Opacity (Cassette/Vinyl/CD/CD Tray), and OneUI keyboard-aware search bar lift (Home/Library/Settings) | **Verified by unit & Robolectric tests** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (129/129 passing, incl. `OverhaulDeliverablesTest`, `ExperienceOverhaulTests`, `PlayerOverhaulAndLyricsTest`, `DazzitCoreTests`); live Paint Droplet visual feel, live hardware PCM telemetry, on-device portrait/landscape IME insets, and CI Rust+UniFFI x86_64 runner execution await streaming emulator / device / CI check |
| Song-context CJK Romanizer, 75% Player UI default sizes, priority-ordered Lyrics Providers (`Kugou`/`QQ` + custom URLs), 6 Lyrics Window styles + customizable behaviors + timing offset, Vinyl paused swipe-to-swap, Paint Droplet expansion (Default & Cover Flow), concise `Stream Info` w/ 4-item `"Show More"` + clickable metadata jumps, FL thermal live spectrograph + static 2D spectrogram, Streaming Addon Sources (`Monochrome`/`Muzo Data`/custom URLs), Dither Off + shapes, A=432Hz Varispeed/Pitch + Tube Amp Sim, and zero stock EQ presets | **Verified by unit & Robolectric tests** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (135/135 passing, incl. `FeatureOverhaul2026Tests`, updated `DazzitCoreTests` & `PlayerPrecisionAndSpotifyTest`, and `OverhaulDeliverablesTest`); live `SoundPool`/AudioTrack varispeed, live network responses from custom/built-in lyrics & addon URLs, static spectrogram MediaExtractor decoding on hardware tracks, and visual touch feel await streaming emulator / device check |
| "Curated Crate-Digging" XMB editorial UI/UX (Home Vibe Tuner/On-Ramp/Rabbit Hole/Command Search + Artist, Album, Explore/Search & Radio screens), customizable 15s (5–60s) stream buffer & instant YTM prefetch, max-res YouTube artwork, 87-phrase synced-only pre-intro lyrics quips, customizable 18-action Player Swipe Bar & long-press More menu, YouTube Music Share, Apple-blur Spotlight long-press menu across all 7 Library UIs + Home + Discovery, Vinyl tonearm continuity, Rotary Disc Rotate+Morph transition, off-by-default guide arcs, 30-slice seam-free Book Spread page flip, Full Art Resolution default, persistent playback checkpoint, and recent-apps swipe resilience | **Verified by unit & Robolectric tests** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (145/145 passing, incl. `CrateDiggingAndPolishTest`, updated `ReadAheadTest`, and `ExperienceOverhaulTests`); live network YouTube streaming latency, OS recent-apps swipe persistence, live RenderEffect blur, 30-slice Book Spread motion, Vinyl tonearm touch feel, and Rotary Disc morph visuals await streaming emulator / device check |
| Web Module Extension System & Network Sandbox (`module_sandbox.rs`, `ModuleUrlGuard`, `ModuleNetworkInterceptor`, `SandboxedModuleMedia`, `ModuleSecurityRepository`, `ModuleDetailsScreen`, `"Allow HTTP for local servers"`) + Last.fm/Libre.fm/ListenBrainz Scrobbling (`ScrobbleManager`) + Discord Gateway v10 Rich Presence (`DiscordPresenceClient`) | **Verified by unit & Robolectric tests; CI Rust & live network pending** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (154/154 passing, incl. `WebModuleSandboxScrobbleDiscordTest`) covering strict `manifest.json` `domains` validation, exact-host & subdomain isolation, HTTPS-only + private/loopback/IPv6/DNS-rebinding SSRF blocking, manual `301`/`302`/`303`/`307`/`308` redirect validation & cross-origin header/body stripping, HLS/DASH/artwork sub-URL gating, locked declared vs fallback `"Allowed Websites"` toggles & 100-entry audit log, MD5 `api_sig` / ListenBrainz payloads / 25–90% threshold / offline queue, and Discord Gateway OP 3 payload & auto-status; `scripts/check.sh` / `cargo test` in CI (`cargo` absent in container) plus live remote Web Modules, Last.fm/Libre.fm/ListenBrainz API calls, and live Discord Gateway WebSocket sessions remain assumed until CI / device check |
| Vinyl & Cassette Deck Studio customizations + Realistic Tape Physics + Portable Walkman ("Casseti") Landscape Deck, 50/50 Landscape Split Player, Morphing Nav Bar, `dazu!` (osu!) & `dazhu` (GD) Rhythm Visualizers, True Gapless Pre-buffering + ReplayGain/LUFS Bit-Perfect Bypass + `.cue` Splitting, Subsonic/Navidrome + UPnP/DLNA + SMB/NFS/WebDAV NAS Clients, Strict Spotify Isolation (`stream/spotify`, default-OFF `"Unofficial, may break"`), Hardened Web Module Sandbox, Japanese Library Lyrics Matching Overhaul (NFKC/Katakana-folding/Bigram Dice/Album Bridge/Shift-JIS & EUC-JP Tag Repair/Why-These-Lyrics), Lyrics Left-Edge Clipping Fix + Line-by-Line Default, and Minimalist Animated Audio Pipeline Flow Chart | **Verified by unit & Robolectric tests + APK build; CI Rust & live hardware/LAN pending** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (174/174 tests passing, incl. `DazuDazhuAudiophileAndJpLyricsTest`, `VinylEdgeWidditR2rSquigTest`, `PlayerOverhaulAndLyricsTest`, `ExperienceOverhaulTests`, `CrateDiggingAndPolishTest`, `DazzitCoreTests`); `rust-core` `cargo test`/`clippy`/`fmt` (`cargo`/`rustc` absent in build container), live streaming emulator visuals/touch feel, real USB DAC gapless handoff, and live LAN NAS / Subsonic / UPnP / NetEase / LRCLIB network calls remain assumed until CI / device check |
| Play-count hiding + sorting (`ALPHABET`, `DATE_ADDED`, `YEAR`, `PLAY_COUNT`, `RELEVANCE`), Library Online/Mixed/Local mode switcher & source filters, zero-permission playlist cover editor, animated playing thumbnail bars, Apple-style anchored long-press Spotlight menu, `VINYL_EDGE` folded into `VinylDeckVariation.EDGE_ZOOMED`, `Open Reel` Cassette variation + 6 clean-room foley WAVs (`48` total SFX), `APPLE_MUSIC` progressive-blur Player UI, Lyrics overhaul (5 `MiniLyricsStyle` looks defaulting to `SEAMLESS_BORDERLESS`, `swapRomanizationAsMain`, 4 new `LyricsAnimationStyle` presets incl. `JAPANESE_KARAOKE` bouncing ball, legacy `SINGLE_LINE_FOCUS` migration), Artwork Color Styling, `144/165/185 Hz` preferred display mode switching, and Play-compliant Declarative JSON Theme Pack Importer | **Verified by unit & Robolectric tests + APK build; device feel pending** | Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (182/182 passing, incl. `OverhaulFeaturesTest`, updated `ExperienceOverhaulTests`, `FeatureOverhaul2026Tests`, and `VinylEdgeWidditR2rSquigTest`); live 144/165/185 Hz panel switching, live `RenderEffect` blur dissolves, Open Reel touch/foley feel, anchored Spotlight menu animation smoothness, and live YouTube/Spotify library syncing await streaming emulator / device check |

## What exists today
- **Rust core (`rust-core/`)**: fidelity authority (`fidelity.rs`, including ReplayGain/LUFS Bit-Perfect bypass), UAC2 descriptor/control parsing, direct USB (`usbfs`) isochronous streaming with feedback pacing, PCM packing, FLAC/WAV/ALAC decoding, DSD (DoP, native, PCM decimation), BPA1 v1 codec & receiver ring buffer (`stream/bpa1.rs`, `Bpa1StreamSession` in `api.rs`), Web Module URL/manifest/redirect/SSRF/size/timeout sandbox (`module_sandbox.rs` exported in `api.rs`), library scanning, DSP (parametric EQ with Squig.link AutoEq/APO import, 10-band graphic EQ, tone shelves, dither), BYOS support code.
- **Android app (`app/`, Kotlin + Jetpack Compose)**: 7 Library UIs with Online/Mixed/Local switcher, source filter chips, and zero-permission playlist cover editing; 9 Player UIs (Default, Cover Flow, Cassette + Portable Walkman Landscape Deck + **Open Reel** w/ 6 clean-room foley cues, Vinyl w/ Standard & **Edge Zoomed** variation, CD Discman, CD Tray, `dazu!` osu! visualizer, `dazhu` Geometry Dash visualizer, **Apple Music** full-bleed progressive-blur player) with 50/50 landscape split layout, morphing nav bar, artwork-sampled element/background styling, `144/165/185 Hz` preferred refresh-rate switching, and Play-policy-compliant declarative JSON Theme/Layout Pack importer; Apple-style anchored long-press Spotlight menu & animated playing thumbnail bars; OneUI Home & Settings; full-bleed XMB player with 8-slot customizable swipe dock (incl. `Output` & Widdit Listen Together); minimalist animated 4-stage `XmbAudioPipelineSheet`; True Gapless pre-buffering + ReplayGain/LUFS + `.cue` sheet scanning + Shift-JIS/EUC-JP tag encoding repair; Subsonic/Navidrome + UPnP/DLNA + SMB/NFS/WebDAV clients; isolated `stream/spotify` toggle (default OFF); hardened Web Module sandbox (OFF by default, explicit install consent, size/time limits, zero local-file/token access); Japanese-grade `LyricsResolver` + 5 `MiniLyricsStyle` looks (`SEAMLESS_BORDERLESS` default) + `swapRomanizationAsMain` + 4 new lyrics animations (`PER_WORD_LIFT`, `PER_LINE_LIFT`, `GLOW_RISE`, `JAPANESE_KARAOKE` bouncing ball); BPA1 v1 Streaming Receiver; Last.fm/Libre.fm/ListenBrainz scrobbling; Discord Gateway v10 Rich Presence; Probe P4.1; and Muzo Connect.
- **Repo housekeeping**: Root `.gitignore` added; committed `.gradle/` build cache and stray `.github/workflows/.gitignore` removed.

## Known issues and housekeeping
- `DazzitViewModel.kt` and `SettingsScreen.kt` remain large and can be split further over time.
- YouTube streaming depends on external extractors and live Google cookie login; offline Saved caching must remain strictly opt-in.
- App update pill UI hook (`AppUpdateState` + Advanced preview toggle) is wired; remote release-check backend is scheduled for **P8 (Polish & Release)**.
- The app ID (`com.aistudio.dazzit.kxmpzq`) and placeholder MIT license are flagged for public release replacement (BRIEF section 12).

## Next steps
1. Run CI Rust checks (`scripts/check.sh` and `scripts/gen-bindings.sh`) to verify `rust-core/src/stream/bpa1.rs` & `rust-core/src/module_sandbox.rs` and regenerate UniFFI bindings for `Bpa1StreamSession` & the Web Module sandbox exports.
2. Proceed to **P6 — Streaming sender** (and then **P7 — DAP D-pad focus navigation**).
3. At **P8 (Final verification & release gate)**, run all batched on-device & visual checks together: Opus/YouTube cookie sign-in/`Saved` cache, live third-party Web Modules, Last.fm/Libre.fm/ListenBrainz scrobbling & Discord Gateway presence, DoP hardware check, rate-change renegotiation (44.1 -> 96 kHz), 10-minute drift endurance, peer-to-DAC BPA1 streaming, and 120–185 Hz UI/animation inspection on the streaming emulator / TB321FU.

## Expected labels right now
Android `AudioTrack` playback and builds without the Rust library show **Processing**. YouTube Music shows **Lossy**. Only paths verified by `rust-core/src/fidelity.rs` show **Bit-Perfect**.

## Decisions log (newest first)
- 2026-12-21: Completed requested player, lyrics, DSP, Smart Lyric Sync, Library Folders, and deck overhaul: (1) changed `Tuning432Settings.speedChangeEnabled` default to `false` and surfaced explicit EQ-independence and active DSP status across `DspRackComponents`, `PeqScreen`, and `XmbAudioPipeline` instead of leaving `"Bypassed"`; (2) fixed `SmartLyricSyncSettingsCard` download wiring (was calling delete), added real public Hugging Face HTTPS model URLs + redirect-following download with SHA-256 verification + local file import via `OpenDocument` (auto-fetching Silero VAD; local alignment inference still requires optional Rust `ai-whisper`/`ai-onnx` build); (3) removed the forced left-shift landscape squish (`LandscapeLeftShiftContainer`), replaced fixed-weight landscape `AnimatedVisibility` splits with `BoxWithConstraints` animated fractions (`0.50f -> 1.0f`) so faded-controls lyrics expand full width and top-to-bottom height across `AnalogPlayerChrome`, `XmbNowPlayingScreen`, and `CoverFlowNowPlayingScreen`, added bottom-left customizable `PlayerMinimizeButton` (with landscape conflict lift), expanded `PlayerNavTargetButton` to 9 targets (`HOME`, `LIBRARY`, `EXPLORE`, `EQ`, `OUTPUT`, `PROBE`, `STATS`, `SETTINGS`, `OFF`, default `HOME`), reversed horizontal artwork swipe (`left = next`, `right = previous`) across applicable player UIs, and added `TrackTransitionEvent` (`AUTO_ADVANCE`) so Cassette, Walkman, Open Reel, Vinyl, Vinyl Edge, CD Player, and CD Tray trigger track-change animations on automatic playback advance; (4) fixed lyrics leading audio by subtracting `AudioTrack` queued latency in `LocalAudioEngine.kt` with `seekHeadBaseFrames` reset on seeks and gapless transitions, fixed premature line-0 display on synced tracks before the first timestamp, and added `LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE` (full-height responsive split lyrics preserving the bottom UI); (5) replaced the Library `FOLDERS` tab with hierarchical `FolderFileManagerBrowser` (breadcrumbs, Up/`BackHandler`, recursive counts, Play All, and smart playlist creation with YouTube Music API sync, Spotify API sync, and folder M3U8 export); (6) refined `PortableWalkmanCassetteView` (removed `"Dazzit"`/`"I"`/`"NORMAL"`, added brushed-metal skeuomorphism, eject/swap animation with clipped tape exit, boundary shake + Cassette seek foley, and coalesced hold-seek commits to eliminate buzzing), rewrote `OpenReelNowPlayingScreen` as a borderless skeuomorphic `OpenReelDeckStage` hosted inside `AnalogNowPlayingShell` (sharing Default bottom UI + Cassette seek SFX/shake, center-hub artwork on the left reel, tape-unthread -> reel-unmount -> swipe gesture state machine), resized `VinylEdgeNowPlayingScreen` platter to 80% height top-anchored with analytical circle-circle groove solver `solveEdgeTonearmAngleDeg`, upgraded `CoverFlowNowPlayingScreen` to full-width showcase with Default bottom UI and bottom-left minimize, and switched `dazu!`/`dazhu!` to non-destructive `fullScreenWhenControlsFade` padding/border animation so elements never disappear on timeout. `rust-core/src/fidelity.rs` is untouched. **Verified:** `compile_applet` succeeded (`Build succeeded - the applet is compiled`) and `./gradlew :app:testDebugUnitTest` passed (`BUILD SUCCESSFUL`). **Assumed / pending:** `rust-core` `cargo fmt`/`clippy`/`test` and UniFFI codegen (`scripts/check.sh`, `cargo`/`rustc` absent in build container); live on-device/streaming-emulator checks for landscape/portrait layouts, gesture feel, `AudioTrack` latency alignment, Walkman/Open Reel/Vinyl/CD animations, and `dazu!`/`dazhu!` fade expansion; live Hugging Face downloads & optional `ai-whisper`/`ai-onnx` alignment; live YouTube Music/Spotify playlist API sync; and sourcing external CC0 vinyl-swapping audio recordings (external Freesound fetch unreachable in container, so existing bundled `sfx_vinyl_disc_*.mp3` cues are retained and triggered across both Vinyl variations).
- 2026-12-21: Upgraded `dazu!` to an authentic `512 × 384` osu!-style beatmap & auto-play engine (Rust core + Kotlin mirror), fixed Dazzle's abrupt artwork border and permablurred/unsynced lyrics, enlarged Apple-style lyrics animation, and switched main app typography to **Inter**: (1) added `rustfft`, `realfft`, and `rand_chacha` to `rust-core/Cargo.toml` and implemented read-only multi-band spectral flux analysis, BPM autocorrelation/subdivision snapping, sustain envelope, RMS energy windows, deterministic `512 × 384` flow/jump/burst/stream/slider/kickslider/reverse/stack/combo generation, AR/CS math, Catmull-Rom auto-cursor, hit ripples, and `±150 ms` `visual_offset_ms` in `rust-core/src/beatmap.rs` (exported via `api.rs`, `fidelity.rs` untouched) with matching UniFFI stubs in `DazzitCoreFallback.kt`; (2) built pure-Kotlin mirror `OsuBeatmapEngine.kt` and upgraded `DazuPlayfieldStage` to render the `4:3` `512 × 384` playfield with combo numbers, AR approach rings, bordered slider polylines, follow circles, reverse arrows, hit ripples, and Catmull-Rom auto-cursor trail, plus persisted `visualOffsetMs` slider in Player UI Studio; (3) fixed Dazzle (`AppleMusicNowPlayingScreen`) hard horizontal artwork seam by masking sharp artwork with `BlendMode.DstIn` all the way to `0%` opacity over an extended blurred continuation melting into Cider/Diffuse; (4) fixed permablurred lyrics bug in `LyricsComponents.kt` (`distanceFromActive.coerceIn(1, 3)` forced blur onto every unsynced/pre-intro line), gated blur to genuinely synced locked lines only, added **UNSYNCED · AUTO-SCROLL** notice badges and proportional progress scrolling in `BottomLyricsCaptionStrip` and Dazzle (passing `durationMs` across callers), and enlarged Apple-style lyrics sizing/spring drift; (5) bundled **Inter** locally via `font-util` (`res/font/inter.ttf`) across every M3 Typography slot with calibrated SF-Pro-like tracking and generous line heights. **Verified:** `./gradlew :app:testDebugUnitTest` (255/255 passing, incl. `OsuBeatmapAndLyricsUpgradeTest`) and `compile_applet`. **Assumed:** `rust-core` `cargo test`/`clippy`/`fmt` and UniFFI codegen (`scripts/check.sh`) await CI since `cargo`/`rustc` are absent in this container; live Dazzle dissolve appearance, Inter metrics across all screens, unsynced mini-lyrics pacing, real-music FFT lock, and `dazu!` visual offset feel require emulator/hardware check.
- 2026-12-21: Implemented full-queue drag-and-drop, Dazzle rename + Cider/Diffuse living backdrop + bleed-through fix, Tempo-inspired local listening journal/widget, and on-device vibe/BPM engine for `dazu!` and `dazhu`: (1) renamed `PlayerUiStyle.APPLE_MUSIC` display title to `"Dazzle"` and moved it directly beside `DEFAULT` (preserving stored enum key `"APPLE_MUSIC"`); (2) added `PlayerBackdropStyle` (`CIDER` reactive fluid mesh / `DIFFUSE` calm blurred album bloom) persisted via `SettingsRepository` and exposed in `PlayerUiStudioScreen` for both Default and Dazzle; (3) fixed Dazzle overlay bleed-through/scroll-through with an opaque base surface, pointer-input consumption + downward sheet drag dismissal, and wired Dazzle's queue button to the real `QueueSheet` modal; (4) removed hard `24`/`16`-track truncation caps in `SmartAudioEngine` and `DazzitViewModel` radio queues, removed `QueueSheet`'s `360.dp` height cap (`skipPartiallyExpanded = true` on all callers), and added handle-based drag-and-drop reordering with haptics and edge auto-scroll; (5) added pure on-device `SongVibeEngine` + widened `RhythmGrid` (50–200 BPM, onset confidence, energy envelope, slow-intro readiness gate) driving `dazu!` and `dazhu` density, approach/scroll speed, slider bias, portal cooldown, intro hold, and vibe pill HUD; (6) extended `ListeningStatsRepository` backward-compatibly with daily buckets, capped 500-entry play log, streaks, 12-week heatmap, `7D`/`30D`/`All` trends, added `DazzWazzItJournalViews`, zero-permission `ShareStatCardExporter` PNG export via `FileProvider`, and `DazzWazzItWidgetProvider` home widget (no `NotificationListenerService`, honoring `AGENTS.md` rule 3). **Verified:** `./gradlew :app:testDebugUnitTest` (251/251 passing, incl. `ExperienceUpgrade2026Tests` & `SpatialRhythmTest`) and `compile_applet`. **Assumed:** Live drag-and-drop touch feel, Cider/Diffuse GPU smoothness, live audio-reactive BPM lock timing on real music, Android share sheet UX, and home widget pinning require on-device / emulator verification.
- 2026-12-21: Hardened DAC It! sender hot path and reconciled roadmap docs: (1) replaced `Thread.sleep(3)` polling in `PlaybackWindow` (`QuickLan.kt`) with an `Object` monitor `wait`/`notifyAll` so receiver acks wake `reserve()` immediately while keeping bounded cancel checks and synchronized `available()`; (2) hoisted `MAGIC_FRAMED` header check and removed per-packet `ByteBuffer.wrap` allocation for big-endian Opus frame-count reads in `DacItSender.transfer()` (left `coverFrame()` ordering unchanged because `DacItReceiver` ignores `EXT_ART` once `active == true`); (3) added `windowReserveWakesOnAcknowledge` in `DacItTransportTest.kt`; (4) aligned `BRIEF.md` (`targetSdk = 36`, 9 Now Playing themes, implemented P6 sender & P7 `DapControls`) and `STATUS.md` current phase. **Verified:** `./gradlew :app:testDebugUnitTest` (full suite passed before edits) and `./gradlew :app:testDebugUnitTest --tests "app.dazzit.player.DacItTransportTest"` after edits. **Assumed:** Real-device latency/jitter on Y700/A04, native Rust CI (`cargo test`/`clippy`/UniFFI codegen), and `compact` APK runtime behavior remain unverified in this Android-only environment.
- 2026-12-21: Synced `app/src/uniffiFallback/kotlin/uniffi/dazzit_core/DazzitCoreFallback.kt` with `rust-core/src/api.rs` so Android-only builds without generated UniFFI bindings compile cleanly: added `ReceiverBufferStats`, `Bpa1FileSource`, `SourceTrack`, `SourceCatalog`, `parseSourceCatalog`, `btPack`, `btUnpack`, `playerStereo`, `LinkEncoder`, `LinkDecoder`, and `Bpa1StreamSession` (`finishInput`, `drainPcmBytes`, `bufferStats`). **Verified:** `compile_applet` succeeded. **Assumed:** Native Rust library `libdazzit_core.so` (and live UniFFI bindings) are not built in this Android-only container, so calls into those stubs throw `UnsatisfiedLinkError`; `app/google-services.json` is not present, so Firebase Google Services plugin application is skipped at build time.
- 2026-12-19: Completed the 10-part Player, Library, Lyrics, Refresh Rate & Custom Theme Pack overhaul: (1) hid visible play counts/albums while keeping silent counts for `DetailSortOption` sorting (`ALPHABET`, `DATE_ADDED`, `YEAR`, `PLAY_COUNT`, `RELEVANCE`) on Album, Artist, and Search pages; (2) added Library `HomeFeedMode` switcher pill + `LibrarySourceFilter` chips merging YouTube Music playlists and toggle-gated Spotify liked songs; (3) added zero-permission `PickVisualMedia` playlist cover overrides (local & online) and subtle 3-bar `AnimatedPlayingThumbnailOverlay` on active tracks; (4) upgraded `SpotlightContextMenu` to Apple-style anchored long-press preview + popup (`ABOVE`/`BELOW`/`CLAMPED_SHIFT` solver, synchronized damped spring, background blur); (5) folded legacy `PlayerUiStyle.VINYL_EDGE` into `VinylPlayerConfig.deckVariation = VinylDeckVariation.EDGE_ZOOMED` inside `VinylNowPlayingScreen` with automatic settings migration; (6) added `CassetteDeckLayout.OPEN_REEL` variation (`OpenReelNowPlayingScreen`) with area-conserving spool radii, interactive mount/head-thread gestures, and 6 clean-room synthesized foley WAVs (`PlayerUiSfx` total `48`); (7) added top-level `PlayerUiStyle.APPLE_MUSIC` (`AppleMusicNowPlayingScreen`) featuring full-bleed edge-to-edge top artwork dissolving via progressive blur into an artwork-sampled ambient backdrop (keeping total `PlayerUiStyle` count at `9`); (8) overhauled mini-lyrics (`BottomLyricsCaptionStrip`) with a larger pill and 5 `MiniLyricsStyle` looks (`SEAMLESS_BORDERLESS` default), added `swapRomanizationAsMain`, removed redundant `SINGLE_LINE_FOCUS` behavior mode (migrating safely to `LINE_SCROLL` + independent `singleLineOnly`), and rendered `PER_WORD_LIFT`, `PER_LINE_LIFT`, `GLOW_RISE`, and `JAPANESE_KARAOKE` bouncing ball; (9) added `applyPreferredRefreshRate` in `MainActivity` for `AUTO` / `60` / `90` / `120` / `144` / `165` / `185 Hz` plus `ArtworkStylingAndDisplayCard` and Play-policy-compliant `DeclarativeThemePackCard` (JSON-only, rejects executable/script patterns) in `PlayerUiStudioScreen`; (10) fixed `EmbeddedArtCache.load` call in `ArtworkColorStyling.kt`, `AppleMusicPlayerConfig` / `DisplayRefreshRateTarget` field names, and `LyricsComponents` imports. **Verified:** `compile_applet` (debug APK build) and `./gradlew :app:testDebugUnitTest` (182/182 unit & Robolectric tests passing, incl. `OverhaulFeaturesTest`). **Assumed:** live 144/165/185 Hz display switching, `RenderEffect` blur smoothness, Open Reel touch/foley playback latency, anchored Spotlight animation feel, and live YouTube/Spotify library syncing on physical hardware / streaming emulator.
- 2026-12-19: Fixed CI `:app:processDebugGoogleServices` failure when `app/google-services.json` is absent: (1) made the `com.google.gms.google-services` plugin conditional on `google-services.json` existing in `app/build.gradle.kts`; (2) added optional `GOOGLE_SERVICES_JSON_BASE64` secret decoding in `.github/workflows/ci.yml` (mirroring `DAZZIT_DEBUG_KEYSTORE_BASE64`, no hardcoded credentials); (3) switched `WidditAuthAndErrors.kt` to look up `default_web_client_id` via `resources.getIdentifier` and guarded `Firebase.auth.currentUser` so builds without Firebase config compile and run cleanly. **Verified:** `compile_applet` (debug APK build with `app/google-services.json` present) and `VinylEdgeWidditR2rSquigTest`. **Assumed:** CI build without `GOOGLE_SERVICES_JSON_BASE64` set (and cloud Widdit sign-in requires supplying `GOOGLE_SERVICES_JSON_BASE64` or committing a valid project config).
- 2026-12-19: Fixed CI `rustchecks` and APK artifact upload masking: (1) wrapped the >100-char `assert!` in `rust-core/src/module_sandbox.rs` (`sandbox_blocks_local_file_and_content_schemes_strips_tokens_and_enforces_size_limit`) to match `cargo fmt --all -- --check`; (2) added `extract_unsupported_scheme` / `extractUnsupportedScheme` across both `rust-core/src/module_sandbox.rs` and `ModuleUrlGuard.kt` so empty-authority non-HTTP URLs (`file:///etc/passwd`, `content://...`) consistently return `UnsupportedScheme` instead of `InvalidUrl`, and tightened `DazuDazhuAudiophileAndJpLyricsTest` to assert `UNSUPPORTED_SCHEME`; (3) added `id: assemble_apk` to `Assemble Debug APK` in `.github/workflows/ci.yml` and changed `actions/upload-artifact@v4` from `if: always()` to `if: steps.assemble_apk.outcome == 'success'` so failed builds no longer mask Gradle errors with a missing-APK error. **Verified:** `compile_applet` (debug APK build) and targeted unit/Robolectric tests (`DazuDazhuAudiophileAndJpLyricsTest` & `WebModuleSandboxScrobbleDiscordTest`). **Assumed:** `cargo fmt`/`clippy`/`test` in CI (`cargo`/`rustc` absent in Android build container) and any separate CI-only `Assemble Debug APK` failure (paste its Gradle error output if it still fails on the next run).
- 2026-12-19: Completed the 9-part Audiophile, Visualizers, Walkman Landscape, Japanese Lyrics & Pipeline overhaul: (1) expanded Vinyl (19 finishes, translucent/splatter/picture disc) & Cassette/Reel Studio customizations + realistic seekbar-coupled tape pack physics (single leader wrap at start/end, 6-tooth hexagonal hubs); (2) added 50/50 landscape split player layout (`AnalogNowPlayingShell`, `DefaultNowPlayingScreen`, `CoverFlowNowPlayingScreen`) and shared-element morphing bottom nav transitions (`NavMorphTransition`) replacing horizontal swipes; (3) built lightweight procedural Canvas rhythm visualizers `dazu!` (osu! circles/sliders/spinners) and `dazhu` (Geometry Dash cube/ship/wave/portals) with auto song-start artwork blur + customizable blur strength/effect + toggleable Interactive Play; (4) added True Gapless pre-buffering (`LocalAudioEngine`), ReplayGain/LUFS scanning & automatic `Bit-Perfect` bypass (`fidelity.rs`, `ReplayGainProcessor`), and `.cue` sheet track splitting (`CueSheetParser`, `LibraryScanner`); (5) added Portable Walkman ("Casseti"-style) cassette variation (`PortableWalkmanCassetteView`), fixed left-edge active lyrics clipping (`TransformOrigin(0f, 0.5f)` + inset padding), and set Line-by-Line (`VINYL_SCROLL`) as the default lyrics animation; (6) implemented Subsonic/Navidrome (`SubsonicClient`), UPnP/DLNA (`UpnpDlnaClient`), and SMB/NFS/WebDAV (`NetworkShareClient`) browsing & streaming in Settings; (7) isolated all Spotify code inside `app.dazzit.player.stream.spotify` behind a default-OFF `"Unofficial, may break"` Settings toggle with zero token/cookie logging, and hardened the Web Module sandbox (OFF by default, explicit install consent dialog, zero local file/token access, 256 KiB manifest / 8 MiB payload / 12 s timeout in both `module_sandbox.rs` & Kotlin); (8) overhauled `LyricsResolver.kt` for Japanese libraries (NFKC + CJK punctuation strip + katakana->hiragana folding, bigram Dice >= 0.85 title / exact <= 3 chars / artist split + cross-script rendaku-tolerant romaji >= 0.80, album script-bridge signal, strict +/-3 s duration with >= 0.95 TV-size override, NetEase alias/transNames + unknown-artist rejection, Shift-JIS/CP932/EUC-JP garbled tag repair & `"Fix tags"` skip, LRCLIB -> NetEase -> rest priority, `"Why these lyrics?"` breakdown); (9) redesigned `XmbAudioPipelineSheet` into the minimalist 4-stage (`Source`/`Decoder`/`Processing`/`Output`) vertical monospaced chart with glowing status dots and subtle animated connector flow pulses, and fixed a `DazzitViewModel` initialization-order NPE on `spotify` vs `_uiState`. **Verified:** `compile_applet` (debug APK build) and `./gradlew :app:testDebugUnitTest` (174/174 unit & Robolectric tests passing, incl. `DazuDazhuAudiophileAndJpLyricsTest`). **Assumed:** `rust-core` `cargo test`/`clippy`/`fmt` (`cargo`/`rustc` unavailable in Android build container), live streaming emulator visuals/touch feel, real USB DAC gapless lock retention, and live LAN NAS / Subsonic / UPnP / LRCLIB / NetEase network responses.
- 2026-12-18: Applied all 5 `cargo fmt --all -- --check` formatting diffs and resolved `clippy::question_mark` in `rust-core/src/module_sandbox.rs` (`parse_url_parts` bracketed IPv6 port check); CI Rust job confirms `cargo fmt`/`clippy`/`test` (`cargo`/`rustc` absent in Android build container).
- 2026-12-18: Upgraded Streaming Addon Sources into a sandboxed Web Module system and added Last.fm/Libre.fm/ListenBrainz scrobbling plus Discord Gateway Rich Presence: (1) added deterministic manifest/URL/SSRF/redirect enforcement in Rust (`rust-core/src/module_sandbox.rs` + `api.rs` + `DazzitCoreFallback.kt`) and Kotlin (`WebModuleManifest`, `ModuleUrlGuard`, `ModuleNetworkInterceptor`, `SandboxedModuleMedia`, `ModuleSecurityRepository`), rejecting non-lowercase/wildcard/port/path/IP `domains`, enforcing exact host matching + origin inclusion, blocking RFC1918/loopback/link-local/CGNAT/IPv6/DNS-rebinding targets unless `"Allow HTTP for local servers"` is enabled for private/local hosts, disabling OkHttp auto-redirects to block HTTPS->HTTP downgrades/unlisted hops with synthetic `403`, stripping cross-origin headers down to `{Accept, User-Agent, Range}`, refusing cross-origin request bodies except `303` -> `GET`, guarding HLS/DASH/artwork URLs, logging 100 events/module, and locking `domains`-declared manifests read-only in `ModuleDetailsScreen` while surfacing per-host `"Allowed Websites"` toggles when `domains` is omitted; (2) implemented `ScrobbleManager` (AES-256 `EncryptedSharedPreferences`, MD5 `api_sig` for Last.fm & Libre.fm, ListenBrainz `/1/submit-listens` & `/1/validate-token`, customizable 25–90% threshold slider defaulting to 50%, and persistent offline retry queue) wired into `DazzitViewModel`; (3) implemented `DiscordPresenceClient` (Gateway v10 WebSocket OP 10/1/2/3 heartbeat & Listening presence with templates `{title}`/`{artist}`/`{album}`/`{codec}`/`{sampleRate}`/`{bitDepth}`, Playing vs Paused auto-status, live preview, and controls in `Streaming.kt`). Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (154/154 tests passing, incl. `WebModuleSandboxScrobbleDiscordTest`); CI Rust compilation (`cargo test`/`clippy`/`fmt` via `scripts/check.sh` — `cargo`/`rustc` not installed in container) plus live third-party Web Modules, scrobble endpoints, and Discord Gateway WebSocket sessions are assumed until CI / device check.
- 2026-12-18: Completed the "Curated Crate-Digging" XMB editorial discovery & 15-part engineering polish pass: (1) added neutral low-glare warm off-white/deep-charcoal surfaces, `EditorialDisplayFontFamily` (`Playfair Display`), strict shape semantics (`CircleShape` avatars, `0dp` sharp album covers, `16dp` mix cards, pill tags), Home Vibe Tuner + On-Ramp + Rabbit Hole + Command Search preview pills, and dedicated `ArtistDetailScreen`, `AlbumDetailScreen`, `ExploreSearchScreen`, and `RadioStationScreen` routes (`MainActivity`); (2) reduced default stream buffer to `15s` with a `5s–60s` Streaming slider, `SongCache.prefetchStream`, and parallel URL resolution/chunked `RangeSource`; (3) upgraded YouTube artwork URLs via `upgradeYouTubeArtworkUrl` (`=w1200-h1200-l90-rj`/`maxresdefault.jpg`) and set `ArtResolution.FULL` (`maxDimPx = 0`) as default across all 7 Library UIs and artwork loaders (fixing `LibraryWall3DView` & `LibraryScreen` caps); (4) added 87-phrase 5-tier synced-only `LyricsIntroQuips` (sole Mythic `"Dazz It!"`); (5) built customizable 18-action `PlayerDockAction` swipe bar + Studio customizer (`PlayerUiStudioScreen`) and complementary long-press Title/Artist `"More"` sheet across all 6 Player UIs plus YouTube Music `Share`; (6) wrapped all 7 Library UIs, Home, and Discovery screens in Apple-blur `SpotlightContextMenuHost` (Add to Queue 1st, Add to Playlist 2nd); (7) unified `VinylNowPlayingScreen` tonearm onto a single `Animatable` for zero-teleport continuity and added phase-locked Rotary Disc Rotate+Morph transitions (`computeMorphDiscRotationDeg`) for Vinyl/CD Player/CD Tray; (8) defaulted background guide arcs to OFF with toggles in Player & Library Studios and reduced UI verbosity; (9) overhauled `LibraryBookView` to 30 seam-free overlapping paper slices with pinned left leaf and C2-smooth cylindrical bow; (10) added `PersistedPlaybackCheckpoint` exact position persistence and `stopWithTask="false"` + `START_STICKY` in `PlaybackService`. Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (145/145 passing, incl. `CrateDiggingAndPolishTest`, `ReadAheadTest`, and `ExperienceOverhaulTests`); live network YouTube playback startup time, OS swipe-from-recents survival, RenderEffect blur, and live animation/touch feel are assumed until streaming emulator / device verification.
- 2026-12-18: Completed the 10-part overhaul: (1) added whole-song + metadata `CjkLanguageContext` detection in `LyricsRomanizer` so all-Kanji Japanese lyric lines use Kuromoji Hepburn Romaji rather than Chinese Pinyin; (2) changed default `uiSize = 0.75f` across all 6 `PlayerUiConfig` classes while retaining `1.0f` max scale; (3) added `Kugou` & `QQ Music`, priority reordering, per-provider toggles, and custom HTTP/LRCLIB URL endpoints in `LyricsProvidersConfig` + `LyricsResolver` + `SettingsScreen`; (4) built 6 selectable Lyrics Window UIs (`Apple Music` default, `Spotify`, `YouTube Music`, `Karaoke Stage`, `Cinema`, `Minimal`), customizable behaviors (`Word Scroll`, `Line Scroll`, `Smooth Fade`, `Line Disappear`, `Progressive Fade`, `Only One Line`, `Blur Inactive`), and `-5000..+5000 ms` timing offset; (5) added HTML-faithful paused-disc swipe-to-swap animations and foley to `VinylNowPlayingScreen`; (6) extended `PaintDropletTransition` onto Default XMB & Cover Flow player artwork; (7) streamlined `FileInfoSheet` with larger concise rows, 4-item limit + `"Show More"`, and clickable Title/Artist/Album/Location popups jumping to local Library or YouTube Music; (8) upgraded `AudioPipelineVisualizers` with a 160-bin FL-Studio thermal spectrograph above a 2D static track spectrogram (`TrackSpectrogramAnalyzer`); (9) added `AddonSourcesConfig` + `AddonSourceManager` in Streaming settings housing `Monochrome` (`https://monochrome.st`), `Muzo Data`, priority arrows, toggles, endpoint probes, and Play-compliant URL-only custom addons (`https://flacdownloader.com/`, `https://github.com/monochrome-music/monochrome`); (10) removed `"Warm tilt"` & `"Harman IEM 2019"` and all GEQ stock presets (`PeqEngine.flatDefault()`), defaulted `DitherSettings` to `OFF` with selectable `TPDF`/`RPDF`/`High-Pass TPDF`/`Noise-Shaped` + depth, and added `Tuning432Processor` (`speedChangeEnabled` default ON via `AudioTrack.setPlaybackRate`, OFF via dual-window pitch shifter) and `TubeAmpProcessor` (`300B Triode`, `EL34 Pentode`, `KT88 Push-Pull`, `12AX7 Preamp`), gating `corePlayer.setDitherActive` so altered PCM never reports Bit-Perfect. Verified via `./gradlew :app:testDebugUnitTest` (all 135/135 tests passing, incl. `FeatureOverhaul2026Tests`) and `compile_applet`; live UI animations, `AudioTrack` varispeed/tube warmth feel, static MediaExtractor decoding on hardware files, and live lyrics/addon HTTP endpoints are assumed until streaming emulator / device check.
- 2026-12-17: Fixed CI `:app:testDebugUnitTest` failures by catching non-`VirtualMachineError` JNA/UniFFI `Throwable`s with cached fallback in `RustFidelityBridge.createDefault()`, scoping `SettingsRepository`/`ListeningStatsRepository` DataStore instances per `applicationContext` (`WeakHashMap`), aligning Robolectric `@Config(sdk = [35])`, and stabilizing Robolectric Compose frame flushing & ViewModel startup waits. Replaced custom regex romanizers with offline libraries (`com.atilika.kuromoji:kuromoji-ipadic:0.9.0`, `net.crizin:korean-romanizer:2.0.1`, and Maven Central `io.github.biezhi:TinyPinyin:2.0.3.RELEASE` providing `com.github.promeg.pinyinhelper.Pinyin` + Kuromoji `META-INF` packaging exclusions) in async cached `LyricsRomanizer` wired into `LyricsComponents` & `DazzitViewModel`. Added selectable `MiniplayerTransitionStyle` (`PAINT_DROPLET` default ~750ms multi-tone paint ball drop & radial splash behind hardware overlays, and `REFINED_Z_INDEX` overlay z-index elevation) across `MainActivity`, `StitchChrome`, `PaintDropletTransition`, Cassette/Vinyl/CD/CD Tray screens, `PlayerUiStudioScreen`, and `SettingsScreen`. Added read-only lock-free `LiveAudioTelemetryBus` PCM tap (zero extra permissions, no system audio capture) powering stacked real-time Stereo dBFS Level Meter (with tappable CLIP reset) + Log FFT Frequency Spectrum Analyzer (with HF cutoff marker) inside `XmbAudioPipelineSheet`, plus independent `10%–100%` Center Artwork Opacity sliders in `PlayerUiStudioScreen` for Cassette, Vinyl, CD Player, and CD Tray. Added OneUI IME-aware search bar lift (`rememberIsImeVisible` + `oneUiImeSearchDockPadding`) hiding bottom chrome while typing in Home, Library, and Settings across portrait & landscape. Verified via `./gradlew :app:testDebugUnitTest` (129/129 passing) and `compile_applet`; live Paint Droplet visual cadence, real hardware audio PCM visualization, portrait/landscape IME insets, and CI Rust+UniFFI runner execution are assumed until device/CI check.
- 2026-12-17: Restored boundary-seek resistance across Cassette, CD Player, and CD Tray (`cassetteSeekModeFor` / `cdSeekModeFor` with 50ms edge tolerance, non-spinning subtle shake strain animation, and CC0 Freesound foley `sfx_cassette_seek_resist.mp3` & `sfx_cd_seek_resist.mp3` via `UiSoundEngine` with 180ms throttling); fixed Vinyl tonearm edge precision analytically via Law of Cosines (`vinylArmAngleForGrooveRadius`, landing stylus diamond tip at `183.5/200` outer lead-in groove edge, `90.0/200` inner run-out groove, and `220.0/200` parked); added stage-only `uiSize` (`0.65..1.0`) and `uiScale` (`0.70..1.15`) controls across all 6 `PlayerUiConfig`s and `PlayerUiStudioScreen` + enlarged every Player UI to its maximum non-overlapping container scale (affecting only stage elements, never bottom player chrome); removed the redundant `"Style & Seekbar"` dropdown from `SettingsScreen`; and built a clean-room Spotify integration (`SpotifySessionStore` AES-256 encrypted `sp_dc`/token storage, `SpotifyClient` TOTP + `client-token` + Pathfinder GraphQL + `canvaz-cache` Protobuf with strict HTTPS host allowlists, `SpotifyManager`, hardened `SpotifyLoginScreen`, muted looping `SpotifyCanvasLayer`, Library `Playlists` tab sync, local-lossless-first / YouTube-Music-fallback track playback never marked Bit-Perfect, and Streaming settings controls). Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (125/125 passing); live Spotify login/network sync, Canvas video rendering, visual layout fit, and foley audio timing await streaming emulator / hardware check.
- 2026-12-17: Implemented strict mechanical playback gating across Vinyl, Cassette, CD Discman, and CD Tray (`LibraryUiConfig`, `LocalAudioEngine.playUri(startPaused = true)`, `DazzitViewModel` token-gated `MechanicalGateKind` state machine, `VinylNowPlayingScreen`, `CassetteNowPlayingScreen`, `CdPlayerNowPlayingScreen`, `CdTrayNowPlayingScreen`, `MainActivity`): selecting or switching tracks in mechanical themes prepares audio silently (`startPaused = true`) until the tonearm finishes lifting/swinging/dropping or the door/lid/tray completes closing/latching (+ closed spin-up/engage lead-in when already latched); dragging the Vinyl tonearm keeps audio silent until finger-release drop; Cassette Simulation Mode respects manual/auto rewind cancellation & post-rewind commit; in-app Miniplayer follows the mechanical lead-in while headset/media-session hardware buttons (`PlaybackSessionTransport`) bypass the gate instantaneously. Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (118/118 passing); live AudioTrack buffer prime feel and physical device touch latency await streaming emulator / hardware check.
- 2026-12-17: Deep re-audit & polish pass across the player overhaul: synchronized `"player_container"` and `"player_artwork"` shared bounds onto one crisp Apple spring (`0.88f` damping, `420f * speed²` stiffness, `Rect.VisibilityThreshold`) + `170–200ms` tween fades (`MainActivity`, `StitchChrome`) and hoisted Vinyl's center label shared-element modifier outside the rotating platter layer to eliminate the ~1.5s square artwork lag; softened `XmbPspGoWallpaper` & `XmbSilkWaveBackdrop` ribbon alphas further; refined Vinyl tonearm lift-before-swing, `REPEAT_ONE` reset, 3D cue lift, and non-stealing stylus drag hit-testing; fixed Cassette Simulation Mode live-playing auto-resume (`latestIsPlayingLive` + `pausedForRewind`) and added 3-stage HTML door unlatch/closing-resist/latch-click detents; fixed CD Discman upward lid-drag sign, 3-stage lid detents, and open-lid disc-tap close; added CD Tray 680ms motor-pause backlash before tray extend, radial laser sled seek glow after close, extended-disc tap close, and closed smoked-glass tap/locked-resist swipe; tightened `LyricsResolver.isMetadataMatch` (stripping parenthetical edition suffixes while rejecting short-word partial title false positives and `unknown` artists); upgraded `CompactChoiceChip` and `CanvasLyricsStage` actions to `48.dp` minimum touch targets; flushed Compose snapshots in `ExperienceOverhaulTests.clickByTag` and added mechanical player smoke tests. Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (115/115 passing); live rendering smoothness, physical gesture feel, and live online lyrics API responses are assumed until streaming emulator / hardware check.
- 2026-12-16: Fixed `LibraryUiStudioScreen` overlapping customization controls (`Column` layout) and removed redundant inline Library theme cards from `SettingsScreen`; removed static Home hero wave (`Streaming.kt`) and softened animated XMB wallpaper waves (`FidelityComponents.kt`); built live continuous Apple-style shared-artwork geometric morph (`MorphingArtworkOverlayClip` + `computeMorphCornerRadiusPx`) from miniplayer into Vinyl/CD/Cassette/CoverFlow/Default bounds without rotating-layer jumps; aligned Vinyl, Cassette (permanent top hinged `#cassette-door` with exact closed/open hitbox and upper 44% exposed bay swipe), CD Discman (locks lid during playback, short-tap skip vs hold seek), and CD Tray (pauses motor before opening, short-tap skip vs hold seek) to HTML specs and removed vertical swipe-up lyrics in `AnalogPlayerChrome`; added Cassette Simulation Mode (`CassettePlayerConfig` + Studio controls + 1..50 remembered-position history + animated rewind/auto-play choreography); enforced strict local-first lyrics, 4 toggleable Settings providers (`LRCLIB`, `Karalyr`, `NetEase`, `Lyrics.ovh`), strict Title/Artist/Duration match verification (`LyricsResolver.isMetadataMatch`), failed-refresh Metadata Edit & Retry popup modal, and guarded `CanvasLyricsStage` backdrop `rememberInfiniteTransition`; fixed Shuffle previous-track repeat/stay-on-current bug (`DazzitViewModel.resolvePreviousTrack`); expanded offline Japanese Kanji + Chinese Simplified/Traditional Hanzi romanizer (`LyricsRomanizer`). Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (114/114 passing); live visual smoothness, gesture feel, and live network lyrics responses are assumed until streaming emulator / hardware verification.
- 2026-12-16: Fixed Cassette manual-eject + horizontal tape-swipe crash (eliminated `awaitEachGesture` busy-spin by always suspending on `awaitFirstDown` first across Cassette, Vinyl, CD Player, and CD Tray; placed `.pointerInput(Unit)` before `.graphicsLayer` translations; placed `.zIndex(...)` first in modifier chains so opened cassette bay / CD disc / extended tray layer cleanly above doors/lids/glass; switched `cd_tray_carriage` vertical slide to GPU `graphicsLayer { translationY }` matching `chassisPanY`; read local `mutableStateOf` flags directly inside gesture scopes; made reduced-motion track swaps synchronous). Strictly aligned Cassette, Vinyl, CD Player, CD Tray hardware stages and `PlayerUiStudioScreen` previews to the 4 reference HTML designs while preserving `AnalogNowPlayingShell` lyrics/controls, Material 3 theming, and Studio customization toggles (`PlayerUiConfig` defaults aligned). Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (106/106 passing, incl. `manualEjectAndHorizontalSwipeAcrossCassetteAndCdCompletesWithoutHanging`); live rendering and touch feel await streaming emulator / hardware check.
- 2026-12-16: Updated `CassetteNowPlayingScreen` (corner micro-screws, hardware label header w/ LED & accent stripe, smoked acrylic window with configurable album art underlay, trapezoid tape head bridge & capstans, velocity-coupled seekbar scrub, Repeat-One auto-rewind pulse), upgraded `CdPlayerNowPlayingScreen` (Portable Discman with hinged smoked lid, 3D-tilting bezel keys, twin optical rails & radial laser sled, locked-lid resist, drag-to-swap), added `CdTrayNowPlayingScreen` (`PlayerUiStyle.CD_TRAY` motorized Hi-Fi tray deck with auto camera pan and front console keys), bundled 15 CD/Tray foley MP3 samples in `res/raw/sfx_cd_*.mp3` (40 total `PlayerUiSfx` cues) with per-player UI sound toggles, added `fullDiscArtwork` toggle across Vinyl/CD/CD Tray and `disableTonearmSeekbar` toggle on Vinyl, and built dedicated `PlayerUiStudioScreen` and `LibraryUiStudioScreen` pages with live interactive previews and per-UI customization accessible from Settings (`settings_open_player_ui_studio` / `settings_open_library_ui_studio`). Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (105/105 passing); live touch feel, visual polish, and `SoundPool` latency await streaming emulator / hardware check.
- 2026-12-16: Upgraded `CassetteNowPlayingScreen` (Walkman top-edge `[REW, PLAY, FF, STOP, EJECT]` piano keys, recessed deck bay with internal drive spindles & retracting magnetic head, hinged smoked door cover, direct shell lift/swipe-to-swap/locked-door resist, tape-end motor strain shake/pulse, and aged-motor backlash) and `VinylNowPlayingScreen` (bare center spindle, direct disc lift/spindle-clearance drag/swipe-to-swap/locked-groove resist, tonearm clip-resist detent/drop bounce, aged-motor backlash, and groove seek tremor) while preserving the app's base M3 theme and `AnalogNowPlayingShell`. Bundled 25 foley MP3 samples in `res/raw/sfx_*.mp3`, extended `UiSoundEngine` with dual `SoundPool` instances (`USAGE_MEDIA` vs `USAGE_NOTIFICATION`), and added 4 independent Settings controls for Library UI Sounds (on/off + Media/System output) and Player UI Sounds (on/off + Media/System output) across Settings categories and live search. Verified via `compile_applet` and `./gradlew :app:testDebugUnitTest` (all 103 tests passing); real-time audio routing mix and gesture latency await streaming emulator / hardware check.
- 2026-12-16: Fixed CI `cargo fmt --all -- --check` formatting diffs in `rust-core/src/stream/bpa1.rs` (4 flagged line-wraps) and resolved Clippy `needless_lifetimes` (`read_str`), `useless_vec` (`control_messages_round_trip`), and `expected_sequence` check; `cargo`/`rustc` is absent in the Android build container so GitHub Actions CI confirms the Rust job.
- 2026-12-16: Updated `VinylNowPlayingScreen` to replace the boxed turntable plinth with the full-bleed centered machined aluminum platter, radial strobe rim ticks, micro-groove 12" vinyl disc with anisotropic XMB sheen and rotating center album label/spindle, bottom vertical fade, bottom-left gimbal/anti-skate dial, dashed primary groove seekbar arc (`-100°` to `-134°`), and articulated mirrored S-shaped metallic tonearm with interactive drag-to-seek / swing-right-to-pause (`-94°` threshold, `-86°` park) / pull-left-to-play and stylus LED feedback (`vinylTonearmGeometryAndRobolectricCompositionWorkAcrossPlayAndPause` + `compile_applet` verified; live gesture feel awaits streaming emulator / device check).
- 2026-12-15: Fixed deterministic Main-thread startup crash in `DazzitViewModel` where `init` launched `receiverServer.snapshot.collect` via `Dispatchers.Main.immediate` before `receiverServer` (declared below `init`) had initialized its `Lazy` delegate; moved receiver properties above `init`, guarded `UsbProbe` for null `UsbManager`, and wrapped `splashScreen`/`configureUsbLaunch` platform calls safely. Replaced adaptive foreground/background layers (`ic_dazzit_foreground`, `ic_launcher_background`, `ic_launcher_foreground`) and all five `mipmap-{mdpi..xxxhdpi}` `ic_launcher.png`/`ic_launcher_round.png` densities with the user-provided launcher icon (`dazzitViewModelInitializesOnMainThreadSafely`, `mainActivityLaunchesAndComposesWithoutCrash`, full test suite, and `compile_applet` verified; streaming emulator / physical device cold-start check pending).
- 2026-12-15: Post-review hardening fixes across BPA1 receiver, DSP/USB output, tag writer, peer telemetry, and InnerTube auth: added per-connection TCP control workers with 5s handshake timeout + serialized session takeover (`Bpa1ReceiverServer`), fixed USB AOA `0x5042`/`"BPA1"` framing collision + pre-`Hello` gating + `disconnectPeer()` AOA teardown, synced full GEQ+Tone DSP chain on USB Exclusive toggles (`DazzitViewModel.setTierBUsbExclusiveEnabled`), dropped USB/Tier-A direct path & fell back cleanly on mid-stream USB write failures + added `ENCODING_PCM_FLOAT` output handling in `PcmReceiverOutput`, rewrote `AudioTagWriter.writeEmbeddedAttributes` to stream-patch FLAC/MP3/WAV into temp files with ID3v2.4 DLI/UTF-8 normalization and FLAC `SYNCEDLYRICS` deduplication, marked `peer:` streams accurately in `AudioAnalysisEngine` & `XmbAudioPipelineTelemetry`, forwarded `InnerTubeSession` through `SongCache`/`Tube.resolveStream`, surfaced `MusicLogin` session-only fallback notice when secure storage is unavailable, switched `MetadataAndArtResolver.sha256Hex` to SHA-256, removed duplicate battery polling in `BatteryIndicatorHelper`, and replaced deprecated `Locale("", "")` (`compile_applet` and `./gradlew :app:testDebugUnitTest` passed cleanly).
- 2026-12-15: Implemented **P5 — Streaming receiver** end to end: Rust `stream/bpa1.rs` + `Bpa1StreamSession` UniFFI boundary (`api.rs` + `DazzitCoreFallback.kt`), Kotlin `Bpa1Protocol`/`Bpa1ReceiverServer` (dual TCP control+audio sockets, pairing token auth, `_dazzit-bpa1._tcp.` mDNS advertisement, USB AOA `ParcelFileDescriptor` reader, `BufferReport` backpressure), `PcmReceiverOutput` (Tier B `UsbDirectPcmSink`, Tier A API 34+, Tier C fallback reporting `TrackSource.PeerStream` + `OutputFacts` to `fidelity.rs`), mutual exclusion with local playback in `DazzitViewModel`, and `StreamReceiverScreen` (`StreamReceiverRoute` from Settings). Verified via `Bpa1ReceiverTests`, `./gradlew :app:testDebugUnitTest`, and `compile_applet`; Rust CI (`cargo test`/`clippy`/UniFFI codegen) and live hardware peer-to-DAC testing remain pending.
- 2026-12-15: Batched all remaining unverified hardware, live YouTube/Opus, DoP, and visual UI checks into the final **P8** verification gate per user request, unlocking **P5 — Streaming receiver** as the active phase in `BRIEF.md` and `STATUS.md`.
- 2026-12-15: Synchronized `LaunchWave` (`evaluateSplashWavePulse` + loading hold loop) with `XmbPspGoWallpaper` wave acceleration/deceleration and replaced blank solid start window with `@drawable/ic_splash_quest_mark` + cross-fade exit; locked right-edge `VerticalAzRail` (`'A'..'Z'` English priority, trailing non-English fallback to last visible letter, scrub settle guard); fixed `Wall3DLibraryStage` tile tap targeting/velocity cancellation; kept `StitchPrimaryNavBar` collapsed left button bound to `previousNavTab`; eliminated opaque/low-res miniplayer-to-player artwork flash; enforced `off` defaults on PEQ/GEQ/Tone/`autoSwitchEqByDevice`/`DeviceEqBinding`; and slowed `BookSpreadLibraryStage` page turns (`~1.5–1.7s` glide, 18 strips, mid-turn hand-dragged paper bow & tilt) (`./gradlew :app:testDebugUnitTest` and `compile_applet` passed; visual motion/touch feel awaits streaming emulator / device check).
- 2026-12-15: Implemented looping Quest loading indicator (`QuestLoadingIndicator` + `evaluateQuestLogoLoopMotion`) matching `app_logo_quest_animation_cbdfd354.html` as the sole app-wide loading icon (replacing all `CircularProgressIndicator` and indeterminate loading bars across `Streaming`, `LyricsComponents`, `LibraryScreen`, and `DiagnosticsToolsSheets`), and wired `MusicHomeFeedState.youtubeSettled` into `home_mode_dropdown_trigger` so the Home mode switch displays the animated Quest icon until the YouTube feed finishes loading (`compile_applet` and `./gradlew :app:testDebugUnitTest` passed; live visual timing awaits streaming emulator / device check).
- 2026-12-15: Replaced placeholder splash emblem in `LaunchWave` with native Compose Canvas rendering & keyframe animation matching `app_logo_quest_play_once_3c1681f6.html` (`evaluateQuestLogoMotion` + `QuestSplashLogo`), verified by `splashQuestLogoKeyframesMatchHtmlAnimation`, `./gradlew :app:testDebugUnitTest`, and `compile_applet` (visual timing awaits streaming emulator / device check).
- 2026-12-15: Unified all Library UIs & drilldown onto a single bottom alphabet scrollbar (`HorizontalAzRail` with `sampleAlphabetLetters` + continuous drag scrubbing + live thumb tracking) while removing non-alphabet vertical edge scrollbars; upgraded global `top_notification_pill` to match `"Update Pill Preview"` styling/animation and removed all remaining `android.widget.Toast` calls (`ProbeScreen`, `VerificationCockpitCard`); fixed YouTube Music WebView sign-in blank wave issue by deduplicating async `evaluateJavascript` extraction + guarding `InnerTubeLoginRoute` `popBackStack`; moved `"Liked"` from Home bottom dock into `LibraryCategory` between `"Saved"` and `"Folders"` merging local + YouTube liked tracks (`compile_applet`, `:app:compileDebugKotlin`, and `:app:testDebugUnitTest` passed).
- 2026-12-15: Fixed post-merge Kotlin & test build errors across `LyricsRomanizer`, `LibraryBookView`, `StitchChrome`, `XmbAudioPipeline`, `NowPlayingComponents`, `SettingsRepository`, `DazzitViewModel`, `SettingsScreen`, `MainActivity`, and `DazzitCoreTests`; restored/wired online metadata & cover auto-enrichment (non-destructive), `LyricsSaveDestination` (`SEPARATE_LRC` / `EMBEDDED_TAG`), `PickVisualMedia` cover picker, and Diagnostics conflict/duplicate/batch-enrich sheets (`compile_applet` and `./gradlew :app:testDebugUnitTest` passed).
- 2026-12-15: Implemented 12-item UI & audio diagnostics pass: shortened-from-left Library/Settings miniplayer with independent floating pill & shadow bar shrink, artwork-tap opens player, relocated Lyrics view action dock, song/line-level CJK disambiguation in `LyricsRomanizer`, 7-item player swipe dock (`Stream Info` w/ FLAC/DSD genuineness + mastering analysis, `Pipeline` w/ 1–10 fidelity grade), live Settings search across all categories, Android 13+ `BatteryManager` + sticky receiver battery bar tiers, synchronous drag & continuous `iceGlideKeyframes` for Cover Flow / Card Deck / Door Flip, deliberate paperlike Book Spread turns, clean Cluster orbs (`132dp` default) + unified pinch-zoom, and non-shifting Horizontal-default 3D Wall with invisible-hand tile pickup & synced left info panel.
- 2026-12-15: Completed multi-feature audit and fixes: resolved `RecommendationEngine` (`SmartSessionMemory`) and `CassetteNowPlayingScreen` (`abs`) build errors, promoted YouTube Rewind to page 1 (moving `"Dazz wazz it!"` to page 2) when available, removed tap-to-open from the collapsed morphed miniplayer while keeping its battery progress strip unobscured above the nav edge, and wired live `SongCache` updates into `Saved` tab refreshes.
- 2026-12-15: AI Studio import migration verified: restored `LibraryTrack` fields (`albumArtist`, `addedAtMs`, `cueStartMs`, `cueEndMs`), added `DazzitViewModel.setHomeFeedMode`, wired `HomeScreen` `homeFeedMode`, imported `AlbumGrouping` in `StitchChrome`, completed `PlayerUiStyle` branches in `MainActivity`, and added `RecommendationEngine` + InnerTube home shelf/rewind fetchers (`compile_applet` and `./gradlew :app:testDebugUnitTest` passed).
- 2026-12-15: OneUI Home & Settings half-screen layouts, full-bleed edge-to-edge player + swiping dock `Pipeline` modal (`XmbAudioPipelineSheet`), EQ return-to-player back navigation, Metrolist/InnerTune cookie-based InnerTube auth (`InnerTubeAuthInterceptor` + `EncryptedInnerTubeSessionStore`), and P8 app update pill hook landed and passed unit tests.
- 2026-12-15: Bench targets updated with verified High-rate PCM, FLAC Bit-Perfect, UAC2 Hardware Volume, and Native DSD64 on Lenovo TB321FU + EPZ TP65; Opus/OAuth/Saved/endurance remain pending.
- 2026-12-15: UX overhaul landed: Apple HIG damped springs (`0.3s/0.85`, `0.5s/0.88`), shared-element Miniplayer->NowPlaying morph, `XmbAudioPipelineRibbon`, `PHYSICAL_BOOK` Book Spread Library UI, wrapped infinite `LibraryWrapScrollbar`, parallelized `LibraryScanner` + bounded `EmbeddedArtCache.prewarm`, offline `LyricsRomanizer`, Default 10-Band GEQ with PEQ mutual exclusion, collapsible `SettingsSubmenuGroupCard`, and OneUI bottom-right Library dock.
- 2026-12-15: Direct USB PCM at 44.1 kHz / 16-bit confirmed clean on the TP65.
- 2026-12: Fidelity authority reconciled: Kotlin asks Rust (`RustFidelityBridge`); Kotlin fallback never claims Bit-Perfect.

- 2026-12-21: Completed requested UI/audio overhaul:
  - Rebuilt both `XmbSilkWaveBackdrop` and `XmbPspGoWallpaper` from scratch using pure single-frequency `XmbRibbonMath` (4 overlapping twisting satin ribbons, shared `k = 0.0022`, `+0.3 rad` layer phase steps, `0.06..0.14` fill alpha, specular edges, additive `BlendMode.Screen`, `#04153b`→`#0a2e73` radial default backdrop, 32 drifting `1–2 px` motes; removed multi-harmonic `sampleXmbRibbonY` and duplicate foreground wave overlay on `XmbNowPlayingScreen`).
  - Wired Smart Sync lyrics alignment (`SmartLyricSyncCatalog.alignLinesToTimestamps`) into `DazzitViewModel` and added drag-yield + idle/seek auto-scroll resume in `CanvasLyricsStage`, plus responsive `BoxWithConstraints`/`fontScale` scaling on `BottomLyricsCaptionStrip` and `AppleMusicNowPlayingScreen`'s mini-lyrics pill.
  - Hardened `SpotifyClient.resolveInWebViewLoginUrl` + `SpotifyLoginScreen` WebView popup/redirect interception so `spotify://`, `intent://`, and OAuth popups remain inside the embedded WebView.
  - Removed black backdrop scrims and bottom edge fades across `XmbNowPlayingScreen`, `CoverFlowNowPlayingScreen`, `AppleMusicNowPlayingScreen`, `AmbientMeshBackdrop`, and `VinylNowPlayingScreen`.
  - Fixed `PortableWalkmanCassetteDeck` seek snap-back with a `pendingSeekFrac` latch across tap, drag, and hold-seek.
  - Synthesized 6 clean-room mechanical Open Reel WAVs (`sfx_reel_{mount,thread,engage,spinup,stop,rewind}.wav`) and enforced chronological `mount -> thread -> engage -> spinup -> play` gating in `OpenReelDeckStage` + `CassetteNowPlayingScreen`.
  - Enlarged landscape player visual stages (`AnalogPlayerChrome`, `XmbNowPlayingScreen`, `CoverFlowNowPlayingScreen`, `AppleMusicNowPlayingScreen`) without altering bottom player control bars.
  - Updated `VinylEdgeNowPlayingScreen` to use an unclipped full-screen stage spanning 80% height from `y=0` and 80% width, zero bottom gradient, and exact groove-radius + bent-headshell rotation compensation (`computeEdgeTonearmGeometry`, `edgeCanvasRotateDegForTip`).
  - **Verified**: `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`, `:app:assembleDebug`, and `WaveLyricsVinylReelOverhaulTest` passed via Gradle (`BUILD SUCCESSFUL`).
  - **Assumed / Pending**: `cargo`/`rustc` absent in container (no Rust changes made); live streaming emulator visual check, Spotify OAuth web flow, and mechanical WAV ear-tuning await on-device testing.
- 2026-12-21: Fixed `:app:testDebugUnitTest` hang/CI failure in `ExperienceOverhaulTests` (`cdPlayerCdTrayVinylFullDiscAndStudioScreensRenderAndRespondToInteractions` hung inside `allSemanticsNodes` and `settingsScreenRendersAndTogglesLibraryAndPlayerUiSoundControls` took 179s): `XmbSilkWaveBackdrop` ignored `LocalDazzitMotion.current.enabled` and kept scheduling `withFrameNanos` loops while mutating `clockSec` in composition even when animations were disabled. Updated `XmbSilkWaveBackdrop` in `FidelityComponents.kt` to freeze when `perfMode || !motion.enabled` and defer reading `clockSec` into the `Canvas` draw phase.
  - **Verified**: `./gradlew :app:testDebugUnitTest` passed all 38 suites (`278` tests, `0` failures, `0` errors, `0` skipped) in `45s`, and `./gradlew :app:assembleDebug` succeeded.
  - **Assumed / Pending**: `cargo`/`rustc` absent in container (no Rust changes made).

