package app.dazzit.player.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors

private class Shown(val name: String, val kind: WidgetKind, val config: WidgetConfig, val sizes: List<WidgetSizeDp>)

private val shown: List<Shown> by lazy {
    val song = listOf(WidgetSizeDp(150, 150), WidgetSizeDp(300, 70), WidgetSizeDp(300, 150), WidgetSizeDp(300, 300))
    val row = listOf(WidgetSizeDp(300, 100), WidgetSizeDp(300, 200))
    val player = WidgetConfigs.default(WidgetKind.PLAYER)
    val library = WidgetConfigs.default(WidgetKind.LIBRARY)
    val controls = WidgetConfigs.default(WidgetKind.CONTROLS)
    val stats = WidgetConfigs.default(WidgetKind.STATS)
    WidgetFace.entries.map { Shown(it.title, WidgetKind.PLAYER, player.copy(face = it), song) } +
        SurfaceFinish.entries.map {
            Shown(it.title, WidgetKind.PLAYER, player.copy(finish = it, backdrop = WidgetBackdrop.SURFACE), listOf(WidgetSizeDp(300, 150)))
        } +
        WidgetLibraryLook.entries.map { Shown(it.title, WidgetKind.LIBRARY, library.copy(library = it), row) } +
        WidgetControls.entries.map { Shown(it.title, WidgetKind.CONTROLS, controls.copy(controls = it), listOf(WidgetSizeDp(300, 64), WidgetSizeDp(150, 150))) } +
        WidgetStats.entries.map { Shown(it.title, WidgetKind.STATS, stats.copy(stats = it), listOf(WidgetSizeDp(150, 150), WidgetSizeDp(300, 150))) } +
        listOf(WidgetKind.HOME, WidgetKind.TRIP).map { Shown(it.title, it, WidgetConfigs.default(it), listOf(WidgetSizeDp(300, 70), WidgetSizeDp(300, 150))) }
}

/** Debug builds only: every face, finish and layout with the sample song. */
internal fun LazyListScope.widgetGallery() {
    shown.forEachIndexed { index, one ->
        item(key = "widget_$index") {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Text("${one.kind.title} · ${one.name}", style = HigType.footnote, color = rememberHigColors().secondaryLabel)
                one.sizes.forEach { size ->
                    WidgetStage(one.kind, one.config, size, (size.height + 20).dp, sample = true)
                }
            }
        }
    }
}
