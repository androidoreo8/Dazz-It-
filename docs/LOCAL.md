# P1b managed playback

Choose Play local file in the foreground, then a local stereo FLAC, PCM WAV or ALAC in M4A. Android provides a document descriptor. Rust duplicates it, decodes with Symphonia, expands mono to stereo, applies the live EQ when enabled and feeds a half-second rtrb ring. Oboe uses shared float output with rate conversion allowed. Expect Processing from fidelity.rs even on USB. No direct DAC claim. On cancellation the callback applies a 12 ms smoothstep fade to both channels together, then emits silence until closure. It shortens the ramp near EOF. The worker waits up to 250 ms for callback acknowledgement and allows 70 ms for presentation on success. “Fade rendered” confirms callback execution only. Ordinary playback and natural EOF bypass the fade.

Test a 44.1 kHz FLAC to completion, stop a second file mid-track and open another. Check for sound, correct pitch, both channels, clean ending, idle after stop and zero underruns. Keep the app visible. It stops on focus loss or leaving the activity. No saved playlist, seeking, background service or automatic route recovery yet. Use local seekable files. Protected content, AAC and multichannel are unsupported.

## Dependencies

Dazz-It remains MIT. Cargo.lock pins dependencies. Symphonia 0.5.5 and its codecs are unmodified MPL-2.0 components from https://github.com/pdeljanov/Symphonia (source via https://crates.io/crates/symphonia/0.5.5). rtrb from https://github.com/mgeier/rtrb is MIT or Apache-2.0. Oboe Rust bindings from https://github.com/katyo/oboe-rs wrap Google's Apache-2.0 Oboe. The APK includes audio-notices.txt in assets with license notices and individual source links. No GPL sources included. Tiny test vectors were generated from 1024 constant stereo frames (4096, −8192) encoded as FLAC and ALAC with FFmpeg. FFmpeg is not shipped.

## Direct TP65 playback (P1)

Direct TP65 requests permission, then picks a document. Stereo integer FLAC, WAV and ALAC only at 44.1, 48, 88.2, 96, 176.4 or 192 kHz. Rust decodes MSB-aligned i32 and packs the source precision into 16/24/32-bit slots. Unknown precision uses 32 bits. When EQ is off the direct path stays integer. A half-second ring feeds the 32 ms USB queue. Stop fades only the cancelled tail. Each run has 100 ms of leading and trailing silence. Underruns insert silence and are reported. No automatic route switch.

The test caps both hardware gains at −36 dB or lower, verifies again after setting the alternate interface, and attempts to restore original gain and clock on return. Use low physical gain and keep headphones off initially. Do not assume Android volume controls direct USB. Check Processing, reported rate, source frame count, zero underruns and packet errors, and normal Android sound afterward. Hardware gain and unverified output preclude a bit-perfect claim. Long-press to select multiple tracks. The player follows picker order. Adjacent identical known formats share one output with no inserted track padding. Format changes start a new group. Progress on the mixer is group-wide. Direct playback reports final counts per group.

## Live EQ

Use Equalizer to select a filter, edit its frequency, Q and gain, then Apply. The editor previews at 48 kHz. The decoder recomputes the headroom guard at the actual source rate. Import reads UTF-8 AutoEq / Equalizer APO text with the Android picker. Bypass disables processing. A change reaches the next decoder block, then crosses over for 10 ms. Allow roughly half a second for already queued audio. The preamp is limited to the estimated negative peak boost. A hard sample clamp catches transient overshoot. This is not a true-peak limiter. Direct output dithers processed 16/24-bit audio with TPDF. The bypass skips conversion once the transition finishes.
