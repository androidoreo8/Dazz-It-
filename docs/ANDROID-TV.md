# Android TV

Branch `feature/android-tv-3` includes the latest 2.5.0 phone fixes and TV work. Each ABI has one app for phones and TVs. MainActivity checks TV mode
and Leanback once per activity. Either signal selects landscape TV navigation
before phone startup prompts, DAP key mapping and deck gestures. The existing
PlaybackOwner, service and media session own playback. No new dependency.

- Home shows playback and up to four covers each from recent history, playlists
  and albums. See all opens the full list. With nothing playing, search online,
  sign in, pair a phone or add music. Local mode keeps network choices hidden.
  Recents match up to 50 distinct history entries to known songs.
- [Wheel navigation](WHEEL-NAVIGATION.md) supplies the page stack, stable row
  identities, grouping, queue, song actions and playlists. Search uses the TV
  keyboard. Search online explicitly opens the existing Explore results.
- Now Playing reuses the real phone player composables (`NowPlayingDeckHost`
  with `LocalTelevisionPlayer`) in landscape full screen inside the 5% overscan
  safe area: Default, Cover Drum, Spectrum, Dazzle Square, Dazzle Flow, Flow,
  Cassette Deck, Portable Deck, Open Reel, Vinyl Platter, Edge Deck, CD Player,
  CD Tray and `dazu!` (visual rhythm only, no touch circles). `dazhu` is retired
  and not offered. Touch gestures (scratching, needle dragging, swipe buttons)
  and phone chrome are disabled on TV.
- Player style picker (`TvPlayerPicker`) previews every active player and saves
  using the same ViewModel methods as phones. Lyrics use the phone's
  `CanvasLyricsStage` beside the deck at a larger scale for 3 metre reading.
- Remote keys on Now Playing: OK plays or pauses, hold OK opens the song menu,
  Left and Right seek (5, 10 and 30 seconds), Down shows the 8-button control
  row (Prev, Play, Next, Queue, Lyrics, Like, Style, Full), Up or Back hides it.
- Settings opens Player style, themes, sources, storage scanning, existing
  embedded sign-ins, system sound settings, output EQ, tone, My devices,
  Widdit and updates. The updater uses the release channel and supported Android
  ABIs. A release without a matching APK cannot open a browser or start an
  installation.

## Remote

Up and Down stop at the ends. OK opens the highlighted row. Hold OK on a
song or the transport row for actions. Left and Right move across Home, adjust
Bass or Treble, or seek from Play and Pause in steps of 5, 10 and 30 seconds
as repeats build up. Down enters a sign-in page. Up at the top or holding Up
returns to its controls. Back visits page history first. Close exits sign-in.
Down or Right at the end of a search moves to Done. Back restores the previous row
and scroll position. Back from Home leaves playback with the service. Media
keys use the same transport callbacks as the system session. Volume stays
with Android. The outer 5% on each side is reserved for overscan.

No touch decks, rotation gestures, games, widgets, outbound casting, microphone
or scanner controls appear in TV navigation. In My devices, choose Add a device,
scan the TV code on the phone, then compare the codes on both screens. Select
the paired device on TV and start sync on the phone too. Review before applying.
The TV can use Wi-Fi or Ethernet on the same private network. Widdit accepts a room code.

Performance mode starts on for 32-bit-only, low-RAM or weak hardware. It keeps
the active player deck design while skipping live blur, video and heavy waves,
bounding artwork and snapping UI motion. Reduced motion still takes priority.
Only active full music video requests a lit screen. Native DSD confirmation
is declined on TV because the phone's USB warning dialog is unavailable.

## Next rounds plan

- **Library looks:** Reuse cover grid, Flow and 3D Wall moved smoothly with Left,
  Right, Up and Down, keeping the selected cover centered inside the 5% safe
  area and using bounded artwork in Performance mode.
- **Home:** Match the phone Home mood with large cover shelves, active cover
  accent wash, quick resume card and glass pills navigable by arrows.
- **Settings with glass:** Replace plain rows with grouped `HigListSection` and
  `HigLiquidGlass` cards, `HigSwitch` toggles and clear focus rings matching the
  phone shells, dropping live blur when Performance mode is on.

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
