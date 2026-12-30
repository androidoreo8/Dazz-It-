# Dazz It! v2.0.0-beta.1

This build defaults to the **Beta** update channel. If you already chose a channel, your selection stays in place.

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

This beta uses the PolyForm Noncommercial 1.0.0 license. Earlier releases through v1.0.17-nightly.3 retain their MIT license.
