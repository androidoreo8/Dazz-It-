package app.dazzit.player.core.dsp

import kotlinx.serialization.Serializable

/** Head geometry is separate from speaker placement so DazzU can share a fit. */
@Serializable
data class EarProfile(
    val widthCm: Float = 17.5f,
    val shadow: Float = 0.5f,
    val seal: TipSeal = TipSeal.SILICONE,
) {
    fun clamped() = EarProfile(widthCm.safe(14f, 22f, 17.5f), shadow.safe(0f, 1f, 0.5f), seal)

    companion object {
        val candidates = listOf(EarProfile(15f, 0.15f), EarProfile(), EarProfile(20.5f, 0.85f))
    }
}

@Serializable
data class Dazzmosphere(
    val enabled: Boolean = false,
    val angle: Float = 30f,
    val distance: Float = 1.5f,
    val room: Float = 0.35f,
    val ears: EarProfile = EarProfile(),
    val compensation: Dazzhhh = Dazzhhh(),
) {
    fun clamped() = copy(
        angle = angle.safe(15f, 45f, 30f),
        distance = distance.safe(0.6f, 3f, 1.5f),
        room = room.safe(0f, 1f, 0.35f),
        ears = ears.clamped(),
        compensation = compensation.clamped(),
    )

    companion object {
        val Off = Dazzmosphere()
    }
}

private fun Float.safe(min: Float, max: Float, fallback: Float) =
    if (isFinite()) coerceIn(min, max) else fallback

/** Same anonymous output keys as saved EQ bindings. Never save a Bluetooth address. */
@Serializable
data class HeadphoneRooms(val outputs: Map<String, Dazzmosphere> = emptyMap()) {
    operator fun get(key: String): Dazzmosphere = outputs[key] ?: Dazzmosphere.Off

    fun withRoom(key: String, value: Dazzmosphere) =
        HeadphoneRooms(outputs + (key to value.clamped()))

    fun clamped() = HeadphoneRooms(outputs.mapValues { it.value.clamped() })
}
