# Player features in Widdit

Online rooms share a song and a clock. Each phone plays its own available copy. Offline rooms use DacIt.

| Feature | Host | Guest | Why |
| --- | --- | --- | --- |
| Play, pause, seek and skip | Controls the room | Needs control permission, including on decks, keys, headsets, widgets, lock screens and car controls | One transport keeps everyone together |
| Song selection | Can pick a song | With permission, an online guest can pick a song and share it once playback starts | A loading or failed selection must stay local |
| Shared queue | Next and song end take the first playable request before private Up Next | Can add, remove or play requests with permission | Previewing a request leaves it in place until the host takes it |
| Gapless and MixxIt! | Prepares the next available request and can blend locally | Changes once when the incoming deck takes over, at its current position | The online room carries one playhead |
| Offline MixxIt! | Plays one song at a time | Follows the host feed or a matching local copy | Audio and song details must change together |
| Repeat, shuffle, Smart DJ and Auto-Continue | Choose what follows shared requests | Waits for the room even when the local copy ends early | Private queues must never take over |
| Missing or broken songs | Passes over unavailable requests | Waits for the next playable song | One listener's failure must not pause the room |
| Speed and pitch | Normal while joined | Normal while joined | Saved settings return on exit |
| Volume, effects, lyrics and visuals | Personal | Personal | Each device has its own output and display |
| Likes, stars and listening history | Personal | Personal | A seek or a change of offline audio source continues the same play |
| Sleep timer | Pauses host playback | Leaves and pauses locally | A guest's timer cannot stop the host |
| Casting | Ends casting on online entry and blocks new casts | Same | A receiver would add another playback clock |
| Leaving | Restores personal queue and play order | Same, with the previous song paused after offline reception | Room activity leaves the saved queue and resume point alone |

After a process restart the app uses the last saved personal queue and playback checkpoint. Temporary DJ choices and Previous history only survive a normal exit.

## Mixxit+ later

Each listener will mix their own locally available stems. Keep stem levels and caches private. Align the mix to the room clock after a seek or handoff and fall back to the ordinary song when stems are unavailable. Never send stems over the wire. A changed mix must follow the existing processed-output rules.
