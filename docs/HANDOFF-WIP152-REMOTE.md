# Remote Bandage Handoff — `wip/152`

Written while the owner's desktop tunnel was offline so returning agents can see exactly what changed after the last desktop CI push (`7b03aa7`).

## Baseline
- **Last desktop push on `wip/152`:** `7b03aa7` ("Merge widget polish into build 152")
- **Failed CI run on `7b03aa7`:** `52446524371` (failed compiling `WidgetRenderer.kt:204`)

## Changes made in this remote session
1. **`1ab9ac0` — `app/src/main/java/app/dazzit/player/widget/WidgetRenderer.kt:204`**
   - Changed `widgetShape(size.width, size.height)` → `widgetShape(wide.toInt(), high.toInt())`
   - Reason: `widgetShape(widthDp: Int, heightDp: Int)` expects dp `Int`s, not pixel `Float`s.
   - CI run `52450776648` then passed Rust checks and compiled both APKs, failing only 1/845 unit tests (`WidgetLayoutRulesTest.ellipsizeTextAlwaysFitsMeasuredWidth`).
2. **`f7d10e4` — `app/src/test/java/app/dazzit/player/widget/WidgetLayoutRulesTest.kt:132`**
   - Changed `val emoji = "\uD83C\uDFB5\uD83C\uDFB5\uD83C\uDFB5"` (3 emoji, width `30f`) → 4 emoji (width `40f`)
   - Reason: width `30f` already fit in `maxWidth = 30f`, so `ellipsizeText` correctly returned all 3 emoji without truncating. With 4 emoji, it truncates to 2 emoji + `…` (`30f`), matching the assertion on line 134.
   - Triggered CI run `52454696227` on `f7d10e4` — **passed** (Rust checks, ARMv7 & ARMv8 APKs, native lib check, R8 playback method check, all 845 Kotlin unit tests).
3. **Polish slice (this commit on `wip/152`)**
   - `app/src/main/java/app/dazzit/player/hardware/StreamDownloadManager.kt`: added `coverCacheBytes`, `onlineCoverCacheBytes`, `lyricsCacheBytes`, `artworkVideoCacheBytes` (default `0L`) to `StorageLocationsSummary`, populated them in `inspectStorageLocations`, and guarded `dirSize` for missing dirs.
   - `app/src/main/java/app/dazzit/player/ui/screens/StorageAndSyncSettingsCards.kt`: displayed Cover Cache, Online Covers, Lyrics Cache, and (when > 0 B) Moving Artwork rows in `StorageAndDownloadsSettingsCard`.
   - `app/src/test/java/app/dazzit/player/StorageCleanupTest.kt`: added `inspectStorageLocationsCountsExtraCaches`.
   - `app/src/main/java/app/dazzit/player/ui/components/NavSelection.kt` & `ObbyShellChrome.kt`: added `mapNavPillSlot` and optional `slotMap` parameter on `Modifier.navPill` so `ObbyFloatingIconNavBar` aligns `LocalNavPill` across an inserted Search button (while leaving standalone fallback unchanged).
   - `app/src/test/java/app/dazzit/player/NavSelectionTest.kt`: added `navPillSlotMappingHandlesInsertedSearchButton`.
   - `app/src/main/java/app/dazzit/player/ui/components/lyrics/{CinemaFocusLyricsView,DefaultAppleLyricsView,KaraokeStageLyricsView,MiniLyricsRenderer,YoutubeCleanLyricsView}.kt`: honored `LocalDazzitMotion.current` and `LocalDeepPerformanceMode.current` (`snap()` / `scrollToItem` when disabled, skipping blur in Deep Performance Mode).
   - `STATUS.md`: updated build 152 CI pass and polish status.
4. **Motion pass 2 (after `v1.0.17-nightly.2` tag, on `wip/152`)**
   - `app/src/main/java/app/dazzit/player/ui/hig/HigArmAndConfirmButton.kt`: honored `LocalDeepPerformanceMode.current` on color transitions, infinite shake animation, and press bounce (`snap()` when disabled).
   - `app/src/main/java/app/dazzit/player/ui/components/LaunchWave.kt`: honored `LocalDeepPerformanceMode.current` in `LaunchWave` splash overlay (matching `QuestLoadingIndicator`).
   - `app/src/main/java/app/dazzit/player/ui/components/ObbyShellChrome.kt`: converted miniplayer drag thresholds from raw px to `dp.toPx()` and added `slopPx` hysteresis on the vertical dismiss check.
   - `app/src/main/java/app/dazzit/player/ui/screens/PlayerTransportBar.kt`: honored `LocalDeepPerformanceMode.current` on Mode button offset springs and added `VelocityTracker` plus dp-scaled thresholds and `10.dp` hysteresis to Mode and Play flick buttons.
   - Verified `BigWordsStage.kt`, `SpotlightStage.kt`, `DazzWazzItScreen.kt`, `LyricLanguages.kt`, `AbCompareResultsCard.kt`, and `HigNavigation.kt` already honor reduced motion / physics. Left `QueueFlickButton` and all protected deck/audio files untouched.

## Release note
- **`v1.0.17-nightly.2 Alpha`** (from `c943eb9`, CI run `52457362389`) is published as a pre-release with both verified APKs attached by CI.
- **`v1.0.17-nightly.3 Alpha`** (build `153`, includes motion pass 2 from `3c5cb29`) is tagged to attach both verified APKs via CI.
- Direct uploads to `uploads.github.com` from this remote VM returned HTTP 401 (`api.github.com` and `git push` work normally). The earlier 151 APKs were removed from `v1.0.17-nightly.1` before the upload failed; `v1.0.17-nightly.1` was reverted to draft.

## When desktop agents return
- Compare your latest local `wip/152` against `wip/152` HEAD / tag `v1.0.17-nightly.3` (build `153`).
- Hardware checks remain open (Surfans F20 Pro+ wheel focus, widgets on launcher, audio transitions, battery, frame rates, ONNX startup).
- **Note:** This session did not have DeepSeek Free Max or a separate Gemini Helium subagent selector, so changes were made directly on High reasoning without spawning `inherit` subagents.
