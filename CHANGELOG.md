# Changelog

Short summaries of Dazz It! releases from `v2.0.0-beta.1` through `v3.0.0`. Full release notes live on [GitHub Releases](https://github.com/androidoreo8/Dazz-It-/releases).

---

## v3.0.0 (2027-01-02)

First stable release, combining both 2.5 betas plus fixes made since.

- **Play & discover:** In-app YouTube (guest or signed in, lossy only, optional backup add-on), Video mode (clip-first or Music video synced within 3 s, muted, stops on screen off), full-screen Dazz Draw (local/online/mixed), Mixtape, Book, rebuilt Card Deck, quarter-star ratings, Listening Pressing, lyric image/video sharing (no DST), named presets, same-songs Iz Dazz It? challenges.
- **Look & feel:** Rolling covers, music-reactive background waves, full-screen vinyl/Edge/cassette/CD/reel decks, softer lighting, cover-coloured bars, custom accent colour, unified artist/album/station/playlist pages, real player Studio previews, one floating pill design.
- **Sound & badges:** MQA text badge from local FLAC tags (label only — no MQA decoding), Dazzmosphere (off by default, reports Processing), Dazzhhh (mic-only while open, off by default, never saves/sends sound), searchable headphone targets.
- **Devices & sharing:** My devices encrypted Wi-Fi sync with review & undo, online Widdit (Google sign-in, shared online playback, YouTube lookup for host local files, guest controls/requests), online Dazz Off! support (hidden unless configured), YouTube on Google Cast & DLNA/UPnP, wheel layout, QR sharing, opt-in diagnostics.
- **Safety, speed & fixes:** Hardened sign-in WebView, diagnostics, backups, crash redaction, Discord logs, Widdit defaults (`"Listener"`), web modules, and leaderboard worker. Removed launch intro. Shorter settings names (**Player**, **Library**, **Widgets**) with AI filter moved to Library. 400 ms Widdit nearby buffer, Cast discovery/handoff/volume fixes, My devices playlist sync fix, background online playback & folder removal fixes, Rust USB Direct lossless decoding.

---

## v2.5.0-beta.2 (2027-01-02)

- Mixtape and Book library views, rebuilt Card Deck, rolling covers for Default player.
- My devices Wi-Fi sync, Dazzmosphere, Dazzhhh, online/mixed Dazz Draw, YouTube on Cast/network speakers.
- Widdit shared requests and host transport sync; named presets; same-songs Iz Dazz It? challenges.
- Removed launch intro; Wheel moved into Default library and CD Tray into CD Player; lighter waves/views; playlist menu fix; text divider cleanup.

## v2.5.0-beta.1 (2027-01-01)

- In-app YouTube playback (plus optional add-on), full-screen Dazz Draw, quarter-star ratings, Listening Pressing, lyric image/video sharing.
- Reactive background waves, full-screen decks, cover-coloured bars, custom accent, lyric effects/previews, unified browse pages, real Studio previews.
- Wheel layout, Rust DSP/MixxIt!/analysis & USB Direct lossless decoding, QR sharing, safer backups/edits, AI filter on by default.

## v2.0.5 nightlies (2027-01-01)

- **nightly.8:** In-app YouTube playback with guest-ID retry, optional add-on backup, wheel layout, immersive vinyl/cassette/CD/reel views, screen-turn swipe, Rust USB Direct lossless decode.
- **nightly.7:** Redrawn Open Reel and Edge Deck, flowing silk wave, routine Playback Notes off by default, YouTube account/refusal fixes.
- **nightly.6:** Interruptible deck animations, glass popup menus, faster opening, normal-speed swipe fix.
- **nightly.5:** Fixed crash on coverless songs.
- **nightly.4:** Dazz Me QR previews, local Dazz Draw, Listening Pressing, offline Dazz Off tests, Home scroll restore, Library search.

## v2.0.4 nightlies (2026-12-31)

- **nightly.9:** Refined portrait Library layout, account/session errors, retired preference migration.
- **nightly.7:** Up Next recovery after temporary failures, Squig lookup/offline curves, safer manual Open in YouTube.
- **nightly.1:** Streaming hotfix surfacing real YouTube playability reasons, invalidating stale URLs, keeping refused tracks queued instead of falsely dropping them.

## v2.0.3 nightlies (2026-12-31)

- **nightly.6:** Opt-in in-memory Flight recorder, Dazz Me! QR preview/import, local Dazz Draw preview, Startup Volume excluded from backups.
- **nightly.2:** Dazz Me! official release link QR preview, duplicate USB volume callback fix, Auto-Continue queue stop fix.

## v2.0.2 nightlies (2026-12-31)

- **nightly.7:** Settings search placement with collapsing miniplayer and lighter scroll indicator.
- **nightly.5:** Fractional USB clock labels, spectrum clearing on resume/rate change, gapless starvation regression tests.
- **nightly.3:** Honest audio analysis unavailable labels, wrapped lyric spacing.
- **nightly.1:** MixxIt! clock alignment during underruns, initial opt-in Flight recorder, sticky Settings section heading.

## v2.0.1 nightlies (2026-12-30)

- **nightly.8:** Direct USB requires fresh completed frames; signal path follows reported Android output port.
- **nightly.6:** Lockscreen player shell/performance parity, Listening Pressing front/back share with hidden names by default, opt-in DualDazz routing check.
- **nightly.4:** Android 13+ DACIt mutual-TLS device verification (`Verify a device`) and loopback-tested control authorization.
- **nightly.2:** Direct USB hardware volume support at low levels, improved USB routing/permission prompts, DSP & Library Health grouping, restored AAudio meters/spectrum.

## v2.0.0-beta.3 (2026-12-30)

Replaces withdrawn `v2.0.0-beta.2` (held as draft).

- Emergency USB routing hotfix: stopped force-claiming USB control interface during prep, single verified clock set/readback in Rust, `USBDEVFS_CONNECT` driver reattach on release, immediate Direct USB toggle stop, clearing sticky Android 14+ Bit-Perfect mixer, `setPreferredDevice()` instead of `setCommunicationDevice()`, USB permission timing and feedback pacing guards.

---

## v2.0.0-beta.1 (2026-12-30)

This build defaults to the **Beta** update channel. If you already chose a channel, your selection stays in place.

### Playback and motion fixes

- **Background playback** can advance to the next song without waiting for Cassette, Vinyl, CD Player or CD Tray animations. Stop after track still takes priority.
- **Audio Pipeline** sends one glow from Source to Output, including across rows of different heights.
- **Swipe volume** responds to a shorter vertical swipe on the seek bar. The solid bar glides between volume steps.
- **Miniplayer** settles into the navigation bar with centered artwork. Search follows the dock as it changes height.

### What's new

- **Local playback** uses Rust and AAudio for supported tracks, including Tube Amp, R-2R DAC, compression, soft limiting, channel balance and impulse correction. You can adjust these effects during playback.
- **CUE and gapless playback** respect track boundaries and check sample rate, bit depth and channel count before joining tracks. Seeking near a transition stays with the song you hear.
- **Account menu** stays anchored to your avatar. Friend Leaderboards opens the Ranking tab directly, even before you add a friend.
- **Volume** appears as a slim pill. Touch it to expand the bar and set the level directly under your finger. The screen edge curves inward when you press a volume key. In **Settings → Player** (previously Player UI), choose the side and position of the bar and line up the two bulges with your buttons.
- **Library** lets artwork continue behind the floating controls while keeping the alphabet rail clear.
- **Lyrics** reuse the shimmer gradient and shadows while a word is highlighted. The player, library and rhythm layouts are unchanged.
- **Smaller app resources** remove unused fonts and artwork. Offline ML Kit translation stays available.
- **App maintenance** splits navigation, startup, lyrics, Player UI Studio and streaming into smaller files.

### Upgrading

**From v1.0.17-nightly.3 or earlier**, export your data in **Backup & Restore** before installing. The app ID changed in nightly.4. Install the matching APK from [GitHub Releases](https://github.com/androidoreo8/Dazz-It-/releases), restore the backup and check your library before removing the old app.

**From v1.0.17-nightly.4**, if Update keeps downloading without installing, install the matching ARMv7 or ARMv8 APK directly from the release page.

This release uses the PolyForm Noncommercial 1.0.0 license. Earlier releases through `v1.0.17-nightly.3` retain their MIT license.
