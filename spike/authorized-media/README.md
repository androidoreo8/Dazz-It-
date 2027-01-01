# Local WAV sharing proof

One Linux program offers an authorized file to any local HTTP client that supports
Unix sockets. Another reads a PCM frame by time. Each is a standalone Python file.
Neither imports the other, uses a player library, needs a network service or
depends on app installation. The provider can serve a whole clip to curl for an
editor or analysis tool. It has no search, account, playback control or extraction API.

## Try it

Use Linux with Python 3.11+ and curl with Unix socket support. From this directory
run `python3 -B -Werror -m unittest -v test_transport`. Tests create temporary
nonmusical samples, copy the provider alone and run it in a separate interpreter.
They compare all 128,044 bytes through curl, check forward and backward seeks,
and simulate failures without an external connection.

For a manual run, use a private temporary directory in one terminal.

```sh
work=$(mktemp -d)
python3 fixture.py "$work/test.wav"
python3 provider.py --share-with-same-user "$work/test.wav"
```

Copy the socket path printed by the chosen provider into a second terminal.
For example, replace the placeholder below with that path.

```sh
socket=/tmp/wav-EXAMPLE/s
python3 probe.py --trust-socket "$socket" --seek-ms 1000
curl -q --noproxy '*' --unix-socket "$socket" --fail --silent --show-error \
  --range 64044-64047 http://localhost/v1/audio.wav | od -An -td2
```

Expect frame 16000 with left 16000 and right −16000 on a little-endian host.
Stop the provider with Ctrl+C, then remove the test file and directory with
`rm "$work/test.wav" && rmdir "$work"` in the first terminal.

## Consent and limits

* Choose one file you have permission to share. The provider snapshots it in
  memory, binds inside a new mode 0700 directory and prints the socket path.
  No discovery, TCP port, external URLs, writable routes, accounts or stored grants.
* The grant includes **every process running as the same OS user**. Use only on
  a trusted host. The client checks ownership, permissions and a direct socket
  path. These checks cannot authenticate a same-user program. No automatic trust.
* Stop sharing to remove the socket and prevent future opens. Removing the
  original file alone does not revoke the snapshot. A recipient can keep copies.
  Never offer media whose terms forbid that. Process death can leave a stale path.
* This proof exercises transport and sample decoding. It has no audio sink,
  Android package, production player integration or service access.

## HTTP profile v1

One HTTP/1.1 request per Unix connection with `Host: localhost`, no request
body, cookies or authorization. Only `GET /v1/audio.wav` and `HEAD /v1/audio.wav`.
Unknown paths or versions return 404. The representation is a canonical 44-byte
RIFF/WAVE header followed by signed 16-bit little-endian PCM, mono or stereo,
8–192 kHz, at most 16 MiB total. No metadata chunks. Replies close the connection.

* Full GET returns 200 and the complete file. HEAD returns the same headers.
  Provide `Content-Type: audio/wav`, `Content-Length`, `Accept-Ranges: bytes`,
  `Cache-Control: no-store` and a strong ETag (quoted lowercase SHA-256 hex).
* A single inclusive `Range: bytes=start-end` on GET returns 206 with
  `Content-Range: bytes start-end/total`. End clips at EOF. Bad ranges return 416.
  A stale `If-Match` returns 412. Duplicate headers return 400.
* The probe reads bytes 0–43, checks the format and length, then requests
  one frame at `44 + floor(ms × rate / 1000) × channels × 2` with `If-Match`.
  Validate the exact range, total, tag, type, body length and EOF before use.
  Never send a peer-provided location to another transport.
* 401, 403 and 451 end the operation immediately, including during seek.
  Other errors, redirects, changed data, EOF and malformed replies also stop.
  No automatic fallback, retry, version downgrade or raw server messages.
  The probe allows three seconds total for both reads. Cancellation closes
  the socket. The provider allows three seconds per exchange, four concurrent
  exchanges and an 8 KiB request header limit. Excess or stalled connections close.

## Decision and gates

Keep the player and existing integrations intact. Prefer a separately useful
source that supports ordinary clients over moving Cast, Google sign-in, Widdit,
translation and Discord into another app. The test demonstrates technical
separation only. Both examples remain in the current repository under its
existing terms. No MIT relicensing or GPL component is part of this change.

Before distribution, have counsel review actual source provenance, rights to
relicense, control flow, data exchange, packaging, optional installation and
independent use. Confirm each SDK's terms and the applicable source, notice and
distribution duties for any future GPL program. A separate process or APK alone
does not settle whether programs form one work under [GPLv3 §§5–6](https://gcc.gnu.org/onlinedocs/gcc/Copying.html).
Require separate service and rightsholder permission for each intended use,
including native audio, background use, caching, downloads and casting as
applicable. No extractor or restricted service trial is approved by this proof.

## Next Android trial

Use a separately installed, general-purpose [DocumentsProvider](https://developer.android.com/guide/topics/providers/document-provider)
offering authorized test files to any picker client. Let the user select a single
read-only document. Keep the provider usable with another app and keep the
player usable without it. Do not port the same-user socket trust model to Android.

Build 202 already has an OpenDocument path in MainActivity.kt lines 501–507
and a read-only descriptor path in RustAudioEngineBridge.kt lines 332–341.
Verify the actual path chosen on device. A [read descriptor](https://developer.android.com/reference/android/content/ContentResolver)
may be a pipe. Check seek capability and fail clearly for unsupported seeks.
Offer [persistent access](https://developer.android.com/training/data-storage/shared/documents-files)
only with explicit consent and a persistable grant. Review DazzitLibraryScan.kt
lines 411–425 before reuse since it first asks for write access.

On API 26 and a current device, verify picker cancellation, playback of a safe
low-level synthetic clip, backward/forward seek, provider death, screen lock,
grant revocation, restart and uninstall. Confirm no retries or alternate source
on refusal and no permanent queue removal. Repeat with a second ordinary client
and a different provider. Keep guest and account session repair separate.
This trial cannot establish native YouTube playback rights or functionality.
