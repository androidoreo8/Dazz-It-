# Roadmap

This is the only roadmap. It replaces the phase list in `BRIEF.md` and the backlog in `NEXT-PHASE-HANDOFF.md`, which both used "P3" for different things. Milestones now have names instead of numbers. What the old codes meant is [at the bottom](#old-codes).

Updated 2027-01-02. Current milestone: **Next update**.

## Done

**Stable 3.0.0** is published. It covers the Rust audio core, direct USB output, EQ and sound tools, the library and player designs, YouTube, casting, Widdit, device sync for your profile, Dazz Draw, ratings, lyrics sharing, Video mode, Dazzhhh and Dazzmosphere. See the [changelog](../CHANGELOG.md).

## 1. Next update

Planned as 3.0.1. Everything here is approved.

| Item | State |
|---|---|
| Likes sent to YouTube Music, off by default | Being built |
| Lock screen player matches your chosen player and edited layout | Being built |
| Mixxit+ with the Basic model and your own imported model | Built, needs a speed and sound check on the Y700 |
| Queue while casting | Built, needs checking |
| Smoother scrolling on slow devices | Written, not built yet |
| Video mode black bar trimming | Built, needs a device check |
| Preset rooms and PC pairing | Built, needs a device check |
| Signed leaderboard scores | Built, server update comes first |
| Widdit guests playing the host's own files | Finding the song works. Hearing it still needs a check |
| Small music player size setting (Normal, Large, Larger), default Large on ~480x640 | Built, needs CI and device check |
| Wheel starts on Play in the player and restores the last row in lists | Built, needs CI and device check |
| Dedicated Pause and Play media keys stay one-way | Built, needs CI and device check |

## 2. Website

A new site with a touchable copy of the app inside the page. The page is built and the live app is in progress. It replaces dazz-it.vercel.app once the owner approves it.

## 3. Android TV

The first version is built for remote control use. It needs a test on the TV, then goes out as a beta before any stable release. The TV gets the full Mixxit+, not a lite version. If splitting a song on the TV is slow, a phone or tablet can help by splitting it, with the same features on the TV.

## 4. Hardware proof

Finish the checks that need real equipment. No new features.

- USB DAC: 10 minutes without drift, unplugging during a song, changing sample rates, and falling back to normal Android output.
- DSD over PCM (DoP) to a DAC that shows the format.
- Receiving and sending between two devices, over Wi-Fi and USB.
- Online Dazz Off! between two phones.
- Google Cast and DLNA on a real speaker.
- The Surfans F20 Pro+ wheel, battery and speed.
- Dazzhhh and Dazzmosphere by ear.

## 5. After that

Approved or already started, in this order.

1. Lyrics timed word by word on the device, then the optional Stem maps mode in dazu!
   - Builds on Mixxit+, so that must be solid first. It only needs the vocals, not all four parts.
   - Phones and tablets come first. Each song is timed once.
   - Share the finished timings with the TV through device sync, so the TV does not have to split songs.
   - The TV can also time songs itself, with a real test deciding how well it copes.
   - Karaoke mode follows, on phones, tablets and TV: full Mixxit+ lowers the vocals while the timed lyrics play. Details to be decided by the owner.
2. Sending song files between your own devices, including over USB
3. Dazz Draw pulls from a friend's device, only when both agree
4. Converting PCM to DSD while playing. The setting and the core exist, but the output is not connected
5. The rest of the approved move of audio work into Rust, listed in [RUST-AUDIT.md](RUST-AUDIT.md)
6. Equalizer page redesign, parked for now. The page feels overwhelming and unintuitive today. Make it inviting and exciting: simple first, with the advanced controls one step away. Keep every existing EQ feature and saved preset.
7. Small music players (480x640 screens with a wheel and buttons), parked for now:
   - A simpler player: large play, previous and next, a thicker seek bar, and the small action row moved behind one button
   - One clear highlight everywhere. Today lists use a filled bar and other screens use a thin outline
   - Settings in the same wheel lists as the rest, so nobody lands on a touch layout
   - Faster scrolling when the wheel turns quickly, and a jump by letter in long lists
   - The same buttons everywhere: turn to move, press to open, Back to leave, hold for the song menu
   - A shorter Home that the owner can reorder. Today it has 22 rows
   - Check every screen using only the wheel and buttons, with the screen never touched
8. Shuffle only rated songs
9. Full credits and guest artist pages
10. Live view of how hard the sound tools work the device
11. DSD1024 and DSD2048, only for DACs that accept them. Today the app stops at DSD512
12. Android 7. The main Android audio path needs Android 8, so it needs an older output path and a real test device
13. Cases and sleeves. Clean look, original artwork, no brand names. Each one is an optional choice, and today's looks stay
   - Jewel case: a new variant of the CD players with its own disc loading and unloading animation, and a variant of the Flow library view
   - Cardboard record sleeve: a new variant of the vinyl players, a variant of the Flow library view, and an optional animation where the record slides out of its sleeve to play and back in
14. Telegram streaming, last before the desktop and iOS versions. Only your own saved music, as an optional add-on. Privacy and limits come first

### Desktop, then iOS

Wanted by the owner, desktop first. Both are large separate projects, so they start only when the owner sets aside usage just for them. The Rust core can be reused. Nearly every screen needs rebuilding, and iOS does not allow exclusive USB output.

## 6. Maybe

Nobody has promised these. Each needs a yes from the owner.

| Idea | Current advice |
|---|---|
| Wear OS companion | Large |

## Not planned

Song recognition by sound, other app languages for now, a side-by-side nightly app, AirPlay, 2.1 speaker routing, paid Draw pulls, system audio capture, and sending likes to Spotify, which limits small apps to a handful of named users.

## Old codes

Older notes, commits and the in-app verification list still use these. Do not use them for new work.

| Old code | Where it came from | What it meant | Now |
|---|---|---|---|
| P0, P1a, P1b, P1c, P1.5 | `BRIEF.md` | Foundations, audio engine, EQ | Done. Device checks are in milestone 4 |
| P2, P2.5 | `BRIEF.md` | Library, playlists and the stabilization round | Done |
| P3, P3.5 | `BRIEF.md` | Direct USB output and DSD | Working. Checks are in milestone 4 |
| P4, P4.1 | `BRIEF.md` | YouTube Music and Opus | Done |
| P5, P6 | `BRIEF.md` | Receiving and sending between devices | Built. Checks are in milestone 4 |
| P7 | `BRIEF.md` | Themes and player controls | Done |
| P8 | `BRIEF.md` | Polish and release | Done with 3.0.0, except milestone 4 |
| P9 | `BRIEF.md` | Future ideas | Milestones 5 and 6 |
| P3 | `NEXT-PHASE-HANDOFF.md` | Android TV, older Android, Telegram, iOS, specialist DSD | Milestones 3 and 6 |

The full original wording is in [ROADMAP-HISTORY.md](ROADMAP-HISTORY.md).
