# Status

**Current phase:** P1a (hardware probe), then P1b (decode and play)

## Test hardware
- Tablet: Lenovo Legion Y700 Gen 3, Android 14 (API 34, so the system bit-perfect API is available)
- USB DAC: EPZ TP65 (dual CS43198), UAC 1.0 and 2.0
- Bluetooth/speaker: not a target for bit-perfect

## Done and verified
- **P0 complete on a real device.** CI builds the APK, it installs, and "Ping Rust" shows the hello line, `Stopped` and `Idle`. Kotlin to Rust and Rust to Kotlin both work.
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`, `dsp/` parametric EQ with AutoEq/APO import.
- 42 Rust unit tests pass; `cargo fmt` and `cargo clippy -D warnings` clean.

## Written but NOT yet verified
- **P1a probe screen** (`AudioProbe.kt`, `MainActivity.kt`): lists audio outputs, asks Android 14 for system bit-perfect mode on the USB DAC, reports the facts to Rust. Never compiled or run. CI may need a fix.
- The EQ engine is not connected to real audio yet (needs P1b).

## Next steps
1. Push these files, watch CI, fix any compile error.
2. Install, plug in the EPZ TP65, tap "Scan outputs", then each "Bit-perfect" button, then "Copy report" and paste the report into the assistant.
3. Based on the report, build P1b: Symphonia FLAC decode, ring buffer, Oboe output, volume handling. Only then can the label ever read Bit-Perfect.

## Expected for now
Even if Android accepts bit-perfect mode, Rust will show **Processing**, on purpose: volume handling is not verified yet (`volume_mode = Unknown`). That is the safety rule working, not a bug.

## Decisions log
- 2026-12: V3.4. DSP chain (P1.5) and DSD (P3.5) added. Clean-room policy: no decompiled or proprietary code.
- 2026-12: P1 split into P1a (probe real hardware first) and P1b (engine), so the riskiest assumption is tested before the engine is built.
