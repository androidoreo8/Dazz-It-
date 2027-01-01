# Device sync plan

Status updated 2 Jan 2027. Stage 1 is built: Settings, Advanced, Backup and restore, My devices. Not yet tried between two phones. Stage 2 is files, USB comes last.

## Stage 1 as built

Shared: likes, star ratings, custom playlists, Home pins, pinned artists, play counts and a short list of settings (`portable` in `rust-core/src/sync/model.rs`). Never shared: sign-ins, addresses, file locations, online song IDs, layouts, output, equalizer, queue, audio files.

**No work during playback.** Starting a sync compares this device's facts with the facts saved after the last sync (`update.rs`) and adds only the differences to the journal. Two devices that changed the same rating or setting keep the one synced last. Settings are not shared at the first meeting, only changes made after it.

**Counts.** What each device had before its first sync is a floor and the higher number wins, because both may come from one backup. Everything after that is one running count per device, added together. Later entries replace earlier ones, so the journal does not grow with listening. Limits: 8 MiB, 65,536 changes.

**Songs** match by artist, title and album within two seconds, or by equal tags. A song missing here keeps its place in the shared profile and appears once its file does. Retagging a file makes it a new song for sync. Odd titles are blanked and skipped, never fatal.

**Playlists** keep the same entry IDs, so edits on two devices join. Identical playlists restored on two devices from one backup become one.

**Applying.** The plan (`ProfilePlan.kt`) holds only differences. It is saved with its undo before anything is written, every step can run twice, and an interrupted one finishes at the next start. Undo restores what the last sync replaced, keeps what was played since, and gives the journal a new writer ID.

**Connection.** Both devices keep My devices open and press Sync now. Discovery gives a route, never trust. A QR code carries the public key and a one-time secret, both people compare a code, and each device remembers the other's key. [Noise](https://noiseprotocol.org/noise.html) XKpsk0 pairs and KK syncs, through [snow](https://docs.rs/crate/snow/0.10.3) with its pure Rust resolver. The crate has had no formal audit. Android wraps the keys with Keystore AES-GCM in storage that backups skip. The two-minute limit covers connecting and transfer, not the review. A VPN has to be off.

### To check on two devices

Expired and reused codes, a refused comparison, leaving the app during transfer, syncing twice, missing songs, a restored backup, undo, forget, and that layouts, output, accounts and files never change.

## Original design study

**Platform-neutral base.** Put sync in new `rust-core/src/sync/` behind `api.rs`: versioned envelope (`formatVersion: 1`, canonical JSON/CBOR, unknown fields kept), migrations, IDs, merge rules, pairing, TLS/HTTP, resume journal. Platforms provide discovery, keystore signing, file pickers/storage and UI.

**1. Reuse vs unsafe (verified).**
Reuse: backup envelope and guards (`BackupBundleCodec.kt:66-84,111-160,195-215`); atomic playlist save (`PlaylistRepository.kt:57-89`); mDNS/MulticastLock (`Bpa1ReceiverServer.kt:868-906`); portable-pref deny-list (`BackupPreferences.kt:8-32`), changed to an allow-list; session dedupe idea (`BackupMerges.kt:31-56`).
Unsafe: all networking is plaintext and attacker-open: TCP (`DacItReceiver.kt:74-96`, `WidditHub.kt:136-162`), UDP audio (`Datagrams.kt:79-89`); 6-digit BPA1 token travels in the QR URI and Hello (`Bpa1Protocol.kt:40-54`); AOA accepts an empty token (`Bpa1ReceiverServer.kt:655`); Widdit HMAC uses the raw password as key, accepts empty password, tickets only bind IP (`WidditHub.kt:21-28`, `QuickLan.kt:13-32`). `link.rs/remote.rs/byos.rs` are Opus/PCM/playlist code, not networking; BYOS accepts query tokens (`byos.rs:102`). Restore overwrites prefs (`BackupPreferences.kt:66-76`), unions likes/pins (`BackupActions.kt:170-171`, `StanShelfStore.kt:69-73`, `SpeedDial.kt:43-52`), adds playlists by name+tracks (`BackupMerges.kt:7-23`), takes max stats—not additive (`BackupMerges.kt:37-51`). Track id is the device URI (`LibraryScanner.kt:528`). No local-network permission yet; target 36 (`AndroidManifest.xml:20-40`, `BRIEF.md:64`).

**2. Data model (Rust-owned).**
- Identity: `recording_id` from embedded MusicBrainz/AcoustID, else acoustic fingerprint+duration (matches FLAC/MP3/WAV/ALAC of one recording); normalized tags are only a probable fallback. URIs/paths stay local. Playlists, likes, stats use `recording_id`. Migrate old URI ids by lookup; unmatched stay unmatched.
- Stats: append-only play events keyed by `(device_id, event_id)`, storing device-local date/hour/timezone, duration, track. Union on sync; totals sum distinct events. Idempotent on re-sync/restore; replaced device gets a new `device_id`. Compact old events into per-device daily rollups with high-water marks. Existing totals become one frozen legacy baseline; old playLog is display-only. Pre-migration backups lack origin ID: import once with confirmation.
- Likes/pins/playlists: tombstoned sets/ordered lists keyed by stable IDs (recording, normalized artist, playlist UUID). Ops carry hybrid-logical-clock (HLC) stamps + device tiebreak, so wrong clocks don't reorder causality. Removes win over seen items and never resurrect; concurrent adds survive. Playlist items have unique IDs; rename/reorder LWW; removals tombstoned.
- Settings: per-key LWW register, HLC-stamped. Shared: themes, EQ profiles, portable prefs. Per device: output/DAC/USB, EQ bindings, folders/URIs/index, queue/position, volume, caches, permissions, device name. Never sync: sign-ins, cookies, tokens, server configs, URLs, YouTube/cache.
- Migration: transactional, one-time; schema 1/2 backups still readable; new exports v3.

**3. Security.** TLS 1.3 (`rustls`, Apache-2.0/ISC/MIT) + HTTP/1.1 Range for resumable sync. Per-device ECDSA P-256 key in platform keystore (Android Keystore, iOS Keychain/Secure Enclave, Windows CNG, Linux Secret Service); mutual cert pinning. Short code uses SPAKE2 (`spake2`, Apache-2.0/MIT), no offline guessing; QR carries cert fingerprint + one-time 256-bit secret. Two-minute expiry, one use, rate limit, explicit confirm. Relayed records signed by origin key. Forget deletes pin/state locally and propagates revocation; peers reject that cert. No server means no remote wipe; lost-device revocation waits for remaining devices to sync; synced files stay.

**4. Platform facts (official docs).**
- Android 12–15: LAN open with INTERNET. Android 16: opt-in LNP via NEARBY_WIFI_DEVICES. Android 17/API 37: mandatory `ACCESS_LOCAL_NETWORK` runtime permission (NEARBY_DEVICES group) or NsdManager picker; target 36 keeps implicit access, don't declare yet ([local network](https://developer.android.com/privacy-and-security/local-network-permission), [Android 17](https://developer.android.com/about/versions/17/behavior-changes-17)).
- Discovery: NsdManager mDNS `_dazzit-sync._tcp.` + MulticastLock, UDP broadcast fallback. iOS: `NSLocalNetworkUsageDescription` + `NSBonjourServices`; custom broadcast needs Apple multicast entitlement ([TN3179](https://developer.apple.com/documentation/technotes/tn3179-understanding-local-network-privacy)).
- Background: Doze cuts network. Use `connectedDevice` FGS for device sync (prereqs already declared: CHANGE_WIFI_MULTICAST_STATE, BLUETOOTH_CONNECT, FOREGROUND_SERVICE_CONNECTED_DEVICE) or `dataSync` (6h/24h, not from BOOT_COMPLETED) ([types](https://developer.android.com/develop/background-work/services/fgs/service-types), [timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout), [Doze](https://developer.android.com/training/monitoring-device-state/doze-standby)).
- Scoped storage: write new songs to app-owned MediaStore or SAF folder; editing others' audio needs RecoverableSecurityException or `MediaStore.createWriteRequest()` (≤2000 URIs on 16+) ([shared media](https://developer.android.com/training/data-storage/shared/media)).
- USB: AOA needs one host implementing AOA control requests (accessory uses UsbManager); else USB tethering/Ethernet gives TCP and reuses the protocol ([AOA](https://source.android.com/docs/core/interaction/accessories/protocol)).
- iOS: background URLSession is HTTP(S)-only; custom sockets stop when suspended; file access is picker/scoped. Hence HTTP-over-TLS and foreground stage-1 sync ([background downloads](https://developer.apple.com/documentation/foundation/downloading-files-in-the-background)).

**5. Stage 2 rules.** User picks playlists/albums/artists or missing songs; never mirror whole library; local files only. Check free space + margin before start and each file. Chunk to `.part` with journal; resume only if source size/mtime/quick-hash unchanged; verify chunk + whole-file BLAKE3/SHA-256 before atomic move. Never remote-delete or overwrite; only explicit local removal. Tag edits are field patches; if both changed one field since base, show both and ask. Wording: "Copy from your library", "Send to my device", "Your files, your devices"; never "share music".

**6. Slices (effort), tests, risks.**
1. Rust schema/IDs/HLC/merge + v3 codec, legacy migration (M): property tests (idempotent, commutative), schema 1/2 restore.
2. Recording identity/fingerprint (L): cross-format match, path move stable.
3. Pairing + TLS channel + Android discovery/permission/keystore (L): Rust integration tests, two-device run.
4. Stage 1 sync + conflicts (M): 3 devices, offline, skewed clocks, repeated sync.
5. Stage 2 select/space/resume/hash/SAF (L): kill/reboot resume, low space, bad hash.
6. Tag/lyrics/cover patches (M); USB AOA transport last (L).

Top risks: fingerprinting weak DAPs; Android 17 permission/Play declaration; OEM background kills; iOS background limits; legacy-backup double counting. Assumed: Surfans USB host, OEM FGS behavior, fingerprint speed.

UI: add "My devices" row beside "Backup and restore" (`BackupAndUpdaterCards.kt:424`) using existing `HigListRow`/`HigSheet`: Pair (QR/code) → device card (Profile, Files, Sync now, Forget) → Files sheet (missing list, size, free space, progress, conflicts).
