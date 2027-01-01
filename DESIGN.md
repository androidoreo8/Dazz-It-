# Dazz It! — Unified Design System (`DESIGN.md`)

> Single source of truth for all Jetpack Compose UI work in Dazz It!. Read this file **before** creating or modifying any screen, sheet, dialog, tab, or component.

For credit and provenance of product and design references, see [Inspirations](docs/INSPIRATIONS.md).

## Review checklist for both shells

Adapted from the supplied *UI Craft* and *Living Page Kit* references.

- Start with the listener’s task. Group the most used controls near the result they change. Keep advanced options one step away and show the current choice when collapsed.
- Keep the point of interaction stable. Open menus from their trigger, move the selected segment between labels, and keep loading artwork the same size as the final cover. Let a second touch interrupt motion.
- For a long action such as saving album tags, show progress where the action began. On completion, say how many files changed and which need attention. Offer accessible confirmation for destructive actions.
- Check busy artwork, long titles, large text, offline and empty states on a small player. Remove decorative badges, repeated headings and nested cards that compete with the track or controls. Verify that feedback remains clear with motion and blur off.
- For a walkthrough or release page, give each section one job. Show a real action and its result with a verified example. Label hardware requirements and limitations beside the claim. Keep the kit’s web engine, example assets and scroll effects outside the Android app.

## 1. Chosen Design Systems (and Why)

| System | Role in Dazz It! | What We Extract |
| :--- | :--- | :--- |
| **Apple HIG** (Primary) | Chrome, tactile controls, motion, hierarchy, dark OLED surfaces | 8 dp spacing grid (4 dp half-step), `44–48 dp` min touch targets, concentric squircle radii, optical tracking, `1px` hairlines, translucent materials, spring physics. |
| **Material Design 3** (Adaptive Layout) | Multi-device responsive layout from tiny DAPs to tablets | Window size classes, canonical list/detail/feed panes, bottom nav bar vs. navigation rail, adaptive max content width. |
| **Fluent 2 / Carbon / Atlassian** (Reference Only) | Dense audiophile telemetry & DSP panels | Strict `4 dp` micro-spacing discipline for `PEQ`, `Speaker EQ`, `Probe`, `Audio Pipeline`, and `Leaderboard` tables — **never** mixing competing color/radius systems. |
| [Open UI](https://github.com/21ar/open-ui) (Interaction reference) | Gestures, menus, player transitions and feedback | Study how input starts, what stays anchored, and how motion settles or reverses. |

For new interactions, use the [Open UI guide](https://github.com/21ar/open-ui/blob/main/AI.md) and [index](https://github.com/21ar/open-ui/blob/main/guides/index.json) to compare two relevant recordings and their design notes. Pick one close match and one that tests a constraint such as a small screen or interrupted drag. Link the examples in the review. Adapt the behavior with existing Compose primitives and Dazz It! tokens. Keep assets original and preserve protected player layouts. Check touch, wheel and keyboard focus, reduced motion and performance mode in both shells.


**Hard constraints (`AGENTS.md`):** Pure **Kotlin + Jetpack Compose** only. Never introduce web/CSS code, DOM patterns, or proprietary Apple fonts/assets (`InterFontFamily` is our clean-room stand-in). Keep **both** `AppUiShell` variants (`Daxx` & `Obby`) in parity.

---

## 2. Design Tokens (Source of Truth — No Arbitrary Magic Numbers)

### Spacing Grid — `HigSpacing` ([HigTokens.kt](app/src/main/java/app/dazzit/player/ui/hig/HigTokens.kt))
| Token | Value | Typical Use |
| :--- | :--- | :--- |
| `HigSpacing.half` | `4.dp` | Tight icon-to-label gap, micro-badge inset |
| `HigSpacing.x1` | `8.dp` | Intra-group gap, pill spacing, compact vertical rhythm |
| `HigSpacing.x2` | `16.dp` | Standard inner card padding, list row horizontal padding |
| `HigSpacing.x3` | `24.dp` | Section breathing room |
| `HigSpacing.x4` | `32.dp` | Major vertical separation |
| `HigSpacing.x5` | `40.dp` | Compact icon button containers |
| `HigSpacing.x6` | `48.dp` | Standard touch-target height / header buttons |
| `HigSpacing.minTouch` | `44.dp` | Absolute minimum interactive tap target (prefer `48.dp` on phones/tablets) |

### Corner Radii — `HigRadius` ([HigTokens.kt](app/src/main/java/app/dazzit/player/ui/hig/HigTokens.kt))
Always use `ContinuousRoundedShape(HigRadius.*)` or `CircleShape` for pills/icon circles:
| Token | Value | Typical Use |
| :--- | :--- | :--- |
| `HigRadius.control` | `10.dp` | Inline buttons, inputs, compact chips |
| `HigRadius.group` | `12.dp` | Grouped cards, `HigListSection` containers |
| `HigRadius.menu` | `14.dp` | Popover menus, floating cards |
| `HigRadius.sheet` | `16.dp` | Bottom sheets, dialogs, hero overlays |

### Adaptive Breakpoints — `DazzitAdaptiveMetrics` ([DazzitAdaptive.kt](app/src/main/java/app/dazzit/player/ui/theme/DazzitAdaptive.kt))
| `DazzitScreenClass` | Example Device | `horizontalPadding` | `contentMaxWidth` | Nav Pattern |
| :--- | :--- | :--- | :--- | :--- |
| `MICRO_COMPACT` | Surfans F20 Pro+ (`480×640`) | `10.dp` | `600.dp` | Compact bottom bar |
| `COMPACT_PORTRAIT` | Phones (`360–412 dp`) | `20.dp` | `600.dp` | Bottom bar |
| `COMPACT_LANDSCAPE` | Landscape handhelds | `16.dp` | `900.dp` | Rail if `width ≥ 700.dp` |
| `MEDIUM` | Foldables / small tablets | `24.dp` | `840.dp` | Split / adaptive |
| `EXPANDED_TABLET` | Legion Y700 (`1600×2560`) | `28.dp` | `1240.dp` | Navigation rail |

Key adaptive rules:
- Use `LocalDazzitAdaptive.current` (`horizontalPadding`, `footerSpacing`, `footerBottomPadding`, `miniplayerMinHeight`, `transportButtonSize`, `playButtonSize`, `isTinyScreen`).
- Never hardcode fixed heights on headers or lists that can clip on `480×640` DAPs — use `heightIn(min = ...)`.
- Scrollable horizontal pill rows (`horizontalScroll`) whenever a tab bar has ≥4 pills.
- Check button-group collision math dynamically for both `anchor == 0/1/2` (no hardcoded `316.dp` thresholds).

### Typography — `HigType` ([HigTokens.kt](app/src/main/java/app/dazzit/player/ui/hig/HigTokens.kt))
All styles use `InterFontFamily` with size-specific tracking and line height:
- `largeTitle` (`34/41 sp`, Bold, `+0.37`) · `title1` (`28/34 sp`, Bold) · `title2` (`22/28 sp`, Bold) · `title3` (`20/25 sp`, SemiBold)
- `headline` (`17/22 sp`, SemiBold, `-0.43`) · `body` (`17/22 sp`, Normal, `-0.43`)
- `callout` (`16/21 sp`) · `subheadline` (`15/20 sp`) · `footnote` (`13/18 sp`) · `caption1` (`12/16 sp`) · `caption2` (`11/13 sp`)

### Surfaces, Colors & Motion
- **Colors:** `rememberHigColors()` (`groupedBackground`, `secondaryGroupedBackground`, `tertiaryGroupedBackground`, `label`, `secondaryLabel`, `tertiaryLabel`, `separator`, `accent = MaterialTheme.colorScheme.primary`, `systemGreen`, `systemRed`).
- **Surface levels:** Page, grouped card, sheet, menu and tray each sit one small tonal step apart, so the top layer is clear without a border or heavy shadow. New dark surfaces start from obsidian, not flat black, and light ones from warm moonstone, not plain white. A palette the listener or owner chose, including pure black, always wins. Status colors keep their meaning on every level.
- **Hairlines:** Always `higHairline()` (1 physical pixel) — never harsh `2.dp` dividers.
- **Materials:** `Modifier.higMaterial(HigMaterial.*)` (`UltraThin` / `Thin` / `Regular` / `Thick`) — automatically drops Gaussian blur when `LocalDeepPerformanceMode` or `LowEndChipsetProfile.isWeakChipset` is active.
- **Motion:** Springs via `higSnappySpring`, `higSmoothSpring`, `higToggleSpring` (`HigMotion.kt`) and `LocalDazzitMotion` (`!motion.enabled` → `snap()` / short fade).
- **Preferred primitives:** `HigSheet`, `HigPopoverMenu`, `HigSwitch`, `HigButton`, `HigListSection`, `HigListRow`, `HigToggleRow`, `HigProgressBar`, `HigSegmentedControl`, `Modifier.higPressable`.

---

## 3. Top-Right Now Playing Badge Hierarchy
1. `FidelityStatusPill` (output truth from `rust-core/src/fidelity.rs`)
2. `AudioCodecLogoBadge` (codec emblem)
3. Horizontal `Row`: `[Dazzer Points badge | Play Counts pill]` (both persisted in `DazzerPointsState`)

---

## 4. Mandatory Visual Inspection Checklist
After modifying any UI screen or shared component:
1. Build passes and unit tests stay green on CI.
2. Capture rendered screenshots on **both** a tablet/phone (`1600×2560` or `360–412 dp`) **and** compact DAP (`480×640` Surfans F20 Pro+) when connected.
3. Inspect each screenshot with `read_file` checking:
   - **Alignment & collisions:** No overlapping buttons, icons, badges, or labels.
   - **Whitespace & clipping:** Headers, subtitles, bottom rows, and A–Z rails never clip behind docks or screen edges.
   - **Visual hierarchy:** Primary action, active tab indicator, and typography contrast read clearly on dark OLED surfaces.
   - **Mobile & DAP adaptation:** Narrow `480×640` layout degrades gracefully without hiding titles or squeezing pills off-screen.
   - **Layers & shapes:** Page, card, sheet and menu are told apart in dark and light. Nested corners follow section 11. An off switch is visible but never looks on.
   - **Moving parts:** Capture the wheel, slider, tabs, menu or turning cover mid-move and at rest, with motion on and off. Open menus near each screen edge and above the keyboard.
4. Fix any defect found **before** marking the UI task done.

---

## 5. Anti-Slop & Self-Review Rules (Distilled)
- **No generic card-soup:** Don’t wrap every single label inside identical nested rounded cards. Use whitespace, `HigListSection` grouping, and `higHairline()` separators to establish hierarchy first.
- **One clear primary action per screen:** Never compete with 3 equal-weight filled buttons in the same row; pair `Filled` with `Tinted` / `Gray` / `Plain` (`HigButtonStyle`).
- **Tactile motion restraint (`emilkowalski` / Apple physics):** Animate only `graphicsLayer` transforms/alpha with critically/tightly damped springs; reserve overshoot for flicks/toggles; cut motion cleanly when `!LocalDazzitMotion.current.enabled`.
- **Self-review before finish:** Check every new/edited screen for (1) dead/unwired controls, (2) truncated copy or clipped headers on `480×640`, (3) inconsistent spacing/radius magic numbers, and (4) contrast on dark OLED surfaces.

---

## 6. Current Refined Visual Look
- **Dark obsidian & themed surfaces:** OLED-first grouped backgrounds (`rememberHigColors()`) accented strictly by the active `MaterialTheme.colorScheme.primary`, preserving high text contrast across both `Daxx` and `Obby` shells.
- **Liquid Glass & surface finishes:** Optical modes (`Liquid Glass`, `Acrylic`, `Frosted`, `Prism`, `Brushed metal`, `Y2K`) plus solid fallbacks (`Material 3`, `Matte`) share one global transparency slider (`20%–100%`) via `Modifier.higLiquidGlass(...)` and automatically drop blur/sheen under Performance Mode or low-end chipsets.
- **Apple-smooth springs:** Critically damped springs (`higSnappySpring`, `higSmoothSpring`, `higToggleSpring`), instant press scaling (`higPressable`), and center-detent slider haptics keep interactions fluid while honoring `LocalDazzitMotion`.
- **HIG controls:** Chrome uses `HigSheet`, `HigAlertDialog`, `HigPopoverMenu`, `HigSwitch`, `HigButton`, `HigListSection` / `HigListRow` / `HigToggleRow` / `HigSelectRow`, and `1px` `higHairline()` dividers over continuous squircle radii.
- **Crisp codec badges:** `AudioCodecBadge` renders 1 dp-bordered technical plates with bold codec labels and tabular monospace detail segments (`FLAC · 24-bit · 44.1 kHz`, `DSD 128`, `AAC · 320 kbps`)—purely reflecting source metadata, never replacing `OutputStatus`.
- **Flat-folder / drill-down clarity:** `FolderFileManager` pairs clear folder hierarchy, an up-navigation pill, breadcrumbs, artwork thumbnails, and a vertically morphing header with spring-driven horizontal drill-down transitions.

---

## 7. Anti-Slop Checklist (Inspired by `unslop-ui`)
- **No filler subtitles:** Delete helper text that only restates the title.
- **No fake status badges or dots:** Only show "LIVE", pulsing dots, or pills when reflecting real live state.
- **No uppercase eyebrow noise:** Skip decorative small-caps labels above headings unless they group real sections.
- **No nested card-in-card chrome:** One clean grouped surface per section with `1px` `higHairline()` dividers.
- **Short, plain labels:** Prefer scannable everyday words and generous spacing over decorative gradients.

---

## 8. UI/UX Motion & Micro-Interaction Principles (Distilled for Compose)
> Extracted **only** the UI/UX-relevant ideas from the reference animation repos (`affectui`, `motion`, `anime`, `lottie-web`, `ola`, `shifty`, `TweenJS`). Never import web/JS libraries; map everything to native Jetpack Compose (`spring`, `Animatable`, `graphicsLayer`). Non-UI tools (`blender`, `manim`, `gifenc`, `remotion-dev/skills`, `motion-canvas`, `lume`, `konva`, `two.js`) are intentionally excluded.

- **Interruptible, gesture-first springs (`motion`, `affectui`):** Every animated sheet, pill, tab indicator, and shared-element morph must retarget cleanly from its live position with velocity handoff (`Animatable.animateTo(..., initialVelocity = v)`), never locking out input mid-transition.
- **Smooth live-value interpolation (`ola`):** For values updated continuously by gestures, scroll offset, or audio telemetry (progress rings, parallax headers, level meters), interpolate smoothly per frame instead of restarting fixed-duration timers on every tick.
- **Staggered list/section choreography (`anime`, `motion`):** Keep entrance staggers tight (`25–45 ms` per item, capped around `200 ms` total) and combine subtle vertical offset (`8–12 dp`) with opacity on `graphicsLayer` so lists feel alive without delaying interaction.
- **Purposeful micro-easings (`shifty`, `TweenJS`):** When a non-gesture transition *does* use a curve (e.g., opacity cross-fade or color shift), prefer fast-out/slow-in deceleration rather than linear timing; avoid bouncy overshoot on functional chrome.
- **Lightweight vector animations (`lottie-web` concept):** Reserve vector/Lottie-style micro-animations strictly for small, rare moments (empty states, onboarding checkmarks, loading rings)—never for continuous background loops—and always freeze/hide under `LocalDeepPerformanceMode` or `!LocalDazzitMotion.current.enabled`.

---

## 9. Interaction Design & Transition Checks (Distilled from `d3motion` & `showcase-motion`)
> Kept **only** the product UI/UX and motion-craft rules that apply to Jetpack Compose. HTML/Canvas/MP4/scripted-cursor export rules are intentionally omitted.

- **Intent sentence (before adding motion):** *When the person ___, the ___ moves from ___ to ___ because ___, leaving ___ visible.*
- **One visual connection across screens:** Reveal destinations from the control that caused them (e.g., artwork/pill expands into the player or sheet) while keeping unrelated chrome still.
- **One main movement per beat:** Never stack bounce, glow, ripple, and label roll on the same button. Use tight timing bands: press `90–150 ms`, icon/color swap `160–240 ms`, label roll `240–280 ms`, tab/panel change `350–550 ms`.
- **Local rolling text & stable widths:** When swapping a dynamic label or readout, clip only the text bounds and use tabular numerals so buttons, icons, and neighboring cards never shift.
- **Complete states:** Handle idle, focus, pressed, changing, settled, cancelled, and error cleanly. Rapid repeat taps must retarget from the live state without getting stuck between panels.
- **Freeze & swap self-checks:**
  - *Freeze test:* Pause any transition at `0%`, `35%`, `70%`, and `100%` — every frame should have one clear subject and zero unreadable overlaps.
  - *Swap test:* Replace labels/icons mentally with another app; if the layout feels generic, tighten the hierarchy around music playback first.

---

## 10. Taste, Reference Extraction & Optical Effects (Distilled)
> Kept **only** the UI/UX-relevant principles from `design-dna`, `taste-skill`, `unslop`, `onetake`, and `shader-skills`. Video, AI-image, diagram, and 3D-web tools (`ComfyUI`, `remotion`, `effectcraft`, `anatomy`, `three.js`, `excalidraw`, `world-taste`, `inkworks-skill`, `hyperframes`, `papercraft`) are intentionally excluded.

- **Extract tokens, not pixels (`design-dna`):** When following a reference screen, record its proportions (spacing rhythm, corner radii, type weight contrast, surface opacity) and map them onto `HigSpacing`, `HigRadius`, `HigType`, and `rememberHigColors()`.
- **Continuous "one-take" transitions (`onetake` concept):** Prefer smooth, unbroken transitions between related states (list → detail, miniplayer → Now Playing, folder drill-down) rather than hard cuts or flashing modals.
- **Kill generic AI polish (`taste-skill`, `unslop`):** Cut unnecessary borders, duplicate card wrappers, default purple/neon gradients, and decorative badges. Let typography weight, dark OLED contrast, and whitespace carry the screen.
- **Restrained GPU shaders (`shader-skills` concept):** Use Android 13+ AGSL (`RuntimeShader`) only for subtle optical polish (edge refraction, soft gradients, fine grain) — always paired with a fast, crisp fallback for older Android versions and `LocalDeepPerformanceMode`.

---

## 11. Micro-Interaction & Polish Checklist (Mobile / Compose)
> Kept **only** the details that apply to touch/DAP Jetpack Compose UI. Desktop mouse-only items (`shake to find cursor`, `safe triangle`, `magic corners`, hover-only tooltips/fan-outs, `text decode` gimmick) are excluded.

- **Feedback & state:**
  - *Status in button:* Show `Saving…` / `Saved` inline inside the button instead of spawning extra popups.
  - *Optimistic toggle:* Flip likes/hearts immediately; roll back only if the action fails. Limits are in section 15.
  - *Undo over confirms:* Skip "Are you sure?" dialogs on reversible actions — remove cleanly and offer an **Undo** pill/toast. Only where section 14 allows Undo.
  - *Hold to reset or delete:* Fill slowly over ~2 s. Letting go early cancels and drains quickly. Keys, wheel and TalkBack get a button with a confirmation instead. Existing two-tap and dialog confirmations stay.
  - *Error shake & patient validation:* Validate form inputs on blur/submit rather than mid-keystroke; accept flexible spacing/dashes and normalize automatically. Give a brief horizontal shake on invalid PIN/code entry.
- **Spatial & motion polish:**
  - *Directionality:* Forward navigation slides left; back navigation slides right.
  - *Origin-aware menus & expanding elements:* Anchor popovers to their trigger; expand tapped cards into their destination. Measure against the bars, keyboard and screen edges, then flip or scroll so nothing is cut off. Draw one light tonal shadow, never stacked live blurs.
  - *Drag lift & magnetic snap:* Slightly scale up and elevate dragged queue/list rows, snapping smoothly when near a slot.
  - *Delete collapse:* Fade out removed rows, then smoothly close the gap.
  - *Sliding tab highlight & carousel depth:* One selection plate glides between tabs and turns toward a new tap from wherever it is. Emphasize the center item in Flow/carousel views. Dock emphasis never moves a neighbor's touch target, and nothing depends on hover.
  - *Slider fill:* Fill and thumb are drawn from the same value and end at the same point, with no trailing animation. If the audio engine has not confirmed a value yet, say it is pending.
  - *Wheel rows:* The center row and its plate stay flat. Rows above and below tilt on their own and fade evenly with distance (0°, 22°, 37°). With motion off the rows are flat and still work by touch, wheel and keys.
  - *Two-sided cards and decks:* Show only the side facing the listener and keep the real turn. The hidden side takes no taps, focus or TalkBack. With motion off, swap sides with a short fade.
  - *Rolling numbers & checkmark draw:* Roll digits directionally on counters/timers; morph small spinners into checkmarks on completion.
  - *Swipe actions & stacked toasts:* Hide secondary row actions (remove/queue) behind swipe; stack transient notifications cleanly.
- **Visual & typographic polish:**
  - *Concentric corners:* `outerRadius = innerRadius + padding` wherever one rounded shape sits inside another. Use `ContinuousRoundedShape`; animate scale or clip rather than size, so the curve is not rebuilt every frame.
  - *Optical alignment:* Shift play triangles and asymmetric icons slightly by eye until visually centered.
  - *Balanced headlines:* Avoid orphaned single words on the last line of titles/empty states.
  - *Fade at scroll edge:* Apply a soft edge mask to scrollable rows/lists to signal overflow.
  - *Blurry-to-sharp artwork:* Fade from cached/blurred thumbnail to crisp artwork once decoded.
  - *Soft elevation over harsh borders:* Prefer subtle spacing and soft depth over outlining every card (respecting dark OLED contrast and Performance Mode).

---

## 12. Liquid Glass & Expressive Spring Physics (API 33+ AGSL + Compose)
> Implementation shader details, wiring steps, and open-source references live in [docs/NEXT-PHASE-HANDOFF.md](docs/NEXT-PHASE-HANDOFF.md).

- **Optical refraction over flat blur:** On `Build.VERSION.SDK_INT >= 33` and `!LowEndChipsetProfile.isLowEnd`, back floating pills, overlays, and glass chrome with `Modifier.liquidGlass(...)` / `Modifier.higLiquidGlass(...)` (`RenderEffect.createRuntimeShaderEffect` AGSL) using rounded-box/capsule SDF edge bending (`rimWidth = 14.dp`, `±1.5px` R/B chromatic dispersion inside the outermost `4.dp` rim), directional specular highlight, `0.5.dp` inner shadow, and `12%–18%` adaptive luminance tint for WCAG contrast over bright album art.
- **Zero-overhead fallback:** On API `< 33`, `LocalDeepPerformanceMode`, or weak DAPs (e.g. Surfans F20 Pro+), degrade gracefully to a translucent tinted surface + directional gradient hairline border with no runtime shader pass.
- **Expressive liquid spring spec:** Use `spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)` for interactive overlays, bottom pill bars, and multi-page Control Center / Quick-Settings drawers (no linear/fixed tweens).
- **Velocity-coupled squash & stretch:** During drag/overscroll, deform via `graphicsLayer` anchored to drag origin (`TransformOrigin`) up to `1.06f` along the swipe axis and `0.97f` perpendicular. On release, settle `translation`, `scaleX`, and `scaleY` independently back to `1.0f` with the underdamped spring, passing drag velocity `(vx, vy)` into the shader's light-angle uniform for coupled specular shimmer.

---

## 13. Reviewed Design Skills: What Applies
> Reviewed 29 Dec 2026. These are reading references, not installed tools. Rules below are rewritten for Compose; no code, text or assets were copied. `AGENTS.md` and sections 1–12 win any conflict.

| Reference | Use here | Leave out |
| :--- | :--- | :--- |
| [impeccable](https://github.com/pbakaus/impeccable) | Self-review, Android device checks | Material-only controls and Roboto; both shells use the Hig primitives |
| [emilkowalski/skills](https://github.com/emilkowalski/skills) | Gestures, motion restraint, worst-case content. Already the base of `.agents/skills/apple-design` | CSS, React and web libraries |
| [ui-ux-pro-max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill) | Its Jetpack Compose list: state, stable list keys, recomposition | Web palettes, landing styles, Hilt and module restructuring |
| [no-slop-ui](https://github.com/LeoStehlik/no-slop-ui) | Dense panels only: PEQ, Probe, Audio Pipeline, tables | Its bans on glass, pills and springs, which are Dazz It!'s identity |
| [thinkui](https://github.com/Dionisselami/thinkui) | One main element per screen, designing every state | Its paid reference server. No licence file, so ideas only |
| [design-anti-slop](https://github.com/prathameshagrawal/design-anti-slop) | Rank review findings by impact, structure before color | SaaS page patterns. No licence file, so ideas only |
| [hallmark](https://github.com/Nutlope/hallmark), [taste-skill](https://github.com/Leonxlnx/taste-skill) | Future website or release page, plus button and error wording | App screens |
| [anthropics/skills](https://github.com/anthropics/skills) (`frontend-design`) | Future website art direction | App screens |
| [animatix](https://github.com/Dionisselami/animatix-skill) | Nothing in the app | Web-only output that needs an account and key |

**Before building**
- Name the listener's task, the one element that should win, and every state: loading, empty, error, offline, Local mode, long content.
- Loading keeps the final layout. Empty offers a first action. An error says what failed and how to retry.

**Gestures**
- While the finger is down, position follows it 1:1 with no spring. On release, one spring takes over with the finger's speed.
- Dismiss on distance or on a flick in that direction. A flick back cancels, and a finger that rested before lifting has no speed. A cancelled gesture always returns to rest.
- Dim and scale the background from the drag progress itself, not from a second animation.
- Bounce only after a throw. The same sheet closed by a button does not bounce.

**Motion**
- The more often an action is used, the less it moves. Play, skip, volume, wheel and hardware keys respond at once; save flourishes for rare moments.
- Exits are slightly quicker than entrances. Nothing grows from zero size; start near `0.95f` with a fade.
- Reduced motion keeps short fades that explain a change and drops movement.

**Compose**
- Give every lazy list stable keys. Collect state with `collectAsStateWithLifecycle`. Pass immutable lists, and read fast-changing values such as progress inside `graphicsLayer` or draw blocks.
- Keep file, network and heavy work out of composables. Avoid scrolling containers nested in the same direction.

**Dense audio panels**
- Line up numbers with tabular figures, keep units visible, and put each control beside the reading it changes. Never add a meter or number that isn't measured.
- A vertical swipe that starts on a slider still scrolls the page.

**Wording**
- Buttons name the action. Never report success before it is confirmed; if the result is unknown, say so.

**Self-review, in this order**
1. Does it work: main action, recovery path, Back gesture, keyboard and system bars not covering content.
2. Does it survive real music: 60-character titles, Japanese, Korean and Arabic names, missing artwork, 0, 1 and 5,000 tracks, a changing number that must not shift its row.
3. Does it fit: `480×640`, phone, landscape and tablet, at 1.3× font size, with TalkBack labels.
4. Does it look right: spacing, radius, contrast over bright artwork, both shells.

Report the few findings that matter most, with where and why. Say which checks used an emulator and which used hardware. Gestures, frame rate and sound need hardware.

---

## 14. Waiting, Progress & Reference Provenance
> Reviewed 1 Jan 2027 as reading data only: no prompts run, no tools installed, no assets copied, no user data sent. Rules are rewritten for Compose. Sections 1–13 and `AGENTS.md` win any conflict. Source audit and proposals: [docs/WAIT-TIME-AUDIT.md](docs/WAIT-TIME-AUDIT.md) (only Library search approved so far).

**Waiting**
- Keep typing and scrolling on the fast path. Filtering, sorting or grouping a large library never runs during composition. Wait for a short pause in typing, compute away from the main thread, show the latest query's results only, and keep the previous results on screen until then.
- Show real progress. Use a filled bar when the count is known and an animated indicator only when it isn't. Show an estimate only from a measured rate after the job has settled; otherwise show counts. Expose progress to TalkBack.
- Long jobs stay visible where they started, say what they are doing, and offer Stop when stopping is safe. Finish with a plain result: what changed and what needs attention.
- Offer Undo only when the app can fully restore the item and everything linked to it. Otherwise, ask once and say exactly what will be removed.
- Prefetch only local, read-only work such as decoding the next artwork. Never start transfers, sign-ins, settings changes or playback. Skip prefetch under Deep Performance Mode and on weak chipsets.
- Loading indicators follow the motion rules: still under reduced motion and Deep Performance Mode, with an accessible name.

**Reference notes**
- *Gemini frontend design:* one accent plus genuine status colors, tabular figures instead of an extra monospace face, sentence-case labels, no decorative chips, and non-button controls for choosing a mode. Already covered by sections 5, 7 and 13.
- *DESIGN.md format:* keep tokens beside the reasons for them. Dazz It! keeps values in `HigTokens.kt` and the reasons here; no YAML or linter is added, because Kotlin is the single source.
- *Atmospheric Glass example:* on glass over bright artwork, raise small labels by one weight step and keep a 1 px light edge. Our blur levels, colors and radii stay as defined in sections 2, 6 and 12.
- *Accessibility debugging:* the Android equivalent is checking the semantics tree with TalkBack. Each control has a name, focus order follows reading order, a sheet holds focus until it closes, targets are at least 48 dp, and text over artwork has enough contrast.
- *Modern Web Guidance (index only):* placeholders reserve the final space, busy indicators are announced and respect reduced motion, and user input runs ahead of background work.

| Reference | Used | Left out |
| :--- | :--- | :--- |
| [gemini-frontend-design](https://github.com/google-gemini/demolab/tree/main/skills/gemini-frontend-design) | Color, type and anti-clutter rules above | Web heroes, CSS and fonts, image generation |
| [design.md](https://github.com/google-labs-code/design.md) | Tokens with reasons | YAML front matter, npm linter and exporters |
| [atmospheric-glass](https://github.com/google-labs-code/design.md/blob/main/examples/atmospheric-glass/DESIGN.md) | Label weight and edge on glass | Its palette, gradients and CSS blur values |
| [a11y-debugging](https://github.com/GoogleChrome/chrome-devtools-mcp/tree/main/skills/a11y-debugging) | Names, focus, targets, contrast | Chrome DevTools, Lighthouse, DOM and ARIA |
| [modern-web-guidance](https://github.com/GoogleChrome/modern-web-guidance) | Placeholders, busy indicators, input first | Every CSS, HTML and JS feature, its CLI |
| [extract-design-md](https://github.com/google-labs-code/stitch-skills/tree/main/plugins/stitch-design/skills/extract-design-md) | Nothing new | Generating a DESIGN.md from web code for Stitch |
| [enhance-prompt](https://github.com/google-labs-code/stitch-skills/tree/main/plugins/stitch-utilities/skills/enhance-prompt) | Nothing in the app | Stitch prompt writing |

Graphics, video and music generators stay out of the app. Mapperatorinator for `dazu!` beatmaps is parked as a separate future decision.

### Native interaction references

The owner's wheel clip, 14 UI craft references and 20 product-psychology slides were reviewed as ideas only. The craft rules now live where they apply: surface levels in section 2, visual checks in section 4, and controls, menus, wheel, tabs and cards in section 11. Keep the default Library, dock position, existing palettes and protected decks.

**Product principles**
- *Fewer choices first:* Show the common action, in everyday words, with a few good options. Expert DSP, output and tag controls sit one clear step away and stay in Settings search. Custom layouts, wheel and TalkBack access are never removed to look simpler.
- *Honest defaults:* Output starts safe, with no jump in loudness. Sharing and permissions start off and are asked for one at a time, when needed. An update never overwrites a choice already made.
- *Helpful starting points:* Player Studio, EasyEQ, widgets and listening recaps may offer a few templates based on what is on the device. Show a preview, say why it was suggested, and let it be undone, closed or ignored. Dazz Draw and a future Mixtape offer a short pick while the full library stays one tap away.
- *Setup is optional:* Local music plays without an account, a sign-up or a finished setup.
- *Earned milestones:* Dazzer points and milestones count real listening, explain how they are earned, and can be hidden. Losing a day costs nothing. No penalties, countdowns, invented popularity or "don't lose it" messages.
- *Polish the moments that matter:* The first song that plays, moving a deck by hand, and the end of an import or export. Each one ends with a plain result, and an error keeps the earlier data and offers the next step.
- *One focal point:* One element leads each screen, usually the artwork or the deck. Status, output and error colors stay readable beside it.
- *Real work only:* No staged delay, made-up percentage or "optimizing" message.

**Where the app stands (read from code, not yet checked on a screen unless marked)**

| Area | Already there | Gap to confirm |
| :--- | :--- | :--- |
| Surface levels | Daxx has five warm light and five blue-gray dark steps in `Theme.kt` | Obby pages use pure black, and its light page and third level are the same gray. Sheets, dialogs and menus share one tone (`PopupGlass`) |
| Off switch | `HigSwitch` shows off by position as well as color | The off track is faint: 1.5:1 against a dark card and 1.2:1 against a white one (calculated). A thin rim would fix it |
| Slider, tabs, wheel | `HigSlider` draws fill and thumb from one value; `HigSegmentedControl` moves one plate that can be caught; `LibraryWheel` follows the rule above, including motion off | None found in the code |
| Menus | `HigPopoverMenu` flips, stays on screen and scrolls; its glass is one still picture, not live blur | Opening above the keyboard. Rows are at least 44 dp; 48 dp is preferred |
| Turning covers | Arc fades covers out before they turn edge-on | Door Flip swings past 90°, so a mirrored cover may show, and take a tap, until it fades |
| Hold to reset | `HigArmAndConfirmButton` uses two taps and works with keys | No hold version exists, and none is needed unless a screen asks for it |
| Points and streaks | Dazzer points start hidden; streaks are shown as plain counts | Blind-test XP has a streak multiplier that one wrong answer resets |
| Glass and Performance Mode | Blur falls back by itself on weak players | The finish picker does not say why glass looks plain when Performance Mode is on |

**Seen in other players (owner's screenshots of Mornye 5.6.7 and ReChord; their claims are untested)**

| They show | Dazz It! today | Real gap |
| :--- | :--- | :--- |
| Mixing separate vocal and music parts | MixxIt! can lower vocals in the last 12 seconds of a song, with an optional downloaded model, on stronger devices only | Live levels for separate parts through a whole song. Future idea only |
| Custom player and lock screen | Player Studio, and the chosen player over the lock screen | None; one player for both was the owner's choice |
| Offline word timing | `SongLyricTiming` times lines and words on the device and labels them as estimated | None in features. Accuracy against real songs is unmeasured |
| Faster start, steadier USB | Covered by section 15 and the stability work | Needs measurements, not a new feature |
| Theme, accent and backdrop on one simple page, with a reason when something is disabled | All three exist across Settings and Player Studio | The reason text, as in the table above |
| Keep-awake choices | Three choices, off by default and searchable | None |

These are notes, not approved work. Stability comes first.

Additional references only — [parallax](https://github.com/google-gemini/demolab/tree/main/skills/nano-banana-parallax), [DevTools](https://github.com/ChromeDevTools/chrome-devtools-mcp), [prompt guide](https://cloud.google.com/blog/products/ai-machine-learning/ultimate-prompting-guide-for-nano-banana), [Gemini CLI](https://github.com/google-gemini/gemini-api-cli), [Remotion](https://remotion.dev/docs/ai/skills) and [future beatmap research](https://github.com/OliBomby/Mapperatorinator). No new runtime integrations.

---

## 15. Responsiveness: First Screen, Saved State, Progress & Lists
> Reviewed 1 Jan 2027 against published 202, nightly.5 and the unreleased decks and popup candidate (`d04a8f11`). Extends section 14. Only the first usable screen is approved for building (1 Jan 2027), measured before and after. Every other gap still needs the owner's word, one at a time.

**First usable screen**
- The first screen is usable when saved Library or Home content is drawn and a tap works. Only saved settings, the saved library and the saved song may hold it back.
- Restoring the song and every USB step keep their current order and checks. Never move them later to gain time.
- Everything else waits until after the first usable screen: account sync, scrobbling, Discord, listening summaries, dictionaries, recommendations and background scans.
- No fixed wait. A launch animation may cover real loading, but it ends or can be passed as soon as the app is ready.

**Saved content first, refresh behind it**
- Reopen with the last real content and scroll position. Refresh behind it, then change only what differs. Never blank, flash or jump back to the top.
- Use a still placeholder in the final layout only when nothing is saved. Say "Offline" or "Couldn't refresh" beside saved content instead of replacing it.
- Keep online content separate for each account. Delete it on sign-out and account change, in memory and on disk. Never show it in Local mode.

**Progress**
- Long jobs (scan, tags, downloads, playlist import, export, backup) say the step and "N of M" when the total is real. Section 14 decides when a bar or an estimate is honest.
- Offer Stop where stopping leaves the earlier data whole, and Retry for only the items that failed. Extend the existing jobs; do not add a second job system.

**Presses and repeated taps**
- Show the press on finger-down or key-down, before any work starts. The wheel, hardware keys and TalkBack get the same response as touch.
- While a save, import or transfer is running, a second tap does not start another. The control shows that it is busy.
- Update first and save after only for local edits that can be put back exactly, such as a like or a list order. Never for playback state, output status, USB, account changes or deletion.

**Lists and redraws**
- Stable keys come from the item, not its position. Read fast values, such as song position, only where they are drawn, so Home, Settings and the Library do not redraw with the clock.
- On small or weak players, avoid overlapping see-through layers, and animate nothing in a list while it scrolls. A still screen draws no frames unless something visible is moving.

**Where the app stands (read from code unless marked measured)**

| Area | Already there | Gap to confirm |
| :--- | :--- | :--- |
| First screen | Encrypted stores open off the main thread; account sync waits for startup | `LaunchWave` plays about 1.2 s with motion on, even when the app is ready, then holds up to 4.5 s for settings, library and playlists. Home playlists are generated before the library shows. Other startup jobs begin at the same time in `DazzitStartupInit` |
| Home | `HomeReturn` keeps the feed and position for one source and session while the app runs | The feed is not saved across restarts. A library change or finished scan creates an empty feed and loses the position |
| Explore search | 24 recent queries kept while the app runs | Saved by query, not account; `clearSearch` leaves them in place, including after sign-out |
| Library | Saved library loads first; typing waits 150 ms; older results are dropped; lazy lists | Speed on large libraries is unmeasured |
| Scan | Counts are collected and the job can be cancelled | `DazzitLibraryScan` passes on the label only: no bar or Stop |
| Tags and downloads | Counts or percent, with cancel | Retry for failed items only |
| Import and backup | One run at a time; an import can be cancelled | No count or step during an import; backup shows a label only |
| Presses | `higPressable` reacts on finger-down, even in scrolling lists | Controls that do not use it |
| Lists | 56 of 71 lazy item blocks name a key; song position is kept out of the main screen state | Music server, recovery and import lists have no keys |
| Artwork | Limited memory cache, disk thumbnails, 2–4 background decoders | Memory growth on a 1600×2560 screen |
| Measuring | `PerformanceTelemetry` records frames, dropped frames, screen rate and memory | It reports averages and the worst frame, not p50/p95/p99 |

**Checks before and after each change**

Use the release build, the same songs, screen rate and charge state, and three runs. Report each device separately: Surfans F20 Pro+ (480×640, weak chip), Samsung A04 (phone) and Legion Y700 (high refresh rate, large screen).

| Check | How | Accept when |
| :--- | :--- | :--- |
| First usable screen, cold and warm | Launch to the first tap that works; note the first drawn frame too | Faster, with the same song restored and USB behavior unchanged |
| Press response | Touch or key to the first changed frame | Within 100 ms while the app is also scanning |
| Scrolling Home, Settings and Library | p50, p95 and p99 frame time, missed frames and actual screen rate | No worse anywhere; goal is p95 within one refresh |
| Still screen | Frames drawn in five seconds | None, unless something visible is moving |
| Memory | After opening, after ten page rounds, after returning Home | Levels off |
| Audio | Underruns during scrolling, scanning and loading artwork | None added |
| Conditions | 0, 1, 5,000 and 20,000 songs; offline; signed out; motion off; blur off; Deep Performance Mode | Same content, actions and labels in every case |

First readings, for reference only. Surfans on 2.0.4-nightly.9: about 34 frames a second while scrolling Settings on a 60 Hz screen, and no frames drawn while Home and Library were still. A04 on nightly.5: 3.2 s from a first cold launch to the first drawn frame, one run.

**Reference notes**
- Google's web performance guidance and DevTools apply only to real web pages. Layout-shift scores, hover states and command palettes stay out of the app.
- The DESIGN.md format, prompt and extraction guides support one habit here: name the token, every state, the limit and the evidence. Atmospheric Glass stays a picture reference; it adds no live blur or effect.
- All three shells (Daxx, Obby and Pixel) get the same behavior. Custom decks, their mechanics and Library layouts do not change.
