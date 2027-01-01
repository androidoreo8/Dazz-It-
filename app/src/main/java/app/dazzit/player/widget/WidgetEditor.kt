package app.dazzit.player.widget

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.PlaylistRepository
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.WoodGrain
import app.dazzit.player.data.WoodSpecies
import app.dazzit.player.data.WoodTint
import app.dazzit.player.ui.hig.HigAlertDialog
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigDragHandle
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigReorderColumn
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.LocalListSectionInset
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.moved
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.contrastingInk
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val WidgetKind.hasSong: Boolean
    get() = this == WidgetKind.PLAYER || this == WidgetKind.HOME || this == WidgetKind.TRIP

/**
 * Every option of one widget. Used by the Widgets UI tab and by the screen a launcher opens, so the
 * two can never offer different things. Options that would do nothing for a look are left out.
 */
@Composable
internal fun WidgetEditor(
    kind: WidgetKind,
    config: WidgetConfig,
    settings: UserSettings,
    onChange: (WidgetConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The settings pages turn this inset off for their own lists; here every list needs it.
    CompositionLocalProvider(LocalListSectionInset provides HigSpacing.x2) {
        EditorList(kind, config, settings, onChange, modifier)
    }
}

@Composable
private fun EditorList(
    kind: WidgetKind,
    config: WidgetConfig,
    settings: UserSettings,
    onChange: (WidgetConfig) -> Unit,
    modifier: Modifier,
) {
    val volume = kind == WidgetKind.CONTROLS && config.controls == WidgetControls.VOLUME
    LazyColumn(
        modifier = modifier.testTag("widget_editor"),
        contentPadding = PaddingValues(top = HigSpacing.x1, bottom = HigSpacing.x4),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
    ) {
        item(key = "looks") { LooksSection(kind, config, settings, onChange) }
        item(key = "layout") { LayoutSection(kind, config, onChange) }
        item(key = "surface") { SurfaceSection(config, onChange) }
        item(key = "accent") { AccentSection(config, onChange) }
        if (kind != WidgetKind.STATS && !volume) {
            item(key = "text") { TextSection(kind, config, onChange) }
        } else {
            item(key = "text") {
                HigListSection(header = "Text") {
                    SliderRow("Size", percent(config.textScale), config.textScale, 0.8f..1.5f) { onChange(config.copy(textScale = it)) }
                }
            }
        }
        if (kind.hasSong || kind == WidgetKind.CONTROLS) {
            item(key = "buttons") { ButtonsSection(config, order = !volume, onChange) }
        }
        if (kind.hasSong || kind == WidgetKind.LIBRARY) {
            item(key = "artwork") {
                HigListSection(header = "Artwork") {
                    Choices("Shape", WidgetArtShape.entries, config.artShape, { it.title }) { onChange(config.copy(artShape = it)) }
                    SliderRow("Size", percent(config.artScale), config.artScale, 0.6f..1.2f) { onChange(config.copy(artScale = it)) }
                }
            }
        }
        if (kind.hasSong) {
            item(key = "progress") {
                HigListSection(header = "Progress") {
                    HigToggleRow(
                        title = "Progress bar",
                        checked = config.showProgress,
                        onCheckedChange = { onChange(config.copy(showProgress = it)) },
                        showDivider = config.showProgress,
                    )
                    if (config.showProgress) {
                        Choices("Style", SeekbarStyle.entries, config.progress, { it.title }) { onChange(config.copy(progress = it)) }
                    }
                }
            }
        }
    }
}

private fun percent(value: Float) = "${(value * 100f).roundToInt()}%"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LooksSection(kind: WidgetKind, config: WidgetConfig, settings: UserSettings, onChange: (WidgetConfig) -> Unit) {
    val context = LocalContext.current
    val revision by WidgetStore.revision.collectAsState()
    val presets = remember(revision) { WidgetStore.presets(context) }
    var naming by remember { mutableStateOf(false) }
    HigListSection {
        FlowRow(
            Modifier.fillMaxWidth().padding(HigSpacing.x2),
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            HigButton("Match the app", { onChange(WidgetConfigs.matchApp(config, settings)) }, Modifier.testTag("widget_match_app"), HigButtonStyle.Tinted)
            HigButton("Save look", { naming = true }, Modifier.testTag("widget_save_look"), HigButtonStyle.Gray)
            HigButton("Reset", { onChange(WidgetConfigs.default(kind)) }, Modifier.testTag("widget_reset"), HigButtonStyle.Gray, destructive = true)
        }
        if (presets.isNotEmpty()) {
            Choices("Saved looks", presets, presets.firstOrNull { it.kind == kind && it.config == config }, { it?.name.orEmpty() }) {
                if (it != null) onChange(WidgetConfigs.applyPreset(it, kind, config))
            }
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        HigAlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save look", style = HigType.headline, color = rememberHigColors().label) },
            text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true, label = { Text("Name") }) },
            dismissButton = { HigButton("Cancel", { naming = false }, style = HigButtonStyle.Gray) },
            confirmButton = {
                HigButton("Save", {
                    WidgetStore.savePreset(context, WidgetPreset(name, kind, config))
                    naming = false
                }, enabled = name.isNotBlank())
            },
        )
    }
}

@Composable
private fun LayoutSection(kind: WidgetKind, config: WidgetConfig, onChange: (WidgetConfig) -> Unit) {
    HigListSection(header = "Layout") {
        when (kind) {
            WidgetKind.PLAYER, WidgetKind.HOME, WidgetKind.TRIP ->
                Choices("Face", WidgetFace.entries, config.face, { it.title }) { onChange(config.copy(face = it)) }
            WidgetKind.LIBRARY -> {
                Choices("View", WidgetLibraryLook.entries, config.library, { it.title }) { onChange(config.copy(library = it)) }
                Choices("Show", WidgetSource.entries, config.source, { it.title }) { onChange(config.copy(source = it)) }
                if (config.source == WidgetSource.PLAYLIST) PlaylistChoice(config, onChange)
                Choices("Tap to", WidgetTap.entries, config.tap, { it.title }) { onChange(config.copy(tap = it)) }
            }
            WidgetKind.CONTROLS ->
                Choices("Type", WidgetControls.entries, config.controls, { it.title }) { onChange(config.copy(controls = it)) }
            WidgetKind.STATS ->
                Choices("Type", WidgetStats.entries, config.stats, { it.title }) { onChange(config.copy(stats = it)) }
        }
    }
}

@Composable
private fun PlaylistChoice(config: WidgetConfig, onChange: (WidgetConfig) -> Unit) {
    val context = LocalContext.current
    var playlists by remember { mutableStateOf<List<CustomPlaylist>?>(null) }
    LaunchedEffect(Unit) {
        playlists = withContext(Dispatchers.IO) { runCatching { PlaylistRepository(context).load() }.getOrDefault(emptyList()) }
    }
    val known = playlists ?: return
    if (known.isEmpty()) {
        Text(
            "No playlists yet",
            style = HigType.subheadline,
            color = rememberHigColors().secondaryLabel,
            modifier = Modifier.padding(HigSpacing.x2),
        )
    } else {
        Choices("Playlist", known, known.firstOrNull { it.id == config.playlistId }, { it?.name.orEmpty() }) {
            if (it != null) onChange(config.copy(playlistId = it.id, playlistName = it.name))
        }
    }
}

@Composable
private fun SurfaceSection(config: WidgetConfig, onChange: (WidgetConfig) -> Unit) {
    HigListSection(header = "Surface") {
        Choices("Background", WidgetBackdrop.entries, config.backdrop, { it.title }) { onChange(config.copy(backdrop = it)) }
        if (config.backdrop == WidgetBackdrop.SURFACE) {
            Choices("Finish", SurfaceFinish.entries, config.finish, { it.title }) { onChange(config.copy(finish = it)) }
            if (config.finish == SurfaceFinish.WOOD) {
                Choices("Wood", WoodSpecies.entries, config.woodSpecies, { it.title }) { onChange(config.copy(woodSpecies = it)) }
                Choices("Grain", WoodGrain.entries, config.woodGrain, { it.title }) { onChange(config.copy(woodGrain = it)) }
                Choices("Tint", WoodTint.entries, config.woodTint, { it.title }) { onChange(config.copy(woodTint = it)) }
            }
        }
        Choices("Light or dark", WidgetTone.entries, config.tone, { it.title }) { onChange(config.copy(tone = it)) }
        if (config.backdrop != WidgetBackdrop.NONE) {
            SliderRow("Opacity", percent(config.opacity), config.opacity, 0.1f..1f) { onChange(config.copy(opacity = it)) }
        }
        SliderRow("Corners", "${config.cornerDp}", config.cornerDp.toFloat(), 0f..48f) { onChange(config.copy(cornerDp = it.roundToInt())) }
        SliderRow("Padding", "${config.paddingDp}", config.paddingDp.toFloat(), 4f..28f) { onChange(config.copy(paddingDp = it.roundToInt())) }
    }
}

private val SWATCHES = listOf(
    0xFF7FD1E8L, 0xFF5E9BFFL, 0xFFA58BFFL, 0xFFFF7FB2L, 0xFFFF6B5EL, 0xFFFFA24CL, 0xFFFFD35AL, 0xFF7ED98AL, 0xFFF2F4F8L,
)

@Composable
private fun AccentSection(config: WidgetConfig, onChange: (WidgetConfig) -> Unit) {
    HigListSection(header = "Accent") {
        Choices("Color from", WidgetAccent.entries, config.accent, { it.title }) { onChange(config.copy(accent = it)) }
        if (config.accent == WidgetAccent.CUSTOM) {
            val colors = rememberHigColors()
            LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = HigSpacing.x1 + HigSpacing.half),
            ) {
                itemsIndexed(SWATCHES) { index, argb ->
                    val chosen = config.accentArgb == argb
                    Box(
                        Modifier
                            .size(HigSpacing.minTouch)
                            .higPressable({ onChange(config.copy(accentArgb = argb)) }, role = Role.RadioButton)
                            .semantics {
                                contentDescription = "Color ${index + 1}"
                                selected = chosen
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(if (chosen) 2.5.dp else 1.dp, if (chosen) colors.label else colors.separator, CircleShape),
                        )
                    }
                }
            }
            // Grey has no hue of its own, so the last one is kept while the colour is changed here.
            var hsv by remember { mutableStateOf(hsvOf(config.accentArgb)) }
            if (argbOf(hsv) != config.accentArgb) hsv = hsvOf(config.accentArgb)
            fun set(next: List<Float>) {
                hsv = next
                onChange(config.copy(accentArgb = argbOf(next)))
            }
            SliderRow("Hue", "${hsv[0].roundToInt()}°", hsv[0], 0f..360f) { set(listOf(it, hsv[1], hsv[2])) }
            SliderRow("Strength", percent(hsv[1]), hsv[1], 0f..1f) { set(listOf(hsv[0], it, hsv[2])) }
            SliderRow("Brightness", percent(hsv[2]), hsv[2], 0.2f..1f) { set(listOf(hsv[0], hsv[1], it)) }
        }
    }
}

internal fun hsvOf(argb: Long): List<Float> = FloatArray(3).also { AndroidColor.colorToHSV(argb.toInt(), it) }.toList()

internal fun argbOf(hsv: List<Float>): Long = AndroidColor.HSVToColor(hsv.toFloatArray()).toLong() and 0xFFFFFFFFL

@Composable
private fun TextSection(kind: WidgetKind, config: WidgetConfig, onChange: (WidgetConfig) -> Unit) {
    HigListSection(header = "Text") {
        val library = kind == WidgetKind.LIBRARY
        ToggleRow(if (library) "Names" else "Title", config.showTitle) { onChange(config.copy(showTitle = it)) }
        ToggleRow(if (library) "Second line" else "Artist", config.showArtist) { onChange(config.copy(showArtist = it)) }
        if (!library) {
            ToggleRow("Album", config.showAlbum) { onChange(config.copy(showAlbum = it)) }
            ToggleRow("Time left", config.showTime) { onChange(config.copy(showTime = it)) }
            ToggleRow("File type", config.showFileType) { onChange(config.copy(showFileType = it)) }
        }
        Choices("Alignment", WidgetAlign.entries, config.align, { it.title }) { onChange(config.copy(align = it)) }
        SliderRow("Size", percent(config.textScale), config.textScale, 0.8f..1.5f) { onChange(config.copy(textScale = it)) }
    }
}

@Composable
private fun ToggleRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) =
    HigToggleRow(title = title, checked = on, onCheckedChange = onChange)

@Composable
private fun ButtonsSection(config: WidgetConfig, order: Boolean, onChange: (WidgetConfig) -> Unit) {
    val colors = rememberHigColors()
    val chosen = config.actions()
    HigListSection(header = "Buttons") {
        if (order) {
            HigReorderColumn(
                items = chosen,
                keyOf = { it.id },
                labelOf = { it.title },
                onMove = { from, to -> onChange(config.copy(buttons = chosen.moved(from, to).map { it.id })) },
                spacing = 0.dp,
            ) { _, button, handle ->
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(start = HigSpacing.x2),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(button.icon(WidgetSamples.state.copy(liked = false, isPlaying = false)), null, Modifier.size(20.dp), colors.accent)
                    Text(
                        button.title, Modifier.weight(1f), style = HigType.body, color = colors.label,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier
                            .size(HigSpacing.minTouch)
                            .higPressable({ onChange(config.copy(buttons = config.buttons - button.id)) }, role = Role.Button),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Close, "Remove ${button.title}", Modifier.size(18.dp), colors.secondaryLabel)
                    }
                    HigDragHandle(handle)
                }
            }
            val rest = WidgetButton.entries - chosen.toSet()
            if (rest.isNotEmpty() && chosen.size < MAX_WIDGET_BUTTONS) {
                Choices("Add", rest, null, { it?.title.orEmpty() }) {
                    if (it != null) onChange(config.copy(buttons = chosen.map { b -> b.id } + it.id))
                }
            }
        }
        SliderRow("Size", percent(config.buttonScale), config.buttonScale, 0.75f..1.35f) { onChange(config.copy(buttonScale = it)) }
    }
}

/** One row of options that scrolls sideways, starting at the chosen one. */
@Composable
internal fun <T> Choices(title: String, options: List<T>, chosen: T, name: (T) -> String, onSelect: (T) -> Unit) {
    val colors = rememberHigColors()
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (options.indexOf(chosen) - 1).coerceAtLeast(0))
    Column(Modifier.fillMaxWidth().padding(top = HigSpacing.x1)) {
        Text(title, Modifier.padding(horizontal = HigSpacing.x2), style = HigType.footnote, color = colors.secondaryLabel)
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = HigSpacing.x2),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(options) { _, option ->
                val on = option == chosen
                Box(
                    Modifier
                        .height(48.dp)
                        .higPressable({ onSelect(option) }, role = Role.RadioButton)
                        .semantics { selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(if (on) colors.accent else colors.fill)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            name(option), style = HigType.subheadline, maxLines = 1,
                            color = if (on) contrastingInk(colors.accent) else colors.label,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SliderRow(title: String, shown: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val colors = rememberHigColors()
    Column(Modifier.fillMaxWidth().padding(start = HigSpacing.x2, end = HigSpacing.x2, top = HigSpacing.x1)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = HigType.footnote, color = colors.secondaryLabel)
            Text(shown, style = HigType.footnote, color = colors.label)
        }
        HigSlider(value, onChange, Modifier.semantics { contentDescription = title }, valueRange = range)
    }
}
