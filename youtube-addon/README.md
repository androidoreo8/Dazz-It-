# Dazz It! YouTube add-on (`v0.2.0`)

A separate, **optional backup** app (`DazzIt.-YouTube-AddOn-v0.2.0.apk`) that fetches YouTube audio for Dazz It! on the same phone. Main in-app YouTube playback works without it (in **Settings → Streaming** you can manage or test the add-on if installed). It has no launcher icon; Dazz It! finds it once it is installed.

- **Licence:** GPL-3.0 (see [LICENSE](LICENSE)). Everything in this folder is under it, and it shares no code with the player, which has its own licence.
- **Built on:** [InnerTubeX](https://github.com/MetrolistGroup/innertubex) (GPL-3.0) by the Metrolist team, pinned to commit `a5c34e83c0`, plus Ktor client OkHttp 3.6.2 (Apache License 2.0).
- **Contract:** the player calls a content provider with a video ID and gets a `127.0.0.1` address it can read. Only an app with the same signature (`app.dazzit.youtube.STREAM`) may call it.
- It works as a guest. It never receives your account, and it logs nothing.
- Audio from YouTube is always **lossy** (never Bit-Perfect). It is not made or approved by YouTube or Google. YouTube can limit, refuse playback, or ask for a verification check at any time, and its terms apply to you.
