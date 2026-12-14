# DSD listening kit

Download the dsd-listening-kit artifact from Actions or run `bash tools/dsd/reference.sh` with a C compiler and flac or FFmpeg. The files are separate from the app library. Each has a one-second quiet lead, two seconds of low-level 440 Hz left and 660 Hz right tones, and a quiet ending. Start with the DAC volume low. Native output levels can vary.

Compare the FLAC and DSD64 first. Select PCM Decimation, restart the track and check File Info for Filtered PCM. Compare the quiet sections at matched tone loudness. Repeat for higher rates. For direct USB, check the probe log at the end of each track. The checksum covers normalized DSD channels through the submitted USB payload, including DoP markers and slot padding. It cannot establish how the DAC interpreted the bits.

To reproduce the filter tests, set DSD_REFERENCES to the absolute path of the generated directory and run `cargo test -p dazzit-core generated_reference_levels -- --nocapture`.
