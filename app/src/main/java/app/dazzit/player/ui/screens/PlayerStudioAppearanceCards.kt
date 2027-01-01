package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.CassetteShellStyle
import app.dazzit.player.data.DeclarativeThemePack
import app.dazzit.player.data.DisplayRefreshRateTarget
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.data.PlayerBackgroundStyle
import app.dazzit.player.data.PlayerElementColorStyle
import app.dazzit.player.data.TapeAlbumCoverMode
import app.dazzit.player.data.TapeMagneticColor
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylColorMode
import app.dazzit.player.data.VinylDeckVariation
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.data.VinylRecordFinish
import app.dazzit.player.data.VinylTonearmFinish
import app.dazzit.player.data.VisualizerBlurEffect
import app.dazzit.player.ui.components.ANALOG_CUSTOM_COLOR_SWATCHES
import app.dazzit.player.ui.components.drawCustomizedTapeSpoolAndHexHub
import app.dazzit.player.ui.components.drawCustomizedVinylDisc
import app.dazzit.player.ui.components.resolveVinylBaseColor
import kotlin.math.roundToInt

/**
 * Tape deck appearance panel (Reel finish visual cards, Album cover mode,
 * Reel color, Tape magnetic color, and Shell style).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TapeDeckAppearanceCard(
    cfg: CassettePlayerConfig,
    onUpdate: (CassettePlayerConfig) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tape_deck_appearance_card"),
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerHigh.cardVeil(0.72f),
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.50f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Tape deck appearance",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.onSurface,
            )

            // Deck variation selector (Classic Tabletop vs Portable Handheld Walkman for landscape)
            SegmentedOptionRow(
                label = "Deck variation",
                options = CassetteDeckLayout.entries.map { it to it.title },
                selected = cfg.deckLayout,
                tagPrefix = "tape_deck_layout",
                onSelect = { onUpdate(cfg.copy(deckLayout = it)) },
            )

            // Reel finish horizontal thumbnail strip
            Text(
                text = "Reel finish",
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.onSurfaceVariant,
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 4.dp),
            ) {
                items(TapeReelFinish.entries, key = { it.name }) { finish ->
                    val selected = cfg.reelFinish == finish
                    Surface(
                        modifier = Modifier
                            .width(92.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onUpdate(cfg.copy(reelFinish = finish)) }
                            .testTag("tape_reel_finish_${finish.name.lowercase()}"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) colorScheme.surfaceContainerHighest else colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            width = if (selected) 1.8.dp else 1.dp,
                            color = if (selected) colorScheme.primary else colorScheme.outlineVariant.copy(alpha = 0.45f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Canvas(modifier = Modifier.size(46.dp)) {
                                drawCustomizedTapeSpoolAndHexHub(
                                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                                    hubR = size.minDimension * 0.24f,
                                    maxSpoolR = size.minDimension * 0.46f,
                                    packFraction = 0.62f,
                                    leaderOnly = false,
                                    angleDeg = 18f,
                                    reelFinish = finish,
                                    reelColorMode = cfg.reelColorMode,
                                    customReelColorArgb = cfg.customReelColorArgb,
                                    albumAccent = colorScheme.primary,
                                    tapeColor = cfg.tapeColor,
                                    outlineColor = colorScheme.outline,
                                )
                            }
                            Text(
                                text = finish.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Album cover mode
            SegmentedOptionRow(
                label = "Album cover",
                options = TapeAlbumCoverMode.entries.map { it to it.title },
                selected = cfg.albumCoverMode,
                tagPrefix = "tape_album_cover",
                onSelect = { onUpdate(cfg.copy(albumCoverMode = it)) },
            )

            // Reel color mode + custom color swatches
            SegmentedOptionRow(
                label = "Reel color",
                options = TapeReelColorMode.entries.map { it to it.title },
                selected = cfg.reelColorMode,
                tagPrefix = "tape_reel_color",
                onSelect = { onUpdate(cfg.copy(reelColorMode = it)) },
            )
            if (cfg.reelColorMode == TapeReelColorMode.CUSTOM) {
                AnalogSwatchPickerRow(
                    selectedArgb = cfg.customReelColorArgb,
                    tagPrefix = "tape_reel_swatch",
                    onSelect = { onUpdate(cfg.copy(customReelColorArgb = it)) },
                )
            }

            // Tape magnetic color
            SegmentedOptionRow(
                label = "Tape color",
                options = TapeMagneticColor.entries.map { it to it.title },
                selected = cfg.tapeColor,
                tagPrefix = "tape_magnetic_color",
                onSelect = { onUpdate(cfg.copy(tapeColor = it)) },
            )

            // Shell style
            SegmentedOptionRow(
                label = "Shell style",
                options = CassetteShellStyle.entries.map { it to it.title },
                selected = cfg.shellStyle,
                tagPrefix = "tape_shell_style",
                onSelect = { onUpdate(cfg.copy(shellStyle = it)) },
            )
        }
    }
}

/**
 * Vinyl appearance panel (Vinyl color mode, Custom color swatches, visual 19-finish Record grid,
 * and Tonearm finish selector).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VinylAppearanceCard(
    cfg: VinylPlayerConfig,
    onUpdate: (VinylPlayerConfig) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val previewBase = resolveVinylBaseColor(
        colorMode = cfg.colorMode,
        customColorArgb = cfg.customVinylColorArgb,
        albumAccent = colorScheme.primary,
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vinyl_appearance_card"),
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerHigh.cardVeil(0.72f),
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.50f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Vinyl appearance",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.onSurface,
            )

            // Turntable deck variation (Standard vs Edge Zoomed — folded from legacy Vinyl Edge player)
            SegmentedOptionRow(
                label = "Deck variation",
                options = VinylDeckVariation.entries.map { it to it.title },
                selected = cfg.deckVariation,
                tagPrefix = "vinyl_deck_variation",
                onSelect = { onUpdate(cfg.copy(deckVariation = it)) },
            )

            // Vinyl color mode (Black / Match album art / Custom)
            if (cfg.recordFinish != VinylRecordFinish.TRANSLUCENT) SegmentedOptionRow(
                label = "Vinyl color",
                options = VinylColorMode.entries.map { it to it.title },
                selected = cfg.colorMode,
                tagPrefix = "vinyl_color_mode",
                onSelect = { onUpdate(cfg.copy(colorMode = it)) },
            )

            if (cfg.recordFinish != VinylRecordFinish.TRANSLUCENT && cfg.colorMode == VinylColorMode.CUSTOM) {
                AnalogSwatchPickerRow(
                    selectedArgb = cfg.customVinylColorArgb,
                    tagPrefix = "vinyl_custom_swatch",
                    onSelect = { onUpdate(cfg.copy(customVinylColorArgb = it)) },
                )
            }

            if (cfg.recordFinish == VinylRecordFinish.TRANSLUCENT) {
                SettingsSwitchRow(
                    icon = Icons.Outlined.BlurOn,
                    title = "Match artwork color",
                    checked = cfg.translucentMatchesArtwork,
                    tag = "vinyl_match_artwork",
                    onToggle = { onUpdate(cfg.copy(translucentMatchesArtwork = it)) },
                )
            }
            Text(
                text = "Record finish (${VinylRecordFinish.entries.size})",
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 4,
            ) {
                VinylRecordFinish.entries.forEach { finish ->
                    val selected = cfg.recordFinish == finish
                    Surface(
                        modifier = Modifier
                            .width(76.dp)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onUpdate(cfg.copy(recordFinish = finish,
                                fullDiscArtwork = cfg.fullDiscArtwork && finish != VinylRecordFinish.TRANSLUCENT)) }
                            .testTag("vinyl_record_finish_${finish.name.lowercase()}"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) colorScheme.surfaceContainerHighest else colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            width = if (selected) 1.8.dp else 1.dp,
                            color = if (selected) colorScheme.primary else colorScheme.outlineVariant.copy(alpha = 0.42f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Canvas(modifier = Modifier.size(44.dp)) {
                                drawCustomizedVinylDisc(
                                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                                    radius = size.minDimension * 0.48f,
                                    labelRadius = size.minDimension * 0.17f,
                                    finish = finish,
                                    baseColor = if (finish == VinylRecordFinish.TRANSLUCENT) {
                                        if (cfg.translucentMatchesArtwork) colorScheme.primary else Color.White
                                    } else previewBase,
                                    secondaryAccent = colorScheme.tertiary,
                                    platterAngleDeg = 0f,
                                    grooveSheenIntensity = 1.0f,
                                )
                                drawCircle(
                                    color = colorScheme.surfaceContainerHighest,
                                    radius = size.minDimension * 0.16f,
                                )
                                drawCircle(
                                    color = Color(0xFF0A0D10),
                                    radius = size.minDimension * 0.045f,
                                )
                            }
                            Text(
                                text = finish.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Tonearm Finish
            SegmentedOptionRow(
                label = "Tonearm Finish",
                options = VinylTonearmFinish.entries.map { it to it.title },
                selected = cfg.tonearmFinish,
                tagPrefix = "vinyl_tonearm_finish",
                onSelect = { onUpdate(cfg.copy(tonearmFinish = it)) },
            )

            // Tonearm Styles
            SegmentedOptionRow(
                label = "Tonearm Styles",
                options = app.dazzit.player.data.VinylTonearmStyle.entries.map { it to it.title },
                selected = cfg.tonearmStyle,
                tagPrefix = "vinyl_tonearm_style",
                onSelect = { onUpdate(cfg.copy(tonearmStyle = it)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VisualizerBlurControlsCard(
    title: String,
    autoBlurOnSongStart: Boolean,
    blurStrengthDp: Float,
    blurEffect: VisualizerBlurEffect,
    dimAlpha: Float,
    tagPrefix: String,
    onAutoBlurChange: (Boolean) -> Unit,
    onBlurStrengthChange: (Float) -> Unit,
    onBlurEffectChange: (VisualizerBlurEffect) -> Unit,
    onDimAlphaChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsSwitchRow(
            icon = Icons.Outlined.BlurOn,
            title = "Auto-Blur Art When Song Starts",
            checked = autoBlurOnSongStart,
            tag = "${tagPrefix}_auto_blur_toggle",
            onToggle = onAutoBlurChange,
        )
        StudioSliderCard(
            title = "Blur Strength",
            valueText = "${blurStrengthDp.roundToInt()} dp",
            value = blurStrengthDp,
            range = 0f..32f,
            tag = "${tagPrefix}_blur_strength_slider",
            onValueChange = onBlurStrengthChange,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.65f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "$title Blur Effect",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VisualizerBlurEffect.entries.forEach { eff ->
                        val sel = eff == blurEffect
                        Surface(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onBlurEffectChange(eff) }
                                .testTag("${tagPrefix}_blur_effect_${eff.name.lowercase()}"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                width = if (sel) 1.5.dp else 1.dp,
                                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = eff.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
        StudioSliderCard(
            title = "Background Dim",
            valueText = "${(dimAlpha * 100f).roundToInt()}%",
            value = dimAlpha,
            range = 0.05f..0.85f,
            tag = "${tagPrefix}_dim_slider",
            onValueChange = onDimAlphaChange,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> SegmentedOptionRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    tagPrefix: String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, title) ->
                val isSelected = value == selected
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(value) }
                        .testTag("${tagPrefix}_${title.lowercase().replace(" ", "_")}"),
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    ),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnalogSwatchPickerRow(
    selectedArgb: Long,
    tagPrefix: String,
    onSelect: (Long) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ANALOG_CUSTOM_COLOR_SWATCHES.forEachIndexed { idx, (label, argb) ->
            val sel = argb == selectedArgb
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (sel) 2.5.dp else 1.dp,
                        color = if (sel) Color.White else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) }
                    .semantics { contentDescription = "Custom color swatch $label" }
                    .testTag("${tagPrefix}_$idx"),
            )
        }
    }
}

@Composable
internal fun ArtworkStylingAndDisplayCard(
    settings: UserSettings,
    onSelectElementColorStyle: (PlayerElementColorStyle) -> Unit,
    onSelectBackgroundStyle: (PlayerBackgroundStyle) -> Unit,
    onSelectMiniLyricsStyle: (MiniLyricsStyle) -> Unit,
    onSelectRefreshRate: (DisplayRefreshRateTarget) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("artwork_styling_display_card"),
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerHigh.cardVeil(0.72f),
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.50f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Artwork Colors, Mini-Lyrics & Display",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.onSurface,
            )
            SegmentedOptionRow(
                label = "Player UI Elements",
                options = PlayerElementColorStyle.entries.map { it to it.title },
                selected = settings.playerElementColorStyle,
                tagPrefix = "player_element_style",
                onSelect = onSelectElementColorStyle,
            )
            SegmentedOptionRow(
                label = "Player Background",
                options = PlayerBackgroundStyle.entries.map { it to it.title },
                selected = settings.playerBackgroundStyle,
                tagPrefix = "player_bg_style",
                onSelect = onSelectBackgroundStyle,
            )
            SegmentedOptionRow(
                label = "Mini-Lyrics Window Look",
                options = MiniLyricsStyle.entries.map { it to it.title },
                selected = settings.miniLyricsStyle,
                tagPrefix = "mini_lyrics_style",
                onSelect = onSelectMiniLyricsStyle,
            )
            SegmentedOptionRow(
                label = "Target Refresh Rate (up to 185 Hz)",
                options = DisplayRefreshRateTarget.entries.map { it to it.title },
                selected = settings.displayRefreshRateTarget,
                tagPrefix = "display_refresh_rate",
                onSelect = onSelectRefreshRate,
            )
        }
    }
}

@Composable
internal fun DeclarativeThemePackCard(
    settings: UserSettings,
    onApplyThemePack: (DeclarativeThemePack) -> Unit,
    onRevertThemePack: () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    var jsonInput by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var previewPack by remember { mutableStateOf<DeclarativeThemePack?>(null) }

    val openJsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            }.onSuccess { text ->
                jsonInput = text
                DeclarativeThemePack.parseAndValidate(text)
                    .onSuccess { pack ->
                        previewPack = pack
                        feedback = "Loaded: ${pack.summary()}"
                    }
                    .onFailure { err ->
                        previewPack = null
                        feedback = err.message ?: "Invalid theme pack JSON."
                    }
            }.onFailure { err ->
                feedback = "Could not read file: ${err.message}"
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("declarative_theme_pack_card"),
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerHigh.cardVeil(0.72f),
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.50f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Custom UI Theme & Layout Pack (JSON)",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colorScheme.onSurface,
            )
            Text(
                text = "Declarative layout and color presets only — no executable code.",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
            if (!settings.activeThemePackName.isNullOrBlank()) {
                Text(
                    text = "Active pack: ${settings.activeThemePackName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.primary,
                )
            }
            OutlinedTextField(
                value = jsonInput,
                onValueChange = {
                    jsonInput = it
                    previewPack = null
                },
                label = { Text("Paste Theme Pack JSON") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("theme_pack_json_input"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { openJsonPicker.launch(arrayOf("application/json", "text/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("theme_pack_pick_file_button"),
                ) {
                    Text("Import File")
                }
                OutlinedButton(
                    onClick = {
                        val exported = DeclarativeThemePack.exportJson(
                            DeclarativeThemePack.fromCurrentSettings(settings),
                        )
                        jsonInput = exported
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Dazz It! Theme Pack", exported))
                        previewPack = DeclarativeThemePack.parseAndValidate(exported).getOrNull()
                        feedback = "Exported current setup to JSON and copied to clipboard."
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("theme_pack_export_button"),
                ) {
                    Text("Export")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val result = previewPack?.let { Result.success(it) }
                            ?: DeclarativeThemePack.parseAndValidate(jsonInput)
                        result.onSuccess { pack ->
                            onApplyThemePack(pack)
                            previewPack = pack
                            feedback = "Applied: ${pack.summary()}"
                        }.onFailure { err ->
                            previewPack = null
                            feedback = err.message ?: "Validation failed."
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("theme_pack_apply_button"),
                ) {
                    Text("Validate & Apply")
                }
                if (!settings.previousThemeSnapshotJson.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            onRevertThemePack()
                            feedback = "Reverted to previous theme snapshot."
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("theme_pack_revert_button"),
                    ) {
                        Text("Revert")
                    }
                }
            }
            if (!feedback.isNullOrBlank()) {
                Text(
                    text = feedback.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("theme_pack_feedback"),
                )
            }
        }
    }
}

