# Stabilization audit — 28 Dec 2026 (build 149, `2d3cf95`)

**Recommendation: hold beta.** This is a targeted source review of the published nightly and its test coverage. The only device result carried forward is ARMv8 cold start to shell selection on Android 17. The failure paths below were traced in code, not reproduced on hardware. Paths below are relative to `app/src/main/java/app/dazzit/player/`.

## Build 150 follow-up checks

These additional findings came from source review and now have fixes on `next/150`, with unit tests for all but the live USB transport. The list is the device checklist. Use disposable media and playlists for write tests.

- Open two albums with the same title by different artists. Verify the editor lists only the selected album's members, including guest artists on compilations.
- Switch to Local with an artist, album or radio search in progress. Remote results should disappear and later visits must make no YouTube requests.
- Switch to Local during a download. Confirm the transfer stops, temporary files are cleaned up, and no artwork, lyrics or publication follows.
- Simulate failed YouTube playlist reads and writes. An uncertain read must never cause creation of a duplicate; failed writes must be visible.
- Add a Spotify track already present past the first 100 entries. The service must receive no duplicate write.
- Fail an artwork-only save. The editor should stay open with a clear failure.
- Start playback through Direct USB with seamless MixxIt! enabled. Check the route before, during and after the blend, including mismatched rates and the strict native setting. Verify the DAC clock and processing status independently.

## Fix first

Build 150 candidate: fixes for all seven findings are on `next/150`. The checks below remain the device verification list.

1. **A failed tag save can destroy the recovery copy.** `hardware/AudioTagWriter.kt:153–219` opens a content URI with truncation. If the write fails, restoration errors are swallowed and `finally` deletes the original backup. The local fallback has the same cleanup problem. Preserve a recoverable original until a successful write or verified restoration, and tell the user where it is. Test on disposable files with a provider that fails both the first write and the restore. Compare recovered bytes with the original.
2. **Speaker volume can jump after an external adjustment.** `stream/cast/CastController.kt:138–142,248–256,358–380` reads volume once on connection, then updates the display before the speaker confirms a change. Polling reads transport and position only. `hardware/PlaybackService.kt:425–450` uses the stored volume for relative key presses. If someone turns down the speaker, pressing volume down on the phone can send a much louder absolute setting. Refresh before relative changes and reconcile rejected writes. Test with a fake renderer at 70%, lower it externally to 10%, then press down; the command must stay below 10%.
3. **Local mode does not stop an ongoing playlist import.** `ui/DazzitViewModel.kt:186,4808–4854` uses the ViewModel lifetime for imports and disables a separate online scope. `ui/LinkImportCommands.kt:56–90,122–136` checks Local only at fetch entry. `stream/PlaylistLinkImport.kt:201–202,230–231,305–306` checks cancellation between pages. Switching modes need not cancel the job; later requests and playlist writes can continue. Cancel the import on mode change, reset progress and guard each page and commit. Test with a delayed multi-page response.

## Other issues to resolve

- **Casting stops late in Local mode.** `stream/cast/CastController.kt:335–369` checks after a one-second delay and possibly outstanding network work. `applyFeedSettings` has no immediate cast teardown. Close the stream and cancel queued operations on transition; distinguish a deliberate final stop command from further polling. Test while loading and paused.
- **USB mute lacks guaranteed digital silence.** `core/usb/UsbSoftwareVolume.kt:16–29` smooths the gain and adds dither even at settled zero for 16/24-bit output. `UsbSoftwareVolumeTest.kt:54` tests only a fresh 32-bit instance with NaN. Check nonzero-to-zero transitions and sustained zero at all three bit depths. Bypass dither at settled mute. This does not establish audible noise.
- **Imported repeats disappear.** `ui/LinkImportCommands.kt:128–143` removes duplicate IDs while reporting the source total. Test A, B, A. Preserve the sequence if supported, otherwise report how many entries were actually saved and how many were collapsed.
- **3D Wall selection can move to a different song.** `ui/screens/LibraryWall3DView.kt:204–212,222` remembers an index by item count. Reordering the same number of items can change the details under a lifted cover. Check a same-size sort while selected and retain the item by ID or dismiss it.

## Wiring and remaining evidence

- Spotify move/remove reaches the remote API and reads back the order (`stream/spotify/SpotifyClient.kt:775–795`, `SpotifyPlaylistEdit.kt:49–69`). Duplicate removal is deliberately blocked. Add also calls the remote API (`ui/DazzitViewModel.kt:661–680`). Confirm permissions and persistence with a disposable account playlist.
- MixxIt! checks Local mode when claiming and reading the next stream and revokes claims on mode change (`ui/DazzitViewModel.kt:1605–1610,4833–4835`). Listen for gaps during manual Next, stream-to-local transitions and DAC relock.
- The popup snapshot uses PixelCopy and moves pixel processing off the main thread (`ui/hig/PopupBackdrop.kt:103–119`). The wall limits moving artwork to 144 px and preloads nearby covers (`LibraryWall3DView.kt:739–767`). These are implemented optimizations. No frame-time measurements yet. Compare repeated popup opens and fast wall swipes into dazu! on the same device with glass on and off.
- Main and tag CI passed. The workflow runs debug unit tests (`.github/workflows/ci.yml:158`); build 148 demonstrated that these can miss a crash unique to the optimized APK. Require a cold start of the actual release APK before publishing. ARMv7 startup, physical USB, casting, signed-in services and long-session stability remain unverified.

## Build 148 feature inventory (inherited by 149)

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
