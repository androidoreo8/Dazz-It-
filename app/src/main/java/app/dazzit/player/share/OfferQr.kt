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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.dazzit.player.stream.dacit.pair.readQrText
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val SIDE = 512
private const val MAX_TEXT = 1024
private const val MAX_SIDE = 1024
private const val GALLERY_BYTES = 4 * 1024 * 1024
private const val GALLERY_SIDE = 8192
// A camera writes far larger pictures than a saved invitation, up to about 200 megapixels.
private const val PHOTO_BYTES = 64L * 1024 * 1024
private const val PHOTO_SIDE = 16384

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
    val text = requireNotNull(readQrText(BinaryBitmap(HybridBinarizer(source))))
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
    val bytes = ByteArray(GALLERY_BYTES)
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
    return decodeQrImage(GALLERY_SIDE) { BitmapFactory.decodeByteArray(bytes, 0, length, it) }
}

/** The smallest power of two that brings an accepted picture within the reader's size. */
internal fun qrSampleSize(width: Int, height: Int, limit: Int): Int {
    require(width in 1..limit && height in 1..limit)
    var sample = 1
    while (maxOf(width, height) > MAX_SIDE * sample) sample *= 2
    return sample
}

/** Sizes the picture first, then decodes it small enough to read. */
private fun decodeQrImage(limit: Int, decode: (BitmapFactory.Options) -> Bitmap?): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    decode(options)
    options.inSampleSize = qrSampleSize(options.outWidth, options.outHeight, limit)
    options.inJustDecodeBounds = false
    return requireNotNull(decode(options))
}

/** Reads a picture, then once more at half size, which smooths the moiré of a photographed screen. */
internal fun readQr(image: Bitmap, read: (Int, Int, IntArray) -> String): String {
    fun attempt(bitmap: Bitmap): String {
        val w = bitmap.width
        val h = bitmap.height
        require(w in 1..MAX_SIDE && h in 1..MAX_SIDE)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return read(w, h, pixels)
    }
    return runCatching { attempt(image) }.getOrElse {
        attempt(Bitmap.createScaledBitmap(image, image.width / 2, image.height / 2, true))
    }
}

// One fixed name, so a result that arrives after the activity is rebuilt still finds its photo.
internal fun scanPhotoFile(cacheDir: File): File = File(File(cacheDir, "qr_scan"), "photo.jpg")

/** A photo nobody is waiting for was left by an earlier run. */
internal fun clearLeftoverScan(cacheDir: File, pending: Boolean) {
    if (!pending) scanPhotoFile(cacheDir).delete()
}

/**
 * Returns the action that opens the camera for a full-size photo. [onResult] gets null on cancel,
 * otherwise a loader to run off the main thread; the loader deletes the photo.
 */
@Composable
internal fun rememberQrCamera(onResult: ((() -> Bitmap)?) -> Unit, onUnavailable: () -> Unit): () -> Unit {
    val context = LocalContext.current.applicationContext
    var pending by rememberSaveable { mutableStateOf(false) }
    // Runs before the launcher registers, which is when a waiting result is delivered.
    remember {
        clearLeftoverScan(context.cacheDir, pending)
        true
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        pending = false
        val file = scanPhotoFile(context.cacheDir)
        if (saved) {
            onResult {
                try {
                    require(file.length() in 1..PHOTO_BYTES)
                    decodeQrImage(PHOTO_SIDE) { BitmapFactory.decodeFile(file.path, it) }
                } finally {
                    file.delete()
                }
            }
        } else {
            file.delete()
            onResult(null)
        }
    }
    return {
        val file = scanPhotoFile(context.cacheDir)
        runCatching {
            file.parentFile?.mkdirs()
            file.delete()
            pending = true
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
        }.onFailure {
            pending = false
            file.delete()
            onUnavailable()
        }
    }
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
                runCatching { readQr(load(), ::readCode) }.getOrNull()
            }
            busy = false
            status = if (result == null) "Couldn’t read a QR code. Try a closer image." else ""
            if (result != null) onText(result)
        }
    }
    val camera = rememberQrCamera(onResult = { scan(it) }, onUnavailable = { status = "Camera unavailable" })
    val gallery = rememberLauncherForActivityResult(LocalImage) { uri ->
        if (uri == null) scan(null) else scan { selectedImage(context, uri) }
    }
    HigButton("Scan with camera", camera, enabled = !busy)
    HigButton("Choose QR image", {
        runCatching { gallery.launch("image/*") }.onFailure { status = "Image picker unavailable" }
    }, style = HigButtonStyle.Tinted, enabled = !busy)
    if (status.isNotEmpty()) Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
