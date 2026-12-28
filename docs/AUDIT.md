# Feature audit — 28 Dec 2026 (build 148)

"Built" means the code exists and can be reached in the app. It does not mean it was tried on a device. iOS and P3 items are out of scope by owner request, and so are song recognition by sound, other languages and a side-by-side nightly app.

## Built in 148, needs a real device

**Playing**
- MixxIt! mixer, manual Next, one-line status under the seek bar, glow where the mix starts
- Seek bars: one steady gesture, no jump back after letting go
- USB DAC: Direct USB remembered per DAC, optional app volume per DAC (not bit-perfect)
- Casting to UPnP / DLNA speakers, volume keys control the speaker
- Audio Pipeline pulse and details follow the current volume

**Library and playlists**
- Playlist link import (Spotify when signed in, Deezer, YouTube Music) with a list of misses
- Notification quick add, Home speed dial
- Drag to reorder priority lists and queues
- Tag editor that writes the files, for one song, a selection or an album; rename from tags
- Playlist sorting, release-date sorting, new-music detection, several artists and genres per song
- Flow library view with Covers and Discs
- 3D wall: a left-behind cover flies home, faster covers while swiping fast

**Look**
- iOS-style sliders, moving glass lens on the navigation bar plus a plain version
- One card transparency setting (default 20%)
- Popups blur a still picture instead of the live screen
- Lyric posters, Dazzle full lyrics, Spectrum player, lockscreen player, translucent vinyl
- Six home-screen widgets with several sizes

**Network**
- Secure DNS (off by default), Local mode isolation, Spotify playlist add / remove / reorder

## Known limits
- Tag editor: files are renamed only for songs in the phone's own music index on Android 10+. Comments start empty because Android cannot read them back. The song loaded in the player is skipped with a message. CUE-sheet songs, AIFF, WMA and APE cannot be edited.
- Apple Music and Qobuz playlist links are recognised but cannot be read.
- Casting covers files on the phone and personal servers, not YouTube Music streams.
- Secure DNS does not cover sign-in pages, Google services and some players.
- The direct Qobuz, Tidal and Serein settings cards stay disconnected on purpose. Only addon or relay sources are allowed for those.
