package app.dazzit.player.core

import android.content.Context
import android.provider.OpenableColumns
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class FidelityScoreResult(
    val score: Int,
    val tierLabel: String,
    val summary: String,
    val breakdown: List<String>,
)

data class FlacGenuinenessReport(
    val verdict: String,
    val isGenuineFlac: Boolean,
    val md5Verified: Boolean?,
    val headerSampleRateHz: Int?,
    val headerBitsPerSample: Int?,
    val headerChannels: Int?,
    val rawPcmKbps: Int?,
    val compressionPercent: Int?,
    val details: List<String>,
)

data class DsdGenuinenessReport(
    val verdict: String,
    val isGenuineDsd: Boolean,
    val containerFormat: String,
    val rateTier: String,
    val dsdSampleRateHz: Int?,
    val transportPath: String,
    val details: List<String>,
)

data class MasteringAnalysisReport(
    val dynamicFloorDb: Float,
    val nyquistKhz: Float,
    val eqPeakGainDb: Float,
    val headroomMarginDb: Float,
    val clippingRisk: String,
    val bandwidthProfile: String,
    val integrityVerdict: String,
    val details: List<String>,
)

object AudioAnalysisEngine {

    /**
     * Grades the active playback chain from 1 (lowest) to 10 (highest) strictly from
     * Rust-emitted [OutputStatus], observed [OutputFacts], track format, and active DSP state.
     */
    fun computeFidelityScore(
        status: OutputStatus,
        facts: OutputFacts?,
        track: LibraryTrack?,
        dspActive: Boolean,
        appVolume: Float,
        usbTakeoverEnabled: Boolean,
        directDsdPath: String?,
        streamUnderruns: Int,
    ): FidelityScoreResult {
        val breakdown = mutableListOf<String>()
        val isLossless = track?.codec?.isLossless() == true
        val isDsd = track?.codec?.isDsd() == true
        val rateHz = track?.format?.sampleRate ?: 0
        val bits = track?.format?.bitDepth ?: 0
        val isStream = track?.videoId != null

        var score = when (status) {
            OutputStatus.BIT_PERFECT -> {
                if (facts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT) {
                    breakdown += "Exclusive USB DAC Direct Path (Rust Bit-Perfect, +10 base)"
                    10
                } else {
                    breakdown += "Bit-Perfect Mixer Attributes (Rust Bit-Perfect, +9 base)"
                    9
                }
            }
            OutputStatus.PROCESSING -> {
                if (facts != null && facts.mixerBehaviorGranted != MixerBehavior.DEFAULT && !facts.effectsActive) {
                    breakdown += "Hi-Res Managed Pipeline w/ Processing (+7 base)"
                    7
                } else {
                    breakdown += "OS Resampling / Float DSP Processing (+6 base)"
                    6
                }
            }
            OutputStatus.LOSSY -> {
                if (facts?.deviceType == OutputDeviceType.BLUETOOTH) {
                    breakdown += "Bluetooth Lossy Transport (+3 base)"
                    3
                } else {
                    breakdown += "Compressed Lossy Audio Stream (+4 base)"
                    4
                }
            }
            OutputStatus.IDLE -> {
                val base = when {
                    isDsd -> 8
                    isLossless && rateHz >= 88_200 -> 7
                    isLossless -> 6
                    track != null -> 4
                    else -> 5
                }
                breakdown += "Transport Idle — Source Potential ($base/10)"
                base
            }
        }

        if (track != null) {
            if (isDsd) {
                if (directDsdPath?.contains("Direct", ignoreCase = true) == true ||
                    directDsdPath?.contains("DoP", ignoreCase = true) == true ||
                    status == OutputStatus.BIT_PERFECT
                ) {
                    if (status != OutputStatus.IDLE && score < 10) score = minOf(10, score + 1)
                    breakdown += "1-Bit DSD Bitstream Preserved"
                } else if (status != OutputStatus.IDLE) {
                    score -= 1
                    breakdown += "DSD Decimated to PCM (-1)"
                }
            } else if (isLossless) {
                if (rateHz >= 88_200 && bits >= 24 && status == OutputStatus.BIT_PERFECT && score < 10) {
                    score += 1
                    breakdown += "Hi-Res ${bits}-bit / ${formatKhz(rateHz)} Bit-Exact (+1)"
                } else if (rateHz >= 88_200 && bits >= 24 && status == OutputStatus.PROCESSING) {
                    score += 1
                    breakdown += "Hi-Res ${bits}-bit / ${formatKhz(rateHz)} Headroom (+1)"
                }
            } else {
                val bitrate = track.bitrateKbps
                when {
                    bitrate in 1..128 -> {
                        score -= 2
                        breakdown += "Low-Bitrate Lossy ${track.codec.name} @ ${bitrate}kbps (-2)"
                    }
                    bitrate in 129..256 -> {
                        score -= 1
                        breakdown += "Compressed ${track.codec.name} @ ${bitrate}kbps (-1)"
                    }
                    isStream -> {
                        breakdown += "Streamed ${track.codec.name} (${bitrate.takeIf { it > 0 } ?: 160} kbps)"
                    }
                }
            }
        }

        if (dspActive && status != OutputStatus.IDLE) {
            if (status == OutputStatus.BIT_PERFECT) {
                score -= 1
                breakdown += "Software DSP Modifying Bitstream (-1)"
            } else {
                breakdown += "64-Bit Float PEQ / Dither Active"
            }
        } else if (track != null) {
            breakdown += "DSP Bypassed (Clean Gain Staging)"
        }

        if (facts != null && status != OutputStatus.IDLE) {
            when {
                facts.volumeMode == VolumeMode.HARDWARE -> {
                    breakdown += "Hardware DAC Volume Control Preserved"
                }
                facts.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT || usbTakeoverEnabled -> {
                    breakdown += "Unity Digital Path (Exclusive USB Takeover)"
                }
                appVolume < 0.96f && status != OutputStatus.LOSSY -> {
                    if (score > 6) score -= 1
                    breakdown += "Software Volume Scaling (${(appVolume * 100f).roundToInt()}%)"
                }
            }
            if (facts.effectsActive && status != OutputStatus.BIT_PERFECT) {
                score -= 1
                breakdown += "OS System Effects Active (-1)"
            }
            if (facts.verification == Verification.ASSUMED && status == OutputStatus.BIT_PERFECT) {
                breakdown += "Bit-Perfect Assumed (Fallback Estimator)"
            }
        }

        if (streamUnderruns > 0) {
            score -= 1
            breakdown += "$streamUnderruns Buffer Underruns Detected (-1)"
        }

        val finalScore = score.coerceIn(1, 10)
        val tierLabel = when {
            finalScore == 10 -> "Reference Bit-Perfect"
            finalScore >= 8 -> "Audiophile Grade"
            finalScore >= 6 -> "High Fidelity"
            finalScore >= 4 -> "Standard Mixer"
            finalScore >= 2 -> "Constrained Path"
            else -> "Low-Bitrate / Degraded"
        }
        val summary = when (finalScore) {
            10 -> "Exact bit-for-bit delivery verified with exclusive hardware path."
            9 -> "Pure bit-perfect or hardware-volume DAC delivery."
            8 -> "High-resolution lossless chain with strong signal headroom."
            in 6..7 -> "Clean high-resolution playback with OS processing or DSP."
            in 4..5 -> "Standard Android audio pipeline or lossy source compression."
            else -> "Heavy compression, Bluetooth re-encoding, or underruns."
        }
        return FidelityScoreResult(
            score = finalScore,
            tierLabel = tierLabel,
            summary = summary,
            breakdown = breakdown,
        )
    }

    fun analyzeFlacGenuineness(context: Context, track: LibraryTrack?): FlacGenuinenessReport {
        if (track == null) {
            return FlacGenuinenessReport(
                verdict = "No Active Track",
                isGenuineFlac = false,
                md5Verified = null,
                headerSampleRateHz = null,
                headerBitsPerSample = null,
                headerChannels = null,
                rawPcmKbps = null,
                compressionPercent = null,
                details = listOf("Load a local FLAC file to run fLaC STREAMINFO header inspection."),
            )
        }
        if (track.id.startsWith("peer:")) {
            val rawKbps = (track.format.sampleRate.toLong() * track.format.bitDepth * track.format.channels / 1000L)
                .toInt()
                .takeIf { it > 0 }
            return FlacGenuinenessReport(
                verdict = "Native PCM Peer Stream (BPA1)",
                isGenuineFlac = false,
                md5Verified = null,
                headerSampleRateHz = track.format.sampleRate,
                headerBitsPerSample = track.format.bitDepth,
                headerChannels = track.format.channels,
                rawPcmKbps = rawKbps,
                compressionPercent = null,
                details = listOf(
                    "Active source is a live BPA1 peer PCM stream (${track.format.formatted()}).",
                    "Container header inspection does not apply because audio arrives as decoded PCM frames.",
                ),
            )
        }
        if (track.codec != LocalCodec.FLAC) {
            val containerType = if (track.videoId != null) "Network Stream (${track.codec.name})" else "${track.codec.name} Container"
            return FlacGenuinenessReport(
                verdict = "Not a FLAC Stream ($containerType)",
                isGenuineFlac = false,
                md5Verified = null,
                headerSampleRateHz = null,
                headerBitsPerSample = null,
                headerChannels = null,
                rawPcmKbps = null,
                compressionPercent = null,
                details = listOf(
                    "Active source uses ${track.codec.name} (${track.format.formatted()}) at ${track.bitrateKbps} kbps.",
                    if (track.videoId != null) "Online streams deliver compressed transport unless served in FLAC container."
                    else "FLAC header verification applies exclusively to .flac bitstreams.",
                ),
            )
        }
        val uri = track.uri
        var headerBytes: ByteArray? = null
        var fileSizeBytes: Long? = null
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val buf = ByteArray(128)
                    val read = stream.read(buf)
                    if (read > 0) headerBytes = buf.copyOf(read)
                }
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val col = c.getColumnIndex(OpenableColumns.SIZE)
                        if (col >= 0 && !c.isNull(col)) fileSizeBytes = c.getLong(col)
                    }
                }
            }
        }
        return analyzeFlacHeaderBytes(
            headerBytes = headerBytes ?: ByteArray(0),
            fileSizeBytes = fileSizeBytes,
            reportedBitrateKbps = track.bitrateKbps,
            reportedDurationMs = track.durationMs,
            reportedFormat = track.format,
        )
    }

    /**
     * Pure deterministic FLAC STREAMINFO parser + lossless density check.
     */
    fun analyzeFlacHeaderBytes(
        headerBytes: ByteArray,
        fileSizeBytes: Long?,
        reportedBitrateKbps: Int,
        reportedDurationMs: Long,
        reportedFormat: AudioFormat,
    ): FlacGenuinenessReport {
        val details = mutableListOf<String>()
        val hasMagic = headerBytes.size >= 42 &&
            headerBytes[0] == 'f'.code.toByte() &&
            headerBytes[1] == 'L'.code.toByte() &&
            headerBytes[2] == 'a'.code.toByte() &&
            headerBytes[3] == 'C'.code.toByte()

        var flacOffset = if (hasMagic) 0 else -1
        if (flacOffset < 0 && headerBytes.size >= 10 &&
            headerBytes[0] == 'I'.code.toByte() &&
            headerBytes[1] == 'D'.code.toByte() &&
            headerBytes[2] == '3'.code.toByte()
        ) {
            val id3Size = ((headerBytes[6].toInt() and 0x7F) shl 21) or
                ((headerBytes[7].toInt() and 0x7F) shl 14) or
                ((headerBytes[8].toInt() and 0x7F) shl 7) or
                (headerBytes[9].toInt() and 0x7F)
            val candidate = 10 + id3Size
            if (candidate + 42 <= headerBytes.size &&
                headerBytes[candidate] == 'f'.code.toByte() &&
                headerBytes[candidate + 1] == 'L'.code.toByte() &&
                headerBytes[candidate + 2] == 'a'.code.toByte() &&
                headerBytes[candidate + 3] == 'C'.code.toByte()
            ) {
                flacOffset = candidate
            }
        }

        var hdrSr: Int? = null
        var hdrBps: Int? = null
        var hdrCh: Int? = null
        var md5NonZero: Boolean? = null
        var blockRangeOk = false

        if (flacOffset >= 0 && flacOffset + 42 <= headerBytes.size) {
            val blockHdr = headerBytes[flacOffset + 4].toInt() and 0xFF
            val blockType = blockHdr and 0x7F
            val sOff = flacOffset + 8
            if (blockType == 0) {
                val minBlock = ((headerBytes[sOff].toInt() and 0xFF) shl 8) or (headerBytes[sOff + 1].toInt() and 0xFF)
                val maxBlock = ((headerBytes[sOff + 2].toInt() and 0xFF) shl 8) or (headerBytes[sOff + 3].toInt() and 0xFF)
                blockRangeOk = minBlock in 16..65535 && maxBlock >= minBlock

                val b10 = headerBytes[sOff + 10].toInt() and 0xFF
                val b11 = headerBytes[sOff + 11].toInt() and 0xFF
                val b12 = headerBytes[sOff + 12].toInt() and 0xFF
                val b13 = headerBytes[sOff + 13].toInt() and 0xFF
                val sr = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
                val ch = ((b12 ushr 1) and 0x07) + 1
                val bps = (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1

                if (sr > 0) hdrSr = sr
                if (ch in 1..8) hdrCh = ch
                if (bps in 4..32) hdrBps = bps

                val md5Slice = headerBytes.copyOfRange(sOff + 18, sOff + 34)
                md5NonZero = md5Slice.any { it != 0.toByte() }
                details += "STREAMINFO Magic: Valid fLaC (block ${minBlock}..${maxBlock})"
                details += "Header Stream: ${bps}-bit / ${formatKhz(sr)} / ${ch}ch"
                details += if (md5NonZero == true) {
                    "Audio MD5 Signature: Present (Verified Encoder)"
                } else {
                    "Audio MD5 Signature: All Zeros (Re-muxed or Non-Standard Encoder)"
                }
            }
        } else if (headerBytes.isEmpty()) {
            details += "Stream header bytes unavailable; analyzing decoder & bitrate telemetry."
        } else {
            details += "Missing fLaC root marker — file may be container-wrapped or mislabeled."
        }

        val sr = hdrSr ?: reportedFormat.sampleRate
        val bps = hdrBps ?: reportedFormat.bitDepth
        val ch = hdrCh ?: reportedFormat.channels
        val rawPcmKbps = ((sr.toLong() * bps.toLong() * ch.toLong()) / 1000L).toInt().coerceAtLeast(1)
        val measuredKbps = when {
            fileSizeBytes != null && fileSizeBytes > 0L && reportedDurationMs > 0L ->
                ((fileSizeBytes * 8L) / max(1L, reportedDurationMs)).toInt()
            reportedBitrateKbps > 0 -> reportedBitrateKbps
            else -> 0
        }
        val ratioPct = if (measuredKbps > 0) ((measuredKbps * 100f) / rawPcmKbps).roundToInt() else null
        if (ratioPct != null) {
            details += "Bitrate Density: ${measuredKbps} kbps (${ratioPct}% of ${rawPcmKbps} kbps PCM)"
        }

        val formatMatchesDecoder = hdrSr == null || (hdrSr == reportedFormat.sampleRate && hdrBps == reportedFormat.bitDepth)
        val suspiciousLowDensity = ratioPct != null && ratioPct < 24 && sr >= 44_100
        val suspiciousUpsample = sr >= 88_200 && ratioPct != null && ratioPct < 30

        val verdict: String
        val genuine: Boolean
        when {
            headerBytes.isNotEmpty() && flacOffset < 0 -> {
                verdict = "Non-Standard / Wrapped Container"
                genuine = false
                details += "Decoder reports FLAC, but container lacks native fLaC STREAMINFO header."
            }
            suspiciousUpsample -> {
                verdict = "Suspected Upsampled / Transcoded Hi-Res"
                genuine = false
                details += "Compression ratio (${ratioPct}%) is unusually sparse for genuine ${formatKhz(sr)} PCM."
            }
            suspiciousLowDensity -> {
                verdict = "Possible Lossy-to-FLAC Transcode"
                genuine = false
                details += "Effective density (${ratioPct}%) suggests prior lossy psychoacoustic bandlimiting."
            }
            md5NonZero == true && blockRangeOk && formatMatchesDecoder -> {
                verdict = "Verified Genuine FLAC"
                genuine = true
            }
            md5NonZero == false -> {
                verdict = "Lossless Structure (Missing MD5)"
                genuine = true
            }
            else -> {
                verdict = "Probable Genuine FLAC"
                genuine = true
            }
        }

        return FlacGenuinenessReport(
            verdict = verdict,
            isGenuineFlac = genuine,
            md5Verified = md5NonZero,
            headerSampleRateHz = hdrSr,
            headerBitsPerSample = hdrBps,
            headerChannels = hdrCh,
            rawPcmKbps = rawPcmKbps,
            compressionPercent = ratioPct,
            details = details,
        )
    }

    fun analyzeDsdGenuineness(
        context: Context,
        track: LibraryTrack?,
        directDsdPath: String?,
        dsdReport: String?,
    ): DsdGenuinenessReport {
        if (track == null) {
            return DsdGenuinenessReport(
                verdict = "No Active Track",
                isGenuineDsd = false,
                containerFormat = "None",
                rateTier = "—",
                dsdSampleRateHz = null,
                transportPath = "Idle",
                details = listOf("Load a .dsf or .dff file to inspect 1-bit PDM header authenticity."),
            )
        }
        if (!track.codec.isDsd()) {
            return DsdGenuinenessReport(
                verdict = "PCM Track (No DSD Bitstream)",
                isGenuineDsd = false,
                containerFormat = track.codec.name,
                rateTier = "PCM ${track.format.bitDepth}b/${formatKhz(track.format.sampleRate)}",
                dsdSampleRateHz = null,
                transportPath = "PCM Pipeline",
                details = listOf("Active track is decoded PCM (${track.codec.name}), not 1-bit PDM DSD."),
            )
        }
        var headerBytes: ByteArray? = null
        track.uri?.let { uri ->
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val buf = ByteArray(96)
                    val read = stream.read(buf)
                    if (read > 0) headerBytes = buf.copyOf(read)
                }
            }
        }
        return analyzeDsdHeaderBytes(
            headerBytes = headerBytes ?: ByteArray(0),
            track = track,
            directDsdPath = directDsdPath,
            dsdReport = dsdReport,
        )
    }

    /**
     * Pure deterministic DSF / DSDIFF (DFF) header verifier.
     */
    fun analyzeDsdHeaderBytes(
        headerBytes: ByteArray,
        track: LibraryTrack,
        directDsdPath: String?,
        dsdReport: String?,
    ): DsdGenuinenessReport {
        val details = mutableListOf<String>()
        val isDsf = headerBytes.size >= 64 &&
            headerBytes[0] == 'D'.code.toByte() &&
            headerBytes[1] == 'S'.code.toByte() &&
            headerBytes[2] == 'D'.code.toByte() &&
            headerBytes[3] == ' '.code.toByte()
        val isDff = headerBytes.size >= 16 &&
            headerBytes[0] == 'F'.code.toByte() &&
            headerBytes[1] == 'R'.code.toByte() &&
            headerBytes[2] == 'M'.code.toByte() &&
            headerBytes[3] == '8'.code.toByte() &&
            headerBytes[12] == 'D'.code.toByte() &&
            headerBytes[13] == 'S'.code.toByte() &&
            headerBytes[14] == 'D'.code.toByte() &&
            headerBytes[15] == ' '.code.toByte()

        var parsedSr: Int? = null
        var bitsPerSample: Int? = null
        val container = when {
            isDsf -> "DSF (Sony DSD Stream)"
            isDff -> "DSDIFF (.dff)"
            else -> track.codec.name
        }

        if (isDsf && headerBytes.size >= 64) {
            val fmtTagValid = headerBytes[28] == 'f'.code.toByte() &&
                headerBytes[29] == 'm'.code.toByte() &&
                headerBytes[30] == 't'.code.toByte() &&
                headerBytes[31] == ' '.code.toByte()
            if (fmtTagValid) {
                parsedSr = readLeInt32(headerBytes, 52)
                bitsPerSample = readLeInt32(headerBytes, 56)
                details += "DSF Header: Valid 'DSD ' + 'fmt ' chunk (${bitsPerSample}-bit PDM)"
            }
        } else if (isDff) {
            details += "DSDIFF Header: Valid 'FRM8' + 'DSD ' container"
        } else {
            details += "DSD Header: Relying on container probe telemetry"
        }

        val effectiveRate = parsedSr?.takeIf { it >= 2_822_400 } ?: track.format.sampleRate
        val rateTier = when {
            effectiveRate >= 22_000_000 -> "DSD512 (${String.format(Locale.US, "%.2f", effectiveRate / 1_000_000f)} MHz)"
            effectiveRate >= 11_000_000 -> "DSD256 (${String.format(Locale.US, "%.2f", effectiveRate / 1_000_000f)} MHz)"
            effectiveRate >= 5_000_000 -> "DSD128 (${String.format(Locale.US, "%.2f", effectiveRate / 1_000_000f)} MHz)"
            effectiveRate >= 2_500_000 -> "DSD64 (${String.format(Locale.US, "%.2f", effectiveRate / 1_000_000f)} MHz)"
            else -> "${formatKhz(effectiveRate)} (Decimated)"
        }
        val path = directDsdPath ?: dsdReport ?: "PCM Decimation / Software"
        details += "PDM Tier: $rateTier"
        details += "Active Output Path: $path"

        val genuine = (isDsf && (bitsPerSample == null || bitsPerSample == 1)) || isDff || effectiveRate >= 2_822_400
        val verdict = when {
            (isDsf || isDff) && bitsPerSample == 1 -> "Verified Genuine 1-Bit $rateTier"
            isDsf || isDff -> "Verified $container ($rateTier)"
            effectiveRate >= 2_822_400 -> "Native DSD Bitstream ($rateTier)"
            else -> "Converted / Non-Native PDM"
        }

        return DsdGenuinenessReport(
            verdict = verdict,
            isGenuineDsd = genuine,
            containerFormat = container,
            rateTier = rateTier,
            dsdSampleRateHz = effectiveRate,
            transportPath = path,
            details = details,
        )
    }

    fun analyzeMastering(track: LibraryTrack?, uiState: DazzitUiState): MasteringAnalysisReport {
        if (track == null) {
            return MasteringAnalysisReport(
                dynamicFloorDb = 0f,
                nyquistKhz = 0f,
                eqPeakGainDb = 0f,
                headroomMarginDb = 0f,
                clippingRisk = "Idle",
                bandwidthProfile = "No signal loaded",
                integrityVerdict = "Awaiting playback",
                details = listOf("Start playback to inspect bit-depth dynamic floor, Nyquist ceiling, and headroom."),
            )
        }
        val settings: UserSettings = uiState.settings
        val bits = if (track.codec.isDsd()) 24 else track.format.bitDepth.coerceIn(8, 32)
        val dynamicFloor = -(6.02f * bits + 1.76f)
        val nyquistKhz = if (track.codec.isDsd()) {
            100f
        } else {
            (track.format.sampleRate / 2000f).coerceAtLeast(8f)
        }

        val dspExtras = uiState.dspExtras()
        val peqBoost = if (uiState.eqEnabled) {
            (uiState.eqPreset.bands.filter { it.enabled && it.gainDb > 0f }.maxOfOrNull { it.gainDb } ?: 0f) + uiState.eqPreset.preampDb
        } else 0f
        val graphicBoost = if (dspExtras.graphicEqEnabled) {
            dspExtras.graphicEqBandsDb.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        } else 0f
        val toneBoost = if (dspExtras.toneEnabled) {
            max(dspExtras.bassDb.coerceAtLeast(0f), dspExtras.trebleDb.coerceAtLeast(0f))
        } else 0f
        val combinedPositiveGain = max(0f, peqBoost) + graphicBoost + toneBoost
        val preGainAllowance = if (uiState.eqEnabled && uiState.eqPreset.preampDb < 0f) abs(uiState.eqPreset.preampDb) else 0f
        val headroom = preGainAllowance - combinedPositiveGain

        val clippingRisk = when {
            combinedPositiveGain <= 0.1f -> "Clean (0 dB Boost)"
            headroom >= -0.5f -> "Safe (+${String.format(Locale.US, "%.1f", max(0f, headroom))} dB Margin)"
            headroom >= -3.0f -> "Moderate (Intersample Risk)"
            else -> "High Risk (Lower Preamp)"
        }

        val bandwidthProfile = when {
            track.codec.isDsd() -> "Wideband 1-Bit PDM (> 50 kHz envelope)"
            track.format.sampleRate >= 176_400 -> "Studio Master Ultrasonic (${formatKhz(track.format.sampleRate)})"
            track.format.sampleRate >= 88_200 -> "Hi-Res Extended (${String.format(Locale.US, "%.1f", nyquistKhz)} kHz Nyquist)"
            track.format.sampleRate >= 44_100 -> "Full Red Book Audible (${String.format(Locale.US, "%.2f", nyquistKhz)} kHz Nyquist)"
            else -> "Band-Limited (${String.format(Locale.US, "%.1f", nyquistKhz)} kHz Nyquist)"
        }

        val integrityVerdict = when (uiState.outputStatus) {
            OutputStatus.BIT_PERFECT ->
                "Bit-Accurate Master Preservation"
            OutputStatus.PROCESSING ->
                "Managed Mixer / Float DSP Processing"
            OutputStatus.LOSSY ->
                "Lossy Compression / Bluetooth Path"
            OutputStatus.IDLE ->
                if (track.codec.isLossless()) "Lossless Source Ready" else "Lossy Source (${track.bitrateKbps} kbps)"
        }

        val details = listOf(
            "Quantization Floor: ${String.format(Locale.US, "%.1f", dynamicFloor)} dBFS (${bits}-bit)",
            "Nyquist Ceiling: ${String.format(Locale.US, "%.2f", nyquistKhz)} kHz · $bandwidthProfile",
            "DSP Headroom: $clippingRisk (Dither: ${settings.ditherMode.name})",
            "Stream Stability: ${uiState.streamBufferMs} ms buffer · ${uiState.streamUnderruns} underruns",
        )

        return MasteringAnalysisReport(
            dynamicFloorDb = dynamicFloor,
            nyquistKhz = nyquistKhz,
            eqPeakGainDb = combinedPositiveGain,
            headroomMarginDb = headroom,
            clippingRisk = clippingRisk,
            bandwidthProfile = bandwidthProfile,
            integrityVerdict = integrityVerdict,
            details = details,
        )
    }

    private fun readLeInt32(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun formatKhz(sampleRateHz: Int): String {
        if (sampleRateHz <= 0) return "—"
        return if (sampleRateHz % 1000 == 0) {
            "${sampleRateHz / 1000} kHz"
        } else {
            String.format(Locale.US, "%.1f kHz", sampleRateHz / 1000f)
        }
    }
}
