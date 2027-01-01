# Privacy Policy — Dazz It!

**Last updated:** December 29, 2026<br>
**Developer:** androidoreo8  
**Contact:** jjjbal123@gmail.com  
**Source & Issue Tracker:** https://github.com/androidoreo8/Dazz-It-

Dazz It! is a local-first, audiophile Android music player built with **no ads, no Firebase Analytics, no Crashlytics, and no Sentry**.

---

## 1. Information That Stays on Your Device

Dazz It! plays your local music without an account. The following data is stored **only on your device**:

- **Local Library Index & Playlists** (`library_index.json`, `custom_playlists.json`, listening stats, EQ presets, and UI themes).
- **Local Canvas Attachments** (`dazzit_local_canvas`) pointing to `.mp4`/`.gif` files you choose.
- **On-Device Playback & Crash Log** (`last_playback_diagnostics.txt`) capturing local playback interruptions and crashes; viewable, copyable, and clearable anytime under **Settings → Advanced & Diagnostics**.
- **Optional Credentials** (stored using Android Hardware Keystore encryption via `EncryptedSharedPreferences`, and explicitly **excluded** from Android cloud backup and device transfer):
  - YouTube Music session cookies (`innertube_cookie_secure.xml`)
  - Spotify session cookie/tokens (`spotify_session_secure.xml`)
  - Muzo Connect OAuth key (`muzo_connect_secure.xml`)
  - Discord OAuth token (`dazzit_discord_secure.xml`)
  - Scrobbling tokens/secrets (`dazzit_scrobble_secrets.xml`)
  - Music server and network share sign-ins (`dazzit_servers_secure.xml`). If a device has no working Keystore, they are kept in the app's private storage (`dazzit_servers_private.xml`), which backups also skip.

---

## 2. Permissions Used

| Permission | Purpose |
|---|---|
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` (API ≤ 32) | Scan and play local music files on your device. |
| `POST_NOTIFICATIONS` | Display media playback notification and lock screen controls. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keep audio playing reliably in the background and during USB DAC / receiver streaming. |
| `BLUETOOTH` / `BLUETOOTH_CONNECT` | Discover and stream to paired Bluetooth devices in DAC It! mode. |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Online features: lyrics, artwork, streaming, Discord, Trip Playlists, the update check and Widdit. The **Local** home feed keeps the app offline. |
| `RECORD_AUDIO` | Asked only when you start the speaker or room measurement. The sound is analysed on the device and is not saved or sent. |
| `REQUEST_INSTALL_PACKAGES` | Lets you install an app update you chose to download. |
| `CHANGE_WIFI_MULTICAST_STATE` | Local LAN device discovery (mDNS/NSD & UPnP/DLNA). |
| `WAKE_LOCK` | Prevent CPU sleep during active audio playback. |

Dazz It! **does not** request camera access, contacts, precise GPS location, or notification-listener access.

---

## 3. Optional Third-Party Services & Network Requests

**On from the start.** Two features contact external services without a further question until you turn them off or set the home feed to **Local**:

- **Update check.** When the app opens, it asks `api.github.com` for the newest Dazz It! release. No information about you or your music is sent. Updates are only downloaded when you tap Update.
- **Lyrics, artwork and song details.** The title, artist, album and length of a song are sent to the lookup services listed below when something is missing. Turn off **Auto Online Art & Tags** and the lyric sources in Settings to stop this.

Everything else only contacts external services when you enable or use it:

- **Discord Social SDK / OAuth2 (optional):** Connects locally to the official Discord app (`com.discord/.socialrpc.DiscordRpcService`) to show Rich Presence. When a track has no HTTP(S) cover URL, Dazz It! sends the track **title and artist** to the public **Apple iTunes Search API** (`itunes.apple.com`) solely to fetch an album cover URL for Discord display.
- **YouTube Music (when you use the online feeds or play an online song):** Searches, song IDs and the temporary guest ID YouTube gives the app go to YouTube and Google's media servers, which also see your IP address. Song links are first requested as a guest, without your account. If you sign in, your session is sent only to `music.youtube.com`. The optional **YouTube add-on** is a separate app; it receives the song ID and never your account.
- **Lyric translation (optional, off by default).** Google ML Kit detects the language and translates lyrics on the device. Translation models download over Wi-Fi. The SDK may send device and app information, installation identifiers, diagnostics and usage metrics to Google. See [Google ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).
- **Japanese dictionary (for romanized lyrics):** The first time Japanese lyrics need it, Dazz It! downloads a 13 MB dictionary once from **Maven Central** (`repo1.maven.org`), by itself only on unmetered Wi-Fi, or when you tap Download. Nothing about you or your music is sent, the file is checked before use, and the **Local** home feed blocks the download.
- **Metadata & Lyrics Lookup:** Queries public APIs such as `lrclib.net`, `karalyr.com`, `music.163.com`, `api.lyrics.ovh`, `lyrics.kugou.com`, `c.y.qq.com`, `itunes.apple.com`, `musicbrainz.org`, and `coverartarchive.org` (or a custom lyrics URL you configure).
- **Trip Playlists (user-triggered):** Sends the Origin/Destination text you type to **OpenStreetMap Nominatim** (`nominatim.openstreetmap.org`) and driving coordinates to **OSRM** (`router.project-osrm.org`) to estimate travel duration. An offline manual-minutes slider is always available.
- **YouTube Music / Spotify (optional):** Uses your own sign-in inside a WebView solely to access your playlists/liked tracks/streams/Canvas.
- **Widdit Cloud Sync (optional):** Uses Google Sign-In (`CredentialManager`) + Firebase Auth / Firestore strictly for syncing Widdit rooms.
- **Scrobbling (optional):** Sends play history to **Last.fm**, **Libre.fm**, or **ListenBrainz** only if you connect them.
- **Squig.link AutoEQ (user-triggered):** Downloads headphone frequency-response curves from `squig.link`.
- **Smart Lyric Sync Models (user-triggered):** Downloads optional AI transcription models from `huggingface.co`.
- **MixxIt! Vocal Clearing (optional, off by default):** Downloads a model from the HTTPS address you enter, and once the ONNX Runtime library that runs it from `repo1.maven.org` (Maven Central). If the model was saved by an older app version, the library downloads on unmetered Wi-Fi when a song next needs it. No information about you or your music is sent.
- **Update Checker:** Reads the release list on `api.github.com` and, when you tap Update, downloads the APK from GitHub.
- **Self-Hosted / LAN / Addons (user-configured):** Connects directly to Subsonic/Navidrome, SMB/NFS/WebDAV, UPnP/DLNA, or web modules you explicitly add.

---

## 4. Data Deletion & Control

You can disconnect any optional integration, clear caches, clear the Playback & Crash Log, or uninstall Dazz It! at any time to remove all local app data. Note that Android `allowBackup` is enabled for non-sensitive preferences, while all encrypted credential files are excluded from backup.

---

## 5. Contact

Questions or privacy requests? Contact **androidoreo8** at **jjjbal123@gmail.com** or open an issue at https://github.com/androidoreo8/Dazz-It-/issues.
