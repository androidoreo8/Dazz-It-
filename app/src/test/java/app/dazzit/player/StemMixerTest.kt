package app.dazzit.player

import ai.onnxruntime.OrtException
import app.dazzit.player.core.OnnxPackException
import app.dazzit.player.core.OnnxRuntimePack
import app.dazzit.player.core.stems.*
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.*
import app.dazzit.player.data.isPortableSetting
import app.dazzit.player.ui.screens.SettingsSearchEngine
import org.junit.Assert.*
import org.junit.Test
import uniffi.dazzit_core.PlayerException

class StemMixerTest {
    @Test fun failureIncludesOnlyStageClassAndOnnxCode() {
        val secret = "content://media/42 /private/music/Private Title.flac"
        assertEquals(
            "stage=run bass error=ai.onnxruntime.OrtException code=ORT_INVALID_ARGUMENT",
            stemFailure("run bass", OrtException(2, secret)).log,
        )
        assertEquals(
            "stage=descriptor error=java.lang.UnsatisfiedLinkError",
            stemFailure("descriptor", UnsatisfiedLinkError(secret)).log,
        )
        val diagnostic = "nonfinite stem=bass count=42"
        val failure = stemFailure("commit", PlayerException.Decode(diagnostic))
        assertTrue(failure.log.startsWith("stage=nonfinite "))
        assertTrue(failure.log.endsWith(" $diagnostic"))
        assertEquals("The model produced invalid audio.", failure.message)
        val other = stemFailure("commit", PlayerException.Decode("$diagnostic $secret"))
        assertTrue(other.log.startsWith("stage=commit "))
        assertFalse(other.log.contains("stem="))
        assertFalse(other.message.contains(secret))
    }

    @Test fun noSettingsUntilInstalled() {
        assertNull(StemPacks.state.value.model)
        assertEquals(78_856_560L, basicDownload.size)
        assertEquals(157_446_392L, basicStemModel.size)
        assertNotEquals(stemKey("song", 0, 0, basicDownload), stemKey("song", 0, 0, basicStemModel))
        assertFalse(SettingsSearchEngine.index.any { it.id == "stem_any_time" })
        assertTrue(isPortableSetting("stem_any_time"))
    }

    @Test fun refusesNetworkProvidersEvenWhenTheyExposeAFile() {
        assertTrue(stemSource("42", "content", "media", "/external/audio/media/42"))
        assertTrue(stemSource("42", "file", null, "/music/song.flac"))
        assertFalse(stemSource("42", "content", "cloud.example", "/song"))
        assertFalse(stemSource("42", "https", "example.org", "/song"))
        assertFalse(stemSource("42", "file", "remote", "/song"))
        for (id in listOf("peer:1", "byos:1", "yt:1", "dl:1", "spotify:1", "jellyfin:1")) {
            assertFalse(stemSource(id, "file", null, "/song"))
        }
    }

    @Test fun policyNeverOverridesPlaybackHeatOrBatterySaver() {
        assertEquals(StemPause.Memory, stemPause(false, false, false, false, true, true, true))
        assertEquals(StemPause.Charge, stemPause(false, false, false, true, false, false))
        assertNull(stemPause(false, false, false, true, false, true))
        assertNull(stemPause(false, false, false, true, true, false))
        assertNull(stemPause(false, false, false, false, false, false))
        assertEquals(StemPause.Heat, stemPause(false, true, false, true, true, true))
        assertEquals(StemPause.Saver, stemPause(false, false, true, false, true, true))
        assertEquals(StemPause.Playback, stemPause(true, true, true, false, true, true))
    }

    @Test fun muteAndSoloRetainLevelsAndCorruptSettingsBypass() {
        val mix = StemLevels(listOf(12, 35, 73, 100), muted = 1, solo = 5)
        assertEquals(listOf(0f, 0f, 0.73f, 0f), mix.gains)
        assertEquals(mix, StemLevels.decode(mix.encode()))
        assertTrue(StemLevels.decode(null).bypass)
        assertTrue(StemLevels.decode("100,100,100,101,0,0").bypass)
    }

    @Test fun cacheDependsOnContentModelAndCue() {
        val model = basicStemModel
        val key = stemKey("one", 0, 0, model)
        assertEquals(64, key.length)
        assertNotEquals(key, stemKey("two", 0, 0, model))
        assertNotEquals(key, stemKey("one", 0, 1000, model))
        val graph = StemGraph("all", 1L, "a".repeat(64))
        assertNotEquals(key, stemKey("one", 0, 0, StemModel(listOf(graph))))
        assertThrows(IllegalArgumentException::class.java) { graph.copy(sha256 = "a") }
    }

    @Test fun validatesLabelledFloatMagnitudesAndRefusesUnknownLayouts() {
        val tensor = StemTensor(listOf(2L, -1L, 512L, 1024L), true)
        val meta = mapOf("model_type" to "spleeter", "sample_rate" to "44100", "stems" to "4", "comment" to "bass")
        val input = mapOf("x" to tensor)
        val output = mapOf("y" to tensor)
        assertEquals("bass", stemLayout(input, output, meta))
        assertEquals("all", stemLayout(input, stemNames.reversed().associateWith { tensor }, meta))
        assertNull(stemLayout(input, output, meta - "comment"))
        assertNull(stemLayout(input, output, meta + ("sample_rate" to "48000")))
        assertNull(stemLayout(input, mapOf("y" to tensor.copy(float32 = false)), meta))
        assertNull(stemLayout(input, mapOf("y" to tensor.copy(shape = listOf(2L, 512L))), meta))
        assertNull(stemLayout(input + output, output, meta))
        assertNull(stemLayout(input, mapOf("unknown" to tensor), meta))
        assertThrows(IllegalArgumentException::class.java) { StemModel(List(4) { basicStemModel.graphs.first() }) }
        assertThrows(IllegalArgumentException::class.java) { basicStemModel.graphs.first().copy(size = 50_331_649) }
    }

    @Test fun cancelledCopyResumesAndRejectsSameSizeCorruption() = runBlocking {
        val target = File.createTempFile("stem", ".part")
        try {
            val bytes = ByteArray(150000) { it.toByte() }
            val graph = StemGraph("other", bytes.size.toLong(), digest(bytes.inputStream()))
            val job = launch {
                copyStem(bytes.inputStream(), target, graph.size) { cancel() }
            }
            job.join()
            assertTrue(job.isCancelled)
            val offset = target.length()
            assertTrue(offset in 1L until graph.size)
            copyStem(bytes.inputStream().apply { skip(offset) }, target, graph.size, offset)
            assertTrue(graph.matches(target))
            bytes[0] = 1
            target.writeBytes(bytes)
            assertFalse(graph.matches(target))
        } finally {
            target.delete()
        }
    }

    @Test fun cancelledCorruptAndLowSpaceConversionsKeepTheOriginalUntilRetry() = runBlocking {
        val home = Files.createTempDirectory("stem-install").toFile()
        try {
            val pack = StemInstall(File(home, "installed"))
            suspend fun model(bytes: ByteArray) = StemModel(stemNames.map {
                StemGraph(it, bytes.size.toLong(), digest(bytes.inputStream()))
            })
            val half = byteArrayOf(0, 60)
            val full = byteArrayOf(0, 0, -128, 63)
            val old = model(half)
            val next = model(full)
            pack.publish { stage ->
                old.graphs.forEach { it.file(stage).writeBytes(half) }
                old
            }
            var conversions = 0
            suspend fun upgrade(free: Long = next.size, data: ByteArray = full, afterWrite: () -> Unit = {}) {
                pack.publish { stage ->
                    old.verify(pack.root)
                    convertBasic(pack.root, stage, convert = { input, output ->
                        assertArrayEquals(half, input.readBytes())
                        output.writeBytes(data)
                        conversions++
                        afterWrite()
                        true
                    }, inspect = { it.nameWithoutExtension }, output = next, free = free)
                }
            }
            fun intact() {
                assertEquals(old, pack.installed())
                assertEquals(listOf("installed"), home.list()?.toList())
            }
            val low = runCatching { upgrade(free = next.size - 1) }.exceptionOrNull()
            assertTrue(low is OnnxPackException)
            assertEquals(0, conversions)
            intact()
            val cancelled = launch { upgrade { cancel() } }
            cancelled.join()
            assertTrue(cancelled.isCancelled)
            assertEquals(1, conversions)
            intact()
            assertTrue(runCatching { upgrade(data = ByteArray(full.size)) }.isFailure)
            intact()
            // A kill after moving the old directory must be recoverable without a download.
            assertTrue(pack.root.renameTo(File(home, "previous")))
            File(home, "import").mkdirs()
            pack.recover()
            intact()
            upgrade()
            assertEquals(next, pack.installed())
            next.verify(pack.root)
            assertEquals(listOf("installed"), home.list()?.toList())
        } finally {
            home.deleteRecursively()
        }
    }

    @Test fun damagedLegacyBasicIsNeverConvertedAndOnlyBadFilesNeedReplacing() = runBlocking {
        val home = Files.createTempDirectory("stem-legacy").toFile()
        try {
            val pack = StemInstall(File(home, "installed"))
            pack.publish { stage ->
                basicDownload.graphs.forEach { graph ->
                    java.io.RandomAccessFile(graph.file(stage), "rw").use { it.setLength(graph.size) }
                }
                basicDownload
            }
            assertTrue(pack.cachedBasic())
            val failure = runCatching { pack.verifyBasic(pack.root) }.exceptionOrNull()
            assertTrue(failure is OnnxPackException)
            assertNull(pack.installed())
            assertFalse(pack.cachedBasic())
            assertFalse(basicDownload.graphs.first().file(pack.download).exists())
            assertTrue(basicDownload.graphs.drop(1).all { it.file(pack.download).exists() })
        } finally {
            home.deleteRecursively()
        }
    }

    @Test fun eitherInstalledModelKeepsTheSharedEngine() {
        assertTrue(OnnxRuntimePack.keepEngine(true, false))
        assertTrue(OnnxRuntimePack.keepEngine(false, true))
        assertTrue(OnnxRuntimePack.keepEngine(true, true))
        assertFalse(OnnxRuntimePack.keepEngine(false, false))
    }

    @Test fun deviceGateAllowsTargetTvAndRefusesUnsafeConditions() {
        val targetTv = StemDeviceFacts(
            lowRamDevice = false,
            memoryClassMb = 192,
            totalRamMb = 2400L,
            availableRamMb = 950L,
            thresholdMb = 200L,
            freeStorageBytes = 500L shl 20,
            neededStorageBytes = 100L shl 20,
        )
        assertNull(stemRefusal(targetTv))
        assertNotNull(stemRefusal(targetTv.copy(lowRamDevice = true)))
        assertNotNull(stemRefusal(targetTv.copy(memoryClassMb = 96)))
        assertNotNull(stemRefusal(targetTv.copy(totalRamMb = 1500L)))
        assertNotNull(stemRefusal(targetTv.copy(availableRamMb = 500L)))
        assertNotNull(stemRefusal(targetTv.copy(freeStorageBytes = 50L shl 20)))
        val storageFailure = stemFailure("reserve", PlayerException.Io("storage"))
        assertEquals("Not enough free storage to prepare this song.", storageFailure.message)
    }
}
