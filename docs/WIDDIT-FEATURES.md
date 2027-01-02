# Player features in Widdit

Online rooms share a song and a clock over Google Sign-In / Firebase (or a custom WebSocket server). Nearby (offline) rooms use DacIt over local Wi-Fi with a 400 ms buffer in v3.0.0.

| Feature | Host | Guest | Why |
| --- | --- | --- | --- |
| Play, pause, seek and skip | Controls the room | Needs control permission, including on decks, keys, headsets, widgets, lock screens and car controls | One transport keeps everyone together |
| Song selection | Can pick a song | With permission, an online guest can pick a song and share it once playback starts | A loading or failed selection must stay local |
| Hearing the host's song (online) | Shares checked YouTube, Spotify, or Deezer IDs (or track metadata for local files) | Streams the checked ID directly; for a host's local file, searches YouTube once using title/artist/edition and a 3 s duration match (never opens room URLs or labels it lossless/Bit-Perfect) | Guests can listen together even without the file |
| Shared queue | Next and song end take the first playable request before private Up Next | Can add, remove or play requests with permission; cancelled requests stay cancelled | Previewing a request leaves it in place until the host takes it |
| Gapless and MixxIt! | Prepares the next available request and can blend locally | Changes once when the incoming deck takes over, at its current position | The online room carries one playhead |
| Offline MixxIt! | Plays one song at a time | Follows the host feed or a matching local copy | Audio and song details must change together |
| Repeat, shuffle, Smart DJ and Auto-Continue | Choose what follows shared requests | Waits for the room even when the local copy ends early | Private queues must never take over |
| Missing or refused songs | Passes over unavailable requests | Waits for the next playable song; stays silent with a reason if YouTube asks for a verification check | One listener's failure must not pause the room |
| Speed and pitch | Normal while joined | Normal while joined | Saved settings return on exit |
| Volume, effects, lyrics and visuals | Personal | Personal | Each device has its own output and display |
| Likes, stars and listening history | Personal | Personal | A seek or a change of offline audio source continues the same play |
| Display name (online) | Defaults to `"Listener"` (email addresses are not used as defaults) | Same | Keeps personal details out of rooms |
| Sleep timer | Pauses host playback | Leaves and pauses locally | A guest's timer cannot stop the host |
| Casting | Ends casting on online entry and blocks new casts | Same | A receiver would add another playback clock |
| Leaving | Restores personal queue and play order | Restores own song, position, and personal queue (without adding play counts) | Room activity leaves the saved queue and resume point alone |

After a process restart the app uses the last saved personal queue and playback checkpoint. Temporary DJ choices and Previous history only survive a normal exit.

## Known limits (v3.0.0)

- **Nearby buffer:** Both devices should be on v3.0.0 for matching 400 ms timing. A beta 2 peer can still join, but plays slightly ahead.
- **Online YouTube checks:** YouTube may ask a phone for a verification check, leaving that guest silent until it clears. Host local files play in YouTube quality only when the same version is found; rare or region-blocked songs stay silent. Nearby Widdit sends the host's audio directly and covers the rest.

## Mixxit+ (not in v3.0.0)

Mixxit+ is not included in v3.0.0 and is still being worked on. When added later, each listener will mix their own locally available stems without sending stems over the wire, following the existing processed-output rules.
