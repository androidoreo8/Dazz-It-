"""Black-box provider checks plus scripted bad peers. Unix sockets only."""
import asyncio
from contextlib import asynccontextmanager
import io
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
import wave

import fixture
import probe


HERE = Path(__file__).resolve().parent
PYTHON = [sys.executable, "-I", "-B"]


class Transport(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(dir="/tmp")
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.wav = self.root / "source.wav"
        fixture.create(self.wav)

    async def start(self):
        # Run just the provider file in isolation, without package imports or a player.
        standalone = shutil.copyfile(HERE / "provider.py", self.root / "standalone.py")
        process = await asyncio.create_subprocess_exec(
            *PYTHON, standalone, "--share-with-same-user", self.wav,
            stdout=asyncio.subprocess.PIPE, cwd=self.root,
        )

        path = None

        async def stop():
            if process.returncode is None:
                process.terminate()
                await asyncio.wait_for(process.wait(), 5)
            self.assertEqual(process.returncode, 0)
            if path is not None:
                self.assertFalse(path.exists())

        self.stop_provider = stop
        self.addAsyncCleanup(stop)

        line = await asyncio.wait_for(process.stdout.readline(), 5)
        self.assertTrue(line)
        path = Path(line.decode().strip())
        return path

    def test_consent_and_invalid_sources(self):
        link = self.root / "link"
        link.symlink_to(self.wav)
        invalid = self.root / "invalid"
        invalid.write_bytes(b"not audio")
        for program, args in [
            ("probe.py", ["--seek-ms", "0"]), ("provider.py", []),
            *(("provider.py", ["--share-with-same-user", bad]) for bad in (link, invalid, self.root)),
        ]:
            with self.subTest(program=program, args=args):
                result = subprocess.run([*PYTHON, HERE / program, *args], capture_output=True, timeout=5)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(result.stdout, b"")

    async def test_separate_client_and_independent_curl(self):
        path = await self.start()
        self.assertEqual(path.parent.stat().st_mode & 0o777, 0o700)
        original = self.wav.read_bytes()
        self.wav.unlink()  # Only the selected snapshot remains available.
        result = await asyncio.to_thread(subprocess.check_output, [
            "curl", "-q", "--noproxy", "*", "--fail", "--silent", "--show-error",
            "--unix-socket", path, "http://localhost/v1/audio.wav",
        ], timeout=5)
        self.assertEqual(original, result)
        with wave.open(io.BytesIO(result)) as decoded:
            self.assertEqual((decoded.getnchannels(), decoded.getframerate(), decoded.getnframes()),
                             (2, 16000, 32000))
        self.assertEqual(await asyncio.to_thread(subprocess.check_output, [
            *PYTHON, HERE / "probe.py", "--trust-socket", path, "--seek-ms", "1000",
        ], timeout=5), b"(16000, (16000, -16000))\n")
        for ms in (1999, 0, 375):
            frame = ms * 16
            self.assertEqual(await probe.seek(path, ms), (frame, (frame, -frame)))
        for ms in (-1, 2000):
            with self.assertRaisesRegex(probe.MediaError, "outside"):
                await probe.seek(path, ms)

    async def test_provider_stop_revokes_future_reads(self):
        path = await self.start()
        self.assertEqual(await probe.seek(path, 0), (0, (0, 0)))
        await self.stop_provider()
        with self.assertRaisesRegex(probe.MediaError, "unavailable"):
            await probe.seek(path, 0)

    async def test_provider_version_range_and_preconditions(self):
        path = await self.start()
        for route, extra, status in [
            ("v2/audio.wav", "", 404), ("v1/../other", "", 404),
            ("v1/audio.wav", "Range: bytes=999999-999999\r\n", 416),
            ("v1/audio.wav", "Range: bytes=0-1,3-4\r\n", 416),
            ("v1/audio.wav", 'If-Match: "stale"\r\n', 412),
            ("v1/audio.wav", "Range: bytes=0-1\r\nRange: bytes=2-3\r\n", 400),
        ]:
            reader, writer = await asyncio.open_unix_connection(path)
            try:
                writer.write(f"GET /{route} HTTP/1.1\r\nHost: localhost\r\n{extra}\r\n".encode())
                head, body = (await asyncio.wait_for(reader.read(), 5)).split(b"\r\n\r\n")
                self.assertEqual(int(head.split()[1]), status)
                self.assertEqual(body, b"")
            finally:
                writer.close()

    @asynccontextmanager
    async def peer(self, *replies):
        path = self.root / "peer"
        requests = []
        started, disconnected = asyncio.Event(), asyncio.Event()

        async def handle(reader, writer):
            try:
                requests.append(await reader.readuntil(b"\r\n\r\n"))
                started.set()
                reply = replies[min(len(requests), len(replies)) - 1]
                if reply is None:
                    await reader.read()
                    disconnected.set()
                else:
                    writer.write(reply)
                    await writer.drain()
            finally:
                writer.close()

        server = await asyncio.start_unix_server(handle, path=path)
        path.chmod(0o600)
        async with server:
            yield path, requests, started, disconnected
        path.unlink(missing_ok=True)

    async def test_untrusted_socket_never_contacted(self):
        async with self.peer(None) as (path, calls, _, _):
            path.chmod(0o666)
            with self.assertRaisesRegex(probe.MediaError, "private"):
                await probe.seek(path, 0)
            self.assertEqual(calls, [])

    async def test_refusal_redirect_and_provider_failure_are_terminal(self):
        for code in (401, 403, 451, 302, 404, 429, 500):
            reply = f"HTTP/1.1 {code} PRIVATE\r\nLocation: /other\r\n\r\n".encode()
            async with self.peer(reply) as (path, calls, _, _):
                with self.assertRaises(probe.MediaError) as error:
                    await probe.seek(path, 0)
                self.assertNotIn("PRIVATE", str(error.exception))
                if code in (401, 403, 451):
                    self.assertEqual(str(error.exception), "Access refused")
                self.assertEqual(len(calls), 1)

    async def test_timeout_and_cancellation_close_connection(self):
        for cancel in (False, True):
            async with self.peer(None) as (path, calls, started, closed):
                task = asyncio.create_task(probe.seek(path, 0, timeout=3 if cancel else 0.25))
                await asyncio.wait_for(started.wait(), 2)
                if cancel:
                    task.cancel()
                    with self.assertRaises(asyncio.CancelledError):
                        await task
                else:
                    with self.assertRaisesRegex(probe.MediaError, "timed out"):
                        await task
                await asyncio.wait_for(closed.wait(), 2)
                self.assertEqual(len(calls), 1)

    async def test_integrity_and_refusal_during_seek(self):
        tag = b'"' + b"a" * 64 + b'"'
        head = (b"HTTP/1.1 206 Partial Content\r\nContent-Type: audio/wav\r\nETag: " + tag +
                b"\r\nContent-Length: 44\r\nContent-Range: bytes 0-43/128044\r\n\r\n")
        good = head + self.wav.read_bytes()[:44]
        for bad in (good[:-1], good + b"x", good.replace(b"0-43", b"1-44"),
                    good.replace(b"RIFF", b"JUNK"), good.replace(b"44\r\nContent", b"99\r\nContent")):
            async with self.peer(bad) as (path, calls, _, _):
                with self.assertRaises(probe.MediaError):
                    await probe.seek(path, 1000)
                self.assertEqual(len(calls), 1)
        changed = head.replace(tag, b'"' + b"b" * 64 + b'"').replace(
            b"Length: 44", b"Length: 4").replace(b"0-43", b"64044-64047") + bytes(4)
        for reply, message in [(changed, "changed"), (b"HTTP/1.1 403 Forbidden\r\n\r\n", "refused")]:
            async with self.peer(good, reply) as (path, calls, _, _):
                with self.assertRaisesRegex(probe.MediaError, message):
                    await probe.seek(path, 1000)
                self.assertEqual(len(calls), 2)
                self.assertIn(b"If-Match: " + tag, calls[1])
                self.assertIn(b"Range: bytes=64044-64047", calls[1])


if __name__ == "__main__":
    unittest.main()
