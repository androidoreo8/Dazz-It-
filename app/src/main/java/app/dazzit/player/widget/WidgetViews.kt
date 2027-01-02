package app.dazzit.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.os.BundleCompat
import app.dazzit.player.MainActivity
import app.dazzit.player.R
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.hardware.PlaybackShortcutRouter
import app.dazzit.player.ui.theme.XmbColorTheme
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The size a kind takes before a launcher has said anything. */
internal val WidgetKind.usualSize: WidgetSizeDp
    get() = when (this) {
        WidgetKind.PLAYER -> WidgetSizeDp(250, 180)
        WidgetKind.LIBRARY -> WidgetSizeDp(250, 110)
        WidgetKind.CONTROLS -> WidgetSizeDp(250, 64)
        WidgetKind.STATS -> WidgetSizeDp(250, 110)
        WidgetKind.HOME -> WidgetSizeDp(250, 110)
        WidgetKind.TRIP -> WidgetSizeDp(250, 110)
    }

/** The song part of a widget. A library or stats widget only takes the cover's colours from it. */
internal val WidgetKind.showsSong: Boolean get() = this != WidgetKind.LIBRARY && this != WidgetKind.STATS

private val MOVING_FACES = setOf(
    WidgetFace.VINYL, WidgetFace.CD, WidgetFace.CASSETTE, WidgetFace.PORTABLE, WidgetFace.OPEN_REEL,
)

/** True when a later position would draw something else. */
internal fun movesWithTime(kind: WidgetKind, config: WidgetConfig): Boolean = when (kind) {
    WidgetKind.PLAYER, WidgetKind.HOME, WidgetKind.TRIP ->
        config.showProgress || config.showTime || config.face in MOVING_FACES
    WidgetKind.CONTROLS -> config.controls == WidgetControls.BUTTONS && config.showTitle && config.showTime
    WidgetKind.LIBRARY, WidgetKind.STATS -> false
}

internal fun showsVolume(kind: WidgetKind, config: WidgetConfig): Boolean =
    kind.showsSong && (WidgetButton.MUTE in config.actions() || kind == WidgetKind.CONTROLS && config.controls == WidgetControls.VOLUME)

/** What a widget last drew. An equal one means there is nothing new to draw. */
internal data class WidgetSignature(
    val config: WidgetConfig,
    val state: WidgetPlayerState,
    val sizes: List<WidgetSizeDp>,
    val shelf: List<String>,
    val stats: WidgetStatsState?,
    val volume: WidgetVolume?,
    val systemDark: Boolean,
    val appTheme: XmbColorTheme,
    val appAccent: Long,
    val covers: Int,
)

internal object WidgetViews {
    const val MAX_TOUCHES = 18

    private val SLOTS = intArrayOf(
        R.id.widget_slot_1, R.id.widget_slot_2, R.id.widget_slot_3, R.id.widget_slot_4, R.id.widget_slot_5,
        R.id.widget_slot_6, R.id.widget_slot_7, R.id.widget_slot_8, R.id.widget_slot_9, R.id.widget_slot_10,
        R.id.widget_slot_11, R.id.widget_slot_12, R.id.widget_slot_13, R.id.widget_slot_14, R.id.widget_slot_15,
        R.id.widget_slot_16, R.id.widget_slot_17, R.id.widget_slot_18,
    )
    private val HITS = intArrayOf(
        R.id.widget_hit_1, R.id.widget_hit_2, R.id.widget_hit_3, R.id.widget_hit_4, R.id.widget_hit_5,
        R.id.widget_hit_6, R.id.widget_hit_7, R.id.widget_hit_8, R.id.widget_hit_9, R.id.widget_hit_10,
        R.id.widget_hit_11, R.id.widget_hit_12, R.id.widget_hit_13, R.id.widget_hit_14, R.id.widget_hit_15,
        R.id.widget_hit_16, R.id.widget_hit_17, R.id.widget_hit_18,
    )

    fun isWeak(context: Context): Boolean = LowEndChipsetProfile.detect(context).isWeakChipset

    fun systemDark(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_NO

    /** Every size the launcher may show this widget at: exact ones on Android 12+, else one per orientation. */
    fun sizes(options: Bundle?, kind: WidgetKind): List<WidgetSizeDp> {
        if (Build.VERSION.SDK_INT >= 31 && options != null) {
            val exact = runCatching {
                BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            }.getOrNull().orEmpty().map { WidgetSizeDp(it.width.roundToInt(), it.height.roundToInt()) }
            distinctSizes(exact).takeIf { it.isNotEmpty() }?.let { return it }
        }
        fun option(key: String) = options?.getInt(key, 0) ?: 0
        val (portrait, landscape) = widgetOrientationSizes(
            minWidth = option(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
            maxWidth = option(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH),
            minHeight = option(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
            maxHeight = option(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
            fallback = kind.usualSize,
        )
        return listOf(portrait, landscape).distinct()
    }

    fun volume(context: Context, playerLevel: Float?): WidgetVolume {
        if (playerLevel != null) return WidgetVolume((playerLevel * 100f).roundToInt().coerceIn(0, 100), playerLevel <= 0f)
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return WidgetVolume()
        val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, most)
        return WidgetVolume((now * 100f / most).roundToInt(), audio.isStreamMute(AudioManager.STREAM_MUSIC))
    }

    /** Loads what one widget shows. Runs off the main thread, for the home screen and the preview alike. */
    suspend fun content(context: Context, kind: WidgetKind, config: WidgetConfig, state: WidgetPlayerState): WidgetContent {
        val weak = isWeak(context)
        val large = if (weak) 320 else 480
        val small = if (weak) 144 else 208
        val leads = config.accent == WidgetAccent.ARTWORK ||
            config.backdrop == WidgetBackdrop.ARTWORK || config.backdrop == WidgetBackdrop.BLURRED
        val art = if (state.hasTrack && (kind.showsSong || leads)) {
            WidgetArt.load(context, state.uri, state.coverUrl, large)
        } else null
        suspend fun neighbour(side: WidgetNeighbour): ImageBitmap? =
            if (side.isEmpty) null else WidgetArt.load(context, side.uri, side.coverUrl, small)
        val withNeighbours = kind.showsSong && kind != WidgetKind.CONTROLS &&
            (config.face == WidgetFace.WHEEL || config.face == WidgetFace.FLOW)
        val shelf = if (kind == WidgetKind.LIBRARY) shelf(context, config, small) else emptyList()
        val app = if (config.accent == WidgetAccent.APP_THEME) appSettings(context) else null
        return WidgetContent(
            state = state,
            art = art,
            before = if (withNeighbours) neighbour(state.before) else null,
            after = if (withNeighbours) neighbour(state.after) else null,
            shelf = shelf,
            stats = if (kind == WidgetKind.STATS) statsForToday(WidgetStateStore.stats(context), LocalDate.now()) else WidgetStatsState(),
            volume = if (showsVolume(kind, config)) volume(context, WidgetUpdater.playerLevel) else WidgetVolume(),
            systemDark = systemDark(context),
            appTheme = app?.xmbColorTheme ?: XmbColorTheme.DEFAULT,
            appAccent = app?.customAccent ?: 0L,
        )
    }

    /** The same content for the preview in settings, with a sample song while nothing has been played yet. */
    suspend fun preview(context: Context, kind: WidgetKind, config: WidgetConfig): WidgetContent {
        if (kind == WidgetKind.STATS && WidgetStateStore.stats(context).date.isEmpty()) {
            val today = LocalDate.now()
            WidgetStateStore.saveStats(context, widgetStats(ListeningStatsRepository(context).statsFlow.first(), today))
        }
        val state = WidgetUpdater.current(context)
        val real = content(context, kind, config, state)
        return if (kind == WidgetKind.LIBRARY || state.hasTrack) real else WidgetSamples.content(real)
    }

    private suspend fun appSettings(context: Context): app.dazzit.player.data.UserSettings? =
        runCatching { withTimeoutOrNull(2_000L) { SettingsRepository(context).settingsFlow.first() } }.getOrNull()

    private suspend fun shelf(context: Context, config: WidgetConfig, px: Int): List<ShelfTile> {
        val items = runCatching {
            WidgetShelf.items(WidgetShelf.library(context, config.source), config.source, config.playlistId)
        }.getOrDefault(emptyList())
        // A slow card must not hold the whole widget back; covers left out come with the next draw.
        val until = android.os.SystemClock.elapsedRealtime() + 7_000L
        return items.map { item ->
            val late = android.os.SystemClock.elapsedRealtime() > until
            ShelfTile(
                key = item.key,
                title = item.title,
                subtitle = item.subtitle,
                open = item.open,
                art = if (late) null else WidgetArt.load(context, item.cover.uri?.toString().orEmpty(), item.cover.coverUrl, px),
            )
        }
    }

    fun signature(kind: WidgetKind, config: WidgetConfig, sizes: List<WidgetSizeDp>, content: WidgetContent): WidgetSignature {
        val state = content.state
        return WidgetSignature(
            config = config,
            state = when {
                !kind.showsSong -> if (content.art == null) WidgetPlayerState() else WidgetPlayerState(uri = state.uri, coverUrl = state.coverUrl)
                movesWithTime(kind, config) -> state
                else -> state.copy(positionMs = 0L)
            },
            sizes = sizes,
            shelf = content.shelf.map { it.key },
            stats = content.stats.takeIf { kind == WidgetKind.STATS },
            volume = content.volume.takeIf { showsVolume(kind, config) },
            systemDark = content.systemDark,
            appTheme = content.appTheme,
            appAccent = content.appAccent,
            covers = (listOf(content.art, content.before, content.after) + content.shelf.map { it.art }).count { it != null },
        )
    }

    fun build(
        context: Context,
        widgetId: Int,
        kind: WidgetKind,
        config: WidgetConfig,
        sizes: List<WidgetSizeDp>,
        content: WidgetContent,
    ): RemoteViews {
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val scale = widgetBitmapScale(
            sizes.map { (it.width * density).roundToInt() to (it.height * density).roundToInt() },
            metrics.widthPixels,
            metrics.heightPixels,
            isWeak(context),
        )
        fun views(size: WidgetSizeDp) =
            views(context, widgetId, kind, WidgetRenderer.draw(context, kind, config, size, density * scale, content))
        if (sizes.size == 1) return views(sizes.first())
        if (Build.VERSION.SDK_INT >= 31) {
            return RemoteViews(sizes.associate { SizeF(it.width.toFloat(), it.height.toFloat()) to views(it) })
        }
        // Without exact sizes there are two at most, portrait first.
        return RemoteViews(views(sizes[1]), views(sizes[0]))
    }

    private fun views(context: Context, widgetId: Int, kind: WidgetKind, drawing: WidgetDrawing): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_canvas)
        views.setImageViewBitmap(R.id.widget_face, drawing.bitmap)
        val density = context.resources.displayMetrics.density
        val wide = drawing.size.width
        val high = drawing.size.height
        fun px(dp: Float) = (dp * density).roundToInt().coerceAtLeast(0)
        drawing.touches.take(MAX_TOUCHES).forEachIndexed { i, touch ->
            val at = touch.frame
            views.setViewVisibility(SLOTS[i], View.VISIBLE)
            views.setViewPadding(SLOTS[i], px(at.left), px(at.top), px(wide - at.right), px(high - at.bottom))
            views.setContentDescription(HITS[i], touch.label)
            views.setOnClickPendingIntent(HITS[i], pending(context, widgetId, kind, i, touch.action))
        }
        return views
    }

    private fun pending(context: Context, widgetId: Int, kind: WidgetKind, index: Int, action: WidgetAction): PendingIntent =
        when (action) {
            is WidgetAction.Command -> WidgetCommands.intent(context, kind, action.command)
            is WidgetAction.Open -> openAppIntent(context, action.destination)
            is WidgetAction.Shortcut -> PlaybackShortcutRouter.activityPendingIntent(context, 60, action.id)
            is WidgetAction.PlayItem -> WidgetCommands.playItem(context, kind, widgetId, index, action)
        }
}

/** Where a widget button should land inside the app; read by MainActivity. */
internal const val EXTRA_WIDGET_OPEN = "dazzit_widget_open"

internal fun openAppIntent(context: Context, destination: String? = null): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).apply {
            // A distinct action keeps one destination's PendingIntent from replacing another's.
            action = "app.dazzit.player.widget.OPEN.${destination.orEmpty()}"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (destination != null) putExtra(EXTRA_WIDGET_OPEN, destination)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

/** One cover on one widget, so its PendingIntent is its own. */
internal fun widgetItemUri(widgetId: Int, index: Int): Uri = Uri.parse("dazzit-widget://item/$widgetId/$index")
