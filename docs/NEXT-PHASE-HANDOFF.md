# Next Phase Backlog (Post-Testing Handoff)

## Parked ideas (owner reminder, 2027-01-02)

Nothing here blocks P2, P2.5 or the beta, and none of it starts without the owner saying so. Check the code and recover the full spec first. This list wins where the older table below differs.

| Idea | In the app today | Still parked |
|---|---|---|
| Dazz Draw / mixtape | Local Draw with saved and liked filters (P2.5 device check open) | Online, mixed and peer pulls; the discovery library view; 10-song mixtape with artwork, title and tracklist; keep or reroll single songs; saved tapes; optional cassette vending reveal of our own design. Never paid pulls or fake scarcity |
| Dazz Me | Release QR, playlist references, appearance, EQ and DACIt codes, local quiz codes, stats totals (P2.5 device check open) | Song, album and playlist files; Listening Pressing and rare Draw cards; opt-in peer pulls; Dazz Off lobby; layout and settings presets; verified APK; Widdit joining with host approval; challenges; Lyric Posters; selective backup |
| Dazz Off online | Offline rules and scoring tests | Servers, matchmaking and verified scoring |
| Mixxit+ (Stem Mixer) | Plan only, after P2.5 and the beta | On-device vocals, drums, bass and other; licensed model of comparable quality; cache, solo, mute, A/B, levels per song; slow-device safeguards; no competitor code |
| Rolling cover drum | None | A variation of the Default player, for the phase that adds new player looks: covers sit on a drum, and each one tilts back and dims as it rolls away from the middle (owner, 2027-01-02) |
| Star rating | 1 to 5 stars in the song menu | Long-press Play, quarter stars and the reveal; after the beta. Not the same as the intro line rarity, which is in |
| Google Cast | Local files and server songs, in code | YouTube songs |
| Dazzhhh, Dynamic NC, Dazzmosphere, device and profile sync | Plans only. Sync reuses secure pairing (`DEVICE-SYNC-PLAN.md`) | All of it |
| Remaining audio, hardware and Rust moves | See `RUST-AUDIT.md` | The four approved Rust moves belong to the beta-ready build |
| P3 platforms | None | Android TV first, then older Android, then iOS and desktop |
| Telegram streaming, specialist DSD | None beyond today's DSD output | Separate optional evaluation |

**Where things stand (28 Dec 2026):** build 148 is the last nightly with new features. After it only fixes go in. `v2.0.0-beta.1` follows about a week of trouble-free daily use by the owner, and stable follows a couple of weeks of beta use by others. What was built, and its limits, is in [AUDIT.md](AUDIT.md).

Owner decisions, 2027-01-02. Order after the beta: 1) Dazz Draw and Mixtape library views on one draw system; 2) device and profile sync; 3) Mixxit+, then word-timed lyrics and the optional dazu! "Stem maps" mode (approved for the list); 4) Dazzmosphere, then Dazzhhh (the same feature as Dynamic NC); 5) online Dazz Off, on the leaderboard server (`leaderboard-worker`) if possible.

## Check on hardware first

- MixxIt!: real AAC / Opus and local transitions, manual Next, beat timing, tempo tails, going offline during a blend, DAC relock.
- Spotify: reorder, remove and add on a throwaway writable playlist, then refresh and restart.
- Tag editor: the Android permission windows, a whole album, SD card files, rename from tags.
- Casting: pause, seek, next song, volume keys with the screen off, losing Wi-Fi.
- USB: Direct USB with app volume on and off, unplug and reconnect.
- Smoothness: popups with liquid glass, navigation lens, 3D wall fast swipes, 3D wall to dazu!.
- Local mode: no network requests after switching.

## Rules
- One writer per file. `rust-core/src/fidelity.rs` alone decides `OutputStatus`.
- Use `DESIGN.md` (including the Section 7 checklist) and `apple-design` for UI work.
- Owner decisions: no song recognition by sound, no other languages yet, no side-by-side nightly app, no iOS.

## Later

| Priority | Feature | Notes |
| --- | --- | --- |
| P3 | Android TV layout and remote navigation | Focus rings and D-pad |
| P3 | Android 7.0 | `minSdk` is 26. Weigh dependencies first |
| P3 | Telegram streaming | Privacy and rate limits first |
| P3 | Specialist DSD (DST, DSD1024 / DSD2048) | Labels exist through DSD512 only |
| Next | Music server browser | Started on `next/148-servers`, never built. Rules are in STATUS.md |
| Next | Small animations and interface sounds | Started on `next/148-motion`, never built. Rules are in STATUS.md |
| Next | Google Cast | Not assessed. Only UPnP / DLNA speakers work now |
| Hardware check | Phone volume counted twice | Owner approved the correction for build 150. Begin at low volume and verify Android media steps, ducking and USB fallback. |

## Existing Overlap (Already in Dazz It!)
Hinged top-loading CD and tray players, adaptive layouts, multiple lyric sources, word timing, spectrogram, ABX, and listening recaps already have counterparts. Offline stream downloads and Performance Mode exist. Network-share downloads and dedicated battery-saving behavior need separate checks. Removing a TIDAL source adds no capability.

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

## Clean-Room Feature Ideas (vs. Kanso 0.6.0)

*Public feature ideas only — clean-room implementations from open specs (`ISO 226`, RBJ EQ, etc.), never copying proprietary code or assets.*

### Worth adding soon
1. **ISO 226 equal-loudness compensation** — volume-scaled bass/treble curve for quiet headphone/IEM listening.
2. **Independent L/R PEQ + L/R fine gains** — separate filters and gain trims per channel, plus copy `L → R`, for imbalance correction.
3. **Lookahead peak limiter** — prevents clipping when stacking EQ, tube, or convolution boosts.
4. **Delay-matched A/B excerpts** — time-align short excerpts alongside loudness matching in the rebuilt DazzU blind test.
5. **1–5 star ratings + combined filters / saved views** — richer local library organization alongside likes and pins.

### Nice later
- **DSP project export (settings + WAV IR bundle)** — shareable room/headphone correction packs.
- **Four-path stereo FIR matrix** (`LL`, `LR`, `RL`, `RR`) — true matrix convolution for speaker/crossfeed power users.
- **Browsable guest artists / full credits** — multi-value credit tag parsing and browsing.
- **Jewel-case artwork style** — optional tactile cover presentation.
- **DSP CPU / latency graph** — live overhead readout for weaker DAPs (e.g., Surfans F20 Pro+).

### Skip for now
- **DLNA receiving & AirPlay** — niche on phone/DAP; AirPlay is experimental/finicky.
- **2.1 crossover routing** — desktop/multichannel only.

