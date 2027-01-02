package app.dazzit.player

import app.dazzit.player.core.OnnxPack
import app.dazzit.player.core.OnnxPackException
import app.dazzit.player.core.OnnxPart
import app.dazzit.player.core.OnnxRuntimePack
import app.dazzit.player.core.OrtJavaApi
import app.dazzit.player.data.EngineFetch
import app.dazzit.player.data.VocalPackStage
import app.dazzit.player.data.VocalStemPackState
import app.dazzit.player.data.engineFetch
import app.dazzit.player.data.completeModelResponse
import app.dazzit.player.data.packProgress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.Random
import java.util.zip.Deflater

class OnnxRuntimePackTest {
    @get:Rule val temp = TemporaryFolder()

    private val first = ByteArray(300_000).also { Random(1).nextBytes(it) }
    private val second = ByteArray(200_000) { (it % 7).toByte() }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArray(data.size + 1_000)
        val n = deflater.deflate(out)
        check(deflater.finished())
        deflater.end()
        return out.copyOf(n)
    }

    private fun part(name: String, offset: Int, packed: ByteArray, data: ByteArray) = OnnxPart(
        name, offset.toLong(), packed.size.toLong(), data.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) },
    )

    /** Two entries with a zip header's worth of other bytes between them, like the real range. */
    private fun fixture(): Pair<ByteArray, OnnxPack> {
        val a = deflate(first)
        val b = deflate(second)
        val range = a + ByteArray(87) { 9 } + b
        return range to OnnxPack(
            "test", 0L, range.size.toLong(),
            listOf(part("liba.so", 0, a, first), part("libb.so", a.size + 87, b, second)),
        )
    }

    @Test fun runningProcessPicksThePack() {
        val both = listOf("arm64-v8a")
        val old = listOf("armeabi-v7a", "armeabi")
        assertEquals("arm64-v8a", OnnxRuntimePack.packFor(true, both, old)?.abi)
        // The ARMv7 APK on a 64-bit device.
        assertEquals("armeabi-v7a", OnnxRuntimePack.packFor(false, both, old)?.abi)
        // The ARMv8 APK translated on an x86 emulator.
        assertEquals("arm64-v8a", OnnxRuntimePack.packFor(true, listOf("x86_64", "arm64-v8a"), emptyList())?.abi)
        assertNull(OnnxRuntimePack.packFor(true, listOf("x86_64"), listOf("x86")))
    }

    @Test fun pinnedRangesAreConsistent() {
        assertTrue(OnnxRuntimePack.AAR_URL.startsWith("https://repo1.maven.org/"))
        OnnxRuntimePack.packs.forEach { pack ->
            // The JNI library needs the main one to be loaded already.
            assertEquals(listOf("libonnxruntime.so", "libonnxruntime4j_jni.so"), pack.parts.map { it.name })
            var end = 0L
            pack.parts.forEach {
                assertTrue(it.offset >= end)
                end = it.offset + it.packedBytes
                assertTrue(it.sha256.matches(Regex("[0-9a-f]{64}")))
            }
            assertEquals(pack.length, end)
        }
    }

    @Test fun pinsBelongToTheBundledVersion() {
        val script = listOf(File("build.gradle.kts"), File("app/build.gradle.kts"))
            .first { it.isFile && "onnxruntime-android" in it.readText() }.readText()
        assertTrue("onnxruntime-android:${OnnxRuntimePack.VERSION}\"" in script)
    }

    @Test fun javaLoaderStillHasTheMembersWeStart() {
        OrtJavaApi()
    }

    @Test fun bothMinifiedBuildsKeepAllOnnxJniClassesAndMembers() {
        // Native session.run also resolves nested types and constructors that
        // merely opening a session doesn't exercise.
        for (name in listOf("compact-rules.pro", "proguard-rules.pro")) {
            val rules = listOf(File(name), File("app", name)).first { it.isFile }
            assertTrue(name, rules.readLines().any { it.trim() == "-keep class ai.onnxruntime.** { *; }" })
        }
    }

    @Test fun resumesOnlyAUsablePartialFile() {
        assertEquals(0L, OnnxRuntimePack.resumeAt(0L, 100L))
        assertEquals(40L, OnnxRuntimePack.resumeAt(40L, 100L))
        assertEquals(100L, OnnxRuntimePack.resumeAt(100L, 100L))
        assertEquals(0L, OnnxRuntimePack.resumeAt(101L, 100L))
    }

    @Test fun acceptsOnlyTheRangeAskedFor() {
        assertTrue(OnnxRuntimePack.isExpectedRange(206, "bytes 10-99/500", 10L, 99L))
        assertFalse(OnnxRuntimePack.isExpectedRange(206, "bytes 0-99/500", 10L, 99L))
        assertFalse(OnnxRuntimePack.isExpectedRange(206, null, 10L, 99L))
        // A sign-in page or a server that ignores ranges.
        assertFalse(OnnxRuntimePack.isExpectedRange(200, null, 10L, 99L))
        assertFalse(OnnxRuntimePack.isExpectedRange(416, "bytes */500", 10L, 99L))
    }

    @Test fun partialResponsesCannotReplaceAVocalModel() {
        assertFalse(completeModelResponse(206, 50, 50))
        assertFalse(completeModelResponse(200, 50, 100))
        assertFalse(completeModelResponse(200, 0, -1))
        assertTrue(completeModelResponse(200, 100, 100))
        assertTrue(completeModelResponse(200, 100, -1))
    }

    @Test fun installsCheckedReadOnlyFiles() {
        val (range, pack) = fixture()
        val partial = temp.newFile("x.part").apply { writeBytes(range) }
        val dir = File(temp.root, "engine")
        assertFalse(OnnxRuntimePack.hasFiles(dir, pack))
        OnnxRuntimePack.install(partial, pack, dir)
        assertTrue(OnnxRuntimePack.hasFiles(dir, pack))
        assertArrayEquals(first, File(dir, "liba.so").readBytes())
        assertArrayEquals(second, File(dir, "libb.so").readBytes())
        assertTrue(pack.parts.all { OnnxRuntimePack.matches(File(dir, it.name), it) })
        assertFalse(partial.exists())
        assertEquals(listOf("engine"), temp.root.list()?.toList())
    }

    @Test fun damagedDownloadInstallsNothingAndStartsAgain() {
        val (range, pack) = fixture()
        range[range.size / 2] = (range[range.size / 2] + 1).toByte()
        val partial = temp.newFile("x.part").apply { writeBytes(range) }
        val dir = File(temp.root, "engine")
        assertThrows(OnnxPackException::class.java) { OnnxRuntimePack.install(partial, pack, dir) }
        assertEquals(emptyList<String>(), temp.root.list()?.toList())
    }

    @Test fun shortDownloadInstallsNothing() {
        val (range, pack) = fixture()
        val partial = temp.newFile("x.part").apply { writeBytes(range.copyOf(range.size - 50)) }
        val dir = File(temp.root, "engine")
        assertThrows(OnnxPackException::class.java) { OnnxRuntimePack.install(partial, pack, dir) }
        assertFalse(dir.exists())
    }

    @Test fun cancellingDuringUnpackKeepsTheDownloadForRetry() {
        val (range, pack) = fixture()
        val partial = temp.newFile("x.part").apply { writeBytes(range) }
        val dir = File(temp.root, "engine")
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            OnnxRuntimePack.install(partial, pack, dir) { throw java.util.concurrent.CancellationException() }
        }
        assertFalse(dir.exists())
        assertFalse(File(temp.root, "engine.new").exists())
        assertArrayEquals(range, partial.readBytes())
    }

    @Test fun changedFileFailsTheHash() {
        val data = first.copyOf()
        val pinned = part("liba.so", 0, deflate(data), data)
        val file = temp.newFile("liba.so").apply { writeBytes(data) }
        assertTrue(OnnxRuntimePack.matches(file, pinned))
        data[5] = (data[5] + 1).toByte()
        file.writeBytes(data)
        assertFalse(OnnxRuntimePack.matches(file, pinned))
    }

    @Test fun packStageFollowsWhatIsSaved() {
        assertEquals(VocalPackStage.NO_MODEL, VocalStemPackState().stage)
        // A model saved by an older version, which carried the engine in the APK.
        assertEquals(VocalPackStage.NEEDS_ENGINE, VocalStemPackState(modelInstalled = true).stage)
        val ready = VocalStemPackState(modelInstalled = true, engineInstalled = true)
        assertEquals(VocalPackStage.READY, ready.stage)
        assertEquals(VocalPackStage.DOWNLOADING, ready.copy(isDownloading = true).stage)
    }

    @Test fun fetchesUnaskedOnlyWhenUnmeteredAndOnce() {
        val missing = VocalPackStage.NEEDS_ENGINE
        assertEquals(EngineFetch.START, engineFetch(missing, online = true, unmetered = true, tried = false))
        assertEquals(EngineFetch.NONE, engineFetch(missing, online = true, unmetered = true, tried = true))
        assertEquals(EngineFetch.ASK, engineFetch(missing, online = true, unmetered = false, tried = false))
        assertEquals(EngineFetch.ASK, engineFetch(missing, online = false, unmetered = true, tried = false))
        (VocalPackStage.entries - missing).forEach {
            assertEquals(EngineFetch.NONE, engineFetch(it, online = true, unmetered = true, tried = false))
        }
    }

    @Test fun progressCoversModelAndEngine() {
        assertEquals(0.25f, packProgress(50L, 100L, 0L, 100L), 0.001f)
        assertEquals(0.75f, packProgress(100L, 100L, 50L, 100L), 0.001f)
        assertEquals(1f, packProgress(100L, 100L, 0L, 0L), 0.001f)
        // The server did not say how large the model is.
        assertEquals(0f, packProgress(50L, -1L, 0L, 100L), 0.001f)
    }
}
