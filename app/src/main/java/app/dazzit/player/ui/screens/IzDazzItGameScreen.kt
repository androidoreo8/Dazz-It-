package app.dazzit.player.ui.screens

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Prevents Android media notification / lock screen controls from spoiling the currently playing
 * track while the user is inside the Iz Dazz It? guessing game.
 */
internal object IzDazzItNotificationGuard {
    @Volatile
    var active: Boolean = false
}

enum class IzDazzItMode(
    val title: String,
    val subtitle: String,
    val badge: String,
    val accent: Color,
    val icon: ImageVector,
) {
    LOCAL(
        title = "Local Library",
        subtitle = "Songs saved on this device",
        badge = "Offline",
        accent = Color(0xFF38BDF8),
        icon = Icons.Outlined.LibraryMusic,
    ),
    MIXED_PLAYLISTS(
        title = "Mixed Playlists",
        subtitle = "Local + online playlist tracks",
        badge = "Mixed",
        accent = Color(0xFFA78BFA),
        icon = Icons.Outlined.QueueMusic,
    ),
    ONLINE_PLAYLISTS(
        title = "Online Playlists",
        subtitle = "Streaming tracks from playlists & likes",
        badge = "Online",
        accent = Color(0xFF34D399),
        icon = Icons.Outlined.CloudQueue,
    ),
    PUBLIC_DATABASE(
        title = "Public Song DB",
        subtitle = "Fast 30s studio previews across eras & genres",
        badge = "Global",
        accent = Color(0xFFFBBF24),
        icon = Icons.Outlined.Public,
    ),
}

private data class QuizTrack(
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String? = null,
    val previewUrl: String? = null,
    val libraryTrack: LibraryTrack? = null,
)

private const val ROUNDS_PER_GAME = 5
private val SNIPPET_STEPS_MS = listOf(10L, 100L, 1_000L, 3_000L, 5_000L, 10_000L)
private val SNIPPET_LABELS = listOf("0.01s", "0.1s", "1s", "3s", "5s", "10s")
// Minimum visual weights so 0.01s/0.1s stay clearly visible while respecting proportional progression.
private val SNIPPET_BAR_WEIGHTS = listOf(0.28f, 0.42f, 0.85f, 1.5f, 2.0f, 3.5f)

private val PUBLIC_DB_QUERIES = listOf(
    "classic rock hits", "pop hits 2010s", "pop hits 2020s", "pop hits 2000s",
    "pop hits 90s", "80s synth pop", "70s disco hits", "indie alternative",
    "hip hop classics", "rap hits 2010s", "modern rap", "japanese pop",
    "anime opening", "kpop hits", "electronic dance", "house music",
    "dubstep bass", "r&b soul classics", "modern rnb", "synthwave retrowave",
    "jazz standards", "lo-fi beats", "metal classics", "punk rock 2000s",
    "emo rock", "country hits", "latin pop", "reggaeton hits",
    "soundtrack scores", "city pop japan", "dream pop", "shoegaze",
    "funk classics", "disco", "acoustic folk", "britpop",
    "grunge 90s", "afrobeats", "vocaloid", "jrock",
)

private val quizHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()
}

private fun normalizeGuessText(raw: String): String {
    return raw.lowercase(Locale.US)
        .replace(Regex("\\((feat|ft|with|remaster|radio edit|version|live)[^)]*\\)"), "")
        .replace(Regex("\\[(feat|ft|with|remaster|radio edit|version|live)[^]]*]"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}

private fun isCorrectGuess(guess: String, target: QuizTrack): Boolean {
    val g = normalizeGuessText(guess)
    if (g.length < 2) return false
    val title = normalizeGuessText(target.title)
    if (g == title) return true
    if (title.length >= 4 && g.length >= 4 && (title.contains(g) || g.contains(title))) return true
    val titleTokens = title.split(" ").filter { it.length >= 2 }.toSet()
    val guessTokens = g.split(" ").filter { it.length >= 2 }.toSet()
    if (titleTokens.isNotEmpty() && guessTokens.intersect(titleTokens).size >= maxOf(1, (titleTokens.size * 0.75).toInt())) {
        return true
    }
    return false
}

private fun LibraryTrack.isLocalSource(): Boolean {
    val s = uri?.scheme?.lowercase(Locale.US).orEmpty()
    return s == "file" || s == "content"
}

/**
 * Scans up to 12 seconds of a local audio file starting at [searchStartMs] using MediaExtractor +
 * MediaCodec and returns the timestamp (ms) of the very first audible PCM sample (>= -36 dBFS).
 * Ensures 0.01s / 0.1s Iz Dazz It? snippets never begin on dead intro silence.
 */
private suspend fun findFirstAudibleOffsetMs(
    context: Context,
    uri: android.net.Uri,
    searchStartMs: Long,
): Long = withContext(Dispatchers.IO) {
    val extractor = android.media.MediaExtractor()
    var codec: android.media.MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        val trackIdx = (0 until extractor.trackCount).firstOrNull { i ->
            extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return@withContext searchStartMs
        extractor.selectTrack(trackIdx)
        val format = extractor.getTrackFormat(trackIdx)
        val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: return@withContext searchStartMs
        if (searchStartMs > 0L) {
            extractor.seekTo(searchStartMs * 1_000L, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        }
        val dec = android.media.MediaCodec.createDecoderByType(mime)
        codec = dec
        dec.configure(format, null, null, 0)
        dec.start()
        val info = android.media.MediaCodec.BufferInfo()
        val maxEndUs = (searchStartMs + 12_000L) * 1_000L
        val threshold = 490 // ~ -36 dBFS in 16-bit PCM
        var sawEos = false
        var iterations = 0
        while (iterations++ < 220) {
            if (!sawEos) {
                val inIdx = dec.dequeueInputBuffer(5_000L)
                if (inIdx >= 0) {
                    val buf = dec.getInputBuffer(inIdx)
                    val sampleSize = if (buf != null) extractor.readSampleData(buf, 0) else -1
                    if (sampleSize < 0) {
                        dec.queueInputBuffer(inIdx, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawEos = true
                    } else {
                        val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                        dec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                        extractor.advance()
                    }
                }
            }
            val outIdx = dec.dequeueOutputBuffer(info, 5_000L)
            if (outIdx >= 0) {
                val outBuf = dec.getOutputBuffer(outIdx)
                if (outBuf != null && info.size >= 2) {
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    val sb = outBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    while (sb.hasRemaining()) {
                        val v = kotlin.math.abs(sb.get().toInt())
                        if (v >= threshold) {
                            dec.releaseOutputBuffer(outIdx, false)
                            return@withContext (info.presentationTimeUs / 1_000L).coerceAtLeast(searchStartMs)
                        }
                    }
                }
                dec.releaseOutputBuffer(outIdx, false)
                if ((info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || info.presentationTimeUs >= maxEndUs) {
                    break
                }
            }
        }
        searchStartMs
    } catch (_: Exception) {
        searchStartMs
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
    }
}

/**
 * Fetches a much larger pool (~100 tracks) across 3 random genre/era queries from Apple's
 * public iTunes Search API with direct HTTPS 30-second previews.
 */
private suspend fun fetchPublicQuizTracks(): List<QuizTrack> = withContext(Dispatchers.IO) {
    val seeds = PUBLIC_DB_QUERIES.shuffled().take(3)
    val all = mutableListOf<QuizTrack>()
    for (seed in seeds) {
        val q = URLEncoder.encode(seed, "UTF-8")
        val url = "https://itunes.apple.com/search?term=$q&entity=song&limit=50&media=music"
        runCatching {
            val req = Request.Builder().url(url).build()
            quizHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: return@use
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val preview = obj.optString("previewUrl")
                    val title = obj.optString("trackName")
                    val artist = obj.optString("artistName")
                    if (preview.isNotBlank() && title.isNotBlank()) {
                        all.add(
                            QuizTrack(
                                title = title,
                                artist = artist,
                                album = obj.optString("collectionName"),
                                artworkUrl = obj.optString("artworkUrl100").replace("100x100bb", "500x500bb"),
                                previewUrl = preview,
                            ),
                        )
                    }
                }
            }
        }
    }
    all.distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }.shuffled()
}

/**
 * Fetches Deezer Search results (no auth, direct 30s MP3 previews) for deep genre coverage
 * alongside Deezer Global Top 100 charts.
 */
private suspend fun fetchDeezerSearchQuizTracks(): List<QuizTrack> = withContext(Dispatchers.IO) {
    val seeds = PUBLIC_DB_QUERIES.shuffled().take(2)
    val all = mutableListOf<QuizTrack>()
    for (seed in seeds) {
        val q = URLEncoder.encode(seed, "UTF-8")
        runCatching {
            val req = Request.Builder().url("https://api.deezer.com/search?q=$q&limit=50").build()
            quizHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return@use
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val preview = obj.optString("preview")
                    val title = obj.optString("title")
                    val artist = obj.optJSONObject("artist")?.optString("name").orEmpty()
                    val album = obj.optJSONObject("album")?.optString("title").orEmpty()
                    val cover = obj.optJSONObject("album")?.optString("cover_big").orEmpty().ifBlank { null }
                    if (preview.isNotBlank() && title.isNotBlank()) {
                        all.add(QuizTrack(title, artist, album, cover, preview))
                    }
                }
            }
        }
    }
    all
}

/**
 * Supplements iTunes Search with Deezer's public global top charts (no API key required,
 * fast direct 30s MP3 previews) for a massive, recognizable SongSpot-grade track pool.
 */
private suspend fun fetchDeezerChartQuizTracks(): List<QuizTrack> = withContext(Dispatchers.IO) {
    runCatching {
        val req = Request.Builder().url("https://api.deezer.com/chart/0/tracks?limit=100").build()
        quizHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use emptyList()
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data") ?: return@use emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val preview = obj.optString("preview")
                    val title = obj.optString("title")
                    val artist = obj.optJSONObject("artist")?.optString("name").orEmpty()
                    val album = obj.optJSONObject("album")?.optString("title").orEmpty()
                    val cover = obj.optJSONObject("album")?.optString("cover_big").orEmpty().ifBlank { null }
                    if (preview.isNotBlank() && title.isNotBlank()) {
                        add(
                            QuizTrack(
                                title = title,
                                artist = artist,
                                album = album,
                                artworkUrl = cover,
                                previewUrl = preview,
                            ),
                        )
                    }
                }
            }
        }
    }.getOrDefault(emptyList())
}

private suspend fun fetchYouTubeQuizTracks(
    session: app.dazzit.player.stream.InnerTubeSession? = null,
): List<QuizTrack> = withContext(Dispatchers.IO) {
    val seed = PUBLIC_DB_QUERIES.random()
    runCatching {
        app.dazzit.player.stream.searchCatalogueRanked(seed, session).tracks
            .filter { !it.videoId.isNullOrBlank() && it.title.isNotBlank() }
            .shuffled()
            .take(25)
            .map { t ->
                QuizTrack(
                    title = t.title,
                    artist = t.artist,
                    album = t.album,
                    artworkUrl = t.coverUrl.ifBlank { null },
                    libraryTrack = t,
                )
            }
    }.getOrDefault(emptyList())
}

private fun computeIzDazzItGrade(correctCount: Int, totalAttempts: Int, avgStepIndex: Float): String {
    if (totalAttempts <= 0) return "—"
    val accuracy = correctCount.toFloat() / totalAttempts.toFloat()
    val speedBonus = ((SNIPPET_STEPS_MS.lastIndex - avgStepIndex) / SNIPPET_STEPS_MS.lastIndex.toFloat()).coerceIn(0f, 1f)
    val rating = accuracy * 0.72f + speedBonus * 0.28f
    return when {
        rating >= 0.92f -> "S+"
        rating >= 0.84f -> "S"
        rating >= 0.76f -> "A+"
        rating >= 0.68f -> "A"
        rating >= 0.54f -> "B"
        rating >= 0.38f -> "C"
        else -> "D"
    }
}

private val GRADE_ORDER = listOf("—", "D", "C", "B", "A", "A+", "S", "S+")

private fun gradeColor(grade: String): Color = when (grade) {
    "S+", "S" -> Color(0xFFFFD166)
    "A+", "A" -> Color(0xFF34D399)
    "B" -> Color(0xFF38BDF8)
    "C" -> Color(0xFFA78BFA)
    "D" -> Color(0xFFF87171)
    else -> Color.White.copy(alpha = 0.60f)
}

@Composable
internal fun IzDazzItGameScreen(
    localTracks: List<LibraryTrack>,
    customPlaylists: List<CustomPlaylist>,
    onlineFallbackTracks: List<LibraryTrack>,
    onPlayLibraryTrack: (LibraryTrack) -> Unit,
    onStopLibraryPlayback: () -> Unit,
    onClose: () -> Unit,
    innerTubeSession: app.dazzit.player.stream.InnerTubeSession? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("iz_dazz_it_prefs", Context.MODE_PRIVATE) }

    var selectedMode by remember { mutableStateOf<IzDazzItMode?>(null) }
    var pool by remember { mutableStateOf<List<QuizTrack>>(emptyList()) }
    var reservePool by remember { mutableStateOf<List<QuizTrack>>(emptyList()) }
    var bufferWatchdogJob by remember { mutableStateOf<Job?>(null) }
    var roundIndex by remember { mutableIntStateOf(0) }
    var stepIndex by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var totalRounds by remember { mutableIntStateOf(0) }
    var correctRounds by remember { mutableIntStateOf(0) }
    var stepSum by remember { mutableIntStateOf(0) }
    var bestGrade by remember { mutableStateOf(prefs.getString("best_grade", "—") ?: "—") }
    var guessHistory by remember { mutableStateOf<List<String>>(emptyList()) }
    var guessText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var revealed by remember { mutableStateOf(false) }
    var wrongShakeToken by remember { mutableIntStateOf(0) }
    val shakeOffsetX = remember { Animatable(0f) }
    LaunchedEffect(wrongShakeToken) {
        if (wrongShakeToken > 0 && motion.enabled) {
            shakeOffsetX.snapTo(0f)
            shakeOffsetX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 360
                    (-14f) at 60
                    14f at 120
                    (-9f) at 190
                    9f at 260
                    0f at 360
                },
            )
        }
    }
    var isLoadingPool by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var isPlayingSnippet by remember { mutableStateOf(false) }
    var previewClipMode by remember { mutableStateOf(prefs.getBoolean("preview_clip_mode", true)) }
    val audibleStartCache = remember { mutableMapOf<String, Long>() }
    var activePlaybackProgress by remember { mutableFloatStateOf(0f) }
    var snippetUsingLibrary by remember { mutableStateOf(false) }
    var snippetJob by remember { mutableStateOf<Job?>(null) }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var settleScale by remember { mutableFloatStateOf(if (motion.enabled) 1.05f else 1f) }

    val currentGrade = remember(correctRounds, totalRounds, stepSum) {
        val avgStep = if (totalRounds > 0) stepSum.toFloat() / totalRounds.toFloat() else 0f
        computeIzDazzItGrade(correctRounds, totalRounds, avgStep)
    }

    fun releasePreviewPlayer() {
        val mp = previewPlayer
        previewPlayer = null
        if (mp != null) {
            runCatching { mp.setOnPreparedListener(null) }
            runCatching { mp.setOnErrorListener(null) }
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
    }

    fun stopSnippet() {
        bufferWatchdogJob?.cancel()
        bufferWatchdogJob = null
        snippetJob?.cancel()
        snippetJob = null
        val wasUsingLibrary = snippetUsingLibrary
        snippetUsingLibrary = false
        releasePreviewPlayer()
        if (wasUsingLibrary) {
            onStopLibraryPlayback()
        }
        isBuffering = false
        isPlayingSnippet = false
        activePlaybackProgress = 0f
    }

    // Ensure main player is cleanly paused once on entering the game (reads live StateFlow — never toggles on!)
    LaunchedEffect(Unit) {
        onStopLibraryPlayback()
        settleScale = 1f
    }

    DisposableEffect(Unit) {
        IzDazzItNotificationGuard.active = true
        onDispose {
            IzDazzItNotificationGuard.active = false
            stopSnippet()
        }
    }

    BackHandler {
        stopSnippet()
        if (selectedMode != null) {
            selectedMode = null
            pool = emptyList()
        } else {
            onClose()
        }
    }

    val currentTrack = pool.getOrNull(roundIndex)

    fun startCountdownAndStop(startMs: Long, endMs: Long, usedLibrary: Boolean) {
        val durationMs = (endMs - startMs).coerceAtLeast(10L)
        snippetJob?.cancel()
        snippetJob = scope.launch {
            val startedAt = System.nanoTime()
            while (true) {
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                if (elapsedMs >= durationMs) break
                val totalEnd = SNIPPET_STEPS_MS.last().toFloat()
                activePlaybackProgress = ((startMs + elapsedMs).toFloat() / totalEnd).coerceIn(0f, 1f)
                delay(if (durationMs <= 200L) 8L else 16L)
            }
            activePlaybackProgress = 0f
            releasePreviewPlayer()
            if (usedLibrary) {
                snippetUsingLibrary = false
                onStopLibraryPlayback()
            }
            isPlayingSnippet = false
            isBuffering = false
        }
    }

    fun playCurrentSnippet(startMs: Long = 0L, endMs: Long = SNIPPET_STEPS_MS[stepIndex]) {
        val target = currentTrack ?: return
        stopSnippet()
        feedback = null
        val localUri = target.libraryTrack?.uri?.takeIf { target.libraryTrack.isLocalSource() }
        if (!target.previewUrl.isNullOrBlank() || localUri != null) {
            // Direct MediaPlayer path for BOTH HTTPS previews AND local files: millisecond-accurate hard stop!
            isBuffering = true
            snippetUsingLibrary = false
            onStopLibraryPlayback()
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
            }
            previewPlayer = mp
            mp.setOnPreparedListener { ready ->
                bufferWatchdogJob?.cancel()
                bufferWatchdogJob = null
                if (previewPlayer !== ready) {
                    runCatching { ready.release() }
                    return@setOnPreparedListener
                }
                val hookBaseMs = if (previewClipMode && target.previewUrl.isNullOrBlank()) {
                    val dur = runCatching { ready.duration.toLong() }.getOrDefault(0L)
                    if (dur > 15_000L) (dur * 0.30f).toLong().coerceAtMost((dur - 11_000L).coerceAtLeast(0L)) else 0L
                } else 0L
                val cacheKey = localUri?.let { "${it}|$hookBaseMs" }
                val cachedAudibleBase = cacheKey?.let { audibleStartCache[it] }
                if (localUri != null && cachedAudibleBase == null && target.previewUrl.isNullOrBlank()) {
                    scope.launch {
                        val firstAudible = findFirstAudibleOffsetMs(context, localUri, hookBaseMs)
                        audibleStartCache[cacheKey!!] = firstAudible
                        if (previewPlayer === ready) {
                            runCatching { ready.seekTo((firstAudible + startMs).toInt()) }
                            isBuffering = false
                            isPlayingSnippet = true
                            runCatching { ready.start() }
                            startCountdownAndStop(startMs, endMs, usedLibrary = false)
                        }
                    }
                    return@setOnPreparedListener
                }
                val baseMs = cachedAudibleBase ?: hookBaseMs
                val seekPosMs = baseMs + startMs
                if (seekPosMs > 0L) {
                    runCatching { ready.seekTo(seekPosMs.toInt()) }
                }
                isBuffering = false
                isPlayingSnippet = true
                runCatching { ready.start() }
                startCountdownAndStop(startMs, endMs, usedLibrary = false)
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (previewPlayer === failed) {
                    releasePreviewPlayer()
                    isBuffering = false
                    isPlayingSnippet = false
                    feedback = "Preview failed — tap Play to retry or Skip."
                }
                true
            }
            runCatching {
                if (!target.previewUrl.isNullOrBlank()) {
                    mp.setDataSource(target.previewUrl)
                } else {
                    mp.setDataSource(context, localUri!!)
                }
                mp.prepareAsync()
                // Auto-reroll to a unique replacement if buffering stalls > 10s
                bufferWatchdogJob?.cancel()
                bufferWatchdogJob = scope.launch {
                    delay(10_000L)
                    if (previewPlayer === mp && isBuffering) {
                        releasePreviewPlayer()
                        isBuffering = false
                        isPlayingSnippet = false
                        val usedKeys = pool.map { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }.toSet()
                        val replacement = reservePool.firstOrNull {
                            "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" !in usedKeys
                        }
                        if (replacement != null) {
                            pool = pool.toMutableList().apply { this[roundIndex] = replacement }
                            reservePool = reservePool.filterNot { it === replacement }
                            stepIndex = 0
                            guessHistory = emptyList()
                            guessText = ""
                            feedback = "Track took too long — swapped to a new song."
                        } else {
                            feedback = "Buffering timed out — tap Play to retry or Skip."
                        }
                    }
                }
            }.onFailure {
                releasePreviewPlayer()
                isBuffering = false
                isPlayingSnippet = false
                feedback = "Could not load audio clip."
            }
        } else if (target.libraryTrack != null) {
            snippetUsingLibrary = true
            isPlayingSnippet = true
            onPlayLibraryTrack(target.libraryTrack)
            startCountdownAndStop(0L, endMs, usedLibrary = true)
        } else {
            feedback = "No playable audio source for this track."
        }
    }

    fun startMode(mode: IzDazzItMode) {
        stopSnippet()
        selectedMode = mode
        roundIndex = 0
        stepIndex = 0
        streak = 0
        totalRounds = 0
        correctRounds = 0
        stepSum = 0
        guessHistory = emptyList()
        guessText = ""
        revealed = false
        feedback = null
        isLoadingPool = true
        scope.launch {
            val resolved: List<QuizTrack> = when (mode) {
                IzDazzItMode.LOCAL -> localTracks
                    .filter { it.isLocalSource() }
                    .distinctBy { it.id }
                    .shuffled()
                    .take(25)
                    .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }

                IzDazzItMode.MIXED_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    customPlaylists
                        .flatMap { it.trackIds }
                        .mapNotNull { byId[it] }
                        .ifEmpty { localTracks + onlineFallbackTracks }
                        .distinctBy { it.id }
                        .shuffled()
                        .take(25)
                        .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
                }

                IzDazzItMode.ONLINE_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    (customPlaylists.flatMap { it.trackIds }.mapNotNull { byId[it] } + onlineFallbackTracks)
                        .filter { !it.isLocalSource() }
                        .distinctBy { it.id }
                        .shuffled()
                        .take(25)
                        .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
                }

                // Combine every free no-auth direct-preview source:
                // 1) Apple Music / iTunes Search (40 genres, same catalog SongSpot uses)
                // 2) Deezer Global Top 100 Charts
                // 3) Deezer Search (random genre seeds)
                // Fallback: Built-in YouTube Music search
                IzDazzItMode.PUBLIC_DATABASE -> {
                    val combined = (fetchPublicQuizTracks() + fetchDeezerChartQuizTracks() + fetchDeezerSearchQuizTracks())
                        .distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }
                        .shuffled()
                    combined.ifEmpty { fetchYouTubeQuizTracks(innerTubeSession) }
                }
            }
            pool = resolved.take(ROUNDS_PER_GAME)
            reservePool = resolved.drop(ROUNDS_PER_GAME)
            isLoadingPool = false
            if (resolved.isEmpty()) {
                feedback = when (mode) {
                    IzDazzItMode.LOCAL -> "No local tracks found yet. Scan a folder first."
                    IzDazzItMode.ONLINE_PLAYLISTS -> "No online playlist tracks available."
                    IzDazzItMode.PUBLIC_DATABASE -> "Could not load public songs. Check your internet connection."
                    IzDazzItMode.MIXED_PLAYLISTS -> "No tracks available in playlists yet."
                }
            }
        }
    }

    fun submitGuess() {
        val target = currentTrack ?: return
        if (revealed) return
        if (isCorrectGuess(guessText, target)) {
            stopSnippet()
            guessHistory = guessHistory + guessText.trim()
            streak += 1
            totalRounds += 1
            correctRounds += 1
            stepSum += stepIndex
            val nextGrade = computeIzDazzItGrade(correctRounds, totalRounds, stepSum.toFloat() / totalRounds.toFloat())
            if (GRADE_ORDER.indexOf(nextGrade) > GRADE_ORDER.indexOf(bestGrade)) {
                bestGrade = nextGrade
                prefs.edit().putString("best_grade", bestGrade).apply()
            }
            revealed = true
            feedback = "Nailed it! Unlocked in ${SNIPPET_LABELS[stepIndex]} · Grade $nextGrade"
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        } else {
            guessHistory = guessHistory + guessText.trim()
            guessText = ""
            wrongShakeToken += 1
            if (stepIndex < SNIPPET_STEPS_MS.lastIndex) {
                stepIndex += 1
                feedback = "Close! Unlocked ${SNIPPET_LABELS[stepIndex]} snippet."
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            } else {
                stopSnippet()
                streak = 0
                totalRounds += 1
                stepSum += stepIndex
                revealed = true
                feedback = "Out of tries — it was \"${target.title}\"."
            }
        }
    }

    fun skipStepOrRound() {
        val target = currentTrack ?: return
        if (revealed) {
            stopSnippet()
            if (roundIndex < pool.lastIndex) {
                roundIndex += 1
                stepIndex = 0
                guessHistory = emptyList()
                guessText = ""
                revealed = false
                feedback = null
            } else {
                feedback = "Session complete! Final Grade: $currentGrade"
            }
            return
        }
        if (stepIndex < SNIPPET_STEPS_MS.lastIndex) {
            val prevEnd = SNIPPET_STEPS_MS[stepIndex]
            stopSnippet()
            guessHistory = guessHistory + "SKIPPED"
            stepIndex += 1
            val nextEnd = SNIPPET_STEPS_MS[stepIndex]
            feedback = "Expanded to ${SNIPPET_LABELS[stepIndex]}."
            // SongSpot logic: Skip continues cleanly from where the previous slice ended!
            playCurrentSnippet(startMs = prevEnd, endMs = nextEnd)
        } else {
            stopSnippet()
            guessHistory = guessHistory + "SKIPPED"
            streak = 0
            totalRounds += 1
            stepSum += stepIndex
            revealed = true
            feedback = "Skipped — it was \"${target.title}\"."
        }
    }

    val stageAccent = selectedMode?.accent ?: Color(0xFF38BDF8)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(900f)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0A1224),
                        Color(0xFF050811),
                        Color(0xFF04060D),
                    ),
                ),
            )
            .graphicsLayer {
                scaleX = settleScale
                scaleY = settleScale
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Subtle radial stage spotlight (zero blur overhead)
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(stageAccent.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.28f),
                    radius = size.width * 0.78f,
                ),
                radius = size.width * 0.78f,
                center = Offset(size.width * 0.5f, size.height * 0.28f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Iz Dazz It?",
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.8).sp,
                        ),
                        color = Color.White,
                    )
                    Text(
                        text = if (selectedMode != null && pool.isNotEmpty()) {
                            "${selectedMode!!.title} · Round ${roundIndex + 1} of ${pool.size}"
                        } else {
                            selectedMode?.title ?: "Identify the track from the shortest snippet"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel,
                    )
                }
                if (selectedMode != null) {
                    IconButton(
                        onClick = {
                            stopSnippet()
                            selectedMode = null
                            pool = emptyList()
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f)),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to modes", tint = Color.White)
                    }
                }
            }

            // Grade / Streak HUD (unified HigRadius.group + hairline separator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(app.dazzit.player.ui.hig.ContinuousRoundedShape(app.dazzit.player.ui.hig.HigRadius.group))
                    .background(Color.White.copy(alpha = 0.055f))
                    .border(
                        app.dazzit.player.ui.hig.higHairline(),
                        Color.White.copy(alpha = 0.12f),
                        app.dazzit.player.ui.hig.ContinuousRoundedShape(app.dazzit.player.ui.hig.HigRadius.group),
                    )
                    .padding(horizontal = app.dazzit.player.ui.hig.HigSpacing.x2, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("GRADE", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp), color = colors.tertiaryLabel)
                    AnimatedContent(
                        targetState = currentGrade,
                        transitionSpec = { (slideInVertically { -it / 2 } + fadeIn()) togetherWith (slideOutVertically { it / 2 } + fadeOut()) },
                        label = "gradeCounter",
                    ) { g ->
                        Text(
                            text = g,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = gradeColor(g),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("STREAK", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp), color = colors.tertiaryLabel)
                    AnimatedContent(
                        targetState = streak,
                        transitionSpec = { (slideInVertically { -it / 2 } + fadeIn()) togetherWith (slideOutVertically { it / 2 } + fadeOut()) },
                        label = "streakCounter",
                    ) { s ->
                        Text(
                            text = "$s",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("BEST", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp), color = colors.tertiaryLabel)
                    AnimatedContent(
                        targetState = bestGrade,
                        transitionSpec = { (slideInVertically { -it / 2 } + fadeIn()) togetherWith (slideOutVertically { it / 2 } + fadeOut()) },
                        label = "bestCounter",
                    ) { bg ->
                        Text(
                            text = bg,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = gradeColor(bg),
                        )
                    }
                }
            }

            if (selectedMode == null) {
                androidx.compose.foundation.layout.BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // Push mode cards down toward mid-screen for one-handed thumb reachability
                    val thumbTopSpacer = if (maxWidth >= 320.dp) 180.dp else 12.dp
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = thumbTopSpacer),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "CHOOSE A MODE",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                                color = colors.tertiaryLabel,
                            )
                            IconButton(
                                onClick = {
                                    stopSnippet()
                                    onClose()
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f)),
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Close Iz Dazz It?", tint = Color.White)
                            }
                        }
                        IzDazzItMode.entries.forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(app.dazzit.player.ui.hig.ContinuousRoundedShape(app.dazzit.player.ui.hig.HigRadius.sheet))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .border(
                                        app.dazzit.player.ui.hig.higHairline(),
                                        mode.accent.copy(alpha = 0.36f),
                                        app.dazzit.player.ui.hig.ContinuousRoundedShape(app.dazzit.player.ui.hig.HigRadius.sheet),
                                    )
                                    .higPressable(onClick = { startMode(mode) })
                                    .padding(horizontal = app.dazzit.player.ui.hig.HigSpacing.x2, vertical = app.dazzit.player.ui.hig.HigSpacing.x2),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(mode.accent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(mode.icon, contentDescription = null, tint = mode.accent, modifier = Modifier.size(24.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mode.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                                    Text(mode.subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(mode.accent.copy(alpha = 0.16f))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(mode.badge, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = mode.accent)
                                }
                            }
                        }
                    }
                }
            } else if (isLoadingPool) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = stageAccent)
                        Text("Loading tracks…", style = MaterialTheme.typography.bodyMedium, color = colors.secondaryLabel)
                    }
                }
            } else if (currentTrack == null) {
                Text(feedback ?: "No tracks available for this mode.", style = MaterialTheme.typography.bodyMedium, color = colors.secondaryLabel)
                HigButton(
                    text = "Back to Modes",
                    onClick = { selectedMode = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                // Classic minimalist song-guessing stage: 6 stacked guess slots + live autocomplete + bottom audio dock
                val autocompleteMatches = remember(guessText, pool, revealed) {
                    val q = guessText.trim().lowercase(Locale.US)
                    if (revealed || q.length < 2) emptyList()
                    else pool
                        .filter { it.title.lowercase(Locale.US).contains(q) || it.artist.lowercase(Locale.US).contains(q) }
                        .distinctBy { "${it.title}|${it.artist}" }
                        .take(4)
                }

                // 6 stacked guess history slots (with smooth color transitions & wrong-guess shake)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { translationX = shakeOffsetX.value },
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    for (slot in 0 until SNIPPET_STEPS_MS.size) {
                        val entry = guessHistory.getOrNull(slot)
                        val isActiveSlot = slot == guessHistory.size && !revealed
                        val isCorrectSlot = revealed && entry != null && currentTrack.let { isCorrectGuess(entry, it) }
                        val isSkipped = entry == "SKIPPED"
                        val borderColor by animateColorAsState(
                            targetValue = when {
                                isCorrectSlot -> Color(0xFF34D399)
                                isActiveSlot -> stageAccent
                                entry != null && !isSkipped -> Color(0xFFF87171).copy(alpha = 0.65f)
                                else -> Color.White.copy(alpha = 0.12f)
                            },
                            label = "slotBorder_$slot",
                        )
                        val fillColor by animateColorAsState(
                            targetValue = when {
                                isCorrectSlot -> Color(0xFF34D399).copy(alpha = 0.14f)
                                isActiveSlot -> stageAccent.copy(alpha = 0.08f)
                                entry != null -> Color.White.copy(alpha = 0.05f)
                                else -> Color.White.copy(alpha = 0.025f)
                            },
                            label = "slotFill_$slot",
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(fillColor)
                                .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = when {
                                    isCorrectSlot -> "✓  ${currentTrack.title}"
                                    isSkipped -> "SKIPPED"
                                    entry != null -> "✕  $entry"
                                    isActiveSlot -> "Guess #${slot + 1} (${SNIPPET_LABELS[slot]})"
                                    else -> ""
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isCorrectSlot || isActiveSlot) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = when {
                                    isCorrectSlot -> Color(0xFF34D399)
                                    isSkipped -> colors.tertiaryLabel
                                    entry != null -> Color(0xFFFCA5A5)
                                    isActiveSlot -> colors.secondaryLabel
                                    else -> colors.tertiaryLabel
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = SNIPPET_LABELS[slot],
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isActiveSlot) stageAccent else colors.tertiaryLabel,
                            )
                        }
                    }
                }

                // Reveal card (Apple spring scale-in)
                AnimatedVisibility(
                    visible = revealed,
                    enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.90f, animationSpec = app.dazzit.player.ui.hig.higSnappySpring()),
                    exit = fadeOut(tween(150)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color(0xFF34D399).copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!currentTrack.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = currentTrack.artworkUrl,
                                contentDescription = currentTrack.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)),
                            )
                        } else {
                            StitchTrackArtwork(
                                uri = currentTrack.libraryTrack?.uri,
                                contentDescription = currentTrack.title,
                                maxDimPx = 180,
                                modifier = Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(currentTrack.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(currentTrack.artist, style = MaterialTheme.typography.bodyMedium, color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (currentTrack.album.isNotBlank()) {
                                Text(currentTrack.album, style = MaterialTheme.typography.bodySmall, color = colors.tertiaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // Segmented Audio Timeline Bar (SongSpot-style proportional time sections) + Play Button Dock
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        val totalDuration = SNIPPET_STEPS_MS.last().toFloat()
                        SNIPPET_STEPS_MS.forEachIndexed { idx, stepEndMs ->
                            val prevEndMs = if (idx == 0) 0L else SNIPPET_STEPS_MS[idx - 1]
                            val isUnlocked = idx <= stepIndex || revealed
                            val isActive = idx == stepIndex && !revealed
                            val segStartFrac = prevEndMs / totalDuration
                            val segEndFrac = stepEndMs / totalDuration
                            val segFill = when {
                                revealed -> 1f
                                activePlaybackProgress >= segEndFrac -> 1f
                                activePlaybackProgress > segStartFrac -> ((activePlaybackProgress - segStartFrac) / (segEndFrac - segStartFrac).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                                else -> 0f
                            }
                            Box(
                                modifier = Modifier
                                    .weight(SNIPPET_BAR_WEIGHTS[idx])
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(
                                        when {
                                            isActive -> Color.White.copy(alpha = 0.24f)
                                            isUnlocked -> stageAccent.copy(alpha = 0.34f)
                                            else -> Color.White.copy(alpha = 0.09f)
                                        },
                                    ),
                            ) {
                                if (segFill > 0f && isUnlocked) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(segFill)
                                            .height(10.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(stageAccent),
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.align(Alignment.CenterStart),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            Text(
                                text = if (isBuffering) "Buffering…" else "0:00",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.secondaryLabel,
                            )
                            if (currentTrack.previewUrl.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (previewClipMode) stageAccent.copy(alpha = 0.22f)
                                            else Color.White.copy(alpha = 0.08f),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (previewClipMode) stageAccent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(999.dp),
                                        )
                                        .higPressable(
                                            onClick = {
                                                previewClipMode = !previewClipMode
                                                prefs.edit().putBoolean("preview_clip_mode", previewClipMode).apply()
                                                stopSnippet()
                                            },
                                            pressedScale = 0.94f,
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = if (previewClipMode) "Preview" else "Start",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (previewClipMode) stageAccent else colors.secondaryLabel,
                                    )
                                }
                            }
                        }
                        val pulseTransition = rememberInfiniteTransition(label = "playOrbPulse")
                        val pulseScale by pulseTransition.animateFloat(
                            initialValue = 1f,
                            targetValue = if (isPlayingSnippet && motion.enabled) 1.38f else 1f,
                            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
                            label = "pulseScale",
                        )
                        val pulseAlpha by pulseTransition.animateFloat(
                            initialValue = if (isPlayingSnippet && motion.enabled) 0.42f else 0f,
                            targetValue = 0f,
                            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
                            label = "pulseAlpha",
                        )
                        Box(
                            modifier = Modifier.align(Alignment.Center).size(54.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isPlayingSnippet && motion.enabled) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .graphicsLayer {
                                            scaleX = pulseScale
                                            scaleY = pulseScale
                                            alpha = pulseAlpha
                                        }
                                        .clip(CircleShape)
                                        .background(stageAccent),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(stageAccent)
                                    .higPressable(
                                        onClick = {
                                            if (isPlayingSnippet || isBuffering) stopSnippet()
                                            else playCurrentSnippet(startMs = 0L, endMs = SNIPPET_STEPS_MS[stepIndex])
                                        },
                                        pressedScale = 0.92f,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isBuffering) {
                                    CircularProgressIndicator(
                                        color = Color(0xFF04060D),
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(22.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlayingSnippet) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                        contentDescription = if (isPlayingSnippet) "Stop" else "Play snippet",
                                        tint = Color(0xFF04060D),
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = SNIPPET_LABELS[stepIndex],
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = stageAccent,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }

                // Live Autocomplete Suggestions (animated expand/collapse)
                AnimatedVisibility(
                    visible = autocompleteMatches.isNotEmpty(),
                    enter = expandVertically(app.dazzit.player.ui.hig.higSmoothSpring()) + fadeIn(tween(150)),
                    exit = shrinkVertically(app.dazzit.player.ui.hig.higSmoothSpring()) + fadeOut(tween(120)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF101829))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp)),
                    ) {
                        autocompleteMatches.forEach { match ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .higPressable(
                                        onClick = {
                                            guessText = match.title
                                        },
                                        pressedScale = 0.99f,
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${match.title} — ${match.artist}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Bold Search / Guess Box
                OutlinedTextField(
                    value = guessText,
                    onValueChange = { guessText = it },
                    placeholder = { Text("Search song title or artist…") },
                    singleLine = true,
                    enabled = !revealed,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = stageAccent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color.White.copy(alpha = 0.04f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.03f),
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitGuess() }),
                    modifier = Modifier.fillMaxWidth(),
                )

                // Classic Bottom Action Bar: Skip (+continue from end) | Submit
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HigButton(
                        text = if (revealed) "Next Song" else "Skip",
                        leadingIcon = Icons.Outlined.SkipNext,
                        style = HigButtonStyle.Gray,
                        onClick = { skipStepOrRound() },
                        modifier = Modifier.weight(1f),
                    )
                    HigButton(
                        text = "Submit",
                        onClick = { submitGuess() },
                        enabled = !revealed && guessText.isNotBlank(),
                        modifier = Modifier.weight(1.35f),
                    )
                }

                if (!feedback.isNullOrBlank()) {
                    Text(
                        text = feedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (revealed && feedback!!.startsWith("Nailed")) Color(0xFF34D399) else colors.secondaryLabel,
                    )
                }
            }
        }
    }
}
