package app.dazzit.player.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import app.dazzit.player.ui.theme.isShortScreenHeight
import kotlinx.coroutines.delay

/** What a launcher opens to set up a widget. It never starts the player. */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val kind = kindOf(id)
        // Any app may open this screen, so an id that is not one of ours is turned away.
        if (kind == null) {
            finish()
            return
        }
        // A widget is useful as it is, so going back keeps it.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        enableEdgeToEdge()
        val fresh = WidgetStore.saved(this, id) == null
        val first = WidgetStore.saved(this, id) ?: WidgetStore.takePending(this, kind) ?: WidgetStore.load(this, id, kind)
        // Older Android waits for this screen before it draws the widget at all.
        if (fresh) {
            WidgetStore.save(this, id, first)
            WidgetUpdater.configChanged(this, id, kind)
        }
        val size = WidgetViews.sizes(AppWidgetManager.getInstance(this)?.getAppWidgetOptions(id), kind).first()
        val settingsFlow = SettingsRepository(applicationContext).settingsFlow

        setContent {
            val loaded by settingsFlow.collectAsState(initial = null)
            val settings = loaded ?: return@setContent
            // The bars follow the app's own light or dark choice, not the phone's.
            LaunchedEffect(settings.darkTheme) {
                val clear = android.graphics.Color.TRANSPARENT
                val bars = if (settings.darkTheme) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(bars, bars)
            }
            DazzitTheme(
                darkTheme = settings.darkTheme,
                xmbColorTheme = settings.xmbColorTheme,
                customAccent = settings.customAccent,
                motionConfig = remember(settings.animationsEnabled, settings.animationSpeed) {
                    DazzitMotionConfig(enabled = settings.animationsEnabled, speed = settings.animationSpeed)
                },
            ) {
                val colors = rememberHigColors()
                ProvideDazzitAdaptive(Modifier.background(colors.groupedBackground)) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(kind.title, style = HigType.title3, color = colors.label)
                            HigButton("Done", { finish() })
                        }
                        PlacedWidgetEditor(id, kind, first, size, settings, Modifier.weight(1f))
                    }
                }
            }
        }
    }

    private fun kindOf(id: Int): WidgetKind? {
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val provider = AppWidgetManager.getInstance(this)?.getAppWidgetInfo(id)?.provider ?: return null
        if (provider.packageName != packageName) return null
        return WidgetKind.entries.firstOrNull { it.provider().name == provider.className }
    }
}

/** Keeps the preview in sight without crowding out the options on a small screen. */
@Composable
internal fun widgetPreviewHeight(size: WidgetSizeDp, availableHeight: Dp? = null): Dp {
    val screenH = LocalConfiguration.current.screenHeightDp
    val ratio = if (isShortScreenHeight(screenH.dp)) 0.26f else 0.38f
    val base = (size.height.dp + 24.dp).coerceAtMost((screenH * ratio).dp.coerceAtLeast(88.dp))
    return if (availableHeight != null) {
        base.coerceAtMost((availableHeight * 0.4f).coerceAtLeast(0.dp))
    } else {
        base
    }
}

/** Preview and options of a widget that is on the home screen. Changes show there a moment later. */
@Composable
internal fun PlacedWidgetEditor(
    id: Int,
    kind: WidgetKind,
    initial: WidgetConfig,
    size: WidgetSizeDp,
    settings: UserSettings,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var text by rememberSaveable(id) { mutableStateOf(WidgetConfigs.encode(initial)) }
    val config = remember(text) { WidgetConfigs.decode(text) ?: initial }
    var applied by remember(id) { mutableStateOf(WidgetConfigs.encode(initial)) }

    fun commit(context: Context, next: String) {
        if (next == applied) return
        applied = next
        WidgetStore.save(context, id, WidgetConfigs.decode(next) ?: return)
        WidgetUpdater.configChanged(context, id, kind)
    }
    LaunchedEffect(text) {
        delay(400L)
        commit(context, text)
    }
    val last by rememberUpdatedState(text)
    DisposableEffect(id) { onDispose { commit(context, last) } }

    BoxWithConstraints(modifier) {
        val available = if (constraints.hasBoundedHeight) maxHeight else null
        val previewH = widgetPreviewHeight(size, available)
        Column(Modifier.fillMaxWidth()) {
            if (previewH >= 40.dp) {
                WidgetStage(kind, config, size, previewH, Modifier.padding(horizontal = HigSpacing.x2))
            }
            WidgetEditor(kind, config, settings, { text = WidgetConfigs.encode(it) }, Modifier.weight(1f, fill = false))
        }
    }
}
