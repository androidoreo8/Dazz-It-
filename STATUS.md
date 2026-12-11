# Status

**Current phase:** P1c-a (USB descriptor probe), then P1b (engine) and P1c (Tier B spike)

## Test hardware
- Tablet: Lenovo TB321FU (Legion Y700 line), **Android 15 (API 35)** as reported by the probe
- USB DAC: EPZ TP65 (dual CS43198), UAC 1.0 and 2.0
- Bluetooth/speaker: not a target for bit-perfect

## Done and verified
- **P0 complete on a real device.** CI builds the APK, it installs, and "Ping Rust" shows the hello line, `Stopped` and `Idle`. Kotlin to Rust and Rust to Kotlin both work.
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`, `dsp/` parametric EQ with AutoEq/APO import.
- 42 Rust unit tests pass; `cargo fmt` and `cargo clippy -D warnings` clean.

## P1a result (verified on the device)
- Android 15 lists the TP65 with 48/88.2/96/176.4/192/352.8/384 kHz at 16, 24 and 32 bit, stereo.
- **All formats have behavior DEFAULT; none are BIT_PERFECT.** The system bit-perfect mode (Tier A) is not offered for this DAC on this firmware. Tier B (our own USB path) is the way to bit-perfect here.
- Getting a bit-perfect label will therefore require P1c.

## Written but NOT yet verified
- **`UsbProbe.kt`** (read-only USB descriptor dump) and the manifest `usb.host` feature line. Never compiled or run.
- The EQ engine is not connected to real audio yet (needs P1b).

## Next steps
1. Push the changed files, watch CI, fix any compile error.
2. Plug in the TP65, tap "USB: read DAC descriptors", tap Allow, then "Copy report" and paste it to the assistant. Those descriptors become test data for the Rust USB parser.
3. Build P1b (engine on Tier C) and P1c (Tier B spike).

## Expected for now
Rust shows **Processing** or **Idle**. That is correct until Tier B exists.

## Decisions log
- 2026-12: P1a showed Tier A unavailable on the TB321FU + TP65. Tier B promoted from P3 to P1c; Tier C engine (P1b) still comes first so audio plays.
- 2026-12: V3.4. DSP chain (P1.5) and DSD (P3.5) added. Clean-room policy: no decompiled or proprietary code.
- 2026-12: P1 split into P1a (probe real hardware first) and P1b (engine), so the riskiest assumption is tested before the engine is built.
