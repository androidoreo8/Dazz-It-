# DACIt playback bridge

Adapted with the owner's permission from [androidoreo8/DACIt v6](https://github.com/androidoreo8/DACIt/tree/fc05b163192ff3850a0d8cc939d29f349ba131a5). ControlEnvelope, command codes, UDP output and the framed multiplexer derive from DACIt. The bridge uses Dazz It's Rust local decoder, receiver buffer and output policy. Existing MIT notices remain in force.

Open **Settings → Audio → DAC It!** (or the **Output & Widdit** sheet) on both devices. Tap Receive on the speaker device. On the source, tap Send and choose the receiver. Start playback whenever ready. The connection survives the end of the queue. Disconnect to restore local output. This applies to Dazz It sessions on Wi-Fi, USB and paired Bluetooth. Legacy modes still need a file. Both devices need matching builds. Connection settings hold BPA1 pairing, USB, Bluetooth, UDP, original DACIt and manual IP entry. Quick Wi-Fi uses TCP 7345 and UDP discovery on 7346. Discovery issues short-lived single-use tickets for private IPv4 peers. Anyone on the trusted LAN can request one while visible. Traffic is unencrypted. One sender connects per receiver activation. TCP playback uses a bounded window of about 167 ms beyond the receiver queue. The slowest receiver limits the group. Group output has no sample synchronization.

For USB use Set up on the host phone, grant access, refresh both sides, start Receive USB on the accessory and send from the host. For Bluetooth pair first in Android settings and choose each other under Paired devices. Uncompressed Bluetooth can exceed available bandwidth. Original DACIt compatibility uses single-track USB and Bluetooth PCM. Leave it off between Dazz It devices. TCP, USB and Bluetooth then use DZS1 framing, with ordered format changes, metadata, skip versus drain boundaries and reverse seek requests in milliseconds. Bluetooth uses stereo IMA ADPCM, limited to 48 kHz with integer decimation for high rates. It is always lossy. TCP and USB carry native local stereo 16/24-bit WAV, FLAC and ALAC unchanged. Other player tracks use decoded PCM, including prepared network sources and DSD converted to PCM. The receiver applies its own processing. App navigation sounds, voice prompts and other apps are outside the playback route. Enable Receive via direct USB only on the receiver for a fail-closed path to a connected USB DAC. Disable processing first. Verify output rate and fidelity on hardware. UDP is best effort and cannot establish integrity.

BPA1 remains useful for token pairing and receiver pacing. Both implementations use the same decoder, ring and output. The ordinary Dazz It controls apply during an active session. The optional original protocol does not support absolute remote scrubbing. Select integer PCM for external DACIt. No system capture, automatic hotspot provisioning or system media controls. Hardware tests with v3.0.0 are still pending.

### Widdit Offline (Nearby)

Open Widdit → Offline on all devices. The host displays a code. Each guest enters it and taps Join. Select the guests on the host and tap Start room. Start a local track. Only the host controls playback until Allow guest control is enabled. Mute host affects only the local monitor. End the room before changing membership. A lost peer can end the group.

In v3.0.0, offline guests and the host monitor start and refill at a **400 ms** buffer (up from 50 ms) to cut short gaps on Wi-Fi. Both devices need v3.0.0 for matching timing; a beta 2 peer can still join but plays slightly ahead.

The code filters discovery, not authentication. The LAN can see it and PCM is unencrypted. The host sends one common stereo PCM format and monitors through Android's system path. Receivers buffer independently, so this is not sample-locked multiroom playback.

### Stream

Use matching builds for Opus. Auto sends PCM except over Bluetooth, where it selects Opus. The OBS preset sends 48 kHz PCM. Select PC / OBS and TCP on a private network or USB tether. For Android → Windows start PC Receiver first. For Windows → Android start Receive on Android first. The PC receiver can route to an installed virtual cable for OBS. **Note:** dedicated PC pairing is not in v3.0.0 (being worked on).

Automatic rate selection preserves the source when supported and uses reported common rates otherwise. Missing capability reports cannot prove hardware support. Strict USB and HAL require compatible hardware and no active DSP. Public direct playback support is advisory. Wi-Fi performance requests are subject to OS and background restrictions.

### Verify a device

This checks one device identity on Android 13+ using network-scoped Wi-Fi discovery. It grants no playback access and does not secure or start any existing audio stream. Bluetooth bonds, BPA1 tokens and saved stream destinations are separate.

1. Open **Settings → Audio → DAC It! → Connection settings → Verify a device** on two devices on the same private Wi-Fi.
2. On each device, scan the other screen with the system camera or type its full fingerprint. Compare both values directly. Never use a fingerprint sent by a stranger.
3. Tap Host on one device, then Join on the other. Keep both screens open. Check for success on **both** devices. Each connection closes after verification.
4. To check a saved device again, repeat Host and Join. To replace it or recover from one-sided pairing, forget the saved device on both screens and start again. Forget removes only local trust.

Each installation uses a dedicated Android Keystore P-256 key. The QR contains only the full SHA-256 fingerprint of its encoded public key and a format prefix. Each side pins its peer before starting mutual TLS 1.3. One attempt uses a fresh TLS context and a single connection with fixed role and mode acknowledgements. No commands are supported. Private keys stay in Keystore. The local device and peer pins are stored together outside Android backup.

The host advertises a generic DNS-SD service on the current Wi-Fi for at most one minute and accepts one connection on TCP 17349. Discovery uses the first service and cannot authenticate a device. Other hosts or LAN interference can interrupt pairing. Cancel, leaving the panel or pausing the activity ends the attempt. Attempts are spaced at least five seconds apart. No startup listener, automatic reconnect, VPN, cellular, IPv6-only, Bluetooth or cleartext fallback. Existing manual streams remain unencrypted.

### Control authorization (test only)

The pairing screen still grants identity verification only. No user control session, player command handler or background listener is enabled. The test harness uses connected loopback sockets and synthetic identities.

A new session requires a saved peer, fresh mutual TLS and complementary role decisions. Host and Join describe the network connection independently of who can control playback. Consent expires after one minute and cannot survive a new connection. Revocation closes the socket and invalidates the message policy. Pairing acknowledgements cannot be used as control messages.

Only Pause and Resume requests can go to the player role. Only Playing, Paused and Idle state can come back. The receiving side checks its session identifier and the next sequence number. Each direction accepts up to four signals per second. A wrong role, invalid frame, replay or rate violation ends the session. No filenames, track identifiers, text commands, queue operations or audio are exchanged.

For native loopback tests, run ControlGrantTest with the generated bindings and JVM property `uniffi.component.dazzit_core.libraryOverride` set to the matching host library path. Three tests require that host library and skip on an Android-only JVM test host. Rust policy tests run under `scripts/check.sh`.
