# DACIt playback bridge

Adapted with the owner's permission from [androidoreo8/DACIt v6](https://github.com/androidoreo8/DACIt/tree/fc05b163192ff3850a0d8cc939d29f349ba131a5). ControlEnvelope, command codes, UDP output and the framed multiplexer derive from DACIt. The bridge uses Dazz It's Rust local decoder, receiver buffer and output policy. Existing MIT notices remain in force.

Use Stream on both devices. Tap Receive on the speaker device. On the source, tap Send and choose the receiver. Start playback whenever ready. The connection survives the end of the queue. Disconnect to restore local output. This applies to Dazz It sessions on Wi-Fi, USB and paired Bluetooth. Legacy modes still need a file. Both devices need this build. Connection settings hold BPA1 pairing, USB, Bluetooth, UDP, original DACIt and manual IP entry. Quick Wi-Fi uses TCP 7345 and UDP discovery on 7346. Discovery issues short-lived single-use tickets for private IPv4 peers. Anyone on the trusted LAN can request one while visible. Traffic is unencrypted. One sender connects per receiver activation. TCP playback uses a bounded window of about 167 ms beyond the receiver queue. The slowest receiver limits the group. Group output has no sample synchronization.

For USB use Set up on the host phone, grant access, refresh both sides, start Receive USB on the accessory and send from the host. For Bluetooth pair first in Android settings and choose each other under Paired devices. Uncompressed Bluetooth can exceed available bandwidth. Original DACIt compatibility uses single-track USB and Bluetooth PCM. Leave it off between Dazz It devices. TCP, USB and Bluetooth then use DZS1 framing, with ordered format changes, metadata, skip versus drain boundaries and reverse seek requests in milliseconds. Bluetooth uses stereo IMA ADPCM, limited to 48 kHz with integer decimation for high rates. It is always lossy. TCP and USB carry native local stereo 16/24-bit WAV, FLAC and ALAC unchanged. Other player tracks use decoded PCM, including prepared network sources and DSD converted to PCM. The receiver applies its own processing. App navigation sounds, voice prompts and other apps are outside the playback route. Enable Receive via direct USB only on the receiver for a fail-closed path to a connected USB DAC. Disable processing first. Verify output rate and fidelity on hardware. UDP is best effort and cannot establish integrity.

BPA1 remains useful for token pairing and receiver pacing. Both implementations use the same decoder, ring and output. The ordinary Dazz It controls apply during an active session. The optional original protocol does not support absolute remote scrubbing. Select integer PCM for external DACIt. No system capture, automatic hotspot provisioning or system media controls. Hardware tests pending.

### Widdit Offline

Open Widdit → Offline on all devices. The host displays a code. Each guest enters it and taps Join. Select the guests on the host and tap Start room. Start a local track. Only the host controls playback until Allow guest control is enabled. Mute host affects only the local monitor. End the room before changing membership. A lost peer can end the group.

The code filters discovery, not authentication. The LAN can see it and PCM is unencrypted. The host sends one common stereo PCM format and monitors through Android's system path. Receivers buffer independently, so this is not sample-locked multiroom playback.

### Stream

Use matching builds for Opus. Auto sends PCM except over Bluetooth, where it selects Opus. The OBS preset sends 48 kHz PCM. Select PC / OBS and TCP on a private network or USB tether. For Android → Windows start PC Receiver first. For Windows → Android start Receive on Android first. The PC receiver can route to an installed virtual cable for OBS.

Automatic rate selection preserves the source when supported and uses reported common rates otherwise. Missing capability reports cannot prove hardware support. Strict USB and HAL require compatible hardware and no active DSP. Public direct playback support is advisory. Wi-Fi performance requests are subject to OS and background restrictions.
