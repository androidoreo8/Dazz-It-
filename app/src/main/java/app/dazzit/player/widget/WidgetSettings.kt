package app.dazzit.player.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.screens.SettingsGroup
import app.dazzit.player.ui.screens.SettingsNavRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val WidgetKind.icon: ImageVector
    get() = when (this) {
        WidgetKind.PLAYER -> Icons.Outlined.Album
        WidgetKind.LIBRARY -> Icons.Outlined.LibraryMusic
        WidgetKind.CONTROLS -> Icons.Outlined.Tune
        WidgetKind.STATS -> Icons.Outlined.Insights
        WidgetKind.HOME -> Icons.Outlined.Home
        WidgetKind.TRIP -> Icons.Outlined.DirectionsCar
    }

/** What sets one widget apart from another of its kind. */
private fun summary(kind: WidgetKind, config: WidgetConfig): String = when (kind) {
    WidgetKind.PLAYER, WidgetKind.HOME, WidgetKind.TRIP -> config.face.title
    WidgetKind.LIBRARY -> config.library.title
    WidgetKind.CONTROLS -> config.controls.title
    WidgetKind.STATS -> config.stats.title
}

/** What the open sheet edits: a widget on the home screen, or one that is about to be added. */
private sealed interface Editing {
    val kind: WidgetKind

    data class Placed(val id: Int, override val kind: WidgetKind) : Editing

    data class New(override val kind: WidgetKind, val config: WidgetConfig) : Editing
}

private fun canPin(context: Context): Boolean =
    runCatching { AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true }.getOrDefault(false)

private fun pin(context: Context, kind: WidgetKind, config: WidgetConfig) {
    WidgetStore.setPending(context, kind, config)
    runCatching {
        AppWidgetManager.getInstance(context)?.requestPinAppWidget(ComponentName(context, kind.provider()), null, null)
    }
}

/** The Widgets UI tab: widgets on the home screen, adding one, and saved looks. */
@Composable
internal fun WidgetsUiSection(settings: UserSettings) {
    val context = LocalContext.current
    val revision by WidgetStore.revision.collectAsState()
    var editing by remember { mutableStateOf<Editing?>(null) }
    val placed by produceState<List<Pair<PlacedWidget, WidgetConfig>>?>(null, revision) {
        value = withContext(Dispatchers.IO) {
            WidgetStore.placed(context).map { it to WidgetStore.load(context, it.id, it.kind) }
        }
    }
    val presets = remember(revision) { WidgetStore.presets(context) }
    val pinning = remember { canPin(context) }

    Column(Modifier.fillMaxWidth().testTag("settings_widgets"), verticalArrangement = Arrangement.spacedBy(HigSpacing.x2)) {
        SettingsGroup("On your home screen") {
            val widgets = placed.orEmpty()
            if (widgets.isEmpty()) {
                Note(if (placed == null) "Looking for widgets" else "No widgets yet")
            } else {
                widgets.forEach { (widget, config) ->
                    SettingsNavRow(
                        icon = widget.kind.icon,
                        title = widget.kind.title,
                        value = summary(widget.kind, config),
                        onClick = { editing = Editing.Placed(widget.id, widget.kind) },
                        tag = "settings_widget_${widget.id}",
                    )
                }
            }
        }
        SettingsGroup("Add widget") {
            if (pinning) {
                WidgetKind.entries.forEach { kind ->
                    SettingsNavRow(
                        icon = kind.icon,
                        title = kind.title,
                        value = kind.note,
                        onClick = { editing = Editing.New(kind, WidgetConfigs.default(kind)) },
                        tag = "settings_widget_add_${kind.name.lowercase()}",
                    )
                }
            } else {
                Note("Hold your home screen, then choose Widgets")
            }
        }
        if (presets.isNotEmpty() || app.dazzit.player.ui.screens.LocalSearchRow.current == "Saved looks") {
            SettingsGroup("Saved looks") {
                if (presets.isEmpty()) Note("No saved looks yet")
                presets.forEach { preset ->
                    PresetRow(
                        preset = preset,
                        onOpen = if (pinning) ({ editing = Editing.New(preset.kind, preset.config) }) else null,
                        onDelete = { WidgetStore.deletePreset(context, preset) },
                    )
                }
            }
        }
    }
    editing?.let { open -> WidgetSheet(open, settings) { editing = null } }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = HigType.subheadline,
        color = rememberHigColors().secondaryLabel,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun PresetRow(preset: WidgetPreset, onOpen: (() -> Unit)?, onDelete: () -> Unit) {
    val colors = rememberHigColors()
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .then(if (onOpen == null) Modifier else Modifier.higPressable(onClick = onOpen, pressedScale = 0.99f))
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(preset.kind.icon, null, Modifier.size(22.dp), colors.accent)
        Column(Modifier.weight(1f)) {
            Text(preset.name, style = HigType.body, color = colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${preset.kind.title}, ${summary(preset.kind, preset.config)}",
                style = HigType.footnote, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(HigSpacing.minTouch).higPressable(onClick = onDelete, role = Role.Button),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.DeleteOutline, "Delete ${preset.name}", Modifier.size(20.dp), colors.secondaryLabel)
        }
    }
}

@Composable
private fun WidgetSheet(editing: Editing, settings: UserSettings, onClose: () -> Unit) {
    val context = LocalContext.current
    HigSheet(onDismissRequest = onClose) {
        Row(
            Modifier.fillMaxWidth().padding(start = HigSpacing.x2, end = HigSpacing.x2, bottom = HigSpacing.x1),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                editing.kind.title,
                style = HigType.title3,
                color = rememberHigColors().label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = HigSpacing.x1),
            )
            if (editing is Editing.Placed) HigButton("Done", onClose)
        }
        when (editing) {
            is Editing.Placed -> {
                val first = remember(editing) { WidgetStore.load(context, editing.id, editing.kind) }
                val size = remember(editing) {
                    WidgetViews.sizes(AppWidgetManager.getInstance(context)?.getAppWidgetOptions(editing.id), editing.kind).first()
                }
                PlacedWidgetEditor(editing.id, editing.kind, first, size, settings, Modifier.weight(1f, fill = false))
            }
            is Editing.New -> {
                var config by remember(editing) { mutableStateOf(editing.config) }
                val size = editing.kind.usualSize
                BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                    val available = if (constraints.hasBoundedHeight) maxHeight else null
                    val previewH = widgetPreviewHeight(size, available)
                    Column(Modifier.fillMaxWidth()) {
                        if (previewH >= 40.dp) {
                            WidgetStage(editing.kind, config, size, previewH, Modifier.padding(horizontal = HigSpacing.x2))
                        }
                        HigButton(
                            "Add to home screen",
                            {
                                pin(context, editing.kind, config)
                                onClose()
                            },
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)
                                .testTag("widget_add"),
                        )
                        WidgetEditor(
                            editing.kind, config, settings, { config = it.clamped() },
                            Modifier.weight(1f, fill = false).navigationBarsPadding(),
                        )
                    }
                }
            }
        }
    }
}
