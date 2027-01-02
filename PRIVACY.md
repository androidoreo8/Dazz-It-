# Privacy Policy — Dazz It!

**Last updated:** January 2, 2027<br>
**Developer:** androidoreo8  
**Contact:** jjjbal123@gmail.com  
**Source & Issue Tracker:** https://github.com/androidoreo8/Dazz-It-

Dazz It! is a local-first, audiophile Android music player built with **no ads, no Firebase Analytics, no Crashlytics, and no Sentry**.

---

## 1. Information That Stays on Your Device

Dazz It! plays your local music without an account. The following data is stored **only on your device**:

- **Local Library Index & Playlists** (`library_index.json`, `custom_playlists.json`, listening stats, ratings, EQ presets, and UI themes).
- **Local Canvas Attachments** (`dazzit_local_canvas`) pointing to `.mp4`/`.gif` files you choose.
- **On-Device Playback & Crash Log** (`last_playback_diagnostics.txt`) capturing local playback interruptions and crashes (URLs, email addresses, file paths, and long tokens are redacted before saving); viewable, copyable, and clearable anytime under **Settings → Advanced → Diagnostics**. Excluded from Android backups.
- **Flight Recorder & Diagnostics** (`dazzit_recorder.xml` stores only your opt-in preference; recordings stay in memory unless you export them).
- **My devices pairing keys** (`profile-keys-v1` stored in `noBackupFilesDir`, encrypted with the Android Keystore).
- **Optional Credentials** (stored using Android Hardware Keystore encryption via `EncryptedSharedPreferences`, and explicitly **excluded** from Android cloud backup and device transfer):
  - YouTube Music session cookies (`innertube_cookie_secure.xml`)
  - Spotify session cookie/tokens (`spotify_session_secure.xml`)
  - Muzo Connect OAuth key (`muzo_connect_secure.xml`)
  - Discord OAuth token (`dazzit_discord_secure.xml`)
  - Scrobbling tokens/secrets (`dazzit_scrobble_secrets.xml`)
  - Music server and network share sign-ins (`dazzit_servers_secure.xml`). If a device has no working Keystore, they are kept in the app's private storage (`dazzit_servers_private.xml`), which backups also skip.
- **Excluded preferences:** Android cloud backup and device transfer also skip `datastore/dazzit_settings.preferences_pb` (and `.tmp`).

---

## 2. Permissions Used

| Permission | Purpose |
|---|---|
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` (API ≤ 32) | Scan and play local music files on your device. |
| `WRITE_EXTERNAL_STORAGE` (API ≤ 28) | Android 8 and 9 only: save edited tags into songs and save lyric posters to Pictures. |
| `POST_NOTIFICATIONS` | Display media playback notification and lock screen controls. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keep audio playing reliably in the background and during USB DAC / receiver streaming. |
| `BLUETOOTH` / `BLUETOOTH_CONNECT` | Discover and stream to paired Bluetooth devices in DAC It! mode. |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Online features: lyrics, artwork, Video mode, streaming, casting, Discord, Trip Playlists, the update check, leaderboards, online Dazz Off!, and Widdit. The **Local** home feed keeps the app offline. |
| `RECORD_AUDIO` | Opt-in only: used when you start **Speaker / Room AutoEQ** measurement or turn on **Dazzhhh** noise compensation (headphones only, only while the app is open/resumed). Sound is analysed on the device and is **never** saved or sent. |
| `REQUEST_INSTALL_PACKAGES` | Lets you install an app update or optional add-on you chose to download. |
| `CHANGE_WIFI_MULTICAST_STATE` | Local LAN device discovery (mDNS/NSD & UPnP/DLNA), My devices Wi-Fi sync, and Widdit nearby rooms. |
| `WAKE_LOCK` | Prevent CPU sleep during active audio playback. |

Dazz It! **does not** request camera access, contacts, precise GPS location, or notification-listener access.

---

## 3. Optional Third-Party Services & Network Requests

**On from the start.** Two features contact external services without a further question until you turn them off or set the home feed to **Local**:

- **Update check.** When the app opens, it asks `api.github.com` for the newest Dazz It! release. No information about you or your music is sent. Updates are only downloaded when you tap Update.
- **Lyrics, artwork and song details.** The title, artist, album and length of a song are sent to the lookup services listed below when something is missing. Turn off **Auto Online Art & Tags** and the lyric sources in Settings to stop this.

Everything else only contacts external services when you enable or use it:

- **YouTube Music (when you use the online feeds, play an online song, or use Video mode):** Searches, song IDs, and the temporary guest ID YouTube gives the app go to YouTube (`music.youtube.com`, `youtube.com`, `i.ytimg.com`) and Google's media servers, which also see your IP address. Song links are first requested as a guest, without your account. If you sign in inside the hardened WebView (HTTPS and `about:blank` only; file, content, database, and mixed-content access disabled), your session is sent only to `music.youtube.com`. YouTube may refuse playback or ask for a verification check at any time. The optional **YouTube add-on** (`app.dazzit.youtube`) is a separate app protected by a matching-signature permission; it receives only the song ID and never your account.
- **Sync likes (off by default):** If you turn on Sync likes, Dazz It! sends the song ID and your like or unlike to YouTube Music when you tap the heart.
- **Video mode / Artwork Video:** Queries `itunes.apple.com` / `video-ssl.itunes.apple.com` (`.mzstatic.com`) or YouTube for muted moving artwork or matching music videos when enabled. Separate switches control video on mobile data and metered Wi-Fi.
- **Discord Social SDK / OAuth2 (optional):** Connects locally to the official Discord app (`com.discord/.socialsdk.rpc.IDiscordRpcService`) to show Rich Presence. When a track has no HTTP(S) cover URL, Dazz It! sends the track **title and artist** to the public **Apple iTunes Search API** (`itunes.apple.com`) solely to fetch an album cover URL for Discord display. Diagnostic logs keep only status codes and event types. An optional OAuth2 sign-in flow stores its token in `dazzit_discord_secure.xml`.
- **Lyric translation (optional, off by default):** Google ML Kit detects the language and translates lyrics on the device. Translation models download over Wi-Fi. The SDK may send device and app information, installation identifiers, diagnostics and usage metrics to Google. See [Google ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).
- **Japanese dictionary (for romanized lyrics):** The first time Japanese lyrics need it, Dazz It! downloads a 13 MB dictionary once from **Maven Central** (`repo1.maven.org`), by itself only on unmetered Wi-Fi, or when you tap Download. Nothing about you or your music is sent, the file is checked before use, and the **Local** home feed blocks the download.
- **Metadata & Lyrics Lookup:** Queries public APIs such as `lrclib.net`, `karalyr.com`, `music.163.com`, `api.lyrics.ovh`, `lyrics.kugou.com`, `c.y.qq.com`, `itunes.apple.com`, `musicbrainz.org`, and `coverartarchive.org` (or a custom lyrics URL you configure).
- **Streaming metadata & playlists (when used):** May contact `open.spotify.com`, `listen.tidal.com` / `api.tidal.com` / `resources.tidal.com`, `open.qobuz.com` / `play.qobuz.com` / `www.qobuz.com`, `www.deezer.com`, `music.apple.com`, `monochrome.st`, or `data.kouzu.in` when you sign in, paste links, or enable optional sources.
- **Trip Playlists (user-triggered):** Sends the Origin/Destination text you type to **OpenStreetMap Nominatim** (`nominatim.openstreetmap.org`) and driving coordinates to **OSRM** (`router.project-osrm.org`) to estimate travel duration. An offline manual-minutes slider is always available.
- **YouTube Music / Spotify (optional):** Uses your own sign-in inside a WebView to access your playlists, liked tracks, streams, or Canvas.
- **Widdit Cloud Sync (optional):** Uses Google Sign-In (`CredentialManager`) + Firebase Auth / Firestore strictly for syncing Widdit rooms. The default display name is `"Listener"` (email addresses are no longer used as defaults), and release error logs keep only error class/code. When a host plays an online song, guests stream it directly using the checked YouTube, Spotify, or Deezer ID; for a host's local file, the guest's app searches YouTube for a matching song once (never opening arbitrary URLs from the room). A custom WebSocket relay option is also available if you configure one.
- **Global Leaderboards & Online Dazz Off! (optional):** A Cloudflare Worker + D1 service backs global leaderboards (with a 2 KiB submission limit and optional rate limiting) and, when a build configures `DAZZ_OFF_ORIGIN` and Firebase, optional online Dazz Off! reading-clue matches (using Firebase Auth ID tokens; no music, song URLs, or library lists are sent). Offline QR/text leaderboard packs (`DAZZC1:` / `DAZZL1:` / `DAZZ1:`) require no server.
- **Secure DNS (optional, off by default):** Uses DNS-over-HTTPS via Cloudflare (`cloudflare-dns.com`), Quad9 (`dns.quad9.net`), AdGuard (`dns.adguard-dns.com`), or a custom HTTPS endpoint you enter.
- **My devices (LAN Wi-Fi only, no server):** Syncs likes, stars, playlists, pins, and play counts directly between your own devices over local Wi-Fi (VPN off) using Noise protocol encryption (`Curve25519` / `ChaCha20-Poly1305`) after QR pairing, with review and undo.
- **Google Cast & UPnP/DLNA casting:** Discovers speakers on your local Wi-Fi. When casting YouTube songs, the phone relays public audio to the speaker over a receiver-only LAN address.
- **Scrobbling (optional):** Sends play history to **Last.fm** (`ws.audioscrobbler.com`), **Libre.fm** (`libre.fm`), or **ListenBrainz** (`api.listenbrainz.org`) only if you connect them.
- **Squig.link AutoEQ (user-triggered):** Downloads headphone frequency-response curves from `squig.link`.
- **Smart Lyric Sync Models (user-triggered):** Downloads optional AI transcription models from `huggingface.co`.
- **MixxIt! Vocal Clearing (optional, off by default):** Downloads a model from the HTTPS address you enter, and once the ONNX Runtime library that runs it from `repo1.maven.org` (Maven Central). If the model was saved by an older app version, the library downloads on unmetered Wi-Fi when a song next needs it. No information about you or your music is sent.
- **Update Checker:** Reads the release list on `api.github.com` and, when you tap Update, downloads the APK from GitHub.
- **Self-Hosted / LAN / Web Modules (user-configured):** Connects directly to Subsonic/Navidrome/Jellyfin, SMB/NFS/WebDAV, UPnP/DLNA, or web modules you explicitly add (with strict response-size caps).

---

## 4. Data Deletion & Control

You can disconnect any optional integration, clear caches, clear the Playback & Crash Log, reset or disable diagnostics, forget paired devices in **My devices**, or uninstall Dazz It! at any time to remove all local app data. Note that Android `allowBackup` is enabled for non-sensitive preferences, while encrypted credential files, `dazzit_recorder.xml`, `last_playback_diagnostics.txt`, `profile-keys-v1`, and `dazzit_settings.preferences_pb` are excluded from backup.

---

## 5. Contact

Questions or privacy requests? Contact **androidoreo8** at **jjjbal123@gmail.com** or open an issue at https://github.com/androidoreo8/Dazz-It-/issues.
