# Dazz It! YouTube add-on

A separate, optional app that fetches YouTube sound for the Dazz It! player on the same phone. It has no launcher icon; Dazz It! finds it once it is installed.

- **Licence:** GPL-3.0 (see `LICENSE`). Everything in this folder is under it, and it shares no code with the player, which has its own licence.
- **Built on:** [InnerTubeX](https://github.com/MetrolistGroup/innertubex) (GPL-3.0) by the Metrolist team, pinned to one commit.
- **Contract:** the player calls a content provider with a video ID and gets a `127.0.0.1` address it can read. Only an app with the same signature may call it.
- It works as a guest. It never receives your account, and it logs nothing.
- It is not made or approved by YouTube or Google. YouTube can change its service at any time, and its terms apply to you.
