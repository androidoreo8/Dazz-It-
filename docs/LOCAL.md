# P1b managed playback

Choose Play local file in the foreground, then a local stereo FLAC, PCM WAV or ALAC in M4A. Android provides a document descriptor. Rust duplicates it, decodes with Symphonia, expands mono to stereo, applies the configured EQ snapshot if present and feeds a half-second rtrb ring. Oboe uses shared float output with rate conversion allowed. Expect Processing from fidelity.rs even on USB. No direct DAC claim. The callback only consumes frames, fills missing data with zero and updates atomic counters.

Test a 44.1 kHz FLAC to completion, stop a second file mid-track and open another. Check for sound, correct pitch, both channels, clean ending, idle after stop and zero underruns. Keep the app visible. It stops on focus loss or leaving the activity. No playlist, gapless transition, seeking, background service or automatic route recovery yet. Use local seekable files. Protected content, AAC and multichannel are unsupported.

## Dependencies

Dazz-It remains MIT. Cargo.lock pins dependencies. Symphonia 0.5.5 and its codecs are unmodified MPL-2.0 components from https://github.com/pdeljanov/Symphonia (source via https://crates.io/crates/symphonia/0.5.5). rtrb from https://github.com/mgeier/rtrb is MIT or Apache-2.0. Oboe Rust bindings from https://github.com/katyo/oboe-rs wrap Google's Apache-2.0 Oboe. The APK includes audio-notices.txt in assets with license notices and individual source links. No GPL sources included. Tiny test vectors were generated from 1024 constant stereo frames (4096, −8192) encoded as FLAC and ALAC with FFmpeg. FFmpeg is not shipped.
