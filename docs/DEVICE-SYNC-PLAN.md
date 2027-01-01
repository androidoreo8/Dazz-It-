# Device sync plan

Status updated 2 Jan 2027. Stage 1 foundations are in source and hidden from the app. One profile across the listener's own devices, with no server or account. Stage 1 is the profile, stage 2 is files, USB comes last. Drafted by DeepSeek V4.1 Flash Free; not reviewed line by line.

The original design study follows the implementation handoff. The owner narrowed stage 1 to profile sync with metadata matching, no files, no USB and no layout or output changes.

## Stage 1 implementation handoff

The profile code has no production caller yet. It lives in `rust-core/src/sync/` with UniFFI exports in `api.rs` and Android adapters in `app/src/main/java/app/dazzit/player/sync/`. No builds, tests or device checks were run for this slice.

### Data and recovery

- Call `ProfileJournal.seed` once on IO with a pre-sync snapshot and a stable library list. Android supplies tag facts and array indices. Never put a URI, source ID, credential, QR payload, or key in a journal. The exact preference allow-list is in `model.rs`. Unsupported settings stay local.
- V1 is a JSON object with `formatVersion` equal to 1 and `changes` keyed by a 16-digit hexadecimal logical tick, a hyphen and a 32-digit random writer ID. Each edit after merge advances past all observed ticks. Time of day is only a listening statistic. Unknown safe fields survive relay. Conflicting immutable IDs, conflicting opaque extensions, unsupported operations, invalid references, duplicate keys and over-limit data reject the whole candidate.
- A journal is capped at 4 MiB, 32,768 changes, 12 nesting levels and 240,000 structural units. Keys are capped at 96 UTF-8 bytes and strings at 512. These limits can exclude large libraries. There is no automatic pruning. Add compaction with stable event identities before relying on this for long histories.
- `syncAppend` accepts an array of typed changes. Song, playlist and occurrence references are the IDs of earlier changes. A removal names an observed addition. Remove every observed ID for a like or pin. Clear ratings with zero quarter-stars. Positions sort by position then occurrence ID. The review view exposes missing songs, aliases and removals. Preserve occurrence IDs across edits, including duplicates.
- The existing backup restore works by local ID. The projection reuses the Rust canonical playlist key with the recording matcher?s two-second tolerance, requiring matching album and optional disc and track tags. Unknown performers, missing durations and ambiguous local matches remain unresolved. Do not invent a playable URI for them.
- Legacy lifetime, track, daily and hourly counters merge by maximum. This can undercount independent old history. Each new completed play needs exactly one journal event. Never rebuild these events from the capped playback log or reseed from a combined counter. A future journal backup must preserve event IDs. Independent imports of the same old playlist can still produce two lists.
- `ProfileWifi.sync` exchanges journals and asks for review of the two projected views before saving. A single AtomicFile holds the accepted journal, original undo snapshot and local sync time. Undo is local, rotates the writer ID and retains the previous journal for recovery. Another sync can bring back remote changes. This transaction does not cover the existing app repositories.

### Pairing and transport

- Only run `ProfileWifi` with a resumed lifecycle. Discovery follows the existing Wi-Fi proof and multicast-lock pattern with `_dazzit-sync._tcp.`. One host advertises at a time. The first matching service is a routing hint. Private IPv4 Wi-Fi is required.
- QR carries the host public key and a fresh 256-bit secret. Keep it in the foreground only. The host consumes the offer on the first connection. The session limit is two minutes and the in-process pairing cooldown is five seconds. Both users compare the handshake code and approve. Each side must receive encrypted confirmation before remembering a pin.
- The [Noise patterns](https://noiseprotocol.org/noise.html) are XKpsk0 for pairing and KK for a new pinned session. The selected [snow](https://docs.rs/crate/snow/0.10.3) features use the pure Rust resolver with X25519, ChaChaPoly, SHA-256 and [OS randomness](https://docs.rs/getrandom/0.4.4/getrandom/). No native crypto provider is enabled. The crate README states it has no formal audit. Android wraps the local key and peer pins using [Keystore AES-GCM](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec) in no-backup storage. Forget removes local trust. There is no remote wipe, signed origin history or propagated revocation. Each directly paired device is trusted for the journal it supplies.
- Each TCP frame has a big-endian 16-bit length. Handshake frames are limited to 256 bytes. A profile transfer starts with an encrypted 32-bit byte count followed by authenticated chunks of at most 16 KiB. An interruption requires a new pinned exchange. There is no background service.

### Before showing My devices

Wire ongoing local edits and completed plays to the journal. Add a recoverable transaction for applying reviewed changes to the existing preference, playlist, rating, pin and history stores. Preserve event identities across backup restore. Then add the QR display and scanner, confirmation, review, device cards, per-peer time, Forget and Undo in both shells. Keep playback independent.

Verify formatting, lock resolution, Clippy, Rust and Android tests, generated and fallback bindings and both ARM APKs in CI. Ask for an independent security review. On two phones on the same Wi-Fi, check expired and reused offers, denied approvals, swapped keys, pause during transfer, repeated sync, clock skew, missing songs, backup replay, rollback and Forget. Check that local layouts, output, accounts and audio files never change.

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
