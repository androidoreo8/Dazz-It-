# Status

## Unreleased - CI release asset staging & dry-run validation

- `.github/workflows/ci.yml` now triggers on `v*` tag pushes and runs a `release-assets` job after `rust` and `android`. It stages both ABI APKs with exact `DazzIt.-v<version>-armv7-Android8+.apk` / `-armv8-Android8+.apk` names, verifies ABI contents and shared signer identity, creates a draft release when absent, and uploads only missing assets without overwriting existing ones. Signing configs are unchanged.
- Added `scripts/check-release-assets.py` dry-run validator for exact filenames, SemVer ordering, ABI naming, signer digest metadata, downloadable asset metadata, and updater fixtures missing armv7, armv8 or both architectures. Local dry run passed 19 checks; the tag-triggered GitHub Actions run, `apksigner` step and live draft attachment are unverified until pushed and tagged.

## v1.0.13-nightly.7 - Recap, Speed & Pitch, Iz Dazz It?, Pixel shell & Surfans fixes (nightly, code 122)

### Personal recap and playback controls

- Dazz Wazz It now has six chapters, a 24-hour listening dial, format and persona reveals, and a standalone finale poster. Added calendar year and monthly trend buckets. Limited periods merge daily counters and session history without showing lifetime rankings. Top-song preview uses exact local IDs and playback snapshots.
- Speed & Pitch is a default swipebar button after Equalizer. Saved custom layouts remain unchanged. Six pitch processor tests passed using synthetic inputs.
- Integrated debug APK built. All 383 Android unit tests and 153 Rust tests passed. Windows Clippy failures below remain. Device visuals, playback restoration and listening quality need hardware verification.

## Unreleased - Iz Dazz It?

- Added deterministic daily song selection, streak scoring, round history and multilingual title matching. The game launch skips the animated splash in Performance Mode.
- Integrated daily replay and best score, clue timeline, guess history and spoiler-free share. After lifecycle, contrast and compact layout fixes the debug APK built and all 371 Android tests passed. Device checks remain pending. Windows Clippy still reports the six existing unused-code errors listed below.
- Online quiz timers now wait for the selected track to report playback. Quiz exit cancels pending streams. Equal-width clue labels and a portable Latin script regex address compact screens and older Android compatibility. The debug build and unit suite passed again. Verify buffering and playback on hardware.
- Planned follow-ups are in [the upgrade backlog](docs/AGY-UPGRADE-PLAN.md). No backlog changes have been started.

## Unreleased - Surfans playback and shell updates

- Wired output picker now targets Android media port IDs and updates live local playback. Separate physical sockets require distinct ports exposed by firmware.
- Mixxit selects the existing transition path for supported lossless tracks and reserves shuffle candidates. Added pre-roll, stereo silence trim, decoder format updates and buffered handoff through the existing PCM writer. Requires two available decoders for overlap. Enable before starting a track. The phase pill follows active playback and overlap only.
- Added Pixel desktop chrome, stationary tab fades and a folding surface picker. Liquid Glass, Acrylic, Frosted, Prism, Material 3, Matte, Brushed metal and Y2K share theme colors. Surface effects off uses solid controls. Updated Obby contrast, system bars, theme defaults, volume and labels.
- Verification: debug APK built, 354 Android unit tests and 153 Rust tests passed. Windows scripts/check.sh stops at existing Clippy errors in local.rs, api.rs, dsd.rs and library.rs. Physical Surfans routing, silence, overlap, screen contrast and animation checks remain outstanding.


## v1.0.13-nightly.6 - Multi-PO DAP routing & Mixxit! fixes (nightly, code 121)

- **Multi-PO DAP routing (`DapDirectOutput.kt`):** On DAPs exposing multiple wired/line outputs (e.g. 3.5 mm SE + 4.4 mm / 2.5 mm balanced), `findPreferredInternalDapDevice` no longer pins `AudioTrack` to `firstOrNull()` (which locked output to 3.5 mm). It now returns `null` when `wiredOutputs.size > 1` so the DAP HAL routes to whichever physical phone out is active.
- **Mixxit! trailing silence & deck-2 format handling (`LocalAudioEngine.kt`):**
  - Added trailing-silence early advance fallback even when a second simultaneous `MediaCodec` decoder cannot open (`mixReady == null`) on single-codec DAPs.
  - Handled `MediaCodec.INFO_OUTPUT_FORMAT_CHANGED` in the Mixxit! deck-2 producer thread so sample rate / channel count changes rebuild `AutomixResampler` cleanly.

## v1.0.13-nightly.5 - Surfans F20 Pro Plus fixes (nightly, code 120)

- **Lyrics edition matching (`LyricsResolver.kt`):** Blocked the ±3s duration bypass (`allowTvSizeOverride`) when edition qualifiers differ (`rock`, `acoustic`, `live`, `remix`, `version`, `edit`, `demo`, `instrumental`, etc.), preventing mismatched studio cuts (e.g. `Ghost (Rock version) - muque`) from pulling shifted LRC timestamps.
- **Artwork fallback (`ArtworkLoader.kt`):** Added `MediaStore` fallback for `content://media/...` URIs (common on Android 8–10 DAPs like Surfans F20 Pro Plus): resolves sibling cover files via `_DATA` first, then falls back to `content://media/external/audio/albumart/<albumId>`.
- **Poweramp-style flat folders (`FolderFileManager.kt`):** Flattened `buildFolderLevel(...)` at root so every folder directly containing audio appears on one equal top-level layer regardless of subfolder nesting.

## v1.0.13-nightly.4 - Liquid Glass across Daxx and Obby (nightly, code 119)

- Added `app/src/main/java/app/dazzit/player/ui/hig/HigLiquidGlass.kt` with `LiquidGlassStyle` (`NavPill`, `MiniPlayer`, `Overlay`), `Modifier.higLiquidGlass(...)` (Haze frosted blur, curved inner luminance sheen, diagonal Fresnel specular rim), `LocalLiquidGlassEnabled`, and standalone API 33+ `LiquidGlassAgsl` refraction/dispersion shader source.

---

Older entries archived in [docs/STATUS-ARCHIVE.md](docs/STATUS-ARCHIVE.md).
