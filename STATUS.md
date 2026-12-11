# Status

**Current phase:** P0 (boundary and toolchain spike)

## Done and verified
- `rust-core`: `api.rs` boundary, `fidelity.rs`, `engine/state.rs`.
- 42 unit tests pass (`cargo test`); `cargo fmt` and `cargo clippy -D warnings` are clean.
- DSP engine (`rust-core/src/dsp`): biquad filters, parametric EQ, AutoEq/Equalizer APO import and export, response curve, auto-preamp, and fidelity integration (EQ on = `Processing`). Pure Rust, not yet connected to real audio output (needs P1).
- Kotlin bindings generate from `api.rs` with `scripts/gen-bindings.sh` (checked: generated names match `MainActivity.kt`).

## Written but NOT yet verified
- The Android build (`android-shell`, `build-rust.sh`, GitHub Actions workflow) was written without an Android SDK or NDK available. The first CI run or the first Android Studio build may need small fixes (versions, paths).
- `MainActivity` has never run on a device.

## Next steps
1. Push to GitHub and read the first CI result. Fix whatever breaks.
2. Install the APK; tap "Ping Rust". Expected: a hello line, then `state -> Stopped` and `status -> Idle`.
3. Tick off the P0 exit criterion here, then begin P1.

## Test hardware (fill in)
- Phone(s):
- DAP(s):
- USB DAC(s):

## Decisions log
- 2026-12: V3.4. Added DSP chain (P1.5) and DSD (P3.5) to the roadmap. Clean-room policy: no decompiled or proprietary code. Poweramp preset compatibility still to be tested with real files.
- 2026-12: V3.3 adopted. Lossless set (FLAC, WAV, ALAC) qualifies for bit-perfect. `MixerBehavior::ExclusiveDirect` added for Tier B. Single Gradle module until P2.
