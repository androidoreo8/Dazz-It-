package app.dazzit.player.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.ui.hig.*

@Composable
internal fun PixelWorkspace(page: Float, content: @Composable () -> Unit) {
    if (LocalAppUiShell.current != AppUiShell.PIXEL) {
        content()
        return
    }
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurface
    val accent = colors.primary
    val edge = ink.copy(alpha = 0.42f)
    val deepPerf = LocalDeepPerformanceMode.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val finish = LocalSurfaceFinish.current
    val solidSurface = deepPerf || !glassEnabled || finish == SurfaceFinish.TONAL || finish == SurfaceFinish.MATTE
    val title = PrimaryNavTab.entries.getOrNull(page.toInt())?.label ?: "Dazz It!"
    val frameBg = if (solidSurface) {
        Modifier.background(colors.surface)
    } else {
        Modifier.background(Brush.linearGradient(listOf(
            lerp(colors.surface, accent, 0.32f), colors.surface,
            lerp(colors.surface, colors.tertiary, 0.24f),
        )))
    }
    Column(
        Modifier.fillMaxSize().then(frameBg)
            .statusBarsPadding().navigationBarsPadding().padding(4.dp).border(higHairline(), edge)
    ) {
        Row(
            Modifier.fillMaxWidth().background(lerp(colors.surface, accent, 0.20f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).background(accent))
            Text("DAZZ  /  " + title.uppercase(), color = ink, style = HigType.caption1,
                fontFamily = FontFamily.Monospace, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            repeat(3) { Box(Modifier.size(8.dp).border(higHairline(), edge)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(higHairline())
            .background(if (solidSurface) colors.surface else Color.Transparent)) { content() }
    }
}

@Composable
internal fun PixelTaskbar(active: PrimaryNavTab, select: (PrimaryNavTab) -> Unit, modifier: Modifier, batteryBarEnabled: Boolean, hideStatusBar: Boolean) {
    val draw = openDazzDraw()
    val (battery, showBattery) = rememberNavBatteryState(batteryBarEnabled, hideStatusBar)
    val colors = MaterialTheme.colorScheme
    val adaptive = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current
    val deepPerf = LocalDeepPerformanceMode.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val finish = LocalSurfaceFinish.current
    val solidSurface = deepPerf || !glassEnabled || finish == SurfaceFinish.TONAL || finish == SurfaceFinish.MATTE
    val liquid = liquidSurfaceActive()
    val shape = if (liquid) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(2.dp)
    val frame = if (liquid) Modifier else Modifier.border(higHairline(), colors.onSurface.copy(alpha = 0.45f), shape)
    val pill = rememberNavPill(active.ordinal)
    val keyCorner = if (liquid) null else 2.dp
    NavigationGlass(modifier.fillMaxWidth().selectableGroup(), shape, coverTinted = true) {
        val pillTint = LocalCoverTint.current?.pill
        if (showBattery) NavBatteryFadeLight(battery.percent, Modifier.matchParentSize())
        Row(
            Modifier.fillMaxWidth().then(frame).padding(if (adaptive.isShortWindow) 2.dp else 4.dp).navPill(
                state = pill,
                color = if (liquid) navSelectionColor() else colors.primary.copy(alpha = if (solidSurface) 1f else 0.86f),
                corner = keyCorner,
                rim = liquid,
                tint = pillTint,
            ) { row ->
                val gap = 4.dp.toPx()
                val keys = PrimaryNavTab.entries.size
                val width = (row.width - gap * (keys - 1)) / keys
                NavTrack(width + gap, width, row.height)
            },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PrimaryNavTab.entries.forEach { tab ->
                val selected = active == tab
                val key = if (liquid) Modifier else
                    Modifier.border(higHairline(), colors.onSurface.copy(alpha = if (selected) 0.55f else 0.30f), shape)
                val ink by androidx.compose.animation.animateColorAsState(
                    if (!selected) colors.onSurface else if (liquid) colors.primary else colors.onPrimary,
                    app.dazzit.player.ui.hig.higSnappySpring(), label = "pixelKeyInk",
                )
                Box(
                    Modifier.weight(1f).defaultMinSize(
                        minHeight = if (adaptive.isShortWindow) HigSpacing.minTouch
                        else (adaptive.navBarMinHeight - 8.dp).coerceAtLeast(HigSpacing.minTouch),
                    )
                        .then(key)
                        .navTab(selected, interactionSource = null, indication = LocalIndication.current, hold = draw.takeIf { selected }) { select(tab) }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tab.label, style = if (liquid) HigType.caption1.copy(shadow = GlassTextShadow) else HigType.caption1,
                        fontFamily = FontFamily.Monospace,
                        color = ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
