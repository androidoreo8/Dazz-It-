package app.dazzit.player.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SIDE = 512
private const val MAX_TEXT = 1024
private const val MAX_SIDE = 1024

private fun offerPixels(text: String): IntArray {
    require(text.length in 1..MAX_TEXT)
    val qr = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, SIDE, SIDE, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"),
    )
    return IntArray(SIDE * SIDE) { if (qr[it % SIDE, it / SIDE]) 0xff000000.toInt() else -1 }
}

private fun readCode(w: Int, h: Int, pixels: IntArray): String {
    require(w in 1..MAX_SIDE && h in 1..MAX_SIDE && pixels.size == w * h)
    val source = RGBLuminanceSource(w, h, pixels)
    val text = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    require(text.length in 1..MAX_TEXT && text.none { it.isISOControl() })
    return text
}

@Composable
internal fun OfferQr(text: String) = key(text) {
    // Do not show a previous offer while generating its replacement.
    val result by produceState<Result<Bitmap>?>(null) {
        value = withContext(Dispatchers.Default) {
            runCatching { Bitmap.createBitmap(offerPixels(text), SIDE, SIDE, Bitmap.Config.ARGB_8888) }
        }
    }
    val image = result?.getOrNull()
    if (result == null) {
        Spacer(Modifier.size(208.dp))
    } else if (image != null) {
        Image(
            image.asImageBitmap(), "Dazz It! invitation QR code", Modifier.size(208.dp),
            filterQuality = FilterQuality.None,
        )
    } else {
        Text("QR code unavailable")
    }
}

private object LocalImage : ActivityResultContracts.GetContent() {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private fun selectedImage(context: Context, uri: Uri): Bitmap {
    val authority = uri.authority?.substringAfterLast('@')
    require(uri.scheme == "content" && !authority.isNullOrEmpty())
    require(!authority.startsWith(context.packageName + "."))
    // One bounded input for both passes so a provider cannot swap the image after sizing.
    val bytes = ByteArray(4 * 1024 * 1024)
    var length = 0
    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
        while (length < bytes.size) {
            val read = input.read(bytes, length, bytes.size - length)
            if (read < 0) break
            require(read > 0)
            length += read
        }
        require(length > 0 && input.read() == -1)
    }
    val options = BitmapFactory.Options().apply { inSampleSize = 1; inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, length, options)
    require(options.outWidth in 1..8192 && options.outHeight in 1..8192)
    while (maxOf(options.outWidth, options.outHeight) > MAX_SIDE * options.inSampleSize) {
        options.inSampleSize *= 2
    }
    options.inJustDecodeBounds = false
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, length, options))
}

@Composable
internal fun ScanOffer(onText: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun scan(load: (() -> Bitmap)?) {
        if (load == null) {
            status = "Scan cancelled"
            return
        }
        busy = true
        status = "Reading QR code…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = load()
                    val w = bitmap.width
                    val h = bitmap.height
                    require(w in 1..MAX_SIDE && h in 1..MAX_SIDE)
                    val pixels = IntArray(w * h)
                    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                    readCode(w, h, pixels)
                }.getOrNull()
            }
            busy = false
            status = if (result == null) "Couldn’t read a QR code. Try a closer image." else ""
            if (result != null) onText(result)
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { image ->
        if (image == null) scan(null) else scan { image }
    }
    val gallery = rememberLauncherForActivityResult(LocalImage) { uri ->
        if (uri == null) scan(null) else scan { selectedImage(context, uri) }
    }
    HigButton("Scan with camera", {
        runCatching { camera.launch(null) }.onFailure { status = "Camera unavailable" }
    }, enabled = !busy)
    HigButton("Choose QR image", {
        runCatching { gallery.launch("image/*") }.onFailure { status = "Image picker unavailable" }
    }, style = HigButtonStyle.Tinted, enabled = !busy)
    if (status.isNotEmpty()) Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
