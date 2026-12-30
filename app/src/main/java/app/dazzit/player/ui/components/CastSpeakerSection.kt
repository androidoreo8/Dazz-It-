package app.dazzit.player.ui.components

import app.dazzit.player.ui.screens.searchTarget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.localOnly

/** Shared speaker picker and remote controls for both shells. */
@Composable
internal fun CastSpeakerSection(vm: DazzitViewModel, autoSearch: Boolean = false) {
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val localOnly = state.localOnly
    val target = cast.target

    LaunchedEffect(autoSearch, localOnly) {
        if (autoSearch && !localOnly) vm.cast.discover()
    }

    val footer = when {
        localOnly -> null
        cast.googleUnavailable -> "Google Cast unavailable. You can still use UPnP and DLNA. Not encrypted, so use Wi-Fi you trust."
        else -> "Google Cast, UPnP and DLNA on this network. Not encrypted, so use Wi-Fi you trust."
    }
    HigListSection(header = "Speakers", modifier = Modifier.searchTarget("cast_speakers"), footer = footer) {
        if (target != null) {
            HigListRow(
                title = "Casting to ${target.name}",
                leadingIcon = Icons.Outlined.Speaker,
                trailing = {
                    HigButton(
                        text = "Stop",
                        style = HigButtonStyle.Plain,
                        onClick = { vm.cast.stop() },
                        modifier = Modifier.testTag("cast_speaker_stop"),
                    )
                },
            )
            cast.volume?.let { volume ->
                var dragged by remember { mutableStateOf<Float?>(null) }
                HigSlider(
                    value = dragged ?: volume.toFloat(),
                    onValueChange = {
                        dragged = it
                        vm.cast.setVolume(it.toInt())
                    },
                    onValueChangeFinished = { dragged = null },
                    valueRange = 0f..100f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .semantics { contentDescription = "Speaker volume" },
                )
            }
        }
        if (!localOnly) {
            cast.connecting?.let { device ->
                HigListRow(
                    title = "Connecting to ${device.name}",
                    leadingIcon = Icons.Outlined.Cast,
                    trailing = {
                        HigButton(text = "Cancel", style = HigButtonStyle.Plain, onClick = vm.cast::cancelConnection)
                    },
                )
            }
            cast.googleDevices.filter { it != target && it != cast.connecting }.forEach { device ->
                HigListRow(
                    title = device.name,
                    subtitle = "Google Cast",
                    leadingIcon = Icons.Outlined.Cast,
                    onClick = { vm.cast.connectGoogle(device) },
                )
            }
            cast.renderers.filter { it.udn != target?.udn }.forEach { renderer ->
                HigListRow(
                    title = renderer.name,
                    subtitle = "UPnP / DLNA",
                    leadingIcon = Icons.Outlined.Speaker,
                    onClick = { vm.cast.connect(renderer) },
                )
            }
        }
        HigListRow(
            title = when {
                localOnly -> "Switch to Mixed to cast"
                cast.searching -> "Looking for speakers"
                else -> cast.message ?: when {
                    !cast.searched -> "Find a speaker"
                    cast.renderers.isEmpty() && cast.googleDevices.isEmpty() -> "No speakers found"
                    else -> "Search again"
                }
            },
            showDivider = false,
            trailing = {
                HigButton(
                    text = if (cast.searching) "Searching…" else "Search",
                    style = HigButtonStyle.Plain,
                    enabled = !cast.searching && !localOnly,
                    onClick = { vm.cast.discover() },
                    modifier = Modifier.testTag("cast_speaker_search"),
                )
            },
        )
    }
}

/** Always-visible reminder that sound is playing elsewhere, with the way out. */
@Composable
internal fun CastBanner(vm: DazzitViewModel, modifier: Modifier = Modifier) {
    val cast by vm.cast.state.collectAsStateWithLifecycle()
    val target = cast.target ?: return
    Surface(
        modifier = modifier.testTag("cast_banner"),
        shape = ContinuousRoundedShape(HigRadius.group),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Speaker, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = "Casting to ${target.name}",
                style = HigType.footnote,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            HigButton(text = "Stop", style = HigButtonStyle.Plain, onClick = { vm.cast.stop() })
        }
    }
}
