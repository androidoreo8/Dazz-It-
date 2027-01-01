package app.dazzit.player.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import android.os.SystemClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private val downloads = Mutex()

    internal fun reusableApk(file: File, expected: String, validate: (File) -> Unit): Boolean {
        if (expected.length != 64 || !file.isFile) return false
        return runCatching {
            if (!fileSha256(file).equals(expected, ignoreCase = true)) return false
            validate(file)
            true
        }.getOrDefault(false)
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        versionTag: String,
        sha256: String = "",
        expectedPackage: String = context.packageName,
        onProgress: (percent: Int) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        downloads.withLock {
            runCatching {
                val dir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
                val safeName = versionTag.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val dest = File(dir, "dazzit-$safeName.apk")

                // A retry after leaving the system installer must still pass every APK check.
                if (reusableApk(dest, sha256) { checkApk(context, it, expectedPackage) }) return@runCatching dest
                dir.listFiles().orEmpty().forEach { old -> runCatching { old.delete() } }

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
                try {
                    require(contentLength <= 0L || dest.length() == contentLength) { "The download is incomplete. Try again." }
                    require(sha256.isBlank() || fileSha256(dest).equals(sha256, ignoreCase = true)) {
                        "The download is damaged. Try again."
                    }
                    checkApk(context, dest, expectedPackage)
                } catch (e: Exception) {
                    dest.delete()
                    throw e
                }
                dest
            }
        }
    }

    internal fun fileSha256(file: File): String {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER_BYTES)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                hash.update(buf, 0, n)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    /** Only a newer Dazz It!, or its add-on, signed with this app's key may reach Android's installer. */
    @Suppress("DEPRECATION")
    private fun checkApk(context: Context, apk: File, expectedPackage: String) {
        val pm = context.packageManager
        val flags = signingFlags(Build.VERSION.SDK_INT)
        val offered = pm.getPackageArchiveInfo(apk.path, flags)
            ?: error("The download is not a usable app. Try again.")
        require(offered.packageName == expectedPackage) { "This update belongs to a different app." }
        val installed = runCatching { version(pm.getPackageInfo(expectedPackage, 0)) }.getOrDefault(-1L)
        requireValidUpdate(version(offered), installed, signers(offered), signers(pm.getPackageInfo(context.packageName, flags)))
    }

    // Older archive parsers collect certificates only when GET_SIGNATURES is also set.
    // On 28+ read the actual APK signers from SigningInfo, never the legacy rotation history.
    @Suppress("DEPRECATION")
    internal fun signingFlags(sdk: Int) = if (sdk >= 28) {
        PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
    } else PackageManager.GET_SIGNATURES

    internal fun requireValidUpdate(offered: Long, installed: Long, theirs: Set<String>, ours: Set<String>) {
        require(offered > installed) { "This update isn't newer than the installed app." }
        require(theirs.isNotEmpty() && theirs == ours) { "Couldn't verify the Dazz It! signature." }
    }

    @Suppress("DEPRECATION")
    private fun version(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val all = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return all.orEmpty().map { it?.toCharsString()?.ifEmpty { null } ?: return emptySet() }.toSet()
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
                    if (resp.code != 206 || resp.header("Content-Range")?.startsWith("bytes $start-$end/") != true)
                        error("Range HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty range body")
                    RandomAccessFile(dest, "rw").use { raf ->
                        raf.seek(start)
                        var left = end - start + 1
                        val buf = ByteArray(BUFFER_BYTES)
                        body.byteStream().use { input ->
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                left -= n
                                check(left >= 0) { "Range too long" }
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
                        check(left == 0L) { "Range too short" }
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
                    if (total > 0L && readTotal != total) error("The download is incomplete. Try again.")
                }
            }
        }
    }

    fun launchInstaller(context: Context, apkFile: File, isUpdate: Boolean = true): Boolean {
        if (!canInstallPackages(context)) {
            openInstallPermissionSettings(context)
            return false
        }
        return runCatching {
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
            if (!isUpdate) return@runCatching true
            // Mark that this update was initiated in-app so PackageReplacedReceiver re-opens the app.
            context.getSharedPreferences(PackageReplacedReceiver.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PackageReplacedReceiver.KEY_PENDING_REOPEN, true)
                .putLong(PackageReplacedReceiver.KEY_REQUESTED_AT_MS, System.currentTimeMillis())
                .apply()
            true
        }.getOrDefault(false)
    }
}
