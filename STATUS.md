# Status

*Last reviewed: 2026-12-15. One page. Update the table and the "Next steps" list whenever something is verified; move old detail into the decisions log, not into new sections.*

**Current phase:** P3 / P3.5 / P4.1 device verification + UX overhaul complete in code. Core USB PCM, high-rate PCM/FLAC Bit-Perfect, UAC2 hardware volume, and native DSD64 paths are verified on the Deveci Bench target; remaining unverified checks are listed below before P5 (player-to-player streaming).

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
| YouTube Music, Opus, OAuth, offline Saved cache | Not yet verified | Requires live provider session, Google OAuth verification, and on-device check |
| Rate change renegotiation & 10-min drift endurance | Not yet verified | Needs multi-track rate switch + long pause/resume hardware run |
| UX overhaul (Book Spread UI, HIG springs, infinite scrollbar, fast scanner, offline Romanization, 10-Band GEQ / OneUI Home & Settings half-screen, full-bleed player + pipeline sheet, EQ back-to-player) | **Verified by unit tests & build** | Verified via JVM + Robolectric unit tests (`./gradlew :app:testDebugUnitTest`) and `compile_applet`; visual 120/185fps feel awaits streaming emulator / hardware check |
| Cookie-based InnerTube auth (`InnerTubeLoginScreen`, `EncryptedInnerTubeSessionStore`, `SAPISIDHASH` + `X-Goog-PageId` interceptor, `hl`/`gl` context) | **Verified by unit tests; live auth pending** | Cookie parser, Brand Account `pageId`, SHA-1 `SAPISIDHASH`, locale fallback, and session reset verified in unit tests; live WebView Google login & feeds await device check |
| 12-item UI/Audio Analysis/Spatial Polish + Diagnostics metadata/duplicate/batch tag tools (`MetadataConflictsSheet`, `PotentialDuplicatesSheet`, `BatchEnrichSheet`, `CoverAndMetadataRepairSheet`) | **Verified by unit tests & build** | `compile_applet`, `./gradlew :app:compileDebugKotlin`, and `./gradlew :app:testDebugUnitTest` (incl. `MetadataAndTagToolsTest` & `DazzitCoreTests`) pass; runtime/UI/device & Rust checks await streaming emulator / hardware + host toolchain |
| Unified bottom alphabet scrollbar, Update-Pill notification banner (zero `Toast`s), InnerTube sign-in backstack fix, and Library `Liked` tab migration | **Verified by unit tests & build** | Verified via `compile_applet`, `./gradlew :app:compileDebugKotlin`, and `./gradlew :app:testDebugUnitTest` (incl. `likedTabSitsBetweenSavedAndFoldersAndBuildsFilteredItems` & `bottomAlphabetScrollbarSamplingAndScrubbingCoverFullSpan`); WebView login & live UI scrubbing await streaming emulator / device check |

## What exists today
- **Rust core (`rust-core/`)**: fidelity authority, UAC2 descriptor/control parsing, direct USB (`usbfs`) isochronous streaming with feedback pacing, PCM packing, FLAC/WAV/ALAC decoding, DSD (DoP, native, PCM decimation), library scanning, DSP (parametric EQ with AutoEq/APO import, 10-band graphic EQ, tone shelves, dither), BYOS support code.
- **Android app (`app/`, Kotlin + Jetpack Compose)**: 7 Library UIs (Arcs, Card Deck, Cluster, Door Flip, 3D Wall, Cover Flow, Book Spread with page-turn camera pan/zoom), OneUI ~50% Home showcase (App logo top-left, Sign-In/Avatar/Update Pill top-right, bottom thumb Search + filters above Miniplayer/Nav), OneUI ~50% Settings category lists, full-bleed gradient XMB player with 5-slot swiping dock (`Pipeline` modal sheet + Auris-style telemetry), EQ return-to-player back stack, Metrolist/InnerTune cookie WebView login (`EncryptedSharedPreferences` + `SAPISIDHASH` interceptor), offline multi-script Lyrics Romanizer, Probe P4.1 readiness strip + multi-rate test tones, Muzo Connect PKCE integration.
- **Repo housekeeping**: Root `.gitignore` added; committed `.gradle/` build cache and stray `.github/workflows/.gitignore` removed.

## Known issues and housekeeping
- `DazzitViewModel.kt` and `SettingsScreen.kt` remain large and can be split further over time.
- YouTube streaming depends on external extractors and live Google cookie login; offline Saved caching must remain strictly opt-in.
- App update pill UI hook (`AppUpdateState` + Advanced preview toggle) is wired; remote release-check backend is scheduled for **P8 (Polish & Release)**.
- The app ID (`com.aistudio.dazzit.kxmpzq`) and placeholder MIT license are flagged for public release replacement (BRIEF section 12).

## Next steps
1. Run remaining unverified hardware checks in ProbeScreen: Opus/YouTube cookie sign-in/Saved cache, rate-change renegotiation (44.1 -> 96 kHz), and 10-minute drift endurance.
2. Visually inspect the OneUI half-screen Home/Settings, full-bleed player + Pipeline dock sheet, and cookie WebView sign-in on the streaming emulator / TB321FU at 120+ Hz.
3. Begin P5 (player-to-player BPA1 streaming).

## Expected labels right now
Android `AudioTrack` playback and builds without the Rust library show **Processing**. YouTube Music shows **Lossy**. Only paths verified by `rust-core/src/fidelity.rs` show **Bit-Perfect**.

## Decisions log (newest first)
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
