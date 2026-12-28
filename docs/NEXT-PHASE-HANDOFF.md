# Next Phase Backlog (Post-Testing Handoff)

## Test build 147 — unfinished or unverified

- MixxIt!: verify real AAC/Opus and local transitions, manual Next, beat timing, tempo tails, offline switching during a blend, DAC relock and fallback. Confirm which deck operations remain on Android before claiming full Rust ownership.
- Spotify: test remote reorder, removal and additions on a disposable writable playlist; check refresh, restart and failed download recovery. Duplicate or unverifiable rows are blocked. Failed retries are session-only.
- Local mode: check for network requests after switching, including quiz, radio, sync and prefetch. Verify downloaded songs still play.
- Visuals: finish reviewing the interrupted Pipeline, spectrogram and lyrics edits. Measure popup FPS, test manual scrolling and portrait artwork on hardware.
- P1 integration remains: lockscreen, per-DAC preferences, full release dates, automatic media discovery, notification actions/Speed Dial, spectrum layout and Subsonic/Navidrome browsing.

Queued after owner finishes real-device testing on phone, tablet, and Surfans F20 Pro Plus (`v1.0.14-nightly.6`).
Merges the `dabestakoh/ReChord` issue backlog and the Flick/ReChord gap review (formerly `docs/PLAYER-GAP-REVIEW.md`).
Keep this list clean and concise so either Gemini Helium or Astra 6.3 can pick up any slice immediately.

## Rules Before Starting
- **Budget & Orchestration (Current Run):** Do **everything** you can within the **100% 5-hour limit** (with **31% weekly limit** remaining). You may orchestrate if needed. **AGY is unavailable due to limits** — **only DeepSeek Free MAX (singular agent)** is available.
- Do **not** start any item until owner finishes current-device testing and gives the go-ahead.
- One writer per file; keep `rust-core/src/fidelity.rs` untouched as the sole `OutputStatus` authority.
- Use `DESIGN.md` (including Section 7 Anti-Slop Checklist) + `apple-design` for any UI slice.
- Use Gemini Helium (High) for implementation and Neon (High) / Astra (Medium) for pre-release review. No paid DeepSeek.

## Queued Features (Deduplicated & Reranked)

| Priority | Feature | Source | Notes |
| --- | --- | --- | --- |
| P0 | **`MixxIt!` Dual-Deck Rust Mixer & Bit-Perfect Fidelity Spec (`rust-core/src/automix.rs`)** | Owner | **First task.** Integrate with `MixxIt!` (see detailed section below): `AutoMixRateMismatchPolicy` (`SEAMLESS_RESAMPLE` default vs `STRICT_NATIVE_RELOCK`), lock-free Rust dual-deck state machine (`SoloBitPerfect` → `PreCueing` → `Crossfading` → `PostMixHandoff`), honest `rust-core/src/fidelity.rs` status transitions, UniFFI `AutoMixPhase`, and `LowEndChipsetProfile` default OFF on weak DAPs. |
| P0 | **`MixxIt!` WSOLA v2 (stateful tempo lock) + 4/8-bar phrase snapping** | Owner | Replace removed per-buffer WSOLA with a **stateful cross-buffer** pitch-preserving time-stretcher (zero clicks/flutter) and snap `mixStartMs` to **4- or 8-bar** musical phrase boundaries (not just nearest single beat) so transitions genuinely beat-lock like `122 → 128 BPM`. |
| P0 | **Optimize all Liquid Glass popup windows (fix 15–30 fps jank)** | Owner | **Second place** (after `MixxIt!` upgrades). Pressing popups with Liquid Glass (e.g., **Pipeline** window) drops to 15–30 fps. Profile & eliminate redundant blur/recomposition/shader passes, cache layers where static, and complete any Liquid Glass UI fixes & upgrades **before** starting Lockscreen UI. |
| P1 | **Fullscreen lockscreen player** | Owner | Opt-in toggle (`setShowWhenLocked` / `setTurnScreenOn`), playback controls only (no settings access without unlock), great for DAPs. *(Keep moving one place further down whenever a new item is added ahead of it.)* |
| P1 | **USB preferences per DAC** | Gap review | Direct USB, pipeline reporting, and app volume exist, but no saved direct mode or optional software-volume override per DAC. Test reconnect levels and fallback explanations before claiming parity. |
| P1 | **Sort library & albums by full release date** | #92 / Gap review | Replace year-only sorting with full release date while preserving existing sort options. |
| P1 | **Library indexing improvements** | Gap review | Artist splitting in lyrics does not give every credited artist a library entry. Quick, forced, and scheduled scans exist, but no immediate discovery on media changes. |
| P1 | **Notification "Add to Playlist" + Speed Dial** | #117 | Keep actions compact for Android 8+ notification limits. |
| P1 | **Graphic spectrum visualizer Now Playing layout** | #141 | Respect `LocalDeepPerformanceMode`; reuse live telemetry bus. |
| P1 | **Subsonic / OpenSubsonic API (Navidrome, etc.)** | #62 | Add as clean, opt-in remote library source. |
| P2 | **Album file editing** | Gap review | Currently uses local overrides. Missing: writing shared fields across files while preserving mixed values, album artist and disc handling, and embedding covers in OGG, Opus, M4B, ALAC, and M4A (writer currently covers MP3, FLAC, and WAV). |
| P2 | **Unified playlist link import** | Gap review | File import and signed-in Spotify / YouTube Music sync exist, but no unified paste flow for private Spotify, Apple Music, Qobuz, Deezer, and YouTube Music with destination selection, loose matching, and copyable misses. |
| P2 | **Extra playlist organization / sorting controls** | #151 | Sort by title, artist, added date, release date, duration. |
| P2 | **Full Qobuz artist & album browsing** | #132 | Only via existing addon/relay architecture (clean-room). |
| P2 | **DLNA / UPnP casting support** | #122 | Keep fidelity labels honest (`Lossy` / `Network`, never Bit-Perfect unless verified). |
| P2 | **Google Cast for local music files (WiiM Pro, etc.)** | #60 | Local HTTP bridge; respect network/privacy rules. |
| P2 | **Built-in Secure DNS (DoH) option** | #85 | Opt-in toggle inside Network/Advanced settings. |
| P2 | **Side-by-side nightly install, Japanese UI & lyric posters** | Gap review | Separate nightly package/install alongside stable, Japanese interface localization, and interactive lyric posters. |
| P3 | **Android TV layout / remote navigation** | #72 / Gap review | First P3 item after P1 & P2; TV preview, focus rings, and D-pad navigation. |
| P3 | **Android 7.0 compatibility** | #79 | Currently `minSdk = 26`; weigh dependency impact before lowering. |
| P3 | **Native Telegram streaming integration** | #89 | Large scope; evaluate auth/privacy/rate-limit impact first. |
| P3 | **Specialist DSD playback (DST, DSD1024/DSD2048)** | Gap review | DST is unsupported. Rate labels exist through DSD512, with no verified DSD1024 or DSD2048 playback. |
| P3 | **iOS app feasibility (optional / paused)** | #97 | Last priority; no Apple devices right now. Evaluate Rust core (`dazzit-core`) reuse only if revisited. |

## Also Queued (Known Leftovers)
- Dazzle minilyrics tap-to-expand to full lyrics + romanization/translation toggle sync.
- Optional persistence (DataStore) for `PerTrackLyricOffsetStore` (currently in-memory per session).
- **UI animations from `cuedesign.space` & `uispace.dev`** (and optional native synthesized UI sounds inspired by `sounds.cuedesign.space`, muted during Bit-Perfect playback): recreate any applicable motion/micro-interactions natively in Jetpack Compose using `HigMotion.kt` / `DazzitMotion.kt` (no web code).
- **Lacquer visuals (split into existing variants):**
  - **Library — "Flow" (renamed from Cover Flow):** Add **Discs Flow** variant under **Flow** (dark & light mode, ignore bottom half; rotating/angled colored vinyl discs with album label + floor reflection; **opaque** disc variant as default, translucent option available).
  - **Vinyl Turntable (both variants):** Add **Translucent** (colored tinted vinyl, Lacquer-style grooved translucent disc) as a new record finish for both Vinyl Turntable variants (keep our existing Edge Deck bottom controls).
- **Home-screen widgets:** Upgrade, polish, and add new home-screen widgets (modern layouts, artwork, dark/light & translucent styles, reliable playback controls).
- `STATUS.md` archive already lives at `docs/STATUS-ARCHIVE.md` — keep `STATUS.md` lean.

## Existing Overlap (Already in Dazz It!)
Hinged top-loading CD and tray players, adaptive layouts, multiple lyric sources, word timing, spectrogram, ABX, and listening recaps already have counterparts. Offline stream downloads and Performance Mode exist. Network-share downloads and dedicated battery-saving behavior need separate checks. Removing a TIDAL source adds no capability.

## Verify on Hardware (Current Testing Scope)
- Queue restore after process death with USB attached
- Volume after DAC reconnect
- Focus loss and screen-off recovery
- Seamless lossless format changes and accurate output reporting
- List positions after back navigation
- First-open menu latency and skin picker frame times

## Liquid Glass & Expressive Spring Physics (API 33+ AGSL + Compose)

### Optical Refraction Shader (`Build.VERSION.SDK_INT >= 33` & `!LowEndChipsetProfile.isLowEnd`)
- Back `Modifier.liquidGlass(...)` / `Modifier.higLiquidGlass(...)` with `RenderEffect.createRuntimeShaderEffect` (AGSL) — never a flat uniform blur alone.
- **SDF Edge Bending:** Compute rounded-box / capsule SDF (`sdRoundBox`) in normalized pixel coordinates. Within `rimWidth = 14.dp`, displace backdrop sampling UVs along the inward surface normal (`normalize(vec2(dFdx(sdf), dFdy(sdf)))`) using a smooth cubic falloff (`smoothstep`) so background colors visibly bend/refract into the glass edge.
- **Chromatic Dispersion:** Apply subtle `±1.5px` UV offset between R and B channels strictly inside the outermost `4.dp` refraction rim.
- **Specular Rim & Depth:** Directional rim highlight driven by `dot(sdfNormal, virtualTopLeftLight)` modulated by swipe velocity/tilt uniform `(vx, vy)`, plus `0.5.dp` inner shadow and `12%–18%` adaptive luminance tint for WCAG contrast over bright album art.
- **Fallback (API < 33 or weak DAPs):** Lightweight translucent surface + directional gradient border with zero runtime shader overhead.

### Velocity-Coupled Squash & Stretch Wiring
- Track drag delta and velocity via `VelocityTracker`.
- During drag / overscroll, apply non-uniform `graphicsLayer` deformation anchored to the drag origin (`TransformOrigin`): stretch up to `1.06f` along the swipe axis, compress perpendicular axis to `0.97f`.
- On release, animate `translation`, `scaleX`, and `scaleY` independently back to `1.0f` using `spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)`.
- Feed current drag velocity `(vx, vy)` into the AGSL shader's light-angle uniform so the specular rim shimmer sweeps across the edge as the panel bounces.

### Open-Source References
- **`Kyant0/AndroidLiquidGlass`** (Apache-2.0): Jetpack Compose reference for Apple-style SDF refraction, chromatic dispersion, and spring-deforming liquid glass capsules on Android 13+.
- **`compose-cupertino`** (MIT): Reference for iOS-style rubber-band overscroll and spring physics curves in Compose.

## Dual-Deck Smart `MixxIt!` Spec (Local + Streaming & Bit-Perfect Handoff)

### 1. Core Pipeline & Source-Aware Pre-Cueing (`rust-core/src/automix.rs`)
Lock-free dual-deck ring buffer around Symphonia supporting **both local files and HTTP streams**:
- **Local Files (`FLAC`, `WAV`, `ALAC`, `MP3`, `OGG`, `MP4`):**
  - Fast background Symphonia packet-seek scan (`< 50ms`) over first 25s (intro) and last 30s (outro) on a worker thread.
  - Extract RMS energy envelope, onset flux (BPM/beat grid), and digital silence trim points (`trim_start_ms`, `trim_end_ms`).
  - **SQLite Cue Cache:** Persist `(intro_cue_ms, outro_cue_ms, trim_start_ms, trim_end_ms, bpm)` keyed by `(source_uri, last_modified)` for `0ms` repeat plays.
- **Online / HTTP Streams:**
  - **Early Progressive Pre-Fetch (`T - 35s` or `75%` progress):** Buffer Track B's stream early so intro packets are ready before Track A's outro.
  - **Incremental Chunk Analysis:** Feed first `~512 KB` of incoming stream packets into Symphonia as bytes arrive to compute `intro_cue_ms` without waiting for full download.
  - **Network Fallback Guarantee:** If slow network prevents cue analysis completing before `outro_cue_ms`, fall back to a clean **4-second equal-power crossfade**.
- **Manual "Skip / Next" Micro-Mix:**
  - Tapping Next mid-track with `MixxIt!` enabled triggers an immediate `< 20ms` emergency micro-fade (`1.5s–2.5s` equal-power curve) into Track B's cached/buffered `intro_cue_ms`.

### 2. Equal-Power Mixing & Bit-Perfect Fidelity Policy (`rust-core/src/fidelity.rs`)
- **DSP Crossfade Math:** Equal-power curve (`gain_a = cos(t * PI/2)`, `gain_b = sin(t * PI/2)`) + optional **120 Hz high-pass bass-swap** on outgoing deck. Switch `OutputStatus` to `Processing` (`AutoMixing`) while summed.
- **`AutoMixRateMismatchPolicy` (Settings → Audio & Output → `MixxIt!`):**
  - `SEAMLESS_RESAMPLE` (**Default**): Keep USB DAC locked at Track A's clock rate, resample Track B in Rust (`rubato`), keep `OutputStatus::Processing` until natural boundary or manual seek triggers native clock relock.
  - `STRICT_NATIVE_RELOCK` (**Audiophile Toggle**): When sample rate or DSD/PCM format differs on an exclusive hardware sink, skip crossfade, perform clean USB endpoint teardown + hardware clock relock at `0:00`, and resume `OutputStatus::BitPerfect` immediately.
  - **Same-Rate Handoff (`44.1 kHz → 44.1 kHz`):** Drop Deck A once `gain_a == 0.0`, bypass mixer math at `gain_b = 1.0`, and return `OutputStatus` directly to `Bit-Perfect`.

### 3. UI Readiness Pill & Scrubber Feedback (Jetpack Compose + UniFFI)
Expose `AutoMixState` over UniFFI to Now Playing:
- **Live Status Pill (reuse the app's existing notification pill — do NOT build a brand-new pill component):**
  - `Buffering Mix...` / `Analyzing Mix...`
  - `Mix Ready • -0:14`
  - `AutoMixing`
  - `Mix Skipped (Native Rate)` (briefly when `STRICT_NATIVE_RELOCK` bypasses a rate mismatch)
- **Progress Scrubber Tick:** Subtle vertical tick mark on the Now Playing seekbar at `outro_cue_ms`.
- **Hardware Guardrail:** Default `MixxIt!` to `OFF` when `LowEndChipsetProfile.isLowEnd` is true (e.g., Surfans F20 Pro+).

*Note: another app fixing these issues does not establish that Dazz It! has them.*
