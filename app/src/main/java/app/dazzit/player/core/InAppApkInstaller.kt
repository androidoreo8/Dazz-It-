package app.dazzit.player.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Direct-distribution in-app APK downloader and Android package-installer launcher.
 * Note: For any future Google Play flavor, gate or exclude `REQUEST_INSTALL_PACKAGES`.
 */
object InAppApkInstaller {
    private const val UPDATES_DIR = "updates"
    private const val BUFFER_BYTES = 256 * 1024
    private const val PARALLEL_CHUNKS = 4
    private const val MIN_PARALLEL_BYTES = 2L * 1024L * 1024L

    // Dedicated HTTP/2 OkHttp client for fast CDN APK downloads
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(app.dazzit.player.net.SecureDns)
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

            // Probe once to resolve CDN redirect and check Accept-Ranges support.
            val (resolvedUrl, contentLength, supportsRanges) = runCatching {
                val headReq = Request.Builder()
                    .url(apkUrl)
                    .head()
                    .header("User-Agent", "Dazzit-Android-Updater")
                    .header("Accept-Encoding", "identity")
                    .build()
                httpClient.newCall(headReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use Triple(apkUrl, -1L, false)
                    val finalUrl = resp.request.url.toString()
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val ranges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                    Triple(finalUrl, len, ranges && len >= MIN_PARALLEL_BYTES)
                }
            }.getOrDefault(Triple(apkUrl, -1L, false))

            val parallelOk = supportsRanges && runCatching {
                downloadParallelRanges(resolvedUrl, dest, contentLength, onProgress)
                true
            }.getOrDefault(false)

            if (!parallelOk) {
                downloadSingleStream(resolvedUrl, dest, onProgress)
            }
            require(dest.length() > 100_000L) { "Downloaded APK is too small (${dest.length()} bytes)" }
            dest
        }
    }

    private suspend fun downloadParallelRanges(
        url: String,
        dest: File,
        totalBytes: Long,
        onProgress: (percent: Int) -> Unit,
    ) = coroutineScope {
        RandomAccessFile(dest, "rw").use { it.setLength(totalBytes) }
        val chunkSize = (totalBytes + PARALLEL_CHUNKS - 1) / PARALLEL_CHUNKS
        val downloaded = AtomicLong(0L)
        val lastPct = AtomicInteger(-1)
        val lastEmitMs = AtomicLong(0L)

        val jobs = (0 until PARALLEL_CHUNKS).mapNotNull { idx ->
            val start = idx * chunkSize
            if (start >= totalBytes) return@mapNotNull null
            val end = minOf(totalBytes - 1, start + chunkSize - 1)
            async(Dispatchers.IO) {
                val rangeReq = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Dazzit-Android-Updater")
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=$start-$end")
                    .build()
                httpClient.newCall(rangeReq).execute().use { resp ->
                    if (resp.code != 206 && resp.code != 200) error("Range HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty range body")
                    RandomAccessFile(dest, "rw").use { raf ->
                        raf.seek(start)
                        val buf = ByteArray(BUFFER_BYTES)
                        body.byteStream().use { input ->
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                raf.write(buf, 0, n)
                                val cur = downloaded.addAndGet(n.toLong())
                                val pct = ((cur * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                val now = SystemClock.elapsedRealtime()
                                val prevPct = lastPct.get()
                                if (pct != prevPct && (pct == 100 || now - lastEmitMs.get() >= 60L)) {
                                    if (lastPct.compareAndSet(prevPct, pct)) {
                                        lastEmitMs.set(now)
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        jobs.awaitAll()
    }

    private fun downloadSingleStream(
        url: String,
        dest: File,
        onProgress: (percent: Int) -> Unit,
    ) {
        val req = Request.Builder()
            .url(url)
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
