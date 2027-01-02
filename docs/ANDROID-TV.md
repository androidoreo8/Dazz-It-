# Android TV

Ship after phone stable 2.5.0. Keep one signed app per ABI. MainActivity selects
the landscape TV shell from TV mode or Leanback. Phones keep their existing UI.
Reuse PlaybackOwner, library grouping and sorting, the playback service, the
system media session, lyrics, cover loader, canvas and updater. Use Compose
focus and existing Hig styles. No TV runtime dependency.

- Home opens Now Playing, Library, Search, Dazz Wazzit!, recents and playlists.
- Browse songs or open an album, artist, playlist or folder. Search uses the
  system keyboard, including dictation when available.
- Show art, transport, accelerated seeking, queue, timed lyrics and moving art.
- Keep theme, sources, sign-in, output, sound, devices, Widdit and updates together.

Follow the wheel layout's single highlighted row and page history. Up and Down
stop at the ends. OK opens, holding OK offers song actions. Left and Right seek
in the player. Return focus to the previous item on Back. Leave Home without
stopping playback. Keep focus and text inside the central 90% of each axis.

Skip touch decks, rotation gestures, games, widgets, outbound casting, microphone
and scanner controls. The phone should scan a TV pairing code. Widdit uses room
codes. Keep weak devices on simple surfaces, lazy rows and bounded cover sizes.

## Risks and checks

The 2.5.0 base includes [wheel navigation](WHEEL-NAVIGATION.md) and My devices.
Use the wheel's rows and actions and the same sync pairing session. Verify the merged
manifest, ARMv7 installation and update, keyboard, provider sign-in, file access,
remote repeats, screensaver, playback after leaving, and phone regression in CI
and on hardware. Use the [TV quality checklist](https://developer.android.com/docs/quality-guidelines/tv-app-quality)
and [hardware guidance](https://developer.android.com/training/tv/get-started/hardware).
