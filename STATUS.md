# Status

**Current phase:** P1c (Tier B spike). Next: read supported sample rates from the DAC's clock source, then claim the interface and send a test tone. P1b (engine on Tier C) follows.

## Test hardware
- Tablet: Lenovo TB321FU (Legion Y700 line), **Android 15 (API 35)** as reported by the probe
- USB DAC: EPZ TP65 (dual CS43198), UAC 1.0 and 2.0
- Bluetooth/speaker: not a target for bit-perfect

## Done and verified
- **P0 complete on a real device.** CI builds the APK, it installs, and "Ping Rust" shows the hello line, `Stopped` and `Idle`. Kotlin to Rust and Rust to Kotlin both work.
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`, `dsp/` parametric EQ with AutoEq/APO import.
- 56 Rust unit tests pass; `cargo fmt` and `cargo clippy -D warnings` clean.

## Rate query result (verified on the device)
- Asking the DAC's clock for rates WITHOUT claiming the interface failed (both requests returned an error). Likely cause: Linux only allows interface-directed control requests on an interface the app has claimed, and Android's audio driver holds it. **Unconfirmed.**
- Android's own list for this DAC (from the first probe) has no 44.1 kHz and nothing above 384 kHz. Whether the TP65 truly lacks 44.1 kHz, or Android hides it, is unknown. This matters: 44.1 kHz CD audio can only be bit-perfect if the DAC runs at 44.1 kHz natively.
- Next build adds a second button that takes over the DAC (stopping Android's audio to it), reads the rates, then gives it back.

## P1c-a result (verified on the device)
- The USB probe worked. The EPZ TP65 is a UAC 2.0 DAC with four alt settings: 16, 24 and 32-bit PCM plus native DSD, async endpoint with feedback endpoint, host-writable clock, hardware volume on the left and right channels.
- `rust-core/src/usb/descriptors.rs` parses these descriptors, tested against the real captured bytes (`usb/fixtures/tp65.hex`). Shown on the device screen and matches (verified).

## P1a result (verified on the device)
- Android 15 lists the TP65 with 48/88.2/96/176.4/192/352.8/384 kHz at 16, 24 and 32 bit, stereo.
- **All formats have behavior DEFAULT; none are BIT_PERFECT.** The system bit-perfect mode (Tier A) is not offered for this DAC on this firmware. Tier B (our own USB path) is the way to bit-perfect here.
- Getting a bit-perfect label will therefore require P1c.

## Written but NOT yet verified
- The updated `UsbProbe.kt` now also asks the DAC (read-only) for its supported sample rates and current rate. The Rust request builder/parser is tested on synthetic data built from the spec; the first real answer from the TP65 will become a test fixture.
- The EQ engine is not connected to real audio yet (needs P1b).

## Next steps
1. Push the changed files, watch CI. The probe should now end with "Dazzit's reading of this DAC".
2. Use the NEW button "USB: take over DAC, read rates" and paste the report. If sound does not come back afterwards, unplug and replug the DAC.
3. Next code step (assistant): claim the streaming interface and send a short test tone (needs the Rust USB driver).
4. Then P1b (engine on Tier C).

## Expected for now
Rust shows **Processing** or **Idle**. That is correct until Tier B exists.

## Decisions log
- 2026-12: P1a showed Tier A unavailable on the TB321FU + TP65. Tier B promoted from P3 to P1c; Tier C engine (P1b) still comes first so audio plays.
- 2026-12: V3.4. DSP chain (P1.5) and DSD (P3.5) added. Clean-room policy: no decompiled or proprietary code.
- 2026-12: P1 split into P1a (probe real hardware first) and P1b (engine), so the riskiest assumption is tested before the engine is built.
