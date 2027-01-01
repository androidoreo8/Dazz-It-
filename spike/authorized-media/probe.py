"""Read a PCM frame at a selected time from an explicitly trusted local socket."""
import argparse
import asyncio
import os
from pathlib import Path
import re
import stat
import struct


class MediaError(Exception):
    """Safe to display. Never include peer-supplied text."""


def check_socket(path):
    if not path.is_absolute() or path.resolve() != path:
        raise MediaError("Select a direct absolute socket path")
    parent, node = path.parent.lstat(), path.lstat()
    if (not stat.S_ISSOCK(node.st_mode) or parent.st_uid != os.getuid()
            or node.st_uid != os.getuid() or (parent.st_mode | node.st_mode) & 0o077):
        raise MediaError("Socket must be private to this user")


async def read_range(path, first, count, expected=None):
    check_socket(path)
    reader, writer = await asyncio.open_unix_connection(path, limit=8192)
    try:
        last = first + count - 1
        request = ("GET /v1/audio.wav HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
                   f"Range: bytes={first}-{last}\r\n")
        if expected:
            request += f"If-Match: {expected[0].decode()}\r\n"
        writer.write((request + "\r\n").encode())
        await writer.drain()
        line = await reader.readuntil(b"\r\n")
        code = re.fullmatch(rb"HTTP/1\.1 (\d{3}) [ -~]*\r\n", line)
        if not code:
            raise MediaError("Invalid HTTP response")
        status = int(code[1])
        if status in (401, 403, 451):
            raise MediaError("Access refused")
        if status == 412:
            raise MediaError("Media changed")
        if status != 206:
            raise MediaError(f"Cannot read v1 range (HTTP {status})")
        head = await reader.readuntil(b"\r\n\r\n")
        fields = {}
        for field in head[:-4].split(b"\r\n"):
            key, sep, value = field.partition(b":")
            key = key.lower()
            if not sep or not re.fullmatch(rb"[a-z0-9-]+", key) or key in fields:
                raise MediaError("Invalid headers")
            fields[key] = value.strip()
        tag = fields.get(b"etag", b"")
        extent = re.fullmatch(rb"bytes (\d{1,9})-(\d{1,9})/(\d{1,9})",
                              fields.get(b"content-range", b""))
        if (not extent or int(extent[1]) != first or int(extent[2]) != last
                or not last < int(extent[3]) <= 16 * 1024 * 1024
                or not re.fullmatch(rb'"[a-f0-9]{64}"', tag)
                or fields.get(b"content-type") != b"audio/wav"
                or fields.get(b"content-length") != str(count).encode()
                or b"transfer-encoding" in fields or b"content-encoding" in fields):
            raise MediaError("Invalid media range")
        identity = (tag, int(extent[3]))
        if expected and expected != identity:
            raise MediaError("Media changed")
        body = await reader.readexactly(count)
        if await reader.read(1):
            raise MediaError("Oversized response")
        return body, identity
    finally:
        writer.close()


async def seek(path, milliseconds, timeout=3):
    try:
        async with asyncio.timeout(timeout):
            header, identity = await read_range(path, 0, 44)
            riff, size, wave, fmt, length, pcm, channels, rate, speed, block, bits, data, n = (
                struct.unpack("<4sI4s4sIHHIIHH4sI", header)
            )
            if (riff, size, wave, fmt, length, pcm, bits, data, n) != (
                b"RIFF", identity[1] - 8, b"WAVE", b"fmt ", 16, 1, 16, b"data", identity[1] - 44
            ) or not (channels in (1, 2) and block == channels * 2 and n % block == 0
                      and 8000 <= rate <= 192000 and speed == block * rate):
                raise MediaError("Unsupported WAV")
            frame = milliseconds * rate // 1000
            if not 0 <= frame < n // block:
                raise MediaError("Seek outside media")
            samples, _ = await read_range(path, 44 + frame * block, block, identity)
            return frame, struct.unpack("<" + "h" * channels, samples)
    except TimeoutError:
        raise MediaError("Provider timed out") from None
    except (OSError, asyncio.IncompleteReadError, asyncio.LimitOverrunError, RuntimeError):
        raise MediaError("Provider unavailable or incomplete response") from None


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--trust-socket", required=True, type=Path,
                        help="Use only the private socket printed by the provider you chose")
    parser.add_argument("--seek-ms", required=True, type=int)
    args = parser.parse_args()
    try:
        print(asyncio.run(seek(args.trust_socket, args.seek_ms)))
    except MediaError as error:
        parser.exit(1, f"{error}\n")
    except KeyboardInterrupt:
        parser.exit(130, "Cancelled\n")
