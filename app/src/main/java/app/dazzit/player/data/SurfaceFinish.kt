package app.dazzit.player.data

enum class SurfaceFinish(val title: String) {
    LIQUID("Liquid Glass"), ACRYLIC("Acrylic"), FROST("Frosted"), PRISM("Prism"),
    TONAL("Material 3"), MATTE("Matte"), BRUSHED("Brushed metal"), Y2K("Y2K");

    companion object {
        fun fromName(name: String?) = entries.firstOrNull { it.name == name } ?: LIQUID
    }
}
