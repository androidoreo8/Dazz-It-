"""Share a snapshot of one authorized PCM WAV with local tools. No TCP listener."""
import argparse
import asyncio
import hashlib
from http import HTTPStatus
import os
from pathlib import Path
import re
import signal
import stat
import struct
import tempfile

MAX_BYTES = 16 * 1024 * 1024


def snapshot(path):
    # Never open a FIFO for a blocking read, follow a final symlink or serve a directory.
    fd = os.open(path, os.O_RDONLY | os.O_NONBLOCK | os.O_NOFOLLOW)
    with os.fdopen(fd, "rb") as f:
        if not stat.S_ISREG(os.fstat(fd).st_mode):
            raise ValueError
        data = f.read(MAX_BYTES + 1)
    if not 44 < len(data) <= MAX_BYTES:
        raise ValueError
    riff, size, wave, fmt, length, pcm, channels, rate, speed, block, bits, chunk, n = (
        struct.unpack("<4sI4s4sIHHIIHH4sI", data[:44])
    )
    if (riff, size, wave, fmt, length, pcm, bits, chunk, n) != (
        b"RIFF", len(data) - 8, b"WAVE", b"fmt ", 16, 1, 16, b"data", len(data) - 44
    ) or not (channels in (1, 2) and block == channels * 2 and n % block == 0
              and 8000 <= rate <= 192000 and speed == block * rate):
        raise ValueError
    return data


def response(request, data, tag):
    line, *fields = request[:-4].split(b"\r\n")
    if line not in (b"GET /v1/audio.wav HTTP/1.1", b"HEAD /v1/audio.wav HTTP/1.1"):
        return 404, {}, b""
    headers = {}
    for field in fields:
        name, sep, value = field.partition(b":")
        name = name.lower()
        if not sep or not re.fullmatch(rb"[a-z0-9-]+", name) or name in headers:
            return 400, {}, b""
        headers[name] = value.strip()
    if headers.get(b"host") != b"localhost" or any(k in headers for k in (
        b"authorization", b"cookie", b"content-length", b"transfer-encoding"
    )):
        return 400, {}, b""
    if headers.get(b"if-match", tag) != tag:
        return 412, {}, b""
    meta = {"Content-Type": "audio/wav", "Accept-Ranges": "bytes", "ETag": tag.decode()}
    if b"range" not in headers or line.startswith(b"HEAD"):
        return 200, meta, data
    match = re.fullmatch(rb"bytes=(\d{1,9})-(\d{1,9})", headers[b"range"])
    if match:
        first, last = map(int, match.groups())
        last = min(last, len(data) - 1)
        if first <= last:
            meta["Content-Range"] = f"bytes {first}-{last}/{len(data)}"
            return 206, meta, data[first:last + 1]
    return 416, {"Content-Range": f"bytes */{len(data)}"}, b""


async def serve(path, data):
    tag = b'"' + hashlib.sha256(data).hexdigest().encode() + b'"'
    stop = asyncio.Event()
    for sig in (signal.SIGINT, signal.SIGTERM):
        asyncio.get_running_loop().add_signal_handler(sig, stop.set)
    slots = asyncio.Semaphore(4)

    async def handle(reader, writer):
        try:
            if slots.locked():
                return
            async with slots, asyncio.timeout(3):
                request = await reader.readuntil(b"\r\n\r\n")
                status, headers, body = response(request, data, tag)
                headers.update({"Content-Length": len(body), "Connection": "close",
                                "Cache-Control": "no-store"})
                head = f"HTTP/1.1 {status} {HTTPStatus(status).phrase}\r\n"
                head += "".join(f"{k}: {v}\r\n" for k, v in headers.items())
                writer.write((head + "\r\n").encode())
                if not request.startswith(b"HEAD "):
                    for pos in range(0, len(body), 65536):
                        writer.write(body[pos:pos + 65536])
                        await writer.drain()
                await writer.drain()
        except (OSError, asyncio.IncompleteReadError, asyncio.LimitOverrunError):
            pass
        finally:
            writer.close()

    server = await asyncio.start_unix_server(handle, path=path, limit=8192)
    async with server:
        print(path, flush=True)
        await stop.wait()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--share-with-same-user", required=True, metavar="WAV",
                        help="Allow all processes under this OS user to read this authorized WAV until stopped")
    args = parser.parse_args()
    os.umask(0o077)
    try:
        audio = snapshot(args.share_with_same_user)
        with tempfile.TemporaryDirectory(prefix="wav-", dir="/tmp") as directory:
            asyncio.run(serve(Path(directory) / "s", audio))
    except (OSError, ValueError):
        parser.exit(1, "Cannot share file. Select a regular canonical 16-bit PCM WAV up to 16 MiB.\n")
