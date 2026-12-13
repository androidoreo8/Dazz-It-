# Gemini UI contract · P2

Start from codex/p2-backend until its consolidated PR lands. After merge use main. Build android-shell with ./gradlew assembleDebug -PdazzitLab=true after scripts/build-rust.sh debug and scripts/gen-bindings.sh from the repository root. The CI workflow is android.yml. The root app and dazz-it-ui-apk.yml are design references with a separate engine.

## Ownership

Work in android-shell/app/src/main/java/app/dazzit/player. Start with StitchShell.kt, DazzitTheme.kt, LibraryArcViews.kt, LibrarySpatialViews.kt and StudioScreen.kt. Keep the package and existing MainActivity wiring. Do not start a second player, register another observer, edit generated bindings or access USB directly. Rust owns decode, DSP, fidelity and source time. Kotlin PlaybackService owns the active LocalSession, descriptors, audio focus, wake lock and MediaSession.

## Transport v1

Use the internal Playback object in PlaybackService.kt from the main thread. Compose receives status and history through StitchShell. Read state on recomposition. Keep Playback.listener and setObserver owned by the host. Never parse history to infer state.

| UI | Kotlin call or value | Behavior |
|---|---|---|
| Library card | library.playNow(song, orderedSongs) | Pass the exact displayed order including search filters and sorting. Uses the selected route when available. |
| More | library.actions(song) | Explicit options only. |
| Queue | action("Saved queue")() | Opens the existing queue and route picker. Up to 32 documents. |
| Active item | Playback.uri, Playback.index, Playback.tracks | Nullable Uri, zero-based index, ordered queue. Duplicate URIs are valid. |
| Play or pause | Playback.pause(false) or Playback.pause(true) | Only when Playback.active != null. Read Playback.paused. |
| Previous and next | Playback.skip(-1), Playback.skip(1) | Previous at zero restarts. Disable Next unless Playback.canNext. |
| Scrub | Playback.seek(ms) | Long milliseconds within current item. Commit once on release. Disable for duration zero. |
| Time | Playback.elapsed and Playback.duration | Long ms, sampled about every 200 ms. No wall-clock extrapolation in UI. |
| Stop | Playback.stop() | Cancels pending replacement. Wait for active to clear. |
| Output | status parameter | Display verbatim. No inferred fidelity labels. |

Each seek or skip cancels the current worker and reopens the requested queue suffix after cleanup. Preserve pause. A brief transition is expected. No promise of gapless scrubbing. Sequential same-format queue playback retains the existing shared stream. The DAC clock counts audio submitted, not measured analog latency. Unknown lengths cannot provide reliable boundaries within a group.

## Library and sound

Use library.loadSongs { songs -> ... } and observe/forget as in StitchShell. Song exposes uri, title, detail and file. Use action("Index")() for the Android picker. History belongs to the player. Do not increment counts from taps.

Use eqOn and switchEq(Boolean) for live bypass. Use action("Parametric")(), action("Sound effects")(), action("Import EQ")(), action("Import measurement")() and action("Local targets")() for the existing editors. Keep the protective preamp, visible measurement attribution, stereo filters and DSP bypass. The tuning toggle changes speed and pitch together. Use the host toggle while stopped. Direct output uses existing hardware gain. Keep the gain warning and explicit opt-in separate from launch permission.

## Acceptance

Check rotation, background and notification controls, queue boundaries, paused scrub, stop during replacement and denied USB access. Verify Android sound returns after direct output. Preserve the diagnostics and credits entry points. Do not mark hardware verified from CI alone.

## Library additions

The Index action now opens the import menu. Keep folder and device scan separate from queue editing. The system picker owns file and tree grants. Device scan asks for audio-only access on demand. Keep library.actions(song) reachable for tags and artwork. In-app edits are local. Export copy applies the current form to a disposable file through tagCopy before copying to a new document. Search and artwork fetch are optional explicit requests to MusicBrainz and Cover Art Archive. Keep provider names visible.

## Lyrics and fallback search

Pass the host Lyrics object through StitchShell. Use lyrics.menu(uri) for lookup or import and LyricPanel(lyrics,uri,modifier) for the live display. Saved text is scoped to the document URI. Positive timing adjustments delay highlighting. Use Rust parseLrc for line timing and the playback cursor for position. Online catalogs run only on search. Keep names, per-provider failures and offline save confirmation visible. Use the TagEditor for multi-catalog metadata and artwork.

## BYOS v1 · source management

Expose an Add-ons screen in Gemini's UI. Use MainActivity.sources from a lifecycle coroutine. Never execute remote code. On URL entry call sources.preview(link), show preview.source.origin, catalog.name, catalog.tracks.size and distinct media hosts, then call sources.install(preview) only after the user accepts. Call sources.list() to reload. Refresh via preview(source.origin) and confirmation. Remove via sources.remove(source.id). Handle exceptions without echoing raw URLs. Display source.catalog.tracks with title, artist and album. Call MainActivity.playSource(source,index) on the main thread for playback. The existing route preference, DSP, pause and seek controls apply. The catalog is snapshotted as a queue. Only one network descriptor opens at a time. See [BYOS](BYOS.md).

## Queue transport and folder access

Use Playback.canNext and Playback.skip(1) or Playback.skip(-1). Playback.repeat(RepeatMode.OFF / ONE / ALL) affects the active queue. Changing single repeat reopens playback at the current position. Playback.shuffleNewQueues controls future selections only. These settings are session-scoped. The saved queue editor still holds 32 entries. Library and catalog queues can span multiple playback windows. Local playback opens up to 32 files at once, with possible transitions at window boundaries.

Expose MainActivity.imports.addFolder() separately from device scanning. It requires only the Android tree picker. imports.savedFolders() returns the saved roots. Call imports.rescanFolder(root) for a single root. Never request device-wide access on launch. Keep EQ out of the transport row per owner request. Fix quick scrollbar visibility independently of queue selection.
