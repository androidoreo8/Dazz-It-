# Divider cleanup

The owner never wants "/", "•" or "·" used as a divider in text a person reads. "Show, never tell." Labels should also not explain what is already obvious.

Applies to visible text, accessibility descriptions, exported images and shared text in Kotlin. Rust status strings are handled by the lead.

## How to rewrite, in this order
1. **Drop** the part that says nothing new. "Dazz Wazzit · All" becomes "Dazz Wazzit". "Active · EQ on" becomes "On". If an icon, a heading or the value next to it already says it, cut it.
2. **Choose one plain word** for paired names: "Play / Pause" becomes "Play or pause"; "Host / IP" becomes "Host address"; "Podcast / Clear" becomes "Podcast"; "Grey / Silver" becomes "Silver".
3. **Write it as speech** when facts relate: "3 of 10", "4 of 5 correct", "Saved to Music, 12 songs", "Song by Artist".
4. **Comma and space** between remaining facts: "FLAC, 24-bit, 96 kHz", "Artist, Album". Never replace a divider with "|", a dash, an em dash, an en dash, a semicolon or double spaces.
5. Bulleted help text becomes short separate lines without a marker. At most one simple English sentence to explain a setting.

Elapsed and total time: "1:20 of 3:45", or only what is useful.
Do not make text longer than it was. Small screens are 320 dp wide.

## Leave alone
- Arithmetic, file paths, web addresses, MIME types, dates, regular expressions, search keywords and aliases, comments.
- Real names and standards: "AC/DC", song and artist data, "1/3 octave", "km/h", "24/7".
- Text read FROM services (Tube.kt, online parsers, lyrics matching, ListeningPressing separators). Parsing of outside data must still accept "•" and "·".
- Logs, telemetry, saved data, wire formats, cache keys, enum names and ids, file formats. Change only the words on screen. If a string is both stored and shown, keep the stored form and change what is shown.
- Fidelity wording: never make a claim stronger or weaker. Never add "Bit-Perfect".

## Watch for code that reads its own text
Some code joins with a divider and then splits or compares it: `AudioCodecBadge.kt:581`, `DacItDisplay.kt:23`, `LibraryDrillOverlays.kt:119`, `RecapHabits.kt:1635`, `SquigCatalogSheet.kt:39-41`. Search the whole app for every string you change. Pass the separate values instead of splitting the sentence. If the producer is in another slice, keep the reader working with both the old and the new text and say so in your report.

## Tests
Update an expected string in `app/src/test` only when it is the exact wording you changed. Never weaken a test.
