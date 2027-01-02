package app.dazzit.player

import app.dazzit.player.core.LeaderboardPackEntry
import app.dazzit.player.core.canonicalLeaderboardPayload
import app.dazzit.player.core.derEcdsaToP1363
import app.dazzit.player.core.normalizeLeaderboardHandle
import app.dazzit.player.core.signLeaderboardSubmission
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

class LeaderboardSigningTest {
    private fun trimUnsigned(bytes: ByteArray): ByteArray {
        var start = 0
        while (start < bytes.size - 1 && bytes[start] == 0.toByte()) start++
        val trimmed = bytes.copyOfRange(start, bytes.size)
        return if (trimmed[0].toInt() and 0x80 != 0) byteArrayOf(0) + trimmed else trimmed
    }

    private fun p1363ToDer(raw: ByteArray, componentSize: Int = 32): ByteArray {
        require(raw.size == componentSize * 2) { "Expected ${componentSize * 2}-byte IEEE P1363 signature" }
        val r = trimUnsigned(raw.copyOfRange(0, componentSize))
        val s = trimUnsigned(raw.copyOfRange(componentSize, raw.size))
        val bodyLen = 2 + r.size + 2 + s.size
        require(bodyLen < 128) { "Unexpected DER length" }
        return byteArrayOf(0x30.toByte(), bodyLen.toByte(), 0x02.toByte(), r.size.toByte()) +
            r +
            byteArrayOf(0x02.toByte(), s.size.toByte()) +
            s
    }

    private fun verifyP1363(spkiB64: String, sigB64: String, payload: String): Boolean {
        val spki = Base64.getDecoder().decode(spkiB64)
        val rawSig = Base64.getDecoder().decode(sigB64)
        assertEquals(64, rawSig.size)
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
        val derSig = p1363ToDer(rawSig)
        return Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(payload.toByteArray(Charsets.UTF_8))
            verify(derSig)
        }
    }

    @Test fun sharedWorkerTestVectorMatchesAndVerifies() {
        val entry = LeaderboardPackEntry(
            handle = RAW_HANDLE,
            totalMinutes = 125,
            streakDays = 7,
            losslessPct = 88,
            abxBestPct = 92,
            abxXp = 450,
            dazuHighScore = 98765,
            dazhuHighScore = 43210,
        )
        assertEquals("Alex Listener ExtraN", normalizeLeaderboardHandle(RAW_HANDLE))
        assertEquals("Listener", normalizeLeaderboardHandle("\n\t  "))
        val payload = canonicalLeaderboardPayload(SHARED_DEVICE_ID, SHARED_TIMESTAMP, entry)
        assertEquals(SHARED_CANONICAL, payload)
        assertTrue(verifyP1363(SHARED_PUBLIC_KEY, SHARED_SIGNATURE, payload))

        val tampered = canonicalLeaderboardPayload(SHARED_DEVICE_ID, SHARED_TIMESTAMP, entry.copy(totalMinutes = 126))
        assertFalse(verifyP1363(SHARED_PUBLIC_KEY, SHARED_SIGNATURE, tampered))
        val replayed = canonicalLeaderboardPayload(SHARED_DEVICE_ID, SHARED_TIMESTAMP + 1L, entry)
        assertFalse(verifyP1363(SHARED_PUBLIC_KEY, SHARED_SIGNATURE, replayed))
    }

    @Test fun derConversionAndLocalP256SigningRoundTrip() {
        val kp = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }
        val entry = LeaderboardPackEntry(
            handle = "Listener\nTwo",
            totalMinutes = 42,
            streakDays = 3,
            losslessPct = 100,
            abxBestPct = 90,
            abxXp = 120,
            dazuHighScore = 5000,
            dazhuHighScore = 6000,
        )
        val signed = signLeaderboardSubmission(
            deviceId = SHARED_DEVICE_ID,
            timestampMs = SHARED_TIMESTAMP,
            entry = entry,
            privateKey = kp.private,
            publicKeyBytes = kp.public.encoded,
        )
        val payload = canonicalLeaderboardPayload(SHARED_DEVICE_ID, SHARED_TIMESTAMP, signed.entry)
        assertTrue(verifyP1363(signed.publicKeyBase64, signed.signatureBase64, payload))

        // Verify DER conversion handles both leading sign-zero (33-byte) and short (31-byte) integers.
        val sampleRaw = ByteArray(64) { i ->
            when (i) {
                0 -> 0x9F.toByte()
                32 -> 0x00.toByte()
                33 -> 0x1A.toByte()
                else -> (i + 1).toByte()
            }
        }
        assertArrayEquals(sampleRaw, derEcdsaToP1363(p1363ToDer(sampleRaw)))
    }

    private companion object {
        const val SHARED_DEVICE_ID = "11111111-2222-4333-8444-555555555555"
        const val RAW_HANDLE = "  \tAlex\nListener\r\u0007ExtraNameHere  "
        const val SHARED_TIMESTAMP = 1798881600000L
        const val SHARED_CANONICAL =
            "dazzit-lb-v1\n11111111-2222-4333-8444-555555555555\n1798881600000\nAlex Listener ExtraN\n125\n7\n88\n92\n450\n98765\n43210"
        const val SHARED_PUBLIC_KEY =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAElxuTpQ2wpmwJJQfb7RaBIaHqt67VgmSc5R8zl4AwaHVWeqUDgVKcBnjzNLBpirtWFoY3ykqdxWQMBJOnPKAWfg=="
        const val SHARED_SIGNATURE =
            "Mb0MGk1dfNRm2z0Xhix+FCiJgMBdoHQ3yIxuTIb75tkgV4eTGxr4WKpso+AZfInh3vCyg6wEIyBeqUV7kvDKgw=="
    }
}
