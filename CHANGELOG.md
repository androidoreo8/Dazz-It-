# Dazz It! v1.0.17-nightly.6

**Upgrading from nightly.3 or earlier?** Back up your data in the old app first (**Backup & Restore → Export**), then download nightly.6 directly from GitHub because the package ID changed to `app.dazzit.player` in nightly.4.

**Upgrading from nightly.4?** If tapping **Update** in nightly.4 keeps redownloading without installing, download the matching ARMv8 or ARMv7 APK directly from GitHub:

https://github.com/androidoreo8/Dazz-It-/releases/tag/v1.0.17-nightly.6

### What's New
- **Much smaller APK downloads:** ARMv7 dropped from **29.88 MB → 18.58 MB (-37.8%)** and ARMv8 dropped from **37.37 MB → 19.72 MB (-47.2%)** via Rust Thin LTO + symbol stripping, compressed native library packaging, English-only resources, unused packaging metadata and legacy Google Auth removal, narrowed R8 rules, and converting 24 sound effects from WAV to Ogg Vorbis (saving ~1 MB with identical playback behavior).
- **Faster startup & lower battery use:** Moved encrypted account stores, dictionary, DSP preference stores, Spotify session/playlists, and Widdit startup off the main thread; stopped unnecessary background library scan polling and hidden sleep-timer updates; released the CPU wake-lock earlier; combined duplicate artwork/lyrics requests and widget redraws; and slowed idle PreDazz route checks while keeping instant unplug detection.
- **Lower memory & smoother sheets:** Sampled remote and tag-editor cover previews off the main thread with bounded reads and bitmap cleanup, and switched audio settings rows to lifecycle-aware state updates so they stop reacting to playback position ticks.
- **Major code cleanup (no visual changes):** Split the 6 largest Kotlin files (`DazzitViewModel`, `SettingsRepository`, `LocalAudioEngine`, `SettingsScreen`, `LibraryScreen`, and `StitchChrome`) from `22,851` down to `12,639` lines while keeping playback, decks, and fidelity rules intact.
- **Reliability fixes:** Guarded Spotify startup sync against premature completion, ensured slider writes do not drop final values during teardown or transient errors, separated decoder `stop()`/`release()` guards, and added ARM64 16 KiB page alignment + APK size breakdown checks to CI.

This nightly uses the PolyForm Noncommercial 1.0.0 license. Earlier releases through nightly.3 retain their MIT license.
