# Primary application · Gemini and Rust

Use the root app and the Dazz It! UI APK workflow. Base UI revision b4910cf (run 49094401902). The Android shell on PR #14 remains an independent engineering lab. Do not import its Compose screens.

Gemini owns the existing screens, ViewModel, navigation and resources. The ViewModel still calls hardware.LocalAudioEngine. The implementation in hardware/RustPlayback.kt owns a serialized native player, handles cancellation and stale callbacks, applies volume, ducking and fade on the mixer, forwards PEQ and reports position and completion to the existing callbacks. AndroidCodecEngine retains Android inspection and unsupported-format playback. Never start both engines for one track.

Run scripts/build-rust.sh and scripts/gen-bindings.sh first, then ./gradlew :app:assembleDebug :app:testDebugUnitTest. Generated bindings and native binaries are build products only. The root target currently builds for arm64-v8a.

## USB and DSP

On the EPZ TP65 use USB DAC Probe → BP: Highest, grant Android access and start a new track. Clear Bit-Perfect Request returns the next play to Android. Rate-specific probes still target the Android mixer. Requests are process-local. Direct playback fails closed on missing permission, unsupported files and disconnect. A seek retains the route. Each new track opens its own connection. Start with low DAC volume. The bridge leaves hardware gain untouched and supervises live app gain, fades and ducking. Never infer bit-perfect playback from a successful claim.

Import AutoEq accepts Equalizer APO filters, Channel: L / R / ALL and the following optional comment lines. Each line starts with # DazzIt: and is case-insensitive.

    # DazzIt: 432
    # DazzIt: TUBE 20 3
    Channel: L
    Filter 1: ON PK Fc 800 Hz Gain -2 dB Q 1
    Channel: R
    Filter 2: ON PK Fc 800 Hz Gain -1 dB Q 1

Use VINYL instead of TUBE for vinyl. Values are tone and grain from 0–100. A separate example for a five-band graphic preset is:

    # DazzIt: GRAPHIC 0 -2 -1 0 1

1–64 gains at ±12 dB, expanded to editable filters. Combined presets allow 64 filters total. The shared preamp guards the louder side. The graph shows the larger channel response per frequency. A=432 changes pitch and speed together. Switching tuning reopens the current track at the equivalent source time. EQ bypass clears the entire preset. Texture and tuning require a Rust-supported file. Android codec fallback handles conventional EQ and independent L/R filters.

Gemini can call AdvancedDsp.fit(leftText, rightTextOrNull, targetText, options) off the main thread, then selectEqPreset(result). Fitting uses local text and the Rust optimizer. No online source picker or new controls were added. BYOS Android adapters and the lab background service remain separate.

The PR #15 CI test variant uses application ID com.aistudio.dazzit.kxmpzq.bridge to coexist with the original app. Rebuild locally using -PdazzitBridgeTest=true with the same debug key to update it. Default builds keep their original ID.
