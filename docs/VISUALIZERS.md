# Visual timing

These are original visualizers. No external charts, assets or music are loaded. The input is the player's existing output energy meter, not a microphone or a second decoder.

* [Rhythm mapping](https://osu.ppy.sh/wiki/en/Beatmapping/Mapping_techniques/Rhythm) informed the contrast between bursts and rests. Dazu! repeats two-bar figures, changes spacing with subdivision and uses short slider gestures. A rare phrase-ending spin has space on both sides and an eased orbit.
* [Editor guidance](https://www.robtopgames.com/files/GDEditor.pdf) and [song synchronization](https://uhdanke.github.io/gd_docs/triggers/audio/song_guidelines) informed Dazhu's use of time as horizontal position. Sections change vehicle every 16 beats. Hazards are placed relative to the flight path and cube jumps crest on accents.
* [Beat tracking background](https://librosa.org/doc/latest/generated/librosa.beat.beat_track.html) describes onset strength, tempo and beat selection. Our online approximation votes across intervals between recent amplitude attacks. It uses a 300–800 ms period and slews the display clock. It never resamples playback. With no telemetry the initial grid is 120 BPM. Weak pulses, syncopation and octave ambiguity can produce half-time or double-time motion. The grid estimates pulses, not musical downbeats or song structure.

Check with a familiar steady track, then one with a sparse intro. Allow several beats for lock. Pause, resume and seek in both directions. Check that cursor and vehicle motion continue without replaying stale events.
