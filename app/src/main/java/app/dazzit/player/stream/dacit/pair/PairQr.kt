package app.dazzit.player.stream.dacit.pair

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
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

internal fun decodePin(w: Int, h: Int, pixels: IntArray): String {
    require(w in 1..1024 && h in 1..1024 && pixels.size == w * h)
    val code = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))).text
    require(code.startsWith("DZI1:"))
    return code.drop(5).also { require(validPin(it)) }
}
