package app.dazzit.player.data

enum class SurfaceFinish(
    val title: String,
    val subtitle: String = "",
) {
    LIQUID("Liquid Glass", "Optical glass"),
    TRANSLUCENT("Translucent", "Clear tint, no blur"),
    ACRYLIC("Acrylic", "Soft frosted grain"),
    FROST("Frosted", "Deep matte blur"),
    PRISM("Prism", "Chromatic refraction"),
    TONAL("UMat3", "Solid theme tone"),
    MATTE("Matte", "Flat opaque"),
    BRUSHED("Brushed metal", "Satin hairline metal"),
    Y2K("Y2K", "Glossy chrome candy"),
    WOOD("Wood", "Species, grain & stain"),
    ANODIZED("Anodized", "Bead-blasted aluminum"),
    CARBON("Carbon Fiber", "Twill carbon weave");

    val usesBlur: Boolean
        get() = this == LIQUID || this == ACRYLIC || this == FROST || this == PRISM

    val isSolid: Boolean
        get() = this == TONAL || this == MATTE

    val isOpaquePhysical: Boolean
        get() = this == WOOD || this == ANODIZED || this == CARBON

    val isGlossy: Boolean
        get() = this == LIQUID || this == ACRYLIC || this == FROST || this == PRISM || this == Y2K

    val usesTransparencySlider: Boolean
        get() = !isSolid && !isOpaquePhysical

    companion object {
        fun fromName(name: String?): SurfaceFinish =
            entries.firstOrNull { it.name == name } ?: LIQUID
    }
}

enum class WoodSpecies(
    val title: String,
    val baseArgb: Long,
    val grainArgb: Long,
    val sheenArgb: Long,
) {
    WALNUT("Walnut", 0xFF4A3122L, 0xFF28170EL, 0xFF7D583EL),
    OAK("Oak", 0xFF8C6B47L, 0xFF5A4128L, 0xFFB8956DL),
    MAPLE("Maple", 0xFFC2A27AL, 0xFF8F704BL, 0xFFDFC7A4L),
    CHERRY("Cherry", 0xFF7A3828L, 0xFF4A1D13L, 0xFFA85B45L),
    ROSEWOOD("Rosewood", 0xFF50221EL, 0xFF290E0CL, 0xFF7D3D35L),
    EBONY("Ebony", 0xFF262220L, 0xFF120F0EL, 0xFF4A413CL);

    companion object {
        fun fromName(name: String?): WoodSpecies =
            entries.firstOrNull { it.name == name } ?: WALNUT
    }
}

enum class WoodGrain(
    val title: String,
    val density: Float,
    val contrast: Float,
    val vertical: Boolean,
) {
    FINE("Fine", 0.72f, 0.28f, false),
    MEDIUM("Natural", 1.0f, 0.44f, false),
    BOLD("Bold", 1.35f, 0.62f, false),
    VERTICAL("Vertical", 1.0f, 0.42f, true);

    companion object {
        fun fromName(name: String?): WoodGrain =
            entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

enum class WoodTint(
    val title: String,
    val stainArgb: Long,
    val blend: Float,
) {
    NATURAL("Natural", 0x00000000L, 0f),
    HONEY("Honey", 0xFFD99A4EL, 0.22f),
    ESPRESSO("Espresso", 0xFF24160FL, 0.34f),
    SMOKED("Smoked", 0xFF3A3F47L, 0.28f),
    ACCENT("Theme", 0x00000000L, 0.20f);

    companion object {
        fun fromName(name: String?): WoodTint =
            entries.firstOrNull { it.name == name } ?: NATURAL
    }
}

data class WoodFinishConfig(
    val species: WoodSpecies = WoodSpecies.WALNUT,
    val grain: WoodGrain = WoodGrain.MEDIUM,
    val tint: WoodTint = WoodTint.NATURAL,
)

data class WoodPaletteArgb(
    val base: Long,
    val grain: Long,
    val sheen: Long,
)

fun blendOpaqueArgb(baseArgb: Long, overArgb: Long, ratio: Float): Long {
    val t = ratio.coerceIn(0f, 1f)
    val br = ((baseArgb shr 16) and 0xFFL).toFloat()
    val bg = ((baseArgb shr 8) and 0xFFL).toFloat()
    val bb = (baseArgb and 0xFFL).toFloat()
    val or = ((overArgb shr 16) and 0xFFL).toFloat()
    val og = ((overArgb shr 8) and 0xFFL).toFloat()
    val ob = (overArgb and 0xFFL).toFloat()
    val r = (br + (or - br) * t).toInt().coerceIn(0, 255).toLong()
    val g = (bg + (og - bg) * t).toInt().coerceIn(0, 255).toLong()
    val b = (bb + (ob - bb) * t).toInt().coerceIn(0, 255).toLong()
    return 0xFF000000L or (r shl 16) or (g shl 8) or b
}

fun resolveWoodPalette(config: WoodFinishConfig, accentArgb: Long): WoodPaletteArgb {
    val sp = config.species
    val stain = when (config.tint) {
        WoodTint.NATURAL -> return WoodPaletteArgb(
            base = sp.baseArgb or 0xFF000000L,
            grain = sp.grainArgb or 0xFF000000L,
            sheen = sp.sheenArgb or 0xFF000000L,
        )
        WoodTint.ACCENT -> accentArgb or 0xFF000000L
        else -> config.tint.stainArgb or 0xFF000000L
    }
    val w = config.tint.blend
    return WoodPaletteArgb(
        base = blendOpaqueArgb(sp.baseArgb, stain, w),
        grain = blendOpaqueArgb(sp.grainArgb, stain, w * 0.72f),
        sheen = blendOpaqueArgb(sp.sheenArgb, stain, w * 0.55f),
    )
}
