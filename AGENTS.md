# Rules for AI coding sessions

Read `BRIEF.md` and `STATUS.md` first. Then:

1. Work in thin vertical slices. The repo must build and `scripts/check.sh` must pass at every commit.
2. Run the build and tests yourself. Report what you **verified** and what you **assumed**.
3. Do not implement system audio capture, notification listening or capture-mute workarounds.
4. Do not put decoding or output in Kotlin. Kotlin reports facts; Rust decides.
5. Only `rust-core/src/fidelity.rs` may produce `OutputStatus`. Never show "Bit-Perfect" for YouTube Music, mixed, resampled or unverified output.
6. Do not write JNI by hand. Change `api.rs` first, then run `scripts/gen-bindings.sh`.
7. Do not start work from a later phase than the one in `STATUS.md`.
8. Do not change the BPA1 header without a version bump and a `BRIEF.md` update.
9. Never commit generated files (`android-shell/app/src/generated`, `jniLibs`, `target`).
10. If unsure about an Android API or crate feature, check current documentation and say so rather than guessing.
11. Clean-room: never decompile, copy or derive code, assets or presets from proprietary apps (USB Audio Player PRO, Poweramp, etc.). Use public specs only.
12. Before finishing, update `STATUS.md`.

## UI ownership

Gemini owns app/src/main/java/app/dazzit/player/ui, MainActivity.kt, visual resources, navigation and interaction design. Preserve those files for backend work. Adapt the hardware and core implementations behind existing interfaces. Do not recreate screens in android-shell. The primary APK is built by dazz-it-ui-apk.yml. See docs/GEMINI-UI.md.
