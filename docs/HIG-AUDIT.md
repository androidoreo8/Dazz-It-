# Apple HIG UI Upgrade — Audit & Rollout Plan (Phase 1)

This document defines the strict player/audio boundary, the non-player UI control audit, the centralized Jetpack Compose HIG design layer (`ui/hig/`), and the phased rollout order for Dazz-It-.

> **Platform & Clean-Room Notes**
> - Dazz-It- uses **Jetpack Compose**, not web CSS. Web terms map as follows: `backdrop-filter: blur()` → translucent tinted materials (`HigMaterial`), `border-radius` → `ContinuousRoundedShape`, `cubic-bezier(0.22, 1, 0.36, 1)` → `HigEase` (`AppleEntranceEase`), `scale(0.97)` → GPU-composited `graphicsLayer` scale (`higPressable`).
> - **Font:** Apple's SF Pro font cannot be bundled under Apple's license and clean-room rules. `HigType` uses the already-bundled `InterFontFamily` from `ui/theme/Theme.kt` calibrated to Apple's public Dynamic Type sizes, line heights, and tracking.
> - **Blur:** Jetpack Compose has no built-in backdrop blur without a new dependency (e.g., Haze). No dependencies are added in Phase 1; `HigMaterial` renders translucent tinted surfaces with adaptive hairline borders. True backdrop blur is listed under Open Questions below.
> - **Isolation:** All Phase 1 tokens and primitives live exclusively in `app/src/main/java/app/dazzit/player/ui/hig/`. Existing theme files (`ui/theme/Theme.kt`, `ui/theme/DazzitMotion.kt`) are **only imported from, never modified**, protecting all player UIs.

---

## (a) Protected Player & Audio Files (DO NOT MODIFY)

Identified via SpannerCG queries and package structure. None of these files may be edited during the HIG rollout:

### Now Playing Screens & Player Chrome
- `ui/screens/*NowPlaying*.kt` (`AppleMusicNowPlayingScreen.kt`, `CassetteNowPlayingScreen.kt`, `CdPlayerNowPlayingScreen.kt`, `CdTrayNowPlayingScreen.kt`, `CoverFlowNowPlayingScreen.kt`, `OpenReelNowPlayingScreen.kt`, `VinylEdgeNowPlayingScreen.kt`, `VinylNowPlayingScreen.kt`, `XmbNowPlayingScreen.kt`)
- `ui/screens/AnalogPlayerChrome.kt`
- `ui/screens/NowPlayingComponents.kt`
- `ui/screens/PlayerControlOptions.kt`
- `ui/screens/PlayerUiStudioScreen.kt` (see Open Questions)
- `ui/screens/PlayerStudioAppearanceCards.kt`
- `ui/screens/PortableWalkmanCassetteView.kt`

### Rhythm Visualizers & Timing
- `ui/screens/DazuOsuVisualizerScreen.kt`
- `ui/screens/DazhuGdVisualizerScreen.kt`
- `ui/screens/OsuBeatmapEngine.kt`
- `ui/screens/RhythmGrid.kt`
- `ui/screens/VisualScore.kt`
- `ui/screens/VisualizerTiming.kt`
- `ui/screens/SongVibeEngine.kt`

### Player / Audio UI Components
- `ui/components/LyricsComponents.kt`
- `ui/components/FidelityComponents.kt`
- `ui/components/MorphingPill.kt`
- `ui/components/PaintDropletTransition.kt`
- `ui/components/SpotifyCanvasLayer.kt`
- `ui/components/AudioPipelineVisualizers.kt`
- `ui/components/XmbAudioPipeline.kt`
- `ui/components/AudioCodecBadge.kt`
- `ui/components/AmbientMeshBackdrop.kt`
- `ui/components/CoverFlowCarousel.kt`
- `ui/components/NavMorphTransition.kt`

### Audio Engine, Core, Streaming, Rust & Playback State
- `hardware/` (`LocalAudioEngine`, `PlaybackService`, `PlaybackOwner`, `DirectDsdOutput`, `AudioOutputController`, etc.)
- `core/` (`FidelityEngine`, `RustFidelityBridge`, `SmartAudioEngine`, etc.)
- `stream/`
- `rust-core/`
- `ui/DazzitViewModel.kt`, `ui/PlaybackDsp.kt`, `ui/PlaybackQueue.kt`, `ui/PlaybackCheckpoints.kt`, `ui/PlaybackProgress.kt`, `ui/PlayerPcmFeed.kt`, `ui/DacSession.kt`, `ui/WidditReplica.kt`

---

## (b) Mixed Files (Require Care or Prior Split)

| File | Player-Coupled Part (Protected) | Non-Player Part (Eligible After Split/Scoping) |
|---|---|---|
| `ui/components/StitchChrome.kt` | Miniplayer card, artwork morph bounds (`MiniplayerCardBody`), playback controls | Bottom/navigation bar chrome |
| `MainActivity.kt` | Player sheet host, hardware/transport wiring, `PlaybackOwner` | Top-level non-player navigation scaffold |
| `ui/screens/LibraryScreen.kt` | Active-track play interactions & miniplayer padding | Headers, category tabs, drill-down header |

---

## (c) Non-Player Control Audit

Regex counts across the 48 candidate non-player files:

| File | Switch | Chk/Radio | Menu | Sheet | Dialog | Button | Chip | Nav | LazyCol | tween | PressScale |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| `SettingsScreen.kt` | 2 | 2 | 0 | 0 | 0 | 6 | 0 | 0 | 2 | 0 | 11 |
| `SettingsDialogs.kt` | 0 | 1 | 0 | 6 | 0 | 3 | 0 | 0 | 0 | 0 | 0 |
| `LibrarySettingsComponents.kt` | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 3 |
| `StorageAndSyncSettingsCards.kt` | 2 | 0 | 0 | 0 | 0 | 6 | 2 | 0 | 0 | 0 | 0 |
| `BackupAndUpdaterCards.kt` | 1 | 1 | 0 | 0 | 1 | 7 | 1 | 0 | 0 | 0 | 0 |
| `SmartLyricSyncSettingsCard.kt` | 1 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `SpotlightContextMenu.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `LibraryActionSheets.kt` | 0 | 0 | 0 | 1 | 1 | 2 | 0 | 0 | 0 | 0 | 0 |
| `BatchSelectionComponents.kt` | 0 | 0 | 0 | 0 | 1 | 4 | 0 | 0 | 0 | 0 | 1 |
| `HomeScreen.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `LibraryScreen.kt` | 0 | 0 | 0 | 1 | 3 | 7 | 0 | 0 | 1 | 0 | 8 |
| `ExploreSearchScreen.kt` | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 1 |
| `AlbumDetailScreen.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 3 |
| `ArtistDetailScreen.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 4 |
| `RadioStationScreen.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 1 |
| `DazzWazzItScreen.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `DazzWazzItJournalViews.kt` | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 0 |
| `OutputCastWidditSheet.kt` | 1 | 0 | 0 | 1 | 1 | 12 | 2 | 0 | 0 | 0 | 0 |
| `DacItPanel.kt` | 1 | 0 | 0 | 0 | 0 | 12 | 7 | 0 | 0 | 0 | 0 |
| `StreamReceiverScreen.kt` | 1 | 0 | 0 | 0 | 0 | 10 | 0 | 0 | 1 | 0 | 0 |
| `Streaming.kt` | 16 | 2 | 2 | 0 | 4 | 24 | 2 | 0 | 1 | 0 | 11 |
| `AudiophileNetworkSettingsPanel.kt` | 2 | 0 | 0 | 0 | 0 | 7 | 2 | 0 | 0 | 0 | 0 |
| `LinkSettings.kt` | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 |
| `Bpa1Discovery.kt` | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 |
| `PeqScreen.kt` | 3 | 0 | 0 | 0 | 2 | 12 | 0 | 0 | 1 | 0 | 1 |
| `DspRackComponents.kt` | 7 | 0 | 0 | 0 | 0 | 4 | 0 | 0 | 0 | 0 | 0 |
| `SquigLinkPeqComponents.kt` | 1 | 0 | 0 | 0 | 0 | 9 | 2 | 0 | 0 | 0 | 0 |
| `FullscreenPeqCurveDialog.kt` | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 |
| `ProbeScreen.kt` | 4 | 0 | 0 | 0 | 0 | 6 | 0 | 0 | 1 | 0 | 0 |
| `DiagnosticsToolsSheets.kt` | 1 | 1 | 0 | 4 | 0 | 20 | 0 | 0 | 2 | 0 | 0 |
| `VerificationCockpitCard.kt` | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 |
| `DirectCheck.kt` | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 |
| `FolderFileManager.kt` | 0 | 0 | 0 | 0 | 1 | 6 | 0 | 0 | 1 | 0 | 0 |
| `AudioAnalysisSheet.kt` | 0 | 0 | 0 | 1 | 1 | 2 | 0 | 0 | 0 | 0 | 0 |
| `DixxitMixerSheet.kt` | 0 | 0 | 0 | 1 | 0 | 2 | 5 | 0 | 0 | 0 | 0 |
| `InnerTubeLoginScreen.kt` | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 |
| `SpotifyLoginScreen.kt` | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 |
| `ModuleDetailsScreen.kt` | 1 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 0 |
| `LibraryUiStudioScreen.kt` | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 0 |
| `LibraryArcViews.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 |
| `LibrarySpatialViews.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `LibraryWall3DView.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 |
| `LibraryCoverFlowView.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `LibraryCardVisuals.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `LibraryScrollbar.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `TrackListEnhancements.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 |
| `SpatialCovers.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `StitchChrome.kt` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 8 | 6 |
| **Totals** | **45** | **8** | **3** | **15** | **16** | **176** | **23** | **0** | **17** | **9** | **53** |

---

## (d) Token & Primitive Reference (`app/src/main/java/app/dazzit/player/ui/hig/`)

| File | Primitive / Token | HIG Source Value |
|---|---|---|
| `HigTokens.kt` | `HigSpacing` | 8pt grid (`half=4`, `x1=8`, `x2=16`, `x3=24`, `x4=32`, `x5=40`, `x6=48`, `minTouch=44.dp`) |
| `HigTokens.kt` | `HigRadius` | `control=10.dp`, `group=12.dp`, `menu=14.dp`, `sheet=16.dp` |
| `HigTokens.kt` | `higHairline()` | Physical 1px (`1f / density`) adaptive separator |
| `HigTokens.kt` | `HigColors` / `rememberHigColors()` | iOS light/dark system labels, separators, grouped backgrounds, fill, green, red; accent from `MaterialTheme.colorScheme.primary` |
| `HigTokens.kt` | `HigType` | Dynamic Type scale (`largeTitle` 34/41 through `caption2` 11/13) on bundled `InterFontFamily` |
| `HigTokens.kt` | `HigMaterial` / `Modifier.higMaterial()` | `UltraThin`, `Thin`, `Regular`, `Thick` translucent tint + hairline adaptive border |
| `HigShape.kt` | `ContinuousRoundedShape` | Single-cubic continuous corner (`p = 1.28r`, `c = 0.354r`), clamped to `min(w, h) / 2`, optional `topOnly` |
| `HigMotion.kt` | `HigEase`, `higSnappySpring`, `higSmoothSpring`, `higToggleSpring`, `Modifier.higPressable` | `AppleEntranceEase` (`0.22, 1, 0.36, 1`), damped springs honoring `LocalDazzitMotion`, press `scale(0.97f)` |
| `HigSwitch.kt` | `HigSwitch`, `HigSwitchMetrics` | 51×31dp capsule, 27dp thumb (stretches to 33dp on press), 1.5dp shadow, `systemGreen` on-tint, spring slide |
| `HigCheckmark.kt` | `HigCheckmark` | Normalized SF-style checkmark stroke with `PathMeasure` draw-in animation |
| `HigMenu.kt` | `HigPopoverMenu`, `HigMenuItem`, `HigMenuSectionDivider`, `HigMenuPositionProvider` | 250dp `Thick` popover, continuous 14dp radius, spring scale/alpha enter & exit, auto-flip above anchor, trailing icons |
| `HigSheet.kt` | `HigSheet`, `HigGrabber` | `ModalBottomSheet` wrapper, `topOnly` 16dp continuous corners, `Regular` material, 36×5dp capsule grabber |
| `HigButton.kt` | `HigButton`, `HigButtonStyle`, `HigButtonSize` | `Filled` / `Tinted` / `Gray` / `Plain`, `Small` (28dp) / `Medium` (34dp) / `Large` (50dp), destructive option, `higPressable` |
| `HigList.kt` | `HigListSection`, `HigListRow`, `HigToggleRow`, `HigSelectRow`, `HigNavigationRow` | Inset grouped sections, 44dp min rows, 29dp rounded icon tiles, inset hairlines, disclosure chevrons |
| `HigNavigation.kt` | `HigLargeTitleBar`, `HigSegmentedControl` | Collapsing large-to-inline title bar with hairline divider & `Thin` material; 32dp sliding-thumb segmented control |

---

## (e) Rollout Order

1. **Settings cluster:** `SettingsScreen`, `SettingsDialogs`, `LibrarySettingsComponents`, `StorageAndSyncSettingsCards`, `BackupAndUpdaterCards`, `SmartLyricSyncSettingsCard`
2. **Menus and sheets:** `SpotlightContextMenu`, `LibraryActionSheets`, `BatchSelectionComponents`
3. **Home:** `HomeScreen`
4. **Library chrome only:** `LibraryScreen` (headers, tabs, drill-down header; not the library view renderers)
5. **Discovery & detail pages:** `ExploreSearchScreen`, `AlbumDetailScreen`, `ArtistDetailScreen`, `RadioStationScreen`
6. **Dazz Wazz It:** `DazzWazzItScreen`, `DazzWazzItJournalViews`
7. **Output and streaming:** `OutputCastWidditSheet`, `DacItPanel`, `StreamReceiverScreen`, `Streaming.kt`, `AudiophileNetworkSettingsPanel`, `LinkSettings`, `Bpa1Discovery`
8. **EQ and DSP settings UI:** `PeqScreen`, `DspRackComponents`, `SquigLinkPeqComponents`, `FullscreenPeqCurveDialog`
9. **Tools:** `ProbeScreen`, `DiagnosticsToolsSheets`, `VerificationCockpitCard`, `DirectCheck`, `FolderFileManager`, `AudioAnalysisSheet`, `DixxitMixerSheet`
10. **Sign-in and modules:** `InnerTubeLoginScreen`, `SpotifyLoginScreen`, `ModuleDetailsScreen`
11. **Library UI Studio:** `LibraryUiStudioScreen`
12. **Library view renderers:** `LibraryArcViews`, `LibrarySpatialViews`, `LibraryWall3DView`, `LibraryCoverFlowView`, `LibraryCardVisuals`, `LibraryScrollbar`, `TrackListEnhancements`, `SpatialCovers`
13. **Navigation bar:** `StitchChrome` nav bar (**requires splitting the nav bar out from the miniplayer first**)

---

## (f) Open Questions (Pause for Review)

1. ~~**True backdrop blur:**~~ **Resolved (Yes):** Added `dev.chrisbanes.haze:haze:1.6.10` and wired `LocalHigHazeState` / `Modifier.higBlurSource()` into `HigTokens.kt` (`Modifier.higMaterial`) and `HigNavigation.kt` (`HigLargeTitleBar`), with automatic fallback to translucent tint + hairline when no `HazeState` is active or `LocalDeepPerformanceMode` is enabled.
2. ~~**Visual review gallery:**~~ **Resolved (Yes):** Added debug-only `HigGalleryScreen` in `ui/hig/HigGalleryScreen.kt`, reachable via **Settings → Advanced → Diagnostics → Apple HIG Gallery (Debug)** (`BuildConfig.DEBUG`).
3. **`PlayerUiStudioScreen` boundary (Still open):** It is currently treated as protected because it embeds live previews and configuration controls for all 9 Now Playing decks. Confirm whether it should stay excluded or have only its outer settings controls migrated alongside `LibraryUiStudioScreen`.
