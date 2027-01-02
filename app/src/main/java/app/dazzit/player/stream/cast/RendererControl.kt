package app.dazzit.player.stream.cast

import java.io.IOException
import java.net.URL

enum class TransportState { PLAYING, PAUSED, STOPPED, BUSY }

data class RendererPosition(val positionMs: Long?, val durationMs: Long?, val trackUri: String)

/** AVTransport and RenderingControl actions on one renderer. Every call blocks. */
internal class RendererControl(
    private val renderer: MediaRenderer,
    private val send: (URL, Map<String, String>, ByteArray) -> LanHttp.Reply = { url, headers, body ->
        LanHttp.post(url, headers, body)
    },
) {
    /** Some renderers require Stop before replacing an active URI. Try without it first. */
    fun replaceUri(url: String, metadata: CastMetadata, checkActive: () -> Unit) {
        checkActive()
        try {
            setUri(url, metadata)
        } catch (_: RendererRefused) {
            checkActive()
            runCatching { stop() }
            checkActive()
            setUri(url, metadata)
        }
    }

    private fun setUri(url: String, metadata: CastMetadata) {
        transport("SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to UpnpProtocol.didlLite(url, metadata))
    }

    fun play() {
        transport("Play", "Speed" to "1")
    }

    fun pause() {
        transport("Pause")
    }

    fun stop() {
        transport("Stop")
    }

    fun seek(positionMs: Long) {
        transport("Seek", "Unit" to "REL_TIME", "Target" to UpnpProtocol.formatTime(positionMs))
    }

    fun state(): TransportState {
        val reply = transport("GetTransportInfo")
        return when (UpnpProtocol.soapValue(reply, "CurrentTransportState")) {
            "PLAYING" -> TransportState.PLAYING
            "PAUSED_PLAYBACK", "PAUSED_RECORDING" -> TransportState.PAUSED
            "STOPPED", "NO_MEDIA_PRESENT" -> TransportState.STOPPED
            else -> TransportState.BUSY
        }
    }

    fun position(): RendererPosition {
        val reply = transport("GetPositionInfo")
        return RendererPosition(
            positionMs = UpnpProtocol.parseTime(UpnpProtocol.soapValue(reply, "RelTime")),
            durationMs = UpnpProtocol.parseTime(UpnpProtocol.soapValue(reply, "TrackDuration")),
            trackUri = UpnpProtocol.soapValue(reply, "TrackURI").orEmpty(),
        )
    }

    /** 0–100, or null when the renderer has no volume control. */
    fun volume(): Int? {
        if (renderer.renderingUrl == null) return null
        val reply = rendering("GetVolume", "Channel" to "Master")
        return UpnpProtocol.soapValue(reply, "CurrentVolume")?.toIntOrNull()?.coerceIn(0, 100)
    }

    fun setVolume(percent: Int) {
        if (renderer.renderingUrl == null) return
        rendering("SetVolume", "Channel" to "Master", "DesiredVolume" to percent.coerceIn(0, 100).toString())
    }

    private fun transport(action: String, vararg arguments: Pair<String, String>): String =
        invoke(renderer.transportUrl, renderer.transportType, action, arguments.toList())

    private fun rendering(action: String, vararg arguments: Pair<String, String>): String =
        invoke(renderer.renderingUrl!!, renderer.renderingType!!, action, arguments.toList())

    private fun invoke(url: URL, type: String, action: String, arguments: List<Pair<String, String>>): String {
        val body = UpnpProtocol.soapEnvelope(type, action, listOf("InstanceID" to "0") + arguments)
        val reply = send(
            url,
            mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$type#$action\""),
            body.toByteArray(Charsets.UTF_8),
        )
        if (reply.status !in 200..299) {
            val code = UpnpProtocol.soapValue(reply.body, "errorCode") ?: "HTTP ${reply.status}"
            throw RendererRefused("$action refused ($code)")
        }
        return reply.body
    }
}

/** The renderer answered, but would not do it. */
internal class RendererRefused(message: String) : IOException(message)
