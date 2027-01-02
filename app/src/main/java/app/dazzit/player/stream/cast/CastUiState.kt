package app.dazzit.player.stream.cast

import java.net.InetAddress

// The button text is also its accessible name.
internal const val MIRROR_SCREEN_LABEL = "Mirror screen"

internal data class CastTarget(
    val udn: String,
    val name: String,
    val address: InetAddress? = null,
    val deviceId: String? = null,
) {
    val identity get() = deviceId ?: udn

    fun matches(other: CastTarget?): Boolean = when {
        other == null -> false
        deviceId != null && other.deviceId != null -> deviceId == other.deviceId
        else -> udn == other.udn
    }
}

internal data class CastUiState(
    val searching: Boolean = false,
    val searched: Boolean = false,
    val renderers: List<MediaRenderer> = emptyList(),
    val googleDevices: List<CastTarget> = emptyList(),
    val googleUnavailable: Boolean = false,
    val googleFailures: Set<String> = emptySet(),
    val connecting: CastTarget? = null,
    val target: CastTarget? = null,
    val volume: Int? = null,
    val message: String? = null,
    val waitingForPlay: Boolean = false,
) {
    val speakerStatus: String?
        get() = target?.let { if (waitingForPlay) "Press play to cast to ${it.name}" else "Casting to ${it.name}" }

    // Keep the raw discovery results so a failed connection can reveal DLNA immediately.
    val visibleRenderers: List<MediaRenderer>
        get() = renderers.filter { renderer ->
            renderer.udn != target?.udn && (googleUnavailable || renderer.address == null ||
                googleDevices.none { it.address == renderer.address && it.identity !in googleFailures })
        }
}
