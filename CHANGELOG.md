# Dazz It! v1.0.17-nightly.5

**Upgrading from nightly.3 or earlier?** Back up your data in the old app first (**Backup & Restore → Export**), then download nightly.5 directly from GitHub because the package ID changed to `app.dazzit.player` in nightly.4.

**Upgrading from nightly.4?** If tapping **Update** in nightly.4 keeps redownloading without installing, download the matching ARMv8 or ARMv7 APK directly from GitHub:

https://github.com/androidoreo8/Dazz-It-/releases/tag/v1.0.17-nightly.5

This build fixes silent updater failures so future installer errors are shown clearly with a GitHub link.

### What's New
- **Smoother scrolling everywhere:** Paused hidden background wallpapers on detail pages, eliminated per-frame wallpaper and arc allocations, isolated dock collapse animations and Settings telemetry from scrolling lists, tuned blur fillrate and artwork loading, removed per-list blur edges in Browse, and added stable list keys across Home, Library, Album, and Artist views.
- **Liquid Glass Volume Bar (on by default):** Uses Dazz It!'s real optical glass stack across all 5 glass finishes (opaque app textures fall back to **Translucent**), adds a glass-only **Volume Bar Surface** picker in Settings, and adds snappy spring motion, 1:1 drag tracking, rubber-band bounds, and screen-reader adjustment actions.
- **Iz Dazz It! overhaul:** Added a Rust pre-buffered snippet player (`RustSnippetPlayer`) so `0.01s`, `0.1s`, and longer clips play immediately and audibly; added **15s / 20s / 30s** tiers with rebalanced scoring and grading; preserved active games on rotation with a new Landscape layout; added a 5-second red-shake confirm-exit; enforced Daily anti-cheat (force-exit or confirmed exit forfeits today's score while keeping unscored practice replay); and added `DESIGN.md` celebration animations with 14 freshly synthesized clean-room WAV sound effects.
- **UI fixes & polish:** Fixed the overlapping `X` button in Settings and Library search bars; indexed **Dazzer Points** (under Advanced) and **Volume Bar Surface** in Settings search; placed the trimmed Home miniplayer beside the Search circle with 1-tap expand; removed the bottom gradient fade strip on the 3D Wall library view; and improved contrast, hairlines, touch targets, and TalkBack labels across both `Daxx` and `Obby` shells.
- **Playback, USB, PreDazz & backup stability:** Bounded USB shutdown/disconnect waits, stopped Cue unplug from pausing Main, added live Android route refreshes and clean Android Cue track-end stops, tightened backup/restore merging, and improved updater error reporting.

This nightly uses the PolyForm Noncommercial 1.0.0 license. Earlier releases through nightly.3 retain their MIT license.
