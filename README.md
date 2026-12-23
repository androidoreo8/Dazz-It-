# Dazz It!

Audiophile, local-first Android music player built with **Jetpack Compose** and a **Rust / UniFFI** core.

## Highlights (Beta)

- **Bit-Perfect & Pure-Rust Core:** Tier A / Tier B Direct USB Exclusive / Tier C unified Rust Symphonia decoder (FLAC, WAV, ALAC), strict `fidelity.rs` output truth gating (never fakes "Bit-Perfect").
- **Tactile Analog & Modern Player UIs:** Default XMB, Dazzle, Cover Flow, Classic Cassette, Portable Walkman, Open Reel (diagonal NAB layout), Vinyl Full Platter (with Tonearm Styles & 21 finishes), Edge Deck (direct-angle tonearm tracking), CD Player, and CD Tray.
- **Rhythm Visualizers:** **`dazu!`** (v4.2 motif engine, Luminous skin, `Dacker`/`Danser`/`Pro` presets, playable mode with HP/Fail, background-threaded Hit Sounds + Volume, `.osu`/`.osz` importer) and **`dazhu`**.
- **DSP & Audio Quality:** Parametric EQ, Graphic EQ, Tone controls, **Left / Right Channel Balance**, Tube Amp / R2R DAC / Dither / 432 Hz tuning, and **Dazzer Points** (composite quality score with Number / Grade / Both badge, default Off).
- **Integrations:** Official **Discord Social SDK native RPC** (`IDiscordRpcService`, zero raw user tokens, zero microphone permissions), scrobbling (Last.fm / Libre.fm / ListenBrainz), Widdit rooms, **Trip Playlists** (free OpenStreetMap/OSRM + offline minutes fallback), **No-Login Local Canvas** (`.mp4`/`.gif`), and **Home / Player / Library widgets**.
- **Privacy-First:** No ads, no analytics, no crash-reporting SDKs. See [PRIVACY.md](PRIVACY.md) and [TERMS.md](TERMS.md).

## Building Locally

1. Install **JDK 21**, **Android SDK (API 36, NDK 27.2.12479018)**, and **Rust** (`aarch64-linux-android` + `cargo-ndk`).
2. Build Rust core & bindings:
   ```bash
   ./scripts/build-rust.sh && ./scripts/gen-bindings.sh
   ```
3. Build Android APK:
   ```bash
   ./gradlew :app:assembleDebug
   ```
   Or build the R8-shrunk beta release APK:
   ```bash
   ./gradlew :app:assembleRelease
   ```

## Docs & Contact

- Status & changelog: [STATUS.md](STATUS.md)
- Privacy Policy: [PRIVACY.md](PRIVACY.md)
- Terms of Service: [TERMS.md](TERMS.md)
- Maintainer: **androidoreo8** (`jjjbal123@gmail.com`) — https://github.com/androidoreo8/Dazz-It-/issues
