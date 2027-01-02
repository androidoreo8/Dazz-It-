---
version: alpha
name: Dazz It! Website
description: Static dark-OLED audiophile website and interactive demo guide (website/, live at https://dazz-it.vercel.app).
colors:
  bg: "#070709"
  bg-elevated: "#0d0d11"
  surface: "#121216"
  surface-raised: "#18181d"
  surface-glass: "rgba(10, 10, 14, 0.72)"
  surface-glass-strong: "rgba(14, 14, 19, 0.88)"
  hairline: "rgba(255, 255, 255, 0.09)"
  hairline-strong: "rgba(255, 255, 255, 0.17)"
  ink: "#f5f3ee"
  ink-soft: "#cac5bc"
  ink-muted: "#9b968c"
  accent: "#fbb65a"
  accent-2: "#ffd08a"
  accent-deep: "#d98d2f"
  accent-ink: "#161006"
  tone-direct: "#7ed6a3"
  tone-processing: "#fbb65a"
  tone-lossy: "#e28d8d"
  tone-unverified: "#b4afa6"
  demo-bg: "#07090e"
  demo-accent: "#69d6df"
  demo-accent-2: "#3977a8"
  demo-group: "#1c1c1f"
typography:
  hero: { fontFamily: Inter, fontSize: "clamp(2.85rem, 6.2vw, 5.15rem)", fontWeight: "700", lineHeight: "0.99", letterSpacing: "-0.04em" }
  section: { fontFamily: Inter, fontSize: "clamp(2rem, 4.1vw, 3.25rem)", fontWeight: "700", lineHeight: "1.07", letterSpacing: "-0.032em" }
  body: { fontFamily: Inter, fontSize: "1rem", fontWeight: "400", lineHeight: "1.52" }
  mono: { fontFamily: "Geist Mono", fontSize: "0.84rem", fontWeight: "600", letterSpacing: "0.05em" }
rounded: { control: 10px, group: 14px, menu: 18px, sheet: 24px, screen: 28px, device: 38px, pill: 999px }
spacing: { s1: 4px, s2: 8px, s3: 12px, s4: 16px, s5: 20px, s6: 24px, s8: 32px, s10: 40px, s12: 48px, s16: 64px, s20: 80px, s24: 96px }
motion:
  spring: { duration: 280ms, timingFunction: "cubic-bezier(0.22, 1, 0.36, 1)" }
  pop: { duration: 280ms, timingFunction: "cubic-bezier(0.34, 1.32, 0.64, 1)" }
  exit: { duration: 140ms, timingFunction: "cubic-bezier(0.4, 0, 1, 1)" }
components:
  button-primary: { backgroundColor: "{colors.accent}", textColor: "{colors.accent-ink}", rounded: "{rounded.pill}", height: 48px }
  button-secondary: { backgroundColor: "rgba(255, 255, 255, 0.03)", textColor: "{colors.ink}", rounded: "{rounded.pill}", height: 48px }
---

## Overview

Design guide for the Dazz It! static website (`website/`): plain HTML, CSS, ES modules, self-hosted fonts, strict Content Security Policy (`default-src 'self'`, `connect-src 'self' https://api.github.com`), and zero build step (`vercel.json` serves `.` directly). Format follows the `google-labs-code/design.md` token-plus-rationale structure without adding its YAML linter or npm toolchain. For Android Compose screens, use [DESIGN.md](../DESIGN.md).

### House Rules

- **Dividers:** Never use `/` or bullets or middle dots as separators in visible text. Use whitespace, separate lines, commas, or plain words.
- **Voice:** Show, never tell. Use short, plain, sentence-case labels. Lead headings with benefits rather than raw numbers.
- **Clean room:** No copied layouts, assets, presets, or brand names of other music players. No proprietary fonts or external CDNs.
- **Honesty:** The browser demo must match the real app and label synthesized audio clearly (`SYNTH`). Never claim Bit-Perfect for YouTube Music, mixed, resampled, or unverified output. Never claim support for hardware that was not tested.
- **Imagery:** Real hardware screenshots only for the app. Never use AI-generated images posing as Dazz It! screens.
- **Publishing:** Nothing goes live without the owner's explicit "publish".

## Colors

Extracted from `website/assets/style.css` (`:root`, lines 8–44) and `website/demo/demo.css` (`.dd-host`, lines 6–14).

| Token | Value | Role / Where Defined |
| :--- | :--- | :--- |
| `--bg` | `#070709` | Page ground (`style.css:10`) |
| `--bg-elevated` | `#0d0d11` | Alternating `.band-deep` sections (`style.css:11`) |
| `--surface` | `#121216` | Static cards, tables, fallback blocks (`style.css:12`) |
| `--surface-raised` | `#18181d` | Table headers, inline `<code>` (`style.css:13`) |
| `--surface-glass` | `rgba(10, 10, 14, 0.72)` | Sticky header fill (`style.css:14`) |
| `--surface-glass-strong` | `rgba(14, 14, 19, 0.88)` | Defined but currently unused (`style.css:15`) |
| `--hairline` / `--hairline-strong` | `rgba(255,255,255,0.09)` / `0.17` | 1 px dividers and borders (`style.css:16–17`) |
| `--ink` / `--ink-soft` / `--ink-muted` | `#f5f3ee` / `#cac5bc` / `#9b968c` | Primary, body, muted text (`style.css:18–20`) |
| `--accent` / `--accent-2` / `--accent-deep` | `#fbb65a` / `#ffd08a` / `#d98d2f` | Default warm amber track light (`style.css:23–25`) |
| `--accent-ink` | `#161006` | Dark text on amber (`site.js` switches to `#f7f4ee` when lum ≤ 0.36) |
| `--tone-direct` | `#7ed6a3` | Bit-Perfect pill (`style.css:33`) |
| `--tone-processing` | `var(--accent)` | Processing pill (`style.css:36`) |
| `--tone-lossy` | `#e28d8d` | Lossy pill (`style.css:39`) |
| `--tone-unverified` | `#b4afa6` | Unverified pill (`style.css:42`) |
| Demo `--dd-a` / `--dd-b` | `#69d6df` / `#3977a8` | Demo initial song accent, `#07090e` ground, `#1c1c1f` group (`demo.css:7–14, 162`) |

Verified WCAG 2.1 contrast: `--ink` on `--bg` `18.15:1`, `--ink-soft` on `--bg` `11.72:1`, `--ink-muted` on `--bg` `6.84:1` (`6.35:1` on `--surface`), `--accent` on `--bg` `11.44:1`, `--accent-ink` on `--accent` `10.75:1`, `--tone-direct` `11.53:1`, `--tone-lossy` `8.08:1`, `--tone-unverified` `9.22:1`, demo `#999fa9` on `#1c1c1f` `6.38:1`, `#05070b` on `#69d6df` `11.79:1`.

## Typography

Self-hosted in `website/fonts/fonts.css` (OFL): static `Inter` (`400`, `500`, `600`, `700`, `800`; 17.9–18.6 KB each) and variable `Geist Mono` (`100 900`; 19.9 KB). Total `website/fonts/`: 117.2 KB.

- **Body & headings:** `--font-sans` (`Inter` + system fallbacks), `line-height: 1.52`, `-0.032em` to `-0.04em` on display sizes.
- **Technical readouts:** `--font-mono` (`Geist Mono`) for status pills, counters, and step numbers. Use `font-variant-numeric: tabular-nums` on changing values so widths never shift.
- **Scale discipline (target for new pages):** Keep `Inter` alone where possible (`tabular-nums` replaces extra mono fonts). Cap body copy below the hero at 3 size steps, differentiate controls by weight and color, keep prose ≤ `65ch`, use sentence case, and avoid `< 13px` text above the fold.

## Layout & Spacing

Spacing follows a 4/8 px scale (`--s-1: 4px`, `--s-2: 8px`, `--s-3: 12px`, `--s-4: 16px`, `--s-5: 20px`, `--s-6: 24px`, `--s-8: 32px`, `--s-10: 40px`, `--s-12: 48px`, `--s-16: 64px`, `--s-20: 80px`, `--s-24: 96px`). Containers use `--max-w: 1220px` (`1340px` at `≥ 1680px`), `--max-narrow: 840px`, `--nav-h: 68px` (`112px` at `≤ 640px`), and `clamp(20px, 4vw, 44px)` side padding.

- **Breakpoints:** Desktop ≥ `960px` (2-column sticky showcase), tablet ≤ `959px` (stacked showcase, 2-column gallery), mobile ≤ `640px` (single column, wrapping header), wide ≥ `1680px`.
- **Rhythm:** Alternate `--bg` and `--bg-elevated` bands separated by 1 px `--hairline` rules. Give each section one job. Group lists with hairline rows (`.feature-ledger`, `.status-ledger`, `.limits-grid`), not nested card boxes.
- **Header:** Single line on desktop with stronger wordmark weight than nav links; clean frosted separation once scrolled.
- **Hero:** When a page uses a hero, avoid defaulting to a cramped 50/50 split with a bottom KPI strip. Give the headline room, keep supporting copy ≤ 25 words, and show one clear primary action.

## Shapes, Elevation & Glass

Radii (`style.css:60–66`): `--r-control: 10px`, `--r-group: 14px`, `--r-menu: 18px`, `--r-sheet: 24px`, `--r-screen: 28px`, `--r-device: 38px` (unused), `--r-pill: 999px`. Use concentric radii (`outer = inner + padding`).

- **Dark glass:** Use dark translucent fills (`--surface-glass`) with `backdrop-filter: blur(20px)` and a 1 px `--hairline` or `--hairline-strong` top/outer edge. Never stack two translucent layers over each other.
- **Legibility on glass:** Over bright or moving artwork, bump small label weight up one step (e.g. `500` instead of `400`) and keep sufficient luminance tint. Prefer soft diffused shadow (`0 28px 70px rgba(0, 0, 0, 0.5)`) over thick borders.
- **No-blur fallback:** Always keep an opaque/high-alpha dark fill (`rgba(10, 10, 14, 0.90)`) so controls stay crisp when `backdrop-filter` is unsupported or disabled.

## Motion, Depth & Parallax

CSS tokens (`style.css:79–85`): `--ease-spring: cubic-bezier(0.22, 1, 0.36, 1)`, `--ease-pop: cubic-bezier(0.34, 1.32, 0.64, 1)`, `--ease-exit: cubic-bezier(0.4, 0, 1, 1)`, `--t-fast: 140ms`, `--t-mid: 280ms`, `--t-slow: 560ms`, `--t-light: 720ms`. Demo (`demo.js`): numerical critically/tightly damped springs (`frequency 15–21`, `damping 0.78–0.88`), velocity handoff on drag release, rubber-band edge resistance (`0.55` factor), and 1:1 pointer tracking.

- **Carry-over feel:** Animate only `transform`, `opacity`, and `clip-path`. Never write `transition: all`. Press feedback scales to `0.97` immediately. Exits run faster than entrances. Reserve overshoot for flicks and toggles only.
- **Depth & parallax:** Keep depth subtle across at most 3 visual planes (ambient field, reactive wave canvas, pinned device stage). Drive scroll effects as a pure reversible function of scroll position (no one-shot yo-yo wipes). Disable pointer parallax on `pointer: coarse` and `prefers-reduced-motion: reduce`.
- **Keep real app screenshots honest:** Do not slice, bend, or float fake `<div>` mockups pretending to be real hardware captures. Reserve multi-plane parallax for decorative backgrounds or standalone editorial stories.
- **Reduced motion:** Honor `prefers-reduced-motion: reduce` in both CSS and JS, listening to live media-query changes (`demo.js` does; `site.js` should too). Keep short explanatory fades; drop slides, spins, waves, and bounce.

## What Carries Over from `DESIGN.md`

| Carries over to `website/` | Stays Android-only (omit from web) |
| :--- | :--- |
| Dark OLED obsidian palette + single reactive accent | Compose, `Hig*` Kotlin primitives, `AppUiShell` (`Daxx`/`Obby`) parity |
| Spring physics, velocity handoff, rubber-band overscroll | Android 13+ AGSL `RuntimeShader` and `RenderEffect` |
| Glass restraint, 1 px light edge, no stacked translucency | `DazzitAdaptive` window size classes and hardware keymaps |
| `Inter` + `tabular-nums`, sentence case, short labels | TalkBack semantics APIs and `LocalDeepPerformanceMode` |
| `44 px` min / `48 px` preferred touch targets | `rust-core/src/fidelity.rs` code (site mirrors its rules only) |
| Reduced motion, anti-slop (no card soup, no fake dots) | `480×640` Compose layout checks and APK build gates |
| Clean-room policy and honest fidelity badges | `HigTokens.kt` and `docs/HIG-AUDIT.md` file coupling |

## Components

- **Buttons:** `.btn-primary` (amber pill, 48 px min height, `scale(0.97)` active) and `.btn-secondary` (transparent, `--hairline-strong`). One primary CTA per section. Use tabs, switches, or segmented controls for choosing modes instead of button clusters.
- **Switches & tabs:** `.switch-btn` (`role="switch"`, 54×44 px hit area, tactile thumb), `.chapter-bar` (`role="tablist"` with matching `role="tabpanel"`).
- **Ledgers & FAQ:** Hairline-divided rows with zero nested borders. FAQ uses native `<details>` enhanced with interruptible WAAPI height transitions.
- **Gallery & lightbox:** Real screenshots with WebP `<picture>` + PNG fallback, captions naming device and version, FLIP open/close, keyboard arrows + `Escape`, pointer drag-down dismiss.

## Current Inconsistencies Found

Measured directly across `website/` on 2027-01-02 (fix later, not edited here):

1. **8 unused `:root` tokens** in `style.css`: `--accent-border`, `--accent-deep`, `--accent-soft`, `--ease-exit`, `--r-device`, `--s-20`, `--s-24`, `--surface-glass-strong`.
2. **Hardcoded radii vs tokens:** `.device-frame` uses `border-radius: 34px` while `--r-device` is `38px` (`style.css:65,581`); `.device-switch` and its buttons use `99px` instead of `--r-pill` (`style.css:681,687`).
3. **Font weight mismatch:** `style.css` uses `font-weight: 650` (lines `161, 309, 340, 1883`), yet `fonts/fonts.css` ships static `Inter` weights `400, 500, 600, 700, 800` only (browsers snap `650` unpredictably).
4. **Hardcoded surfaces:** `.chapter-bar` (`rgba(9, 9, 13, 0.94)`), `.sound-readout` (`rgba(18, 18, 23, 0.84)`), `.download-panel` (`rgba(18, 18, 23, 0.82)`), and `.site-footer` (`#050507`) bypass `--surface*` and `--bg`.
5. **Glass drift & missing `@supports`:** `.site-header` uses `blur(20px) saturate(1.25)` while `.chapter-bar` uses `blur(20px)` without saturate; no `@supports not (backdrop-filter: blur(1px))` fallback.
6. **Split hero & decorative numbering:** `index.html` keeps a 2-column hero with a 4-item `.hero-facts` strip (`0.72rem` uppercase) and `01`–`05` `.story-index` prefixes (contrast with `gemini-frontend-design` restraint).
7. **Em-dashes in titles/copy:** `<title>` on all 5 HTML pages, `download.html:76`, and `demo/demo.js` (`data-byline`, info dialog) use `—`.
8. **Separate demo token system:** `demo/demo.css` defines `--dd-a`, `--dd-b`, `#07090e`, `#1c1c1f`, and uses `color-mix()` / `container-type: inline-size` with no fallback for older Android WebViews.
9. **Accessibility gaps:** `.story-chapter` articles lack `role="tabpanel"` and `aria-labelledby` (despite `role="tab"` triggers); `#lightbox` has no `Tab` focus trap; `site.js` reads `prefers-reduced-motion` once instead of listening for live changes.
10. **Lightbox & payload:** `data-full` loads heavy `.png` files (65–166 KB each, ~594 KB total) instead of `.webp` (~21–36 KB each).

## Modern CSS With Fallbacks

| Feature | Current / Optional Use | Fallback |
| :--- | :--- | :--- |
| `backdrop-filter` | Sticky header, chapter bar, lightbox | `@supports not` raising fill to `rgba(10,10,14,0.92)` |
| `color-mix()` | `demo/demo.css` glass & tint surfaces | Pre-declare plain hex/rgba right before `color-mix()` |
| `container-type` | `demo/demo.css` `.dd-dap` hardware ratio | Static percentage sizing inside default wrapper |
| `100dvh` | `demo/demo.css` standalone height | Declare `100vh` immediately before `100dvh` |
| `text-wrap: balance` | `.wheel-gallery h2` | Ignored safely by older engines |
| `animation-timeline` | Optional future scroll reveals | Keep `IntersectionObserver` / rAF fallback |
| View Transitions | Optional future page swaps | Standard navigation; skip under reduced motion |

## Performance Budget (Weak Phones)

Current measured totals: `website/fonts/` **117.2 KB**, `website/assets/surfans/` **103.8 KB**, `website/demo/` **112.9 KB**, `website/assets/img/` **752.9 KB** (mostly PNG backups; WebP set is ~136 KB).

- **Targets:** ≤ 350 KB critical first load (HTML, CSS, core JS, Inter 400/600/700, LCP WebP). ≤ 80 KB gzipped JS before dynamic demo import. Defer `demo.js` so initial paint shows real `deck.webp`.
- **Images:** WebP primary (AVIF optional later), PNG only for `og:image`, favicons, and strict fallbacks. Always set `width`, `height`, `fetchpriority="high"` on LCP image, and `loading="lazy"` below the fold.
- **Canvas & animations:** Cap `wave.js` DPR at `1.5`, throttle to ~30 fps (`32ms`), pause on off-screen (`IntersectionObserver`) and hidden tabs (`visibilitychange`). Clear `will-change` and `filter: none` once animations settle.
- **Fonts:** Consider replacing 5 static Inter files (92 KB) with one subsetted variable `Inter` WOFF2 if total weight drops; drop unused weights (e.g. `800` on main site).

## Accessibility Checklist

- **Structure:** One `<h1>` per page, sequential headings (`h1` → `h2` → `h3`), landmarks (`header`, `nav`, `main`, `footer`), skip link first in Tab order.
- **Reading order:** Verify DOM order matches visual order at every breakpoint (watch CSS `order:` swaps on `≤ 959px` and `≤ 640px` in `style.css`).
- **Names & alt text:** Descriptive `alt` on screenshots (device + real status); `alt=""` on decorative icons; `aria-label` on icon buttons.
- **ARIA widgets:** Match `role="tab"` with `role="tabpanel"`, `aria-labelledby`, and Left/Right arrow keys. Announce dynamic track and fidelity changes with `aria-live="polite"`.
- **Focus:** Visible `2px` `--accent` `:focus-visible` outline. Trap `Tab`/`Shift+Tab` inside `#lightbox` and demo dialogs; restore focus to trigger on close.
- **Targets & contrast:** ≥ `44×44 px` minimum (`48 px` preferred) on every control. WCAG AA `4.5:1` body, `3:1` large display. Test `200%` zoom, keyboard-only, no-JS, and live `prefers-reduced-motion`.

## Image & Promo Video Guidance

- **App screenshots:** Capture directly from real hardware (`Legion Y700`, `Galaxy A04`, `Surfans F20 Pro+`), export WebP + PNG fallback, and caption device and version accurately. Never generate fake app UI with AI.
- **Non-app editorial art (if ever approved):** Write natural sentences stating subject, setting, framing, lighting, and open copy space. Keep palettes aligned to `#070709` + warm amber or track hues. For iterative edits, target one unambiguous element by position and end with a "keep everything else unchanged" clause; draft at 1K before upscaling. Avoid watermarks, logos, and baked-in UI text.
- **Promo video (optional, not adopted):** If the owner later approves video tooling (e.g. Remotion), cut short 15–30 s clips using real screen recordings only, add readable burned-in captions, keep safe margins, pair with real audio context (never fake bit-perfect claims), and ship a static WebP poster + `prefers-reduced-motion` fallback.

## Prompt Template for a New Page

```markdown
Build [page name] for Dazz It! (static HTML/CSS/ES module under website/, no build step, strict CSP `default-src 'self'`).
- Design system: follow docs/WEB-DESIGN.md (`--bg: #070709`, `--bg-elevated: #0d0d11`, `--ink: #f5f3ee`, `--accent: #fbb65a`, `Inter`, `--r-*`, `--s-*`, `--ease-spring`).
- Structure: 1. Sticky single-line header  2. Direct `<h1>` + concise lead (≤ 25 words) + one primary CTA  3. [sections, hairline ledgers, no nested card soup]  4. Footer with PolyForm notice.
- Copy & honesty: sentence case, zero `/` or bullets/middle dots as dividers, zero em-dashes, real screenshots only, never claim Bit-Perfect for YouTube/mixed/resampled/unverified audio, no untested hardware claims.
- Accessibility & motion: `44px` min targets, AA contrast, `transform`/`opacity` only, live `prefers-reduced-motion` support, no-JS readable.
- Delivery: do NOT publish or run builds without owner approval; inspect desktop (`1440×900`) and mobile (`390×844`) views.
```

## Pre-Publish Checklist

- [ ] Owner explicitly replied "publish" for this exact commit.
- [ ] Version tag, APK filenames (`DazzIt.-v<ver>-armv8/armv7-Android8+.apk`), and release notes match the real GitHub Release.
- [ ] Zero `/` or bullets or middle dots as visible dividers; zero invented hardware, MQA/Dolby, or Bit-Perfect claims.
- [ ] Demo matches current app behavior and labels audio `SYNTH`.
- [ ] All screenshots are real captures with WebP primary, accurate device/version alt text, and lightbox tested with mouse, touch, and keyboard.
- [ ] CSP header intact; zero inline scripts/styles, third-party fonts, trackers, or secrets.
- [ ] Checked at `1440×900`, `1366×768`, `390×844`, keyboard-only, no-JS, and `prefers-reduced-motion: reduce`.
- [ ] Initial load within weak-phone budget; console free of errors and broken links.

## Sources

Reference material only (nothing installed, executed, or copied; rewritten in our own words).

| # | Source | License | Status | Used / Skipped & Why |
| :--- | :--- | :--- | :--- | :--- |
| 1 | [gemini-frontend-design](https://github.com/google-gemini/demolab/tree/main/skills/gemini-frontend-design) | Apache-2.0 | Reference | Used: 3-size body discipline, anti-clutter, hero options, copy/transition rules. Skipped: web image generation instructions. |
| 2 | [nano-banana-parallax](https://github.com/google-gemini/demolab/tree/main/skills/nano-banana-parallax) | Apache-2.0 | Reference | Used: reversible scroll depth, edge-clamp/culling, pointer-parallax disable, contrast QA ideas. Skipped: 4K AI scene pipeline & Playwright scripts. |
| 3 | [enhance-prompt](https://github.com/google-labs-code/stitch-skills/tree/main/plugins/stitch-utilities/skills/enhance-prompt) | Apache-2.0 | Reference | Used: prompt template structure (platform, tokens, numbered sections). Skipped: Stitch MCP handoff. |
| 4 | [design.md](https://github.com/google-labs-code/design.md) | Apache-2.0 | Reference | Used: YAML front matter + ordered prose section layout. Skipped: `@google/design.md` CLI/linter. |
| 5 | [atmospheric-glass](https://github.com/google-labs-code/design.md/tree/main/examples/atmospheric-glass) | Apache-2.0 | Reference | Used: label weight bump on glass, 1 px light edge, soft shadows. Skipped: purple/blue/pink palette and CSS blur values. |
| 6 | [extract-design-md](https://github.com/google-labs-code/stitch-skills/tree/main/plugins/stitch-design/skills/extract-design-md) | Apache-2.0 | Reference | Used: source-first extraction checklist (tokens, typography, layout, deduplication). Skipped: live Puppeteer script & Stitch export. |
| 7 | [modern-web-guidance](https://github.com/GoogleChrome/modern-web-guidance) | Apache-2.0 (code); CC BY 4.0 (guides) | Reference | Used: progressive enhancement, Baseline-aware fallbacks, lightweight custom fallbacks. Skipped: CLI & Node 22 tooling. |
| 8 | [a11y-debugging](https://github.com/ChromeDevTools/chrome-devtools-mcp/tree/main/skills/a11y-debugging) | BSD-3-Clause | Reference | Used: a11y tree vs DOM, heading/reading order, focus trap, tap target, contrast checks. Skipped: MCP server commands. |
| 9 | [chrome-devtools-mcp](https://github.com/ChromeDevTools/chrome-devtools-mcp) | BSD-3-Clause | **Needs owner approval** | Optional browser/trace/Lighthouse automation (install + usage telemetry opt-out). Not adopted. |
| 10 | [Ultimate Nano Banana prompting guide](https://cloud.google.com/blog/products/ai-machine-learning/ultimate-prompting-guide-for-nano-banana) | Blog (no repo license stated) | Reference | Used: natural-sentence image prompts, keep clause, target by position, draft-then-upscale. Skipped: AI-generated app UIs. |
| 11 | [gemini-api-cli](https://github.com/google-gemini/gemini-api-cli) | Apache-2.0 (code); CC BY 4.0 (other) | **Needs owner approval** | Optional media/analysis CLI (install + paid API key for default models). Not adopted. |
| 12 | [Remotion AI skills](https://www.remotion.dev/docs/ai/skills) (`remotion-dev/skills`) | Remotion License (free for individuals/small companies; paid for larger for-profits) | **Needs owner approval** | Optional programmatic promo video tooling (install + license review). Not adopted. |

## Suggested Website Improvements (Suggestions Only)

1. **Serve WebP in `#lightbox` and trim unused PNG weight:** Switch `data-full` to WebP (keep PNG only for `og:image`/favicons), cutting gallery zoom downloads by ~70–80%.
2. **Fix keyboard & ARIA parity:** Add `role="tabpanel"` + `aria-labelledby` to `.story-chapter`, arrow-key navigation in `.chapter-bar`, a `Tab` focus trap in `#lightbox`, and a live `prefers-reduced-motion` listener in `site.js`.
3. **Add modern CSS fallbacks:** Add `@supports not (backdrop-filter: blur(1px))` opaque fills in `style.css`, hex fallbacks before `color-mix()` and `100vh` before `100dvh` in `demo/demo.css`, and verify DOM vs visual `order:` on mobile.
4. **Clean up token & font drift:** Replace `font-weight: 650` with `600`/`700`, use `--r-device` and `--r-pill`, replace hardcoded rgba/hex surfaces with `:root` vars, and prune unused `:root` tokens.
5. **Tighten hero, em-dashes & copy polish:** Consider removing `01`–`05` prefixes and em-dashes in `<title>` / `download.html` / `demo.js`, and unifying `--surface-glass` blur/saturate across sticky chrome.
6. **Optional future font trim:** Test a single subsetted variable `Inter` WOFF2 vs the 5 static files (92 KB) if it reduces initial transfer size without breaking CSP or offline rendering.
