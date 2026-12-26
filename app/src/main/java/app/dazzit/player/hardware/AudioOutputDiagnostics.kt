package app.dazzit.player.hardware

import android.media.AudioDeviceInfo

/** Minimal Android output port observation for pure route diagnostics. */
data class OutputPortSnapshot(
    val id: Int,
    val type: Int,
    val label: String = "",
)

enum class RouteMatchState {
    UNSPECIFIED,
    SYSTEM_ROUTED,
    PENDING_OR_UNKNOWN,
    MATCHED,
    MISMATCH,
}

enum class WiredPortTopology {
    NONE,
    SINGLE_LOGICAL_PORT,
    MULTIPLE_PORTS,
}

/**
 * Pure comparison of requested vs. actual Android media output routes and visible wired/line ports.
 * Never infers physical jack sizes (e.g., 3.5 mm / 4.4 mm) from Android device types or labels.
 */
data class AudioRouteDiagnostic(
    val requestedDeviceId: Int?,
    val actualDeviceId: Int?,
    val routeMatch: RouteMatchState,
    val requestedPortVisible: Boolean,
    val actualPortVisible: Boolean,
    val wiredPorts: List<OutputPortSnapshot>,
    val visibleWiredPortIds: Set<Int>,
    val wiredTopology: WiredPortTopology,
    val singleLogicalWiredPort: Boolean,
    val addedWiredPortIds: List<Int>,
    val removedWiredPortIds: List<Int>,
    val reconnectedWiredPortIds: List<Int>,
    val disconnectedWiredPortIds: Set<Int>,
    val summary: String,
)

fun diagnoseAudioRoute(
    visiblePorts: List<OutputPortSnapshot>,
    requestedDeviceId: Int? = null,
    actualDeviceId: Int? = null,
    previous: AudioRouteDiagnostic? = null,
): AudioRouteDiagnostic {
    val ports = visiblePorts.distinctBy { it.id }
    val portIds = ports.mapTo(HashSet()) { it.id }
    val wiredPorts = ports.filter { isWiredPort(it.type) }.sortedBy { it.id }
    val wiredIds = wiredPorts.mapTo(LinkedHashSet()) { it.id }

    val routeMatch = when {
        requestedDeviceId == null && actualDeviceId == null -> RouteMatchState.UNSPECIFIED
        requestedDeviceId == null -> RouteMatchState.SYSTEM_ROUTED
        actualDeviceId == null -> RouteMatchState.PENDING_OR_UNKNOWN
        requestedDeviceId == actualDeviceId -> RouteMatchState.MATCHED
        else -> RouteMatchState.MISMATCH
    }
    val requestedVisible = requestedDeviceId != null && requestedDeviceId in portIds
    val actualVisible = actualDeviceId != null && actualDeviceId in portIds

    val wiredTopology = when (wiredPorts.size) {
        0 -> WiredPortTopology.NONE
        1 -> WiredPortTopology.SINGLE_LOGICAL_PORT
        else -> WiredPortTopology.MULTIPLE_PORTS
    }
    val singleLogicalWired = wiredTopology == WiredPortTopology.SINGLE_LOGICAL_PORT

    val removedIds = if (previous == null) emptyList() else {
        (previous.visibleWiredPortIds - wiredIds).sorted()
    }
    val appearedIds = if (previous == null) emptyList() else {
        (wiredIds - previous.visibleWiredPortIds).sorted()
    }
    val prevDisconnected = previous?.disconnectedWiredPortIds.orEmpty()
    val reconnectedIds = appearedIds.filter { it in prevDisconnected }
    val addedIds = appearedIds.filter { it !in prevDisconnected }
    val disconnectedIds = (prevDisconnected - wiredIds) + removedIds

    val lines = buildList {
        add(
            when (routeMatch) {
                RouteMatchState.MATCHED -> if (actualVisible) {
                    "Route matched: port #$actualDeviceId."
                } else {
                    "Route matched port #$actualDeviceId, but that port is not currently visible."
                }
                RouteMatchState.MISMATCH -> buildString {
                    append("Route mismatch: requested #$requestedDeviceId, actual #$actualDeviceId.")
                    if (!requestedVisible) append(" Requested port is not visible.")
                    if (!actualVisible) append(" Actual port is not visible.")
                }
                RouteMatchState.PENDING_OR_UNKNOWN -> buildString {
                    append("Requested port #$requestedDeviceId; actual route not reported.")
                    if (!requestedVisible) append(" Requested port is not visible.")
                }
                RouteMatchState.SYSTEM_ROUTED -> if (actualVisible) {
                    "System routed: port #$actualDeviceId (no specific port requested)."
                } else {
                    "System routed: port #$actualDeviceId, not currently visible."
                }
                RouteMatchState.UNSPECIFIED -> "No requested or actual output port reported."
            },
        )
        add(
            when (wiredTopology) {
                WiredPortTopology.NONE -> "Wired/line ports visible: 0."
                WiredPortTopology.SINGLE_LOGICAL_PORT -> {
                    val only = wiredPorts.single()
                    "Wired/line ports visible: 1 logical port (#${only.id} ${formatPortLabel(only)}). " +
                        "Separate physical sockets cannot be distinguished or confirmed in software."
                }
                WiredPortTopology.MULTIPLE_PORTS -> {
                    val list = wiredPorts.joinToString { "#${it.id} ${formatPortLabel(it)}" }
                    "Wired/line ports visible: ${wiredPorts.size} logical ports ($list). " +
                        "Physical socket mapping depends on firmware and cannot be inferred from device type."
                }
            },
        )
        if (removedIds.isNotEmpty()) {
            add("Removed wired port(s): ${removedIds.joinToString { "#$it" }}.")
        }
        if (reconnectedIds.isNotEmpty()) {
            add("Reconnected wired port(s): ${reconnectedIds.joinToString { "#$it" }}.")
        }
        if (addedIds.isNotEmpty()) {
            add("New wired port(s): ${addedIds.joinToString { "#$it" }}.")
        }
    }

    return AudioRouteDiagnostic(
        requestedDeviceId = requestedDeviceId,
        actualDeviceId = actualDeviceId,
        routeMatch = routeMatch,
        requestedPortVisible = requestedVisible,
        actualPortVisible = actualVisible,
        wiredPorts = wiredPorts,
        visibleWiredPortIds = wiredIds,
        wiredTopology = wiredTopology,
        singleLogicalWiredPort = singleLogicalWired,
        addedWiredPortIds = addedIds,
        removedWiredPortIds = removedIds,
        reconnectedWiredPortIds = reconnectedIds,
        disconnectedWiredPortIds = disconnectedIds,
        summary = lines.joinToString(" "),
    )
}

private fun formatPortLabel(port: OutputPortSnapshot): String {
    val typeLabel = when (port.type) {
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "Line analog"
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Line digital"
        AudioDeviceInfo.TYPE_AUX_LINE -> "Aux line"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
        -> "Built-in speaker"
        else -> AudioOutputController.classifyDeviceType(port.type)?.label ?: "Audio output (type ${port.type})"
    }
    val custom = port.label.trim()
    return if (custom.isEmpty()) typeLabel else custom
}
