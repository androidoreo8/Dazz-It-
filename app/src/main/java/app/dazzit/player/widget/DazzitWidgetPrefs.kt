package app.dazzit.player.widget

import android.content.Context
import android.graphics.Color

enum class WidgetShellTheme(val id: String, val label: String) {
    DAXX("daxx", "Daxx"),
    OBBY("obby", "Obby"),
}

enum class WidgetSurfaceTexture(val id: String, val label: String) {
    SOLID("solid", "Solid"),
    OBSIDIAN_OLED("obsidian", "OLED Obsidian"),
    GRADIENT("gradient", "Gradient"),
    ARTWORK_COLOR("artwork", "Artwork Color"),
    CUSTOM_COLOR("custom", "Custom Color"),
    LIQUID_GLASS("liquid_glass", "Liquid Glass"),
    FROSTED_GLASS("frosted_glass", "Frosted Glass"),
    ACRYLIC("acrylic", "Acrylic"),
    BRUSHED_METAL("brushed_metal", "Brushed Metal"),
    CARBON_WEAVE("carbon_weave", "Carbon Weave"),
}

data class WidgetCustomizationConfig(
    val shellTheme: WidgetShellTheme = WidgetShellTheme.DAXX,
    val surfaceTexture: WidgetSurfaceTexture = WidgetSurfaceTexture.FROSTED_GLASS,
    val accentHex: String = "#69D6DF",
    val customBgHex: String = "#12131A",
    val backgroundAlphaPercent: Int = 92,
    val cornerRadiusDp: Int = 26,
    val showCodecBadge: Boolean = true,
    val showProgressBar: Boolean = true,
    val targetLabel: String = "",
) {
    fun parsedAccentColor(): Int = runCatching { Color.parseColor(accentHex) }.getOrDefault(0xFF69D6DF.toInt())
    fun parsedCustomBgColor(): Int = runCatching { Color.parseColor(customBgHex) }.getOrDefault(0xFF12131A.toInt())
}

/**
 * Per-widget customization store so every Daxx / Obby home-screen widget
 * can be independently themed in color, opacity, corner radius, and target view.
 */
object DazzitWidgetPrefs {
    private const val PREFS_NAME = "dazzit_widget_prefs"

    fun load(context: Context, widgetId: Int): WidgetCustomizationConfig {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefix = "w_${widgetId}_"
        val shell = WidgetShellTheme.entries.firstOrNull {
            it.id == p.getString("${prefix}shell", WidgetShellTheme.DAXX.id)
        } ?: WidgetShellTheme.DAXX
        val texture = WidgetSurfaceTexture.entries.firstOrNull {
            it.id == p.getString("${prefix}texture", WidgetSurfaceTexture.FROSTED_GLASS.id)
        } ?: WidgetSurfaceTexture.FROSTED_GLASS
        return WidgetCustomizationConfig(
            shellTheme = shell,
            surfaceTexture = texture,
            accentHex = p.getString("${prefix}accent", "#69D6DF") ?: "#69D6DF",
            customBgHex = p.getString("${prefix}bg", "#12131A") ?: "#12131A",
            backgroundAlphaPercent = p.getInt("${prefix}alpha", 92).coerceIn(20, 100),
            cornerRadiusDp = p.getInt("${prefix}radius", 26).coerceIn(8, 36),
            showCodecBadge = p.getBoolean("${prefix}codec", true),
            showProgressBar = p.getBoolean("${prefix}progress", true),
            targetLabel = p.getString("${prefix}target", "") ?: "",
        )
    }

    fun save(context: Context, widgetId: Int, config: WidgetCustomizationConfig) {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefix = "w_${widgetId}_"
        p.edit()
            .putString("${prefix}shell", config.shellTheme.id)
            .putString("${prefix}texture", config.surfaceTexture.id)
            .putString("${prefix}accent", config.accentHex)
            .putString("${prefix}bg", config.customBgHex)
            .putInt("${prefix}alpha", config.backgroundAlphaPercent.coerceIn(20, 100))
            .putInt("${prefix}radius", config.cornerRadiusDp.coerceIn(8, 36))
            .putBoolean("${prefix}codec", config.showCodecBadge)
            .putBoolean("${prefix}progress", config.showProgressBar)
            .putString("${prefix}target", config.targetLabel)
            .apply()
    }

    fun delete(context: Context, widgetId: Int) {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefix = "w_${widgetId}_"
        p.edit()
            .remove("${prefix}shell")
            .remove("${prefix}texture")
            .remove("${prefix}accent")
            .remove("${prefix}bg")
            .remove("${prefix}alpha")
            .remove("${prefix}radius")
            .remove("${prefix}codec")
            .remove("${prefix}progress")
            .remove("${prefix}target")
            .apply()
    }
}
