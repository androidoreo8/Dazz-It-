# Dazz It!

**A local-first Android music player built with tactile decks, honest audio reporting, and a Rust audio core.**

![Latest Release](https://img.shields.io/github/v/release/androidoreo8/Dazz-It-?label=release&color=blue)
![APK Size](https://img.shields.io/badge/APK-~21%20MB-success)
![Platform](https://img.shields.io/badge/Android-8%2B%20ARMv8%20%26%20ARMv7-3DDC84)
![Core](https://img.shields.io/badge/core-Rust%20%2B%20UniFFI-orange)
![Privacy](https://img.shields.io/badge/ads%20%26%20tracking-none-brightgreen)

No ads. No fake "Bit-Perfect" badges. Just your music, real hardware output reporting, playable decks, and a compact **~21 MB** APK for phones, tablets, and small music players.

---

## Screenshots

### Tablet — Lenovo Legion Y700 (`v3.0.0`)

| Home | Library | Now Playing | Settings |
| :---: | :---: | :---: | :---: |
| ![Lenovo Legion Y700 Home (3.0.0)](docs/screenshots/tablet_home.png) | ![Lenovo Legion Y700 Library (3.0.0)](docs/screenshots/tablet_library.png) | ![Lenovo Legion Y700 Now Playing (3.0.0)](docs/screenshots/tablet_now_playing.png) | ![Lenovo Legion Y700 Settings (3.0.0)](docs/screenshots/tablet_settings.png) |

### Phone — Samsung Galaxy A04 (`v3.0.0`)

| Home | Player | Lyrics | Settings |
| :---: | :---: | :---: | :---: |
| ![Samsung Galaxy A04 Home (3.0.0)](docs/screenshots/phone_home.png) | ![Samsung Galaxy A04 Player (3.0.0)](docs/screenshots/phone_player.png) | ![Samsung Galaxy A04 Lyrics (3.0.0)](docs/screenshots/phone_lyrics.png) | ![Samsung Galaxy A04 Settings (3.0.0)](docs/screenshots/phone_settings.png) |

---

## Download & Install

1. Open the [Releases page](https://github.com/androidoreo8/Dazz-It-/releases).
2. Download the APK for your device:
   - **`DazzIt.-v3.0.0-armv8-Android8+.apk`** — most modern phones and tablets (64-bit, Android 8+).
   - **`DazzIt.-v3.0.0-armv7-Android8+.apk`** — older 32-bit Android 8+ devices.
   - **`DazzIt.-YouTube-AddOn-v0.2.0.apk`** — optional separate backup app for YouTube playback (it never receives your account).
3. Install the APK (allow *Install unknown apps* if Android asks).
4. Grant music/storage permission and pick your music folders.

---

## What's inside

| Area | Highlights |
| :--- | :--- |
| **Honest Audio** | Direct USB Exclusive output plus Rust decoding for local lossless `FLAC`, `WAV`, and `ALAC` (16–24 bit). Only `rust-core/src/fidelity.rs` sets `OutputStatus` — mixed, resampled, processed, YouTube, or unverified output is **never** called "Bit-Perfect". |
| **Play & Discover** | **YouTube inside the app** (guest or signed in; always lossy, never Bit-Perfect, optional backup add-on). **Video mode** (Off, short clip, or Music video following playback within a 3 s tolerance, muted and stopped when the screen turns off). **Dazz Draw** full-screen record pull (1 or 10 songs from local, online, or mixed pools — hold the Player tab). |
| **Tactile Decks & Views** | **Default** (with rolling covers and Wheel style), **Dazzle**, **Cover Flow**, **Classic Cassette**, **Portable Walkman**, **Open Reel**, **Vinyl Full Platter**, **Edge Deck**, and **CD Player** (with CD Tray choice). Full-screen view for vinyl, Edge, cassette, CD, and reel decks. Library views include **Mixtape**, **Book**, and the rebuilt **Card Deck**. |
| **Ratings, Lyrics & Sharing** | **Quarter-star ratings** (hold Play and slide across five stars). **Share lyrics** as a picture or synced video (up to six lines; DST audio not supported). **Listening Pressing** sealed record card in Dazz Wazzit! Save and share named look/sound presets, QR codes, and **Iz Dazz It?** challenges. |
| **Sound & Visuals** | **Dazzmosphere** (speaker-like headphone listening, off by default, reports Processing). **Dazzhhh** (mic-based noise compensation on headphones only, off by default, never saves or sends audio). Parametric & Graphic EQ, Tube/R2R/Dither, searchable headphone tuning targets, **dazu!** & **dazhu** rhythm visualizers, and reactive background waves. |
| **Together & Devices** | **Widdit** online (Google sign-in, shared playback, host's online songs and YouTube lookup for host files) and nearby over Wi-Fi. **My devices** encrypted Wi-Fi sync for likes, stars, playlists, pins, and play counts with review and undo (no account or server). **Google Cast** and **DLNA/UPnP** speaker casting (including YouTube). **Wheel layout** for small scroll-wheel players. |
| **Privacy** | No ads, no analytics SDKs, no Crashlytics or Sentry. AI music is filtered out by default. Optional lyric translation uses Google ML Kit (which may send [diagnostic data](PRIVACY.md)). On-device **Diagnostics** and **Flight recorder** stay off or local unless you turn them on or export them. |

Settings are grouped into **Player**, **Library**, **Widgets**, **Audio**, **DSP**, **Streaming**, and **Advanced**.

---

## Known limits (v3.0.0)

- **YouTube playback:** Always lossy (never Bit-Perfect). YouTube may refuse songs, limit playback, or ask for a verification check at any time — even when signed in — pausing playback until it clears.
- **Online Widdit:** If YouTube asks a phone for a verification check, that phone stays silent in the room until it clears. Host local files play for guests in YouTube quality only when a matching version exists there; rare or region-blocked songs stay silent (use nearby Widdit to send the host's sound directly).
- **Widdit nearby:** Both devices need 3.0.0 for matching timing; a beta 2 device can join but plays slightly ahead.
- **Casting:** A few seconds of silence remain between songs when casting.
- **MQA text badge:** Reads local FLAC tags to display a text label only — **no MQA unfolding or decoding**.
- **Lyric video export:** DST audio is not supported.
- **Some USB DACs:** A few models can sound garbled with Direct USB on. Turn Direct USB off for those until the next update.
- **Being worked on (not in 3.0.0):** Mixxit+, Android TV, PC pairing, and preset rooms.

---

## FAQ

**Is Dazz It! really bit-perfect?**  
Only when audio genuinely bypasses Android's mixer with no DSP (EQ, balance, app volume, dither, resampling, Dazzmosphere, or Dazzhhh). Otherwise the pill honestly shows **`Processing`**, **`Lossy`**, or **`Unverified`** — never `"Bit-Perfect"`. YouTube streams are always lossy.

**Can Dazz It! decode MQA, Dolby Atmos, or THX?**  
No. The MQA badge only reads local FLAC tag text (no unfolding or decoding), and Dazz It! does not decode Dolby or THX. System sound effects on phone speakers are controlled by Android; only Direct USB Exclusive bypasses Android's mixer to a USB DAC.

**Does Discord Rich Presence ask for my password or microphone?**  
No microphone permission is ever used for Discord. Dazz It! connects locally to the official Discord app via Discord's Social SDK RPC (`IDiscordRpcService`) and only keeps diagnostic logs to status codes and event types. An optional OAuth2 sign-in flow also exists in the app.

**How do I import `.osu` or `.osz` beatmaps into `dazu!`?**  
Open **Settings → Player → Player UI Studio → dazu!** and tap **Import beatmap**.

**Where are My devices, Trip Playlists, and DAC It!?**  
- **My devices:** **Settings → Advanced → My devices** (same Wi-Fi, VPN off, review before applying).  
- **Trip Playlists:** **Library → Playlists**, the quick pill on **Home**, or the optional **Trip** swipebar action.  
- **DAC It!:** **Settings → Audio → DAC It!** or the optional **Dac It** swipebar action.

**Why did Open Reel stay paused when I swiped to a new song?**  
Manual unmounted swipes stay paused so audio never starts by surprise. Skipping from the bottom player bar auto-mounts, threads, and resumes only if you were already playing.

**Where are playback and crash logs?**  
Open **Settings → Advanced → Diagnostics → Playback & Crash Log** to view, copy, or clear the local log.

---

## Building Locally (Developers)

1. Install **JDK 21**, **Android SDK (API 36, NDK 27.2.12479018)**, and **Rust** (`aarch64-linux-android` and/or `armv7-linux-androideabi` + `cargo-ndk`).
2. Run host checks, build the Rust core, and generate UniFFI bindings:
   ```bash
   bash scripts/check.sh
   bash scripts/build-rust.sh && bash scripts/gen-bindings.sh
   ```
3. Build the Android APK:
   ```bash
   ./gradlew :app:assembleCompact
   ```
   (Or `./gradlew :app:assembleDebug` for a full debug build.)

See [docs/SETUP.md](docs/SETUP.md) for a step-by-step guide and [docs/README.md](docs/README.md) for the full documentation index.

---

## Built by (AI Credits)

Dazz It! is directed, tested on hardware, and released by **androidoreo8**, with code, reviews, and docs written by AI models:

- **Claude Sonnet 5.5** — The very first code: the Rust audio core and the USB probe page, which began as a debug page and proved direct DAC output on real hardware.
- **Claude Sonnet 5.6** — Cassette & CD full-screen views, softer machine lighting, Rust USB Direct lossless decoding, unified artist/album/station/playlist pages, cover-coloured bars, Home/Explore scroll restore, YouTube account fixes.
- **Claude Opus 5.6** — In-app YouTube playback & add-on, reactive waves, Edge/Open Reel redraws, Mixtape, Book, Card Deck, rolling covers, faster opening, My devices UI & apply, sideways library fixes, swipes, lyric order, online Widdit song sharing, Google sign-in CI check, pill/label polish, coordination, reviews, testing, and releases.
- **GPT-6.3 Astra** — Dazz Draw (local/online/mixed), quarter-star ratings, Listening Pressing, Edge Deck full-screen, Rust DSP/MixxIt!/scans, Dazzmosphere & Dazzhhh, secure My devices pairing/profile/undo, YouTube casting & Cast fixes, Widdit requests/controls/400 ms buffer fix, presets & challenges, online Dazz Off!, Video mode, MQA text badge, one pill design, ~3,500 lines removed, background online queue & folder fixes.
- **Gemini Helium** — Interruptible deck/app animations, privacy & safety fixes (sign-in WebView, diagnostics, backups, crash redaction, Discord logs, Widdit defaults/logs, web module cap, leaderboard worker), shorter Player/Library/Widgets names, AI filter moved to Library, unified settings cards, online Widdit leave/sync/host-file matching, music-server background playback, reviews & server tests.
- **Claude Opus 5.6 + Claude Sonnet 5.6** — Wheel layout, vinyl full-screen view, custom accent colour, Hint Highlights, lyric intro lines.
- **Claude Opus 5.6 + GPT-6.3 Astra** — Lyric sharing, interruptible record swaps & quick skips, streaming limits/account handling, My devices playlist sync fix.
- **Gemini Hydrogen** — Early app development.
- **Muse Ember 1.1 Free** — Early fixes for Library search, Home return, and expanded status messages.
- **DeepSeek V4.1 Flash Free** — Reviews of decks, popups, and streaming, and fixes with Claude Opus 5.6.
- **Codex** — 77 earlier v2.0.1/v2.0.2 commits (USB DAC timing/volume, honest output reporting, lyric layouts, settings regrouping, headphone profiles, DACIt pairing/security, QR sharing, diagnostics; exact model not recorded in commits).
- **Model not recorded** — 29 earlier commits (offline headphone target search, recovered playlist sharing & Draw work, Library search & Home return fixes, lower paused battery use).

See [docs/INSPIRATIONS.md](docs/INSPIRATIONS.md) for design inspirations and code provenance.

---

## License (Source-Available)

Current versions of **Dazz It!** are **source-available** under the [PolyForm Noncommercial License 1.0.0](LICENSE) — **not** OSI-approved open source. Noncommercial use, modification, redistribution, and forks are permitted with required notices; commercial use requires prior written permission. See [COMMERCIAL_LICENSE.md](COMMERCIAL_LICENSE.md) for commercial licensing and donation terms, and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for third-party licenses.

Earlier releases (through `v1.0.17-nightly.3`) remain under the MIT License for copies obtained under MIT (see [LICENSE-MIT-HISTORICAL](LICENSE-MIT-HISTORICAL)).

The optional [YouTube add-on](youtube-addon/README.md) is a separate app licensed under GPL-3.0.

---

## Docs & Contact

- [Documentation index](docs/README.md)
- [Inspirations, credits & provenance](docs/INSPIRATIONS.md)
- [Changelog](CHANGELOG.md) · [Status](STATUS.md) · [Contributing](CONTRIBUTING.md)
- [Privacy Policy](PRIVACY.md) · [Terms of Service](TERMS.md)
- Maintainer: **androidoreo8** — [Report an issue](https://github.com/androidoreo8/Dazz-It-/issues)
