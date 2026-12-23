package app.dazzit.player.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Direct-distribution in-app APK downloader and Android package-installer launcher.
 * Note: For any future Google Play flavor, gate or exclude `REQUEST_INSTALL_PACKAGES`.
 */
object InAppApkInstaller {
    private const val UPDATES_DIR = "updates"
    private const val BUFFER_BYTES = 256 * 1024

    // Dedicated HTTP/2 OkHttp client for fast CDN APK downloads
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        versionTag: String,
        onProgress: (percent: Int) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
            dir.listFiles().orEmpty().forEach { old -> runCatching { old.delete() } }
            val safeName = versionTag.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dest = File(dir, "dazzit-$safeName.apk")

            val req = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "Dazzit-Android-Updater")
                .header("Accept-Encoding", "identity")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("APK download failed (HTTP ${resp.code})")
                val body = resp.body ?: error("Empty APK response body")
                val total = body.contentLength()
                var readTotal = 0L
                var lastPct = -1
                var lastEmitMs = 0L

                body.byteStream().use { input ->
                    BufferedOutputStream(FileOutputStream(dest), BUFFER_BYTES).use { output ->
                        val buf = ByteArray(BUFFER_BYTES)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            readTotal += n
                            if (total > 0L) {
                                val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                                val now = SystemClock.elapsedRealtime()
                                if (pct != lastPct && (pct == 100 || now - lastEmitMs >= 80L)) {
                                    lastPct = pct
                                    lastEmitMs = now
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }
            require(dest.length() > 100_000L) { "Downloaded APK is too small (${dest.length()} bytes)" }
            dest
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Boolean {
        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context)
            return false
        }
        return runCatching {
            // Mark that this update was initiated in-app so PackageReplacedReceiver re-opens the app.
            context.getSharedPreferences(PackageReplacedReceiver.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PackageReplacedReceiver.KEY_PENDING_REOPEN, true)
                .putLong(PackageReplacedReceiver.KEY_REQUESTED_AT_MS, System.currentTimeMillis())
                .apply()
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
