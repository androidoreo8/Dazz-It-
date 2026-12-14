# P4.1 playback checks

Guest search and discovery require no Google account. Home uses InnerTube for the catalog. The resolver preference applies to audio only. The client tries direct audio URLs first by default. It can retry with NewPipeExtractor on resolution, transfer or container failure. YouTube can change or reject either client. Neither one guarantees uninterrupted service.

## Optional sign-in

Enable YouTube Data API v3 in Google Cloud. Configure the consent screen for youtube.readonly and add test users while testing.

### External browser

Create a Google OAuth **Web application** client with the exact HTTPS redirect URI `https://YOUR_HOST/callback`. Deploy `tools/oauth/server.py` as a WSGI application behind HTTPS on a dedicated host. For example, from `tools/oauth` run `gunicorn server:application` behind the reverse proxy. Set these server environment variables.

- `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` from the web client. Never put the secret in Android or the repository.
- `DAZZIT_AUTH_ORIGIN` set to `https://YOUR_HOST` without a trailing slash.

Disable access logging of query strings and request bodies, limit request sizes, and rate limit these endpoints. Set the same public `DAZZIT_AUTH_ORIGIN` as a GitHub Actions repository variable or local build environment variable before building. Only use a host you control. The service handles the token during exchange.

Tap Sign in and check that the default browser opens. Google returns to HTTPS. The server redirects to Dazz-It with a short-lived code and state. Dazz-It checks state and exchanges the code using the in-memory PKCE verifier. Verify that Liked opens, Use guest clears access, and cancelling or replaying a callback grants no access. Restart sign-in if Android killed the app while the browser was open. Run `python3 -B -m unittest discover -s tools/oauth` for the mocked server tests.

### Android fallback

Google Play services error 8 indicates an internal failure. The app retries once before showing consent. If the error persists, update Google Play services and use **Copy OAuth package and SHA-1** to check the installed APK against the Android client in Google Cloud. Pull request builds generate a fresh signing certificate, so a previous build’s registration may no longer match.

Builds without the browser origin use Google Play services. Create an Android OAuth client for package `com.aistudio.dazzit.kxmpzq` and the SHA-1 of the installed signing certificate. Copy the SHA-1 from the Show Android OAuth fingerprint step of the matching CI run. Use a stable signing key. For trusted push or manual builds, the optional Actions secret `DAZZIT_DEBUG_KEYSTORE_BASE64` accepts a base64-encoded debug keystore with the standard Android debug alias and passwords. Never supply a release key. CI generates a fresh debug key when none is available, so registration for a single CI APK will not carry over to a newly generated certificate.

Sign in loads music from the first 50 liked YouTube videos. The access token stays in memory and goes only to the official Google endpoint. Use guest drops it. Reauthorize after expiry. Personal YouTube Music recommendations and account playback entitlements are outside this integration.

## Playback

1. Search for a song and play it. Settings → Streaming → Playback Buffer defaults to Auto. Auto aims for 15, 45 or 90 seconds based on measured transfer speed relative to bitrate. Ahead targets 30 seconds. Full Song waits for the entire file. Sources without usable byte ranges fall back to Full Song. Changes apply to the next playback. Try seeking and skipping while buffering. Only complete songs enter Saved. Confirm Lossy and the codec in File Info. For Opus, check Settings → Streaming after playback begins. A decoded sample rate means Android returned a nonempty PCM buffer for Opus.
2. Check Saved with airplane mode enabled. The app stores complete songs, metadata and available artwork in its private cache. Android can reclaim it. Lower Cache Limit to evict the oldest entries. Clear Cache leaves library files alone.
3. Choose a matching local title, artist and duration. Verify Prefer Local and the source switch in File Info. Try a live version with a different title. Tracks without reliable duration may require a first download. Metadata matching cannot guarantee an identical master.
4. Queue a local and a streamed song. Verify that Mixed Queue gates cross-source additions. Try both resolver orders on uncached songs and check that a failed request leaves local playback usable.

## Distribution

Review YouTube terms before deployment. The official API terms require written approval to store YouTube audiovisual content. Unofficial clients do not grant rights to download content. Use only authorized media. NewPipeExtractor is GPL-licensed. Review the combined application's licensing and source distribution obligations before distributing binaries.
