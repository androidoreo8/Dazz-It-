# Status

**Current phase:** P1c (Tier B spike). Next: the Rust usbdevfs layer, then the first test tone. P1b (engine on Tier C) follows.

## Test hardware
- Tablet: Lenovo TB321FU (Legion Y700 line), **Android 15 (API 35)** as reported by the probe
- USB DAC: EPZ TP65 (dual CS43198), UAC 1.0 and 2.0
- Bluetooth/speaker: not a target for bit-perfect

## Done and verified
- **P0 complete on a real device.** CI builds the APK, it installs, and "Ping Rust" shows the hello line, `Stopped` and `Idle`. Kotlin to Rust and Rust to Kotlin both work.
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`, `dsp/` parametric EQ with AutoEq/APO import.
- 87 Rust unit tests pass; `cargo fmt` and `cargo clippy -D warnings` clean.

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

## Written and tested in Rust only (not yet run on the device)
- **First direct-USB test tone.** `usb/usbfs.rs` (Linux usbfs ioctls, URB structures whose sizes, offsets and ioctl numbers are checked against known kernel values), `usb/stream.rs` (keeps 16 transfers in flight; tested against a simulated DAC: every frame sent once, no oversize packets, errors counted, failures stop cleanly), `usb/tone.rs` (1 kHz at -30 dBFS with fades). New Kotlin buttons "USB test tone" claim the DAC, call Rust, and give the DAC back. **The real USB I/O has never run; this is its first test.**
- Not implemented yet in the tone: the DAC's feedback endpoint (the tone is paced at the exact nominal rate, fine for 3 seconds, not for long playback), and hardware volume.
- `usb/format.rs` (alt-setting choice), `usb/pcm.rs` (bit-exact sample packing), `usb/pacing.rs` (exact microframe pacing, feedback handling). Tested with the real TP65 descriptors and rates.

## Written but NOT yet verified
- The updated `UsbProbe.kt` now also asks the DAC (read-only) for its supported sample rates and current rate. The Rust request builder/parser is tested on synthetic data built from the spec; the first real answer from the TP65 will become a test fixture.
- The EQ engine is not connected to real audio yet (needs P1b).

## Next steps
1. Push the update files; watch CI (Kotlin and Rust both changed).
2. **Test tone:** turn the DAC volume DOWN (or take the headphones off), plug in the TP65, tap "USB test tone: 96 kHz / 24-bit", allow USB, and listen for 3 seconds of a quiet 1 kHz tone. Then "Copy report" and paste it. Try 44.1 kHz / 16-bit next.
3. Assistant: add the feedback endpoint, hardware volume, then P1b (engine on Tier C: FLAC decode and playback through Android's normal output).

## Expected for now
Rust shows **Processing** or **Idle**. That is correct until Tier B exists.

## Decisions log
- 2026-12: Rate query confirmed the TP65 has 44.1 kHz and 705.6/768 kHz that Android hides. Streaming layer will be Rust over usbdevfs (Android's Java API has no isochronous support).
- 2026-12: P1a showed Tier A unavailable on the TB321FU + TP65. Tier B promoted from P3 to P1c; Tier C engine (P1b) still comes first so audio plays.
- 2026-12: V3.4. DSP chain (P1.5) and DSD (P3.5) added. Clean-room policy: no decompiled or proprietary code.
- 2026-12: P1 split into P1a (probe real hardware first) and P1b (engine), so the riskiest assumption is tested before the engine is built.
