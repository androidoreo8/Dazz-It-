package app.dazzit.player.stream.dacit.pair

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter

internal fun qrPixels(pin: String): IntArray {
    require(validPin(pin))
    val matrix = QRCodeWriter().encode("DZI1:$pin", BarcodeFormat.QR_CODE, 400, 400)
    return IntArray(400 * 400) {
        if (matrix[it % 400, it / 400]) 0xff000000.toInt() else -1
    }
}

// Some codes hold a pattern that looks like a corner mark, so one plain pass cannot read them.
internal fun readQrText(image: BinaryBitmap): String? =
    listOf(null, DecodeHintType.TRY_HARDER, DecodeHintType.PURE_BARCODE).firstNotNullOfOrNull { hint ->
        runCatching { QRCodeReader().decode(image, hint?.let { mapOf(it to true) }).text }.getOrNull()
    }

internal fun decodePin(w: Int, h: Int, pixels: IntArray): String {
    require(w in 1..1024 && h in 1..1024 && pixels.size == w * h)
    val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
    val code = readQrText(image)
    requireNotNull(code)
    require(code.startsWith("DZI1:"))
    return code.drop(5).also { require(validPin(it)) }
}
