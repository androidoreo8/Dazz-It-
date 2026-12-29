package app.dazzit.player.widget

import android.content.Context
import android.os.Build
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** The parts of a look that need something else loaded. Anything beyond them only needs a redraw. */
private fun loads(kind: WidgetKind, config: WidgetConfig): List<Any> = listOf(
    kind,
    config.source,
    config.playlistId,
    config.accent,
    config.backdrop,
    config.face == WidgetFace.WHEEL || config.face == WidgetFace.FLOW,
    showsVolume(kind, config),
)

/** The widget itself, drawn by the same code as on the home screen, at its real size when it fits. */
@Composable
internal fun WidgetPreview(
    kind: WidgetKind,
    config: WidgetConfig,
    size: WidgetSizeDp,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    sample: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val latest by rememberUpdatedState(config)
    var content by remember(kind, sample) { mutableStateOf<WidgetContent?>(null) }
    LaunchedEffect(sample, loads(kind, config)) {
        content = withContext(Dispatchers.IO) {
            if (sample) WidgetSamples.content() else WidgetViews.preview(context.applicationContext, kind, latest)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val fit = min(1f, min(maxWidth.value / size.width, maxHeight.value / size.height)).coerceAtLeast(0.1f)
        var drawn by remember { mutableStateOf<ImageBitmap?>(null) }
        val loaded = content
        LaunchedEffect(loaded, fit, size, density) {
            if (loaded == null) return@LaunchedEffect
            // One drawing at a time; while a slider moves only the newest look is drawn.
            snapshotFlow { latest }.conflate().collect { look ->
                drawn = withContext(Dispatchers.Default) {
                    WidgetRenderer.draw(context, kind, look, size, density * fit, loaded).bitmap.asImageBitmap()
                }
            }
        }
        Box(Modifier.size((size.width * fit).dp, (size.height * fit).dp)) {
            drawn?.let {
                Image(it, contentDescription = "Widget preview", contentScale = ContentScale.FillBounds, modifier = Modifier.matchParentSize())
            }
        }
    }
}

/** A stand-in for a home screen, so see-through looks can be judged. */
@Composable
internal fun WidgetStage(
    kind: WidgetKind,
    config: WidgetConfig,
    size: WidgetSizeDp,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    sample: Boolean = false,
) {
    val shape = remember { ContinuousRoundedShape(HigRadius.group) }
    Box(
        modifier
            .fillMaxWidth()
            .height(maxHeight)
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF2B4A7C), Color(0xFF6A5C93), Color(0xFFD08C78))))
            .drawBehind {
                drawCircle(Color(0x40FFD9A0), this.size.height * 0.62f, Offset(this.size.width * 0.86f, this.size.height * 0.18f))
                drawCircle(Color(0x33101C3A), this.size.height * 0.80f, Offset(this.size.width * 0.12f, this.size.height * 1.02f))
            },
        contentAlignment = Alignment.Center,
    ) {
        WidgetPreview(kind, config, size, maxHeight - 20.dp, Modifier.padding(horizontal = 10.dp), sample)
    }
}

/**
 * Android 15 can show a real drawing in the widget picker. It only takes a few of these an hour, so
 * they are sent once for each version of the app.
 */
internal object WidgetPickerPreviews {
    private const val PREFS = "dazzit_widget_configs"
    private const val KEY = "picker_previews"

    /** Widget thread only. */
    fun publish(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        if (prefs.getLong(KEY, 0L) == version) return
        val manager = AppWidgetManager.getInstance(context) ?: return
        val content = WidgetSamples.content()
        val sent = WidgetKind.entries.all { kind ->
            val views = WidgetViews.build(context, 0, kind, WidgetConfigs.default(kind), listOf(kind.usualSize), content)
            manager.setWidgetPreview(
                ComponentName(context, kind.provider()),
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                views,
            )
        }
        if (sent) prefs.edit().putLong(KEY, version).apply()
    }
}
