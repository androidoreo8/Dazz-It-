# Reusable Multi-Model Code Review Benchmark Prompt

Use this prompt whenever restarting the independent code review showdown (e.g., testing **Claude Opus 5.6**, **Claude Sonnet 5.6**, **Codex Astra (Medium/High)**, **Gemini Neon (High)**, **Gemini Helium (High)**, and **OpenCode Muse Ember 1.1 Free (High)** against a future Dazz It! branch state).

> **Note:** Each fresh run evaluates whatever diff is currently under review. Do not compare raw pass/fail counts directly across different commits without noting commit hash, diff size, and file count.

---

## Copy-Paste Review Prompt Template

```text
Perform an independent code review of the target Kotlin/Rust changes in `/home/t3/Dazz-It-` (run `git diff -- <target paths>` to inspect all modified files).

Do NOT edit any files — review only and return concrete, prioritized findings (or "LGTM, no blocking issues").

Review checklist:
1. Cross-file contracts & compilation: Verify every new/changed symbol, import, visibility modifier, constructor signature, and UniFFI fallback method matches across all callers and unit tests.
2. Trace beyond diff hunks: Whenever a diff changes a surface/background color, theme check, state flag, or helper contract, explicitly follow the called composables, constants, and downstream consumers outside the diff hunk (e.g., text colors inside a recolored container).
3. Performance & zero-lag guarantees: Check for per-frame allocations, live blur/capture loops, unnecessary recomposition on drag/scroll, shader leaks, and heavy work on weak DAPs (Surfans F20 Pro+).
4. Compatibility, fallbacks & protected boundaries: Check API-level guards, weak-chip/reduced-motion/deep-perf fallbacks, Daxx & Obby shell parity, existing tests preserved, and confirm `rust-core/src/fidelity.rs`, `OutputStatus` truth rules, and protected player decks are untouched unless explicitly requested.

Return concise findings with exact `file:line` references and label each as **Blocking**, **Polish**, or **Non-issue**. Note clearly what was verified (compiled/tested/static) vs assumed.
```

---

## Planned Re-Run Roster

- **Claude Opus 5.6** (`high`)
- **Claude Sonnet 5.6** (`high`)
- **Codex Astra** (`medium` & `high`)
- **Gemini Neon** (`high`)
- **Gemini Helium** (`high`)
- **OpenCode Muse Ember 1.1 Free** (`high`) *(optional bonus free cross-check)*

---

## Required Metrics & Report Structure

Collect identically for every model into one `.md` report with separate appendix pages:

1. **Quantitative table:** Provider, Model, Reasoning, Start → End UTC timestamps, Elapsed seconds, Output words/chars, Tool calls (shell / read / grep / failed), Token counts (when exposed), Blocking bugs caught, Valid polish catches, Unique catches, Missed/inaccurate claims.
2. **Findings cross-matrix:** Every finding mapped to which models caught it and whether it was fixed.
3. **Search style & ASCII pathfinding maps:** Chronological trace of each reviewer's exact tool hops showing where catches (or early-stop misses) happened.
4. **Appendix Pages A–N:** Separate page per reviewer containing metadata header, complete chronological tool-call log, and verbatim final review output.
5. **Machine-reproducible tail page:** Base commit SHA, prompt SHA-256, reviewed file list, CSV block, and JSON block.

---

## Baseline Reference (2026-12-29, Base Commit `9831366`)

Prior 7-way benchmark saved in the session artifact `review-benchmark-7-models.md` (`/sdcard/Download/review-benchmark-7-models.md`, 104,496 bytes):
- **Codex Astra (`high`):** A+ (95) — 128.4 s, 12 calls, caught blocking bug + live AndroidX Material3 source verification.
- **Gemini Neon (`high`):** A+ (94) — 318.0 s, 40 calls, caught blocking bug + 3 exclusive deep catches (`@RequiresApi(33)`, rim z-order, AGSL rim dimming).
- **Codex Astra (`medium`):** A (92) — 52.0 s, 8 calls, fastest blocking catch & highest signal-to-noise.
- **Muse Ember 1.1 Free (`high`):** B+ (82) — 427.6 s, 45 calls, best free model (`compileDebugKotlin` + `javap` bytecode check + conditional `remember` slot catch).
- **Gemini Helium (`high`):** B (78) — 103.0 s, 30 calls, missed blocking bug (stopped reading early).
- **Claude Opus 5.5 (`high`):** C+ (71) — 231.9 s, 17 calls, missed blocking bug & duplicate clip.
- **DeepSeek V4.1 Flash Free (`max`):** C (68) — 491.9 s, 74 calls, missed blocking bug + spent ~3 min polling unrelated Gradle logs.
