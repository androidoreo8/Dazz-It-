package app.dazzit.player.ui.theme

/** "RRGGBB", with or without "#", as opaque ARGB; null until all six digits are there. */
internal fun parseHexColor(text: String): Long? {
    val digits = text.trim().removePrefix("#")
    if (digits.length != 6 || !digits.all { it.digitToIntOrNull(16) != null }) return null
    return 0xFF000000L or digits.toLong(16)
}

internal fun formatHexColor(argb: Long): String = (argb and 0xFFFFFFL).toString(16).uppercase().padStart(6, '0')
