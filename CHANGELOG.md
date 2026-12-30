# Dazz It! v2.0.0-beta.1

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
- **Volume** appears as a slim pill. Touch it to expand the bar and set the level directly under your finger. The screen edge curves inward when you press a volume key. In **Settings → Player UI**, choose the side and position of the bar and line up the two bulges with your buttons.
- **Library** lets artwork continue behind the floating controls while keeping the alphabet rail clear.
- **Lyrics** reuse the shimmer gradient and shadows while a word is highlighted. The player, library and rhythm layouts are unchanged.
- **Smaller app resources** remove unused fonts and artwork. Offline ML Kit translation stays available.
- **App maintenance** splits navigation, startup, lyrics, Player UI Studio and streaming into smaller files.

### Upgrading

**From v1.0.17-nightly.3 or earlier**, export your data in **Backup & Restore** before installing. The app ID changed in nightly.4. Install the [matching APK](https://github.com/androidoreo8/Dazz-It-/releases/tag/v2.0.0-beta.1), restore the backup and check your library before removing the old app.

**From v1.0.17-nightly.4**, if Update keeps downloading without installing, install the matching ARMv7 or ARMv8 APK directly from the release page.

Please try background playback with the screen off and check the miniplayer on your device. Physical DAC routing and battery life still need hardware testing.

This beta uses the PolyForm Noncommercial 1.0.0 license. Earlier releases through v1.0.17-nightly.3 retain their MIT license.
