package app.dazzit.player.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.core.dsp.TipSeal
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.NoiseStatus
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSelectRow
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.roundToInt

/** One owner and one visible microphone indicator for every shell. */
@Composable
internal fun DazzhhhHost(vm: DazzitViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, vm) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.noiseMonitor.observe() }
    }
    val status by vm.noiseMonitor.status.collectAsStateWithLifecycle()
    if (status != NoiseStatus.LISTENING) return
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.background(colors.primary, ContinuousRoundedShape(HigRadius.control))
                .padding(horizontal = HigSpacing.x1, vertical = 2.dp).testTag("dazzhhh_mic"),
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Mic, "Phone microphone active", Modifier.size(14.dp), tint = colors.onPrimary)
            Text("Dazzhhh", style = HigType.caption1, color = colors.onPrimary)
        }
    }
}

@Composable
internal fun DazzhhhRow() {
    val vm = LocalAudioTools.current ?: return
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val status by vm.noiseMonitor.status.collectAsStateWithLifecycle()
    val saved = state.settings.headphoneRooms[state.roomKey].compensation
    val detail = when {
        !saved.enabled -> "Off"
        status == NoiseStatus.LISTENING -> "Listening"
        status == NoiseStatus.LEAK -> "Stopped"
        else -> "Paused"
    }
    AudioToolRow("Dazzhhh", detail, Icons.Outlined.Mic) {
        key(state.roomKey) { NoisePanel(vm, state, status) }
    }
}

@Composable
private fun NoisePanel(vm: DazzitViewModel, state: DazzitUiState, status: NoiseStatus) {
    val route = state.roomKey
    val saved = state.settings.headphoneRooms[route].compensation
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    var requestedRoute by rememberSaveable { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted && requestedRoute == route) vm.saveNoise(route, saved.copy(enabled = true))
        requestedRoute = null
    }
    Text("Dynamic Noise Compensation", style = HigType.footnote, color = MaterialTheme.colorScheme.primary)
    val promptOff = rememberPureModeOffPrompt()
    val pure = promptOff != null
    HigToggleRow(
        "Lift quiet parts", saved.enabled,
        { enable ->
            if (promptOff != null) {
                promptOff()
            } else {
                denied = false
                if (enable && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestedRoute = route
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                } else vm.saveNoise(route, saved.copy(enabled = enable))
            }
        },
        modifier = Modifier.pureModeDim(pure).testTag("dazzhhh_toggle"),
        subtitle = if (pure) PAUSED_BY_PURE_MODE else null,
        enabled = saved.enabled || state.roomAvailable() || pure,
        showDivider = false,
    )
    Text(
        "The phone mic listens only while the app is open. Its sound is never saved or sent.",
        style = HigType.footnote, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val reason = when {
        denied -> NoiseStatus.PERMISSION.message
        !state.rustFidelityActive -> "Unavailable in this build."
        state.casting -> "Paused while casting."
        state.activeTrack?.codec?.isDsd() == true -> "Paused for DSD."
        !state.roomAvailable() -> "Connect headphones and choose stereo or mono music."
        !saved.enabled -> null
        pure -> PAUSED_BY_PURE_MODE
        state.eqAudition != null -> "Paused during the listening test."
        !state.isPlaying -> "Play music to start listening."
        else -> status.message
    }
    if (reason != null) Text(reason, style = HigType.footnote)
    if (!saved.enabled) return
    if (status == NoiseStatus.LISTENING) BandMeter(vm)
    var strength by remember(saved.strength) { mutableStateOf(saved.strength) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Strength", style = HigType.body)
        Text("${(strength * 100).roundToInt()}%", style = HigType.body, color = MaterialTheme.colorScheme.primary)
    }
    HigSlider(
        strength, { strength = it }, Modifier.semantics { contentDescription = "Strength" },
        rotary = true, onValueChangeFinished = { vm.saveNoise(route, saved.copy(strength = strength)) },
    )
    SharedEarSeal(vm, state)
}

/** A subjective comparison. A phone outside the ear cannot measure insertion loss. */
@Composable
internal fun SharedEarSeal(vm: DazzitViewModel, state: DazzitUiState) {
    val route = state.roomKey
    val fit = state.settings.headphoneRooms[route].ears
    var testing by remember(route) { mutableStateOf(false) }
    HigListSection(header = if (testing) "How much quieter?" else "Isolation") {
        if (testing) {
            Text(
                "With music paused, tap two fingers together beside your ear before and after putting the tips in.",
                Modifier.padding(HigSpacing.x2), style = HigType.footnote,
            )
        }
        TipSeal.entries.forEach { seal ->
            val label = when (seal) {
                TipSeal.VENTED -> "A little"
                TipSeal.SILICONE -> "Much quieter"
                TipSeal.FOAM -> "Barely audible"
            }
            HigSelectRow(
                if (testing) label else seal.label,
                selected = !testing && fit.seal == seal,
                onClick = {
                    vm.saveSeal(route, seal)
                    testing = false
                },
                subtitle = if (testing) null else "About ${seal.isolationDb.roundToInt()} dB",
            )
        }
        HigButton(
            if (testing) "Cancel" else "Tap test (recommended)", { testing = !testing },
            Modifier.fillMaxWidth().testTag("dazzhhh_tap"), style = HigButtonStyle.Gray,
        )
    }
}

@Composable
private fun BandMeter(vm: DazzitViewModel) {
    val bands by vm.noiseMonitor.bands.collectAsStateWithLifecycle()
    val reading = bands ?: return
    val noise = MaterialTheme.colorScheme.onSurfaceVariant
    val help = MaterialTheme.colorScheme.primary
    val compact = !LocalDazzitMotion.current.enabled || LocalDeepPerformanceMode.current
    val peak = (reading.helpDb.maxOrNull() ?: 0f).roundToInt()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Noise", style = HigType.footnote, color = noise)
        Text("Help  +$peak dB", style = HigType.footnote, color = help)
    }
    // Discrete readings, never an animation or a display-rate clock.
    Canvas(
        Modifier.fillMaxWidth().height(if (compact) 48.dp else 76.dp).semantics {
            contentDescription = "Noise and help from bass to treble, peak help $peak decibels"
        },
    ) {
        val step = size.width / reading.noiseDb.size.coerceAtLeast(1)
        reading.noiseDb.forEachIndexed { i, level ->
            val height = ((level + 80f) / 80f).coerceIn(0f, 1f) * size.height
            val gain = (reading.helpDb[i] / 9f).coerceIn(0f, 1f) * size.height
            drawRect(noise, Offset(step * i, size.height - height), Size(step * 0.5f, height))
            drawRect(help, Offset(step * (i + 0.5f), size.height - gain), Size(step * 0.3f, gain))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("80 Hz", style = HigType.caption1)
        Text("1 kHz", style = HigType.caption1)
        Text("6300 Hz", style = HigType.caption1)
    }
}
