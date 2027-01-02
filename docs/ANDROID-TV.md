# Android TV

Branch `feature/android-tv-2` starts from the 2.5.0 phone tree and the initial
TV work. Each ABI has one app for phones and TVs. MainActivity checks TV mode
and Leanback once per activity. Either signal selects landscape TV navigation
before phone startup prompts, DAP key mapping and deck gestures. The existing
PlaybackOwner, service and media session own playback. No new dependency.

- Home opens Now Playing, Library, Search, Dazz Wazzit!, recently played,
  playlists and Settings. Recents match up to 50 distinct history entries to
  tracks still known to the library. The recap uses the existing listening summary.
- [Wheel navigation](WHEEL-NAVIGATION.md) supplies the page stack, stable row
  identities, grouping, queue, song actions and playlists. Search uses the TV
  keyboard. Search online explicitly opens the existing Explore results.
- Now Playing shows cover art, transport, queue and lyrics with both timing
  offsets. Video mode cycles through cover, Canvas and music video preferences.
  Video uses the phone resolver, network restrictions and silent renderer.
- Settings opens themes, sources, storage scanning, existing embedded sign-ins,
  system sound settings, output EQ, tone, My devices, Widdit and updates.
  The updater uses the release channel and supported Android ABIs. A release
  without a matching APK cannot open a browser or start an installation.

## Remote

Up and Down stop at the ends. OK opens the highlighted row. Hold OK on a
song or the transport row for actions. Left and Right preview a seek in steps
of 5, 10 and 30 seconds as repeats build up. Back restores the previous row
and scroll position. Back from Home leaves playback with the service. Media
keys use the same transport callbacks as the system session. Volume stays
with Android. The outer 5% on each side is reserved for overscan.

No touch decks, rotation gestures, games, widgets, outbound casting, microphone
or scanner controls appear in TV navigation. In My devices, choose Add a device,
scan the TV code on the phone, then compare the codes on both screens. Select
the paired device on TV and start sync on the phone too. Review before applying.
This uses the existing Wi-Fi pairing session. Widdit accepts a room code.

Performance mode starts on for 32-bit-only, low-RAM or weak hardware. It snaps
focus, bounds artwork and skips video. Turn it off to try video. Reduced motion
still takes priority. There is no wave or blur renderer in the TV shell.
Only active full music video requests a lit screen. Native DSD confirmation
is declined on TV because the phone's USB warning dialog is unavailable.

## Risks and checks

Source checks only. CI must build, run the Robolectric tests and inspect the
merged manifest. Test the ARMv7 install and update on the Android 14 TV.
Check remote repeats, overscan, pause and ambient mode, leaving during playback,
and returning from system controls. Test phone sign-in and shell selection too.
TV firmware may omit a folder picker, sound settings activity or WebView.
Provider pages can require input the remote cannot supply. Test sign-in,
pairing, room approval, video decoding and memory use on hardware.

References: [TV quality checklist](https://developer.android.com/docs/quality-guidelines/tv-app-quality)
and [hardware guidance](https://developer.android.com/training/tv/get-started/hardware).
