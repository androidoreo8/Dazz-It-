# Status

## P2 · Original Gemini application

Baseline b4910cf. Root app is the primary target. See [interface ownership](docs/GEMINI-UI.md). Local playback adapter selects the Rust mixer for supported lossless documents and preserves the existing Android decoder fallback. TP65 direct USB is now opt-in through BP: Highest. Native session gain, ducking, fades, independent stereo PEQ, graphic presets, A=432 and tube/vinyl textures use the root app bridge. See docs/GEMINI-UI.md for import syntax and the offline AutoEQ API. No direct bit-perfect claim. Per-track DAC handoff and audible DSP behavior need device testing.

## Historical engineering lab notes · PR #14

## Gemini integration · b4910cf

Ported the updated XMB motion, orbit and spatial library implementations into android-shell. The root app retains Gemini's separate player. Preserve immediate playback, ordered library queues and the list layout. Dedicated folder picker, EQ switch moved to settings and persistent list quick navigation. Verify on tablet.

## P2 queue transport · acceptance pending

Taps now supply the displayed list and selected position. Preserve original order for previous/next, with bounded local windows and single-item BYOS reads. Repeat and new-queue shuffle APIs are available for Gemini. Folder selection and single-root rescan are independent of device scanning. The two prior launch exits were recorded by Android as permissions revoked. Trigger unconfirmed.

## BYOS v1 · backend handoff

P9 is now Bring Your Own Source. See [source spec](docs/BYOS.md) and [Gemini contract](docs/GEMINI-UI.md). P2 exposes catalog preview, installation, refresh, list, removal and single-track playback via Android proxy descriptors. No built-in sources. Pending Gemini UI, network playback on hardware, buffering and provider-specific work.

## Catalog fallback and lyrics · Android verification pending

Search all catalogs sends title and artist to MusicBrainz, Deezer and iTunes in parallel. Cover links come from Cover Art Archive or Deezer when available. Lyrics search uses LRCLIB, Karalyr and lyrics.ovh. Select one version to save offline. Read embedded text or import LRC / TXT. Now Playing → Lyrics shows line-level sync, per-track adjustment and tap to seek. No word highlighting. Test provider failures, nested library tracks, timing, pause and A432. Online provider availability and content rights vary.

## Library intake and tags · pending Android verification

Library + supports multiple files during playback, recursive persisted folder grants, folder refresh and optional MediaStore audio scanning. Scans are additive. Queue capacity remains 32. Track options → Edit tags & cover saves local overrides or exports a new audio file through Lofty 0.26.0 (MIT/Apache-2.0). MusicBrainz search sends title and artist only on tap. Cover Art Archive fetches a selected release thumbnail on request. No artwork is bundled from these services. Test provider grants after restart, lookup, export and large folders. Timeline animation is separate from seek reopening.

## P2 consolidated backend · device verification pending

See [Gemini UI contract](docs/GEMINI-UI.md). Supersedes the read-only timeline below. Rust publishes a per-track cursor for both sinks. Paused restarts begin silent. Seek reopens the queue suffix, trims decoder preroll and preserves pause. MediaSession and Now Playing expose previous, next and seek. Verify seeking on both routes, media buttons, queue changes across formats, Android handback and background playback before merging. Stable signing and daily-driver acceptance remain open.

## Combined Stitch UI — pending tablet testing

Ported Card Deck, Cluster, Door Flip, 3D Wall and list from the same 7a1545f UI build. Swipe the Home hero after playing indexed tracks. Recent and most played start with single-track Playing events above zero. File info and progress use actual metadata and Rust position callbacks. The progress bar is read-only. Settings groups output, sound, library, player and credits. Full-screen studio hosts the existing graph and editable Android controls. Picker, detail and confirmation dialogs remain native. No simulated recommendations, lyrics or seek controls.

## Stitch update — pending hardware verification

Ported the six arc and POV layouts, wave backdrop and bundled fonts from UI build 49057936335 (7a1545f). Font licenses are in Credits. Tap a card to play, use ⋮ for actions. Settings → Direct TP65 uses the current DAC gain for this session. Lower hardware volume first. Launch requests permission without claiming the interface. Android remains the default. Music no longer writes a fixed ceiling. Reject increases across format setup. Tone diagnostics retain their own levels. Check track replacement, USB release, artwork and rotation on device.

[Full roadmap and exit criteria](BRIEF.md) · [Library](https://github.com/androidoreo8/Dazz-It-/pull/6) · [Media](https://github.com/androidoreo8/Dazz-It-/pull/7) · [Studio](https://github.com/androidoreo8/Dazz-It-/pull/8)

- Working on the Y700: local lossless playback, direct TP65 up to 192 kHz, live EQ controls, saved queue and searchable file index.
- P2 in progress: foreground playback service and media controls. Next: player UI and library workflow.
- Still open: independent digital verification, second device matrix, higher direct rates and DoP.

**Current phase:** P2, library and player. Owner reports the P1.5 playback sounded fine overall. Individual EQ, join and stop effects were not separately rated.

First slice: explicitly add documents to an ordered queue, move/remove tracks and replay via mixer or TP65 after relaunch. Only user-selected documents get persistent read grants. Test variant Dazz-It Queue installs separately. Previously foreground-only. Module split, ViewModels, and full Gemini screen migration remain ahead. P1 queue build 0a12eda passed 115 Rust tests and Android CI. TP65 format matrix passed. Physical bit accuracy remains outstanding. Do not promote the fidelity label.

Local draft: saved graph colors, shuffle and reset. Result defaults to orange. Global search supports category and reviewer filters and punctuation-insensitive matching. Imported display names omit a trailing .txt without renaming files.

Graph Scale aligns measured, target and predicted curves independently at the selected Hz and dB. Defaults to 1 kHz at 0 dB. Display falls back to 1 kHz when the anchor is outside measured coverage. Disable alignment for the preamp-inclusive preview. Drag the left axis to change dB per division. No change to the Rust gain guard, fit or output.

## Stitch UI integration
Adapted HomeScreen hero, LibraryScreen guide arcs and empty state, SettingsScreen navigation rows and DAC artwork from main 8b81f2e. Compose library reads the existing index and updates after additions and removals. Mini player opens playback controls. Artwork is a placeholder until embedded covers are supported. Now Playing is partial. No seek, playback rankings or Smart DJ yet. No tablet control or verification for this build.

## Sound effects
Separate live PCM controls, off by default. Tube uses asymmetric soft saturation with adjustable drive and hiss. Vinyl softens treble and adds adjustable surface noise and sporadic ticks. The EQ switch is independent. Both effects use the Rust processing path, shared transition ramp and Processing status. No historical hardware emulation claim. Select Off to bypass.

## Dazz-It EQ · AutoEQ and graphic EQ
Graph above model and target selectors. Auto EQ previews a linked 10-band 20–8000 Hz fit. Gear opens stereo and custom limits. Apply commits edits. Tap band count to resize. Selected channel menu filters unavailable files. Built-in Dazz Da Target! uses the original AIME Target 2026 data by Always In My Ears. Owner confirmed audible EQ and bypass on Catalog. EQ switch restores the last applied parametric pair or graphic preset during this process. Graphic EQ uses 1–64 fixed logarithmic bands with ±12 dB sliders and the existing guard. Apply commits edits. Switching editors discards uncommitted edits. Presets are in memory. The USB ceiling remains −36 dB.

## Target files
Build d1d8d6c passed CI but failed on launch due to early preferences access. Superseded by lazy preference initialization in Dazz-It Catalog. CI debug signatures rotate so the new test app installs alongside Search.
Settings → AutoEQ targets, or Local targets in AutoEQ. Import ascending Hz and dB columns spanning 1 kHz. Use once or Save & use for a private text copy, available after restart. Choose a saved curve to reactivate it. Device-to-device backup and restore is on the P8 roadmap.

## Global reviewer search
Open Equalizer → Reviewer & model → Global search. Enter two or more characters and tap Search all reviewers. Searches public root, subdomain and lab-folder catalogs from the directory plus Dart, saved reviewer URLs and loaded sources. No subdomain enumeration. Queries stay local. Four workers at most. Catalogs cache compressed for 24 hours. Release catalogs clears the cache. Closing search cancels pending tasks. Failures counted separately. Reviewers omitted by the directory must be added by URL unless already known. External domains and nonstandard formats still require local measurement import.

## P2 UI decision
Owner selected Gemini's existing screens on main as the visual baseline. Merge actual layouts with the Rust-backed app. Navigation and theme alone are incomplete. Keep Rust and UniFFI for DSP, fidelity, playback and USB.

## Compose integration
Adapted the main branch Stitch navigation icons, tab bar and Material theme (8b81f2e) in android-shell with system fonts. Home, Library and Settings invoke the Rust-backed player. File picker, library, measurement and PEQ dialogs remain native Android views. Full Now Playing, album art and library screen migration still pending. No Kotlin engine replacement.

## AutoEQ (P2)
Dazz-It Fit. Select a measurement and fit to flat or pin a target via Target. Pin L and R separately for independent filters. Linked mode uses the current or pinned left measurement. Advanced optionally fits shelves and repeats coordinate fitting. Reported RMS is on measured 48 kHz design grid points before common headroom attenuation. Limits apply per filter. Long-press channel switch to link to the displayed channel. Session memory only.

Main 8b81f2e has a separate app/ Kotlin engine and Compose UI. Keep the Rust player in android-shell/ and do not overwrite the parallel implementation. Integration still needs review.

## Studio 51ccdb2 · Y700 / TP65
[CI](https://github.com/androidoreo8/Dazz-It-/actions/runs/48996510112) passed with 127 Rust tests. Tablet loaded 135 directory entries and Super* Review IEMs. Selected Moondrop Chu 2 L. Confirmed lower-right reviewer credit, measured and predicted curves and band drag. The next UI revision increases contrast below the plot.

Imported 64 non-flat APO peaking filters. Enabled A432 and played the 192 kHz 24-bit one-second FLAC via TP65. Expected and reported 195556 resampled frames, 0 packet errors, 0 underruns, verified 768 kHz clock and gain restoration. Returned EQ to bypass and tuning to off. Short stress check only. No battery, sustained throughput or digital loopback claim. Dazz-It does not bundle reviewer data. Search spans the catalogs loaded by the listener. External domains, arbitrary file conventions and unavailable channels may require local import.

## DSP follow-up within P2
Studio variant: adjustable 1–64 band editor, draggable graph, optional 54/55 varispeed at session start (A440 to A432), parametric APO-style .txt import and on-demand Squiglink reviewer directory. Only requested catalogs are loaded in memory. Model search spans loaded databases. Graph credit identifies the selected reviewer and measured channel. Local REW import supports ascending frequency and dB columns spanning 1 kHz. Predicted response is a calculation, not an actual listening measurement. Native Poweramp exports still need a real fixture. Lightweight UI mode deferred to P8. DSD playback now P2.5.

## Background playback build 47e03b6
123 Rust tests and Android CI passed. On Y700, sent Home and Android media Pause, Play, Pause, Stop on both mixer and direct 44.1 kHz FLAC. Five-second pause survived. Media sessions, service and wake locks released (power history confirmed REL). USB reported zero packet errors and underruns with clock and gain restored. Screen-off and physical lock-screen buttons not independently verified.

Dazz-It Media test package. PlaybackService owns focus, partial wake lock, open files and MediaSession through Rust completion and DAC handback. Home and screen-off should leave playback running. Pause keeps the stream open with silence for up to five minutes before Stop. Focus loss stops playback. Test both routes by sending Pause for more than four seconds, Play, then Stop while paused. Verify notification removal, DAC restoration and subsequent replay. No seek or per-track metadata within a grouped queue yet.

## Library build 543402d · TB321FU / TP65
121 Rust tests, formatting, Clippy, scripts/check.sh and Android CI passed. Installed alongside Queue. Indexed 14 matrix FLACs. Searching 192000 returned exactly the 16 and 24-bit entries. Added the 24-bit entry to the queue, removed it from the index, force-stopped and reopened. Direct queue playback completed all 192000 frames with zero underruns and verified clock and gain restoration. Re-indexing all 14 yielded 14 entries. No listening or loopback claim.

## Library slice
Index selected audio documents via Android SAF. Rust uses Lofty 0.26 without cover art. Kotlin caches title, artist, album, sample rate, depth and duration for search. Re-index to refresh. Files with unreadable tags fall back to filenames. A listed file is not a playback compatibility claim. Library and queue share grants. Test variant Dazz-It Library uses a separate sandbox, so reselect test files. No folder watching or DoP yet.

## Queue build ef5ab74 · TB321FU / TP65
Rust checks and Android CI passed. Installed separately. Added 11-192000-16.flac and 12-192000-24.flac, exercised Move down, force-stopped and reopened the app. Both entries persisted. The initial order was not recorded, so repeat with a known starting order to verify the move. Saved queue direct playback completed 192000 source frames per file with zero packet errors and underruns. Clock and stereo gain restored twice. Host telemetry only. Current direct music limit is 192 kHz. No DoP tested.

Regression: add the two files separately in order, add the first again and expect two entries. Move the first down. Wait for the updated list, restart and expect 24-bit first. Play via TP65 and check both reports. Remove one, wait for the remaining row and restart. Removal persisted in this test after refresh. Force-stop immediately on tap can interrupt the edit before refresh. Duplicate filtering still needs a device check.

## Hardware run 0d0e27f · TB321FU Android 15 / EPZ TP65
- Lab installed alongside the original player. 119 Rust tests, formatting, Clippy, scripts/check.sh and Android CI passed.
- Direct queue: 14 FLAC files, 13 USB streams. All combinations of 44.1, 48, 88.2, 96, 176.4 and 192 kHz with 16/24 bits completed with the expected frame counts, zero packet errors and zero underruns. All 13 clock and volume restorations verified.
- Two 44.1 kHz / 16-bit halves of a continuous tone shared a stream with 176400 total source frames. WAV + FLAC shared one mixer stream with 1058400 frames and zero underruns.
- Imported an APO preset, edited a 440 Hz peaking filter and bypassed during direct playback. All 529200 source frames delivered. Manual direct Stop also completed with clock and gain restored. EQ left bypassed.
- Telemetry confirms playback continuity at the host. No loopback or isolated subjective verification of the join, EQ change or direct Stop. Keep Processing. A second phone and DAC are still outstanding per BRIEF §10.

## P1.5 implementation
EQ settings apply to decoder workers. The managed and direct routes share a guarded preset, 10 ms transitions and a bypass. Integer output gets TPDF only on processed 16/24-bit samples. No output verification is inferred from disabling EQ. See docs/LOCAL.md.

## P1 queue candidate
Pick 1–32 files. Pre-open decoders, retain the first PCM blocks and group adjacent matching known formats in picker order. One ring and one output per group. Reopen on rate, precision, channel or floating-point changes. Unknown precision remains separate. Lab APK installs alongside the confirmed build. See hardware results above. Processing remains required.

## Direct local playback on 66398ac — TB321FU, Android 15, EPZ TP65
- Owner confirmed clean sound. The four 12-second runs below all completed with zero reported USB packet errors and zero underrun frames. Both channels returned to their original hardware gain and the previous DAC clock was verified after each run.
- At 44.1 kHz, FLAC and WAV used 16-bit slots and ALAC used 32-bit slots. Each delivered 529,200 stereo source frames. Slot width alone does not establish source precision.
- At 96 kHz, 24-bit FLAC delivered 1,152,000 stereo source frames with 12,200 accepted feedback readings, none rejected or missing, and a maximum completion gap of 3.8 ms.
- Listening and transfer results do not establish digital bit accuracy. Keep Processing pending BRIEF section 10.
- Reuse the P1b decoder and P1c feedback queue. Android claims the TP65 and Rust feeds integer stereo frames at source rate. No mixer fallback on failure. Hardware gain capped at −36 dB with readback. Processing until BRIEF section 10 is satisfied.
- Original build predates the queue tests above. See docs/LOCAL.md.

## P1b hardware results on 9f4c7ed
Owner confirmed stereo imaging and complete playback of FLAC, WAV and ALAC on the TB321FU. Each 44.1 kHz sample delivered 529200 frames with zero reported ring underruns. Manual Stop caused a tick. Follow-up adds an output callback fade on cancellation only. Listening verification pending.

## P1b implementation
- 104 Rust tests passed including FLAC/ALAC sample comparison, mono WAV, invalid input and ring recovery. Build script requires resolved native symbols for the Android library. Audio notices are bundled in assets/audio-notices.txt.
- Symphonia → optional existing PEQ → bounded stereo float ring → Oboe shared output. Android picker, focus and Stop. Foreground, single document only. See docs/LOCAL.md. Processing label verified on device.
- 551ef82 results: paired 96 kHz clean twice, one early crackle on the second run. Long 32 ms queue clean. Four runs with zero packet errors and verified clock and gain restoration. Occasional noise remains unresolved. No claim of bit accuracy. USB timing unchanged in P1b.

## Test hardware
- Tablet: Lenovo TB321FU (Legion Y700 line), **Android 15 (API 35)** as reported by the probe
- USB DAC: EPZ TP65 (dual CS43198), UAC 1.0 and 2.0
- Bluetooth/speaker: not a target for bit-perfect

## Done and verified
- **P0 complete on a real device.** CI builds the APK, it installs, and "Ping Rust" shows the hello line, `Stopped` and `Idle`. Kotlin to Rust and Rust to Kotlin both work.
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`, `dsp/` parametric EQ with AutoEq/APO import.
- Pre-PR baseline: 91 Rust unit tests passed; `cargo fmt` and `cargo clippy -D warnings` clean.

## Rate query result (verified on the device)
- Confirmed: control requests fail until the app claims the interface; with the "take over" button they work.
- The TP65 supports **44.1, 48, 88.2, 96, 176.4, 192, 352.8, 384, 705.6, 768 kHz** (fixed rates). Android hides 44.1 kHz and the rates above 384 kHz. Native 44.1 kHz bit-perfect playback therefore needs our own USB path.
- The DAC was left at 768 kHz when queried. After the takeover it re-appeared to Android with a new device id.
- Question for the owner: did normal sound to the DAC come back by itself after the takeover button, or only after unplugging and replugging?

## P1c-a result (verified on the device)
- The USB probe worked. The EPZ TP65 is a UAC 2.0 DAC with four alt settings: 16, 24 and 32-bit PCM plus native DSD, async endpoint with feedback endpoint, host-writable clock, hardware volume on the left and right channels.
- `rust-core/src/usb/descriptors.rs` parses these descriptors, tested against the real captured bytes (`usb/fixtures/tp65.hex`). Shown on the device screen and matches (verified).

## P1a result (verified on the device)
- Android 15 lists the TP65 with 48/88.2/96/176.4/192/352.8/384 kHz at 16, 24 and 32 bit, stereo.
- **All formats have behavior DEFAULT; none are BIT_PERFECT.** The system bit-perfect mode (Tier A) is not offered for this DAC on this firmware. Tier B (our own USB path) is the way to bit-perfect here.
- Getting a bit-perfect label will therefore require P1c.

## First direct-USB test tone (verified on the device, with a defect)
- Verified: the clock accepted 44.1 kHz and 96 kHz, Dazzit took over the DAC, 3,200 transfers each were accepted with **zero packet errors**, and the DAC handed back to Android cleanly. **Native 44.1 kHz works.**
- Defect reported by the owner: a clean tone for the first 0.5 to 1 s, then static, in both formats (volume was safe). The tone generator is unit-tested (frequency, level, fades), so the cause is most likely on the streaming side: either no feedback from the DAC (it was paced at the exact nominal rate) or scheduling hiccups (Android thread not woken in time; this would not show as packet errors). The Rust library was also a slow debug build.
- This build: follows the DAC's **feedback endpoint**, 48 ms of queue instead of 16 ms, audio thread priority, an optimized release build, and new diagnostics in the report (build type, feedback values and the rate they imply, longest wait between completions, late completions). A diagnostic button turns feedback OFF to compare.

## TP65 results on 7ab1af9
Owner heard a faint end crackle on A/C and both extended formats. One first-second crackle on the first long 96/24 run. Normal Android playback resumed. The new shutdown ordering did not eliminate the end noise. No telemetry supplied for this run. The noise may be subtle during ordinary listening, but remains reproducible in these tests.

Next: paired 96/24 tones on one continuous stream to separate fade-out from teardown. Compare 32 ms long 96/24 for the isolated early crackle. Diagnostic builds are not proof of bit accuracy.

## TP65 results on b007906
Owner rated A–D green. Sustained static did not recur. Possible final crackle on A and C (96 kHz, 12 ms, feedback on and off). No final crackle reported for B or D. Listening report only. Bit accuracy and Android handback remain unverified. Do not attribute the improvement to one scheduling change.

Follow-up keeps pacing unchanged, switches to alt zero after the last OUT completion before feedback cleanup on success, and restores the clock while attenuation is still active. Test end transitions, 10 s stability and Android handback. See docs/TP65.md.

## TP65 results on f521db6
All four gain modes distorted, now intermittently. The owner estimated a 50% improvement. Hardware attenuation alone did not reproduce the clean result. All four had zero packet errors, clock restoration and 55–152 rejected feedback values. The 44.1 kHz run rejected 152 of 398 sampled values. No rejected magnitudes were recorded, so their cause is unknown.

Next test uses one feedback sample per completion, 1 ms OUT transfers, immediate priming and two queue depths. Compare A–D in docs/TP65.md. See b007906 listening results above.

## TP65 follow-up on b8c9e25
Owner heard distortion at 96/24 with feedback on and off and reported distortion at 44.1/16 (no log for that rate). The 96/24 hardware test was clean. Both controls went from 0 to −1536 in 1/256 dB units and back. All three logged runs completed 307200 frames with zero packet errors and restored 768 kHz. This is one positive run, not proof of clipping or a timing fix.

The f521db6 build defaulted both rates to temporary hardware attenuation. Compare against a −36 dBFS generated tone without volume writes and with an unchanged gain rewrite. See docs/TP65.md. This is diagnostic only. P1b and bit accuracy remain gated.

## P1c implementation
- See docs/TP65.md for upstream comparison and test matrix. PR #1 runs scripts/check.sh and Android assembly. The first revision passed 93 Rust tests. The follow-up also checks every PCM byte through 3.2 s of queued transfers and protects manual volume reductions. See CI for the current result. Earlier device observations above apply to older builds only.
- Bounded and smoothed feedback, reusable packet storage, 12 × 4 ms OUT transfers, bounded completion waits and clock restoration. The static cause remains unknown.
- Optional stereo hardware attenuation test with readback and rollback. No software gain. No claim of bit-perfect output. EQ remains disconnected.
- Next gate is extended playback, clean shutdown, feedback and timing reports, volume restoration, unplug and Android handover checks. A clean tone alone cannot establish bit accuracy.

## Expected for now
Rust shows **Processing** or **Idle**. That is correct until Tier B exists.

## Decisions log
- 2026-12: Rate query confirmed the TP65 has 44.1 kHz and 705.6/768 kHz that Android hides. Streaming layer will be Rust over usbdevfs (Android's Java API has no isochronous support).
- 2026-12: P1a showed Tier A unavailable on the TB321FU + TP65. Tier B promoted from P3 to P1c; Tier C engine (P1b) still comes first so audio plays.
- 2026-12: V3.4. DSP chain (P1.5) and DSD (P3.5) added. Clean-room policy: no decompiled or proprietary code.
- 2026-12: P1 split into P1a (probe real hardware first) and P1b (engine), so the riskiest assumption is tested before the engine is built.
