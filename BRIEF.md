# Dazzit: Project Brief V3.4

*Canonical design document, December 2026. Merges V1 (DeepSeek), V2 (Gemini), V3 (Claude) and V3.2 (Gemini), plus the DSP/DSD additions in V3.4. Every AI or human session starts by reading this file and `STATUS.md`. If you change a decision, change it here in the same commit.*

## 1. What this is

A native Android music player whose core promise is **bit-perfect lossless local playback**. Around that core:

- **YouTube Music** as a catalog-expansion source. Lossy, never labeled bit-perfect.
- **Player-to-player bit-perfect streaming** between two instances of this app (USB cable or local network).
- **Three selectable library UI themes** over one shared data layer.

The audio engine, streaming protocol, library scanner and YouTube client are written in **Rust**. Everything that touches an Android framework API is **Kotlin**. **UniFFI** connects them.

## 2. Core principles

1. **Bit-perfect means lossless local files (FLAC, WAV, ALAC) and native peer PCM only.** Nothing lossy (MP3, AAC, OGG, Opus, YouTube Music), nothing mixed, nothing resampled or volume-scaled in software ever carries the "Bit-Perfect" label.
2. **Fidelity truth model.** Whether Android actually granted bit-perfect output is a framework fact only Kotlin can observe. Kotlin reports **facts** through `report_output_facts`. Rust **decides** in `fidelity.rs` and emits `OutputStatus`. The UI shows the status read-only and can never set it. Missing or `Assumed` facts degrade the label, never raise it.
3. **The Rust engine owns the audio path.** Decode (Symphonia), output, sample-rate negotiation, gapless buffering, streaming, the YouTube client and library scanning live in Rust. The honest benefit is deterministic memory behavior with no GC pauses, which prevents buffer underruns. It does not reduce DAC clock jitter, which is a hardware matter. Do not claim otherwise in docs or UI.
4. **Kotlin owns every Android framework API.** `UsbManager`, AOA transport, Wi-Fi Direct, hotspot and QR, `MediaSession`, foreground service, notification, media buttons, permission flows, and `AudioManager` mixer-attribute queries.
5. **UniFFI is the boundary.** Defined in Rust first (`rust-core/src/api.rs`); Kotlin is generated from it. No hand-written JNI.
6. **Prove risk first.** Bit-perfect output on real hardware, USB UAC2 and Opus/YouTube extraction are validated in thin spikes before UI work.

## 3. Output strategy: three tiers

- **Tier A, Android system bit-perfect (optional, device-dependent).** *Probe result: not offered on the owner's Lenovo TB321FU with the EPZ TP65, so it is not the default.* On Android 14 (API 34)+, request bit-perfect mixer behavior for supported USB audio devices through `AudioManager.setPreferredMixerAttributes` with `AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT`, used with AAudio (Oboe on the Rust side). Enabled at runtime only when `Build.VERSION.SDK_INT >= 34`. Some OEM builds may not honor it or may omit high sample rates, so Tier A must fail gracefully to Tier C. Verify the exact API surface against current Android docs and on real hardware before building on it.
- **Tier B, direct USB exclusive (P3).** Kotlin opens the device and claims the UAC2 interface, then passes the raw `fileDescriptor` to Rust (`usb_dac.rs`) for USBDEVFS isochronous transfers. SELinux blocks Rust from opening `/dev/bus/usb` itself. Covers API 26 to 33 and devices where Tier A is unavailable. This is a large project of its own (descriptor parsing, clock sources, feedback endpoints, isochronous scheduling, hardware volume).
- **Tier C, managed fallback.** Oboe/AAudio through the normal Android mixer. Always `Processing` (or `Lossy` for lossy sources). Used for speakers, Bluetooth and any device where A and B are unavailable.

The engine picks the highest available tier per output device and reports the result through the observer.

## 3b. DSP chain, DSD and clean-room policy (V3.4)

**Clean-room policy.** Dazzit contains only original code and public specifications. Nothing is decompiled, copied or derived from proprietary apps (including USB Audio Player PRO and Poweramp), their code, assets or presets. Feature ideas may be inspired by what users can see in apps; implementations come from public sources (RBJ Audio EQ Cookbook, the USB Audio Class specs, the DoP specification, AutoEq and Equalizer APO text formats, Android documentation).

**DSP chain (P1.5, engine already started).** Implemented and tested in `rust-core/src/dsp/`:
- Biquad filters (peaking, low/high shelf, low/high pass, notch, band pass), f64 math, f32 audio.
- Parametric EQ preset with preamp and an adjustable 1–64 bands.
- Import and export of AutoEq / Equalizer APO style text (`parse_peq_text`, `export_peq_text`). Poweramp compatibility is a *goal to test* with real exported files, not an assumed fact.
- Combined response for drawing the EQ curve (`peq_response_db`) and a clipping-safe preamp suggestion (`peq_recommended_preamp_db`).
- `Player::set_eq` feeds the fidelity model: an EQ that changes the audio forces `Processing`; a flat or disabled EQ does not.

Graphic EQ uses 1–64 fixed-frequency bands and a separate in-memory preset. Planned on the same engine: bass/treble tone controls (shelves), per-output-device preset auto-switching (Kotlin reports the device, the UI picks the preset), preset library and file import through the Android file picker (Kotlin reads the file, Rust parses the text), a headroom/limiter guard, and TPDF dither when converting float to 16 or 24 bit. Wiring the processor into the real-time output path happens in P1.5, after P1 produces audio.

**DSD (P2.5, after the local player).**
- DSD files (DSF, DFF) played untouched via **DoP**: each 24-bit PCM word carries 16 DSD bits under an alternating marker byte (0x05, 0xFA), so DSD64 travels as 176.4 kHz PCM, DSD128 as 352.8 kHz. This needs a DAC and path that keep the data exact (Tier A or B). Native DSD over USB is a later option.
- PCM-to-DSD conversion with a sigma-delta modulator is an optional, off-by-default feature. It changes the audio, so the label is `Processing`.
- Playing a DSD file untouched can be `BitPerfect` only once `LocalCodec` gains DSD variants and `fidelity.rs` is updated with tests.

**TP65 facts from real descriptors (2026-12).** Interface 2 has four playback alternate settings: 16-bit (2-byte slots), 24-bit (3-byte), 32-bit (4-byte) PCM, and a fourth **raw-data (native DSD) format** in 4-byte slots. Data endpoint 0x07, asynchronous, max packet 776 bytes per microframe; explicit **feedback endpoint** 0x83 (4 bytes). The clock source (ID 1) is host-programmable. **Hardware volume exists on channels 1 and 2** (left, right), not on the master. Sample rates are not in the descriptors; they come from a clock-source control request (next step). The captured bytes live in `rust-core/src/usb/fixtures/tp65.hex` and are used by the parser's tests.

**Confirmed on the owner's hardware (2026-12).**
- Android's audio driver holds the DAC's audio control interface. Control requests to it fail (`-1`) until the app claims the interface (with force, which detaches the driver and silences Android audio to the DAC). After the interface is released the DAC re-enumerates and returns to Android.
- The TP65's clock reports **ten fixed rates: 44.1, 48, 88.2, 96, 176.4, 192, 352.8, 384, 705.6 and 768 kHz.** Android's own list omits 44.1 kHz and everything above 384 kHz, so **native 44.1 kHz (CD) and 705.6/768 kHz playback are only possible through Tier B.** Real answer saved as `rust-core/src/usb/fixtures/tp65_rates.hex`.
- 768 kHz with 4-byte stereo slots needs 776 bytes per microframe, exactly the endpoint's maximum packet size (tested in `usb/pacing.rs`).
- Android's Java USB API does not offer isochronous transfers (to the best of my knowledge), so the streaming layer is written in Rust against Linux `usbdevfs` ioctls on the file descriptor that Kotlin obtains from `UsbDeviceConnection`.

**Bit-exact packing rule (implemented in `usb/pcm.rs`).** Internal PCM is `i32`, MSB-justified. A sample is only ever widened with zero bits or written as-is; it is never rounded, dithered or scaled. The DAC alternate setting is the smallest one whose bit resolution holds the source bits (`usb/format.rs`). Packet sizes come from an exact integer scheduler until the DAC's feedback value arrives (`usb/pacing.rs`).

**Tier B design notes (original).** Two candidate routes, to be compared in a spike: (a) libusb through Rust bindings, wrapping the file descriptor Kotlin obtained from `UsbManager`; (b) direct USBDEVFS ioctls. Either way: parse UAC1/UAC2 descriptors, pick the matching alternate setting per format, handle the clock and feedback endpoint, schedule isochronous transfers from the ring buffer, and expose hardware volume through the feature unit when present. Neither route is verified yet.

## 4. Scope decisions (locked)

- **SDK targets:** `minSdk = 26`, `targetSdk = 35`.
- **Gapless vs. rate switching:** true gapless only between tracks with identical sample rate and bit depth. On any format change the engine enters `RenegotiatingHardware` (transition table below; implemented and tested in `rust-core/src/engine/state.rs`).
- **Streaming sender:** player-to-player only. Sends native-rate little-endian interleaved PCM from the Rust output path to a peer running this app. Never resamples.
- **Streaming receiver:** accepts peer streams into the same Rust output path as local files, reconfiguring output to the stream's native format.
- **USB cable topology:** sender is USB Host, receiver is USB Accessory (AOA). AOA bulk endpoints are a raw byte pipe. AOA native audio is deprecated since Android 8.0 and not used.
- **System audio capture:** dropped permanently.
- **YouTube Music:** metadata and stream extraction are separate (section 8). Lossy, never bit-perfect.
- **Library UIs:** three themes, one data layer: Gemini Compose screens from main (primary UI, retaining the planned Flick library features), Apple Watch-style grid (quick-launcher overlay), JRiver-style (D-pad focus for DAPs).
- **Bring Your Own Source (BYOS):** users add a GitHub repository, manifest or readable HTTPS playlist for additional streaming sources. No default provider. Add-ons are data, never executable code. See [the add-on contract](docs/BYOS.md).
- **Exclusive vs. mixing:** exclusive is default (one source at a time). Mixing is explicit opt-in and drops the label to `Processing`.
- **Modules:** P0 uses a single Gradle module (`app`). It is split into `player-ui`, `media` and `transport` modules when P2 begins.

### RenegotiatingHardware transition table

| Trigger | From | To | Engine behavior |
|---|---|---|---|
| Next track has a different format | `Playing` | `RenegotiatingHardware { target_format }` | Pause ring-buffer drain, tear down output, request new format, emit state change |
| Hardware locks the new format (within 2000 ms) | `RenegotiatingHardware` | `Playing { position_ms: 0 }` | Re-run `fidelity.rs` with fresh facts, emit status and state, resume drain |
| Hardware rejects it, or 2000 ms timeout, and fallback exists | `RenegotiatingHardware` | `Playing` (Tier C) | Resample in software, status becomes `Processing` |
| Rejected or timeout, no fallback | `RenegotiatingHardware` | `Stopped` | Emit `PlayerError::Output`, status `Idle` |
| Stop pressed or DAC unplugged | `RenegotiatingHardware` | `Stopped` | Abort immediately, status `Idle` |

## 5. Architecture

```
dazzit/
├── BRIEF.md, STATUS.md, AGENTS.md, README.md, LICENSE
├── Cargo.toml                       workspace root
├── rust-core/src/
│   ├── lib.rs                       UniFFI scaffolding
│   ├── api.rs                       THE boundary, written first
│   ├── fidelity.rs                  facts + source -> OutputStatus (only place that decides)
│   ├── dsp/                         biquad filters, parametric EQ, AutoEq/APO import
│   └── engine/state.rs              renegotiation state machine (pure, tested)
│       (planned: decode/, output/, stream/, library/, youtube/)
├── uniffi-bindgen/                  helper that generates Kotlin from api.rs
├── android-shell/                   Gradle project (module: app)
├── scripts/                         build-rust.sh, gen-bindings.sh, check.sh
└── .github/workflows/android.yml    CI: Rust checks, then debug APK
```

Audio paths (mutually exclusive for bit-perfect):

```
Local file -> Rust decode          -> Rust output -> DAC  (Bit-Perfect if lossless and Tier A/B verified)
Peer PCM   -> Rust receiver        -> Rust output -> DAC  (Bit-Perfect, rate-negotiated)
YT Music   -> Rust resolve+decode  -> Rust output -> DAC  (Lossy, always)
```

## 6. UniFFI boundary

The current, compiling definition is `rust-core/src/api.rs`. That file is authoritative; this section is a summary.

- **Handles:** `Player` now; `StreamSender`, `StreamReceiver`, `Library`, `YtClient` when their phases start.
- **Kotlin to Rust:** `report_output_facts(OutputFacts)`, `load_source(TrackSource, AudioFormat)`, `set_observer(...)`; Tier B adds `attach_usb_dac(fd, name)` and `detach_usb_dac()`.
- **`OutputFacts`:** device id and type, mixer behavior granted (`BitPerfect`, `ExclusiveDirect`, `Default`, `Unspecified`), actual format, effects active, volume mode, verification (`Verified` or `Assumed`).
- **`TrackSource`:** `LocalFile { path, codec }`, `PeerStream { peer_id }`, `YouTubeMusic { video_id }`. Only `Flac`, `Wav`, `Alac` qualify for `BitPerfect`.
- **Errors:** one `PlayerError` enum (`Decode`, `Output`, `UsbHardware`, `Network`, `Auth`, `Extractor`, `Io`).
- **Observer:** `on_state_changed`, `on_track_ended`, `on_output_status_changed`, `on_stream_stats`, `on_error`. One channel, no polling.

## 7. Player-to-player wire protocol (BPA1)

**7.1 Audio frame (locked).** 16-byte header, all integers little-endian:

| Bytes | Field |
|---|---|
| `[0..4]` | magic `0x42 0x50 0x41 0x31` ("BPA1") |
| `[4..8]` | sample rate, u32 |
| `[8]` | bit depth, u8 (16, 24, 32) |
| `[9]` | channel count, u8 |
| `[10..12]` | payload byte length, u16 |
| `[12..16]` | sequence number, u32 |

Payload is interleaved PCM at the track's native rate and depth. Payload length must be a whole multiple of the frame size (channels x bytes per sample).

**7.2 Sample packing.** 16-bit: signed LE. 24-bit: packed 3 bytes, signed LE. 32-bit: signed LE integer. Channel order: WAVE order (stereo is L then R). Float sources are converted only if the file is float, and that conversion is flagged `Processing`.

**7.3 Control channel.** Separate logical channel (second TCP connection, or second AOA endpoint pair). Length-prefixed messages (u16 length, u8 type, body): `Hello`/`HelloAck` (version, pairing token, capabilities), `TrackStart` (format, duration, metadata, starting sequence number), `TrackEnd`, `Pause`, `Resume`, `Flush`, `Stop`, `BufferReport`, `Error`. No receiver-side volume in v1 (it implies processing).

**7.4 Flow control.** The sender's source is a file, so drift needs no resampling: the receiver is clock master and the sender is paced by backpressure, decoding ahead only to a watermark. `BufferReport` keeps the receiver buffer in a target window. No sample dropping, repeating or resampling in the bit-perfect path; on failure report an underrun and re-buffer.

**7.5 Discovery and security.** mDNS on the network transport, QR for hotspot pairing, pairing token in `Hello` so arbitrary LAN devices cannot push audio.

## 8. YouTube Music

- **Metadata:** `ytmusicapi` (11philip22) or direct InnerTube. Cookie auth for library, playlists, likes, history.
- **Stream resolution:** needs signature/cipher solving (`rquickjs` in Rust or NewPipeExtractor in Kotlin) behind a `StreamResolver` trait so it can be swapped or disabled.
- **Fragility and policy:** extractors break when YouTube changes, and this sits in a terms-of-service gray zone. Keep it off the critical path, make failure a non-event, consider an optional module.
- **Opus gate:** streams are typically Opus or AAC. Symphonia does not natively include an Opus decoder (verify). Evaluate a libopus binding or an Android `MediaCodec` bridge in a standalone spike. **P4 does not start until that spike passes.**
- **Labeling:** every YT track is `Lossy`. `fidelity.rs` already makes `BitPerfect` unreachable for `YouTubeMusic`, enforced by a unit test.

## 9. Roadmap

Each phase produces something runnable. Fidelity is proven before UI work.

- **P0, boundary and toolchain spike.** `api.rs`, UniFFI hello-world, CI scripts. **Exit:** CI builds Rust for arm64-v8a, generates bindings, assembles an APK that calls Rust and receives a callback. *Rust side is done and tested; the Android build still needs a first run (see `STATUS.md`).*
- **P1a, hardware probe (done).** Result on the owner's tablet (Lenovo TB321FU, Android 15, EPZ TP65 DAC): Android lists the DAC's formats (48 kHz to 384 kHz, 16/24/32 bit) but offers **no** system bit-perfect mixer behavior. Tier A is therefore unavailable on this hardware, and **Tier B is the primary route to bit-perfect here.**
- **P1b, engine on Tier C.** Symphonia FLAC/WAV/ALAC decode, lock-free ring buffer, Oboe output through the Android mixer. Audio plays, label correctly reads `Processing`.
- **P1c, Tier B spike (promoted from P3).** Steps: (1) *done:* descriptor parser, rate queries, alt-setting choice, bit-exact packing and microframe pacing, all tested on real TP65 data; (2) *done in code, untested on hardware:* Rust `usbdevfs` layer (URB structures with layout tests, submit/reap) over the fd from Kotlin; (3) *first tone verified on the TP65: clock set, native 44.1 kHz accepted, no packet errors; static after ~1 s led to feedback-driven pacing, deeper queue and diagnostics, retest pending;* (4) volume through the feature unit's left/right controls; (5) hot-plug and clean release. Read the DAC's USB descriptors, parse them in Rust against real TP65 data, claim the audio streaming interface via the Kotlin-provided file descriptor, play a test tone over isochronous transfers. **Exit:** a verified bit-exact stream to the TP65.
- **P1, bit-perfect local playback (summary of P1a to P1c).** Symphonia FLAC/WAV/ALAC decode into a lock-free ring buffer; Oboe output; Kotlin requests Tier A and reports facts; gapless within identical formats; debug screen only. **Exit:** plays a local FLAC to the owner's USB DAC; `BitPerfect` only when verified (section 10).
- **P1.5, DSP chain.** Wire `PeqProcessor` into the output path, float-to-integer conversion with dither, headroom guard, interactive PEQ graph, selectable reviewer measurements with on-graph attribution, adjustable band count, Equalizer APO / Poweramp-compatible parametric .txt imports and optional A=432 tuning (54/55 speed and pitch, off by default, Processing only). **Exit:** EQ audibly works on a phone; label drops to `Processing` when active and returns to `BitPerfect` when off.
- **P2, library and Gemini Compose UI.** Scanner (lofty), queue, ViewModels, the existing Gemini Home, Library, Now Playing, Settings and EQ screens from app/ on main, `PlaybackService`, `MediaSession`, notification. **Exit:** a usable daily-driver local player.
  - Port the actual screen layouts, interactions and visual assets from main (baseline 8b81f2e). Merge them with the Rust-backed android-shell app through UniFFI. Keep the advanced EQ, global measurements and player controls. The interim cards and navigation alone do not satisfy this UI milestone. Keep the Rust DSP, fidelity and USB engines authoritative.
- **P2.5, DSD playback.** Index DSF/DFF and validate DSD64 DoP before higher rates. Keep DSD bits untouched. Require a compatible decoder and confirmed DAC support. Evaluate native USB DSD separately. No EQ or varispeed on passthrough.
- **P3, Tier B production hardening:** clock and feedback endpoint handling, hardware volume, hot-plug, gapless across rate changes. **Exit:** bit-perfect where Tier A fails, or an explicit decision in `STATUS.md` to drop Tier B.
- **P3.5, optional conversion.** PCM-to-DSD (processing).
- **P4, YouTube Music** (after the Opus gate).
- **P5, streaming receiver.** **Exit:** a peer streams native-rate PCM and this device plays it bit-perfect.
- **P6, streaming sender.** **Exit:** two devices, bit-perfect end to end over USB and Wi-Fi.
- **P7, extra themes** (Watch grid, JRiver D-pad), theme choice in DataStore.
- **P8, polish and hardening:** versioned user-controlled backup and restore of local target .txt files, settings, preferences, playlists and graphic EQ and PEQ presets (including left/right and preamp). Validate before restore and provide file relinking on new devices. Also include optional lightweight mode (off by default, reduce UI refresh and release unused catalogs without changing DSP, output or playback quality), gapless verification across codecs, underrun counter, permission audit, multi-ABI CI.
- **P9, BYOS (Bring Your Own Source).** P2 provides the source slot, GitHub/HTTPS catalog import and streaming bridge. P9 hardens provider discovery, authorized authentication, catalog updates, buffering and source management. **Exit:** an owner-approved source streams through the Rust engine with honest output status and no embedded service credentials.
- **P10, future:** fourth theme, remote receiver controls.

## 10. Bit-perfect verification checklist

No "Bit-Perfect" claim ships without evidence.

- Play a test file with known content and compare the digital output with the source (digital loopback capture, or a DAC that displays the incoming format).
- Confirm the granted format with `adb shell dumpsys media.audio_flinger` / `dumpsys audio` and the platform's reported mixer attributes.
- Confirm no volume scaling, effects or resampling in the path.
- Test 44.1, 48, 88.2, 96, 176.4 and 192 kHz at 16 and 24 bit, and the transitions between them.
- Repeat on at least two phones and two DACs.

## 11. Risk register

| Risk | Phase | Mitigation |
|---|---|---|
| Userspace UAC2 driver is months of work | P3 | Tier A first; Tier B isolated with own exit criteria |
| OEM builds disable or limit Android's USB bit-perfect path | P1 | **Confirmed on the owner's TB321FU (P1a).** Tier B promoted to P1c; Tier C is the fallback |
| Vendor audio stacks alter output regardless of API | P1 | Facts-based status that degrades to `Processing` |
| YouTube extractor breakage and ToS exposure | P4 | `StreamResolver` isolation, optional module |
| Opus decoding missing from Symphonia | P4 | Mandatory spike before P4 |
| Toolchain friction (cargo-ndk, UniFFI, Oboe) | P0 | Hello-world spike and CI from day one |
| EQ clipping or audible artifacts (gain, denormals, Q extremes) | P1.5 | Headroom guard, dither, range limits in the parser, tests with real AutoEq files |
| Clock drift and underruns when streaming | P5, P6 | Receiver-master backpressure, `BufferReport` |
| Hardware validation blind spots | P1, P3, P5 | Section 10 on the owner's real devices |

## 12. Open decisions

- **Test hardware:** list the owner's phones, DAPs and DACs in `STATUS.md`.
- **Network stream security:** plain TCP with pairing token, or TLS/Noise.
- **YouTube module:** inside the main APK or an optional build.
- **License:** MIT is a placeholder; confirm the choice and check compatibility with Oboe (Apache-2.0), Symphonia (MPL-2.0) and lofty before the first release.
- **Package name:** `app.dazzit.player` is a placeholder.
- **Poweramp preset compatibility:** collect real exported files from the owner and add them as test fixtures.
- **Release signing and distribution** (GitHub Releases, F-Droid, Play): decide before P2 ends.
