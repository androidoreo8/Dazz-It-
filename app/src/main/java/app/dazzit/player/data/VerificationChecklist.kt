package app.dazzit.player.data

enum class VerificationPhase(
    val code: String,
    val title: String,
    val subtitle: String,
) {
    P3_USB_PCM(
        code = "P3",
        title = "Tier B USB PCM",
        subtitle = "Direct UAC2 stream & endurance",
    ),
    P3_5_DSD(
        code = "P3.5",
        title = "Native & DoP DSD",
        subtitle = "Raw UAC2 DSD64 & DoP fallback",
    ),
    P4_1_STREAMING(
        code = "P4.1",
        title = "Streaming & Opus",
        subtitle = "Catalog, OAuth, Opus & cache",
    ),
}

enum class CheckResult(val label: String) {
    PENDING("Pending"),
    PASSED("Passed"),
    FAILED("Failed");

    fun next(): CheckResult = when (this) {
        PENDING -> PASSED
        PASSED -> FAILED
        FAILED -> PENDING
    }

    companion object {
        fun fromStoredName(raw: String?): CheckResult =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class LiveSignalState {
    READY,
    AWAITING,
    BLOCKED,
}

data class LiveSignal(
    val state: LiveSignalState,
    val label: String,
)

data class VerificationCheckItem(
    val id: String,
    val phase: VerificationPhase,
    val title: String,
    val criteria: String,
    val ownerBenchVerified: Boolean = false,
)

data class VerificationTelemetry(
    val rustAuthorityActive: Boolean,
    val rustHello: String,
    val deviceModel: String,
    val androidSdk: Int,
    val usbDacName: String?,
    val usbSupportedRatesHz: List<Int>,
    val usbHasRawDsdAlt: Boolean,
    val usbHasHardwareVolume: Boolean,
    val opusReport: String,
    val oauthSignedIn: Boolean,
    val oauthModeLabel: String,
    val savedSongCount: Int,
)

object VerificationCatalog {
    val items: List<VerificationCheckItem> = listOf(
        // P3 — Tier B USB PCM
        VerificationCheckItem(
            id = "p3_live_pcm_playback",
            phase = VerificationPhase.P3_USB_PCM,
            title = "Live Tier B USB PCM playback",
            criteria = "Play local lossless audio over direct USB with clean audio and zero packet errors.",
            ownerBenchVerified = true,
        ),
        VerificationCheckItem(
            id = "p3_high_rate_pcm_flac",
            phase = VerificationPhase.P3_USB_PCM,
            title = "High-rate PCM & FLAC gate",
            criteria = "Verify 96k/192k/384k/768k PCM output and Bit-Perfect dropping to Processing when EQ enables.",
            ownerBenchVerified = true,
        ),
        VerificationCheckItem(
            id = "p3_hw_volume_hotplug",
            phase = VerificationPhase.P3_USB_PCM,
            title = "UAC2 hardware volume & hot-plug",
            criteria = "Verify Feature Unit left/right gain and clean DAC handoff back to Android on pause.",
            ownerBenchVerified = true,
        ),
        VerificationCheckItem(
            id = "p3_rate_change_endurance",
            phase = VerificationPhase.P3_USB_PCM,
            title = "Rate switch & 10m endurance",
            criteria = "Switch 44.1k to 96k cleanly and run a 10-minute pause and resume session without drift.",
        ),
        VerificationCheckItem(
            id = "p3_audiotrack_fallback",
            phase = VerificationPhase.P3_USB_PCM,
            title = "AudioTrack fallback & user notice",
            criteria = "Deny USB or play unsupported format and verify fallback to Android audio with notice.",
        ),

        // P3.5 — Native & DoP DSD
        VerificationCheckItem(
            id = "p35_native_dsd64",
            phase = VerificationPhase.P3_5_DSD,
            title = "Physical Native DSD64 playback",
            criteria = "Grant consent and play stereo DSD64 on raw UAC2 alt with clean output.",
            ownerBenchVerified = true,
        ),
        VerificationCheckItem(
            id = "p35_dop_dsd64",
            phase = VerificationPhase.P3_5_DSD,
            title = "DoP DSD64 carrier & PCM fallback",
            criteria = "Verify 176.4 kHz DoP carrier routing and PCM decimation fallback under active EQ.",
            ownerBenchVerified = true,
        ),

        // P4.1 — YouTube Music & Opus
        VerificationCheckItem(
            id = "p41_guest_discover",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Guest search & discovery",
            criteria = "Search and play catalog tracks as guest with Lossy fidelity status shown.",
        ),
        VerificationCheckItem(
            id = "p41_oauth_liked",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "OAuth sign-in & Liked",
            criteria = "Sign in via browser or Play Services, verify Liked loads, and confirm guest reset.",
        ),
        VerificationCheckItem(
            id = "p41_opus_decode",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Opus PCM decode verification",
            criteria = "Play an Opus stream and verify Settings shows a decoded sample rate.",
        ),
        VerificationCheckItem(
            id = "p41_range_seek_buffer",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Buffer modes & seek",
            criteria = "Test Auto, Ahead, and Full Song modes while seeking mid-buffer without incomplete saves.",
        ),
        VerificationCheckItem(
            id = "p41_offline_saved_cache",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Offline Saved & eviction",
            criteria = "Play a Saved track in airplane mode and confirm Cache Limit eviction works cleanly.",
        ),
        VerificationCheckItem(
            id = "p41_prefer_local_mixed_queue",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Prefer Local & Mixed Queue",
            criteria = "Confirm Prefer Local favors matching local lossless tracks and Mixed Queue gates queueing.",
        ),
        VerificationCheckItem(
            id = "beta_liquid_glass_perf",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Liquid Glass & transparency slider",
            criteria = "Open player and queue with Liquid Glass on, test transparency slider (20–100%), and verify Performance Mode freezes motion and blur.",
        ),
        VerificationCheckItem(
            id = "beta_shells_contrast_compact",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Daxx, Obby & Pixel contrast",
            criteria = "Check bright and dark themes, hidden status bar battery strip, Pixel taskbar with a track loaded, and solid surface mode.",
        ),
        VerificationCheckItem(
            id = "beta_dap_routing_mixxit",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "DAP phone outs & Mixxit!",
            criteria = "Test all wired sockets on your DAP, verify Mixxit! skips trailing dead air and overlaps cleanly when two decoders are available.",
        ),
        VerificationCheckItem(
            id = "beta_folders_artwork_sdcard",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Folders, covers & SD recovery",
            criteria = "Verify hierarchical folder drill-down, missing cover recovery after rescan, and library and playlist survival after card eject.",
        ),
        VerificationCheckItem(
            id = "beta_lyrics_sync_speed_pitch",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Lyrics, Smart Sync & Speed and Pitch",
            criteria = "Test intro hold guard, Stop Smart Sync button, per-track offset, and Speed & Pitch swipebar control.",
        ),
        VerificationCheckItem(
            id = "beta_earmagination_autopeq",
            phase = VerificationPhase.P4_1_STREAMING,
            title = "Earmagination Auto-PEQ",
            criteria = "Pick two models locked to one reviewer database, verify dual graph, auto-preamp, bit-perfect warning, and persistent return pill.",
        ),
    )

    fun itemsFor(phase: VerificationPhase): List<VerificationCheckItem> =
        items.filter { it.phase == phase }

    fun liveSignalFor(itemId: String, telemetry: VerificationTelemetry): LiveSignal? = when (itemId) {
        "p3_live_pcm_playback", "p3_high_rate_pcm_flac" -> when {
            !telemetry.rustAuthorityActive -> LiveSignal(LiveSignalState.BLOCKED, "Rust core absent")
            telemetry.usbDacName != null -> LiveSignal(LiveSignalState.READY, "DAC: ${telemetry.usbDacName}")
            else -> LiveSignal(LiveSignalState.AWAITING, "Connect USB DAC")
        }
        "p3_hw_volume_hotplug" -> when {
            telemetry.usbDacName != null && telemetry.usbHasHardwareVolume ->
                LiveSignal(LiveSignalState.READY, "HW volume ready")
            telemetry.usbDacName != null ->
                LiveSignal(LiveSignalState.AWAITING, "Read descriptors")
            else -> LiveSignal(LiveSignalState.AWAITING, "No USB DAC")
        }
        "p35_native_dsd64" -> when {
            !telemetry.rustAuthorityActive -> LiveSignal(LiveSignalState.BLOCKED, "Rust core absent")
            telemetry.usbHasRawDsdAlt -> LiveSignal(LiveSignalState.READY, "Raw DSD ready")
            else -> LiveSignal(LiveSignalState.AWAITING, "DSD alt pending")
        }
        "p35_dop_dsd64" -> when {
            176_400 in telemetry.usbSupportedRatesHz -> LiveSignal(LiveSignalState.READY, "176.4k supported")
            else -> LiveSignal(LiveSignalState.AWAITING, "176.4k pending")
        }
        "p41_oauth_liked" -> when {
            telemetry.oauthSignedIn -> LiveSignal(LiveSignalState.READY, "Signed in (${telemetry.oauthModeLabel})")
            else -> LiveSignal(LiveSignalState.AWAITING, "Guest (${telemetry.oauthModeLabel})")
        }
        "p41_opus_decode" -> when {
            telemetry.opusReport.startsWith("Decoded") -> LiveSignal(LiveSignalState.READY, telemetry.opusReport)
            else -> LiveSignal(LiveSignalState.AWAITING, telemetry.opusReport)
        }
        "p41_offline_saved_cache" -> when {
            telemetry.savedSongCount > 0 -> LiveSignal(LiveSignalState.READY, "${telemetry.savedSongCount} saved")
            else -> LiveSignal(LiveSignalState.AWAITING, "0 saved tracks")
        }
        else -> null
    }

    fun formatMarkdownReport(
        storedResults: Map<String, String>,
        telemetry: VerificationTelemetry,
    ): String = buildString {
        val passedCount = items.count { CheckResult.fromStoredName(storedResults[it.id]) == CheckResult.PASSED }
        val failedCount = items.count { CheckResult.fromStoredName(storedResults[it.id]) == CheckResult.FAILED }
        appendLine("## Dazz It! Device Verification Report")
        appendLine("- **Device:** ${telemetry.deviceModel} (Android API ${telemetry.androidSdk})")
        appendLine(
            "- **Fidelity Authority:** " +
                if (telemetry.rustAuthorityActive) "Rust `fidelity.rs` (${telemetry.rustHello})"
                else "Fallback mode — native Rust library absent (Bit-Perfect disabled)"
        )
        appendLine(
            "- **USB DAC:** ${telemetry.usbDacName ?: "None detected"}" +
                if (telemetry.usbSupportedRatesHz.isNotEmpty()) {
                    ", rates: ${telemetry.usbSupportedRatesHz.joinToString(", ") { "${it / 1000.0}k" }}"
                } else ""
        )
        appendLine("- **Opus Report:** ${telemetry.opusReport}")
        appendLine("- **OAuth Mode:** ${telemetry.oauthModeLabel}, signedIn=${telemetry.oauthSignedIn}, savedSongs=${telemetry.savedSongCount}")
        appendLine("- **Summary:** $passedCount passed, $failedCount failed, ${items.size - passedCount - failedCount} pending")
        appendLine()
        for (phase in VerificationPhase.entries) {
            appendLine("### ${phase.code} — ${phase.title}")
            for (item in itemsFor(phase)) {
                val res = CheckResult.fromStoredName(storedResults[item.id])
                val box = when (res) {
                    CheckResult.PASSED -> "[x]"
                    CheckResult.FAILED -> "[!]"
                    CheckResult.PENDING -> "[ ]"
                }
                val benchTag = if (item.ownerBenchVerified && res == CheckResult.PENDING) " *(TP65 bench verified)*" else ""
                val live = liveSignalFor(item.id, telemetry)?.let { " *(live: ${it.label})*" }.orEmpty()
                appendLine("- $box **${item.title}** (${res.label})$benchTag$live")
            }
            appendLine()
        }
    }.trimEnd()
}
