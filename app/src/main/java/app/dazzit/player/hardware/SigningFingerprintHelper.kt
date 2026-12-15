package app.dazzit.player.hardware

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.security.MessageDigest

data class AppSigningFingerprint(
    val packageName: String,
    val sha1ColonHex: String?,
) {
    fun formattedClipboardText(): String = buildString {
        appendLine("Package: $packageName")
        append("SHA-1: ${sha1ColonHex ?: "Unavailable"}")
    }
}

object SigningFingerprintHelper {
    @Suppress("DEPRECATION")
    fun readSigningFingerprint(context: Context): AppSigningFingerprint {
        val pkg = context.packageName
        val signatureBytes: ByteArray? = runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                val sigs: Array<Signature>? = when {
                    signingInfo == null -> null
                    signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                    else -> signingInfo.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                info.signatures?.firstOrNull()?.toByteArray()
            }
        }.getOrNull()

        val sha1 = signatureBytes?.let(::sha1HexColon)
        return AppSigningFingerprint(packageName = pkg, sha1ColonHex = sha1)
    }

    internal fun sha1HexColon(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
        return digest.joinToString(":") { b -> "%02X".format(b.toInt() and 0xFF) }
    }
}
