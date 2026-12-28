# Feature audit — 28 Dec 2026 (after build 147)

Checked by searching the code for where each feature is actually used. "Built" means code exists and is reachable, not that it was tested on a device. P3 is out of scope by owner request.

## Built, needs device testing
- MixxIt! mixer, manual Next, status pill, seekbar cue tick
- Spotify playlist add / remove / reorder, track recovery
- Local mode isolation
- Multi-artist and genre indexing
- Liquid Glass popups (frame rate never measured)
- Subsonic/Navidrome connect, search and play; UPnP/DLNA server browsing; SMB/WebDAV
- Home-screen widgets (6)
- Translucent vinyl record finish

## Written but not wired (no way to reach it in the app)
- Fullscreen lockscreen player (nothing launches it)
- Per-DAC USB preferences
- Spectrum visualizer player layout
- Playlist sorting options and release-date sorting (tracks also store no release date)
- Paste-a-link playlist import (link reader only)
- Secure DNS settings (nothing uses them)
- Mini-lyrics renderer (replacement one is unused)
- Qobuz, Tidal and Serein settings cards

## Partly there
- Subsonic: no album or artist browsing
- Album editing: saved as app-only overrides, files are not rewritten

## Missing
- Notification "Add to playlist" and Speed Dial
- Auto-detection of new music files
- Saved lyric timing per song (added after this audit)
- DLNA casting to a speaker, Google Cast
- Side-by-side nightly install, Japanese language, lyric posters
- Disc-style "Flow" library view
