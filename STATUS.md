# Status

*Last reviewed: 2026-12-15. One page. Update the table and the "Next steps" list whenever something is verified; move old detail into the decisions log, not into new sections.*

**Current phase:** P3 / P3.5 / P4.1 device verification. The software for these phases is written; the main bit-perfect path is now proven on real hardware for one format. Remaining checks are listed below. P5 (player-to-player streaming) starts after them.

## Test hardware
- Tablet: Lenovo TB321FU (Legion Y700 line), Android 15 (API 35)
- DAC: EPZ TP65 (dual CS43198), USB Audio Class 2.0. Rates 44.1, 48, 88.2, 96, 176.4, 192, 352.8, 384, 705.6 and 768 kHz; 16/24/32-bit PCM and a native-DSD alternate setting; asynchronous with a feedback endpoint; host-writable clock; hardware volume on the left and right channels.

## What is proven, and how

| Item | State | Evidence |
|---|---|---|
| Kotlin and Rust talk to each other (UniFFI) | **Verified on the device** | Hello call and callback worked (P0) |
| Android's own bit-perfect mode (Tier A) | **Verified: not available** | All DAC formats reported as DEFAULT on this firmware. Tier B is required |
| UAC2 descriptors, sample-rate list | **Verified on the device** | Parser output matches the captured descriptors; the DAC reports ten fixed rates, Android hides 44.1 kHz and everything above 384 kHz |
| Direct USB PCM, 44.1 kHz / 16-bit | **Verified on the device** | Clean sound (owner, 2026-12-15); decoded PCM matches submitted USB payloads by CRC32; no resampling, no DSP; zero packet errors; zero underruns |
| Other rates and bit depths over direct USB | Not yet verified | Each rate/depth uses a different DAC setting; one clean format does not cover the others |
| Rust fidelity authority (`fidelity.rs`) decides the label | Verified by tests; not yet checked on the device | 110 Rust tests, `cargo fmt`, `cargo clippy -D warnings` all pass (re-run independently on 2026-12-15). Android-only builds without the Rust library fall back to a conservative Kotlin rule that can never say Bit-Perfect |
| Kotlin app and unit tests (48), APK build, first CI build | Reported passing by the tool that wrote them | Not re-run by the reviewer; CI is the check |
| Native DSD, DoP | Not yet verified | Status stays `Processing` (`Verification.ASSUMED`) until a physical DSD check passes |
| YouTube Music, Opus, OAuth, offline Saved cache | Not yet verified | Needs live provider, Google OAuth registration and an on-device check (`docs/p4-playback.md`) |
| Parametric/graphic EQ, tone, dither | Implemented; audible check pending | EQ that changes audio must force `Processing`; flat or off must not |
| Hardware volume (UAC2 feature unit) | Implemented; device check pending | |
| Same-format gapless; rate change (renegotiation) | Implemented; device check pending | |

## What exists today
- **Rust core (`rust-core/`)**: fidelity label, UAC2 descriptor and control parsing, direct USB (`usbfs`) isochronous streaming with feedback pacing, PCM packing, FLAC/WAV/ALAC decoding, DSD (DoP, native, PCM decimation), library scanning, DSP (parametric EQ with AutoEq/APO import, graphic EQ, tone shelves, dither), BYOS support code.
- **Android app (`app/`, Kotlin + Jetpack Compose)**: six library views (Arcs, Card Deck, Cluster, Door Flip, 3D Wall, Cover Flow), Now Playing, EQ and DSP rack, settings, lyrics, listening stats, USB probe and the Verification Cockpit (persisted checklist plus Markdown report export), YouTube Music browsing and streaming with a disk cache.
- **Playback routing**: Android audio by default; Direct USB is opt-in and asks before taking the DAC. If the DAC cannot lock, playback falls back to Android audio with a notice.
- **CI (`.github/workflows/ci.yml`)**: Rust format, lint, tests; then Android build with the Rust library, UniFFI bindings, APK and Kotlin unit tests.

## Known issues and housekeeping
- The `.gradle/` folder is committed to the repo. Delete it.
- `.github/workflows/.gitignore` is a stray file from an early upload and refers to a folder that no longer exists. Delete it and add a real `.gitignore` at the repo root.
- `DazzitViewModel.kt` and `SettingsScreen.kt` are very large; split them over time.
- YouTube streaming depends on unofficial extractors that can break or be blocked, and saving full songs to disk is a terms-of-service risk for a public project. Keep it optional, clearly labeled, and out of the critical path.
- The Compose app's package name (`com.aistudio.dazzit.kxmpzq`) and the MIT license are placeholders (BRIEF section 12).

## Next steps
1. Delete `.gradle/` and the stray workflow `.gitignore`; add a root `.gitignore`.
2. Device verification with the Probe screen (volume low first). Do these in order and export the report after each group:
   1. Direct USB PCM at 96 kHz / 24-bit, 192 kHz / 24-bit, and one of 384 or 768 kHz
   2. A real FLAC through Direct USB: the label must read Bit-Perfect. Turn EQ on: it must drop to Processing. Play through Android audio: Processing
   3. Rate change: a 44.1 kHz track followed by a 96 kHz track, no pop or dropout
   4. 10-minute run with pause and resume (clock drift and buffer behavior)
   5. Hardware volume moves the DAC volume, not the audio data
   6. Native DSD64 and DoP; then YouTube Music (guest, Opus report, Saved cache)
3. Fix whatever those checks show. Then start P5 (player-to-player BPA1 streaming).

## Expected labels right now
Android `AudioTrack` playback, `DirectDsd` and builds without the Rust library show **Processing**. YouTube Music always shows **Lossy**. Only paths the Rust fidelity code has verified show **Bit-Perfect**.

## Decisions log (newest first)
- 2026-12-15: Direct USB PCM at 44.1 kHz / 16-bit confirmed clean on the TP65. The earlier static problem is gone in the current build. The open-source `usbdac-core` driver (MIT up to 0.2.5; GPL-3.0 from 0.2.6) was evaluated as a fallback and is not used.
- 2026-12: Fidelity authority reconciled: the Kotlin app asks Rust (`RustFidelityBridge`); the Kotlin fallback can never claim Bit-Perfect.
- 2026-12: Verification Cockpit added so every pending hardware check is tracked and exportable.
- 2026-12: V3.4 roadmap: DSP chain (P1.5) and DSD (P3.5) added. Clean-room rule: no decompiled or proprietary code.
- 2026-12: Android's Java USB API cannot do isochronous audio, so the streaming layer is Rust over `usbfs`.
- 2026-12: Tier A (Android system bit-perfect) is unavailable on this tablet and DAC, so direct USB (Tier B) is the bit-perfect path.
- 2026-12: The TP65 supports 44.1 kHz and 705.6/768 kHz, which Android hides; native 44.1 kHz bit-perfect therefore needs our own USB path.
