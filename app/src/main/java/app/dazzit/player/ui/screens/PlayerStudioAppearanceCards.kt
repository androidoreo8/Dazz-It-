package app.dazzit.player.ui.screens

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
import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.CassetteShellStyle
import app.dazzit.player.data.TapeAlbumCoverMode
import app.dazzit.player.data.TapeMagneticColor
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.data.VinylColorMode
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
        color = colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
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
        color = colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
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

            // Vinyl color mode (Black / Match album art / Custom)
            SegmentedOptionRow(
                label = "Vinyl color",
                options = VinylColorMode.entries.map { it to it.title },
                selected = cfg.colorMode,
                tagPrefix = "vinyl_color_mode",
                onSelect = { onUpdate(cfg.copy(colorMode = it)) },
            )

            if (cfg.colorMode == VinylColorMode.CUSTOM) {
                AnalogSwatchPickerRow(
                    selectedArgb = cfg.customVinylColorArgb,
                    tagPrefix = "vinyl_custom_swatch",
                    onSelect = { onUpdate(cfg.copy(customVinylColorArgb = it)) },
                )
            }

            // Record finish visual grid (all 16 reference finishes + Platinum, Holographic, Neon Glow)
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
                            .clickable { onUpdate(cfg.copy(recordFinish = finish)) }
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
                                    baseColor = previewBase,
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

            // Tonearm finish
            SegmentedOptionRow(
                label = "Tonearm finish",
                options = VinylTonearmFinish.entries.map { it to it.title },
                selected = cfg.tonearmFinish,
                tagPrefix = "vinyl_tonearm_finish",
                onSelect = { onUpdate(cfg.copy(tonearmFinish = it)) },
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
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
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
private fun <T> SegmentedOptionRow(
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
