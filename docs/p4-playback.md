# P4.1 playback checks

Guest search and discovery require no Google account. Home uses InnerTube for the catalog. The resolver preference applies to audio only. The client tries direct audio URLs first by default. It can retry with NewPipeExtractor on resolution, transfer or container failure. YouTube can change or reject either client. Neither one guarantees uninterrupted service.

## Optional sign-in

Enable YouTube Data API v3 in Google Cloud. Configure the consent screen for youtube.readonly, add test users while testing, and create an Android OAuth client for package `com.aistudio.dazzit.kxmpzq` and the SHA-1 of the installed signing certificate. Copy the SHA-1 from the Show Android OAuth fingerprint step of the matching CI run. Use a stable signing key. CI generates a fresh debug key when none is available, so registration for a single CI APK will not carry over to a newly generated certificate.

Sign in loads music from the first 50 liked YouTube videos. The access token stays in memory and goes only to the official Google endpoint. Use guest drops it. Reauthorize after expiry. Personal YouTube Music recommendations and account playback entitlements are outside this integration.

## Playback

1. Search for a song and play it. Settings → Streaming → Playback Buffer defaults to Auto. Auto aims for 15, 45 or 90 seconds based on measured transfer speed relative to bitrate. Ahead targets 30 seconds. Full Song waits for the entire file. Sources without usable byte ranges fall back to Full Song. Changes apply to the next playback. Try seeking and skipping while buffering. Only complete songs enter Saved. Confirm Lossy and the codec in File Info. For Opus, check Settings → Streaming after playback begins. A decoded sample rate means Android returned a nonempty PCM buffer for Opus.
2. Check Saved with airplane mode enabled. The app stores complete songs, metadata and available artwork in its private cache. Android can reclaim it. Lower Cache Limit to evict the oldest entries. Clear Cache leaves library files alone.
3. Choose a matching local title, artist and duration. Verify Prefer Local and the source switch in File Info. Try a live version with a different title. Tracks without reliable duration may require a first download. Metadata matching cannot guarantee an identical master.
4. Queue a local and a streamed song. Verify that Mixed Queue gates cross-source additions. Try both resolver orders on uncached songs and check that a failed request leaves local playback usable.

## Distribution

Review YouTube terms before deployment. The official API terms require written approval to store YouTube audiovisual content. Unofficial clients do not grant rights to download content. Use only authorized media. NewPipeExtractor is GPL-licensed. Review the combined application's licensing and source distribution obligations before distributing binaries.
