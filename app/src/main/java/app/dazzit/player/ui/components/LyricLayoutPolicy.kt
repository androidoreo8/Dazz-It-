package app.dazzit.player.ui.components

import app.dazzit.player.hardware.LyricLine

/** An unknown speaker or a third lead makes a two-column assignment ambiguous. */
internal fun duetPartner(lines: List<LyricLine>): String? {
    val leads = lines.filter { it.text.isNotBlank() && !it.backingVocal }
    if (leads.any { it.singerId.isNullOrBlank() }) return null
    return leads.map { it.singerId }.distinct().takeIf { it.size == 2 }?.last()
}
