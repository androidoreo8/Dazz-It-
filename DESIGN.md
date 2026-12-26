# Dazz It! — Unified Design System (`DESIGN.md`)

> Single source of truth for all Jetpack Compose UI work in Dazz It!. Read this file **before** creating or modifying any screen, sheet, dialog, tab, or component.

## 1. Chosen Design Systems (and Why)

| System | Role in Dazz It! | What We Extract |
| :--- | :--- | :--- |
| **Apple HIG** (Primary) | Chrome, tactile controls, motion, hierarchy, dark OLED surfaces | 8 dp spacing grid (4 dp half-step), `44–48 dp` min touch targets, concentric squircle radii, optical tracking, `1px` hairlines, translucent materials, spring physics. |
| **Material Design 3** (Adaptive Layout) | Multi-device responsive layout from tiny DAPs to tablets | Window size classes, canonical list/detail/feed panes, bottom nav bar vs. navigation rail, adaptive max content width. |
| **Fluent 2 / Carbon / Atlassian** (Reference Only) | Dense audiophile telemetry & DSP panels | Strict `4 dp` micro-spacing discipline for `PEQ`, `Speaker EQ`, `Probe`, `Audio Pipeline`, and `Leaderboard` tables — **never** mixing competing color/radius systems. |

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
