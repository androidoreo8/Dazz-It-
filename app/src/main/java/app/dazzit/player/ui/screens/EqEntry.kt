package app.dazzit.player.ui.screens

internal enum class DspSectionTab(val label: String) {
    EASY_EQ("EasyEQ"),
    GRAPHIC_10("Graphic EQ"),
    PARAMETRIC("Squig / PEQ"),
    TONE_DITHER("Tone & DSP"),
    SPEAKER_EQ("Speaker EQ"),
}

internal fun eqEntryTab(search: String?) = when (search) {
    "peq" -> DspSectionTab.PARAMETRIC
    "geq" -> DspSectionTab.GRAPHIC_10
    "tone" -> DspSectionTab.TONE_DITHER
    else -> DspSectionTab.EASY_EQ
}

// Output pin, listening effects, profiles and response precede the tab strip.
// Keep them reachable by scrolling up when opening directly at the controls.
internal fun eqEntryIndex(search: String?, short: Boolean) = if (short || search != null) 4 else 0

internal fun easyEqSummary(profile: app.dazzit.player.core.EasyEqRouteProfile): String? = when {
    !profile.dialActive -> null
    profile.activeCopy?.isGraphic == true -> "GEQ copy"
    profile.activeCopy != null -> "PEQ copy"
    profile.strength == 0 -> "EasyEQ"
    profile.baseline -> "Baseline"
    else -> "${profile.intent.label} ${profile.strength}%"
}
