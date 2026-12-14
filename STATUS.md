# Status

Home restores the pre-streaming layout from a4a740f. YouTube Music uses the same ranked rows and artwork dimensions. Streaming uses shared settings controls. The optional external browser flow requires a deployed HTTPS callback and Google web client. See [setup](docs/p4-playback.md). Actions uploads only the APK. DSD references stay available to tests.

Playback defaults to Android audio without an exclusive USB prompt. Direct USB is opt-in. Once enabled, permission can be requested on open, on DAC connection, or on playback. Existing saved preferences are preserved. Ask on connect works while the app is visible or on return after an observed connection. Use Open on connect for a cold USB launch. PCM decimation is the default for DSD files. Native DSD still requires separate volume consent.

Android 12+ uses the wave background and a transparent system splash icon. Startup uses a silent wave overlay on fresh launches. Libraries and playlists exclude the old built-in track. Manual probe tones remain available.

Verified the ARM64 debug APK signature and bundled audio library, 48 Android unit tests, 109 Rust tests on rerun, and three mocked OAuth tests. The USB timing test was intermittent during concurrent compilation. Physical DAC, splash appearance and Google account authorization still need device checks.

**Current phase** P4.1 YouTube Music and Opus verification.

Home uses guest browsing and optional OAuth liked music. Settings → Streaming offers Auto (default), Ahead and Full Song. Byte ranges load on demand and only complete songs enter Saved. Live provider availability, Google OAuth registration, decoder output, and USB behavior require device verification. The Opus report updates on the first decoded buffer.

See [P4 playback checks](docs/p4-playback.md) for provider limits, signing and on-device validation. Local policy and USB checks passed. The first CI build passed. The cloud network rejected live guest discovery.

**P3.5** native DSD. The owner confirmed 44.1 kHz, 16-bit PCM through the USB probe with matching CRC32, no resampling, no DSP, zero packet errors and zero underruns. This verifies the software path for that track.

USB settings default to manual launch, Direct USB off (ask on open if enabled), and immediate release on pause. Approval happens before playback. Audio interfaces are claimed only when needed. A paused stream drains before its idle claim is released or retained. Automatic launch needs Android USB routing approval. Another app is detected via audio focus. Never automatically retains the claim until manual release, an incompatible route, disconnection or session teardown.

Native DSD requires an exclusive stereo UAC2 raw route. After the user lowers DAC volume and consents for that connection, Android grants access and Rust checks the raw alternate and clock. App gain and EQ are bypassed. An unavailable route stops playback with a reason. Automatic retains optional DoP and PCM fallback. Physical native playback remains unverified.

The Hardware & DAC Probe now has an isolated Rust path for stereo integer WAV, FLAC and ALAC. The software check compares decoded PCM with submitted USB payloads using CRC32 and frame counts. The physical DAC output remains unverified. Host tests and ARM64 Rust build passed.

## Test hardware
- Tablet: Lenovo TB321FU (Legion Y700 line), **Android 15 (API 35)** as reported by the probe
- USB DAC: USB DAC, UAC 1.0 and 2.0
- Bluetooth/speaker: not a target for bit-perfect

## Done and verified
- **P0 complete on a real device.** CI builds the APK, it installs, and "Ping Rust" shows the hello line, `Stopped` and `Idle`. Kotlin to Rust and Rust to Kotlin both work.
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`, `dsp/` parametric EQ with AutoEq/APO import.
- 91 Rust unit tests pass; `cargo fmt` and `cargo clippy -D warnings` clean.

## Rate query result (verified on the device)
- Confirmed: control requests fail until the app claims the interface; with the "take over" button they work.
- The test DAC supports **44.1, 48, 88.2, 96, 176.4, 192, 352.8, 384, 705.6, 768 kHz** (fixed rates). Android hides 44.1 kHz and the rates above 384 kHz. Native 44.1 kHz bit-perfect playback therefore needs our own USB path.
- The DAC was left at 768 kHz when queried. After the takeover it re-appeared to Android with a new device id.
- Question for the owner: did normal sound to the DAC come back by itself after the takeover button, or only after unplugging and replugging?

## P1c-a result (verified on the device)
- The USB probe worked. The USB DAC is a UAC 2.0 DAC with four alt settings: 16, 24 and 32-bit PCM plus native DSD, async endpoint with feedback endpoint, host-writable clock, hardware volume on the left and right channels.
- `rust-core/src/usb/descriptors.rs` parses these descriptors, tested against the real captured bytes (`usb/fixtures/uac2.hex`). Shown on the device screen and matches (verified).

## P1a result (verified on the device)
- Android 15 lists the test DAC with 48/88.2/96/176.4/192/352.8/384 kHz at 16, 24 and 32 bit, stereo.
- **All formats have behavior DEFAULT; none are BIT_PERFECT.** The system bit-perfect mode (Tier A) is not offered for this DAC on this firmware. Tier B (our own USB path) is the way to bit-perfect here.
- Getting a bit-perfect label will therefore require P1c.

## First direct-USB test tone (verified on the device, with a defect)
- Verified: the clock accepted 44.1 kHz and 96 kHz, Dazzit took over the DAC, 3,200 transfers each were accepted with **zero packet errors**, and the DAC handed back to Android cleanly. **Native 44.1 kHz works.**
- Defect reported by the owner: a clean tone for the first 0.5 to 1 s, then static, in both formats (volume was safe). The tone generator is unit-tested (frequency, level, fades), so the cause is most likely on the streaming side: either no feedback from the DAC (it was paced at the exact nominal rate) or scheduling hiccups (Android thread not woken in time; this would not show as packet errors). The Rust library was also a slow debug build.
- This build: follows the DAC's **feedback endpoint**, 48 ms of queue instead of 16 ms, audio thread priority, an optimized release build, and new diagnostics in the report (build type, feedback values and the rate they imply, longest wait between completions, late completions). A diagnostic button turns feedback OFF to compare.

## Written and tested in Rust only (not yet run on the device)
- Feedback-driven pacing, feedback endpoint polling, release build. Mock-DAC tests cover feedback handling, clamping to the endpoint limit and statistics.
- Host checks passed on Rust 1.100.1 (formatting, Clippy, 99 tests and workspace build). USB volume rounding tests cover both sides of the midpoint. Hardware verification remains pending.

## Written and verified in Kotlin (`:app:testDebugUnitTest`)
- UAC2 Feature Unit hardware volume & mute control (`Uac2Control.kt`), USB hot-plug monitor & Probe UI controls (`UsbProbe.kt`, `ProbeScreen.kt`, `DazzitViewModel.kt`), and live USB PCM ring-buffer planner & session (`UsbPcmStreamPlanner.kt`, `UsbPcmStreamSession.kt`).
- True same-format gapless preload/continuity (`LocalAudioEngine.kt`, `GaplessPolicy.kt`) and hardware format renegotiation state machine with 2000 ms timeout guard (`DazzitCorePlayer.kt`, `DazzitViewModel.kt`).
- Live stream buffer depth & `AudioTrack` underrun telemetry (`LocalAudioEngine.kt` -> `DazzitCorePlayer.reportStreamStats` -> `ProbeScreen`, `SettingsScreen`, `NowPlayingComponents`) plus Tier B USB DAC clock/alt-setting prep & supported rate chips (`UsbProbe.prepareConnectedDacForFormat`, `SettingsRepository`).
- **P3.5 DSD Playback:** Clean-room Sony DSF & Philips DSDIFF container/ID3/DIIN parsers (`DsdContainerParser.kt`), DoP v1.1 0x05/0xFA alternating marker packer + DSF bit-reversal LUT + two-stage FIR low-pass DSD-to-PCM decimator (`DopPacker.kt`), `FidelityEngine` & `DazzitCorePlayer` DoP/native/decimation truth rules, DSD output mode settings (`AUTO_DOP`, `NATIVE_RAW`, `PCM_DECIMATE`), USB DAC Native DSD/DoP probe badges, and `LibraryScanner` DSD metadata inspection.

## Written but NOT yet verified
- Live on-device UAC2 Feature Unit `controlTransfer` / `usbdevfs` isochronous playback, Tier B PCM & DoP / Native Raw DSD streaming over physical USB-OTG (USB DAC), physical `.dsf`/`.dff` file playback, and multi-track hardware gapless timing require physical audio hardware (cannot be exercised in the build container).
- Follow-up: regenerate UniFFI bindings (`scripts/gen-bindings.sh`) so Android binds `start_usb_pcm_stream` and tests hardware volume + live Tone/PCM/DSD on physical USB DAC hardware.

## Next steps
1. Test stereo DSD64 DSF and DFF playback, pause, seek, disconnect and the selected DSD Path. Verify native byte order and clock on hardware.
2. Connect the USB DAC and verify hot-plug detection, supported sample rate chips, "Read HW Vol", hardware gain slider, live stream buffer/underrun telemetry, Takeover mode, and `.dsf`/`.dff` DoP playback in Hardware & DAC Probe.
3. Run `scripts/gen-bindings.sh` + `scripts/build-rust.sh` to bundle `libdazzit_core.so` for live `usbdevfs` PCM/DSD playback on device.

## Expected for now
Rust shows **Processing** or **Idle**. That is correct until Tier B exists.

## Decisions log
- 2026-12: Rate query confirmed the test DAC has 44.1 kHz and 705.6/768 kHz that Android hides. Streaming layer will be Rust over usbdevfs (Android's Java API has no isochronous support).
- 2026-12: P1a showed Tier A unavailable on the TB321FU + test DAC. Tier B promoted from P3 to P1c; Tier C engine (P1b) still comes first so audio plays.
- 2026-12: V3.4. DSP chain (P1.5) and DSD (P3.5) added. Clean-room policy: no decompiled or proprietary code.
- 2026-12: P1 split into P1a (probe real hardware first) and P1b (engine), so the riskiest assumption is tested before the engine is built.
