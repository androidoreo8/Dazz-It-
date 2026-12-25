package app.dazzit.player.ui.screens

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueueMusic
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigProgressBar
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

enum class IzDazzItMode(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    LOCAL("Local Library", "Only songs saved on this device", Icons.Outlined.LibraryMusic),
    MIXED_PLAYLISTS("Mixed Playlists", "Local + online songs from playlists", Icons.Outlined.QueueMusic),
    ONLINE_PLAYLISTS("Online Playlists", "Streaming tracks from playlists & likes", Icons.Outlined.CloudQueue),
    PUBLIC_DATABASE("Public Song DB", "YouTube Music search (iTunes preview fallback)", Icons.Outlined.Public),
}

private data class QuizTrack(
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String? = null,
    val previewUrl: String? = null,
    val libraryTrack: LibraryTrack? = null,
)

private val SNIPPET_STEPS_MS = listOf(1_500L, 3_000L, 5_500L, 9_000L, 14_000L, 28_000L)

private val PUBLIC_DB_QUERIES = listOf(
    "classic rock hits",
    "pop hits 2010s",
    "indie alternative",
    "hip hop classics",
    "japanese pop",
    "electronic dance",
    "r&b soul classics",
    "synthwave retrowave",
    "jazz standards",
    "2000s throwbacks",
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

private suspend fun fetchPublicQuizTracks(): List<QuizTrack> = withContext(Dispatchers.IO) {
    val seed = PUBLIC_DB_QUERIES.random()
    val q = URLEncoder.encode(seed, "UTF-8")
    val url = "https://itunes.apple.com/search?term=$q&entity=song&limit=25&media=music"
    runCatching {
        val req = Request.Builder().url(url).build()
        quizHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use emptyList()
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: return@use emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val preview = obj.optString("previewUrl")
                    val title = obj.optString("trackName")
                    val artist = obj.optString("artistName")
                    if (preview.isNotBlank() && title.isNotBlank()) {
                        add(
                            QuizTrack(
                                title = title,
                                artist = artist,
                                album = obj.optString("collectionName"),
                                artworkUrl = obj.optString("artworkUrl100").replace("100x100bb", "400x400bb"),
                                previewUrl = preview,
                            ),
                        )
                    }
                }
            }.shuffled()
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
    "A+", "A" -> Color(0xFF4ADE80)
    "B" -> Color(0xFF66E4FF)
    "C" -> Color(0xFFA7B4FF)
    "D" -> Color(0xFFF87171)
    else -> Color.White.copy(alpha = 0.65f)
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
    var roundIndex by remember { mutableIntStateOf(0) }
    var stepIndex by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var bestStreak by remember { mutableIntStateOf(prefs.getInt("best_streak", 0)) }
    var totalRounds by remember { mutableIntStateOf(0) }
    var correctRounds by remember { mutableIntStateOf(0) }
    var stepSum by remember { mutableIntStateOf(0) }
    var bestGrade by remember { mutableStateOf(prefs.getString("best_grade", "—") ?: "—") }
    val currentGrade = remember(correctRounds, totalRounds, stepSum) {
        val avgStep = if (totalRounds > 0) stepSum.toFloat() / totalRounds.toFloat() else 0f
        computeIzDazzItGrade(correctRounds, totalRounds, avgStep)
    }
    var guessText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var revealed by remember { mutableStateOf(false) }
    var hintLevel by remember { mutableIntStateOf(0) }
    var isLoadingPool by remember { mutableStateOf(false) }
    var isPlayingSnippet by remember { mutableStateOf(false) }
    var snippetJob by remember { mutableStateOf<Job?>(null) }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var settleScale by remember { mutableStateOf(if (motion.enabled) 1.06f else 1f) }

    LaunchedEffect(Unit) {
        settleScale = 1f
    }

    fun stopSnippet() {
        snippetJob?.cancel()
        snippetJob = null
        runCatching {
            previewPlayer?.stop()
            previewPlayer?.release()
        }
        previewPlayer = null
        if (isPlayingSnippet) {
            onStopLibraryPlayback()
        }
        isPlayingSnippet = false
    }

    DisposableEffect(Unit) {
        onDispose { stopSnippet() }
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

    fun playCurrentSnippet(durationMs: Long) {
        val target = currentTrack ?: return
        stopSnippet()
        isPlayingSnippet = true
        snippetJob = scope.launch {
            if (!target.previewUrl.isNullOrBlank()) {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    runCatching {
                        setDataSource(target.previewUrl)
                        prepare()
                        start()
                    }.onFailure {
                        feedback = "Could not load preview clip."
                        isPlayingSnippet = false
                    }
                }
                previewPlayer = mp
                delay(durationMs)
                runCatching { mp.stop(); mp.release() }
                if (previewPlayer === mp) previewPlayer = null
                isPlayingSnippet = false
            } else if (target.libraryTrack != null) {
                onPlayLibraryTrack(target.libraryTrack)
                delay(durationMs)
                onStopLibraryPlayback()
                isPlayingSnippet = false
            } else {
                isPlayingSnippet = false
            }
        }
    }

    fun startMode(mode: IzDazzItMode) {
        stopSnippet()
        selectedMode = mode
        roundIndex = 0
        stepIndex = 0
        score = 0
        streak = 0
        totalRounds = 0
        correctRounds = 0
        stepSum = 0
        guessText = ""
        hintLevel = 0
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
                    .map {
                        QuizTrack(
                            title = it.title,
                            artist = it.artist,
                            album = it.album,
                            libraryTrack = it,
                        )
                    }

                IzDazzItMode.MIXED_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    customPlaylists
                        .flatMap { it.trackIds }
                        .mapNotNull { byId[it] }
                        .ifEmpty { localTracks + onlineFallbackTracks }
                        .distinctBy { it.id }
                        .shuffled()
                        .take(25)
                        .map {
                            QuizTrack(
                                title = it.title,
                                artist = it.artist,
                                album = it.album,
                                libraryTrack = it,
                            )
                        }
                }

                IzDazzItMode.ONLINE_PLAYLISTS -> {
                    val byId = (localTracks + onlineFallbackTracks).associateBy { it.id }
                    (customPlaylists.flatMap { it.trackIds }.mapNotNull { byId[it] } + onlineFallbackTracks)
                        .filter { !it.isLocalSource() }
                        .distinctBy { it.id }
                        .shuffled()
                        .take(25)
                        .map {
                            QuizTrack(
                                title = it.title,
                                artist = it.artist,
                                album = it.album,
                                libraryTrack = it,
                            )
                        }
                }

                IzDazzItMode.PUBLIC_DATABASE -> fetchYouTubeQuizTracks(innerTubeSession)
                    .ifEmpty { fetchPublicQuizTracks() }
            }
            pool = resolved
            isLoadingPool = false
            if (resolved.isEmpty()) {
                feedback = when (mode) {
                    IzDazzItMode.LOCAL -> "No local tracks found yet. Scan a folder first."
                    IzDazzItMode.ONLINE_PLAYLISTS -> "No online playlist tracks available."
                    IzDazzItMode.PUBLIC_DATABASE -> "Could not reach public song preview database."
                    IzDazzItMode.MIXED_PLAYLISTS -> "No tracks available in playlists yet."
                }
            }
        }
    }

    fun submitGuess() {
        val target = currentTrack ?: return
        if (revealed) return
        if (isCorrectGuess(guessText, target)) {
            val bonus = (SNIPPET_STEPS_MS.size - stepIndex).coerceAtLeast(1) * 100
            score += bonus
            streak += 1
            totalRounds += 1
            correctRounds += 1
            stepSum += stepIndex
            val nextGrade = computeIzDazzItGrade(correctRounds, totalRounds, stepSum.toFloat() / totalRounds.toFloat())
            if (GRADE_ORDER.indexOf(nextGrade) > GRADE_ORDER.indexOf(bestGrade)) {
                bestGrade = nextGrade
                prefs.edit().putString("best_grade", bestGrade).apply()
            }
            if (streak > bestStreak) {
                bestStreak = streak
                prefs.edit().putInt("best_streak", bestStreak).apply()
            }
            revealed = true
            feedback = "Nailed it! +$bonus pts · Grade $nextGrade"
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        } else {
            if (stepIndex < SNIPPET_STEPS_MS.lastIndex) {
                stepIndex += 1
                feedback = "Not quite — unlocked ${(SNIPPET_STEPS_MS[stepIndex] / 1000f)}s snippet."
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            } else {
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
                guessText = ""
                hintLevel = 0
                revealed = false
                feedback = null
            } else {
                feedback = "Session complete! Final score: $score pts."
            }
            return
        }
        if (stepIndex < SNIPPET_STEPS_MS.lastIndex) {
            stepIndex += 1
            feedback = "Snippet expanded to ${(SNIPPET_STEPS_MS[stepIndex] / 1000f)}s."
        } else {
            streak = 0
            totalRounds += 1
            stepSum += stepIndex
            revealed = true
            feedback = "Skipped — it was \"${target.title}\"."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(900f)
            .background(Color(0xFF060A14))
            .graphicsLayer {
                scaleX = settleScale
                scaleY = settleScale
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Iz Dazz It?",
                        style = HigType.title1.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                    Text(
                        text = selectedMode?.title ?: "Pick your song pool",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                }
                IconButton(
                    onClick = {
                        stopSnippet()
                        onClose()
                    },
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close Iz Dazz It?", tint = Color.White)
                }
            }

            // Grade / Streak strip (fair across different libraries)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Grade: $currentGrade",
                    style = HigType.subheadline.copy(fontWeight = FontWeight.Bold),
                    color = gradeColor(currentGrade),
                )
                Text("Streak: $streak", style = HigType.subheadline, color = Color.White)
                Text(
                    text = "Best: $bestGrade",
                    style = HigType.subheadline.copy(fontWeight = FontWeight.Bold),
                    color = gradeColor(bestGrade),
                )
            }

            if (selectedMode == null) {
                IzDazzItMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                            .higPressable(onClick = { startMode(mode) })
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(mode.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(mode.title, style = HigType.headline, color = Color.White)
                            Text(mode.subtitle, style = HigType.footnote, color = colors.secondaryLabel)
                        }
                    }
                }
            } else if (isLoadingPool) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Loading tracks…", style = HigType.headline, color = colors.secondaryLabel)
                }
            } else if (currentTrack == null) {
                Text(
                    text = feedback ?: "No tracks available for this mode.",
                    style = HigType.body,
                    color = colors.secondaryLabel,
                )
                HigButton(
                    text = "Back to modes",
                    onClick = { selectedMode = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                // Active round progress
                val stepFraction = (stepIndex + 1).toFloat() / SNIPPET_STEPS_MS.size.toFloat()
                HigProgressBar(
                    progress = stepFraction,
                    height = 8.dp,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    fillColor = if (revealed) Color(0xFF4ADE80) else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Round ${roundIndex + 1} / ${pool.size}  ·  Snippet: ${SNIPPET_STEPS_MS[stepIndex] / 1000f}s",
                    style = HigType.caption1,
                    color = colors.secondaryLabel,
                )

                // Reveal card
                AnimatedVisibility(visible = revealed, enter = fadeIn(), exit = fadeOut()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!currentTrack.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = currentTrack.artworkUrl,
                                contentDescription = currentTrack.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)),
                            )
                        } else {
                            StitchTrackArtwork(
                                uri = currentTrack.libraryTrack?.uri,
                                contentDescription = currentTrack.title,
                                maxDimPx = 180,
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentTrack.title,
                                style = HigType.headline,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = currentTrack.artist,
                                style = HigType.subheadline,
                                color = colors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (currentTrack.album.isNotBlank()) {
                                Text(
                                    text = currentTrack.album,
                                    style = HigType.caption1,
                                    color = colors.tertiaryLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Play / Hint controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HigButton(
                        text = if (isPlayingSnippet) "Stop" else "Play ${SNIPPET_STEPS_MS[stepIndex] / 1000f}s",
                        leadingIcon = if (isPlayingSnippet) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                        onClick = {
                            if (isPlayingSnippet) stopSnippet() else playCurrentSnippet(SNIPPET_STEPS_MS[stepIndex])
                        },
                        modifier = Modifier.weight(1f),
                    )
                    HigButton(
                        text = if (hintLevel == 0) "Hint" else "Artist",
                        leadingIcon = Icons.Outlined.Lightbulb,
                        onClick = {
                            hintLevel = (hintLevel + 1).coerceAtMost(2)
                        },
                    )
                }

                if (hintLevel >= 1 && !revealed) {
                    Text(
                        text = if (hintLevel == 1) {
                            "Hint: Artist starts with \"${currentTrack.artist.take(1).uppercase(Locale.US)}\" · ${currentTrack.title.length} chars"
                        } else {
                            "Artist: ${currentTrack.artist}"
                        },
                        style = HigType.footnote,
                        color = Color(0xFFFFD166),
                    )
                }

                OutlinedTextField(
                    value = guessText,
                    onValueChange = { guessText = it },
                    label = { Text("Guess song title") },
                    singleLine = true,
                    enabled = !revealed,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitGuess() }),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HigButton(
                        text = "Guess",
                        onClick = { submitGuess() },
                        enabled = !revealed && guessText.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    )
                    HigButton(
                        text = if (revealed) "Next Song" else "Skip",
                        leadingIcon = Icons.Outlined.SkipNext,
                        onClick = { skipStepOrRound() },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (!feedback.isNullOrBlank()) {
                    Text(
                        text = feedback.orEmpty(),
                        style = HigType.subheadline,
                        color = if (revealed && feedback!!.startsWith("Nailed")) Color(0xFF4ADE80) else colors.secondaryLabel,
                    )
                }

                Spacer(Modifier.height(6.dp))
                HigButton(
                    text = "Switch Mode",
                    onClick = {
                        stopSnippet()
                        selectedMode = null
                        pool = emptyList()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
