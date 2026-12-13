# Primary application · Gemini and Rust

Use the root app and the Dazz It! UI APK workflow. Base UI revision b4910cf (run 49094401902). The Android shell on PR #14 remains an independent engineering lab. Do not import its Compose screens.

Gemini owns the existing screens, ViewModel, navigation and resources. The ViewModel still calls hardware.LocalAudioEngine. The implementation in hardware/RustPlayback.kt owns a serialized native player, handles cancellation and stale callbacks, applies volume, ducking and fade on the mixer, forwards PEQ and reports position and completion to the existing callbacks. AndroidCodecEngine retains Android inspection and unsupported-format playback. Never start both engines for one track.

Run scripts/build-rust.sh and scripts/gen-bindings.sh first, then ./gradlew :app:assembleDebug :app:testDebugUnitTest. Generated bindings and native binaries are build products only. The root target currently builds for arm64-v8a.

This slice connects the mixer route. Direct USB, BYOS Android adapters, advanced DSP, background service and the engineering lab's other controls still need independent backend integration. No new UI actions are expected from Gemini for this slice.
