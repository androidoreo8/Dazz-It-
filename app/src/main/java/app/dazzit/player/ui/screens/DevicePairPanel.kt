package app.dazzit.player.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.share.readQr
import app.dazzit.player.share.rememberQrCamera
import app.dazzit.player.stream.dacit.pair.*
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSpacing
import kotlinx.coroutines.*

@RequiresApi(33)
@Composable
internal fun DevicePairPanel(scanned: String = "", exit: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var profile by remember { mutableStateOf<PairProfile?>(null) }
    var input by remember(scanned) { mutableStateOf(scanned.takeIf(::validPin).orEmpty()) }
    var message by remember { mutableStateOf("Checking device identity…") }
    var proof by remember { mutableStateOf<WifiProof?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var confirmForget by remember { mutableStateOf(false) }

    fun stop() {
        proof?.let {
            DevicePairing.end(it)
            job?.cancel()
            proof = null
            message = "Verification stopped."
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) stop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); stop() }
    }
    LaunchedEffect(proof) {
        val pending = proof ?: return@LaunchedEffect
        delay(60_000)
        if (proof === pending) stop()
    }
    BackHandler { stop(); exit() }
    LaunchedEffect(context) {
        profile = withContext(Dispatchers.IO) { runCatching { DevicePairing.load(context) }.getOrNull() }
        message = if (profile == null) "Secure identity unavailable." else ""
    }
    var reading by remember { mutableStateOf(false) }
    val camera = rememberQrCamera(
        onResult = { load ->
            if (load != null) {
                reading = true
                message = "Reading QR code…"
                scope.launch {
                    input = withContext(Dispatchers.IO) {
                        runCatching { readQr(load(), ::decodePin) }.getOrDefault("")
                    }
                    message = if (input.isEmpty()) "Move closer or enter the fingerprint." else ""
                    reading = false
                }
            }
        },
        onUnavailable = { message = "No camera. Enter the fingerprint." },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Device identity", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        HigButton("Done", { stop(); exit() }, style = HigButtonStyle.Plain)
    }
    Text("Identity only. No audio or remote controls.", style = MaterialTheme.typography.bodySmall)
    if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary)
    val local = profile ?: return
    val saved = local.peer
    if (saved != null && scanned.isNotEmpty() && scanned != saved) {
        Text("This code doesn’t match your saved device. Manage the saved device from DACIt.")
        return
    }
    val pin = saved ?: input

    fun start(host: Boolean) {
        if (proof != null || lifecycle.currentState != Lifecycle.State.RESUMED) return
        val session = runCatching { DevicePairing.begin(local, pin) }.getOrNull()
        if (session == null) {
            message = "Wait a few seconds and try again."
            return
        }
        proof = session
        message = if (host) "Visible on Wi-Fi for up to a minute." else "Looking on Wi-Fi…"
        job = scope.launch {
            try {
                session.verify(context, host)
                ensureActive()
                check(lifecycle.currentState == Lifecycle.State.RESUMED)
                profile = withContext(Dispatchers.IO) { DevicePairing.save(context, session) }
                message = "Identity verified. Disconnected."
                input = ""
            } catch (error: Exception) {
                ensureActive()
                message = "Couldn’t verify. Check both fingerprints and Wi-Fi."
            } finally {
                DevicePairing.end(session)
                if (proof === session) proof = null
            }
        }
    }

    if (proof != null) {
        HigButton("Cancel", { stop() }, style = HigButtonStyle.Tinted)
        return
    }
    val own = local.identity.pin
    Text("This device", style = MaterialTheme.typography.labelLarge)
    if (saved == null) {
        val qr = remember(own) { Bitmap.createBitmap(qrPixels(own), 400, 400, Bitmap.Config.ARGB_8888).asImageBitmap() }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Image(qr, "This device’s public fingerprint", Modifier.size(184.dp))
        }
    }
    Text(own.chunked(8).joinToString(" "), fontFamily = FontFamily.Monospace)
    if (saved == null) {
        Text("On both devices, scan or enter the full fingerprint from the other screen.")
        HigButton("Scan fingerprint", {
            input = ""
            camera()
        }, style = HigButtonStyle.Tinted, enabled = !reading)
        OutlinedTextField(input, { value ->
            input = value.take(128).filterNot { it.isWhitespace() }.uppercase().take(65)
            message = ""
        }, label = { Text("Other fingerprint, ${input.length} of 64") }, modifier = Modifier.fillMaxWidth())
        if (pin == own) Text("Use the other device’s fingerprint.")
    } else {
        Text("Saved device", style = MaterialTheme.typography.labelLarge)
        Text(saved.chunked(8).joinToString(" "), fontFamily = FontFamily.Monospace)
        if (confirmForget) {
            Text("Remove trust on this device?")
            HigButton("Remove trust", {
                scope.launch {
                    val updated = withContext(Dispatchers.IO) {
                        runCatching { DevicePairing.forget(context, local) }.getOrNull()
                    }
                    if (updated != null) profile = updated
                    confirmForget = false
                    message = if (updated != null) "Device forgotten." else "Couldn’t remove trust."
                }
            }, destructive = true)
            HigButton("Cancel", { confirmForget = false }, style = HigButtonStyle.Plain)
            return
        }
        HigButton("Forget device", { confirmForget = true }, style = HigButtonStyle.Plain, destructive = true)
    }
    Text("Check both fingerprints. On the same Wi-Fi, tap Host on one device and Join on the other.")
    val ready = validPin(pin) && pin != own
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        HigButton("Host", { start(true) }, Modifier.weight(1f), enabled = ready)
        HigButton("Join", { start(false) }, Modifier.weight(1f), enabled = ready)
    }
}
