package app.dazzit.player.ui.screens

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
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
private val SNIPPET_SHORT_LABELS = listOf(".01s", ".1s", "1s", "3s", "5s", "10s")
// Minimum visual weights so 0.01s/0.1s stay clearly visible while respecting proportional progression.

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
        .dns(app.dazzit.player.net.SecureDns)
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()
}

private val DAILY_DISPLAY_FORMATTER = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

private fun formatDailyDate(dayKey: String): String =
    runCatching { LocalDate.parse(dayKey).format(DAILY_DISPLAY_FORMATTER) }.getOrDefault(dayKey)

private fun readDailyBest(prefs: SharedPreferences, dayKey: String): IzDailyBest? {
    if (prefs.getString("daily_best_date", null) != dayKey) return null
    if (!prefs.getBoolean("daily_best_completed", false)) return null
    val history = prefs.getString("daily_best_history", "").orEmpty()
        .split(',')
        .mapNotNull { it.trim().toIntOrNull() }
    return IzDailyBest(
        date = dayKey,
        score = prefs.getInt("daily_best_score", 0),
        correct = prefs.getInt("daily_best_correct", 0),
        rounds = prefs.getInt("daily_best_rounds", 0),
        bestStreak = prefs.getInt("daily_best_streak", 0),
        grade = prefs.getString("daily_best_grade", "—") ?: "—",
        history = history,
    )
}

private fun isBetterDailyBest(candidate: IzDailyBest, existing: IzDailyBest?): Boolean {
    if (existing == null) return true
    if (candidate.score != existing.score) return candidate.score > existing.score
    if (candidate.correct != existing.correct) return candidate.correct > existing.correct
    return candidate.bestStreak > existing.bestStreak
}

private fun saveDailyBest(prefs: SharedPreferences, best: IzDailyBest) {
    prefs.edit()
        .putString("daily_best_date", best.date)
        .putBoolean("daily_best_completed", true)
        .putInt("daily_best_score", best.score)
        .putInt("daily_best_correct", best.correct)
        .putInt("daily_best_rounds", best.rounds)
        .putInt("daily_best_streak", best.bestStreak)
        .putString("daily_best_grade", best.grade)
        .putString("daily_best_history", best.history.joinToString(","))
        .apply()
}

private fun isCorrectGuess(guess: String, target: QuizTrack): Boolean =
    izMatchesTitle(guess, target.title, target.artist)

private fun LibraryTrack.isLocalSource(): Boolean = !isReferenceTone && canPlayOffline()

internal fun availableQuizModes(localOnly: Boolean): List<IzDazzItMode> =
    if (localOnly) listOf(IzDazzItMode.LOCAL) else IzDazzItMode.entries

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
            currentCoroutineContext().ensureActive()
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
    } catch (e: CancellationException) {
        throw e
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
        currentCoroutineContext().ensureActive()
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
        currentCoroutineContext().ensureActive()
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

private fun gradeForSession(session: IzSession): String {
    if (session.rounds <= 0) return "—"
    val avgStep = if (session.history.isEmpty()) 0f else {
        session.history.map { step ->
            if (step > 0) (step - 1).coerceIn(0, SNIPPET_STEPS_MS.lastIndex) else SNIPPET_STEPS_MS.lastIndex
        }.average().toFloat()
    }
    return computeIzDazzItGrade(session.correct, session.rounds, avgStep)
}

private val GRADE_ORDER = listOf("—", "D", "C", "B", "A", "A+", "S", "S+")

private class IzDisposeFlag {
    @Volatile
    var disposed: Boolean = false

    @Volatile
    var snippetToken: Long = 0L

    @Volatile
    var loadToken: Long = 0L
}

private fun releaseMediaPlayer(mp: MediaPlayer) {
    runCatching { mp.setOnPreparedListener(null) }
    runCatching { mp.setOnErrorListener(null) }
    runCatching { if (mp.isPlaying) mp.stop() }
    runCatching { mp.reset() }
    runCatching { mp.release() }
}

@Composable
internal fun IzDazzItGameScreen(
    localTracks: List<LibraryTrack>,
    customPlaylists: List<CustomPlaylist>,
    onlineFallbackTracks: List<LibraryTrack>,
    localOnly: Boolean,
    onPlayLibraryTrack: (LibraryTrack) -> Unit,
    onStopLibraryPlayback: () -> Unit,
    isLibraryTrackPlaying: (String) -> Boolean,
    onClose: () -> Unit,
    innerTubeSession: app.dazzit.player.stream.InnerTubeSession? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val adaptive = LocalDazzitAdaptive.current
    val isTiny = adaptive.isTinyScreen
    val animate = motion.enabled && !deepPerf
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnStopLibraryPlayback by rememberUpdatedState(onStopLibraryPlayback)
    val currentLocalOnly by rememberUpdatedState(localOnly)
    val prefs = remember { context.getSharedPreferences("iz_dazz_it_prefs", Context.MODE_PRIVATE) }
    val disposeFlag = remember { IzDisposeFlag() }

    val localById = remember(localTracks) {
        localTracks.filter { it.isLocalSource() }.distinctBy { it.id }.associateBy { it.id }
    }
    var activeDayKey by remember { mutableStateOf(LocalDate.now().toString()) }
    var dailyBest by remember(activeDayKey) { mutableStateOf(readDailyBest(prefs, activeDayKey)) }

    var selectedMode by remember { mutableStateOf<IzDazzItMode?>(null) }
    var isDailyMode by remember { mutableStateOf(false) }
    var pool by remember { mutableStateOf<List<QuizTrack>>(emptyList()) }
    var reservePool by remember { mutableStateOf<List<QuizTrack>>(emptyList()) }
    var suggestionPool by remember { mutableStateOf<List<QuizTrack>>(emptyList()) }
    var roundIndex by remember { mutableIntStateOf(0) }
    var stepIndex by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf(IzSession()) }
    var bestGrade by remember { mutableStateOf(prefs.getString("best_grade", "—") ?: "—") }
    var guessHistory by remember { mutableStateOf<List<String>>(emptyList()) }
    var guessText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var revealed by remember { mutableStateOf(false) }
    var roundScored by remember { mutableStateOf(false) }
    var lastRoundWon by remember { mutableStateOf(false) }
    var lastRoundPoints by remember { mutableStateOf<Int?>(null) }
    var winningSlotIndex by remember { mutableIntStateOf(-1) }
    var sessionComplete by remember { mutableStateOf(false) }
    var isNewDailyBest by remember { mutableStateOf(false) }
    var wrongShakeToken by remember { mutableIntStateOf(0) }
    val shakeOffsetX = remember { Animatable(0f) }

    LaunchedEffect(wrongShakeToken, animate) {
        if (wrongShakeToken > 0 && animate) {
            shakeOffsetX.snapTo(0f)
            shakeOffsetX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 320
                    (-12f) at 55
                    12f at 110
                    (-8f) at 175
                    8f at 235
                    0f at 320
                },
            )
        } else {
            shakeOffsetX.snapTo(0f)
        }
    }

    var isLoadingPool by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var isPlayingSnippet by remember { mutableStateOf(false) }
    var previewClipMode by remember { mutableStateOf(prefs.getBoolean("preview_clip_mode", true)) }
    val audibleStartCache = remember { mutableMapOf<String, Long>() }
    var activePlaybackMs by remember { mutableLongStateOf(0L) }
    var activeClipProgress by remember { mutableFloatStateOf(0f) }
    var snippetUsingLibrary by remember { mutableStateOf(false) }
    var snippetJob by remember { mutableStateOf<Job?>(null) }
    var audibleLookupJob by remember { mutableStateOf<Job?>(null) }
    var bufferWatchdogJob by remember { mutableStateOf<Job?>(null) }
    var loadModeJob by remember { mutableStateOf<Job?>(null) }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val currentGrade = remember(session) { gradeForSession(session) }
    val currentTrack = pool.getOrNull(roundIndex)

    fun releasePreviewPlayer() {
        val mp = previewPlayer
        previewPlayer = null
        if (mp != null) {
            releaseMediaPlayer(mp)
        }
    }

    fun stopSnippet() {
        disposeFlag.snippetToken += 1L
        bufferWatchdogJob?.cancel()
        bufferWatchdogJob = null
        audibleLookupJob?.cancel()
        audibleLookupJob = null
        snippetJob?.cancel()
        snippetJob = null
        val wasUsingLibrary = snippetUsingLibrary
        snippetUsingLibrary = false
        releasePreviewPlayer()
        if (wasUsingLibrary) {
            currentOnStopLibraryPlayback()
        }
        isBuffering = false
        isPlayingSnippet = false
        activePlaybackMs = 0L
        activeClipProgress = 0f
    }

    fun exitToLobby() {
        stopSnippet()
        disposeFlag.loadToken += 1L
        loadModeJob?.cancel()
        loadModeJob = null
        isLoadingPool = false
        val today = LocalDate.now().toString()
        activeDayKey = today
        dailyBest = readDailyBest(prefs, today)
        selectedMode = null
        isDailyMode = false
        sessionComplete = false
        isNewDailyBest = false
        pool = emptyList()
        reservePool = emptyList()
        suggestionPool = emptyList()
        feedback = null
    }

    LaunchedEffect(localOnly) {
        if (localOnly && selectedMode != null && selectedMode != IzDazzItMode.LOCAL) {
            val fetchingPublicClips = selectedMode == IzDazzItMode.PUBLIC_DATABASE
            exitToLobby()
            if (fetchingPublicClips) quizHttpClient.dispatcher.cancelAll()
        }
    }

    fun closeGame() {
        disposeFlag.disposed = true
        disposeFlag.loadToken += 1L
        loadModeJob?.cancel()
        loadModeJob = null
        isLoadingPool = false
        stopSnippet()
        onClose()
    }

    // Ensure main player is cleanly paused once on entering the game (never toggles on!)
    LaunchedEffect(Unit) {
        currentOnStopLibraryPlayback()
    }

    DisposableEffect(Unit) {
        disposeFlag.disposed = false
        IzDazzItNotificationGuard.active = true
        onDispose {
            disposeFlag.disposed = true
            disposeFlag.loadToken += 1L
            IzDazzItNotificationGuard.active = false
            loadModeJob?.cancel()
            loadModeJob = null
            isLoadingPool = false
            stopSnippet()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                stopSnippet()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler {
        if (selectedMode != null) {
            exitToLobby()
        } else {
            closeGame()
        }
    }

    fun startCountdownAndStop(startMs: Long, endMs: Long, usedLibrary: Boolean, token: Long) {
        val durationMs = (endMs - startMs).coerceAtLeast(10L)
        snippetJob?.cancel()
        snippetJob = scope.launch {
            val startedAt = System.nanoTime()
            while (isActive && !disposeFlag.disposed && token == disposeFlag.snippetToken) {
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                if (elapsedMs >= durationMs) break
                activePlaybackMs = startMs + elapsedMs
                activeClipProgress = (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                delay(if (durationMs <= 200L) 8L else 16L)
            }
            if (!isActive || disposeFlag.disposed || token != disposeFlag.snippetToken) return@launch
            activePlaybackMs = 0L
            activeClipProgress = 0f
            releasePreviewPlayer()
            if (usedLibrary) {
                snippetUsingLibrary = false
                currentOnStopLibraryPlayback()
            }
            isPlayingSnippet = false
            isBuffering = false
            snippetJob = null
        }
    }

    fun playCurrentSnippet(startMs: Long = 0L, endMs: Long = SNIPPET_STEPS_MS[stepIndex]) {
        if (disposeFlag.disposed) return
        val target = currentTrack ?: return
        if (currentLocalOnly && (selectedMode != IzDazzItMode.LOCAL ||
                !target.previewUrl.isNullOrBlank() || target.libraryTrack?.isLocalSource() != true)) return
        val startedRoundIndex = roundIndex
        val usePreviewClipMode = previewClipMode
        stopSnippet()
        val token = disposeFlag.snippetToken
        feedback = null
        val localUri = target.libraryTrack?.uri?.takeIf { target.libraryTrack.isLocalSource() }
        if (!target.previewUrl.isNullOrBlank() || localUri != null) {
            isBuffering = true
            snippetUsingLibrary = false
            currentOnStopLibraryPlayback()
            var createdPlayer: MediaPlayer? = null
            runCatching {
                val mp = MediaPlayer().also { createdPlayer = it }.apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                }
                previewPlayer = mp
                mp.setOnPreparedListener { ready ->
                    if (token == disposeFlag.snippetToken) {
                        bufferWatchdogJob?.cancel()
                        bufferWatchdogJob = null
                    }
                    if (disposeFlag.disposed || token != disposeFlag.snippetToken || previewPlayer !== ready) {
                        releaseMediaPlayer(ready)
                        return@setOnPreparedListener
                    }
                    val hookBaseMs = if (usePreviewClipMode && target.previewUrl.isNullOrBlank()) {
                        val dur = runCatching { ready.duration.toLong() }.getOrDefault(0L)
                        if (dur > 15_000L) (dur * 0.30f).toLong().coerceAtMost((dur - 11_000L).coerceAtLeast(0L)) else 0L
                    } else 0L
                    val cacheKey = localUri?.let { "${it}|$hookBaseMs" }
                    val cachedAudibleBase = cacheKey?.let { audibleStartCache[it] }
                    if (localUri != null && cachedAudibleBase == null && target.previewUrl.isNullOrBlank()) {
                        audibleLookupJob?.cancel()
                        audibleLookupJob = scope.launch {
                            val firstAudible = findFirstAudibleOffsetMs(context, localUri, hookBaseMs)
                            if (!isActive || disposeFlag.disposed || token != disposeFlag.snippetToken || previewPlayer !== ready) {
                                return@launch
                            }
                            audibleStartCache[cacheKey!!] = firstAudible
                            runCatching { ready.seekTo((firstAudible + startMs).toInt()) }
                            isBuffering = false
                            isPlayingSnippet = true
                            runCatching { ready.start() }.onFailure {
                                if (!disposeFlag.disposed && token == disposeFlag.snippetToken) {
                                    stopSnippet()
                                    feedback = "Could not play audio clip."
                                }
                                return@launch
                            }
                            audibleLookupJob = null
                            startCountdownAndStop(startMs, endMs, usedLibrary = false, token = token)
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
                    runCatching { ready.start() }.onFailure {
                        if (!disposeFlag.disposed && token == disposeFlag.snippetToken) {
                            stopSnippet()
                            feedback = "Could not play audio clip."
                        }
                        return@setOnPreparedListener
                    }
                    startCountdownAndStop(startMs, endMs, usedLibrary = false, token = token)
                }
                mp.setOnErrorListener { failed, _, _ ->
                    if (!disposeFlag.disposed && token == disposeFlag.snippetToken && previewPlayer === failed) {
                        stopSnippet()
                        feedback = "Preview failed — tap Play to retry or Skip."
                    }
                    true
                }
                if (!target.previewUrl.isNullOrBlank()) {
                    mp.setDataSource(target.previewUrl)
                } else {
                    mp.setDataSource(context, localUri!!)
                }
                mp.prepareAsync()
                bufferWatchdogJob?.cancel()
                bufferWatchdogJob = scope.launch {
                    delay(10_000L)
                    if (!isActive || disposeFlag.disposed || token != disposeFlag.snippetToken || previewPlayer !== mp || !isBuffering) {
                        return@launch
                    }
                    stopSnippet()
                    if (revealed || roundScored || sessionComplete || startedRoundIndex != roundIndex ||
                        startedRoundIndex !in pool.indices || pool[startedRoundIndex] !== target
                    ) {
                        return@launch
                    }
                    val usedKeys = pool.map { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }.toSet()
                    val replacement = if (isDailyMode) null else reservePool.firstOrNull {
                        "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" !in usedKeys
                    }
                    if (replacement != null) {
                        pool = pool.toMutableList().apply { this[startedRoundIndex] = replacement }
                        reservePool = reservePool.filterNot { it === replacement }
                        stepIndex = 0
                        guessHistory = emptyList()
                        guessText = ""
                        feedback = "Track took too long — swapped to a new song."
                    } else {
                        feedback = "Buffering timed out — tap Play to retry or Skip."
                    }
                }
            }.onFailure {
                val player = createdPlayer
                if (token == disposeFlag.snippetToken) {
                    val wasAttached = player != null && previewPlayer === player
                    stopSnippet()
                    if (!wasAttached && player != null) {
                        releaseMediaPlayer(player)
                    }
                    if (!disposeFlag.disposed) {
                        feedback = "Could not load audio clip."
                    }
                } else if (player != null && previewPlayer !== player) {
                    releaseMediaPlayer(player)
                }
            }
        } else if (target.libraryTrack != null) {
            snippetUsingLibrary = true
            isBuffering = true
            onPlayLibraryTrack(target.libraryTrack)
            bufferWatchdogJob = scope.launch {
                val started = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                    while (!isLibraryTrackPlaying(target.libraryTrack.id)) delay(16L)
                    true
                }
                if (disposeFlag.disposed || token != disposeFlag.snippetToken) return@launch
                bufferWatchdogJob = null
                if (started == null) {
                    stopSnippet()
                    feedback = "Playback timed out. Try again."
                } else {
                    isBuffering = false
                    isPlayingSnippet = true
                    startCountdownAndStop(0L, endMs, usedLibrary = true, token = token)
                }
            }
        } else {
            feedback = "No playable audio source for this track."
        }
    }

    fun resetRoundAndSessionState() {
        roundIndex = 0
        stepIndex = 0
        session = IzSession()
        guessHistory = emptyList()
        guessText = ""
        revealed = false
        roundScored = false
        lastRoundWon = false
        lastRoundPoints = null
        winningSlotIndex = -1
        sessionComplete = false
        isNewDailyBest = false
        feedback = null
    }

    fun startDailyChallenge() {
        stopSnippet()
        disposeFlag.loadToken += 1L
        loadModeJob?.cancel()
        loadModeJob = null
        val today = LocalDate.now().toString()
        activeDayKey = today
        dailyBest = readDailyBest(prefs, today)
        val localMap = localById
        val dailyIds = if (localMap.isEmpty()) emptyList() else izDailyOrder(localMap.keys.toList(), today)
        val dailyTracks = dailyIds.mapNotNull { localMap[it] }.map {
            QuizTrack(it.title, it.artist, it.album, libraryTrack = it)
        }
        isDailyMode = true
        selectedMode = IzDazzItMode.LOCAL
        resetRoundAndSessionState()
        isLoadingPool = false
        pool = dailyTracks
        // Keep reservePool empty so daily lineup order never mutates on buffering timeout.
        reservePool = emptyList()
        suggestionPool = localMap.values.map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
        if (dailyTracks.isEmpty()) {
            feedback = "No local tracks found yet. Scan a folder first."
        }
    }

    fun startMode(mode: IzDazzItMode) {
        if (mode !in availableQuizModes(currentLocalOnly)) return
        stopSnippet()
        disposeFlag.loadToken += 1L
        val loadToken = disposeFlag.loadToken
        loadModeJob?.cancel()
        loadModeJob = null
        isDailyMode = false
        selectedMode = mode
        resetRoundAndSessionState()
        isLoadingPool = true
        loadModeJob = scope.launch {
            val resolved: List<QuizTrack> = when (mode) {
                IzDazzItMode.LOCAL -> localTracks
                    .filter { it.isLocalSource() }
                    .distinctBy { it.id }
                    .shuffled()
                    .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }

                IzDazzItMode.MIXED_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    customPlaylists
                        .flatMap { it.trackIds }
                        .mapNotNull { byId[it] }
                        .ifEmpty { localTracks + onlineFallbackTracks }
                        .distinctBy { it.id }
                        .shuffled()
                        .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
                }

                IzDazzItMode.ONLINE_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    (customPlaylists.flatMap { it.trackIds }.mapNotNull { byId[it] } + onlineFallbackTracks)
                        .filter { !it.isLocalSource() }
                        .distinctBy { it.id }
                        .shuffled()
                        .map { QuizTrack(it.title, it.artist, it.album, libraryTrack = it) }
                }

                IzDazzItMode.PUBLIC_DATABASE -> {
                    if (currentLocalOnly) return@launch
                    val itunes = fetchPublicQuizTracks()
                    currentCoroutineContext().ensureActive()
                    val deezerChart = fetchDeezerChartQuizTracks()
                    currentCoroutineContext().ensureActive()
                    val deezerSearch = fetchDeezerSearchQuizTracks()
                    currentCoroutineContext().ensureActive()
                    val combined = (itunes + deezerChart + deezerSearch)
                        .distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }
                        .shuffled()
                    combined.ifEmpty {
                        currentCoroutineContext().ensureActive()
                        fetchYouTubeQuizTracks(innerTubeSession)
                    }
                }
            }
            if (!isActive || disposeFlag.disposed || loadToken != disposeFlag.loadToken || selectedMode != mode || isDailyMode) {
                return@launch
            }
            pool = resolved.take(ROUNDS_PER_GAME)
            reservePool = resolved.drop(ROUNDS_PER_GAME).take(20)
            suggestionPool = resolved
            isLoadingPool = false
            loadModeJob = null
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

    fun finishRound(won: Boolean, winSlot: Int = -1) {
        if (revealed || roundScored) return
        roundScored = true
        revealed = true
        lastRoundWon = won
        winningSlotIndex = if (won) winSlot else -1
        val prevScore = session.score
        val updated = session.finish(
            won = won,
            stepIndex = stepIndex,
            stepCount = SNIPPET_STEPS_MS.size,
        )
        session = updated
        lastRoundPoints = updated.score - prevScore
    }

    fun completeSession() {
        stopSnippet()
        sessionComplete = true
        val finalGrade = gradeForSession(session)
        if (GRADE_ORDER.indexOf(finalGrade) > GRADE_ORDER.indexOf(bestGrade)) {
            bestGrade = finalGrade
            prefs.edit().putString("best_grade", bestGrade).apply()
        }
        if (isDailyMode) {
            val existing = readDailyBest(prefs, activeDayKey)
            val candidate = IzDailyBest(
                date = activeDayKey,
                score = session.score,
                correct = session.correct,
                rounds = session.rounds,
                bestStreak = session.bestStreak,
                grade = finalGrade,
                history = session.history,
            )
            if (isBetterDailyBest(candidate, existing)) {
                saveDailyBest(prefs, candidate)
                dailyBest = candidate
                isNewDailyBest = true
            } else {
                dailyBest = existing
                isNewDailyBest = false
            }
        }
    }

    fun submitGuess() {
        val target = currentTrack ?: return
        if (revealed || roundScored || guessText.isBlank()) return
        val cleanGuess = guessText.trim()
        val nextHistory = guessHistory + cleanGuess
        guessHistory = nextHistory
        if (isCorrectGuess(cleanGuess, target)) {
            stopSnippet()
            finishRound(won = true, winSlot = nextHistory.lastIndex)
            feedback = "Solved in ${SNIPPET_LABELS[stepIndex]}"
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        } else {
            guessText = ""
            wrongShakeToken += 1
            if (stepIndex < SNIPPET_STEPS_MS.lastIndex) {
                stepIndex += 1
                feedback = "Not quite — unlocked ${SNIPPET_LABELS[stepIndex]}."
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            } else {
                stopSnippet()
                finishRound(won = false)
                feedback = "Out of tries — it was \"${target.title}\"."
            }
        }
    }

    fun skipStepOrRound() {
        if (currentTrack == null) return
        if (revealed) {
            stopSnippet()
            if (roundIndex < pool.lastIndex) {
                roundIndex += 1
                stepIndex = 0
                guessHistory = emptyList()
                guessText = ""
                revealed = false
                roundScored = false
                lastRoundWon = false
                lastRoundPoints = null
                winningSlotIndex = -1
                feedback = null
            } else {
                completeSession()
            }
            return
        }
        if (stepIndex < SNIPPET_STEPS_MS.lastIndex) {
            val prevEnd = SNIPPET_STEPS_MS[stepIndex]
            stopSnippet()
            guessHistory = guessHistory + IZ_SKIP_SENTINEL
            stepIndex += 1
            val nextEnd = SNIPPET_STEPS_MS[stepIndex]
            feedback = "Unlocked ${SNIPPET_LABELS[stepIndex]}."
            // Continue smoothly from where the previous slice ended.
            playCurrentSnippet(startMs = prevEnd, endMs = nextEnd)
        } else {
            stopSnippet()
            guessHistory = guessHistory + IZ_SKIP_SENTINEL
            finishRound(won = false)
            feedback = "Skipped — it was \"${currentTrack.title}\"."
        }
    }

    val gameScroll = rememberScrollState()
    LaunchedEffect(selectedMode, roundIndex, sessionComplete, isLoadingPool) {
        gameScroll.scrollTo(0)
    }
    val stageAccent = if (isDailyMode || selectedMode == null) colors.accent else selectedMode!!.accent
    val topBackdrop = lerp(colors.groupedBackground, stageAccent, if (colors.isDark) 0.12f else 0.06f)
    val modeLabel = if (isDailyMode) "Daily Challenge" else selectedMode?.title.orEmpty()
    val dailyDateDisplay = remember(activeDayKey) { formatDailyDate(activeDayKey) }

    val hudBestLabel = if (isDailyMode) "TODAY" else "BEST"
    val hudBestValue = if (isDailyMode) (dailyBest?.let { "${it.score}" } ?: "—") else bestGrade
    val hudBestColor = if (isDailyMode) {
        if (dailyBest != null) colors.accent else colors.secondaryLabel
    } else {
        izGradeColor(bestGrade, colors)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(900f)
            .background(
                Brush.verticalGradient(
                    listOf(topBackdrop, colors.groupedBackground, colors.groupedBackground),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (!deepPerf) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            stageAccent.copy(alpha = if (colors.isDark) 0.14f else 0.09f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.22f),
                        radius = size.width * 0.80f,
                    ),
                    radius = size.width * 0.80f,
                    center = Offset(size.width * 0.5f, size.height * 0.22f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.contentMaxWidth)
                .verticalScroll(gameScroll)
                .padding(
                    horizontal = adaptive.horizontalPadding,
                    vertical = if (isTiny) HigSpacing.x1 else 14.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (isTiny) HigSpacing.x1 + 2.dp else 14.dp),
        ) {
            // Wayfinding header: title + concise subtitle + consistent top-right exit button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedMode == null) "Iz Dazz It?" else modeLabel,
                        style = (if (isTiny) HigType.title2 else HigType.title1).copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                        ),
                        color = colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            selectedMode == null -> "Guess tracks from short clips"
                            sessionComplete -> if (isDailyMode) "$dailyDateDisplay · Local Library" else "Round summary"
                            pool.isNotEmpty() -> {
                                val base = "Round ${roundIndex + 1} of ${pool.size}"
                                if (isDailyMode) "$dailyDateDisplay · $base" else base
                            }
                            else -> "Preparing tracks…"
                        },
                        style = if (isTiny) HigType.caption1 else HigType.footnote,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        if (selectedMode != null) exitToLobby() else closeGame()
                    },
                    modifier = Modifier
                        .size(HigSpacing.minTouch)
                        .clip(CircleShape)
                        .background(colors.fill),
                ) {
                    Icon(
                        imageVector = if (selectedMode != null) Icons.AutoMirrored.Outlined.ArrowBack else Icons.Outlined.Close,
                        contentDescription = if (selectedMode != null) "Back to modes" else "Close Iz Dazz It?",
                        tint = colors.label,
                    )
                }
            }

            if (selectedMode == null) {
                // Lobby: Featured Daily Local Challenge + grouped mode list (zero card-soup)
                IzDailyHeroCard(
                    formattedDate = dailyDateDisplay,
                    availableCount = minOf(localById.size, ROUNDS_PER_GAME),
                    stepCount = SNIPPET_STEPS_MS.size,
                    dailyBest = dailyBest,
                    isTiny = isTiny,
                    colors = colors,
                    onPlayDaily = { startDailyChallenge() },
                )

                Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "MODES",
                            style = HigType.caption2.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.0.sp,
                            ),
                            color = colors.tertiaryLabel,
                        )
                        if (bestGrade != "—") {
                            Text(
                                text = "Best grade $bestGrade",
                                style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                                color = izGradeColor(bestGrade, colors),
                            )
                        }
                    }
                    IzModeListSection(
                        modes = availableQuizModes(localOnly),
                        isTiny = isTiny,
                        colors = colors,
                        onSelectMode = { startMode(it) },
                    )
                }
            } else if (isLoadingPool) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(color = stageAccent)
                        Text(
                            text = "Loading tracks…",
                            style = HigType.subheadline,
                            color = colors.secondaryLabel,
                        )
                    }
                }
            } else if (sessionComplete) {
                val shareLabel = if (isDailyMode) "Daily Challenge ($activeDayKey)" else modeLabel
                val shareText = remember(shareLabel, session, currentGrade) {
                    izBuildSpoilerFreeShare(
                        modeLabel = shareLabel,
                        session = session,
                        grade = currentGrade,
                        stepLabels = SNIPPET_LABELS,
                        stepCount = SNIPPET_STEPS_MS.size,
                    )
                }
                IzRecapCard(
                    modeLabel = modeLabel,
                    dateLabel = if (isDailyMode) dailyDateDisplay else null,
                    session = session,
                    grade = currentGrade,
                    isDaily = isDailyMode,
                    dailyBest = dailyBest,
                    isNewDailyBest = isNewDailyBest,
                    stepCount = SNIPPET_STEPS_MS.size,
                    sharePreview = shareText,
                    colors = colors,
                    isTiny = isTiny,
                    onShare = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Iz Dazz It? · $shareLabel")
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(intent, "Share recap"))
                        }.onFailure {
                            feedback = "No share app available on this device."
                        }
                    },
                    onReplay = {
                        if (isDailyMode) startDailyChallenge() else startMode(selectedMode!!)
                    },
                    onBackToModes = { exitToLobby() },
                )
                if (!feedback.isNullOrBlank()) {
                    Text(
                        text = feedback.orEmpty(),
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                }
            } else if (currentTrack == null) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = HigSpacing.x3),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = feedback ?: "No tracks available for this mode.",
                        style = HigType.subheadline,
                        color = colors.secondaryLabel,
                    )
                    IzActionButton(
                        text = "Back to Modes",
                        onClick = { exitToLobby() },
                        accent = stageAccent,
                        isTiny = isTiny,
                        isFilled = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                // Active Gameplay HUD
                IzHudStrip(
                    session = session,
                    currentGrade = currentGrade,
                    bestLabel = hudBestLabel,
                    bestValue = hudBestValue,
                    bestValueColor = hudBestColor,
                    isTiny = isTiny,
                    colors = colors,
                    animate = animate,
                )

                // Progressive 6-slot guess history
                IzGuessHistory(
                    stepLabels = SNIPPET_LABELS,
                    guessHistory = guessHistory,
                    revealed = revealed,
                    correctTitle = currentTrack.title,
                    won = lastRoundWon,
                    winningSlotIndex = winningSlotIndex,
                    accent = stageAccent,
                    shakeOffsetX = shakeOffsetX.value,
                    isTiny = isTiny,
                    colors = colors,
                    animate = animate,
                )

                // Track reveal + round scoring & streak feedback
                AnimatedVisibility(
                    visible = revealed,
                    enter = if (animate) {
                        fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = higSnappySpring())
                    } else {
                        fadeIn(snap())
                    },
                    exit = if (animate) fadeOut(tween(120)) else fadeOut(snap()),
                ) {
                    IzRevealFeedbackCard(
                        title = currentTrack.title,
                        artist = currentTrack.artist,
                        album = currentTrack.album,
                        artworkUrl = currentTrack.artworkUrl,
                        localUri = currentTrack.libraryTrack?.uri,
                        won = lastRoundWon,
                        stepLabel = SNIPPET_LABELS[stepIndex],
                        pointsDelta = lastRoundPoints,
                        currentStreak = session.streak,
                        roundIndex = roundIndex,
                        totalRounds = pool.size,
                        colors = colors,
                        isTiny = isTiny,
                    )
                }

                // Clear progressive clip timeline + Play/Stop orb
                IzProgressiveTimeline(
                    stepsMs = SNIPPET_STEPS_MS,
                    stepLabels = SNIPPET_LABELS,
                    shortLabels = SNIPPET_SHORT_LABELS,
                    stepIndex = stepIndex,
                    revealed = revealed,
                    won = lastRoundWon,
                    activePlaybackMs = activePlaybackMs,
                    activeClipProgress = activeClipProgress,
                    isBuffering = isBuffering,
                    isPlayingSnippet = isPlayingSnippet,
                    showStartToggle = currentTrack.previewUrl.isNullOrBlank(),
                    previewClipMode = previewClipMode,
                    accent = stageAccent,
                    isTiny = isTiny,
                    colors = colors,
                    animate = animate,
                    onToggleStartMode = {
                        previewClipMode = !previewClipMode
                        prefs.edit().putBoolean("preview_clip_mode", previewClipMode).apply()
                        stopSnippet()
                    },
                    onPlayStop = {
                        if (isPlayingSnippet || isBuffering) {
                            stopSnippet()
                        } else {
                            val endMs = if (revealed) SNIPPET_STEPS_MS.last() else SNIPPET_STEPS_MS[stepIndex]
                            playCurrentSnippet(startMs = 0L, endMs = endMs)
                        }
                    },
                    onPlaySegment = { segIdx ->
                        if (segIdx <= stepIndex || revealed) {
                            val segStart = if (segIdx == 0) 0L else SNIPPET_STEPS_MS[segIdx - 1]
                            val segEnd = SNIPPET_STEPS_MS[segIdx]
                            playCurrentSnippet(startMs = segStart, endMs = segEnd)
                        }
                    },
                )

                // Live autocomplete across full mode pool (doesn't spoil the 5 selected tracks)
                val autocompleteMatches = remember(guessText, suggestionPool, pool, revealed) {
                    val q = guessText.trim().lowercase(Locale.US)
                    if (revealed || q.length < 2) emptyList()
                    else suggestionPool.ifEmpty { pool }.asSequence()
                        .filter {
                            it.title.lowercase(Locale.US).contains(q) ||
                                it.artist.lowercase(Locale.US).contains(q)
                        }
                        .distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }
                        .take(4).toList()
                }

                AnimatedVisibility(
                    visible = autocompleteMatches.isNotEmpty(),
                    enter = if (animate) expandVertically(higSmoothSpring()) + fadeIn(tween(140)) else fadeIn(snap()),
                    exit = if (animate) shrinkVertically(higSmoothSpring()) + fadeOut(tween(100)) else fadeOut(snap()),
                ) {
                    val menuShape = ContinuousRoundedShape(HigRadius.group)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(menuShape)
                            .background(colors.secondaryGroupedBackground, menuShape)
                            .border(higHairline(), colors.separator.copy(alpha = 0.50f), menuShape),
                    ) {
                        autocompleteMatches.forEachIndexed { idx, match ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = HigSpacing.minTouch)
                                    .higPressable(
                                        onClick = { guessText = match.title },
                                        role = Role.Button,
                                        pressedScale = 0.99f,
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .semantics(mergeDescendants = true) {},
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = match.title,
                                    style = HigType.subheadline.copy(fontWeight = FontWeight.Medium),
                                    color = colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (match.artist.isNotBlank()) {
                                    Text(
                                        text = match.artist,
                                        style = HigType.caption1,
                                        color = colors.secondaryLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (idx < autocompleteMatches.lastIndex) {
                                HorizontalDivider(thickness = higHairline(), color = colors.separator.copy(alpha = 0.35f))
                            }
                        }
                    }
                }

                // Guess input
                OutlinedTextField(
                    value = guessText,
                    onValueChange = { guessText = it },
                    placeholder = {
                        Text(
                            text = "Song title or artist…",
                            style = HigType.subheadline,
                            color = colors.secondaryLabel,
                        )
                    },
                    singleLine = true,
                    enabled = !revealed,
                    shape = ContinuousRoundedShape(HigRadius.control),
                    textStyle = HigType.subheadline.copy(color = colors.label),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = stageAccent,
                        unfocusedBorderColor = colors.separator.copy(alpha = 0.55f),
                        disabledBorderColor = colors.separator.copy(alpha = 0.25f),
                        focusedTextColor = colors.label,
                        unfocusedTextColor = colors.label,
                        disabledTextColor = colors.tertiaryLabel,
                        cursorColor = stageAccent,
                        focusedContainerColor = colors.secondaryGroupedBackground,
                        unfocusedContainerColor = colors.secondaryGroupedBackground,
                        disabledContainerColor = colors.secondaryGroupedBackground.copy(alpha = 0.5f),
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitGuess() }),
                    modifier = Modifier.fillMaxWidth(),
                )

                // Action bar: clear single primary CTA vs secondary Gray
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    if (revealed) {
                        IzActionButton(
                            text = if (roundIndex < pool.lastIndex) "Next Song" else "View Recap",
                            leadingIcon = Icons.Outlined.SkipNext,
                            onClick = { skipStepOrRound() },
                            accent = stageAccent,
                            isTiny = isTiny,
                            isFilled = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        IzActionButton(
                            text = if (stepIndex < SNIPPET_STEPS_MS.lastIndex) "Skip" else "Reveal",
                            leadingIcon = Icons.Outlined.SkipNext,
                            onClick = { skipStepOrRound() },
                            accent = stageAccent,
                            isTiny = isTiny,
                            isFilled = false,
                            isTinted = false,
                            modifier = Modifier.weight(1f),
                        )
                        IzActionButton(
                            text = "Submit",
                            onClick = { submitGuess() },
                            accent = stageAccent,
                            enabled = guessText.isNotBlank() && !roundScored,
                            isTiny = isTiny,
                            isFilled = true,
                            modifier = Modifier.weight(1.35f),
                        )
                    }
                }

                if (!feedback.isNullOrBlank()) {
                    Text(
                        text = feedback.orEmpty(),
                        style = HigType.footnote,
                        color = if (revealed && lastRoundWon) colors.systemGreen else colors.secondaryLabel,
                    )
                }
            }
        }
    }
}
