# Rules for AI coding sessions

## Communication style

- The owner/architect is a prompter and avid tech/audio gearhead hobbyist — **not** a coder or developer. Adjust vocabulary accordingly without talking down to them or over-explaining basics.
- Keep all replies short, plain, and straight to the point. Avoid code jargon and verbose explanations unless strictly necessary or explicitly asked.
- Work silently until the task is finished. Only message mid-task if you hit an urgent blocker or need a decision you cannot reasonably make yourself.
- These rules are also for token efficiency and saving effort: skip narration, progress chatter, and unneeded recap.

## Orchestration & Delegation Rules

Follow [docs/ORCHESTRATION.md](docs/ORCHESTRATION.md) (**Dazz It! — Orchestra System**) as the canonical multi-agent rule set:
- Current 2026-12-29 evidence-based default: **Mode 2 (AGY-led, Neon conductor)** with adaptive routing and the **Mandatory Review Protocol** (follow behavior beyond diff hunks, check runtime/platform compatibility, verify actual behavior, report evidence) defined in `docs/ORCHESTRATION.md`.
- Select Mode 1 (Claude-led) or Mode 2 (AGY-led Neon/Helium) per milestone, resolve the 64-combination availability matrix (including the OpenCode Muse Ember 1.1 Free / DeepSeek V4.1 Flash 1214 Free overlay), and apply the adaptive model, reasoning, and usage policy per task.
- Never silently switch from a free route to a billable endpoint, never spawn unauthorized/redundant agents, and report unavailability clearly before falling back via the availability matrix.
- Follow the project guardrails, usage/progress discipline, and task handoff template in `docs/ORCHESTRATION.md`.

Read `BRIEF.md`, `STATUS.md`, and `docs/ORCHESTRATION.md` first. Then:

1. Work in thin vertical slices. The repo must build and `scripts/check.sh` must pass at every commit.
2. Run the build and tests yourself. Report what you **verified** and what you **assumed**.
3. Do not implement system audio capture, notification listening or capture-mute workarounds.
4. Do not put decoding or output in Kotlin. Kotlin reports facts; Rust decides.
5. Only `rust-core/src/fidelity.rs` may produce `OutputStatus`. Never show "Bit-Perfect" for YouTube Music, mixed, resampled or unverified output.
6. Do not write JNI by hand. Change `api.rs` first, then run `scripts/gen-bindings.sh`.
7. Do not start work from a later milestone than the current one in `docs/ROADMAP.md` unless the owner asks.
8. Do not change the BPA1 header without a version bump and a `BRIEF.md` update.
9. Never commit generated files (`android-shell/app/src/generated`, `jniLibs`, `target`).
10. If unsure about an Android API or crate feature, check current documentation and say so rather than guessing.
11. Clean-room: never decompile, copy or derive code, assets or presets from proprietary apps (USB Audio Player PRO, Poweramp, etc.). Use public specs only.
12. Before finishing, update `STATUS.md`.

## Release Naming Scheme

Use this exact version scheme so GitHub Releases and SemVer always sort newest first:
- **`v<major>.<minor>.<patch>-nightly.<1..9>`** — rapid iterative builds (daily features & fixes). When `<nightly>` hits `.9`, roll `<patch>` up by 1 (e.g., `v1.0.2-nightly.9` → `v1.0.3-nightly.1`). Never use `.10+`.
- **`v<major>.<minor>.<patch>-beta.<1..9>`** — milestone beta builds when the **major** version (`n` in `vn.x.x`) changes (e.g., `v2.0.0-beta.1`).
- **`v<major>.<minor>.<patch>`** — stable release whenever a nightly/beta build is promoted (e.g., `v2.9.8-nightly.1` → `v2.9.8`).
- **APK asset naming:** `DazzIt.-v<version>-armv7-Android8+.apk` and `DazzIt.-v<version>-armv8-Android8+.apk`.
- **In-app updater channel:** Auto-defaults to `NIGHTLY` on nightly builds, `BETA` on beta builds, and `STABLE` otherwise (`GitHubReleaseUpdater.loadChannel`). Always select the highest release using `compareSemver`, never `list.firstOrNull()`.

## Interface copy

Keep labels short. Use familiar icons with accessible names. Explain a complex setting in at most one simple English sentence. Share controls across protocols when the action is the same. For the static website (`website/`), follow [docs/WEB-DESIGN.md](docs/WEB-DESIGN.md).

## Apple Motion & Polish

Translate Apple fluid-interface and HIG principles (`.agents/skills/apple-design/SKILL.md`, `docs/HIG-AUDIT.md`) strictly into **idiomatic Kotlin + Jetpack Compose** using Dazz It!'s existing primitives in `ui/hig/` and `ui/theme/DazzitMotion.kt`. **Never introduce web/CSS code, DOM patterns, or proprietary Apple assets/fonts.**

### 1. Protected Boundaries (Do Not Touch)
- **Audio & fidelity core:** Never modify `rust-core/`, `OutputStatus` fidelity logic (`rust-core/src/fidelity.rs`, `core/`), or audio engines (`hardware/`, `stream/`) for UI polish.
- **Mechanical & gameplay rules:** Never alter Open Reel unmounted swipe-pause rules (`OpenReelNowPlayingScreen.kt`, `CassetteNowPlayingScreen.kt`) or `dazu!` / `dazhu` rhythm engines and visualizers. **Rust-migration exemption:** pure `dazu!` / `dazhu` beatmap, storyboard, and rhythm-timing parsers/math *may* be migrated into `rust-core/` as long as gameplay rules, hit windows, scoring, and visual layouts stay identical.
- **Rust-first portable core:** Keep Kotlin as thin as practical (UI, Compose, widgets, and Android OS APIs only). Audio, DSP, MixxIt!, audio-aware lyrics, analysis, queue, library, metadata, playlists, and protocol/server/network logic belong in `rust-core/` over UniFFI for Android/iOS/desktop portability.
- **Player & Library layouts:** Preserve the visual layouts and tactile decks of all Now Playing UIs (`*NowPlaying*.kt`, `AnalogPlayerChrome.kt`, `NowPlayingComponents.kt`, `PortableWalkmanCassetteView.kt`) and custom Library view renderers (`LibraryArcViews`, `LibrarySpatialViews`, `LibraryWall3DView`, `LibraryCoverFlowView`, `LibraryCardVisuals`, `SpatialCovers`). Refer to `docs/HIG-AUDIT.md` for the full protected file list.

### 2. Compose Physics & Gesture Mapping (Feel Over Redesign)
Enhance tactile responsiveness without replacing Dazz It!'s custom decks or identity:
- **Springs over timers:** Use `spring(dampingRatio, stiffness)` via `higSnappySpring`, `higSmoothSpring`, `higToggleSpring` (`HigMotion.kt`), or `DazzitMotionConfig` (`microSpringSpec`, `smoothSpringSpec`, `higSpringStiffness(responseSeconds, speed)`). Default to critically/tightly damped springs (`dampingRatio` `0.84f–1.0f`); reserve subtle overshoot (`~0.78f–0.82f`) only for momentum-driven flicks, throws, or toggle snaps. Avoid fixed-duration `tween` for gesture-driven motion.
- **Interruptible state (`Animatable` / `AnchoredDraggable`):** Drive draggable sheets, panels, and multi-detent controls with `Animatable` or `AnchoredDraggable` so motion always retargets from the live presentation value with zero jump and never locks out input mid-transition. Decompose 2D motion into independent X and Y `Animatable`s.
- **1:1 tracking & velocity handoff (`pointerInput` + `VelocityTracker`):** Respond on pointer-down (never wait for release), respect the initial grab offset, apply a small hysteresis threshold (`~10.dp`) before committing drag direction, and pass release velocity into `Animatable.animateTo(..., initialVelocity = v)`. Project flick endpoints using exponential decay `current + (v / 1000f) * d / (1f - d)` (`d ≈ 0.998f`) before choosing the nearest snap target.
- **Rubber-band boundaries:** Resist overscroll progressively with `(overshoot * dimension * 0.55f) / (dimension + 0.55f * abs(overshoot))` instead of hard stops.
- **Compositor-friendly transforms (`graphicsLayer`):** Animate `scaleX`/`scaleY`, `translationX`/`translationY`, `alpha`, and trigger-anchored `transformOrigin` inside `Modifier.graphicsLayer` to avoid relayout churn. Use `Modifier.higPressable` (`0.97f`) or `Modifier.applePressScale` for instant press feedback.
- **Spatial consistency & multimodal harmony:** Enter and exit along symmetric paths, anchor menus/popovers to their trigger, and fire visual state changes, `LocalHapticFeedback`, and UI sounds (when enabled) on the same causal frame—sparingly for real commits/snaps.
- **Reduced motion & performance:** Always honor `LocalDazzitMotion` (`!motion.enabled` → `snap()` or short opacity cross-fade, no slides/overshoot) and `LocalDeepPerformanceMode` (drop backdrop blur and continuous motion cleanly).

### 3. De-Androidify App Chrome (Keep Dazz It!'s Dark Audiophile Soul)
Across non-player navigation, settings, sheets, dialogs, menus, switches, and lists, replace rigid Material/Android defaults (stock `Switch`/`RadioButton`, boxy ripples, harsh dividers, default `ModalBottomSheet`/`AlertDialog`, fixed `tween` transitions) with `ui/hig/` primitives:
- **Controls & containers:** Prefer `HigSheet`, `HigPopoverMenu`, `HigSwitch` (tinted with `MaterialTheme.colorScheme.primary`), `HigCheckmark`, `HigButton`, `HigListSection`/`HigListRow`/`HigToggleRow`/`HigNavigationRow`, `HigLargeTitleBar`, and `HigSegmentedControl`.
- **Surfaces, corners & spacing:** Use `ContinuousRoundedShape(HigRadius.*)`, `Modifier.higMaterial(HigMaterial.*, ...)` (Haze frosted blur over `LocalHigHazeState` with translucent fallback, never stacking light translucent layers), 1px adaptive `higHairline()` separators, `HigSpacing` 8dp grid with `44.dp` minimum touch targets, and `HigType` (`InterFontFamily` with size-specific tracking and inverse line-height).
- **Dark audiophile identity:** Keep dark OLED/obsidian grouped surfaces (`rememberHigColors()`), active theme accent colors (`MaterialTheme.colorScheme.primary`), high legibility over translucent chrome, and clean-room fidelity standards intact.
- **All-shell parity (`Daxx` & `Obby`):** Whenever updating app chrome, themes, or shared UI primitives, update **every** `AppUiShell` (both `Daxx` and `Obby` in `ObbyShellChrome.kt` / `StitchChrome.kt`) in the same commit so no shell drifts behind.
