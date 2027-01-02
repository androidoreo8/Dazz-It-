package app.dazzit.player.share

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.syncDspChain
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun DazzitViewModel.applyPreset(
    p: ListeningPreset,
    look: Boolean,
    sound: Boolean,
    hasMicPermission: Boolean,
    allowMic: Boolean,
) {
    if (sound) {
        clearActiveEarmagination()
        val current = uiState.value
        val roomResult = ListeningPreset.applyRoomPreset(
            current = current.settings.headphoneRooms,
            roomKey = current.roomKey,
            isHeadphone = current.isHeadphoneOutput(),
            hasMicPermission = hasMicPermission,
            allowMic = allowMic,
            presetRoom = p.dazzmosphere,
            presetDazzhhh = p.dazzhhh,
        )
        val next = current.settings.copy(
            graphicEqEnabled = p.graphicOn, graphicEqBandsDb = p.gains,
            toneEnabled = p.tone, bassDb = p.bass, trebleDb = p.treble, crossfeed = p.crossfeed,
            tubeAmp = p.tube, r2rDac = p.ladder, tuning432 = p.tuning, pureMode = p.pure,
            headphoneRooms = roomResult.rooms,
        )
        _uiState.update {
            it.copy(
                settings = next, eqEnabled = p.eqOn, eqPreset = p.eq,
                eqAudition = null, eqError = null,
                roomPreview = if (roomResult.changed) null else it.roomPreview,
            )
        }
        syncDspChain()
        syncMediaSession(force = true)
        roomResult.notice?.let { setTransientStatus(it) }
        viewModelScope.launch {
            try {
                settingsStore.savePresetSound(next, saveRooms = roomResult.changed)
            } catch (_: java.io.IOException) {
                setTransientStatus("Couldn’t save sound settings")
            }
        }
    }
    if (look) {
        setPlayerUiStyle(requireNotNull(p.layout.player))
        setCdPlayerConfig(uiState.value.settings.cdPlayerConfig.copy(tray = p.tray))
        setLibraryTheme(requireNotNull(p.layout.library))
        setDefaultLibraryStyle(p.libraryStyle)
        setSeekbarStyle(requireNotNull(p.layout.seekbar))
        setShowArtworkWaveOverlay(requireNotNull(p.layout.waveform))
        setShowBottomLyricsCaption(requireNotNull(p.layout.captions))
        setFadeSeekbar(requireNotNull(p.layout.fadeSeekbar))
        setXmbColorTheme(p.theme)
        setCustomAccent(p.accent)
        setXmbGradientVariant(p.gradient)
        setAppUiShell(p.shell)
    }
}

private suspend fun sharePreset(context: Context, code: String) {
    val uri = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "share_cards").apply { mkdirs() }
        val file = File.createTempFile("preset_", ".dazzpreset", folder)
        file.writeText(code)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("Preset", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Share preset"))
}

@Composable
internal fun PresetPanel(vm: DazzitViewModel, incoming: ListeningPreset?, close: () -> Unit) {
    val context = LocalContext.current
    val shelf = remember { context.getSharedPreferences(ListeningPreset.PREFS_NAME, Context.MODE_PRIVATE) }
    var names by remember { mutableStateOf(shelf.all.keys.sorted()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf(incoming) }
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            loading = true
            scope.launch {
                preview = withContext(Dispatchers.IO) {
                    runCatching {
                        require(uri.scheme == "content" && !uri.authority.isNullOrBlank())
                        require(!uri.authority.orEmpty().substringAfterLast('@').startsWith(context.packageName + "."))
                        context.contentResolver.openInputStream(uri)?.use { ListeningPreset.read(it) }
                    }.getOrNull()
                }
                message = if (preview == null) "Invalid preset file" else ""
                loading = false
            }
        }
    }
    val preset = preview
    if (message.isNotEmpty()) Text(message)
    if (loading) {
        Text("Reading preset…")
    } else if (preset == null) {
        HigButton("Save current look and sound", {
            val state = vm.uiState.value
            val savedRoom = if (state.isHeadphoneOutput()) state.settings.headphoneRooms[state.roomKey] else null
            preview = ListeningPreset.capture(
                state.settings, state.eqEnabled, state.eqPreset,
                dazzmosphere = savedRoom?.let(RoomPreset::from),
                dazzhhh = savedRoom?.compensation?.clamped(),
            )
            message = if (preview == null) "This EQ can’t be saved in a preset." else ""
        })
        HigButton("Open preset file", {
            runCatching { open.launch(arrayOf("*/*")) }.onFailure { message = "File picker unavailable" }
        }, style = HigButtonStyle.Tinted)
        for (name in names) {
            HigButton(name, {
                preview = ListeningPreset.parse(shelf.getString(name, null).orEmpty())
                selected = name.takeIf { preview != null }
                message = if (preview == null) "Unsupported preset" else ""
            }, style = HigButtonStyle.Gray)
        }
    } else key(preset) {
        val old = selected
        var name by remember { mutableStateOf(old.orEmpty()) }
        var deleting by remember { mutableStateOf(false) }
        var qr by remember { mutableStateOf(false) }
        val code = remember { preset.encode() }
        fun done() {
            names = shelf.all.keys.sorted()
            selected = null
            preview = null
            message = ""
        }
        OutlinedTextField(name, { if (it.length <= 40 && it.none(Char::isISOControl)) name = it },
            Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name on this device") })
        val clean = name.trim()
        HigButton(if (old == null) "Save preset" else "Rename", {
            val edit = shelf.edit()
            if (old != null) edit.remove(old)
            edit.putString(clean, code).apply()
            done()
        }, enabled = clean.isNotEmpty() && clean !in names)
        if (clean in names && clean != old) Text("Name already in use")
        PresetPreview(preset, vm, close)
        HigButton("Share preset file", {
            scope.launch {
                runCatching { sharePreset(context, code) }.onFailure { message = "Couldn’t share preset" }
            }
        }, style = HigButtonStyle.Tinted)
        if (code.length <= 1024) {
            HigButton(if (qr) "Hide code" else "Show code", { qr = !qr }, style = HigButtonStyle.Tinted)
            if (qr) OfferQr(code)
        } else Text("This preset needs a file.")
        if (old != null) {
            HigButton(if (deleting) "Confirm deletion" else "Delete", {
                if (deleting) {
                    shelf.edit().remove(old).apply()
                    done()
                } else deleting = true
            }, style = HigButtonStyle.Plain, destructive = true)
        }
        HigButton("Back to presets", { done() }, style = HigButtonStyle.Plain)
    }
}

@Composable
private fun PresetPreview(p: ListeningPreset, vm: DazzitViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val uiState by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val onHeadphones = uiState.isHeadphoneOutput()
    val hasMicPermission = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    var look by remember { mutableStateOf(true) }
    var sound by remember { mutableStateOf(true) }
    var allowMic by remember(p) { mutableStateOf(false) }
    fun state(on: Boolean) = if (on) "on" else "off"
    HigToggleRow("Appearance", look, { look = it })
    val library = if (p.layout.library == LibraryTheme.DEFAULT) p.libraryStyle.title else p.layout.library?.title
    Text("${p.shell.title}, ${p.theme.title}, ${p.gradient.title}\n" +
        "${p.layout.player?.title}, $library, ${p.layout.seekbar?.title}\n" +
        "Tray ${state(p.tray)}, waveform ${state(p.layout.waveform == true)}, " +
        "lyrics ${state(p.layout.captions == true)}, fade ${state(p.layout.fadeSeekbar == true)}")
    HigToggleRow("Sound", sound, { sound = it })
    val roomText = p.dazzmosphere?.let { state(it.enabled) } ?: "unchanged"
    val noiseText = p.dazzhhh?.let { state(it.enabled) } ?: "unchanged"
    Text("Pure mode ${state(p.pure)}, crossfeed ${p.crossfeed.title}\n" +
        "Dazzmosphere $roomText, Dazzhhh $noiseText\n" +
        "Tone ${state(p.tone)}, bass ${p.bass} dB, treble ${p.treble} dB\n" +
        "Tube ${state(p.tube.enabled)}, ${p.tube.topology.title}\n" +
        "Ladder ${state(p.ladder.enabled)}, ${p.ladder.topology.title}\n" +
        "Tuning ${state(p.tuning.enabled)}, ${p.tuning.referenceHz} Hz, tempo ${p.tuning.tempo}\n" +
        "Graphic EQ ${state(p.graphicOn)}, ${p.gains.size} bands\nParametric EQ ${state(p.eqOn)}")
    if (sound && p.dazzhhh?.enabled == true) {
        val micNote = when {
            !onHeadphones -> "Connect headphones first"
            !hasMicPermission -> "Allow microphone in Sound settings first"
            else -> "Uses phone mic while playing"
        }
        HigToggleRow(
            title = "Enable Dazzhhh mic",
            checked = allowMic && onHeadphones && hasMicPermission,
            onCheckedChange = { allowMic = it },
            enabled = onHeadphones && hasMicPermission,
            subtitle = micNote,
        )
    }
    var details by remember { mutableStateOf(false) }
    HigButton(if (details) "Hide levels" else "Review levels", { details = !details }, style = HigButtonStyle.Plain)
    if (details) {
        Text("Graphic gains in dB\n" + p.gains.joinToString())
        EqPreview(p.eq)
        Text("Tube drive ${p.tube.drive}, bias ${p.tube.biasAsymmetry}, warmth ${p.tube.transformerWarmth}, mix ${p.tube.wetMix}\n" +
            "Ladder texture ${p.ladder.ladderTexture}, rolloff ${p.ladder.nosRolloff}, warmth ${p.ladder.analogWarmth}, mix ${p.ladder.wetMix}")
        p.dazzmosphere?.let {
            Text("Dazzmosphere angle ${it.angle}, distance ${it.distance} m, room ${(it.room * 100).roundToInt()}%")
        }
        p.dazzhhh?.let {
            Text("Dazzhhh strength ${(it.strength * 100).roundToInt()}%")
        }
    }
    if (sound) Text("Lower the volume before applying new levels.")
    HigButton("Apply selected", {
        val micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        vm.applyPreset(p, look, sound, hasMicPermission = micGranted, allowMic = allowMic)
        close()
    }, enabled = look || sound)
}
