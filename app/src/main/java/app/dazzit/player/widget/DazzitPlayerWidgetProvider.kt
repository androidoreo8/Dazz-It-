package app.dazzit.player.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import app.dazzit.player.R
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

private const val DEFAULT_ACCENT = "#69D6DF"
private const val ART_PX = 320

/**
 * Now Playing widget in three layouts (one row, standard, large). The default look follows the
 * system light/dark theme and Material You; per-widget customisation overrides it.
 */
class DazzitPlayerWidgetProvider : PlaybackWidget() {

    override fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val state = WidgetUpdater.current(context)
        val config = DazzitWidgetPrefs.load(context, widgetId)
        val art = WidgetArtwork.load(context, state)
        val views = responsiveViews(manager, widgetId, WidgetSizeDp(250, 110)) { size ->
            build(context, state, config, art, size)
        }
        manager.updateAppWidget(widgetId, views)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { DazzitWidgetPrefs.delete(context, it) }
    }

    private fun build(
        context: Context,
        state: WidgetPlayerState,
        config: WidgetCustomizationConfig,
        art: Bitmap?,
        size: WidgetSizeDp,
    ): RemoteViews {
        val sizeClass = playerWidgetSize(size.width, size.height)
        val layout = when (sizeClass) {
            PlayerWidgetSize.SMALL -> R.layout.widget_dazzit_player_small
            PlayerWidgetSize.MEDIUM -> R.layout.widget_dazzit_player
            PlayerWidgetSize.LARGE -> R.layout.widget_dazzit_player_large
        }
        val views = RemoteViews(context.packageName, layout)
        views.setTextViewText(R.id.widget_player_title, state.title.ifBlank { "Not Playing" })
        views.setTextViewText(R.id.widget_player_artist, state.artist.ifBlank { "Tap to open Dazz It!" })

        val badge = config.targetLabel
            .ifBlank { state.route.uppercase() }
            .ifBlank { state.codec.takeUnless { it == "UNKNOWN" }.orEmpty() }
        val showBadge = config.showCodecBadge && badge.isNotBlank() &&
            (sizeClass == PlayerWidgetSize.LARGE || (sizeClass == PlayerWidgetSize.MEDIUM && size.width >= 250))
        views.setTextViewText(R.id.widget_player_codec, badge)
        views.setViewVisibility(R.id.widget_player_codec, visible(showBadge))

        views.setProgressBar(R.id.widget_player_progress, 100, state.progressPercent, false)
        views.setViewVisibility(R.id.widget_player_progress, visible(config.showProgressBar))

        if (sizeClass == PlayerWidgetSize.SMALL) {
            val parts = smallPlayerParts(size.width)
            views.setViewVisibility(R.id.widget_player_artwork, visible(parts.artwork))
            views.setViewVisibility(R.id.widget_player_prev, visible(parts.previous))
            views.setViewVisibility(R.id.widget_player_next, visible(parts.next))
        }

        if (art != null) {
            views.setImageViewBitmap(R.id.widget_player_artwork, art)
        } else {
            views.setImageViewResource(R.id.widget_player_artwork, R.drawable.ic_widget_note)
        }

        views.setImageViewResource(
            R.id.widget_player_play_pause,
            if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
        )
        views.setContentDescription(R.id.widget_player_play_pause, if (state.isPlaying) "Pause" else "Play")

        applySurface(views, config, art)

        views.setOnClickPendingIntent(R.id.widget_player_root, openAppIntent(context, 201))
        views.setOnClickPendingIntent(R.id.widget_player_artwork, openAppIntent(context, 201))
        fun command(action: String) =
            WidgetCommands.intent(context, DazzitPlayerWidgetProvider::class.java, action)
        views.setOnClickPendingIntent(R.id.widget_player_prev, command(WidgetCommands.PREVIOUS))
        views.setOnClickPendingIntent(
            R.id.widget_player_play_pause,
            command(if (state.isPlaying) WidgetCommands.PAUSE else WidgetCommands.PLAY),
        )
        views.setOnClickPendingIntent(R.id.widget_player_next, command(WidgetCommands.NEXT))
        return views
    }

    /**
     * Frosted and solid keep the XML colours, which the launcher resolves for light, dark and
     * Material You. Anything else paints its own surface and picks text colours that stay readable.
     */
    private fun applySurface(views: RemoteViews, config: WidgetCustomizationConfig, art: Bitmap?) {
        val texture = if (
            config.shellTheme == WidgetShellTheme.OBBY &&
            config.surfaceTexture == WidgetSurfaceTexture.FROSTED_GLASS
        ) {
            WidgetSurfaceTexture.OBSIDIAN_OLED
        } else {
            config.surfaceTexture
        }
        val fill: Int? = when (texture) {
            WidgetSurfaceTexture.OBSIDIAN_OLED -> Color.BLACK
            WidgetSurfaceTexture.CUSTOM_COLOR -> config.parsedCustomBgColor() or 0xFF000000.toInt()
            WidgetSurfaceTexture.ARTWORK_COLOR -> art?.let { artworkSurfaceColor(it) }
            else -> null
        }
        val textured: Int? = when (texture) {
            WidgetSurfaceTexture.LIQUID_GLASS -> R.drawable.bg_widget_liquid_glass
            WidgetSurfaceTexture.ACRYLIC -> R.drawable.bg_widget_acrylic
            WidgetSurfaceTexture.GRADIENT,
            WidgetSurfaceTexture.BRUSHED_METAL,
            WidgetSurfaceTexture.CARBON_WEAVE,
            -> R.drawable.widget_dazz_wazz_it_bg
            else -> null
        }
        val radius = config.cornerRadiusDp
        val shape = when {
            radius <= 12 -> R.drawable.widget_surface_8
            radius <= 20 -> R.drawable.widget_surface_16
            radius <= 30 -> R.drawable.widget_surface_26
            else -> R.drawable.widget_surface_36
        }
        val alpha = config.backgroundAlphaPercent * 255 / 100
        val custom = fill != null || textured != null
        views.setViewVisibility(R.id.widget_player_bg, visible(!custom))
        views.setViewVisibility(R.id.widget_player_bg_custom, visible(custom))
        if (custom) {
            views.setImageViewResource(R.id.widget_player_bg_custom, textured ?: shape)
            if (fill != null) views.setInt(R.id.widget_player_bg_custom, "setColorFilter", fill)
            views.setInt(R.id.widget_player_bg_custom, "setImageAlpha", alpha)
        } else {
            views.setImageViewResource(R.id.widget_player_bg, shape)
            views.setInt(R.id.widget_player_bg, "setImageAlpha", alpha)
        }

        if (custom) {
            val darkSurface = fill == null || ColorUtils.calculateLuminance(fill) < 0.4
            val ink = if (darkSurface) Color.WHITE else Color.BLACK
            views.setTextColor(R.id.widget_player_title, ink)
            views.setTextColor(R.id.widget_player_artist, ColorUtils.setAlphaComponent(ink, 0xC8))
            views.setTextColor(R.id.widget_player_codec, ink)
            views.setInt(R.id.widget_player_prev, "setColorFilter", ink)
            views.setInt(R.id.widget_player_next, "setColorFilter", ink)
        }

        if (!config.accentHex.equals(DEFAULT_ACCENT, ignoreCase = true)) {
            val accent = config.parsedAccentColor() or 0xFF000000.toInt()
            val onAccent = if (ColorUtils.calculateLuminance(accent) < 0.4) Color.WHITE else Color.BLACK
            views.setInt(R.id.widget_player_play_bg, "setColorFilter", accent)
            views.setInt(R.id.widget_player_play_pause, "setColorFilter", onAccent)
            if (Build.VERSION.SDK_INT >= 31) {
                views.setColorStateList(
                    R.id.widget_player_progress,
                    "setProgressTintList",
                    ColorStateList.valueOf(accent),
                )
            }
        }
    }

    /** The artwork's average colour, darkened until white text reads on it. */
    private fun artworkSurfaceColor(art: Bitmap): Int {
        val average = Bitmap.createScaledBitmap(art, 1, 1, true).getPixel(0, 0)
        return ColorUtils.blendARGB(average or 0xFF000000.toInt(), Color.BLACK, 0.55f)
    }

    private fun visible(show: Boolean): Int = if (show) View.VISIBLE else View.GONE
}

/**
 * Artwork sized for RemoteViews, which rejects very large bitmaps. Used from the widget thread only.
 * It never goes to the network, so it also respects Local-only mode.
 */
private object WidgetArtwork {
    private var key = ""
    private var bitmap: Bitmap? = null
    private var misses = 0

    fun load(context: Context, state: WidgetPlayerState): Bitmap? {
        if (!state.hasTrack) return null
        val next = "${state.coverUrl}|${state.uri}"
        if (next != key) {
            key = next
            bitmap = null
            misses = 0
        }
        if (bitmap == null && misses < 3) {
            bitmap = runCatching {
                runBlocking { withTimeoutOrNull(4_000L) { decode(context, state) } }?.let(::roundedSquare)
            }.getOrNull()
            if (bitmap == null) misses++
        }
        return bitmap
    }

    private suspend fun decode(context: Context, state: WidgetPlayerState): Bitmap? {
        val cover = state.coverUrl.takeIf { it.isNotBlank() }?.let { url ->
            val request = ImageRequest.Builder(context)
                .data(upgradeYouTubeArtworkUrl(url))
                .size(ART_PX)
                .allowHardware(false)
                .networkCachePolicy(CachePolicy.DISABLED)
                .build()
            (coil.Coil.imageLoader(context).execute(request) as? SuccessResult)?.drawable?.toBitmap()
        }
        if (cover != null) return cover
        val uri = state.uri.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: return null
        if (uri.scheme?.startsWith("http") == true) return null
        return ArtworkLoader.loadNotificationBitmap(context, uri, ART_PX)
    }

    private fun roundedSquare(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(ART_PX, ART_PX, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = ART_PX.toFloat() / minOf(source.width, source.height).coerceAtLeast(1)
        shader.setLocalMatrix(
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((ART_PX - source.width * scale) / 2f, (ART_PX - source.height * scale) / 2f)
            },
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        val corner = ART_PX * 0.12f
        Canvas(output).drawRoundRect(RectF(0f, 0f, ART_PX.toFloat(), ART_PX.toFloat()), corner, corner, paint)
        return output
    }
}
