package app.dazzit.player.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.DazzleArtworkStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylDeckVariation
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.LocalTelevisionPlayer
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.screens.StudioPlayer
import app.dazzit.player.ui.theme.DazzitAdaptiveMetrics
import app.dazzit.player.ui.theme.DazzitScreenClass
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.wheel.WheelPage
import app.dazzit.player.ui.wheel.WheelRow
import app.dazzit.player.ui.wheel.WheelShellState
import kotlin.math.roundToInt

/** All active phone players and deck variations usable on TV. Retired `dazhu` is excluded. */
internal data class TvPlayerOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val style: PlayerUiStyle,
    val coverDrum: Boolean = false,
    val dazzleStyle: DazzleArtworkStyle? = null,
    val cassetteLayout: CassetteDeckLayout? = null,
    val vinylVariation: VinylDeckVariation? = null,
) {
    fun matches(settings: UserSettings): Boolean = when {
        style == PlayerUiStyle.DEFAULT ->
            settings.playerUiStyle == PlayerUiStyle.DEFAULT && settings.defaultPlayerConfig.coverDrum == coverDrum
        dazzleStyle != null ->
            settings.playerUiStyle == PlayerUiStyle.APPLE_MUSIC && settings.appleMusicPlayerConfig.artworkStyle == dazzleStyle
        cassetteLayout != null ->
            settings.playerUiStyle == PlayerUiStyle.CASSETTE && settings.cassettePlayerConfig.deckLayout == cassetteLayout
        vinylVariation != null ->
            settings.playerUiStyle == PlayerUiStyle.VINYL && settings.vinylPlayerConfig.deckVariation == vinylVariation
        else -> settings.playerUiStyle == style
    }

    fun applyTo(settings: UserSettings): UserSettings = settings.copy(
        playerUiStyle = style,
        defaultPlayerConfig = if (style == PlayerUiStyle.DEFAULT) settings.defaultPlayerConfig.copy(coverDrum = coverDrum) else settings.defaultPlayerConfig,
        appleMusicPlayerConfig = if (dazzleStyle != null) settings.appleMusicPlayerConfig.copy(artworkStyle = dazzleStyle) else settings.appleMusicPlayerConfig,
        cassettePlayerConfig = if (cassetteLayout != null) settings.cassettePlayerConfig.copy(deckLayout = cassetteLayout) else settings.cassettePlayerConfig,
        vinylPlayerConfig = if (vinylVariation != null) settings.vinylPlayerConfig.copy(deckVariation = vinylVariation) else settings.vinylPlayerConfig,
    )

    fun saveTo(vm: DazzitViewModel, settings: UserSettings) {
        when {
            style == PlayerUiStyle.DEFAULT ->
                vm.setDefaultPlayerConfig(settings.defaultPlayerConfig.copy(coverDrum = coverDrum))
            dazzleStyle != null ->
                vm.setAppleMusicPlayerConfig(settings.appleMusicPlayerConfig.copy(artworkStyle = dazzleStyle))
            cassetteLayout != null ->
                vm.setCassettePlayerConfig(settings.cassettePlayerConfig.copy(deckLayout = cassetteLayout))
            vinylVariation != null ->
                vm.setVinylPlayerConfig(settings.vinylPlayerConfig.copy(deckVariation = vinylVariation))
        }
        vm.setPlayerUiStyle(style)
    }
}

internal val tvPlayerOptions: List<TvPlayerOption> = listOf(
    TvPlayerOption("default", "Default", "Cover", PlayerUiStyle.DEFAULT, coverDrum = false),
    TvPlayerOption("cover_drum", "Cover Drum", "Rolling covers", PlayerUiStyle.DEFAULT, coverDrum = true),
    TvPlayerOption("spectrum", "Spectrum", "Live bars", PlayerUiStyle.SPECTRUM),
    TvPlayerOption("dazzle_square", "Dazzle Square", "Framed cover", PlayerUiStyle.APPLE_MUSIC, dazzleStyle = DazzleArtworkStyle.SQUARE),
    TvPlayerOption("dazzle_flow", "Dazzle Flow", "Blended cover", PlayerUiStyle.APPLE_MUSIC, dazzleStyle = DazzleArtworkStyle.FLOW),
    TvPlayerOption("flow", "Flow", "Carousel", PlayerUiStyle.COVERFLOW),
    TvPlayerOption("cassette_classic", "Cassette Deck", "Hinged door", PlayerUiStyle.CASSETTE, cassetteLayout = CassetteDeckLayout.CLASSIC_DECK),
    TvPlayerOption("cassette_walkman", "Portable Deck", "Horizontal tape", PlayerUiStyle.CASSETTE, cassetteLayout = CassetteDeckLayout.PORTABLE_WALKMAN),
    TvPlayerOption("cassette_reel", "Open Reel", "Twin reels", PlayerUiStyle.CASSETTE, cassetteLayout = CassetteDeckLayout.OPEN_REEL),
    TvPlayerOption("vinyl_standard", "Vinyl Platter", "Full record", PlayerUiStyle.VINYL, vinylVariation = VinylDeckVariation.STANDARD),
    TvPlayerOption("vinyl_edge", "Edge Deck", "Side record", PlayerUiStyle.VINYL, vinylVariation = VinylDeckVariation.EDGE_ZOOMED),
    TvPlayerOption("cd_player", "CD Player", "Portable lid", PlayerUiStyle.CD_PLAYER),
    TvPlayerOption("cd_tray", "CD Tray", "Slide tray", PlayerUiStyle.CD_TRAY),
    TvPlayerOption("dazu", "dazu!", "Visual rhythm", PlayerUiStyle.DAZU_OSU),
)

@Composable
internal fun TvPlayerPicker(
    ui: DazzitUiState,
    vm: DazzitViewModel,
    page: WheelPage,
    state: WheelShellState,
) {
    TvPlayerPickerLayout(
        ui = ui,
        page = page,
        onSelect = { option ->
            option.saveTo(vm, vm.uiState.value.settings)
            state.pop()
        },
    )
}

@Composable
internal fun TvPlayerPickerLayout(
    ui: DazzitUiState,
    page: WheelPage,
    onSelect: (TvPlayerOption) -> Unit,
) {
    val byId = remember { tvPlayerOptions.associateBy { it.id } }
    val rows = remember(ui.settings, onSelect) {
        tvPlayerOptions.map { option ->
            val subtitle = if (option.matches(ui.settings)) "Selected" else option.subtitle
            WheelRow(option.id, option.title, subtitle) { onSelect(option) }
        }
    }
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current && !systemMotionOff()
    val colors = rememberHigColors()
    val frameShape = ContinuousRoundedShape(HigRadius.sheet)
    TvList(page, rows, modifier = Modifier.testTag("tv_player_picker")) { row ->
        val option = byId[row.key] ?: tvPlayerOptions.first()
        val previewState = remember(ui, option) { ui.copy(settings = option.applyTo(ui.settings)) }
        Column(
            modifier = Modifier.fillMaxWidth(0.46f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            TvHeading("Player style")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(frameShape)
                    .background(colors.secondaryGroupedBackground)
                    .border(1.dp, colors.separator, frameShape)
                    .focusProperties {
                        canFocus = false
                        onEnter = { cancelFocusChange() }
                    }
                    .testTag("tv_player_picker_preview"),
                contentAlignment = Alignment.Center,
            ) {
                CompositionLocalProvider(LocalTelevisionPlayer provides true) {
                    TvScaledDeckPreview(previewState, animate)
                }
            }
            Text(
                text = tvLabel(option.title),
                style = HigType.title1,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tvLabel(if (option.matches(ui.settings)) "Current player" else option.subtitle),
                style = HigType.title3,
                color = if (option.matches(ui.settings)) colors.accent else colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TvScaledDeckPreview(state: DazzitUiState, animate: Boolean) {
    val previewAdaptive = remember {
        DazzitAdaptiveMetrics(widthDp = 960.dp, heightDp = 540.dp, screenClass = DazzitScreenClass.EXPANDED_TABLET)
    }
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            CompositionLocalProvider(LocalDazzitAdaptive provides previewAdaptive) {
                Box(Modifier.fillMaxSize()) { StudioPlayer(state, animate = animate, open = false, lyrics = false) }
            }
        },
    ) { children, constraints ->
        val baseW = 960
        val baseH = 540
        val child = children.single().measure(Constraints.fixed(baseW, baseH))
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val scale = minOf(w.toFloat() / baseW, h.toFloat() / baseH)
        layout(w, h) {
            child.placeWithLayer(((w - baseW * scale) / 2f).roundToInt(), ((h - baseH * scale) / 2f).roundToInt()) {
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                clip = true
            }
        }
    }
}
