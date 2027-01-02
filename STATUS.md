# Status

## Resume here

- **Merged on `next/301`:** Pure Mode master switch, Surfans size and Play-first focus (plus dedicated Pause/Play keys), two-clock USB DAC fix (plus test rounding fix), lyrics Save and Reject, badge dots removed, shared swipe button spring (with live `mapped` lookup fix), Repeat One manual skip, and Mixxit+ restored (reverted `896b2431`, merged `fix/mixxit-ready`, Pure Mode kept).
- **On `integrate/tv-301` only (not in `next/301`):** Android TV (`feature/android-tv-4`, reverted from `next/301` in `3fe5a3fe`).
- **Pending device checks:** Odo DAC listening test at 44.1/48/192 kHz, Pure Mode on a real DAC, Surfans sizes and wheel, lock screen player, likes, lyrics Save and Reject, casting, swipe button touch feel, Repeat One manual skip, and remaining TV checks (TV offline/in use).
- **Mixxit+ device check (2027-01-03, ARM64 tablet):** Verified on generated 24 s FLACs with loud, quiet, silent, and transient passages (no `range stem=other` error). 44.1 kHz / 16-bit: passed in ~25.2 s, peak 695 MB PSS / 355 MB native heap (493 MB after); sliders, Compare original, and Reset passed. 192 kHz / 24-bit: passed (cancel at 46% resumed from 92%), peak 856 MB PSS / 438 MB native heap (577 MB after).
- **Release waits for the owner:** decide between 3.0.1 "Stable 2" or `v3.0.1-nightly.1`. Before the app ships: fresh leaderboard server backup, D1 migration `0001` once, then worker deploy.

The plan is in [docs/ROADMAP.md](docs/ROADMAP.md), the only roadmap since 2027-01-02. P codes below are old names.

## Repeat One manual skip, unreleased (`feature/repeat-one-skip`)

- 2027-01-02: With Repeat One on, a manual skip now goes to the next song (queued songs first, then the library or play order a repeat-off skip would take) and Repeat One then repeats that new song. Automatic end-of-song, gapless preload and blends still repeat the same song. With nowhere to go the skip restarts the current song. Previous, Repeat All around one song, broken-file recovery and Widdit guest permissions are unchanged. Tests updated and added; device checks pending.

## Swipe button spring, unreleased

- 2027-01-02: Every button with swipe actions now follows the finger, stretches slightly and springs back with the release speed. This covers the play, mode and queue buttons, the fullscreen rotate button and every mini player button. A swipe direction set to none gives no movement at all. Swipe actions, commit distances and speeds are unchanged, and swiping the play button right still goes to the next song. Touch feel on a device is still to check.

## Lyrics tools, unreleased

- Save lyrics keeps the source, timing and sync offset. Replacing your lyrics still needs confirmation. Reject lyrics skips that match for this song, tries another and offers Undo without deleting files or tags. Device checks pending.

## Small music player size, Play start focus and Pause key, unreleased

- Added a Size setting (`Normal`, `Large`, `Larger`) persisted in DataStore (`ui_size_mode`, included in backups), defaulting to `Large` on small portrait player windows (~480x640) and `Normal` elsewhere. A central density provider scales the wheel shell and player decks (including lock screen) without doubling system font scale and caps width so transport buttons stay on screen.
- When opening the player by wheel or buttons, focus now starts on the Play button (with a delayed fallback for decks without one). Touch entry requests no focus. Wheel lists continue restoring the last used row.
- Fixed `KEYCODE_MEDIA_PAUSE` (127) and `KEYCODE_MEDIA_PLAY` (126) being collapsed into `Button.PLAY` in `DapControls`, which turned Pause into row select or a toggle. Dedicated Pause now only pauses and Play only plays in foreground and lock screen windows as well as `PlaybackService`.
- Unverified on hardware: real 480x640 device appearance, physical wheel/button navigation, row counts at device DPI/fontScale, lockscreen Play focus, and backup import/export UI.

## Lock screen player follow-up, unreleased

- Both windows share player settings, shell, cover tint, glass, song clock, status bar and DAP focus. The locked window keeps its unlock guard through dismissal. Fullscreen artwork and video playback can run while locked. Files, library tools, Draw and private menus require unlock.
- Layout presets now store mode and order, with fallback for older presets. The shared editor loads before the first deck frame and applies module order. Added provider, placement, preset and repeated lock lifecycle tests for quick CI. Fullscreen state survives screen-off, and volume keys can reach USB or cast before the deck draws.
- Device checks pending for each player in portrait and landscape, reduced motion, Deep Performance, screen cycles, rotation, pause and track changes, process recreation, keyguard, DAP keys, USB and cast volume. Launch remains limited to locking during foreground playback.

## YouTube Music likes, unreleased

- 2027-01-02: Sync likes is off by default and appears when signed in. Only new heart taps on YouTube songs can update that account. Local mode pauses sending. Turning it off or signing out clears pending changes.
- Live account and device checks are still pending.

## Direct USB playback on composite DACs

- 2027-01-02: The owner heard distortion on an Odo (31b2:2003) with ordinary and separated songs at 44.1 and 192 kHz. Direct USB now follows the speaker terminal's clock, checks its advertised range, selects idle before programming it and verifies it before and after selecting playback. An unconfirmed initial open falls back to Android. The probe and playback log record the clock and packet format.
- The Odo's 393-byte descriptor dump shows that 3.0.0 targeted microphone clock 3. Speaker interface 2 links to terminal 5, clock 6, feature unit 7 and output 8. Playback previously declined hardware volume when it saw the microphone unit too. The probe and live volume path now use the speaker unit only.
- Synchronous playback uses nominal timing. A partial underrun now fills its packet and only delivered source frames count. Tests cover both the Odo and the earlier single-clock DAC. Physical read-back, hardware volume and sound still need a retest.

## Mixxit+ Basic and model import

- 2027-01-02 Gemini Helium: Finished `tools/check_mixxit.py` and added it to CI (`mixxit-check`). All four pinned FP32 Spleeter graphs end in `Conv -> Sigmoid -> Mul -> Transpose -> Cast(fp32)` with zero negative or non-finite outputs (0.00% across silence, tiny, spike and loud probes; 65.6–76.1 dB SDR vs reference; 0.0 unity error). Tightened the estimate bound to `[-1e-2, 1e10]` (clamping tiny dips to `0.0`). Switched ORT to path loading with `mem_pattern=false`, `SEQUENTIAL`, `use_env_allocators=0` and 1 thread on weak devices (CI peak RSS dropped from 296.4 MB to 242.8 MB; 216.3 MB and 0.23 s for vocals-only vs 0.79 s for all four). Streamed `commit_stem` in Rust and closed sessions before commit. Added device gate (low-RAM, 128 MB heap class, 1.8 GB total RAM, threshold + 384 MB free, storage), partial file cleanup, multi-rate alignment/unity/sum/seek tests (44.1/48/96/192 kHz), `Compare original` toggle and `HigSlider` focus ring/repeat stepping for TV remote and wheel control. Full 4-stem Mixxit+ stays on TVs. Device playback, Y700/TV RAM and remote checks remain untested.
- 2027-01-02: Basic now verifies the download and converts one graph at a time to verified FP32. Existing Basic packs upgrade offline. Imports require FP32. Invalid output stops the split and logs a separate nonfinite stage. FP16 overflow is suspected. Y700 preparation and playback still need a device retest.
- 2027-01-02: Basic installed on the Y700 but FLAC preparation failed before the first saved split. The cause is unconfirmed. Whole FLACs now use the open file's duration when available. ONNX uses fixed direct buffers and reports failures by stage, class and runtime code in Playback & Crash Log. All four Basic graphs ran with synthetic input on desktop Java ONNX Runtime 1.20.0. Retest preparation and playback on Android.
- Added one Mixxit+ entry for eligible local songs. Basic downloads four verified ONNX graphs (78,856,560 bytes) at Best-Practice revision `486643021f18a4d057d282fff1d11b89a30e9887`. Deezer's MIT notice and conversion credits are in the app.
- Import accepts one self-contained Spleeter graph with four named outputs (96 MiB maximum), or four stem-labeled graphs (48 MiB each). Both use private storage and share the vocal engine.
- Rust applies 4096-point periodic Hann windows every 1024 samples at 44.1 kHz. A split uses 512 stereo frames and 1024 bins. All four estimates contribute to ratio masks, with the mean mask above the trained band. Preparation runs one graph at a time, waits for memory and cooling, and defaults to charging on slow devices.
- Verified file hashes, tensor names, dimensions and metadata. A synthetic stereo split through desktop ONNX Runtime 1.20.0 and the reference calculation reconstructed at -156.9 dB residual. Original TensorFlow parity, Android memory, separation quality and device playback remain unchecked.

## Android TV on feature/android-tv-4 (3.0.0 base)

- 2027-01-02 Gemini Helium: Merged `origin/main` (3.0.0, versionCode 211), kept both sides of `STATUS.md`. Fixed `Recently played` missing active/Up Next songs (restoring the Home cover shelf), fixed Recap singular/plural counts (`1 day`, `1 artist`), and added remote-friendly Full screen view on Now Playing (Back or OK exits, Left/Right seeks).
- CI run [53315063274](https://github.com/androidoreo8/Dazz-It-/actions/runs/53315063274) passed Rust checks, app tests, ARM64 and ARMv7 APKs (`021b9531`). Tested ARMv7 builds on a 1080p ARMv7 Android 14 TV using remote keys only: Leanback banner/launch, focus across Home/Library/Search+keyboard/Search online/Playlists/Recently played/Recap/Settings/Theme/Sources/Output/Sound/My devices/Widdit/Updates, EQ/Bass controls, Play/Pause/Next/Previous/Queue/Hold OK, Full screen seek/exit, clean Back exit with background playback, zero crashes. Left unchecked: audible sound, local music files, lyrics with a vocal track, Video mode (Performance mode defaults on for 32-bit TV), account sign-in, pairing/rooms.

## Android TV on feature/android-tv-3, unreleased

- 2027-01-02 GPT-6.3 Astra. Merged the 2.5.0 fixes. TV Home uses artwork, playback and first-run shortcuts. Home keeps four previews per collection and restores the recent shelf while history reloads. Search results show covers. Improved focus, keyboard cancellation, provider sign-in, player seeking, tone controls, album matching and device review. Wired TV pairing requires a private IPv4 address.
- The earlier build played online music on a 1080p ARMv7 TV. Both APKs built on 2d7c8168. Hold OK now times from key-down and detects delayed callbacks on release. The remote test now measures lazy rows after a page change and checks actual line height separately from horizontal ellipsis. CI rerun pending. Check remote, overscan, sign-in, pairing and playback on the TV. No local builds or device runs.

## Android TV on feature/android-tv-2, unreleased

- 2027-01-02 GPT-6.3 Astra. Continued the TV work on the 2.5.0 phone base. Shared APK per ABI, launcher and TV detection, wheel library and song actions, Home, recap, recents, playlists, keyboard and online search. The shared player drives transport, accelerated seek, lyrics, queue and optional video. Settings includes storage, embedded sign-ins, theme, sound, output, phone-scanned My devices pairing and sync, Widdit codes and ABI-matched updates.
- Performance mode defaults on for weak, low-RAM and 32-bit-only TVs. TV declines native DSD prompts. No changes to playback engines, fidelity or phone layouts. See [Android TV](docs/ANDROID-TV.md) for limits and checks.
- Added 960 by 540 dp Robolectric remote, focus, Back, text and phone routing coverage plus an ARMv7-only updater case. Verified source manifest, banner dimensions, Kotlin syntax and whitespace only. **Not built, tests not run, no device or TV validation.** CI must check compilation, merged manifest and tests. Real TV checks include remote focus, provider pages, keyboard, storage, pairing, rooms, video, ambient mode, background playback and ARMv7 installation and update.

- 2027-01-02 Gemini Helium: Added [docs/WEB-DESIGN.md](docs/WEB-DESIGN.md) for the static website (tokens, rules, inconsistencies, and ranked suggestions; docs only, no site or app edits).
- 2027-01-02 Gemini Helium: Applied approved website fixes on `feature/website-fixes` (WebP lightbox with PNG fallback keeping existing full-color RGB WebPs, ARIA tabpanel/arrow/Home/End keys, lightbox focus trap/Escape/inert, live reduced-motion listeners in `site.js`/`wave.js`, CSS fallbacks for backdrop-filter/color-mix/dvh/container queries, token/weight/glass cleanup, removed 01-05 prefixes and em-dashes, updated `docs/WEB-DESIGN.md`). Verified locally with Playwright Chromium and `node --check`; not published.

## Stable 3.0.0 (planned as 2.5.0)

- 2027-01-02: Owner approved the stable release. Candidate `c4c941d8` passed CI run 53286599126 (app tests, Rust checks, ARMv7 and ARM64 builds). Owner then asked for Widdit file matching (`feature/widdit-local-match`, Gemini Helium) in this release, so it was merged and rebuilt.
- Device checks on that build, Lenovo Y700 and Samsung A04: local and online playback, online songs changing in the background (two of three runs passed), online Widdit join, leave and own-song restore, matching settings cards.
- The one failed background change stopped the queue. YouTube began asking both devices for a verification check soon after. That is the likely cause, not proven. Consider one delayed retry after a passing network fault.
- `bb76e493` passed CI run 53292472782 as 3.0.0. Widdit guests now search songs only first and accept repeated titles or partial artists when lengths match within 3 seconds.
- On that build a guest found the host's file on YouTube, but YouTube asked both devices for a verification check, so hearing it is still unverified. Check again from another network.
- Casting was last checked on an earlier 2.5.0 build because the TV was in use. Online Widdit playback was checked on `f06c1b7c`.
- Later, not in this release: preset rooms, PC pairing, leaderboard signing, cast queue, slow-device scrolling, video bar trimming, Android TV.

Post-stable (`feature/video-bars`): auto-detect and zoom steady baked-in black bars on background music videos (skipped in Deep Performance and low-RAM modes) with pure Kotlin unit tests; device visual check unverified.

## Online Widdit song sharing for 2.5.0, unreleased
- 2027-01-02: Google sign-in, creating an online room, asking to join and approval all worked between a Lenovo Y700 and a Samsung A04 with two accounts and the new Firestore rules.
- Found there: an online guest could only play songs already in their own library. Guests now stream the host's online song from its checked YouTube, Spotify or Deezer id, never from an address in the room. Downloaded songs share their video id. Build f06c1b7c passed on both devices with two online songs: the guest joined partway through at the right place, paused within about half a second of the host, resumed, and followed a song change. A guest YouTube refuses stays silent and shows the reason; signing in to YouTube Music on that phone fixed it.
## Background playback and library fixes for 2.5.0, unreleased

- Online queue advances stay in the foreground through buffering and retries, with play counts deferred until progress.
- Playback service starts now post a notification even when Stop arrives before startup.
- Pause for Other Media respects the setting while calls and USB focus release still interrupt playback.
- Folder rescans check missing MediaStore IDs and remember folder imports separately from whole-storage songs.
- Found there: an online guest could only play songs already in their own library. Guests now stream the host's online song from its checked YouTube, Spotify or Deezer id, never from an address in the room. Downloaded songs share their video id. The new build is not yet tested on the devices.
- 2027-01-02: Unified settings and sub-page card surfaces onto `settingsRowSurface()` (`secondaryGroupedBackground` / nested `tertiaryGroupedBackground`, `ContinuousRoundedShape(HigRadius.group)`, no border), keeping popup glass and selected/error accents intact; pending CI and device checks.
- 2027-01-02 Gemini Helium: Fixed online Widdit guest restore/stop/checkpoint/no-play-count on leave/end/sign-out, detached leave write with timeout, transactional guest leave matching Firestore rules, cloud room creation history/echo seed, shared queue revert preserving newer snapshots, unknown-duration join seek clamp, live room resume `roomSync`, guest YouTube refusal handling, and damaged saved-views JSON fallback; awaiting CI and device checks.
- Review fixes: music-server advances buffer before playing or counting, blocked idle starts post no leftover notification, paused commands do not request `START_STICKY`, and empty `null`-intent restarts stop cleanly.
- 2027-01-02 Gemini Helium: online Widdit guests now search once for a host's local-only song using strict cleaned title/artist, edition and 3 s duration matching (cancelling on skip/leave, respecting Local Only, keeping library copies local, never opening room URLs or reporting lossless/Bit-Perfect); unit tests added, device check pending.


## Google Cast queue for 2.5.0, unreleased

- 2027-01-02 GPT-6.3 Astra. Google Cast appends one prepared song with a 20 s preload hint and its own receiver-only audio and cover URLs. The phone consumes its normal queue once on handoff. Rejected queues use single loads. Near the end, fallback polling drops from 750 to 150 ms.
- Not built. 54 standalone JVM tests passed with Cast 22.3.1 and substitutes for app dependencies. CI and real TV timing, cover display, playback controls and play reporting remain pending.

## Cast cover art for 2.5.0, unreleased

- 2027-01-02 Gemini Helium. Local cast songs now decode a memory-bounded JPEG cover (up to 720 px, max 512 KB, 1 s cap) via `ArtworkLoader` and serve it from `CastMediaServer` under its own unguessable path, only to the receiver's address, with the same lifetime as the song's stream and CORS/CORP headers for the Cast receiver.
- Google Cast adds the cover to `MediaMetadata` images, UPnP DIDL adds XML-escaped `<upnp:albumArtURI>`, preloaded next songs carry their own cover, and YouTube songs pass only clean public `https://` artwork URLs (no query, fragment, port override or credentials). Private server cover URLs, file paths and sign-ins are never exposed, and missing/failing covers never stop audio.
- Focused unit tests added in `CastMediaServerTest`, `CastProtocolTest` and `CastHandoffTest`. Not built or run locally (CI pending); real TV verification pending.

## Scrolling fixes for weak devices (2.5.0), unreleased

- 2027-01-02 Gemini Helium. On `perf/weak-scroll-1` (from `release/2.5.0`, because `perf/weak-scroll` was already checked out in another worktree). Not built or measured.
- Capped remote cover decode sizes in `StitchTrackArtwork`, Home song rows, on-ramp mixes, Rabbit Hole cards and hero cards via Coil `ImageRequest` (`Scale.FIT`, capped by `stitchArtworkMaxPx`).
- Moved CoverFlow and Wheel per-frame scroll reads into `graphicsLayer`, stopped `PovCylinderLibraryStage` from recomposing/formatting its angle every frame, skipped per-row `BLUR`/`FROSTED_GLASS` card blur on weak chips, and cached `LIQUID_GLASS` sheen and Door Flip glow brushes.
- Cached custom-playlist source URI readability probes (`LruCache`), added missing lazy list `contentType`s on Home and Folders, cached the on-ramp scrim brush, dropped `String.format` from `formatDurationMs`, and paused `XmbPspGoWallpaper` waves while scrolling on `isLowRamDevice` devices only.

## Privacy and safety fixes for 2.5.0, unreleased

- 2027-01-02 Gemini Helium. Hardened the InnerTube login WebView (`https` and `about:blank` only, file/content/database/mixed-content disabled), excluded `last_playback_diagnostics.txt` from backups, trimmed Discord diagnostic logs to status codes/event types, redacted URLs, emails, paths and long tokens from crash logs, stopped Widdit from falling back to email local parts, restricted Widdit release error logs to class/code, enforced the Web Module size cap while reading streamed/chunked bodies, and hardened the leaderboard worker (`Object.hasOwn`, 2 KiB submit cap, optional `MATCH_RATE` limit).
- All 29 leaderboard worker Node tests passed. Focused Kotlin unit tests added; Android/Rust builds, tests, R8 and device checks not run.
- 2027-01-02: Moved "Filter AI music" and "Reset AI filter allowlist" from Advanced to Library settings, renamed Player UI/Library Interface/Widgets UI page titles to Player/Library/Widgets (keeping old names in search keywords), removed the duplicate Player group heading; not built.

## Small app issue fixes on `fix/small-issues`, unreleased, not built

- 2027-01-02 Gemini Helium. Fixed six small issues from `next/251` (`ee850b78`), one commit each. No Gradle/Cargo build, test run, push, or device check was performed (CI compiles later).
- Full-screen player focus (`MainActivity.kt`): blocked background focus entry and cleared existing focus when the player expands even on non-DAP hardware keyboards, so Enter cannot activate the hidden Home button behind it.
- Library A–Z rail (`LibraryScrollbar.kt`, `LibraryArcViews.kt`): added `computeMaxVisibleRailLetters` so short landscape/DAP heights (e.g. 320 dp short side) and larger font scales show fewer evenly spaced letters down to 1 or 0 instead of crowding or overflowing.
- Album/artist/playlist long-press menu (`LibraryScreen.kt`, `SpotlightContextMenu.kt`, `DazzitSessionAndVisuals.kt`, `DazzitViewModel.kt`): Edit Tags now opens all editable tracks, Share shares a plain-text summary of the whole collection (up to 50 tracks), and the per-track star rating row and single-song recovery actions are hidden for collections.
- Stream Info (`NowPlayingComponents.kt`): shows the real Widdit room / DAC It! stream badge (never claiming Bit-Perfect and without inventing an `OutputStatus`) and Sink label when `rust-core/src/fidelity.rs` reports `IDLE`.
- Faded player controls (`NowPlayingComponents.kt`, `AnalogPlayerChrome.kt`): stopped resetting `controlsVisible`/`textVisible` on track change so faded controls stay hidden.
- Popover menu contrast (`HigMenu.kt`, `PopupBackdrop.kt`, `HigTokens.kt`): enforced a `0.86f` minimum menu tint alpha across `Daxx`, `Obby`, and `Pixel` via `PopupGlass(menu = true)` without changing sheet/dialog glass opacity.
- Added JVM unit tests in `ExperienceOverhaulTests.kt`, `SmallIssuesFixTest.kt`, and `PopupAndPlayerPerformanceTest.kt`.

## Labels, alignment and polish pass, unreleased (not built)

- 2027-01-02 Gemini Helium (`polish/labels`). Removed developer terms, raw enum names, and slash or dash dividers from user-visible labels across UI components, screens, helpers, integrations, notifications, and widgets.
- Centered text inside pills and chips (including `Surface` pills expanded to 44–48 dp interactive size), added ellipsis for narrow screens, and raised touch targets to 44 dp in `AbCompareSheet`, `EasyEqTab`, `FreeformLayoutOverlay`, `PeqScreen`, `PlayerUiStudioControls`, `StreamingHomeCards`, and `WheelShell`.
- Unified naming (`Dazz It!`, `Dazz Wazzit!`, `YouTube Music`, `Widdit Room`, `Sign out`, `Favorites`, `analyzing`).
- Not built or tested on device here (no Gradle or Cargo run). CI compile check pending.

## Presets for rooms and Dazz Me! menu, unreleased

- 2027-01-02 Gemini Helium. Listening presets now save, apply, share and back up Dazzmosphere (speaker placement only) and Dazzhhh (switch and strength only) on headphones using `dazzit-music://share/v2/settings/...` query fields. Personal ear fit, noise readings and microphone sound never enter presets or shared codes. Old v1 presets and shared codes still load and leave both tools unchanged; unknown newer v2 query fields are ignored; older backups without `listeningPresets` keep existing saved presets.
- Applying a preset never starts the microphone or asks for its permission by itself. Dazzhhh stays off unless the user opts in with headphones connected and microphone permission already granted. `rust-core/src/fidelity.rs` is untouched. Added unit tests in `ListeningPresetTest` and `BackupRoundTripTest` covering old format, round trip, unknown fields, missing permission, non-headphone output and backup sanitization.
- Redesigned only the Dazz Me! menu (`Page.Menu` in `DazzMeHub`) with existing `ui/hig/` cards: two columns on wide screens, one column at 320 dp, existing icons, the stored Dazz Off! best result when available, 44 dp+ targets, reduced motion and deep performance honoured, same look across Daxx, Obby and Pixel shells. Source checks only; not built, CI and device checks pending.

## PC receiver approval and listener binding, unreleased

- 2027-01-02 Gemini Helium. When no PC address is entered, the DACIt PC receiver now asks on the phone with Allow and Deny before accepting audio, commands or capabilities. Approval lasts for the active session, waits up to 40 seconds and allows one pending computer at a time. A manually entered address counts as approval. Existing PC senders and the BPA1 header are unchanged.
- DACIt and Widdit TCP listeners (and DACIt UDP audio) bind to the active Wi-Fi or Ethernet address when no other local hotspot, tether or Ethernet interface is present, falling back to wildcard otherwise. Broadcast discovery stays on wildcard so discovery continues to work.
- Added unit tests in `DacItTransportTest.kt`. Source review and line-ending checks only; not built or tested locally. CI and two-device checks pending.

## Leaderboard signing and Widdit rules on `fix/server-trust`, not deployed, not built

- 2027-01-02 Gemini Helium. Added optional ECDSA P-256 verification on `POST /submit` with nullable `public_key` and `last_sig_ts` columns (`leaderboard-worker/migrations/0001_leaderboard_keys.sql` for live D1 databases; `schema.sql` updated for new databases). Signed submits check a canonical timestamped payload, reject stale, future, or repeated timestamps, and bound listening-time jumps on claimed rows; earlier app builds keep updating unclaimed rows only.
- `CloudflareLeaderboardClient` now signs submissions with an Android Keystore `secp256r1` key, keeps existing `deviceId` values on upgrade, rotates on key loss, and excludes `dazzit_cf_leaderboard.xml` from backup. All 29 Node Worker tests pass, including the additive migration and shared P-256 vector. `LeaderboardSigningTest.kt` uses the same vector but was not compiled or run here (no Gradle build in this pass).
- Tightened `firestore.rules` so `memberNames` values are strings up to 80 chars, a leaving guest can remove only their own `memberNames` entry, new rooms start with an empty `sharedQueue`, appends validate all nine queue-item fields and bounds, and removals only shrink using existing entries. Checked every write in `WidditRepository.kt` (`createRoom`, `requestJoinRoom`, `cancelJoinRequest`, `approveJoinRequest`, `declineJoinRequest`, `updatePlaybackState`, `updateSharedQueue`, `setAllowGuestControl`, `leaveRoom`, `closeRoom`; unchanged from `release/2.5.0`). Rules were not run against a Firestore emulator or deployed.
- Deployment steps are in [docs/LEADERBOARDS-SETUP.md](docs/LEADERBOARDS-SETUP.md): additive D1 migration, Worker deploy, Firestore rules publish, then Android app release.

## Status pills for 2.5.0, unreleased

- 2027-01-02 GPT-6.3 Astra. Notifications and Cast share one top pill across Daxx, Obby and Pixel. Notifications take priority. Long speaker names leave room for Stop. Output, Widdit, reconnect, mixer and lyrics notices use the same styling. Compact badges share spacing and type. Playback and fidelity wording are unchanged.
- Added layout tests for 320 and 384 dp widths, including notification swaps, ellipsis and the Stop target. Source, syntax and whitespace checks only. CI builds, tests and device checks pending.

## Cast fixes for 2.5.0, unreleased

- 2027-01-02 GPT-6.3 Astra. Connecting restarts Google Cast discovery for up to ten seconds. Matching TV addresses show Google Cast first and reveal DLNA on connection failure. Paused songs show a Play hint. Only Mirror screen opens Android mirroring.
- Both routes prepare the phone's next choice in the last 25 seconds and replace the song directly. DLNA retries with Stop on refusal. Volume keys and sliders show the latest request immediately and then check the speaker.
- 13 standalone offline JVM tests passed with fakes. Checked the Cast controller against cached Android and Cast SDK APIs with stand-ins for track and source classes. Full build, R8 and live TV checks are pending, including song transitions, late connection, receiver volume and play counts.

## Playlist sync for 2.5.0, unreleased

- 2027-01-02 GPT-6.3 Astra. Sync keeps existing playlist rows when a song is unavailable. YouTube and Spotify collections help match incoming songs without adding those collections to the journal.
- 12 standalone JVM tests passed with Android and native dependencies isolated. Full build and two-device checks pending.

## Widdit fix for 2.5.0, unreleased

- 2027-01-02 GPT-6.3 Astra. Offline guests and the host monitor now start and refill at 400 ms of audio, up from 50 ms. Both sides need the update for matching timing. A beta.2 peer can still join but may play about 350 ms ahead of the updated side. DACIt Stream settings and the wire format are unchanged.
- Guests see just the album and a notice only for repeated output skips during steady playback. Five standalone JVM fallback tests passed, including simulated 200 and 250 ms delays. CI builds, native tests, R8 and two-device timing and listening checks pending.

## Video mode on `feature/video-mode-2`, unreleased

- CI on `3bb332f1` reported four MusicVideoTest failures. Switched the class to Robolectric SDK 35 for Android JSON parsing. The two null sessions also pass through this parser, where the framework stub exception becomes null. Assertions unchanged; CI rerun pending.
- 2027-01-02 review fixes by GPT-6.3 Astra: clip fallback respects Match Canvas for All Tracks. Artwork keeps the Spotify song ID, follows a changed YouTube match, checks featured credits and retries when the network allows it without resetting the two-request limit. Video follows effective speed, honors Android Remove Animations and seeks once to the final frame. Focused tests added; source and whitespace checks only. Builds, tests and device checks deferred.
- 2027-01-02 GPT-6.3 Astra. Track Artwork Video keeps Off and existing clip-first choices. Music video tries the song's own moving picture or an official match, then a clip and cover. Matching cuts follow playback within a three-second length tolerance. Longer edits run independently. The editable Video action and fullscreen picker share one setting across shells. Landscape artwork fits the screen.
- Full videos use one muted decoder and bounded memory reads. A guest media refusal or expired link can use the remaining player request, with two total per song. Song audio, cast, shared preset and device sync formats stay unchanged. Local backups retain both choices. Imported looks cannot grant video or data permission.
- Source and whitespace checks only. Focused tests added but builds, tests and phone checks were explicitly deferred. Verify on armv7 and armv8 with a full video past the first megabyte, slow and metered links, seek, pause, repeat, speed, track changes, screen off, rotation and all shells. The earlier A04 media 403 was on a direct signed URL. Its precise server-side cause is unconfirmed.

## After `v2.5.0-beta.1`, unreleased on `candidate/nightly-9`

- MQA by GPT-6.3 Astra. The shared codec badge checks local FLAC tags when shown and lists the original rate if known. Existing libraries need no rescan. Names alone no longer trigger the label. Playback and fidelity are unchanged. Rust and Android tests added. Binding generation, builds, tests and phone checks pending.

- Online Dazz Off by GPT-6.3 Astra is merged and hidden. Five shared song-title clues, invite codes, rough skill matching, timed server scoring and reconnect use the existing Widdit sign-in. The button needs a build address and the Firebase config. Server tests, app tests and both phone builds passed in run 53241148526. Nothing is deployed. [Owner setup and phone checks](docs/DAZZ-OFF-SETUP.md).

- 2027-01-02 Dazz Off pre-deployment review. Fixed guest retries, waiting seat renewal, answer taps during a countdown refresh, account limits before Firebase lookup, and room cleanup and score retries during D1 outages. All 26 Node tests passed, including two schema runs over an existing leaderboard row in local SQLite. Public board and submission handlers unchanged from `9128e485`. No deployment, live configuration check, Android build or phone test in this review.

- 2027-01-02: the owner wants a stable release. `release/2.5.0` (build 210) is beta.2 plus bug fixes, Video mode and MQA tags, at the owner's choice. Not published. Waiting for the Video mode fixes, phone checks and two-device checks.
- Published `v2.5.0-beta.2` (build 209, commit `b4a3686b`) on 2027-01-02. Release run 53266105801 passed every gate and attached both APKs and the add-on. Next: Video mode on `feature/video-mode-2`, MQA tags on `feature/mqa-tags` (checks green, run 53265023577), then Android TV. Any further release needs new approval.
- 2027-01-02 on 2.5.0 build 210 (`c2ffed2b`, full CI run 53269108361 passed): full-length Music video plays on the A04 in step with its song through a seek, a pause and sideways. A04 and Y700 offline Widdit: approval, song and cover, guest pause and resume, song change and leaving all work, but the guest had about 20 short audio gaps in two minutes on Wi-Fi. Fix in progress on `fix/widdit-gaps`. The Cloudflare server now has the Dazz Off! match code and tables. It stays off until its Firebase secrets are set. Released builds have no `google-services.json`, so Google sign-in and online Widdit rooms do not work in them yet. Still to check: My devices, Cast, online Widdit, online Dazz Off!.
- 2027-01-02 A04 pass on build 209: My devices up to its code, Draw sharing, presets, challenge code, playlist create and delete, tape playback, reduced motion, settings search and all three shells. It found and fixed the Iz Dazz It? answer behind the keyboard, artwork video vanishing on a seek, a squashed Obby play button, Draw light edges and a cut-off playlist label. GPT-6.3 Astra reviewed the fixes and caught four video edge cases. Unproven: a full-length YouTube video in step with its song (YouTube answered 403), and anything that needs two devices. MQA tag detection continues on `feature/mqa-tags` for after beta.2.
- Build 209 is `v2.5.0-beta.2`. An earlier full run, 53214894951, passed every gate before the last sync changes and online Dazz Off were merged.
- Verified on the A04, 2027-01-02: Book and Card Deck stand clear of everything sideways, rolling covers follow the finger and settle both ways, a mixed ten pull brought an online song, and Dazzmosphere and Dazzhhh stay locked without headphones. Fixed from that check, not seen on a phone yet: the cut-off microphone note, settings search missing Library UI Studio by name, and a hard edge on Draw's light.
- Not checked on a phone: My devices, sharing a Draw card, playing a tape, buttons or a wheel in the new views, reduced motion, and the Obby and Pixel shells.
- My devices sits beside Backup and restore in Advanced. After pairing, library edits are noted off the main thread, and plays are only counted when a sync or history backup starts. Follow-up by GPT-6.3 Astra, reviewed and adjusted by Claude Opus 5.6: recoverable undo, missing songs as rows, syncing with a VPN on, and a fresh review when something changed. Needs two phones to check. See [device sync](docs/DEVICE-SYNC-PLAN.md).
- Owner decisions 2027-01-02: beta.2 is approved and aims for stable-ready, with every parked idea before Android TV. "Release now" from the owner ships what is ready and moves the rest later.
- Startup profile shipped. Verified on the A04: content shows after 1.4 to 1.5 s once Android has compiled the profile, 2.9 to 3.3 s right after a sideload.
- Widdit: the host's pause, seek and skip reach the room, a cancelled request stays cancelled, and only the server can end a waiting request. Needs two phones to check.
- Backup also keeps MixxIt! switches, Draw sounds, keep screen on, auto pause rules and the update channel, and checks a file before changing anything. Device check pending.
- Rolling cover drum: Player UI Studio, Default, Artwork. Verified on the A04.
- Review by GPT-6.3 Astra merged: Wheel and Tray carried over and shared correctly, Mixtape stays inside the open category and available files, screen reader page actions, Book and Door Flip alignment. About 3,500 lines of unused code removed.
- Seen sideways on the A04: the mini player covered Card Deck, Door Flip, Book and Default. Fixed and verified there.
- Merged: Dazzmosphere, YouTube songs on Google Cast, online and mixed Draw, player features inside Widdit, and Dazz Me extras (named presets, Draw and Listening Pressing cards, same-songs challenges for Iz Dazz It?). Lyric posters and choosing backup parts already existed. Sending song files between devices waits for device sync stage 2, because DACIt carries sound, not files. Device checks pending.
- Merged: Mixxit+ core (hidden until a good, clearly licensed, phone-sized separation model exists) and Dazzhhh, noise compensation from the phone microphone on headphones only. The microphone sound is never saved. Listening checks pending.
- Moved after beta.2: word-timed lyrics, because no small licensed model has measured timing yet ([research](docs/LYRIC-MODELS.md)), and online Dazz Off, which needs the owner to set up the server and Google sign-in.
- Dazzmosphere is off by default beside Crossfeed. Each headphone output can save a speaker layout, light reflections and an ear fit in the equalizer backup. Match my ears replays a six-second phrase with three fits. The Rust chain replaces crossfeed while active and reports processing. Passive headphones on the same jack or DAC share the same fit. Source review only. Builds, binding generation, tests, listening and device checks are pending.

- Dazz Draw defaults to This phone and adds Online and Mixed. A guest or signed-in recommendation batch stays in memory while Draw is open. Local mode disables online pulls. Hidden, unavailable, explicitly disliked and one-star-or-lower songs are excluded. Mixed Queue is required to play or add a mixed batch. Selection, filter, request-limit and fallback tests added. CI and device checks pending.
- Google Cast and UPnP now relay public YouTube audio through a receiver-only phone address. Google prefers AAC with Opus fallback. UPnP uses AAC. Added range, renewal, receiver and format tests. Source review only, pending CI and speaker checks including seeking, queue changes and Local mode.
- Widdit player integration by GPT-6.3 Astra. Shared requests lead the host queue, MixxIt! publishes at handoff, and guest controls follow room permission. Normal speed and pitch are temporary. Offline rooms use one song at a time. See [Widdit features](docs/WIDDIT-FEATURES.md). Source review only. Build, JVM tests and two-phone checks pending.

- Beta 2 performance work by GPT-6.3 Astra: XMB builds its mesh in one pass per ribbon at the existing frame rate. Default arcs and the letter rail update less often during scrolling, cover preloads match card limits, and the mini player and navigation bars do less work. Source review and separate checks of mesh coordinates and card ordering passed. CI, visual checks and A04 frame times pending.
- Text dividers such as slashes and dots removed app-wide. Iz Dazz It? no longer flashes the answer and its play button is silent.
- Dazz Draw: stronger opening, bursts and card landings with a sound per tier. Verified on the Y700: a ten pull kept the music playing and took no audio focus. Not verified: the sounds by ear, gold, landscape. The fix for sparks freezing on a card is not device checked.
- New library views: Mixtape and Book. Card Deck rebuilt (pull left for the next song, right to take the last one back). Door Flip gains shade, light and handles. Wheel is now a style inside Default, and CD Tray a variation inside CD Player; old choices move over. Verified on the A04 in portrait: all six open and follow the finger, Mixtape keeps, swaps and saves, Lid and Tray switch. Fixed from that check, awaiting a build: Door Flip opening too fast and sitting under the letter strip, faint seams on a bending Book page, the tape title over bright covers. Not checked: landscape, tablet, wheel, reduced motion, other shells.
- The launch intro is gone (owner request, fastest startup). The app stays on its wallpaper only until saved settings and library are read, then shows at once.
- Holding a playlist, album or artist no longer offers "Remove", which took its first song out of the library. Playlists offer "Delete playlist" instead.
- Card Deck draws fewer covers and shadows after measuring 150 ms per frame on the A04. Remeasure pending.
- Work by Claude Opus 5.6, with the original Draw effects by GPT-6.3 Astra.

## `v2.5.0-beta.1` (build 208, replaces the unpublished nightly.9)

- Published 2027-01-02 (local time) as a pre-release after run 53182722066 passed every gate; both APKs and the YouTube add-on are attached. Notes cover everything since v2.0.0-beta.3 with credits per model. Not checked: Draw sounds by ear, rarest pulls, landscape, a real wheel player, a real USB DAC. Next: remove slash and dot dividers across the app.

- Verified on the Y700 (CI builds `c071e654` and `2834fb8b`, all tests green on the second): Library views centred, one background wave in Card Deck, waves keep moving, real folder names for songs from Android's media list, Dazz Draw from a hold on the Player tab with a pull that returns a song even when the whole library is queued, play mode button keeps the song (paused), Repeat One skip restarts without a disc change, normal skip still changes the disc, studio previews for five styles, grouped Player display sheet. CD Tray portrait centred. Not yet: listening checks of the shared Rust EQ and effects engine, other player styles, landscape, phones.
- Verified on the Y700 and A04 (builds `b1fe50b0` and `43cd1c6d`, all tests green): quarter-star rating from a hold on play (3.25 kept, playback untouched), the liquid mini player seekbar, Dazz Draw entry, a ten pull, skip and results grid, and the Dazz Wazzit! record: unwrap, disc, back cover, share preview and hidden names. Not yet: single pulls with gold or violet, draw sounds by ear, landscape, 480x640, the wheel.
- Background waves follow the bass hits and energy of the song (Move with Music, off by default on weak chips). The app's own output level only, no system audio capture.
- Next, after this beta: remove text dividers such as slashes and dots app-wide.
- Settings sheets group related controls and sliders. Library Indexing and Add & Scan count device tracks only. Build and compact-screen checks pending.
- Dazz Wazzit! Card now opens a record sleeve made from local or cached covers. Turn it over for the songs and credits, or preview a PNG and hide names and covers. Totals QR format unchanged. Source reviewed only; CI, touch, wheel, memory and device checks pending.
- Player UI Studio now scales the real music players with saved layouts, artwork and lyrics. Preview controls are silent, rhythm previews stay still. Build and device checks pending.
- Changing the play order keeps the current song and the listener's queue. Smart DJ lines up its picks behind them.
- A skip with nowhere to go (first song, a single song with no queue, Repeat One, Repeat All around one song) stays on the song: no random pick and no deck animation. In Repeat One it starts the song again. Tests added; build and device checks pending.
- Dazz Draw now opens from the held Player control, including the wheel list. Pull one record or up to ten different local songs, reveal each cover or skip to the best pick and the grid. Verified the nine original effects at 205,240 bytes total with a peak of -7.54 dBFS. Selection tests added. Build, tests, rotation, sound and compact-screen checks await CI and devices.
- The function audit's fixes for Widdit follow, player shortcuts, Pidazz It!, the MixxIt! pair editor and smart queue order are merged. Not device tested.
- Reviewed all 11 player layouts and corrected cover, deck and inset alignment. Enlarged navigation, chapter and layout editor targets and let tutorial buttons grow with text. Build, tests and compact device checks pending.
- Offline analysis moved to Rust with Android decoding and cache v3 retained. Verified by source and signature review only. Numerical parity, memory use and cancellation remain assumptions pending CI and device checks.
- EQ/effects: verified equations, routing and Rust formatting in source; mono/stereo PCM now uses Rust except residual pitch shifts, unsupported rates or missing bindings. Sound match, bit-exact bypass, allocation cost and both ARM builds await CI/device checks.
- UI source review only. Home account controls and Pixel tabs reserve more touch space. Settings, navigation, Output, Widdit, DACIt, Library, search, recap and Dazz Off! expose clearer names or selection states. Build, TalkBack, wheel and compact screen checks pending.
- Share lyrics: pick up to six lines, then Image or Video. Videos are 1080x1920 at 30 fps (720x1280 if the phone refuses), drawn through the encoder's own surface. Words light up at their real time when the lyrics have it, otherwise evenly. Lines that follow each other play through without cuts. Export shows a percentage and can be cancelled.
- Video sound is on by default for timed lyrics. Rust decodes the chosen lines (FLAC, WAV, DSF, DFF and the rest it reads; DST is not supported), eases both ends, and Android makes 256 kbps AAC. An online song uses the same recording from the library when there is one, or a file the listener picks. No streamed sound is captured or fetched.
- Fixed in code, device check pending: after a cold start Home (and Settings) stopped updating, so the mini player kept the old song and search stayed under the keyboard. Seen every time on the Y700 and A04 with nightly.8; opening Library and going back cleared it. Assumed cause: the first page's measuring container. It is replaced.
- The player's minimize button sits on the same line as the other bottom buttons.
- Big Words lyrics: the dark tone reaches every edge in the full lyrics window and is gone beside the player, the bottom no longer fades, and the second line sits higher.
- Stopping auto-scroll and starting it again now scrolls the original lyrics line by line, without guessed word times and without the chosen style (Spotlight and the others). It lasts for that song. Lyrics tools has "Back to my lyric style".
- After a refused YouTube link the next try uses a new guest ID, two tries at most (owner approved). Still to prove: a song playing past two minutes on a refused ID.
- From the function audit, merged and not device tested: tag, lyric, playlist and speed dial data loss (D1-D7); refused links renewed by identity, complete downloads only, network quality limits, Repeat All order, DJ refills, Radio races, Mixed Queue rules, and USB reopening for wider audio (Y1-Y5, P1-P3, U1). Not done: U2.
- Song menu now lifts the pressed item, keeps grouped actions inside the available screen and supports hold & slide. Placement and hit tests added. Build and device checks pending.
- Edge Deck in portrait: with lyrics the record ends at half the height and the lyrics get the lower half; without lyrics it grows to about 1.8 screen widths, in the middle.

### Quarter-star ratings on `star-rating`

- Hold play/pause and slide or tap across five stars. Lifting without choosing keeps the current rating. The song menu, minimum rating filter, saved views and App data backups support quarter stars and older whole stars.
- Checked the geometry separately at 320, 384 and 640 dp and in landscape. Added gesture, migration and backup tests. Build, test run, TalkBack, touch, haptics and wheel checks await CI and devices.

### Pre-beta function audit, 2027-01-02

Source review on `audit-function` from `dd0bfab6`. Steps below describe the failures before the fixes. Locations refer to the reviewed branch. Added regression cases for queue order, MixxIt!, sleep, lyrics, backups and Widdit. No build, test run or device use in this review.

| Priority | Steps to reproduce | Fix and source |
|---|---|---|
| High | Open “Better lyrics found” on line-timed lyrics, wait for word timing to arrive, then tap Replace. The file could receive a different version from the one offered. | `c10fdabc` ties both decisions to the visible song and original lyrics, including while scrolling. `LyricsComponents.kt:479`, `DazzitLyrics.kt:55` |
| High | Set Sleep and let it expire while a stream is loading, the deck is starting or the DAC is changing rates. Playback could start after expiry. | `aa060b43` cancels delayed play or finishes loading paused. `DazzitSessionAndVisuals.kt:757` |
| High | Open Output → Widdit → Online → Custom server, enter `ws://`, then start a party. Building the request threw an exception. | `50282854` validates the full address before host or join. `WidditWebSocketRelay.kt:16` |
| High | Request a room, edit Up Next while waiting, get declined or cancel, then join and leave another room. Old songs could replace the edited queue. | `e5c325c8` saves the queue at entry and ignores late relay messages. `WidditSessionController.kt:490,569` |
| High | Join a playing Widdit room from a paused song. A change could pause the new song, or seek the old one if the song was missing. | `9b8d1ee6` binds position and play intent to the match. `DazzitCast.kt:22` |
| High | Swipe for Pidazz It! and immediately skip or pause during the search. A late match could start the old song again. | `80442cae` checks the playback request and corrects the local search description. `DazzitSessionAndVisuals.kt:476` |
| Medium | In Live MixxIt!, turn on Smart queue order with analyzed songs. Nothing sorted. In Smart DJ, tap Queue → Match, then Next. Playback could ignore the sorted list. | `a1bd57de`, `6b46fde4` use the same order for display and playback. Automatic matching runs on enable and song changes. `DazzitStartupInit.kt:48`, `PlaybackQueue.kt:30` |
| Medium | Play the second of three songs in Sequential with Auto Continue on and Up Next empty. Open MixxIt! and save. The player paired song two with itself. | `1e77acf6` follows the playback preview and blocks saving placeholder pairs. `PlaybackQueue.kt:180`, `DixxitMixerSheet.kt:99` |
| Medium | Select Dazzle and tap Queue, Lyrics or Output on a widget, or assign Sleep to a notification shortcut and tap it. The player opened without the action. | `510a79ce` routes the shortcut to the existing controls. `AppleMusicNowPlayingScreen.kt:308`, `PlayerShortcuts.kt:44` |
| Medium | On Default, Cover Flow or a mechanical player, tap More → Rive. Nothing opened. | `296f091e` opens Library → Playlists like the Rive widget. `XmbNowPlayingScreen.kt:279`, `CoverFlowNowPlayingScreen.kt:266`, `AnalogPlayerChrome.kt:378` |
| Medium | Change notification shortcuts and button positions, export Settings, change them again, then restore. The later values remained. | `d00d3634` restores the saved shortcuts and positions. `BackupActions.kt:58,228` |
| Medium | Check for Nightly updates on a slow connection, switch to Stable before the result arrives. A nightly could still be offered. | `6cc2ad1c` drops stale results at startup and in Settings. `StartupUpdateCheck.kt:59`, `SettingsAdvancedAndDiagnosticsSections.kt:384` |
| Medium | Select a PCM → DSD ratio or enable Direct Source Stream and play another song. Neither choice changes playback. | `7adf116a`, `80442cae` clarify the saved-only settings. Processing and automatic source selection remain unimplemented. `SettingsAudioAndDspSections.kt:322`, `BackupAndUpdaterCards.kt:88` |

**Open before beta**

- High. Host an online Widdit party and use the ordinary player to pause, seek or skip. No caller sends those actions through `WidditSessionController.kt:351`. Shared queue selections have their own path. Sending live changes needs a two-phone check for messages echoing back.
- High. Join a cloud room, tap Cancel Request and look at the host's pending list. `WidditSessionController.kt:232` stops watching locally and leaves the request on the server. Host approval writes membership before the approval result in `WidditRepository.kt:167`. Cancellation and approval need one consistent server operation.
- Medium. Export Settings with a custom update channel and MixxIt! switches, change both and import. Those separate stores remain outside Settings backup (`GitHubReleaseUpdater.kt:77`, `DixxitMixStore.kt:432`, `BackupActions.kt:156`). Portability of release channels and automatic playback choices needs a product decision.

Device checks in order — validate lyric file contents after rapid skips and upgrades, test sleep during buffering and DAC relock, check two-phone Widdit and Cast, then verify MixxIt!, updater, backup, shortcuts, rotation and process restart across phone, tablet and wheel. Check lossless → YouTube → mixed output with a DAC. No new false Bit-Perfect path was confirmed in the inspected code.

### Owner requests, 2027-01-02

- Library Folders is one flat list again: every folder that holds songs is an equal entry, however deep it sits, with its own songs only and its location underneath. Going back returns to the same row. Tests added; device check pending.
- Dazz Draw opens full screen. Pull the record, tap it or press OK to pick a song. The colour and odds reflect the songs still eligible in this view. Tier tests added. Build, tests and device checks pending.
- Needle down means the record can't be turned. It gives a little under the finger and springs back while the spin and the song carry on. Verified on the Y700 by measuring frames: Edge Deck and Full Platter keep the same speed through a drag. On the Edge Deck a record swipe no longer changes the song while playing, same as Full Platter.
- Reading lyrics in the immersive view: scrolling stays there, Back brings the controls back. Verified on the A04 (line by line) and the Y700.
- Lyrics order: word timing, then line timing, then plain text, whether from the song or online. A better online version takes the place of the song's own lyrics on screen only. "Better lyrics found" offers Replace or Keep mine; files change only after Replace. Timed lyrics are replaced only when the lines match.
- Swiping the full player's play button right is the next song, left the last one, like the mini player.
- Library: cards, lists and folders run behind the bottom buttons in every view, no flat cut above them or beside the letter strip. The mini player is as tall as the buttons beside it. The page bar takes the cover colour like the bars around it.
- Online songs now show their cover on records, tapes, discs, the 3D wall, batch selection and the other places that only looked inside the file.
- Advert text seen in HUMANLIKE's lyrics is in the owner's own `.lrc` and tag. Left alone as asked.

### Edge Deck in landscape (`feature/edge-landscape`)

- After all controls fade, main lyrics take the right half. Without lyrics the left-cropped record grows across the split. Tap the arm, press D-pad centre or Enter, or use TalkBack to return.
- Verified by arithmetic at 2340x1080, 2560x1600 and 640x480 that the settled arm and outline fit both layouts. Added geometry tests for CI. Nothing compiled or run on a device.
- Assumed the measured layout and gestures match on hardware. Check late lyrics, arm taps and drags, record swipes and scratches, Hint Highlights off, reduced motion and deep performance mode.

## nightly.8 candidate: what is proven so far (`candidate/nightly-8`, 2027-01-01)

- Verified on the Galaxy S24, signed in, build `2dafce43`, add-on not used: YouTube search, two Kevin MacLeod songs (CC BY) playing inside Dazz It!, a jump to 38 seconds, and playing on with the home screen in front. No crash. This is the first time YouTube is proven inside the app.
- Verified on the same build: the Edge Deck fades, moves and grows, and a tap on the tonearm brings the controls back. The outline was loose around the arm and is redrawn since (not seen yet).
- Verified on the S24, build `b80f45bc`: 25 similar YouTube songs joined the queue in Shuffle and the next one started by itself; swiping the full screen button turned the screen left, right and back; Open Reel fades, grows and comes back with a tap, in portrait and landscape.
- Found there and fixed since, not run yet: similar songs never joined in Smart DJ, or when Play was pressed while the account was still loading; the album line could show raw data; queue rows had no online covers; a tap beside the faded reels opened Stream Info; the minimize button covered the lyrics bar in landscape.
- New, not run yet: in the immersive view the cassette, reel, CD and Full Platter machines keep to the upper half when the song has lyrics and take the whole screen when it has none. The Edge Deck keeps its approved golden-ratio place.
- Removed at the owner's request: the Smart DJ mood tags on the players ("Deep Textures" and the others) and the Discovery/Library tags in the queue. Smart DJ still opens from the action dock or More.
- **YouTube cut-off, cause found from a PC:** some guest IDs are refused (403) for every byte after about the first 1 MB, in Opus and AAC, and a new link for the same guest ID is refused at the same place. In one run of 8 new guest IDs, 3 were refused and 5 were not. All 3 refused links, and none of the others, had `52227522` in `fexp`. Headers, speed and time made no difference. The link renewal in nightly.8 keeps the same guest ID, so it does not fix this. Using a new guest ID after such a refusal is not done: it waits for the owner's decision.
- Audit: `docs/function-audit` @ `18e8fdee` (17 findings, not reviewed in full). Edge Deck landscape: `feature/edge-landscape` @ `475f7de5` (not reviewed, not built). Both by GPT-6.3 Astra, local branches.
- Swiping up on the full screen button turns the screen with the phone's left side down, swiping down with its right side down, and either swipe in landscape goes back to portrait. It works while auto-rotate is off, and closing the player gives rotation back to the phone. dazu! and dazhu keep their own button. Assumed: large tablets on Android 16 follow it through the manifest property; check on the Y700.
- Cloud builds have a quick mode: one 64-bit app plus every test, without the release lint. Releases still run both ABIs and all gates, and now attach the YouTube add-on.
- The sections below were written before the builds; "not built" there means at the time of writing.

Built by: Claude Opus 5.6, Claude Sonnet 5.6.

## Immersive view on the cassette and CD players (`feature/immersive-machines`, on `candidate/nightly-8`, not built)

- Classic, Portable, Open Reel, CD Player and CD Tray now join the immersive view. An outline of the machine replaces the full screen button's ring; a tap anywhere on the machine except its own buttons brings the controls back.
- These five also do it in landscape: the machine stays left when lyrics take the right side, otherwise it goes to the middle. The vinyl decks are still portrait only.
- A machine that already fills the width moves but hardly grows, as on most phones in portrait. The Portable sideways already fills the screen and is unchanged.
- Materials, in its own commit: soft light on the Classic, Portable, CD and tray bodies, a faint pool on the reel deck, a lit edge on both vinyl records, and no brushed grain on the Portable's upper half. Corner screws stay tied to their existing setting.
- Nothing compiled or run. The new geometry tests are for CI.
- Phone check, each player: fade and return; button presses while faded (no return); tap on the body (returns, and opens nothing); seek drag, door, lid and tray while faded; Open Reel unmounted swipe stays paused; landscape with and without lyrics; 480x640; Hint Highlights off; Reduced motion.

Built by: Claude Sonnet 5.6.

## USB Direct decodes in Rust for local lossless songs (`feature/rust-usb-path`, not built)

- Local FLAC, WAV and ALAC, 16 to 24 bits, on Exclusive USB are now decoded by Rust and queued to the USB driver inside Rust. No sample passes through Kotlin or MediaCodec. Gapless, seek, CUE ranges, app volume (now applied in Rust on this path) and the visualizer follow.
- Everything else keeps the Android decoder on the same open DAC: effects, ReplayGain, MixxIt!, 432 Hz, streams, lossy files, 32-bit and float files, and any format Rust reads differently from what the app read. Turning an effect on mid-song hands over at the same position. AIFF is not included: the app does not yet recognise it as lossless.
- The Android decoder is now asked for float on sources over 16 bits (not for raw WAV, Tier A or PCM sending). Float output reaches the DAC as 24 bits and is never called verified. Tier A asks for what it did before.
- The Settings badge says "On", not "Bit-Perfect", when the mixer switch is on.
- Assumed, not verified: nothing was compiled, formatted or run, and no DAC was used. Check on a DAC: 24-bit FLAC shows Bit-Perfect at hardware volume; pause, resume, seek, CUE, gapless, unplug; lossless into a lossy next song (the only join where a short gap is possible); turning EQ on mid-song.

## Home keeps its place, and the pages opened from it (`feature/home-pages`, on `candidate/nightly-8`, not built)

- Home no longer reloads after you play a song, open a page and come back, or when the account profile refreshes. Only a refresh, a changed account or a changed source reloads it. A mood card opens its station without also searching Home.
- Explore keeps its search, filter and sort on Back and rotation.
- Artist, album and station pages share one layout: collapsing artwork header, Play and Shuffle, one More menu, tidy rows, loading placeholders, and offline/error messages with Retry. Their online results stay with the page.
- The Library drill-down (playlists, and the other groups opened there) has artwork, Play and Shuffle, and one More menu for download, export and sorting.
- Removed from those pages: "Sonic DNA" pills, "After This Album", "Start Here", "Similar" (random library artists), codec badges and the bit/kHz strip.
- Not shown because the data is missing: disc headings and track numbers from tags, artist biography, playlist owner.

Verified by reading only: nothing was compiled, tested or run. Assumed: CI compiles and passes the new tests; layouts fit.

Phone checks:
1. Home: search, scroll the list and a shelf, play a result, go back (same place, no reload). Repeat via a result's artist, album, a feed card, radio, the open player and the system Back, then rotate.
2. Home: tap a mood card, go back; Home is unchanged.
3. Explore: search, pick a filter and sort, open a result, go back.
4. Artist, album and station pages: scroll to collapse the title, Play, Shuffle, More, long-press selection, light and dark, landscape, largest text.
5. Same pages offline and in local-only mode; Retry after reconnecting.
6. A playlist with more than 10 songs and one with 2: scroll, drag to reorder, sort, export, download, fast-scroll rail.

Built by: Claude Sonnet 5.6.

## YouTube plays from the app itself, plus an optional add-on (`feature/youtube-addon`, on `candidate/nightly-8`)

- The Rust core now asks YouTube as a guest Vision Pro with a guest ID and gets direct links. The client values come from YouTube.js (MIT). No JavaScript, no account and no extra download. Tried first for playing, caching, moving artwork and downloads.
- A robot check gets one more try with a new guest ID. YouTube's other refusals are final, unless the add-on can play the song.
- Copies with evened-out loudness ("DRC") or another language are skipped. They can have a slightly higher bitrate than the original.
- Whole-file downloads ask for a range. Without one YouTube sends the file at about playing speed.
- The Stream Resolver and Auto Fallback settings are gone: the order is now automatic.
- New separate app in `youtube-addon/` (GPL-3.0, own licence, no shared code) built on InnerTubeX: an optional backup with install, update and test rows in Streaming settings. It never gets the account.
- Search results show the artist again instead of "Song" or "Video".
- Verified from a PC, signed out: a Creative Commons film and six Kevin MacLeod tracks (CC BY) answered in under 0.2 seconds and arrived whole, Opus at 144 to 206 kbps. Without the guest ID the same request is refused.
- Verified on the Galaxy S24, signed out, in the add-on's own test page (0.1.0): the film started after about 2 seconds, arrived whole, and kept playing after a jump.
- Not checked: playing inside Dazz It!, signed-in use, age-restricted songs (expected to fail), long sessions, the swap to the add-on. YouTube can change this at any time.

Built by: Claude Opus 5.6.

## Wheel layout for the Surfans F20 Pro+ (`feature/wheel-shell`, on `candidate/nightly-8`, not built)

- New list layout in the chosen shell look and theme: Auto (DAP keys on, small portrait screen), On or Off in DAP controls. The player itself is unchanged.
- In it: Play selects, hold Play opens the item menu, Back goes back, hold Back goes to Now Playing, Previous and Next stay song keys. Text is typed with a wheel letter picker.
- Key map and focus rules: [docs/WHEEL-NAVIGATION.md](docs/WHEEL-NAVIGATION.md). The classic layout keeps the old F20 mapping.
- Still needs touch: web sign-in, Android's own screens (folder picker, permission and install prompts), graph and mixer dragging, games, deck scratch gestures.
- Nothing compiled or run. Check first on the player: what the wheel and side volume buttons send, that Back arrives as a key, focus on Settings and sheets, typing in a field.

Built by: Claude Opus 5.6, Claude Sonnet 5.6.

## Gold intro line, custom accent, Open Reel preview (`feature/accent-preview-gold`, on `candidate/nightly-8`, not built)

- The Mythic "Dazz It!" intro line is gold again in the lyric styles and mini lyrics; darker gold on paper and light surfaces. The unused views in `ui/components/lyrics/` were left alone.
- Theme Colors has a Custom chip: hue, saturation, brightness and hex, saved on Done. Too dark or too pale colours are shifted until readable. The Daxx background, widgets set to "App theme", backups and theme packs follow it.
- The Player Studio preview shows a still reel-to-reel for the Open Reel layout.
- Nothing compiled or run. Phone check: CI tests; a Mythic intro is a rare roll (unit-tested), so check an ordinary intro still looks as before; pick black, blue and yellow in light and dark, and restart the app; Custom sheet on a 480x640 screen with the keyboard up; Open Reel preview in the studio, and an Open Reel widget.

Built by: Claude Sonnet 5.6.

## Immersive view on the vinyl decks (`feature/immersive-view`, on `candidate/nightly-8`, not built)

- Portrait, with Dock, Seekbar and Bottom Buttons all set to fade: once they fade, Full Platter moves to the golden point and stays whole; Edge grows and stays cut off by the screen edge. The title, badge and minimize button go too, and the lyrics take the free space.
- Only a tap on the tonearm, D-pad centre/Enter or TalkBack's "Show player controls" brings the controls back. Dragging the arm still seeks.
- A faint outline leaves the full screen button and settles on the tonearm. New setting "Hint Highlights" (on) turns it off. The button has no filled background to lose, so the outline starts as a ring around it.
- Full Platter usually fills the width already, so on most phones it moves without growing.
- A soft edge around both record labels. Cassette and CD decks are not wired yet (`ImmersiveStage.kt` is ready for them).
- Nothing compiled or run. Check on a phone: both decks fading and returning, arm drag and tap while immersive, swipes on the moved record, lyrics with and without words, Hint Highlights off, Reduced motion, and rotation.

## Published: v2.0.5-nightly.7 (2027-01-01)

- Tag run 53124934695 passed every job, and both signed APKs are attached. The ARMv8 file was installed on the Samsung A04 and opened with no crash.

## P2.5 QR scanning and status message buttons (`fix/p25-qr-and-pill`, not built)

- "Scan with camera" and DACIt fingerprint scanning now read a full-size photo (kept in app cache, deleted after each result) instead of the small preview picture.
- "Audio Settings" and "Sources" on an expanded status message open the Audio and Streaming pages; Back returns to the screen or player underneath.
- Nothing compiled or run. Open: CI, then camera scanning and Back on a device.

## YouTube signed-in session fixes (`fix/youtube-session-gaps`, no version yet)

- The chosen account number is read from the signed-in page; it was always the first account.
- Only music.youtube.com cookies are kept and sent. google.com ones are no longer collected, and are dropped from saved sessions.
- Cookies YouTube refreshes are saved for the same sign-in only, at most one write per 30 seconds.
- A signed-in user is no longer told to sign in when a request without the account is refused. Unselected accounts no longer supply the page ID.
- Not built or run here: CI and a signed-in phone check are open. Sign out and in again once to pick up the account number. No claim that songs play.

Built by: Claude Sonnet 5.6.

## Intro prompt as a lyric line (`feature/lyric-intro-line`, on `candidate/nightly-8`, not built)

- The prompt before the first line is no longer a pill. Each lyric style and mini layout draws it as its own current line and hands over with its own line change. It cannot be tapped or shared.
- All 87 existing lines and their odds are kept: 62% common (36 lines), 24% uncommon (24), 10% rare (16), 3.5% epic (10), 0.5% "Dazz It!".
- A song used to show the same line forever, and the mini and main lyrics could differ. Now each listen rolls afresh and both show the same line.
- New: intros shorter than 2 s show no prompt (there was no minimum before).
- The Dazzle mini lyrics now show the prompt too; before, that spot was empty.
- Open: CI build and tests, and a look on a device. Nothing was compiled.

## Next nightly candidate — streaming repair joined with the decks (`candidate/nightly-7`, no version yet)

- `candidate/nightly-6` plus `fix/streaming-round3`. Both changed how a song is chosen, so three files were joined by hand: a new choice now cancels a waiting automatic advance, ends an older deck animation, and keeps its own account and Play or Pause wish through the USB prompt.
- Open: CI for the joined code, and a check of the join by another model before any release.

## P2 phone leftovers (`fix/p2-leftovers`, on `candidate/nightly-7`, no build yet)

- The full player names the same song as the mini player when none is chosen.
- The saved song shows as soon as the player starts (offline songs; streamed ones still wait for the settings). An early Play is kept and used once. The cause of the 12 second delay was found by reading only, not timed on a phone.
- Settings sliders keep Android's Back gesture off their own bounds.
- A soft shade sits behind the status bar on Home and in the player.
- Nothing here is compiled, tested or seen on a device yet. Claude Sonnet 5.6.

## Next: 2.0.5-nightly.8 (owner requests, 2027-01-01, not started)

Resume here.

1. Immersive view for the players that copy a real machine (Edge Deck, Full Platter, Cassette decks, CD Player, CD Tray). When the lower controls fade, the machine moves down and grows, placed by the golden ratio. Edge keeps its record cut off by the screen edge; the others stay centred and whole. The main lyrics style moves to the space left. All gestures stay and follow the moved parts. On vinyl, pressing the tonearm brings the controls back, hinted by a glow on the arm with no text or icons. The other machines need an equal part to press.
2. Mini player and navigation bar take the album cover's colour and blend from song to song. Own design, not a copy.
3. Any accent colour.
4. Player UI Studio preview for Open Reel still shows a cassette.

## 2.0.5-nightly.7 · build 205 — player touches, Open Reel redraw, streaming repair join (`candidate/nightly-7`, `feature/player-touches`)

Release tag `v2.0.5-nightly.7`. Based on nightly.6, and joins the streaming repair (`fix/streaming-round3`).

- Full screen button moved to the lower controls of every player. Seek bars glide between position reports. In portrait the main lyrics style takes the controls' place once they have all faded.
- Open Reel: new machined reels with light that stays still, head and rollers never covered, no metal sheet or screws (owner's choice). Lifted reels are held apart, drift slightly and never overlap. The second reel follows the first by a beat when mounting and changing songs. The bare-reel swipe still keeps playback paused. If a song plays with the reels off for 1.5 s, the deck mounts them.
- Edge Vinyl: portrait framing by the golden ratio, base plate centred, parked arm exactly upright. Tonearm finish and style now change the whole arm on both decks and in the studio preview.
- No more jumps: disc shine, soft colour backdrop, cassette meter, lyrics picture on pause.
- Routine notes ("Locking 96 kHz", "Playing local", "Auto-EQ") are a setting, Playback Notes, off by default. Problems and replies to a tap always show.
- Small fixes: floating search button over the first Settings tab, "1 play", FLAC heading wrap, Queue artist beside the source tag.
- Seen on a Galaxy S24 in earlier builds of this branch: full screen button on Edge Vinyl and Open Reel, and the new reels. Everything else here is still unchecked on a device.
- Seen on the Galaxy S24 with `d029055d`: Open Reel without the metal sheet, and a headset skip where both reels leave and land as an overlapping pair. No crashes.
- Background wave redrawn on the owner's request: three narrow, folding silk sheets with a bright crest instead of four tall outlined arcs, and it visibly moves. One shaded mesh per layer on Android 10 and up, flat layers below. Not seen on a device yet.
- Edge Deck: a long title no longer runs over the arm's base. It scrolls past a few times instead (cut short with reduced motion).
- Seen on the Galaxy S24 with `95c4b7a5` (CI 53121071390, all jobs passed): Home banner fills its frame, search results start at the top, Back returns to Home, Library cards fit, Playback Notes off by default, Edge framing and parked arm, gold and straight tonearm on the deck and in the studio preview.
- Seen on the Galaxy S24 with `8f0458e6` (CI 53122822929, all jobs passed): the new wave on Home, Settings and the Default player, long Edge titles, the full screen button in the lower half of Default, Dazzle, Flow, Cassette (Open Reel), Vinyl (Edge), CD Player, CD Tray and Spectrum, and lower lyrics on the CD Player. No crashes.
- Known gap: Edge Deck keeps the one-line lyric when its controls fade. Its own immersive view is planned next.
- Not checked: a signed-in YouTube account and real streaming, each seek bar style in motion, sideways Walkman, Queue drag, 480x640 for the new Edge framing, the F20 and Y700.
- YouTube sign-in: a personal account's own ID was read as a Brand Account page ID and sent with every signed-in request. It is now left out, and a wrong one saved by an older build is dropped. Needs a check with a signed-in account; no claim yet that songs play.
- YouTube, Galaxy S24, signed out (earlier build of this branch): search works, but a song from YouTube's own Audio Library was refused with "YouTube didn't return a playable stream". Native playback signed out is still broken.
- Home: the banner picture fills its frame even with "Fit artwork" on, so there is no hard edge near the top. Search results start at the top of the screen instead of under the banner; Back returns to the old spot.
- Library card fit (`fix/library-card-fit`), approved by the owner: the focused card in the default Library view no longer runs past the screen edges on narrow or short screens. The width part was seen on the A04 (720x1600 and 480x640). The height part and the F20 itself are not checked yet.

Built by: Claude Opus 5.6, Claude Sonnet 5.6, GPT-6.3 Astra, Gemini Helium. Reviewed by: Claude Sonnet 5.6, DeepSeek V4.1 Flash Free (streaming join).

## 2.0.5-nightly.6 · build 204 — interruptible decks, popup glass, faster opening (`candidate/nightly-6`)

Published 2027-01-01 as a prerelease from `21a1cead`, tag run 53119605375 (all jobs passed). The ARMv8 release file was installed over the candidate on a Samsung A04 and opened without a crash.

Based on v2.0.5-nightly.5. The owner approved decks and popup glass for this nightly once they pass the same test, and approved faster opening and the build-time changes.

- Joins `candidate/motion-glass`, `feature/fast-open` and `ci/faster-checks`. Details are in the sections below.
- Left out: the streaming repair (`fix/streaming-round3`, needs a careful join with the deck changes) and the Library card fit (`fix/library-card-fit`).
- Popup glass on a Samsung A04: all finishes readable at 720x1600 and 480x640, and at the highest Card transparency. Opening Queue is as smooth as nightly.5 (about 18% late frames against 19%).
- Galaxy S24, clean install: first start, look chooser, tutorial and adding songs all work.
- Fixed from that test: on a phone in light mode, panels had a white navigation bar over their last row.
- Fixed from that test: a touch blocker behind the open player cancelled swipes that began with a small finger movement, so most normal-speed swipes did nothing. In the app since 2026-12-22.
- Fixed from that test: pausing just after a headset or lock screen skip on Open Reel left the song playing with both reels off.
- Verified: [CI 53117724607](https://github.com/androidoreo8/Dazz-It-/actions/runs/53117724607) passed (Rust, both APKs, app tests). On the S24: Vinyl Full Platter and Edge Deck, Cassette Classic, Portable and Open Reel, CD Player and CD Tray end on the right song and state after quick skips, Next then Previous, and pause and play during a swap. Swipes of 150 to 500 ms all work (checked on Edge Deck). Bare-reel swipes change the song and stay paused. No crash logged.
- Not verified: Surfans, Y700, and streamed songs on the decks.

Built by: Gemini Helium, GPT-6.3 Astra, Claude Opus 5.6. Reviewed by: GPT-6.3 Astra, DeepSeek V4.1 Flash Free (decks and popup glass), Claude Opus 5.6.

## Faster opening on `feature/fast-open` (candidate only, no version bump/tag/release)

Built on `0075e297` (v2.0.5-nightly.5).

- The launch logo no longer holds the app back. It fades as soon as the saved library is ready.
- Scrobbling, Discord and listening stats start after the first screen can be used.
- Removed the "home playlists" list, which was built at every start and library change but never shown.
- Verified: [CI 53105779832](https://github.com/androidoreo8/Dazz-It-/actions/runs/53105779832) passed. Samsung A04 with 451 songs, median time until the bottom bar shows: 2543 ms on nightly.5 and 1838 ms here once Android had fully compiled both apps. Right after an install there was no gain (2758 ms and 2823 ms).
- Not verified: Surfans, Y700, and startup with scrobbling or Discord signed in. No second-model review yet.

Built by: Claude Opus 5.6.

## 2.0.5-nightly.5 · build 203 — missing-cover shimmer crash (`candidate/shimmer-crash`)

Based on `b3e9868e` (v2.0.5-nightly.4, 202) with only this fix. The owner approved publishing it on 2027-01-01. Not merged to main.

- Cause: on a 60 Hz screen the 900 ms shimmer lands 36 ns before its end, and Compose cannot solve `CubicBezierEasing(0.35, 0, 0.65, 1)` there, so the app closed. The missing-cover sweep new in 202 can land there. The older 1300 ms loading shimmer used the same curve.
- Fix: both sweeps use a plain ease in and out that looks the same and cannot fail. Loading, missing and ready artwork, reduced motion, Deep Performance Mode and weak players behave as before.
- The other easing curves the app uses were checked with the same arithmetic and have no such gap.
- A new test runs both sweeps at 60, 90 and 120 Hz, including the last 200 nanoseconds.
- Verified: [CI 53097981838](https://github.com/androidoreo8/Dazz-It-/actions/runs/53097981838) passed for `f30eb988` (Rust, both APKs, app tests). The same emulator tour with coverless songs crashed 202 37 times at 480x640 and 5 times at 720x1600 ([53099705685](https://github.com/androidoreo8/Dazz-It-/actions/runs/53099705685)). The fix had none on either ([53099683204](https://github.com/androidoreo8/Dazz-It-/actions/runs/53099683204)).
- Not verified: real hardware, and the player screens, which the tour did not reach.
- Seen in the tour, not investigated: 12 seconds after a forced stop the song was not back yet, so Play did nothing. It was back by the next Library check.

Built by: Claude Opus 5.6.

## candidate — interruptible decks (`feature/interruptible-decks`, review only)

Based on `b3e9868e` (v2.0.5-nightly.4). No version number assigned and nothing published.

- Vinyl, Edge Vinyl, CD player, CD Tray, Cassette, Walkman and Open Reel accept a new press while they move. Open, close and eject turn around from where the door, lid or tray is. Quick next or previous presses land only the last song's disc.
- Play pressed while a door closes is kept, also when a skip cuts the closing short. Touching a tape in flight does nothing; its keys still work.
- Fixed while reviewing: music left paused on Edge Vinyl after next then previous, Open Reel turning around on its own track change, a skip right after a record landed, and resist shakes that had become slow.
- Plain fades in Dazz Wazz It, the visualizers and the wave background now use springs. Lyric word timing, Cinema lyrics and Iz Dazz It! keep their newer versions.
- Found by CI, older than this work: an occasional DACIt pairing code could not be read back from a picture. The reader now tries two more ways before giving up.
- Follow-up on `fix/deck-intent` keeps the requested Play or Pause through rapid skips, automatic changes and leaving the deck. Stop clears the waiting motion. Swiping with reels off stays paused, and Eject reverses a closing cassette door immediately.
- A burst of skips now selects one destination before loading. Added coordinator and queue tests for these cases, including delayed online loads.
- Second follow-up on `fix/deck-intent-2` after an independent review. A choice made elsewhere during a swap (Stop, Pause, the queue, the lock screen, a USB prompt) now wins over the moving deck. Play while an online song loads no longer goes back to the old song. Open Reel with lyrics open no longer waits for ever at the next song. Previous during an unfinished Next returns to the song you hear. Shuffle bursts skip songs already passed. Ejecting while a swap closes the cassette door turns it around.
- CI 53109196095 compiled the follow-ups and caught one fault in 1,257 tests: cancelling Play by tapping the vinyl arm could start it again. Every deck now answers a waiting Play only once. Added a coordinator test.
- Review by DeepSeek V4.1 Flash Free found the same fault plus two small ones, now fixed: next then previous while paused could leave the door, lid or tray open, and Deep Performance Mode still ran the slow cassette rewind. It found no fault in rapid skips, bare-reel swipes, automatic changes or popup glass.
- Known and kept: Next from the notification or headset starts the next song even when paused. Open Reel loads every press at once. CD and CD Tray skip keys are off while open.
- Verified by reading only in this follow-up. Traced the shared controls in Daxx and Obby, the live playback request, queue selection and screen disposal. Build and test execution are pending.
- Check on a device with local and online tracks, normal and reduced motion and Deep Performance Mode. Try rapid Next/Previous, rotation or minimizing during a swap, auto-advance, late Play/Pause and Stop, bare-reel swipes and reversing Eject before the latch moves.

Built by: Gemini Helium (animation pass), GPT-6.3 Astra (playback intent, both follow-ups), Claude Opus 5.6 (review, fixes, move to the current build), DeepSeek V4.1 Flash Free (review).

## candidate — clearer popup glass (`feature/popup-glass`, review only)

Based on `b3e9868e` (v2.0.5-nightly.4). No version number assigned and nothing published.

- Liquid, Acrylic, Frost and Prism popups let more of the cover's colour through. At the default Card transparency the tint now hides about half of the picture, down from roughly 77–82%.
- Very bright covers are toned down before they go behind a popup (very dark ones are lifted in the light theme). A test holds main text at 4.5:1 and grey text at 3:1 or better over any cover colour, at every Card transparency.
- Still one picture taken as the popup opens, with no live blur. Prism no longer needs its own colour filter layer.
- Glass sheets run down behind the navigation bar with their content padded, and the lens no longer bends along a sheet's bottom edge.
- Audio Pipeline's score card and its Equalizer and Hardware Probe buttons match the glass around them.
- Checked by reading and contrast calculations only. CI and a look on a device are still needed.

Built by: Claude Opus 5.6.

## Streaming refusals, round 3 on `fix/streaming-round3` (candidate only, no version bump/tag/release)

Built on `25581112`, which passed CI 53106777423 but failed independent review. All eleven review items are addressed:

- One `StreamAttempt` holds the account and cache generation for a whole job, so searches, retries, downloads and writes stop when either changes.
- HTTP 429 now ends an attempt like 401 and 403, with its own message. Server trouble such as 503 is never treated as a refusal and never marks a song unavailable.
- Automatic advance waits for the song already loading instead of giving up after 1.5 seconds. Any other action ends the wait and returns the song to the queue.
- A crossfade only becomes the playing song if the account and selection are still the ones it was prepared for.
- A download batch stops at the first refusal. Songs with unknown length still match their downloaded copy.
- The module security log keeps only the site name and clears paths saved by older builds.

Independent review by DeepSeek V4.1 Flash Free found four gaps, now fixed:

- A preload that failed for a passing reason stopped the music at the end of the song. It now gets a normal try.
- A download module answering 401, 403 or 429 now stops the batch with its own message.
- Saving a finished song to the cache is now one step with the account check, so an old account's file can't replace a good one.
- Old module request paths are cleared on disk at once, not at the next change.

Kept on purpose: a crossfade you can already hear finishes, even after a queue edit or account change, and its reader stays open.

Verified: diff and call sites read line by line, whitespace. Assumed until CI: compilation, tests and register counts. Not checked: a signed-in account, real playback and crossfade timing. Contributors: GPT-6.3 Astra (most of the code), Claude Opus 5.6 (log fix, review fixes, tests, review), DeepSeek V4.1 Flash Free (review).

## Streaming-session repair on `cloud/datwo-streaming-session-repair` (candidate only, no version bump/tag/release)

Second review of `f18ac1c7` on `feature/streaming-refusals` confirmed eleven more gaps. Switching accounts now drops pending audio, links and intros while keeping the playing deck and title. Stale preparations close their reader and restore an unchanged queue. Decoder recovery respects refusals. Late range denials invalidate the link and pending deck. Saved replacements use one video ID. Automatic advance checks for an offline copy after refusal and stops cleanly if none exists. Downloads keep one session. Downloads and playlist sync stop at a refusal. Account and download details are redacted, failure messages are fixed, and profile and radio calls propagate cancellation.

Added 13 Robolectric cases (27 total in StreamRefusalPathTest), including in-flight sign-out, claimed readers, late 403, decoder recovery and saved replacements. Reviewed source, call signatures and whitespace only. Automatic advance waits up to 1.5 seconds for an existing preload, then offers a retry without duplicating the request. This timing is an assumption. A retained reader stops before sending an expired link and the next play resolves again. Compilation, tests, register counts, real account switches, local playback and crossfade timing still need CI or device checks.

Follow-up on `feature/streaming-refusals` from `aabe5799`. Source review confirmed all ten gaps. Guest 401s, full-song 401/403s, refused picture requests and matching refusals now stop the attempt. Search, repair and downloads stop trying alternatives. Refused matches keep the original song and restore an unchanged queue. Messages reflect the request that actually ran and avoid blaming a new account. Preloading and automatic advance remember refusals per song until a new session or manual play. Account changes discard prepared crossfades. Stream links expire at the earlier of the provider's numeric `expire` time (assumed Unix seconds) and twelve minutes.

Added 14 Robolectric tests using simulated HTTP responses and the player paths. Checked call sites, response fixtures and whitespace locally. No build, test execution, device or live account checks in this follow-up. Compilation, retry timing, playback, queue restoration and account changes during playback remain unverified until CI and device checks.

Based on exact published 202 (`b3e9868ec2ed2a06a0f6502cc2d249de8b9eb885`). Build 153→154 removed the NewPipe fallback (see candidate 192 note); that removal stands — no GPL integration, licensing change or deciphering/extraction is part of this patch, and native YouTube streaming is **not** claimed restored. Fixes confirmed source defects only: playback failures now distinguish a saved session that was actually used and rejected from guest/unknown/stale sessions (no saved-account blame for anonymous-client, alt-resolver or mid-attempt-changed sessions), the queue is retained on those failures, and typed explicit provider refusals (403/401/playability) are terminal across the primary request loop, the alt resolver clients, player-picture lookup, matching and range/prefetch paths — no retry through another origin, client, resolver or range request. Transient/transport/format failures still fall back as before, and permission-controlled `CatalogAudio` authorized media is unchanged. The user-tapped official-player handoff is unchanged. Synthetic tests added (auth outcomes, stale detection, wrapped/fallback refusals, no range retry); existing synthetic seek/playback coverage (`ReadAheadTest.seekAndComplete`) unchanged. No local Android SDK/cargo on this host, so compile/Kotlin tests rely on exact-branch CI for the committed head — run link reported in the handoff, not hardcoded here. Next legitimate step: physical-device check with the owner's authorized account (valid playback/seek, sign-out/sign-in switch mid-attempt, refused track keeps queue) plus checking whether the provider interface itself refuses our supported clients — a genuine service refusal or missing authorization is not a code defect and must not be worked around. Owner decision noted for later (not this patch): MIT for first-party app code with current integrations retained; an independently licensed provider component only if independence and compatible distribution are proven.

## 2.0.5-nightly.4 · candidate 202 — P2.5 finish on `cloud/datwo-p25-final` (candidate only, no tag/release)

Based on exact `5645ff0` (shimmer on `892d1924`, candidate 201). Build 201 (`cfe87f1c`) passed [CI 53070657516](https://github.com/androidoreo8/Dazz-It-/actions/runs/53070657516) (Rust, both Android jobs, Kotlin tests); build 200 passed [CI 53068487560](https://github.com/androidoreo8/Dazz-It-/actions/runs/53068487560). Home return, expanded pill, navigation geometry, Library search (#1 only), local Draw and Dazhu retirement are integrated in 200/201 code. This candidate adds: the confirmed-miss artwork shimmer (`5645ff0`, reviewed: one bounded ~900 ms-base sweep in the draw phase, then static; ongoing loading keeps its continuous sweep; ready art untouched; static under reduced motion, Deep Performance Mode and weak chipsets via the cached `LowEndChipsetProfile`; no retries or network), the owner-approved docs-only main commit `cb64c72` (README/BRIEF/DESIGN/`docs/INSPIRATIONS.md`, existing DESIGN §14 audit preserved), and the P2.5 checklist commits `29c17af8`+`037f2d41` with updated facts. Version 202 / `v2.0.5-nightly.4` verified clear against remote heads/tags at integration time. Exact-branch CI (Rust + both APKs/Kotlin) is dispatched for this head — the run link is reported in the handoff, not hardcoded here. No tag, release, merge to main or install. Physical QA remains open: streaming playback, QR/Draw, compact navigation, expanded pill, Home return, shimmer visuals, USB/TP65, Surfans/Y700 performance and MixxIt. License unchanged; no new streamers, MV feature, unapproved #2/#3/P3/DNC or live-game work.

## candidate — one settling sweep for confirmed missing artwork (review only)

Based on `892d1924` (201). Tiles with confirmed missing artwork now get one subtle bounded shimmer sweep in the shared placeholder, then settle to the original static note/gradient. Ongoing loading keeps its continuous sweep, so the two states stay distinct; ready/cached art is untouched. Reduced motion, Deep Performance Mode and weak DAPs stay fully static, and the sweep runs only in the draw phase, never recomposing the tile. Focused effect tests added but not run here (no Android SDK on this machine). No version number assigned.

## 2.0.5-nightly.3 · candidate 201 — interrupted work recovery

Build 200 (`0f4b3a24`) passed [CI 53068487560](https://github.com/androidoreo8/Dazz-It-/actions/runs/53068487560) with both debug APKs. Nightly 198 remains public. Candidate 201 (`cfe87f1c`) passed [CI 53070657516](https://github.com/androidoreo8/Dazz-It-/actions/runs/53070657516) including Rust, both Android jobs and Kotlin tests. Verified debug artifacts [ARMv8](https://github.com/androidoreo8/Dazz-It-/actions/runs/53070657516/artifacts/18373822756) and [ARMv7](https://github.com/androidoreo8/Dazz-It-/actions/runs/53070657516/artifacts/18372719759). No release tag or deployment. Main 1 reviewed the final cache fix and found no further blocker. Preserve this checkpoint for owner review.

Ten numeric layout checks passed using the extracted adaptive metrics with float dp values, 36 dp of system bars and both orientations. Phone 390×844, Y700 853×1365 and 800×1280, Surfans 384×512 and 320×427. Y700 portrait switches from rail to bottom navigation below 840 dp. These are modeled dimensions. ADB found no devices. No rendered layout, audio or battery verification.

- Cloud lead traced eight interrupted Ember/DeepSeek threads. The three recent tasks are in 200 (Home return, Library search, expanded status and related P2.5 work). The original worktrees remain intact.
- Earlier audit follow-up (`f4f8753`) leaves startup preference reads and five Inter weights (1,629,964 bytes) as measurement candidates. Rust MixxIt FX and tests are present in automix.rs. Android FX routing remains unchanged.
- Codex Fwod reduced Home shelf and arc allocations (`ced6f629`). Codex Gadget adjusted PEQ label contrast and selection hairlines (`8fe36e49`). Main 1 repeated the safety review, caught a provider mismatch and verified the Cloud fix (`5b607c9c`). Playlist QR and Draw now share a device-source check.
- Launcher and lock follow-up to `202c6f34` covers DAC It! Wi-Fi boost pause/resume (`33695efa`, Fwod) and deferred remote artwork requests (`ed28670a`, Gadget). Cloud follow-up keeps playback waits outside the cache lock and guards failed Canvas lookups against sign-out after independent review. In-flight requests may finish. No new playback or transfer path.
- Local checks passed for 24 isolated JVM cases, three additional extracted Wi-Fi boost tests and 14 offline challenge tests. Device checks remain open on phone, Y700 and compact Surfans, including the 200 matrix below, artwork on pause/resume, lock release and screen-off behavior. No measured battery or frame-time claims. Scan progress and playlist Undo remain unapproved.

## 2.0.5-nightly.2 · candidate 200 — P2.5 integration for review

Cloud branch `cloud/astra-p25`. Published nightly 198 (`d1cb556f`) passed 197/198 CI and tag run 53005768254. Both ARM APKs verified. Native YouTube playback still needs a signed-in device check. Recovered 199 (`9c78a826`) passed CI 53008343171 after the first R8 failure. These are separate from device acceptance.

- Ported only the appearance preview and admission checks from 187 (`91178551`). Build 188 was parked work, recovered through 199. Preserve pair163 and the interrupted T3 candidate tree with its STATUS conflict. Keep their version files out of integration.
- Preview the outgoing EQ snapshot and selected appearance fields. Playlist codes contain salted references for up to 32 tracks and require a local match preview. Stats QR contains totals only. The official link points to published 198. Listening Pressing Side B now shows counts in place of private rankings.
- Wheel (`4d1303d2`) is optional. Dazhu’s player route and selection are retired, with fallback for saved choices. Preserve the separate dazu! mode. Navigation geometry (`2f92787c`) retains the Settings peek. Only Library typing was approved in [the wait audit](docs/WAIT-TIME-AUDIT.md).
- Local Draw (`cc30b144`) adds a user-started 15-second preview and device-only picks with saved/liked filters. Online and Mixed Draw remain disabled. Dazz Off shows scoring rules. Competitive play needs authentication, verified scoring and secure consent. No deployment, private transfers, complex Mixtape visuals, P3 or DNC.
- Resume interrupted Home Back state (`1ab79172`) and pinned expanded status (`c9e9e30b`). Test identical consecutive messages, expired actions, returning from an album and artist after paging, and explicit refresh.
- Local checks passed for 24 isolated JVM tests (including extracted wheel and dock logic) and 14 Dazz Off tests. Independent review caught a cancelled Home page request getting consumed before delivery. Commit the nonce after processing the response and retry on Back. Supersede run 53068209102 with the revised candidate. T3 reported zero ADB devices. No phone, Y700 or compact Surfans run. Check wheel alignment, DAP focus, large text, QR preview and cancellation, Draw audio ownership and saved picks, and Home return on hardware. No new publication approved.

## 2.0.5-nightly.1 · candidate 199 — P2.5 recovery checkpoint: playlist QR sharing and local Draw hardening (review only)

Based on exact 198 (`d1cb556`). Recovers the parked pair163 build-188 source (5 modified + 3 new Kotlin files, applied with `git apply --3way` onto 198 with no conflicts; the original pair163 tree is untouched). Playlist sharing is salted, local-only matching with an on-screen preview before the QR is shown and before any incoming match is saved; it carries no files, paths, secrets or network transfer, and ambiguous or changed tracks never match automatically. Local Draw now skips the current track, the Up Next queue and prior previews in the same session, and re-checks the live library before accepting a preview. Review fix: playlist matching keys now lowercase with a fixed locale, so sender and receiver devices in different locales still match, with a regression test. No newer build existed when 199 was selected (highest remote tag/line was 198). First exact-commit CI (53006686060) passed Kotlin compilation but R8 rejected a non-local-return synthetic from the share panel; the panel was restructured to a plain if/else and CI re-dispatched on the new head. Device QR scan, Draw preview playback and compact-screen layout remain unverified. Live matches/private transfer stay gated; Dazhu removal, new Library UI, the wait-time audit, and Mixtape/P3/DNC work stay on separate branches. No release approved.

## 2.0.4-nightly.9 · candidate 198 — retired resolver preference (review only)

Includes 197. A stored NewPipeExtractor selection previously migrated to guest-only InnerTubeAlt, even after a fresh YouTube Music login. Use the normal session-capable default for retired choices and show the account behavior of each resolver. Preserve explicit current preferences and fallback settings. The migration cannot distinguish an already rewritten InnerTubeAlt setting from an explicit selection. Test with an authorized account on device. Native streaming remains unverified.


## 2.0.4-nightly.8 · candidate 197 — portrait Library and playback session fixes (review only)

Reserve the measured dock once for the default portrait wheel and its rail. The stacked Library categories use the primary navigation pill geometry and an unmasked rim. Distinguish account verification, age checks, 401 and 403, keep access refusals from clearing a saved account, and isolate cached playback URLs per session. Explicit player refusals stop resolution. Native playback remains unverified. Test on device with the original portrait layout, all three category positions, and an authorized account. No release approved for 197.


## 2.0.4-nightly.7 · candidate 196 — Keep Up Next on stream failures and honor offline downloads in Mixed mode (published nightly.7)

Based on 195 (6898cf87), which reused the internal nightly.6 display name with a unique version code. Restore the consumed Up Next selection on temporary stream or connection failures if the queue has not changed. Route explicit downloads locally, match saved downloads, and detach an unused remote reader when switching to a local match. Includes synthetic queue and URI regression tests. Native online service playback and device behavior remain unverified. Release CI 52962733175 passed.

## 2.0.4-nightly.6 · candidate 195 — Search Squig catalogs locally, select IEM targets and save graphs offline (Cloud review only)

Choose a source under Models. Under Targets, select an IEM or a reviewer target. A first visit indexes available reviewer metadata. Refresh updates the index, and the download icon saves individual normalized curves for offline use. Search separates reviewer names from model generations. Eleven focused JVM tests passed locally for search and persistence. Verify Android CI, compact screens, offline selection after restart, and real-device EQ separately. No release approved.

## 2.0.4-nightly.6 · candidate 194 — stale YouTube taps (Cloud review only)

Based on 193 (`fc0599fb`). Stop-after and other actions can replace the status directly, leaving an unrelated YouTube button. A delayed tap could also open a newer track. Show the action only for its refusal message and consume the exact displayed offer once. Synthetic tests use the production refusal transition and cover status replacement, consecutive refusals, invalid IDs and repeated taps. No changes to native resolution or playback. Device check pending. Verify CI on the exact branch commit before integration. No release approved.

## 2.0.4-nightly.5 · candidate 193 — stale official-offer fix (not published)

Review held 192: `choose(B)` set "Loading song…"/"Finding a match…" via copy, retaining track A's refused-stream offer, so the pill could open the wrong song. Fix: `choose()` now starts with the production `beginTrackSelection()` transition that clears the offer on every path (including early/local returns), the selection status updates in this file also clear it, and `setTransientStatus` already cleared it. Regression test drives the real entry transition and the production status setter, then asserts the tap launches nothing. Queue state unchanged. Also corrects build 191's record: CI 52954014660 ultimately passed Rust + both Android jobs (release job skipped, as expected off-tag) — it was not stuck permanently, only slow to report. Nightly.2 remains held/unpublished; nothing tagged or published pending separate review.

## 2.0.4-nightly.4 (held by review) · candidate 192 — official-player fallback for refused streams (not published)

Regression audit result: the 153→154 boundary (`0f9eb18`) changed only the fallback resolver — NewPipe's deciphering/client rotation was replaced by direct-URL-only Rust clients. No post-boundary diffs exist in the resolver, cache, policy or network files, and the queue/session wiring is unchanged. So every-song failure is the provider refusing all currently supported native player requests; restoring deciphering/extraction is out of scope and forbidden. What 192 adds: when native resolution is refused, the status pill offers a user-tapped "Open in YouTube" button that opens the official YouTube Music watch page for that exact track (nothing launches automatically). Queue retention from 191 stays, the status says playback happens there not in Dazz It!, and no queue/active/playing state changes. Synthetic/Robolectric tests cover URL validation, no-auto-launch, tap-only launch, and queue-state preservation. Build 191 CI (52954014660) ultimately passed all jobs (release skipped off-tag). Nightly.2 remains held/unpublished. Not tagged or published pending separate review; device playback unverified.

## 2.0.4-nightly.3 · candidate 191 — hold nightly.2, remove retry-on-refusal

Independent review held candidate 190 (tag v2.0.4-nightly.2 left unpublished): retrying other origins/versions/anonymous after an explicit playability/access refusal could circumvent provider restrictions. That retry is removed — an explicit refusal is preserved and surfaced with an actionable status. Kept from 190: generic UNPLAYABLE no longer drops tracks, expired sign-in is reported instead of masked, and queue retention for non-confirmed failures. No protected media fetching, no bypass.

## 2.0.4-nightly.2 (held, unpublished) · candidate 190 — every-song streaming refusal follow-up

Owner confirmed nightly.1 still failed on every song with "YouTube can't play this track". That classification was wrong: generic UNPLAYABLE/"Video unavailable" is also YouTube's refusal for blocked/sign-in-gated player requests (verified with a known-playable CC video), so it no longer marks/drops tracks — only a positively private video does. An expired sign-in is surfaced instead of being masked by a generic fallback error, and the fallback resolver prefers a sign-in cause. (An earlier 190 draft also retried after explicit refusals; review held it and nightly.3 removes that.) No session forwarding to other client endpoints and no provider bypass. Playback can still be refused by YouTube (e.g. dead sign-in or network block); the app now says so truthfully and keeps the queue intact.

## 2.0.4-nightly.1 · candidate 189 — [published](https://github.com/androidoreo8/Dazz-It-/releases/tag/v2.0.4-nightly.1) urgent streaming hotfix

Published from exact `ae3f69b`: candidate CI 52942846351 and tag CI 52945800740 all four jobs green; final attached APKs verified (signer = beta.3, package/version/ABI) and both downloads HTTP 200. Nightly .4, .8 and beta.4 drafts remain private.

Owner report (Redmi Note 14 Pro Plus, YouTube feature): "Stream unavailable (metadata found in addon)" — metadata/search worked, playback failed. That message came from probing whether *any* enabled addon was reachable; it never queried the track, so the claim was false, and the track was marked unavailable and dropped from the queue. Fixes: the primary resolver surfaces playabilityStatus/reason and cipher-only failures instead of dying on a missing `streamingData` key; a stale cached stream URL is invalidated after a failed prepare; failures are classified (sign-in needed / track unavailable / no playable stream) with a truthful message, and only a positively confirmed unavailable track is marked and dropped — sign-in refusals and transient/unknown failures keep the track queued for retry. No session is forwarded to alternative client endpoints and no access refusal is worked around; a provider sign-in refusal is reported as such. Synthetic-fixture tests only; no protected media fetched. Live proof still needed on the Redmi — if playback still fails, the new message states the real reason. Base is exact 186 (Startup Volume device-only safeguards included); P2.5 work in pair163 untouched; version code 189 leaves 188 for that WIP.

## 2.0.3-nightly.8 · candidate 186

Require device-local Startup Volume consent and cancel delayed requests on pause. Preserve sparse recorder samples. Test Dazz Off room rules offline without enabling live play.

## 2.0.3-nightly.7 · candidate 185

Share listening totals by QR after preview. Local Library ignores hidden streaming filters, and Draw stays out of folders without a reliable scope. The official link points to public build 184.

## 2.0.3-nightly.6 · candidate 184

Review appearance, inactive EQ, DACIt pairing and local quiz QR codes in Dazz Me. Preview local Dazz Draw songs before queueing. No online matching or private transfers.

## 2.0.3-nightly.5 · candidate 183

Remember explicit Flight recorder consent on this device, retain short timing summaries and exclude Startup Volume from backups. Y700 slowdown still under investigation.

## 2.0.3-nightly.4 · candidate 182

Limit Add Folder to the selected tree, make all-storage scanning one-time, keep Search visible during dock transitions and ask before downloading Japanese readings.

## 2.0.3-nightly.3 · candidate 181

Preserve signed PCM16 samples, trace managed output formats and add optional Android media Startup Volume. Surfans distortion remains unconfirmed.

## 2.0.3-nightly.2 · candidate 180

Keep explicit USB volume gestures through duplicate callbacks and stop at queue end with Auto-Continue off. Hardware verification pending.

## 2.0.3-nightly.1 · P2.5 foundation 179

Home opens Dazz Me! for official release QR preview and sharing. Private sessions and curated catalog picks have consent tests only. Live private exchange, remote control and matches remain unavailable. P2 stays frozen at 973b2d1.

## 2.0.3-beta.4 · P2 candidate 178 · device acceptance pending

Includes scroll and refresh changes from 175–177. The optional recorder separates the Android USB interface release result from the driver reconnect request result. Neither establishes the active route. The intermittent slowdown, physical DAC handoff and compact controls still require device testing. Remote playback and simultaneous listening stay gated.

## 2.0.2-nightly.8 · candidate 177 · scrolling glass

Home and Settings use one-third resolution for the dock blur input while the list moves, returning to half resolution at rest. Rim, text, icons and lens stay native. Existing blur opt-outs remain. GPU timing and visual acceptance pending.

## 2.0.2-nightly.7 · candidate 176 · display pacing

Recheck the saved supported mode on resume and focus. Avoid requesting idle modes for interactive targets. Telemetry estimates cadence from consecutive intended timestamps, reports dropped samples and compares frame cost with the supplied deadline or display refresh. The cause of the owner’s intermittent slowdown is still unconfirmed.

## 2.0.2-nightly.6 · candidate 175 · Settings scrolling

The search dock follows the existing collapse spring at placement. Padding is measured without rebuilding the dock, and the scroll indicator fades in its layer. Device frame times pending.

## 2.0.2-nightly.5 · candidate 174 · spectrum restart

A silent 64-frame restart could inherit a 24 or 48 kHz cutoff from old samples. The analyzer now zero-pads the new window and refreshes every cached width on restart or rate change. No change to playback or clipping latches.

## 2.0.2-nightly.4 · candidate 173 · USB clock display

The pipeline displayed 44.1 kHz as 44k. It now preserves fractional rates, requires the displayed lock to agree with direct USB format, and favors current output facts over stale readings. Hardware verification pending.

## After 172 · partial underrun test

The mock callback requests 960 frames with only 480 ready. Progress stays at 10 ms and every stereo marker survives across both cues. All 434 Rust tests passed. No playback logic changed.

## 2.0.2-nightly.3 · candidate 172 · compact lyrics

A wrapped 160 px lyric in a 200 px viewport could end 44 px below the screen. Follow mode now accounts for leading padding and measured row height. Fits tested across 576 combinations. Physical focus and scrolling pending.

## 2.0.2-nightly.2 · candidate 171 · audio analysis

Missing audio returned a cached −10.8 LUFS report. The sheet now reports unavailable, labels sampled estimates, and omits the invented three-second peak. A spectral cutoff alone no longer implies Hi-Res. Missing input and silent PCM verified in isolation. Device testing pending.

## 2.0.2-nightly.1 · candidate 170 · measured frame stalls

A synthetic 500 ms frame was excluded as idle, leaving a misleading 60 FPS estimate. Counting intervals fully covered by measured frame time gives 4 FPS in that trace. Four recorder tests, two Settings title tests and 433 Rust tests passed. Device timing remains unverified.

## 2.0.1-nightly.9 · candidate 169 · Settings title

The fixed title follows the selected category once its large heading leaves the viewport. Short layouts have no large heading and use scroll position. Search results keep Settings. Both directions passed isolated position tests for all seven categories. Device layout and accessibility checks pending.

## 2.0.1-nightly.9 · candidate 169 · flight recorder

Advanced → Diagnostics now has an optional in-memory recorder. Stop to review, copy or export. Frame budgets use reported deadlines or display refresh. Stage costs are observations, not proof of a CPU or GPU cause. Three JVM tests, an isolated telemetry and playback probe, isolated Android compilation and 433 Rust tests passed. Full Android and device checks pending.

## 2.0.1-nightly.9 · candidate 169 · render counter reset

Resetting the simulated device counter after 480 media frames rewound the displayed position from 10 ms to zero. Native playback now retains progress across backward counter reads and starts a new clock on seek or replacement. The synthetic reset test kept the transition at 960 frames. All 433 Rust tests passed. Physical timing remains unverified.

## 2.0.1-nightly.9 · candidate 169 · native gapless clock

A simulated 10 ms startup underrun made the next title arrive 480 frames early at 48 kHz. Native playback now bounds progress by PCM removed from the ring. Adjacent synthetic impulses and transition state passed with the weak-device buffer. All 432 Rust tests passed. Audible Surfans behavior and the separate AutoMix and USB paths remain physically unverified.

## 2.0.1-nightly.8 · candidate 168 · managed output identity

A simulated connected DAC was named as the active output with no routed port. Android output observations now require a single matching live port. Local and receiver playback refresh managed routes during progress, and both pipeline views distinguish a pending mixer preference from a confirmed route. Rust checks passed (431 tests), plus synthetic AudioProbe and isolated route transition checks. Full Android build, pipeline UI tests and hardware acceptance are pending. Reproduced on 167 and retested on 168 with simulated Android ports. Candidate 167 remains the first verified build of this pair.

## 2.0.1-nightly.7 · candidate 167

First candidate after public .6. Includes local review 32324cd for current-track USB completion evidence, stale telemetry cleanup and disconnected receiver playback state. Synthetic USB, receiver and telemetry checks and 18 isolated Kotlin tests passed. One mock USB timing test ran late during concurrent compilation, then passed alone and in the unchanged full 431-test Rust suite. Both Android builds, signing checks and Y700/TP65 and Surfans hardware acceptance remain pending. No release.

## Local review of 166 · receiver playback and Surfans

A disconnected peer's last displayed track could enter Playing with an empty receiver. Button, mechanical and receiver resume paths now require a live primed session to report immediate playback. Managed fallback and disconnect clear stale USB details. Added an Android regression test. Host checks passed, including six synthetic receiver transitions, five telemetry cases and 18 isolated Kotlin tests. Full Android compile and Robolectric are pending because this host lacks an SDK. No device was connected for physical key, Back or lyric layout verification.

## Local review of 166 · USB verification

Reproduced a gapless handoff where the previous song's completed frames verified the next song. Direct PCM now compares actual completions with the submitted frame boundary after transitions, seeks and processed audio. Old output callbacks and buffer readings are guarded on release or replacement. No change to volume, USB claims, samples or Rust fidelity rules. Host checks passed (431 Rust tests, isolated Kotlin and simulated USB). Physical Y700/TP65 checks and Android build remain pending. Local branch only.

## Candidate 166 · retry after Maven Central rate limit

Run 52825856706 failed during ARM64 dependency resolution (HTTP 429) and does not count. No repositories, dependencies or tests were relaxed. The developer-only silent check now rejects active Direct USB, live playback workers and multiple Android outputs even when PreDazz cannot identify Main. It repeats that check during the trial and before reporting progress. Physical routing and sharing remain unverified. Fresh CI and signed APK verification required before staging.

## 2.0.1-nightly.6 · candidate 166

Listening Pressing withholds relative paths and single-slash URIs even with names enabled. Dazz Wazzit PNG exports use unique cache files and require successful encoding, close and gallery publication before reporting success. Failed writes trigger cleanup. Five isolated export and privacy tests passed. DualDazz remains a developer-only silent experiment. Candidate 165 passed both Android builds and signer verification. Candidate 166 needs CI, signature and physical checks.

## DualDazz · developer-only PreDazz entry

Only builds with generated bindings and explicit -PdualDazzLab=true include the manual button on Android 16 or newer. Playback must be stopped. The lab checks for one wired or Android-managed USB output and one A2DP or LE headset. It sends silence only and releases both streams on failure, completion or cancellation. The two isolated Android route selection tests passed. Standard builds keep the lab hidden.

## DualDazz · silent diagnostic checkpoint

A separate Rust route trial requires the API 36 AAudio full route list, two distinct shared 48 kHz stereo streams and bounded frame progress. It has no music or Direct USB path. Host tests cover drift, stalls, underruns, redirect, disconnect, partial open and release. All 431 Rust tests passed. No physical or acoustic proof.

## 2.0.1-nightly.5 · candidate 165

Dazz Wazzit → Card now includes two Listening Pressing sides. Names start hidden and reset when the side, tab or period changes. Each export draws only the selected side from local statistics. Favorite output is omitted because the summary does not track it. Three synthetic model tests passed. Android rendering, share sheet and compact device interaction still need verification.

## Bottom Button Size · local checkpoint

UI Studio’s saved scale now sizes swipe dock icons, More and Dazzle bottom actions in the app and its lockscreen. Touch slots remain at least 44 dp and drag math follows the current width. Existing layout, icon selection and storage keys preserved. Two host sizing tests and 428 Rust tests passed. Physical rendering pending.

## App lockscreen parity · local only, based on b22cfc3

The app lockscreen now uses the player performance switch, shell and window refresh preference from the main player. Deck dispatch, navigation guards, Android keyguard and media notifications are unchanged. Bottom Button Size is persisted but unused by both player hosts. Host checks passed (428 Rust, three isolated Kotlin tests including 384 × 476 dp usable space, activity wiring and syntax). Full Android build and physical lock/unlock rendering pending.

## v2.0.1-nightly.4 (164) · gated DACIt control authorization

A separate TLS session now checks the saved peer and a fresh, directional foreground grant. Rust permits only Pause and Resume toward the player role and Playing, Paused or Idle in reply. Sequence, nonce, rate and timeout checks fail closed. Revocation interrupts reads. A new pairing screen cancels old proof attempts. No control listener, user-facing toggle, playback handler or stream changes.

Host checks passed with 428 Rust tests, 11 JVM tests including native Rust over mutual TLS loopback, four DACIt display checks and reconnect simulations. Host bindings regenerated. Isolated API 36 compile used HIG stubs. Physical Keystore, background lifecycle, Wi-Fi and playback acceptance pending.

## v2.0.1-nightly.3 (163) · DACIt identity candidate

Based on published d09554b. Android 13+ devices can check one another over private Wi-Fi with full QR or typed public-key fingerprints and Android Keystore mutual TLS. Both sides must opt in. Verification disconnects, saves one peer locally and supports manual recheck and forget. No playback commands, audio transfer, background reconnect, Bluetooth pairing or changes to existing streams. See docs/DACIT.md.

Host TLS and QR tests, reconnect and privacy regression checks, and scripts/check.sh passed. Isolated API 36 compilation used a stub for shared HIG controls. CI 52808268769 passed on cddb91d. Both signed APKs match beta.3. Physical two-device Keystore, Wi-Fi discovery, camera, lifecycle, accessibility and small-screen tests pending.

## v2.0.1-nightly.2 (162) · second candidate from 76a26d7 and 16a1572

Native AAudio now supplies bounded read-only PCM windows to the existing stereo meter and spectrum readers. The producer skips a busy tap. Background, seek and pause end subscriptions. Reduced-motion pipeline readings refresh four times per second. Player Back registers above covered navigation and below nested deck handlers. 424 host tests, isolated stereo/FFT visibility checks and Kotlin syntax passed. Generated UniFFI on host. Android build, device gestures and visible meter acceptance pending for candidate 162.

## v2.0.1-nightly.1 (161) · candidate only

- Pipeline labels now follow the routed device even when an idle USB DAC remains attached. Updated Android regression fixtures for the new library sound default, the two distinct USB routes and a real paused playback request.
- Corrected the Classic lyrics header height check in the first combined Android build. The host harness passed 12 PCM configurations, 36 USB prompt cases, 10 release cases and 10 settings destinations with simulated platform calls.
- Audio keeps playback and routing. DSP owns the equalizer, speed and pitch, effects, ReplayGain and Gaming Mode. Library Health groups tag conflicts, duplicate review and batch tools. Player display owns optional points and play counts. Diagnostics remain available.
- Fresh library and interface sounds default off. Explicit choices and player sounds are retained. Spotify sync stays on the integration card. No changes to acquisition. Both ABI builds, rendered UI, physical volume, USB permission, release and reconnect tests pending.

## First USB candidate · integrated beta.3 and playlist159

- Owner confirmed beta.3 restored sound on Y700 + TP65. The remaining mixer report needs hardware retesting. No device was connected for this pass.
- Direct PCM now attempts the selected DAC at low levels and keeps compatible processed PCM on USB. Only completed source transfers qualify for verification. Rust checks the playback Feature Unit, range and actual level. Mute, ducking, software gain, processed or unconfirmed output cannot qualify. Disabling active direct output pauses to avoid a jump to a louder route.
- Saved DAC choices cannot override Direct USB off. PCM idle claims now follow release policy. Open on Connect is searchable. 422 host Rust tests and seven isolated Kotlin tests passed. Android builds and physical acceptance pending.

## Server playlist metadata · local only

Jellyfin playlist metadata follows page offsets and keeps repeat positions. Explicit genre arrays survive linked metadata saves. Existing bulk edit behavior has synthetic regression coverage. No server playback or file writer changes.

## Queue snapshots · local only

Queue saves current and upcoming metadata in order, including repeated tracks. Local playlists retain fallback titles. Visible rows check supported local file access and identify unverified providers. No audio is copied.

## Playlist import integrity · local only

M3U and M3U8 retain ordered occurrences, unresolved rows and per-entry keys. Local metadata matching never opens playlist locations. Host import and JSON checks passed. Android UI and provider checks pending.

## Folder selection · local only

A tap on a track unavailable in Local Only leaves playback intact. Play All retains recursive order. Synthetic host cases passed. Android and Robolectric runs remain pending.

## USB feedback pacing · local only

Rejected malformed and off-rate feedback no longer truncates transfers or counts toward feedback statistics. After one second without a valid report, new packets use nominal pacing until feedback resumes. Host simulations passed. Hardware clock stability and fidelity remain unverified.

## Calm lyrics · local only

Classic Left and Classic Centered share the synced list and seek controls. Minimal Caption adds left and centered alignment to both mini paths. Saved styles remain unchanged. Android layout and device checks are pending.

## DACIt trust boundary · local only

- Wireless stream startup and retry require manual selection because legacy addresses do not prove peer identity. USB streaming still requires its grant. Control-only stays unavailable pending authenticated pairing and transport.

## USB consent · local only

- Passive USB monitoring no longer opens DACs. Scope launch and permission timing to Direct USB and distinguish open from attach. Serialize probe requests and reject stale replies. Host policy checks passed, Android prompts pending.

## Swipe Bar · local only

- Fresh and reset layouts use eight actions. More stays at the right. Added MixxIt!, saved profiles, lyric style, Quick Add and metadata editing. Existing pins remain intact.

## DACIt display · local only

- Friendly discovery and receiver labels, masked manual connection fields, explicit code reveal and generic errors. Transport unchanged.

## Integration review · local only

- All 11 checkpoints through f8e0ef9 reproduced from beta.2 in a temporary index. Restored the reversible Only One Line switch and aligned mini timing and next captions across blank markers.
- 413 Rust tests, 56 isolated Kotlin checks and 360 synthetic native probes passed. All 65 changed Kotlin files parsed. Missing Android SDK blocks full app compilation and Android tests. Device acceptance pending. No release actions.

## Compact EQ and lyric settings · local only

- Short screens open at the EQ tabs. Scroll up for the overview. Added rotary focus feedback and focus scrolling in EQ sheets, compacted lyric previews and corrected the active EasyEQ summary.
- 23 isolated Kotlin checks, 18 syntax checks, 360 synthetic native probes and 413 Rust tests passed. Android build blocked by missing SDK. Physical rendering and wheel behavior remain unverified.

## Compact viewport · local only

- Surfans rechecked on beta.2 build 159, 384 × 512 dp edge to edge and 384 × 476 dp between bars. Use the latter for the existing short-window controls in both shells. Account for the status bar inside XMB and analog lyric stages. CoverFlow already removes it.
- Ten host layout and dock checks and 413 Rust tests passed. Screen asleep, no current UI rendering verified.

## EasyEQ Sound Dial review · local only

- Five dial choices, preamp-matched A/B and an explicit Apply step for per-route PEQ or approximate GEQ copies. Saved mood values and manual EQ remain separate. Zero bypasses the dial.
- Output changes now follow the profile switch. USB uses Wired. Fixed duplicate EasyEQ filters in native dual-channel playback, cut-only GEQ fitting, legacy copy preamp previews and low-rate graphs.
- 413 Rust tests passed serially after a prior USB timing failure. Nine isolated Kotlin tests, two host integration checks, 15 syntax checks and 360 synthetic native probes passed. Worst sampled GEQ error was 0.92 dB RMS and 4.00 dB peak.
- Missing Android SDK blocks app build. Verify the 384 × 476 dp layout, focus, switching, actual route rates and live audio transitions on device. No push or release.

## F20 viewport follow-up · local only

- Reuse the measured lyric transport limit for portrait Default, CoverFlow and analog players. Added a 384 × 476 dp content-area regression. The shared slot compiled against cached Compose. Device rendering remains pending.

## Surfans controls · local only

- F20 mode adds reversible wheel direction, session-only pocket lock, Nav Forward traversal and hold shortcuts. Reverse cancels slider and seek edits. Existing app-window dispatcher only.
- 18 isolated dispatch and policy tests passed with Android stubs. Actual firmware keys, Compose focus, pocket lock and screen-off behavior are pending device validation.

## GadgetActivated local review · build 159

- Normal compact analog lyrics use the available height after insets. Cinema pages measured lines at cue boundaries. Poster wraps oversized words. Next Cue and karaoke use the selected script. Explicitly choosing Romanization First enables readings.
- Isolated host checks passed for lyric timing, saved styles, script order, dock and resume. Physical screen, route latency and startup remain unverified. Android SDK unavailable.

## Surfans local review from fe88d2d

- Both resume paths now require a matching live request before publishing resumed playback. Isolated pre/post guards reproduced false Playing on an empty URI-less resume. Two policy checks passed. No connected ADB device, so the reported first-play stall remains unconfirmed.
- Short normal lyric panes move the header and tag warning into Tools. Compact analog decks reserve reading space. Japanese readings reuse word times only on exact tokenizer boundaries. Shared order and synthetic timing checks passed. Android layout, dictionary and Surfans route timing still need device review.

## Local lyrics review from build 159

- Phase 1 keeps Spotlight text stable and anchors Kinetic Poster to measured phrase bounds. Existing preference IDs remain valid. Offline checks passed, including 413 Rust tests and three Kotlin fixture checks with isolated Compose compilation. Android rendering pending.
- Phase 2 separates layouts, compatible word effects and mini surfaces. Duet uses explicit TTML paragraph agents. Settings uses the player renderers at four sample positions. Eight isolated Kotlin checks and the 413 Rust tests passed. Android compilation, rendering and device interaction await an SDK and independent review.

## v2.0.0-beta.3 (160) — emergency USB routing hotfix

- Withdrew `v2.0.0-beta.2` as draft (tag `095e7158` and existing APK assets left intact). Built narrowly on `release/beta3-160` from `095e7158`, keeping `local/playlist159` (`354766e`) untouched.
- Ported tested USB permission timing / single-flight request isolation (`3a15ef7`) and invalid/stale feedback pacing guard (`23bbcaa`).
- Fixed Direct USB silence and ReChord silence after granting USB permission:
  - Stop force-claiming `audioControlInterface` during track preparation (`lockClockWithTakeover = false` in `DazzitTrackSelection.kt`).
  - Reattach Linux kernel driver (`USBDEVFS_IOCTL` + `USBDEVFS_CONNECT`, best-effort) after `releaseInterface` across `UsbDirectPcmSink`, `DirectDsdOutput`, `UsbProbe`, `DirectCheck`, and `PreDazzSheet`.
  - Claim only `setOf(audioControlInterface, alt.interfaceNumber)` in `UsbDirectPcmSink` and let Rust `start_alt` perform the single verified `SET_CUR` + readback.
  - Stop live `UsbDirectPcmSink` cleanly when turning Direct USB off (resuming PCM playback on Android output) or tapping Release USB.
  - Clear sticky Android 14+ `MIXER_BEHAVIOR_BIT_PERFECT` mixer preferences when Bit-Perfect is disabled, `tierA` is unavailable, or DSP/Pure Mode-off changes audio.
  - Route USB/Bluetooth selections in `AudioOutputController` through `AudioTrack.setPreferredDevice` (clearing stale jack/speaker overrides) instead of voice-call `setCommunicationDevice`, report actual active routed IDs, and stop forcing `preferredDevice = usbOut` on non-bit-perfect Android `AudioTrack`s.
- **Verified locally:** `cargo fmt --check`, 416/416 Rust unit tests (including `USBDEVFS_IOCTL`/`USBDEVFS_CONNECT` ABI check and invalid feedback guard), `UsbAccessTest` (2/2), route preference checks (7 assertions), 20/20 release asset dry-run checks, and Kotlin syntax checks across 20 edited files.
- **Pending CI & physical verification:** Android SDK unavailable locally; ARMv7/ARMv8 Gradle build, UniFFI generation, R8 register gate, Kotlin unit tests, and permanent APK signing run on GitHub Actions tag CI. Physical verification on Y700 + EPZ TP65 (permission grant/deny, Direct USB on/off, ReChord coexistence, Pure Mode toggle, Android/in-app output pickers) remains required after install.

## v2.0.0-beta.2 (159) — withdrawn (draft)

- Settings retains the landscape miniplayer during keyboard dismissal. Settings and Library swipebars follow the finger. Volume overlays ignore old presses.
- Gapless seek keeps the audible successor. USB mixer verification requires a matching active route. Diagnostics preserve the playing source.
- Artwork video uses bounded fallback, Fit Artwork sizing and rotating disc masks. Fullscreen artwork shares synchronized lyrics. The standard lyrics dock groups timing and tools.
- Physical device testing remains pending for USB routing, gapless transitions, screen-off playback, video composition, gestures and focus.

## v2.0.0-beta.1 (158) — replacement build in testing

- The slim volume pill keeps round ends as it expands. Quick volume taps trigger a small edge bump independently of the held key.
- Settings search now opens the relevant sheet or editor and marks the destination for three seconds. The portrait search bar returns to the measured dock as the keyboard closes.
- The volume position editor previews both hardware buttons and the volume bar above its sheet and routes volume keys through the app.
- Rust checks and isolated Kotlin search checks passed. Full APK builds and Android tests run on CI because the local Android SDK is missing. Device motion and OEM volume behavior need hands-on confirmation.

## v2.0.0-beta.1 (157) — [published beta](https://github.com/androidoreo8/Dazz-It-/releases/tag/v2.0.0-beta.1) · 2026-12-30

- **Verified release** — Branch run 52651699705 passed all three checks. Merge 39d8dde matches 94d302c. Tag run 52653991519 passed all four jobs. Both public APKs matched the signed release asset SHA-256 digests (ARMv7 18,612,663 bytes and ARMv8 19,754,555 bytes).

- **Background queue and motion** — A hidden Cassette, Vinyl, CD Player or CD Tray could hold the next song until the deck animation resumed. Start and resume now check foreground, lock-screen and screen power. A pending animation releases its token when the display goes inactive. Other styles share the queue and skip this wait. Stop-after-track, repeat and deck swipe rules are unchanged.
- **UI** — One measured pipeline pulse, solid spring-driven swipe volume, centered compact artwork, spring positioning for search and coordinated floating/inline miniplayer motion on Home, Library and Settings. Solo Astra Medium. Host checks passed (413 Rust tests), plus three isolated Kotlin tests covering all ten styles and the motion curves. Both architectures compiled. CI 52649121271 exposed a foreground test missing the activity visibility signal. Added explicit visibility and Cassette background coverage. Phone checks still needed for background transitions, real scroll and volume feel.

- **Playback** — Rust Symphonia and AAudio now handle supported local tracks with Tube Amp, R-2R, dynamics, balance, impulse correction, CUE bounds and same-format gapless transitions. The bridge sends changed controls only. A seek discards stale preloads and trims leading packet frames. Existing USB/DSD, 432 Hz, MixxIt!, HTTP and remote paths remain separate. Fidelity rules are unchanged.
- **App cleanup** — Five Kotlin files split into 22. The original files went from 15,118 to 6,567 lines (MainActivity 2,685 → 1,400, DazzitViewModel 3,773 → 2,309, LyricsComponents 3,207 → 1,101, PlayerUiStudioScreen 2,859 → 598, Streaming 2,594 → 1,159). This moves code into 17 supporting files. Startup runs after property initialization, navigation reads live state and lyric shimmer reuses drawing objects. Removed five fonts and two drawables. Kept offline ML Kit translation.
- **UI fixes** — Friend Leaderboards opens Ranking through a route argument. The account menu scales from its trailing edge. The shared volume capsule starts at 8 dp, expands to 56 dp on touch and follows absolute touch height immediately. The hit area stays 56 dp wide. The Library cover stage extends under floating docks, with a separate inset for the A–Z rail and finite lists. Fixed access to the media-session timer after extracting audio controls.
- **Volume key feedback** — Each hardware volume key presses a small curve into the selected screen edge. [Android key events](https://developer.android.com/reference/android/view/KeyEvent) identify the key without giving physical coordinates. In Player UI, set the bar and key sides independently, align all three heights with live markers and reset to defaults. Positions use the available height and keep the chosen physical side in RTL. Touch skips the effect. Release and focus loss clear it, and reduced motion and deep performance mode disable it.
- **Motion review** — Compared the fixed track in [Open UI’s noise control recording](https://github.com/21ar/open-ui/blob/main/guides/references/1304148941/DESIGN.md) with the compact controls in [BlueNote](https://github.com/21ar/open-ui/blob/main/guides/references/1635426817/DESIGN.md). The HUD keeps the touch area fixed and reveals the percentage as it expands. Checked widths at 0%, 35%, 70% and 100%.
- **Local checks** — 413 Rust tests (offline with and without MP3), formatting, Clippy, 13 isolated JVM tests against both binding variants, 8 popup and volume checks and 20 release asset checks passed. Android SDK unavailable locally. Android compilation and packaging run in CI.
- **Pending on device** — Both APK installs, audible DSP and CUE/gapless behavior, USB routing, battery and startup measurements, rotation, Daxx/Obby navigation, account menu, volume key motion, wheel and keyboard focus, floating Library controls and wrapped/RTL lyrics.


## v1.0.17-nightly.6 (156) — [published prerelease](https://github.com/androidoreo8/Dazz-It-/releases/tag/v1.0.17-nightly.6) · 2026-12-30

- **Published assets** — [Tag CI 52632997763](https://github.com/androidoreo8/Dazz-It-/actions/runs/52632997763) passed all four jobs at `9cf5e94`. Verified live prerelease with ARMv7 18,579,075 bytes and ARMv8 19,718,539 bytes.
- **APK size compacting (Track 1A + 1D):** Enabled Rust Thin LTO, single codegen unit, and symbol stripping (`panic = "unwind"` retained; `dazzit-core` keeps `.symtab` for UniFFI 0.28 before AGP strips with `ndkVersion = "27.2.12479018"`), Android `useLegacyPackaging = true` for native library compression (with ARM64 16 KiB `PT_LOAD` alignment verification added to CI), English `localeFilters`, unused `META-INF/*.version`/`DebugProbesKt.bin` excludes, narrowed R8/ProGuard `kotlinx.serialization` companion rules, removed unused direct `play-services-auth` dependency, converted 24 `res/raw/` WAV SFX to Ogg Vorbis (saving `1,017,672` bytes with identical resource names, durations, and channels), and added CI packed-size + top-20 ZIP breakdown telemetry.
- **Core & UI modularization (Tracks 1B + 1C):** Reduced 6 largest Kotlin files from `22,851` to `12,639` lines (`-45%`) with zero visual/layout/behavior drift: `DazzitViewModel.kt` (`8,165 -> 3,773`, 16 modules), `SettingsRepository.kt` (`2,424 -> 1,594`, shared `Json` + cached decoding + coalesced `SliderWrites`), `LocalAudioEngine.kt` (`2,731 -> 2,409`, `play()` byte-for-byte unchanged), `SettingsScreen.kt` (`4,032 -> 1,729`, 4 files), `LibraryScreen.kt` (`2,798 -> 1,945`, 3 files), and `StitchChrome.kt` (`2,701 -> 1,189`, 3 files).
- **Cold-start, battery, memory & scroll wins (Tracks 1B + 1D):** Deferred `scrobbleManager`, `discordClient`, `moduleSecurityRepo`, `peqLibrary.current()`, `JapaneseDictionary`, `EasyEqPrefs`, `SpeakerAutoEqEngine`, `UnavailableTracksStore`, `DixxitMixStore`, `Iso226LoudnessPrefs`, `LookaheadLimiterPrefs`, Widdit init, and `spotify.hydrateIfEnabledAsync()` off the main thread; released CPU wake-lock earlier in `PlaybackService`; deduplicated artwork and lyrics requests via `SingleFlight`; coalesced widget redraws and slider writes; removed periodic library scan polling and hidden sleep-timer updates; sampled `RemoteArtworkPreview` and `TagEditorSheet` covers off the main thread with bounded cover reads (`16 MiB`) and bitmap recycling; switched `ListeningEffects`/`AudioTools` to lifecycle-aware `screenState`; and slowed idle `PreDazzSheet` route reconciliation (`1.5 s` idle / `300 ms` active, immediate disconnect callbacks preserved).
- **Reviews & fixes:** Passed Review 2B (`Gemini Neon High` on Track 1C: zero blocking issues; cleaned up unused imports), Review 2A (`Codex GadgetActivated Astra Medium` on 1A/1B/1D), and focused re-check. Fixed Spotify startup-sync race (`spotifyHydrationReady` gate + splash-only `startupExceptionHandler` + non-fatal hydration catch), cancellation/error-safe `SliderWrites` drain loop with bounded retry, separate codec `stop()`/`release()` guards in `LocalDeckDecoder`, CI ARM64 16 KiB `PT_LOAD` alignment assertion, and two SFX comments.
- **Verified (CI & local):** Branch CI [52602004204](https://github.com/androidoreo8/Dazz-It-/actions/runs/52602004204) on `a4d3c22` passed all 3 jobs (`Rust checks (host)`, `Build APK`, `Build ARMv7 APK`): Kotlin unit tests, R8 `<= 256` DEX register gate (zero methods over 200 registers), and ARM64 16 KiB `PT_LOAD` ELF alignment check passed. Measured APK sizes: **ARMv7 `18,579,075 B` (`18.58 MB`, `-37.8%` vs `nightly.5`)** and **ARMv8 `19,718,539 B` (`19.72 MB`, `-47.2%` vs `nightly.5`)**. Local checks passed: `git diff --check`, `rustfmt --check`, `401` Rust tests (Track 1A/1B), `18` isolated JVM tests (Track 1B), `20` release asset checks, Cargo metadata, untouched `Cargo.lock` and `rust-core/src/fidelity.rs`, zero generated files staged, and `play()` source parity.
- **Pending device verification:** Real-device install/16 KiB pages, cold-start/battery gains, Ogg Vorbis SFX playback, `Daxx`/`Obby` visual parity, and physical dual-DAC unplugs.

## v1.0.17-nightly.5 (155) — [published prerelease](https://github.com/androidoreo8/Dazz-It-/releases/tag/v1.0.17-nightly.5) · 2026-12-30

- **Published assets (`6f8259f`):** ARMv7 `29,877,356` bytes (`29.88 MB`), ARMv8 `37,365,712` bytes (`37.37 MB`); tag CI `52587352321` passed all 4 jobs.

- **Scroll & GPU optimization pass:** Paused root `XmbPspGoWallpaper` on covering detail/modal routes, removed per-frame `Path`/`FloatArray`/`Brush` allocations from silk wallpapers and `LibraryArcViews`, wired scroll-pause into detail `XmbSilkWaveBackdrop`, isolated `collapseFraction` dock animations (widened `28/20 px` hysteresis), moved `PerformanceTelemetry` out of root `SettingsScreen`, fixed conditional backup flow collection, switched `StitchTrackArtwork` to lifecycle collection with bounded `maxDimPx`, switched `rememberMusicHomeFeedState` to `vm.screenState`, applied `HalfHazeInputScale` + `LocalInsideHazeSurface` + tiled `ShaderBrush`es in `HigLiquidGlass`/`FinishTexture`, stabilized `HigLargeTitleBar` blur node, replaced per-list `Haze` in `BrowsePolish`, and stabilized list keys across Home/Album/Artist/Detail views.
- **Liquid Glass Volume Bar:** Enabled by default (`customVolumeHudEnabled = true`), wired across all 5 glass finishes (opaque/physical app finishes fall back to `TRANSLUCENT`), added glass-only **Volume Bar Surface** picker in Settings (`AudioUiEnhancementsCards.kt`), rebuilt `CustomVolumeHudOverlay.kt` with Dazz It!'s shared optical glass stack, snappy springs, 1:1 drag + rubber-band bounds, velocity-coupled specular shimmer, lifecycle collectors, `setProgress` accessibility semantics, and `PixelCopy` leak guards.
- **Iz Dazz It! overhaul & Rust instant snippets:** Added `RustSnippetPlayer` (`rust-core/src/engine/snippet_player.rs` + `api.rs` + `DazzitCoreFallback.kt`) decoding outside the mutex with generation guards, anti-click micro-fade, trailing drain, and `AudioTrack(MODE_STATIC)` fallback so `0.01s` and `0.1s` clips play immediately. Added `15s`/`20s`/`30s` tiers (9 tiers total), rebalanced scoring/grades/8 recap tiers, Activity-scoped `IzDazzItViewModel` with rotation preservation and 2-column Landscape layout, 5s red-shake confirm-exit, Daily anti-cheat (atomic `.commit()` checking; force-exit/confirmed-exit forfeits score while allowing unscored practice replay), single-flight prepare + temp-file cache safety, online segment seeking, `DESIGN.md` dopamine animations, and 14 freshly synthesized clean-room WAV SFX (`res/raw/sfx_iz_*.wav`).
- **UI fixes & `DESIGN.md` audit:** Fixed Settings & Library search overlapping `X` button; indexed **Dazzer Points** (`ADVANCED`) and **Volume Bar Surface** (`PLAYER_UI`); moved trimmed Home miniplayer beside the Search circle with 1-tap expand; removed 3D Wall bottom gradient strip; upgraded `tertiaryLabel` text contrast, `higHairline()`/`Dp.Hairline`, `44.dp` touch targets, `Obby` TalkBack dedupe & reduced-motion guards, and `performanceTelemetryEnabled` default alignment.
- **Stability carryover (from nightly.4 handoff):** Finished bounded USB shutdown/disconnect waits, Main/Cue unplug isolation, live `granted_facts` route refresh, fallback pause guard, Android Cue end-of-track stop, backup/restore hardening, and visible in-app updater error handling.
- **Verified locally (before CI):** `rustfmt --edition 2021 --check`, Clippy, `401` Rust tests, `scripts/check.sh`, `15` isolated `IzSessionTest` tests, `20` Kotlin route tests, isolated ViewModel tests, `20` release asset dry-run checks, `git diff --check`, untouched `fidelity.rs`/`Cargo.toml`/`Cargo.lock`, and independent Wave 3A/3B reviews + re-check fixes (`PlayerTransportBar` `Dp.Hairline`, `SettingsSearchIndex` `ADVANCED`, `AudioUiEnhancementsCards` `collectAsStateWithLifecycle`, `CustomVolumeHudOverlay` `PixelCopy` recycle safety).
- **Pending CI & device verification:** Full Android ARMv7/ARMv8 Gradle build, Kotlin unit test suite, R8 `<= 256` register gate, and physical hardware tests (actual 60/120 Hz scroll smoothness, `480×640` Surfans F20 Pro+ miniplayer/timeline fit, Liquid Glass Volume Bar feel, physical dual-DAC unplugs, audible `0.01s`/`0.1s` snippets, rotation/process-kill Daily anti-cheat).

## v1.0.17-nightly.4 (154) — [published prerelease](https://github.com/androidoreo8/Dazz-It-/releases/tag/v1.0.17-nightly.4) · 2026-12-29

- **Back up before installing.** The new ID `app.dazzit.player` requires a separate installation. See [migration steps](CHANGELOG.md).
- **Manual installation required.** The owner reported that tapping Update repeatedly downloads nightly.4 without installing it. Updated the public release notes and verified they match CHANGELOG.md with both APKs still present. The app displays the release body as plain text. No installer changes in this notice.
- **PreDazz** now passes the claimed USB connection and descriptors to Rust. Rust negotiates PCM, checks the actual Android cue port and drains USB at track end. Main must be identifiable from a live Android route or Direct USB PCM connection. Unknown routes are blocked. The permission receiver checks the requested DAC directly.
- **Verified** — All four [tag CI jobs](https://github.com/androidoreo8/Dazz-It-/actions/runs/52538134376) passed on `67f896a`. Both public downloads matched the checked draft APKs byte for byte. Verified ARMv7 and ARMv8 libraries, the established signer, package ID, version 154, Android 8 minimum, release manifest and exact changelog. Local checks passed (formatting, Clippy, 384 Rust tests, 15 isolated Kotlin route/status tests and 20 release checks).
- **Device checks pending** — Physical output isolation, firmware support, unplug during stalled transfers, old-to-new backup import and Google sign-in. USB position reflects queued frames and can lead audible playback.

### P8 handoff after build 154

Reviewed `2c6665c..67f896a` and the surrounding playback paths. No playback changes in this follow-up. Prioritize these findings before the next nightly.

1. **High — USB stop can wait indefinitely.** A simulated transfer held in `usb/stream.rs:403` stayed blocked 300 ms after stop and exited only when the transfer completed. `usb/usbfs.rs:311` blocks before cancellation in Drop, while `output/usb_sink.rs:256` waits for the worker. Add bounded, cancellable completion waits and a data progress deadline even if feedback continues. Keep buffers and the connection alive until outstanding transfers are retired. Test stop, disconnect and normal drain separately.
2. **High — Removing Cue can pause Main.** `UsbProbe.kt:113` forwards any audio detach without its ID. `DazzitViewModel.kt:318` clears Main's DAC state and lines 501–524 toggle playback on removal by device type under default rules. Track the active IDs, stop only the removed Cue and explicitly pause on actual Main loss. Test both unplug orders, including two identical DACs. Android callback delivery on real devices remains unverified.
3. **High risk — Stale routes.** `PreDazzSheet.kt:789` compares Main against a cached list every 300 ms. `RustAudioEngineBridge.kt:140` reports the native port once, and `output/aaudio.rs:417` reads the port at open. A changed route without a disconnect could escape detection. Refresh both paths on device events, invalidate uncertain routes and check all active ports where supported ([AAudio reference](https://developer.android.com/ndk/reference/group/audio#aaaudiostream_getdeviceids), API 36+, retain API 26 support). No audible leak was demonstrated.
4. **Medium — Android Cue can stay Playing at track end.** With a connected mock sink, a 100 ms WAV still showed Playing 350 ms after the queue emptied. `engine/cue_preview.rs:404` waits at EOF and `output/aaudio.rs:251` keeps the callback running. Finish after the audible tail drains, release the source and test replay and seek near EOF. Preserve the USB drain path.

**Next work** — Add the mock regressions to Rust CI and independently review the USB changes. Automate API 26 and 36 lifecycle, route loss, old-package backup import and updater channel/ABI checks. Measure screen-off playback and background work before changing battery policy. Compare glass finishes in Daxx and Obby with reduced motion and performance mode. Keep physical dual-DAC testing separate.

## Previous development checkpoints

### Rust-first hybrid core expansion, backlog sweep & CI verification

- **Portable Rust core expanded (19 modules integrated):** Registered `decode.rs` (unified Symphonia + libopus decoder with CUE ranges & zero-alloc reads), full stereo `dsp/chain.rs` (dual L/R PEQ, crossfeed, ISO 226 loudness, texture, 4-ch matrix FFT convolver, ReplayGain, limiter, TPDF dither), `output/` (lock-free SPSC ring + dynamic Android `libaaudio.so` sink), `engine/playback.rs` (unified `DecodeSession` -> `RustDspChain` -> `AAudio`/mock + gapless), `automix.rs` live FX (`MixDeckFilter`, `VocalPocketDucker`, `BeatEchoTail`, `blend_with_fx`), `mix_planner.rs`, `dsd_modulator.rs` (5th-order CRFB PCM-to-DSD), `lyric_sync/timing/` (model-free audio-aware word/line timing), `analysis.rs`, `telemetry.rs`, `eq_solver.rs`, `ab_compare.rs`, `queue.rs`, `library_views.rs`, `metadata_engine.rs` (`lofty 0.26.0`), `playlists.rs`, `recap.rs`, `social_recap.rs`, `rhythm_engine.rs`, `servers.rs` (fixed `nightly < alpha < beta < rc` SemVer channel ordering), `online_parsers.rs`, `net_transport.rs`, and clean-room non-GPL InnerTube `yt_resolver.rs`.
- **UniFFI & thin Kotlin bridge:** Exported `NativeOutputFacts`, `MixDeckFxParams`, `RustPlaybackEngine`, `RustDspChainHandle`, `RustDsdModulator`, `RustTelemetryBus`, `MixTransition::blend_with_fx`, and 9 JSON/record helpers in `rust-core/src/api.rs` with verified parity in `DazzitCoreFallback.kt` (`64/64` exported functions, `19/19` objects, `32/32` records, `9/9` `MixTransition` methods). Added thin `RustAudioEngineBridge.kt` + `RustAudioEngineBridgeTest.kt` and hooked `LocalAudioEngine.kt` with automatic fallback to `AudioTrack`/`MediaCodec` (and fallback when Tube Amp, R2R DAC, 432 Hz Tuning, or IR convolver are active). `rust-core/src/fidelity.rs` truth rules remain untouched; native AAudio stays Tier C (`Processing`/`Lossy`), never `Bit-Perfect`.
- **Backlog & CI fixes:** Fixed 5 failing CI Kotlin unit tests in `8109080` (`LiveAudioTelemetryBus.resetAll`, `BatteryAndPowerPolicyTest`, `MixLiveProcessor` `LinkageError` guard, `MixxItSongAwareAndIntroProtectionTest` Robolectric runner). Fixed Windows `#[cfg]` dead-code warnings in `rust-core/src/local.rs` (plus audited `dsd.rs`/`library.rs`). Added Output Sheet wired-port route truth (`DapDirectOutput.kt`, `OutputCastWidditSheet.kt`, `DapRouteTruthTest.kt`), portable `DspProjectBundle` export/import + latency load card (`DspRackComponents.kt`, `DspProjectBundleTest.kt`), and browsable guest collaborator chips (`ArtistDetailScreen.kt`). Updated `BRIEF.md` Section 5.
- **Licensing migration (PolyForm Noncommercial 1.0.0):** Installed unmodified official PolyForm Noncommercial License 1.0.0 in `LICENSE` (handle-only notice: `androidoreo8`), preserved prior MIT text in `LICENSE-MIT-HISTORICAL` (pre-cutover releases through `v1.0.17-nightly.3` stay MIT), added separate `COMMERCIAL_LICENSE.md` (voluntary no-perk donations permitted; commercial use requires prior written permission with individually negotiated terms), updated `Cargo.toml` (`license = "PolyForm-Noncommercial-1.0.0"`), `README.md`, `CONTRIBUTING.md` (inbound relicensing note for future external PRs), `TERMS.md`, and `BRIEF.md`. Removed the orphaned 34 KB GPLv3 text from `app/src/main/assets/licenses/third-party.txt` and `THIRD_PARTY_NOTICES.md`, and renamed `Resolver.NewPipeExtractor` to `Resolver.InnerTubeAlt` (with backward-compatible preference load in `SongCache.kt`). Asset provenance audit: 42 `res/raw/sfx_*.mp3` files carry zero embedded license/author tags (`40` `Lavf60.16.100`, `2` `*_seek_resist.mp3` `Lavf58.76.100` noted as CC0 Freesound without URLs); `4` `ui_*.wav` + `deck_ui_navigation.wav` lack source URLs; `6` `sfx_reel_*.wav` are clean-room synthesized; `public/assets/aistudio/` (42 files, 5.7 MB) is unused in the build and includes third-party-looking images (`jriver_3d_albums_a948fce3.jpg`, Facebook-style JPGs).
- **Orchestration & licensing cleanup:** Added canonical multi-agent rule set in `docs/ORCHESTRATION.md` (updated to the 2026-12-29 evidence-based `androidoreo8` edition: default Mode 2 AGY-led Neon conductor + Mandatory Review Protocol) and updated `AGENTS.md` to reference it. Removed GPL `NewPipeExtractor` from `app/build.gradle.kts`, `THIRD_PARTY_NOTICES.md`, `app/src/main/assets/licenses/third-party.txt`, `app/proguard-rules.pro`, and `XmbAudioPipeline.kt`; replaced its stream/video/fallback calls in `Tube.kt` with clean-room Rust InnerTube calls (`rustYtBuildPlayerRequest` + `rustYtParsePlayerStreams` across `ANDROID_MUSIC` / `IOS_MUSIC` / `WEB_REMIX`). Enabled `mp3`/`ogg`/`vorbis`/`aiff` features in `rust-core/Cargo.toml` for full CI codec parity. Fixed the bad `LocalDeepPerformanceMode` import in `OutputCastWidditSheet.kt` flagged by CI `52506654560`.
- **PreDazz (dual-output cue preview) & asset cleanup:** Deleted unused `public/assets/aistudio/` (42 files, 5.7 MB). Replaced 42 unverified `res/raw/sfx_*.mp3` files + 5 `ui_*.wav` + `deck_ui_navigation.wav` with clean-room procedurally synthesized PCM WAVs (same `R.raw.*` names). Added non-default **PreDazz** (`PlayerDockAction.PREDAZZ("predazz", "PreDazz")`) swipebar option in `PlayerUiConfig.kt` and `NowPlayingComponents.kt`. Added clean-room Rust-first `rust-core/src/engine/cue_preview.rs` (`CuePreviewEngine`, `CueRouteTarget`, `CueRouteCombo` covering all 4 combos: Direct USB + AAudio, AAudio + Direct USB, Dual AAudio, Dual Direct USB; same-device guard; weak-DAP lightweight 400 ms ring with no heavy DSP; graceful failure fallback; `fidelity.rs` untouched). Verified `5/5` Rust unit tests and `0` Clippy warnings in `cue_preview.rs` (via offline manifest copy since host lacks `symphonia-bundle-mp3` cache).
- **Smooth frozen-snapshot Liquid Glass & all-12-finish popups:** Upgraded `PopupBackdrop.kt`, `HigLiquidGlass.kt`, `HigSheet.kt`, `CardVeil.kt`, `HigList.kt`, `OutputCastWidditSheet.kt`, and `XmbAudioPipeline.kt` (implemented by Codex A `gpt-6.3-astra` High + Gemini Helium Medium, independently reviewed across 7 models: Codex Astra Medium/High, Gemini Neon/Helium High, Claude Opus 5.5 High, OpenCode Muse Ember High & DeepSeek Max). Liquid Glass popups run the shared AGSL lens (`createLiquidLensShader` / `refract`) and API 31+ `vibrantBackdrop` over one frozen `PixelCopy` snapshot (shrink `4` on phones, `8` on weak DAPs), keeping foreground text/icons/controls outside `RenderEffect` with zero per-frame live blur; all 10 non-solid finishes render authentically on `HigSheet`, dialogs, and `HigPopoverMenu` with translucent inner cards (`LocalInPopupGlass` / `rememberPopupCardSurface`). Applied review fixes: kept `XmbAudioPipeline` flow chart dark-tinted in light mode using `rememberHigColors().isDark` (removed unused `luminance` import), added `@RequiresApi(33)` to `createLiquidLensShader()`, moved `.then(rim)` to outer `Box`, pinned `refract` overlay transparency to `0.7f`, enabled `LocalInPopupGlass` for `BRUSHED`/`Y2K`, recycled uncopied `PixelCopy` `Bitmap`, used `RectangleShape` on custom `HigSheet` to eliminate duplicate clipping, hoisted `rememberHigColors()` in `CardVeil.kt`, and kept active endpoint primary border inside glass popups. Added 4 tests in `PopupAndPlayerPerformanceTest.kt`. Also formatted `rust-core/src/engine/cue_preview.rs` (`rustfmt`) and updated `CrateDiggingAndPolishTest.kt` `PlayerDockAction.entries.size` `23 -> 24` for `PREDAZZ` (fixing both failures from CI `52516142156`).
- **PreDazz end-to-end wiring & review fixes:** Exported `RustCuePreviewEngine` over UniFFI (`rust-core/src/api.rs` + `DazzitCoreFallback.kt` parity; `377/377` Rust tests passed serially offline). Built smooth glass `PreDazzSheet.kt` (all-12-finish `HigSheet` + `rememberPopupCardSurface`, cue deck, local track search, route picker, `PreDazzRouteLogicTest.kt` `13/13` passed) and wired non-default `"predazz"` dock dispatch (`NowPlayingComponents.kt`, `LockscreenPlayerActivity.kt`, `MainActivity.kt`, `AnalogPlayerChrome.kt`, `CoverFlowNowPlayingScreen.kt`, `XmbNowPlayingScreen.kt`). Applied Codex Astra Med review fixes: stopped active cue before validating/opening replacement track (`cue_preview.rs`), blocked playback if platform routes cue back onto Main's AAudio device ID (regression test added), resolved `content://` URIs via `MediaStore`/PFD (`/proc/self/fd`), serialized all Rust/I/O off the UI thread, showed honest status for unwired Direct USB cue sinks, preserved `PlaybackQueue` rejection banners, fixed `core.OutputDeviceType` import, and tightened cleanup/polling/unsigned JSON parsing. Saved reusable multi-model review template in `docs/REVIEW-BENCHMARK-PROMPT.md`.
- **Verified:** CI run **`52522419743`** on `59eaea6` passed **100%** across all 3 jobs (`Rust checks (host)`, `Build APK` ARMv8, `Build ARMv7 APK` — incl. `PopupAndPlayerPerformanceTest`, `GlassLensTest`, `CrateDiggingAndPolishTest`, UniFFI codegen, R8 `<= 256` gate). Prior checkpoint: CI `52510508747` on `adb3c40` passed all 3 jobs. PreDazz slice verified via Codex A (`377` Rust tests serially offline; Kotlin compilation + `13/13` unit tests; `git diff --check`).
- **Assumed / unverified:** Live device testing for `PreDazz` physical routing/isolation, `Tube.kt` clean-room InnerTube playback (cipher-only videos have no JS signature solver without `NewPipeExtractor`), `libaaudio.so`, Surfans F20 Pro+ listening/battery/route checks, live USB/DSD checks, and popup glass smoothness remain pending.

### MixxIt!, battery pacing, DSP safety & library ratings/filters integration

- **MixxIt! song-aware transitions & fallback safety:** Verified exact parity between `rust-core/src/api.rs` and `DazzitCoreFallback.kt` (55 free functions, 15 objects, 31 records including 17/17 `MixEdges` fields and 8/8 `MixEnvelope` fields, 14 enums, all 15 impl blocks). Guarded `automixSnapToPhraseMs` in `MixLiveProcessor.kt` against `UnsatisfiedLinkError` when the native library is absent. Updated `scheduleAutomixBpmAnalysis` in `DazzitViewModel.kt` to publish cached profiles immediately and wait for `AppPowerPolicy.shouldRunBackgroundEnrichment()` before uncached decoding, engine downloads, or stem pre-renders (keeping `QuietWork`'s weak-chip single-thread limit). Audited `LocalAudioEngine.play()` (`55` direct local declarations, reduced by `MixProducerState`/`MixLiveProcessor` extraction; no new locals added).
- **Battery test update:** Updated `PlaybackProgressTest.kt` for the new `90 s` foreground / `120 s` background-or-screen-off listening-history flush intervals while keeping immediate-flush checks on track change, pause, and stop.
- **ISO 226 equal-loudness & lookahead peak limiter:** Added opt-in DataStore-backed preference stores (`Iso226LoudnessPrefs`, `LookaheadLimiterPrefs` in `dazzit_settings_v2`, off by default) wired through `DspChain.kt`, `PcmEffects.kt` (all local, Rust-decoded, DSD-decimated, and receiver PCM paths), `PlaybackDsp.kt` (tracks real volume attenuation, bypassed at `0 dB` and in Pure Mode/auditions), `DazzitViewModel.kt`, and `SettingsScreen.kt` (`DSP_PEQ` → Loudness & Safety + DSP Chain Status). Because `LocalAudioEngine.isAnyAudiophileDspActive()` and `corePlayer.setDitherActive(...)` check `PcmEffects.anyGlobalActive()`, Rust fidelity reports `Processing` whenever active and leaves `Bit-Perfect` untouched when off or bypassed.
- **1–5 star ratings & combined Library filters/saved views:** Wired `StarRatingRow` into `SpotlightContextMenu.kt` (long-press/`···` preview card on every screen hosting it, skipping reference tones). Added compact **Filters & Saved Views** button in the Library header and sort sheet, active-filter pill with **Clear**, and filtered Library browsing via `filterTracks` / `LibraryFilterAndSavedViewsSheet`.
- **Verified:** Rust `cargo fmt --all -- --check`, `cargo clippy --workspace --all-targets -- -D warnings`, and `cargo test --workspace -- --test-threads=1` (`201` passed, `0` failed, `0` ignored). Isolated Kotlin JVM tests via `/tmp/mixchecks`: `75` passed, `0` failed (`36` MixxIt!/notices/store/silence/log/read-ahead/manual-gate incl. 3 new entry-frame & bass-swap tests in `MixxItSongAwareAndIntroProtectionTest`, `8` ISO 226/limiter/`PcmEffects` checks, `5` battery/power/progress checks, `5` launcher/lock/video/lease checks, `9` artwork cache & `DazzUDelayMatcher` checks, `7` chrome layout/shimmer/subpage-bar/bounce checks, `3` dual-channel PEQ DSP checks, `2` star-rating & combined filter logic checks). `git diff --check` clean; brace/paren balance checked across all 12 touched/added Kotlin files.
- **Assumed / unverified:** No full Android Gradle build or CI run yet (so Compose/DataStore compilation, `kotlinx.serialization` JSON round-trip tests in `StarRatingsAndSavedViewsTest` / `DualChannelPeqTest`, Robolectric tests in `PlaybackProgressTest`, and `dexdump` ≤ 256 register checks still need CI). Real-device verification on the Surfans F20 Pro+ (battery drain, MixxIt! transition smoothness, ISO 226/limiter listening, star ratings, filter sheet on `480×640`) remains pending.

Tab bar: the selected pill now slides, stretches, runs slightly past its tab and settles, in every shell and in the landscape rail. One pill is shared by all main screens (`LocalNavPill`), because each screen draws its own bar and the pill used to restart there. It can be redirected at any moment. The lifting lens and its shader were removed at the owner's request. Not compiled or seen on a device yet.

Fixed old audio surviving a seek or quick skip, short output writes, replay after a late decoder error, and pause or seek during the Rust player's final drain. Library and backup writes now swap complete files only. Startup cleanup skips recent cover and lyric writes. Download fixes cover cancellation, metered network changes, model replacement and stale vocal renders. The screen filter preserves playback duration changes.

40 isolated JVM checks passed with network access stubbed, including two temporary checks against the cached official archives: both ARM engine ranges unpacked and matched their hashes, and Kuromoji read Japanese text from the extracted dictionary. No Gradle, Cargo, emulator or hardware run. CI still needs to check the complete builds and R8 register count. On-device checks remain for audio transitions, wheel focus, live screens, network changes and native ONNX startup.

Surfans F20 Pro+ navigation is ready for CI and player checks. Enable F20 navigation in DAP controls or offer Dazz It! as Home. The exact old F20 preset upgrades automatically. Per-button choices override the mode. Hold Play to switch between Navigation and Media, or hold Center for the quick menu. Navigation uses the wheel and Center to browse and select. Reverse goes back and Forward opens Apps. On a slider, press Center to adjust and Center or Reverse to finish. In a cover collection or the action dock, Reverse skips the remaining items. On a top page, Reverse jumps to the tab bar. The wheel can also move the seek bar. Text fields open the keyboard only when Center is pressed. Media uses the wheel for volume and Reverse and Forward for tracks. Apps and the quick menu use navigation in either mode.

Source review only. Added tests for keys, wheel bursts, focus boundaries and slider adjustment. Builds, tests, F20 key delivery, focus return, scrolling under load and both shells still need verification. Typing, long-press menus, drag gestures, web sign-in, games, long text without buttons, permission prompts and other Android windows still need touch.

Memory and storage, checked by reading only and not compiled or measured yet: small song tiles load small covers, analysis results are limited by size, caches are trimmed even when only playback is running, and saving the library no longer holds it as text or reads the old copy again. Thirty seconds after start the app removes half-written files from an earlier run, installed or day-old updates and old share pictures. Limits were added for full-size covers (200 MB), online covers (512 MB) and online lyrics (64 MB). Tag recovery copies are never removed automatically. The Storage & Downloads card now also reports Cover Cache, Online Covers, Lyrics Cache and (when present) Moving Artwork sizes.

Screen work (not yet compiled or measured): song position ticks no longer rebuild Home, Library or Settings, only the open player and the mini player bar. Spinning decks turn while drawing instead of rebuilding every frame. Moving backgrounds run at about 30 frames a second when paused or on weak chips, and rest behind the open player.

### Widgets

New home-screen widgets, drawn by one engine from the app's own decks, finishes and seekbars. Six kinds: Now Playing (12 faces), Library, Controls (buttons or volume), Dazz Wazz It, Home and Rive. Each widget keeps its own look, whatever the app is set to. Settings has a new **Widgets UI** tab right of Library Interface: placed widgets, Add widget, saved looks and every option with a live preview. A launcher's own widget setup opens the same options. Widgets placed before this keep working and take the new default look; a volume widget stays a volume widget.

Redraws happen on a song, button, setting, size or day change. A progress bar moves every 30 seconds (60 on weak chips), and only while playing with the screen on. No new permissions.

CI run `52454696227` passed Rust checks, both APKs (ARMv7 and ARMv8), native library verification, R8 register checks and all 845 Kotlin unit tests after two 1-line fixes (`WidgetRenderer.kt:204`, `WidgetLayoutRulesTest.kt:132`). Device checks remain on the Surfans: reading a 2x2 and a 4x1, buttons after the app was closed, and Add widget with the launcher in use.

### Lyric timing

Line-timed lyrics are given word timing on the device by listening to the song: one step, no extra model and no upload. Supplied word timing is never replaced. Estimated timing is labelled as estimated and falls back to the line when the match is unsure.

### Home Wi-Fi safety

DAC It!, Discord sign-in, UPnP, WebDAV and Widdit now check who they talk to, limit sizes and attempts, and stay on the address they started with. DAC It! sound over Wi-Fi is not encrypted, and the app says so.

### Motion

Sheets, menus, reordering, library stages, the dock and Dazzle lyrics can be caught and redirected mid-move. The five `ui/components/lyrics/` views honor reduced motion and Deep Performance Mode (`DefaultAppleLyricsView` skips blur in Deep Performance Mode too), and `ObbyFloatingIconNavBar` maps `LocalNavPill` across inserted action buttons. The second pass on non-protected screens also honors Deep Performance Mode in `HigArmAndConfirmButton`, `LaunchWave` and `PlayerTransportBar`, converts `ObbyFloatingMiniplayer` drag thresholds to dp with vertical slop hysteresis, and adds `VelocityTracker` plus dp-scaled thresholds to the Mode and Play flick buttons.

### Small screens

On 480×640 the Add and Scan choices stack, the lyrics tools fold into one row, long sheets scroll above the keyboard, and dialog buttons wrap. A song without a cover shows a note once the cover is known to be missing.

Built by: Claude Opus 5.6 (coordination, playback, memory and storage work, F20 navigation, tab bar, widgets, merges, review), GPT-6.3 Astra (lyric timing), Gemini Helium (F20 gaps, lyric timing fixes, Wi-Fi safety, motion, small screens), DeepSeek V4.1 Flash Free (device sync plan), remote bandage session (widget CI fixes, storage cache breakdown, Obby nav pill slot mapping, lyrics and non-protected motion pass 2, `v1.0.17-nightly.2` release).

## v1.0.17-nightly.1 (151) — release candidate

Pure Mode master switch: `PureModeGate` now gates every sample-altering path (EQ, ReplayGain, loudness matching, Crossfeed, Dazzmosphere, Dazzhhh, correction file, speed and pitch, 432 Hz, tube, R2R, dither, ISO 226, limiter, balance, compressor, skip silence, MixxIt! automatic/custom blends, and Mixxit+ stems). Gapless, volume, Direct USB and output choices stay untouched. Saved settings are never overwritten and return when Pure Mode turns off. An active blend finishes cleanly before staying pure. Dimmed affected switches show "Paused by Pure Mode" and offer to turn Pure Mode off on tap; the "MixxIt! ..., waiting for next" line hides while Pure Mode is on. `rust-core/src/fidelity.rs` is unchanged. Unverified on hardware devices, emulators, and ARMv7.

New sound tools: Pure Mode, Crossfeed, correction files (WAV) and a rebuilt DazzU blind test with equal loudness and repeat checks. Results from the old DazzU should not be trusted.

New library tools: Library health, "Which version is this?", album and playlist download folders with an `.m3u8` file, Prefer CD Quality, Source status and a start page for any library place.

Backups now include playlist references, listening history, pins, likes, equalizer profiles and bindings, portable preferences and themes. Restore reports missing or failed sections separately. Older files can restore their saved preferences, pinned artists and themes. Sign-ins and music files stay out. Awaiting CI and device checks.

Lyrics: Big Words style, rebuilt Spotlight, translation on top, a new mini lyrics line change, a seamless lyrics window and better word timing sources. Window styles with brand names are now Groove and Pulse. Kugou word timing and Apple animated album covers were left out.

Players: Dazzle rebuilt with Square (default) or Flow artwork, new Dazzle, Groove and Pulse seekbars, glass lit by the playing clip, and one shared button row for every player except dazu!, dazhu and Dazzle. Edit Player Layout covers every player. Swiping the play button left is next on all of them. Tapping a deck or arm no longer plays. The lock screen uses the chosen player.

Moving artwork is off by default and uses only unmetered Wi-Fi until its mobile data and metered Wi-Fi switches are on. Settings are regrouped at one width.

Fixed: play from the miniplayer right after startup, and playback changing when swiping to Recents.

Owner reports on a Surfans F20 Pro+, fixed here but not confirmed on that player:

- MixxIt! hiccup when a blend hands over to the next song. The Android output now stays open after a blend and the next song is converted to its rate until a seek or the end of that song, so that song is not shown as Bit-Perfect. Loudness and deck filter changes glide. Direct USB already held its clock.
- The same song twice while shuffling. Shuffle plays one copy of each recording, and Smart Shuffle waits until nine tenths of the other songs have played.
- Battery went from 80% to 20% in about 5 hours. Recorded only: there is no earlier figure to compare with.

Found while testing on the emulator:

- Test builds of 151 opened and dropped the next song's decoder many times a second with MixxIt! on. The playback method had grown past 256 registers and R8 checked the wrong value in four places. Build 150 is not affected. The play call is now one object, a failed next song waits before another try, and CI rejects any playback method over 256 registers.
- The next local song is now opened off the audio thread, so opening it can't interrupt the one playing.
- A library scan labelled every lossless file 24-bit / 44.1 kHz. It now reads the real format. Existing libraries are corrected by the next scan.
- Files on the device showed a "Cloud" badge in the queue. It now says "Library".
- On a 480×640 screen the cassette, vinyl, CD and Spectrum decks were cut off, and Dazzle lost its cover. Decks now shrink to fit, so their own keys are small there; the button row below stays full size.
- Follow-up reviews by other models found and fixed: stopping, seeking or pausing in the last moment of a song, a queue edit while the next song opens, lost samples when a held output ends, the scan re-reading every file each time, and shuffle announcing one song and playing another.

Rust: the shared rate converter for blends is now a windowed sinc filter. A review of this build also led to fixes in Library health undo, playlist file ownership, lyric word timing, lock screen queue clearing, touch sizes and screen reader buttons.

Beta readiness audit (29 Dec 2026), fixed here:

- Music server and network share sign-ins moved to encrypted storage that Android backup skips. Existing ones move at the first start.
- The updater offers only releases of the chosen channel or steadier ones, honours Later and Skip at startup, and checks size, SHA-256, package, version and signer before opening Android's installer. CI refuses a release signed with another key.
- The audio path card says "Selected path" and no longer claims Bit-Perfect. Only the Rust status does.
- PRIVACY.md now names the microphone use, automatic song lookups and the update check.
- Lost connections no longer mark songs as missing. An unreadable local file is skipped, three in a row at most and never on Direct USB. Up Next survives Android closing the app. Playback waits for a call to end. Save failures are reported. Play Alongside is applied at startup.
- Battery: listening history is written every 30 s instead of 5 s, and only placed widgets refresh. Meters run only while something shows them. The system hears about the position only when it drifts. Hidden screens, moving artwork and a paused song stop polling. No battery measurement yet.
- A second review by GPT-6.3 Astra found 11 more problems, all fixed with unit tests: sign-ins lost after a temporary Android keystore failure, plain sign-ins reaching Android backup when their move failed (settings now live in `dazzit_settings_v2`, the old file is excluded), a crash when a sign-in can't be saved, songs marked missing after a slow match, an endless retry of a damaged song, late errors stopping the wrong song, a new queue lost at startup, Play during a call, looser update checks, a hidden stable release and undercounted merged history.
- `.github/workflows/device-check.yml` runs a build on cloud emulators, one at 480×640 on Android 12, and saves screenshots.
- Open-source licences in Settings, About. `THIRD_PARTY_NOTICES.md` lists every component.

Auto-Lyrics: the speech models never produced words, only timed ♪ markers, so their downloads and switch are hidden (`SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE = false`). Smart Sync stays and is labelled as estimated. Earlier downloads can be deleted in Settings. Audio-aware timing is planned as a separate build.

Built by, for the record:

- **Claude Opus 5.6**: coordination, most of the features, playback fixes, battery and emulator work.
- **GPT-6.3 Astra** (Codex and OpenCode): backup and restore, beta readiness audit, battery audit, playback and file safety reviews.
- **Gemini Helium** (Antigravity): hidden-screen battery fixes, accessibility, Auto-Lyrics cleanup, player, lyrics and settings reviews.
- **DeepSeek V4.1 Flash Free** (OpenCode): open-source notices, library scan, shuffle and artwork video reviews.

Owner decision (29 Dec 2026): NewPipeExtractor (GPL-3.0-or-later) stays for now, although the app is MIT and also ships proprietary Google and Discord libraries. Find a better alternative, get proper licence advice, and remove it once the alternative works.

## Smaller APK: Japanese dictionary download

The Kuromoji dictionary (13.3 MB of the APK) is no longer packaged. It downloads once from Maven Central, pinned by SHA-256, on unmetered Wi-Fi or from the Download button in the lyrics options; Local mode blocks it. Until then kana-only lines romanize by rule and Kanji lines stay as written. The tokenizer is released after 90 seconds idle. Not built or run yet: check APK size, the download, and Japanese romanization in the compact build.
Smaller APK: the two ONNX Runtime libraries (18.5 MB in the ARMv8 APK, 13.1 MB in ARMv7) are no longer packed. MixxIt! Vocal Clearing downloads them from Maven Central with its model (6.3 MB and 5.8 MB), checks fixed SHA-256 hashes, and removes them with the model. A model saved by an older version fetches them on unmetered Wi-Fi, or from the MixxIt! sheet. Local mode stops these downloads. The hashes and byte ranges were checked against the official 1.20.0 AAR. ONNX Runtime ignores its library path setting on Android, so `OnnxRuntimePack.kt` starts its Java side directly; this is checked by reading its source only. Before release, download a model on both APKs and confirm the sheet says "Model pack ready". The release rules now keep the ONNX classes, as its documentation asks. The lyric models never reached ONNX (their files are saved without the `.onnx` ending the check looks for), so they do not download it.

## v1.0.16-nightly.9 (150) — published prerelease

Published 29 Dec 2026. The tag run (52334807833) passed Rust checks, Android tests and both APK builds. The attached ARMv8 APK matched GitHub's SHA-256, installed on the Android 17 emulator and cold-started to Settings with no crash. ARMv7 startup and hardware playback were not tested.

Verified 29 Dec 2026: Rust checks, Android tests and both APK builds passed on `next/150` (bba9806). The ARMv8 APK from that run installed and cold-started to shell selection on the Android 17 emulator with no crash. ARMv7 startup and everything on hardware remain untested. DESIGN.md section 13 lists which of ten reviewed design skills apply; documentation only.

Owner approved the Android volume correction and completion of the remaining Android backlog before beta. Managed PCM, single-deck playback and DSD converted to PCM now leave media volume to Android. Player sliders use confirmed system steps. Direct USB app gain, fixed-volume devices, ducking and fades keep their gain controls. Start low: the same Android step may sound louder. Check hardware volume keys, speaker/headphone changes, Direct USB and fallback on device.

Lyrics animation settings include replayable Rise and glow, Shimmer sweep, Word lift and Plain sweep previews. Dazzle Flow and Spotlight animate words within fixed line breaks. Check word timing, line-only timing, reduced motion and playback on hardware.

Split landscape players use equal halves, center mini lyrics over the left stage, and show the selected full lyrics on the right during control fade when lyrics are available. Transport spacing accounts for Queue, Mode, Play and navigation. Verify narrow layouts, tap to restore, and full-screen exceptions on device.

Vinyl and Flow have separate Match artwork color toggles for translucent discs, default on. Both Vinyl deck variations share the Vinyl setting. Cluster uses thumbnail-first loading, a separate prefetch ring and a single transform per cover. Check cold-cache swipes and frame timing with a real library; no measured FPS claim.

Backlog completed in this build:

- Navidrome / Subsonic and Jellyfin browsing by artist, album, playlist, starred and search. Playlists and logs hold only an opaque song reference, never an address or sign-in. HTTPS only.
- Google Cast for local files and server songs, relayed by the phone. YouTube songs are not cast. Cast SDK stays at 22.3.1 because 23 needs a newer compile SDK.
- Small control animations and optional interface sounds, off by default and silent during Direct USB, Bit-Perfect and casting.
- Seven further audit gaps: album edits stay within one release, Local mode stops detail-page searches and running downloads, YouTube export reads the whole library before writing and reports refused writes, Spotify checks every page before adding, artwork-only saves report failure, and tag comments read back.
- MixxIt! over Direct USB keeps one DAC connection through an overlap. Only the blend, processed audio or a held clock goes through the Rust converter. Without an overlap, a different rate reopens the DAC at its native rate. Strict mode never holds another clock. Status is reported from the actual route.

Not tested on hardware: Direct USB blends and seeking after one, a Chromecast, real servers, and tag writes on real files.

Seven audit fixes: retained tag recovery on failed restore, confirmed speaker volume, Local mode cancellation for imports and casts, exact USB mute, explicit skipped repeat counts for unique playlists, and reset wall selection on reorder. One full-size silk wallpaper, landscape navigation island with a dedicated glass source, compact landscape miniplayer and expanding Home search.

## v1.0.16-nightly.8 (149) — published prerelease

Stabilization review: see [docs/AUDIT.md](docs/AUDIT.md) for seven source findings and reproduction checks. Prioritize tag recovery, stale speaker volume and ongoing imports after switching to Local. No runtime changes in this audit.

148 passed CI but crashed on Android 17 with a VerifyError in LocalAudioEngine.playUri. Do not publish .7. Build 149 protects this class from R8 optimization. Main and tag CI passed; both APKs attached. ARMv8 SHA-256 matched GitHub and the APK updated 148 and cold-started to shell selection on the Android 17 emulator. ARMv7 startup and physical playback remain untested. DESIGN.md includes the UI Craft and Living Page review guidance. Fixes only until hardware testing supports beta.

## v1.0.16-nightly.7 (148) — rejected draft, historical notes

**State on 28 Dec 2026.** All work is on `next/148`. What was built and every known limit is in docs/AUDIT.md. What to check on hardware and what is left is in docs/NEXT-PHASE-HANDOFF.md. Nothing in this build has been tried on a device yet. Report to the owner only for failures, decisions, questions and completion.

Built: Apple-style sliders, drag-to-reorder lists, tag editor, easier seek bars, pipeline volume, faster glass popups, MixxIt! status line, navigation lens, card transparency, translucent vinyl, Discs style of Flow, 3D wall fly-home and faster covers, playlist link import, quick add, Speed Dial, lyric posters, live widgets, Secure DNS, casting to UPnP speakers, app volume per USB DAC.

Release checklist (1–3 complete, startup and publication pending):

1. CI must pass on `next/148`: `gh workflow run CI --ref next/148` (about 15 minutes). Do not build on the owner's PC, it is short on memory.
2. Fast-forward `main` to `next/148` and push.
3. Tag `v1.0.16-nightly.7` and push the tag. That run builds and attaches both APKs.
4. Check both APKs are attached, cold-start one on a device or emulator, then publish as a pre-release.

Unfinished, not in this build. Both branches hold early code that was never built or tested:

- `next/148-servers`: browse Navidrome / Subsonic and Jellyfin by artist and album. Server songs in playlists must not save sign-in values, and links with sign-in values must stay out of logs. Qobuz only through the existing addon system. Basic Subsonic album browsing is already in build 148.
- `next/148-motion`: small icon animations and quiet interface sounds. Sounds must be off by default and silent during Bit-Perfect, Direct USB and casting.
- Google Cast (Chromecast) was not assessed. Casting covers UPnP / DLNA speakers only.

After this: fixes only, then `v2.0.0-beta.1` after about a week of trouble-free daily use.

## v1.0.16-nightly.6 (147) — test build

Build 146 failed CI on one new Clippy lint in a MixxIt! test (rustup stable moved to 1.101), so it never got APKs. Fixed it; `scripts/check.sh` passes locally with 167 Rust tests. Build 146 had already passed both APK builds and Android unit tests in CI. Same app code otherwise. Hardware listening, USB relock, live Spotify writes and frame rates remain unverified.

## v1.0.16-nightly.5 (146) — test build

See docs/NEXT-PHASE-HANDOFF.md for open work. First integration compile flagged the Local search icon lambda; corrected for the release build. CI and hardware validation pending.

ARM64 Rust library and UniFFI bindings built. The isolated mixer harness passed 21 tests. Re-run integrated checks after all agent edits, including the six Spotify playlist tests. Spotify writes require playlist permissions; duplicate or unverifiable rows are blocked. Failed download retries last for the session. No live Spotify writes tested.

Popup and player changes reduce backdrop blur resolution, fade portrait video from its first frame, stabilize lyric fade timers and move audio header reads off the UI thread. Four new tests await execution. Profile Pipeline frames and verify lyric scrolling on hardware. Startup account sync now waits for settings, the library and restored playlists, and defers while Local mode is active. Native MixxIt!, Spotify editing and offline isolation are still under integration. No new release.

## v1.0.16-nightly.4 (145) — playlist recovery and discovery

Added ranked YouTube Music matching with fallback candidates, manual saved matches, bulk retry, direct Spotify additions, bounded parallel imports and editable local playlist copies keyed by source ID. Reordering and removal affect Dazz It! copies; reimport can restore removed tracks. Added an opt-in title/album label filter and artist allowlist, battery settings shortcut, local feed cleanup, multi-artist indexing, genre search and diagnostic warnings for UI stalls, decoder jumps and USB underruns.

Before the version bump, local debug and compact builds, 502 Android tests and scripts/check.sh passed. Opened Advanced through search on the API 37 emulator and shortened the clipped filter description afterward. The AI filter uses explicit labels and may miss unlabeled uploads.

Release checklist: cold-start the signed build, verify saved matches after restart, check Spotify writes with an editable playlist, and test local mode during streaming. Remote reorder/removal, complete offline isolation, portrait artwork and lyrics stability, real-network MixxIt! timing, native deck handoff, USB relock, internal DAC routing and popup frame measurements remain open.

## Playlist and feature comparison after build 144

Static review against the supplied ReChord 1.32.8 notes. Custom playlist edits and Spotify export exist, but direct synced Spotify edits and saved manual YouTube Music matches remain gaps. Playback tries one online candidate after local lookup. Check unavailable downloads separately on device. No playback benchmarks or app changes in this review.

## Handoff review after build 144

Static review only. P0 still needs native deck handoff, real stream and USB checks, and popup frame measurements. The build 134 P1 foundations still need app integration for lockscreen launch, per-DAC settings, library date sorting, artist indexing and spectrum layout selection. Check notification actions and expand Subsonic beyond the settings preview.

## v1.0.16-nightly.3 (144)

Fixes the v1.0.16-nightly.2 startup crashes. `LocalAudioEngine` no longer carries a captured nullable `MediaDataSource` across the MixxIt! preload path, avoiding an R8 register-allocation bug that emitted invalid DEX verified by ART 15, and stream-deck fields now initialize before `DazzitViewModel` starts its init collectors. Surface effects now defaults to off. Verified with 499 Android tests, 163 Rust tests, both CI APK builds, and startup of the final CI armv8 APK on the Lenovo TB321FU tablet (Android 15), with the Surface effects toggle confirmed off in Settings.

## v1.0.16-nightly.2 (143)

Published with both architectures. Connects cached and progressive incoming tracks to the existing overlap path. A prepared stream without an intro cue defaults to a four-second smooth blend. An unavailable deck falls back to normal queue advance. Queue cancellation closes unclaimed readers only. Streaming source identity is retained at handoff. Verified debug build, 499 Android tests and 163 Rust tests. Playback and reliable timing on real networks, physical DAP and USB transitions, and full native deck migration remain open.

## v1.0.16-nightly.1 (142)

Eligible local MixxIt! playback can prepare a second deck after 10 seconds. Weak DAPs, deep performance, strict relock and exclusive outputs retain conservative timing. Pending queue candidates are checked every 500 ms before blending. A failed early open gets one normal outro retry. Local debug assembly and project checks passed. Test queue edits, decoder startup stalls, battery use and Next latency on physical devices before claiming a measured improvement. Streaming overlap remains open.

## After build 141

Manual Next now requests a two-second smooth blend for an already buffered local pair before the automatic fade. Unprepared decks and mechanical players keep normal Next. The producer sleeps on a full ring until consumption or interruption. Verified 495 Android tests, debug assembly and 163 Rust tests. Device latency, audible smoothness, earlier mid-track preparation and streamed overlaps remain unverified or pending. This change is outside nightly.9.

## v1.0.15-nightly.9 (141)

Release target for the design audit and initial MixxIt! changes below. DESIGN.md now includes Open UI as an interaction reference.

## Design fixes and P0 progress on 81e8e44

Follow-up on e9baab2. See docs/DESIGN-COMPLIANCE-AUDIT.md for UI coverage. Added local cue caching with revision checks, native silence edge analysis, phrase snapping, stateful Rust tempo stretching, rate policy and mix fidelity reporting. Android still coordinates local deck playback. Progressive stream playback now warms up to 512 KiB for the queue preview at 75% or 35 seconds remaining, whichever comes first. Reuse requires the same stream URL. Full-download mode is unchanged. Rust now scans the warmed prefix for the first audible window with a 60 ms lead-in. Queue advances can use this cue when silence skipping is on and no resume position exists. Unsupported or incomplete prefixes fall back to normal playback. Verified with synthetic PCM only. Real AAC and WebM/Opus streams, live overlap, manual Next emergency fade and full native deck handoff remain open. Do not mark P0 complete or advance to lockscreen work yet.

Verified scripts/check.sh (163 Rust tests), arm64 native build and generated bindings, 493 Android tests and assembleDebug. No device frame measurements, live listening, USB relock or Surfans wheel verification in this pass.

## Design review at 81e8e44

See [the compliance audit](docs/DESIGN-COMPLIANCE-AUDIT.md) for menu reachability, touch sizing, motion and glass findings. Documentation only. The next-phase testing gate and priority order remain in force.

## v1.0.15-nightly.8 - Liquid Glass dock and popups (code 140)

Removed the dock backing card. The mini-player, search and navigation share a live backdrop with a thin diagonal rim. On supported Android 13+ devices the shader bends only the outer 10 dp and boosts saturation. Menus, dialogs and sheets sample the window beneath them. Deep Performance Mode and low-end devices skip the expensive lens. Restored the optional fading battery indicator with a hard limit at the current charge.

The debug APK built, all 485 Android tests passed, and scripts/check.sh passed with 153 Rust tests. Visually checked Obby on the 4 GB API 37 emulator, including Home over colored cards, Settings, the feed menu, Audio Pipeline and Output. Still check Daxx and Pixel visually, a populated Library, the battery glow at partial charge and the Surfans fallback on hardware.

## v1.0.15-nightly.5 through .7 - Compact controls, popup edges, droplet entry and local playlist fix

Nightly .6 switched the main interface to static Inter v21 font weights. Nightly .7 corrected the packaged version to code 139.

Shared dock collapse state across tabs. Compact controls follow the outer edge and hide the overlapping battery reading. Removed shadows behind translucent menus and dialogs. Droplet mode skips container resizing and reveals the default full-bleed cover through a feathered radial mask after impact. Fixed `Save Local Only` folder playlists disappearing from Library's Local and All tabs when Home is in Online mode (`buildCategoryItems` in `StitchChrome.kt`). Verified: `DazzitCoreTests` and `LibrarySelectionTest` passed (`BUILD SUCCESSFUL`). Verify transitions and frame pacing on device.

## v1.0.15-nightly.4 - Adaptive launcher icon safe-zone fix (nightly, code 137)

- Sized `ic_launcher_foreground.xml` from `108dp × 108dp` down to `72dp × 72dp` centered inside the adaptive icon canvas so the logo is no longer zoomed/clipped on Niagara Launcher, Samsung A04, Surfans F20 Pro Plus, or circular/squircle masks.

## v1.0.15-nightly.3 - Player dismissal, popup focus and dock glass

Removed destination recession and pre-exit drag reset. Output shares the same window blur as other player sheets. Separated scrolling sources from dock glass, tuned material opacity and cached edge refraction, replaced the Daxx battery strip with a percentage and made tab selection neutral. Performance Mode bypasses heavy effects.

Debug build and 476 tests passed. API 37 Medium Phone smoke checks covered Obby Home through glass, Settings and Library navigation, expanding/minimizing an idle player, Output backdrop blur, Pipeline and Info. Still verify playback frame pacing, EQ handoff, Daxx, light themes and weaker devices.

## v1.0.15-nightly.2 - P2 foundation batch (nightly, code 135)

- **Playlist sorting (#151):** Added `PlaylistSorter.kt` + `PlaylistSorterTest.kt` (`7/7` passed) supporting `MANUAL`, `TITLE`, `ARTIST`, `ADDED_DATE`, `RELEASE_DATE`, and `DURATION` (asc/desc, undated last).
- **Secure DNS / DoH config (#85):** Added `DnsOverHttpsConfig.kt` + `DnsOverHttpsConfigTest.kt` (opt-in, Cloudflare/Quad9/AdGuard/custom https validation).
- **Unified playlist link parser:** Added `PlaylistLinkParser.kt` + `PlaylistLinkParserTest.kt` (`6/6` passed) for Spotify, Apple Music, Qobuz, Deezer, and YouTube Music playlist links.
- **Surfans F20 Pro Plus wheel/D-pad check:** Confirmed `DapControls.kt` maps wheel/volume/D-pad keys cleanly; per-screen focus-ring visual audit on real DAP hardware remains pending.

## v1.0.15-nightly.1 - P1 foundation batch (nightly, code 134)

- **Fullscreen lockscreen player:** Added `LockscreenPlayerActivity.kt` (registered in `AndroidManifest.xml`, API 27+ `setShowWhenLocked`/`setTurnScreenOn` with API 26 fallback, playback + unlock only).
- **USB preferences per DAC:** Added `PerDacUsbPrefs.kt` + `PerDacUsbPrefsTest.kt` (5/5 passed).
- **Full release-date sorting (#92):** Added `ReleaseDateSort.kt` + `ReleaseDateSortTest.kt` (4/4 passed).
- **Multi-artist splitter:** Added `ArtistSplitter.kt` + `ArtistSplitterTest.kt` (6/6 passed).
- **Graphic spectrum visualizer (#141):** Added `SpectrumVisualizerLayout.kt` (32-band live telemetry, Performance Mode freeze).
- **Subsonic / OpenSubsonic client (#62):** Hardened `SubsonicClient.kt` (https/localhost rules, salted MD5, pure JSON parsers, all 7 URL builders) + `SubsonicClientTest.kt` (6/6 passed).

## v1.0.14-nightly.9 - dazu! clean-room .osb/.osu storyboard support (nightly, code 133)

- Added clean-room osu! storyboard parser & timeline evaluator (`OsuStoryboard.kt`), bounded `.osz` / folder storyboard importer & store (`OsuBeatmapImporter.kt`, `ImportedOsuStore.kt`), and Compose renderer layer (`DazuStoryboardLayer.kt`) honoring Performance Mode.
- Verified: `OsuStoryboardTest` (6/6), `DazuStoryboardImporterTest` (4/4), and `OsuBeatmapAndLyricsUpgradeTest` (5/5) passed.

## v1.0.14-nightly.8 - Surface effects and Advanced settings

Moved picker spacing inside its animated panels. Grouped Advanced settings by task. Daxx and Obby navigation now refract the backdrop on eligible Android 13+ devices, with lightweight fallbacks. Device checks pending for appearance, frame pacing and dropdown collapse. See docs/NEXT-PHASE-HANDOFF.md for the merged post-testing roadmap.

## v1.0.14-nightly.7 - Main lyrics

Spotlight defaults for new settings. Saved Line by Line, Dazzle Flow and both karaoke choices remain selectable. Added Cue Cards, Teletype and motion-aware entrance. Timed words take priority over estimated phrase progress. Unsynced text stays browsable. Grouped settings callbacks to avoid JVM method size limit. Verify on hardware with long phrases, CJK readings and reduced motion.

## v1.0.14-nightly.7 - Edge Deck and analog lighting

Edge Deck uses a lower pivot, a longer scaled arm and a lead-in at 96% radius. Disc placement is unchanged. Added artwork lighting and contact shadows with a Performance Mode bypass. See docs/PLAYER-GAP-REVIEW.md for the comparison. Debug assembly, 425 Android tests and scripts/check.sh passed. Physical reach, appearance and frame times on Surfans remain unverified.

## v1.0.14-nightly.7 - Analog textures and UMat3

- Added procedural surface grain, grooves and reflections on Vinyl, Edge Deck, cassette, portable cassette, CD, tray and open reel variants. No deck layout or behavior changes. Renamed the tonal finish to UMat3 without changing its storage key.
- Debug APK built. Android tests (total, failures, errors, skipped) [425, 0, 0, 0]. scripts/check.sh passed. Appearance and rendering cost on hardware remain unverified.

## v1.0.14-nightly.7 - Dock, material and popup polish

- Home, Library and Settings share dock geometry and material treatment. Sheets, menus and dialogs share depth policy. Player entry defers depth and ambient animation reads to rendering.
- Added Translucent with adjustable opacity, customizable wood, anodized aluminum and carbon fiber. Updated glass, surface controls and performance fallbacks.
- Debug build successful. Android JUnit totals (tests, failures, errors, skipped) [425, 0, 0, 0]. scripts/check.sh passed, including 153 Rust tests. No device screenshots or frame pacing measurements yet.

## v1.0.14-nightly.3 - Edge Deck portrait vinyl scale & tonearm geometry (nightly, code 127)

- Matched Edge Deck portrait vinyl disc framing to full-bleed top-to-bottom left-cropped proportions (~35% left crop, right rim ~76% width, spindle and label kept visible across phones and tablets).
- Kept Edge Deck's own bottom-right gimbal tonearm design and rescaled its pivot/reach to track grooves cleanly (`0%–100%`) and park off-disc.
- Verified: `:app:compileDebugKotlin` and `VinylEdgeWidditR2rSquigTest` (8/8) passed.

## v1.0.14-nightly.2 - Whole-app review fixes, MainActivity split & Earmagination wiring (nightly, code 126)

- Split Home, Library, and Settings out of `MainActivity.onCreate` to clear the 64 KB JVM bytecode limit.
- Wired **Earmagination** (route, EQ entry button, live Auto-PEQ apply/restore, floating return pill) and **per-track lyric timing offset** into the player's `-0.1s / Sync / +0.1s` bar (separate from global offset).
- Fixed Rust local FLAC/WAV/ALAC USB DAC routing + Tier A/gapless skip, and Mixxit! Deck-2 format-change race + early silence handoff.
- Unified Performance Mode across wallpaper, visualizer, cards, and karaoke clock; made `Material 3` / `Matte` / Performance Mode opaque without blur on cards & sheets; fixed Default Player artwork bleed in split-landscape; tightened compact `480×640` / large-font sizing; fixed empty-library `.bak` restore and Dazzle unsynced lyric intro guard.
- Verified: `:app:compileDebugKotlin` and targeted unit tests passed (`EarmaginationEngineTest` 4/4, `PerTrackLyricOffsetTest` 4/4, `StorageSafetyTest`, `HigPrimitivesTest`, `FolderHierarchyAndCodecFormatTest`, `KaraokeSyncPrefsTest`).

### Earmagination UI & DESIGN.md update

- Polished `EarmaginationScreen.kt` (light/dark target curve colors + high-contrast amber icon badge, readable loading/error overlays over curves, identical-model status copy, left dB axis labels, tightened spacing) and cleaned an unused import in `EarmaginationPill.kt`.
- Added Section 6 (*Current Refined Visual Look*) to `DESIGN.md`.
- **Verification:** Kotlin compilation reached bytecode generation with no errors reported in `EarmaginationScreen.kt` or `EarmaginationPill.kt`, then failed on the pre-existing `MainActivity.kt` `MethodTooLargeException` (left untouched per task scope). `EarmaginationEngineTest` could not run because `:app:compileDebugKotlin` failed. Live Compose UI visuals are unverified on device.

## v1.0.13-nightly.9 - Smart Sync stop/intro guard, Liquid Glass perf, folders & codec badges (nightly, code 124)

- Smart Lyric Sync & non-timestamped lyrics hold during intro melodies and add a **Stop Smart Sync / Stop Auto-Scroll** failsafe button.
- Replaced L/R channel balance text box with a center-detent slider + side readout matching Bass/Treble sliders.
- Optimized Liquid Glass blur caps & overlay layers, added global **Glass transparency** slider (`20%–100%`), and added Default Player **Artwork Bleed** toggle (on by default).
- Removed `"Synced Lyrics"` / `"Artwork View"` pill alert, added **Ranking** button next to **Share** on Dazz Wazzit!, and extracted `renderEqScreen(...)` from `MainActivity.onCreate` to stay under the JVM bytecode limit.

### Folder hierarchy, title morph & audio codec badges

- **Folder hierarchy (`FolderFileManager.kt`):** Library → Folders now builds a true hierarchy of immediate child folders plus direct files at every level instead of flattening all leaf folders at root. Folder rows show name, parent-path subtitle, subfolder/track/duration/lossless counts, artwork thumbnail with folder emblem, and existing playlist/export actions.
- **Navigation polish (`FolderFileManager.kt`):** Added up-navigation pill, breadcrumbs, spring-driven horizontal drill-down/up list transitions, and a vertically morphing hero folder header (title, parent path, track count + total duration) that respects reduced motion.
- **Audio codec badges (`AudioCodecBadge.kt`):** Badges now use crisp 1dp-bordered dark technical plates with bolder codec labels and tabular monospace detail segments (`FLAC · 24-bit · 44.1 kHz`, `Hi-Res · 24-bit · 96 kHz`, `DSD 128`, `AAC · 320 kbps`). Legacy preview labels (`24/96k`, `16/44.1k`, `96k`) normalize automatically. Fidelity/OutputStatus logic untouched.
- **Verification:** On a clean-HEAD worktree containing only these changes, `:app:compileDebugKotlin` passed and targeted unit tests passed (`FolderHierarchyAndCodecFormatTest` 4/4, `PolishDownloadsSyncAndRedesignTest` 5/5). Live Compose UI/animation visuals remain unverified on device. The shared working tree had unrelated in-progress edits causing `MainActivity` `MethodTooLargeException`.

## v1.0.14-nightly.7 - CI release asset staging & dry-run validation

- `.github/workflows/ci.yml` now triggers on `v*` tag pushes and runs a `release-assets` job after `rust` and `android`. It stages both ABI APKs with exact `DazzIt.-v<version>-armv7-Android8+.apk` / `-armv8-Android8+.apk` names, verifies ABI contents and shared signer identity, creates a draft release when absent, and uploads only missing assets without overwriting existing ones. Signing configs are unchanged.
- Added `scripts/check-release-assets.py` dry-run validator for exact filenames, SemVer ordering, ABI naming, signer digest metadata, downloadable asset metadata, and updater fixtures missing armv7, armv8 or both architectures. Local dry run passed 19 checks; the tag-triggered GitHub Actions run, `apksigner` step and live draft attachment are unverified until pushed and tagged.

## v1.0.13-nightly.7 - Recap, Speed & Pitch, Iz Dazz It?, Pixel shell & Surfans fixes (nightly, code 122)

### Personal recap and playback controls

- Dazz Wazz It now has six chapters, a 24-hour listening dial, format and persona reveals, and a standalone finale poster. Added calendar year and monthly trend buckets. Limited periods merge daily counters and session history without showing lifetime rankings. Top-song preview uses exact local IDs and playback snapshots.
- Speed & Pitch is a default swipebar button after Equalizer. Saved custom layouts remain unchanged. Six pitch processor tests passed using synthetic inputs.
- Integrated debug APK built. All 383 Android unit tests and 153 Rust tests passed. Windows Clippy failures below remain. Device visuals, playback restoration and listening quality need hardware verification.

## v1.0.14-nightly.7 - Iz Dazz It?

- Added deterministic daily song selection, streak scoring, round history and multilingual title matching. The game launch skips the animated splash in Performance Mode.
- Integrated daily replay and best score, clue timeline, guess history and spoiler-free share. After lifecycle, contrast and compact layout fixes the debug APK built and all 371 Android tests passed. Device checks remain pending. Windows Clippy still reports the six existing unused-code errors listed below.
- Online quiz timers now wait for the selected track to report playback. Quiz exit cancels pending streams. Equal-width clue labels and a portable Latin script regex address compact screens and older Android compatibility. The debug build and unit suite passed again. Verify buffering and playback on hardware.
- Planned follow-ups are in [the upgrade backlog](docs/AGY-UPGRADE-PLAN.md). No backlog changes have been started.

## v1.0.14-nightly.7 - Surfans playback and shell updates

- Wired output picker now targets Android media port IDs and updates live local playback. Separate physical sockets require distinct ports exposed by firmware.
- Mixxit selects the existing transition path for supported lossless tracks and reserves shuffle candidates. Added pre-roll, stereo silence trim, decoder format updates and buffered handoff through the existing PCM writer. Requires two available decoders for overlap. Enable before starting a track. The phase pill follows active playback and overlap only.
- Added Pixel desktop chrome, stationary tab fades and a folding surface picker. Liquid Glass, Acrylic, Frosted, Prism, Material 3, Matte, Brushed metal and Y2K share theme colors. Surface effects off uses solid controls. Updated Obby contrast, system bars, theme defaults, volume and labels.
- Verification: debug APK built, 354 Android unit tests and 153 Rust tests passed. Windows scripts/check.sh stops at existing Clippy errors in local.rs, api.rs, dsd.rs and library.rs. Physical Surfans routing, silence, overlap, screen contrast and animation checks remain outstanding.

## v1.0.13-nightly.6 - Multi-PO DAP routing & Mixxit! fixes (nightly, code 121)

- **Multi-PO DAP routing (`DapDirectOutput.kt`):** On DAPs exposing multiple wired/line outputs (e.g. 3.5 mm SE + 4.4 mm / 2.5 mm balanced), `findPreferredInternalDapDevice` no longer pins `AudioTrack` to `firstOrNull()` (which locked output to 3.5 mm). It now returns `null` when `wiredOutputs.size > 1` so the DAP HAL routes to whichever physical phone out is active.
- **Mixxit! trailing silence & deck-2 format handling (`LocalAudioEngine.kt`):**
  - Added trailing-silence early advance fallback even when a second simultaneous `MediaCodec` decoder cannot open (`mixReady == null`) on single-codec DAPs.
  - Handled `MediaCodec.INFO_OUTPUT_FORMAT_CHANGED` in the Mixxit! deck-2 producer thread so sample rate / channel count changes rebuild `AutomixResampler` cleanly.

## v1.0.13-nightly.5 - Surfans F20 Pro Plus fixes (nightly, code 120)

- **Lyrics edition matching (`LyricsResolver.kt`):** Blocked the ±3s duration bypass (`allowTvSizeOverride`) when edition qualifiers differ (`rock`, `acoustic`, `live`, `remix`, `version`, `edit`, `demo`, `instrumental`, etc.), preventing mismatched studio cuts (e.g. `Ghost (Rock version) - muque`) from pulling shifted LRC timestamps.
- **Artwork fallback (`ArtworkLoader.kt`):** Added `MediaStore` fallback for `content://media/...` URIs (common on Android 8–10 DAPs like Surfans F20 Pro Plus): resolves sibling cover files via `_DATA` first, then falls back to `content://media/external/audio/albumart/<albumId>`.
- **Poweramp-style flat folders (`FolderFileManager.kt`):** Flattened `buildFolderLevel(...)` at root so every folder directly containing audio appears on one equal top-level layer regardless of subfolder nesting.

## v1.0.13-nightly.4 - Liquid Glass across Daxx and Obby (nightly, code 119)

- Added `app/src/main/java/app/dazzit/player/ui/hig/HigLiquidGlass.kt` with `LiquidGlassStyle` (`NavPill`, `MiniPlayer`, `Overlay`), `Modifier.higLiquidGlass(...)` (Haze frosted blur, curved inner luminance sheen, diagonal Fresnel specular rim), `LocalLiquidGlassEnabled`, and standalone API 33+ `LiquidGlassAgsl` refraction/dispersion shader source.

---

Older entries archived in [docs/STATUS-ARCHIVE.md](docs/STATUS-ARCHIVE.md).
