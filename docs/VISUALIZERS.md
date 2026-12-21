# Visual timing

Dazu! and Dazhu use an original score generated on a background worker. The visualizer opens a separate local descriptor for supported stereo or mono 16/24-bit sources (16–96 kHz, up to 15 minutes). It never writes to the playback engine. Playback starts with live timing and switches to the score once available. Online, unavailable, short, silent or unsupported sources retain live timing.

The Rust scanner uses a 2048-sample Hann window at 10 ms hops. Positive log-magnitude changes in bass, mid and treble bands drive autocorrelation and beat tracking. The 18 ms snap gate rejects off-grid candidates. Four-bar energy estimates drive object selection and spacing. These are estimates, especially on rubato recordings. The SHA-256 seed covers the first two seconds of decoded PCM. A single UniFFI transfer carries the chart, including slider samples. Kotlin uses binary search to draw visible objects without crossing FFI every frame. It still allocates some drawing objects.

Dazu! uses a centered 4:3 stage, energy-dependent approach timing, cursor splines, combo colors and arc-length sampling. Dazhu keeps its runner mechanics, places hazards at accents and changes vehicles at phrase boundaries. Tap the timing chip to adjust both visuals by up to 200 ms. Positive offsets advance the visuals. This never changes audio.

Test on a steady local track, a sparse intro, a stream and a seek across a tempo change. Confirm that pause freezes both visuals and leaving cancels analysis.

## Live fallback and references

* [Rhythm mapping](https://osu.ppy.sh/wiki/en/Beatmapping/Mapping_techniques/Rhythm) informed the contrast between bursts and rests. Dazu! repeats two-bar figures, changes spacing with subdivision and uses short slider gestures. A rare phrase-ending spin has space on both sides and an eased orbit.
* [Editor guidance](https://www.robtopgames.com/files/GDEditor.pdf) and [song synchronization](https://uhdanke.github.io/gd_docs/triggers/audio/song_guidelines) informed Dazhu's use of time as horizontal position. Sections change vehicle every 16 beats. Hazards are placed relative to the flight path and cube jumps crest on accents.
* [Beat tracking background](https://librosa.org/doc/latest/generated/librosa.beat.beat_track.html) describes onset strength, tempo and beat selection. Our online approximation votes across intervals between recent amplitude attacks. It uses a 300–800 ms period and slews the display clock. It never resamples playback. With no telemetry the initial grid is 120 BPM. Weak pulses, syncopation and octave ambiguity can produce half-time or double-time motion. The grid estimates pulses, not musical downbeats or song structure.

Check with a familiar steady track, then one with a sparse intro. Allow several beats for lock. Pause, resume and seek in both directions. Check that cursor and vehicle motion continue without replaying stale events.
