# Sending a local file

The player owns the source. No system capture, notification access, or sender mute is involved. Only send files you have permission to stream. The transport is unencrypted. Use a trusted network and never log pairing URIs.

## Gemini integration

- LAN uses DazzitViewModel.sendLocalTrack(track, pairingUri, queue) with the URI displayed by the receiver.
- USB uses Bpa1UsbHost.enterAccessoryMode(manager, selectedPhone) on an IO thread with permission for the explicitly chosen Android peer. Never run it on a DAC. After re-enumeration request permission again, attach on the receiver and call sendLocalTrackUsb(track, accessoryDevice, token, queue).
- Both methods return whether the job was started. stopStreamSender() closes the session. Errors and completion use transientStatus. The source stops local playback at handoff. BPA1 resumes near the current position by decoding and skipping whole frames. Seeks reopen the file and may take time. The route stays selected after EOF, so later track taps still use the receiver. Continue queue defaults on and uses the player’s queue logic. Unsupported sources require an explicit disconnect. Stop or Disconnect ends routing. Mid-track network errors require manual reconnection. The DACIt compatibility option remains a separate one-track mode.
- Open Stream Receiver, leave the receiver toggle off on the sender and tap Send with a local track. Real playback and long-run transport tests are pending. Do not infer bit-perfect output from transport alone.

## Wire contract

The BPA1 v1 header and existing control types are unchanged. Capability 0x04 opts in to a BufferReport after TrackStart and after each accepted frame, replacing periodic reports. New LAN peers negotiate 0x08 to send up to eight packets ahead. Unconfirmed payload bytes are subtracted from the latest freeBytes. Pause, stop and end drain the pending reports first. USB and older receivers remain at one packet per report. The receiver delays credit above its target. The sender waits for the last credit before TrackEnd, so control cannot race ahead of audio. The receiver echoes TrackEnd after the output worker finishes. This confirms software drain only. A peer missing this capability is rejected by the new sender. Legacy senders retain their original telemetry.

Legacy one-packet pacing can limit throughput on high latency networks and at high rates. Test short clips, long tracks, loss of connection, and receiver output format separately.

## Attribution

Adapted from the owner's DACIt v6 archive, dev/dapdac/UsbLink.kt (AOA setup), DacItEngine.kt and SenderService.kt (pull-based PCM source design). Dazz It uses its own Rust decoder, UniFFI and BPA1 transport. DACIt's existing wire protocol is different. The optional outbound DAC1 mode follows SenderService and ReceiverMixer (TCP 7345, big-endian 16-byte header, packed stereo 16/24-bit PCM). It has no pairing or receiver acknowledgements. Select a trusted private address. It does not implement reverse DACIt input, USB mux or the DACIt command channel.
