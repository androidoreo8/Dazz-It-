# Dazz Draw

## Reference notes

[Arknights](https://gamewith.jp/arknights/article/show/183276) ties the anticipation to opening something by hand. Light escapes before the contents appear. [Honkai Star Rail](https://game8.jp/houkaistarrail/525120) gives an early visual tell and a later colour confirmation. [Blue Archive](https://game8.jp/blue-archive/780848) separates the opening from individual surprises and allows a late upgrade. [Genshin Impact](https://game8.jp/genshin/352969) and its [wish comparison](https://www.youtube.com/watch?v=xoeIWihGNW0) illustrate how one colour can prepare the eye for the best item in a batch.

Keep the paired single and ten actions along the bottom, skip at the top, then give each card a pause before the contact sheet. A soft rise, a moment of stillness and one short impact give the silhouette a clear edge. Rare pulls add resonances and more time. The timings below are original design targets. No recording was sampled or timed.

Open UI notes for [MD Vinyl](https://github.com/21ar/open-ui/blob/main/guides/references/1298692452/DESIGN.md) suggest keeping neighbouring covers visible. [Vinyls](https://github.com/21ar/open-ui/blob/main/guides/references/1193966913/DESIGN.md) ties disc travel to finger travel, including a cancelled drag.

## Beat sheet in milliseconds

Entry takes 1440. A spindle opens from the held control, grooves expand across the screen and the sleeves settle into view. Back reverses the current position. Choose a count, then pull the record down through three detents or press Release.

| From release | Common | Blue | Violet | Gold |
| --- | ---: | ---: | ---: | ---: |
| Spin | 0 | 0 | 0 | 0 |
| Riser | 105 | 105 | 105 | 105 |
| First light | 840 | 840 | 840 | 840 |
| Tier chime and final colour | 1360 | 1640 | 2120 | 2780 |
| Sleeve silhouette | 1980 | 2380 | 3080 | 4080 |
| Cover hit | 2340 | 2740 | 3440 | 4440 |
| Result | 3040 | 3540 | 4440 | 5840 |

Occasionally the first light starts one step lower. The chosen song and its play group never change. Freeze for 80 at impact, then let the rings decay. Ten shares one opening for the best tier. Tap through individual sleeves, then inspect the grid. Individual flips take 180 to 375. Skip gives an unseen best cover a 120 lead-in and 480 on screen before the grid. Reduced motion goes straight to the result.

Revised 2027-01-02. Every tier has its own riser and impact sound. Light leaks from the sleeve until the silhouette, the card lands with a short push of the view, and the burst, rings and sparks fade to nothing instead of stopping. Cards after the first use a shorter lead-in of 180 plus 65 per tier, and stay lively for 1700 after the hit.

Draw sounds have their own switch on the Draw screen. They mix over the music: no audio focus is requested, and playback never pauses or ducks. Deep Performance drops the aura and burst.

## Sources

This phone is the default. Online draws from a single radio or recommendation batch. Mixed alternates phone and online songs with a random starting side and fills shortages from the other side. A failed request leaves phone picks available. Local mode closes online access and drops the batch. The source choice and recommendations last only while Draw is open.

Likes, familiar artists and fewer plays bring brighter highlights. Each card reports the actual reason and play count. Unrated songs are neutral. Ratings up to one star count as dislikes. No pull costs, limits, countdowns or rewards for continuing. A peer draw still needs its own opt-in and a paired session.

## Mixtape library view

`Mixtape.kt` picks ten different songs from the local catalog through the same native draw. Moods: Mix, Favourites, Deep cuts, Unplayed, Just added. At most two songs per artist while the mood allows it. Pin songs to keep them, swap one or all the rest, then play or save the tape as a playlist. No cost, no limits and no countdowns. Mixtape remains local.
