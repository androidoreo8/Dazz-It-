package app.dazzit.player.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.R
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.hardware.JapaneseDictionary
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.screens.LocalAudioTools
import app.dazzit.player.ui.screens.SettingsGroup
import app.dazzit.player.ui.screens.SettingsNavRow
import app.dazzit.player.ui.screens.SettingsSwitchRow
import app.dazzit.player.ui.theme.AppleEntranceEase
import app.dazzit.player.ui.theme.DazzitMotionConfig
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await

internal class LyricTranslation {
    val lines = mutableStateMapOf<String, String>()
    var status by mutableStateOf<String?>(null)
    var retry by mutableIntStateOf(0)
}

internal val LocalLyricTranslation = compositionLocalOf { LyricTranslation() }

internal val LocalTranslationOnTop = compositionLocalOf { false }

/**
 * How the mini lyrics move to the next line: the old line drifts up a little as it disappears, and only then
 * does the new one fade in from just below. The two are never on screen together.
 */
internal fun miniLyricChange(motion: DazzitMotionConfig, travelPx: Int): ContentTransform {
    if (!motion.enabled) return ContentTransform(fadeIn(snap()), fadeOut(snap()), sizeTransform = null)
    val leave = motion.duration(100)
    return ContentTransform(
        targetContentEnter = fadeIn(tween(motion.duration(190), delayMillis = leave, easing = LinearOutSlowInEasing)) +
            slideInVertically(tween(motion.duration(280), delayMillis = leave, easing = AppleEntranceEase)) { travelPx },
        initialContentExit = fadeOut(tween(leave, easing = FastOutLinearInEasing)) +
            slideOutVertically(tween(leave, easing = FastOutLinearInEasing)) { -travelPx },
        sizeTransform = SizeTransform(clip = false) { _, _ -> tween(motion.duration(280), easing = AppleEntranceEase) },
    )
}

/** The large text and the smaller one under it. A [translated] line leads, and the usual lead moves under it. */
internal fun lyricPair(
    original: String,
    romanized: String?,
    swap: Boolean,
    translated: String? = null,
): Pair<String, String?> {
    val reading = romanized?.takeUnless { it.isBlank() || it == original }
    if (!translated.isNullOrBlank()) return translated to (reading?.takeIf { swap } ?: original)
    return if (swap && reading != null) reading to original else original to reading
}

@Composable
internal fun lyricLines(original: String, romanized: String?, swap: Boolean): Pair<String, String?> {
    val translated = if (LocalTranslationOnTop.current) LocalLyricTranslation.current.lines[original] else null
    return lyricPair(original, romanized, swap, translated)
}

internal fun translationInputs(lines: List<String>): List<String> =
    lines.distinct().filter { text -> text.length <= 2000 && text.any(Char::isLetter) }

@Composable
internal fun rememberLyricTranslation(lyrics: TrackLyrics?, enabled: Boolean, target: String): LyricTranslation {
    val result = remember(lyrics, enabled, target) { LyricTranslation() }
    LaunchedEffect(result, result.retry) {
        if (!enabled || lyrics == null) return@LaunchedEffect
        val texts = translationInputs(lyrics.lines.map { it.text })
        if (texts.isEmpty()) return@LaunchedEffect
        try {
            result.status = "Detecting language..."
            val tag = LanguageIdentification.getClient().use {
                it.identifyLanguage(texts.take(24).joinToString(" ").take(1000)).await()
            }
            val source = TranslateLanguage.fromLanguageTag(tag)
            if (source == null || source == target) {
                result.status = if (source == null) "Language not recognized." else "Already in this language."
                return@LaunchedEffect
            }
            val options = TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
            Translation.getClient(options).use { client ->
                result.status = "Preparing language models over Wi-Fi..."
                client.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build()).await()
                result.status = "Translating on device..."
                for (text in texts) {
                    ensureActive()
                    val translated = client.translate(text).await().trim()
                    if (translated.isNotEmpty() && !translated.equals(text.trim(), ignoreCase = true)) {
                        result.lines[text] = translated
                    }
                }
                result.status = if (result.lines.isEmpty()) "No translated lines available." else "Translated on device"
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            result.status = "Translation unavailable. Check Wi-Fi and retry."
        }
    }
    return result
}

@Composable
internal fun LyricMeaning(
    original: String,
    scale: Float = 1f,
    align: TextAlign = TextAlign.Center,
    ink: Color = Color.White,
    compact: Boolean = false,
    attribution: Boolean = true,
) {
    val translation = LocalLyricTranslation.current.lines[original] ?: return
    val size = if (compact) 12f else 16f * scale
    // With the translation on top it is already the large line, so only Google's credit is left to show.
    if (!LocalTranslationOnTop.current) Text(
        translation, modifier = Modifier.fillMaxWidth(),
        style = HigType.body.copy(fontSize = size.sp, lineHeight = (size * 1.35f).sp),
        textAlign = align, color = ink.copy(alpha = 0.87f),
        maxLines = if (compact) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
    )
    if (attribution) {
        Image(
            painterResource(R.drawable.lyrics_translate_badge), "Powered by Google Translate",
            modifier = Modifier.background(Color(0xFF202126), CircleShape)
                .padding(horizontal = HigSpacing.x1, vertical = HigSpacing.half).height(14.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricLanguageSettings(before: @Composable () -> Unit = {}, after: @Composable () -> Unit = {}) {
    val vm = LocalAudioTools.current
    if (vm == null) {
        SettingsGroup(null) {
            before()
            after()
        }
        return
    }
    val state by vm.uiState.collectAsState()
    val settings = state.settings
    val target = settings.lyricLanguage
    val translation = LocalLyricTranslation.current
    var choosing by remember { mutableStateOf(false) }
    SettingsGroup(null) {
        before()
        SettingsSwitchRow(Icons.Outlined.Translate, "Translated lyrics", settings.translateLyrics, "lyrics_translated") {
            vm.setLyricTranslation(it, target)
        }
        if (settings.translateLyrics) {
            SettingsSwitchRow(Icons.Outlined.VerticalAlignTop, "Translation on top", settings.translationOnTop,
                "lyrics_translation_on_top", vm::setTranslationOnTop)
        }
        SettingsNavRow(Icons.Outlined.Language, "Translate to", Locale.forLanguageTag(target).displayLanguage,
            { choosing = true }, "lyrics_translate_to")
        after()
    }
    if (settings.autoRomanizeLyrics) {
        JapaneseDictionaryNote(localOnly = settings.homeFeedMode == HomeFeedMode.LOCAL)
    }
    Text(
        "Lyrics stay on device. Google ML Kit downloads models over Wi-Fi and may send usage and diagnostic data.",
        Modifier.padding(horizontal = HigSpacing.x2), style = HigType.footnote,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (settings.translateLyrics) {
        translation.status?.let { message ->
            Text(message, Modifier.padding(horizontal = HigSpacing.x2), style = HigType.footnote)
            if (message.contains("retry")) HigButton("Retry", { translation.retry++ }, Modifier.padding(horizontal = HigSpacing.x2), style = HigButtonStyle.Gray)
        }
        Text(
            "Automatic translations by Google may contain errors.",
            Modifier.padding(horizontal = HigSpacing.x2), style = HigType.footnote,
        )
    }
    if (choosing) HigSheet(onDismissRequest = { choosing = false }) {
        val languages = remember {
            TranslateLanguage.getAllLanguages().map { it to Locale.forLanguageTag(it).displayLanguage }
                .sortedBy { it.second }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(HigSpacing.x2)) {
            Text("Translate to", style = HigType.title2)
            languages.forEach { (code, name) ->
                HigListRow(name, trailing = { HigCheckmark(visible = code == target) }, onClick = {
                    vm.setLyricTranslation(settings.translateLyrics, code)
                    choosing = false
                })
            }
        }
    }
}

/** True once Japanese lines can be romanized in full. Use it as a key to redo them. */
@Composable
internal fun rememberJapaneseDictionaryReady(): Boolean {
    val state by JapaneseDictionary.state.collectAsState()
    return state == JapaneseDictionary.State.Ready
}

@Composable
private fun JapaneseDictionaryNote(localOnly: Boolean) {
    val state by JapaneseDictionary.state.collectAsState()
    val gutter = Modifier.padding(horizontal = HigSpacing.x2)
    val message = when (val current = state) {
        JapaneseDictionary.State.Ready -> return
        is JapaneseDictionary.State.Downloading -> "Downloading Japanese dictionary: ${current.percent}%"
        is JapaneseDictionary.State.Failed -> current.message
        JapaneseDictionary.State.Missing ->
            "Japanese romanization needs a 13 MB download. It starts by itself on unmetered Wi-Fi."
    }
    Text(
        if (localOnly) "Japanese romanization needs a download. Leave Local mode to get it." else message,
        gutter,
        style = HigType.footnote,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!localOnly && state !is JapaneseDictionary.State.Downloading) {
        HigButton("Download", { JapaneseDictionary.request(userAsked = true) }, gutter, style = HigButtonStyle.Gray)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricDisplayButton(
    romanized: Boolean,
    onRomanize: () -> Unit,
    buttonSize: androidx.compose.ui.unit.Dp = HigSpacing.x6,
) {
    val vm = LocalAudioTools.current ?: return
    val state by vm.uiState.collectAsState()
    val settings = state.settings
    var open by remember { mutableStateOf(false) }
    val active = settings.translateLyrics || romanized
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(buttonSize).background(if (active) colors.primary else colors.surfaceContainerHigh, CircleShape)
        .higPressable(onClick = { open = true }).testTag("lyrics_romanize_toggle"),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Translate, "Lyrics language and style", tint = if (active) colors.onPrimary else colors.onSurface)
    }
    if (open) HigSheet(onDismissRequest = { open = false }) {
        val gutter = Modifier.padding(horizontal = HigSpacing.x2)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = HigSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
            Text("Lyrics", gutter, style = HigType.title2)
            // The rows bring their own side space, which lines them up with the headings.
            LyricLanguageSettings(before = {
                SettingsSwitchRow(Icons.Outlined.Translate, "Romanized lyrics", romanized, "lyrics_romanized") { onRomanize() }
            })
            Text("Style", gutter, style = HigType.headline)
            Column(gutter, verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                LyricStyleGallery(settings.lyricsWindowStyle, vm::setLyricsWindowStyle)
            }
        }
    }
}

@Composable
internal fun LyricStyleGallery(
    current: LyricsWindowStyle,
    select: (LyricsWindowStyle) -> Unit,
    tagPrefix: String = "",
) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = ContinuousRoundedShape(HigRadius.menu)
    val scroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(scroll.maxValue) {
        if (scroll.maxValue != Int.MAX_VALUE) {
            scroll.scrollTo(with(density) { (152.dp * current.ordinal).roundToPx() })
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        LyricsWindowStyle.entries.forEach { style ->
            val chosen = current == style
            val paper = style == LyricsWindowStyle.PAPER
            val ink = if (paper) Color(0xFF392317) else Color.White
            val backdrop = when (style) {
                LyricsWindowStyle.PAPER -> Color(0xFFF6EBD7)
                LyricsWindowStyle.NOCTURNE -> Color(0xFF423776)
                LyricsWindowStyle.SPOTIFY -> Color(0xFF176452)
                LyricsWindowStyle.YOUTUBE_MUSIC -> Color(0xFF242731)
                LyricsWindowStyle.KARAOKE_STAGE -> Color(0xFF552455)
                LyricsWindowStyle.CINEMA -> Color(0xFF342F2B)
                LyricsWindowStyle.MINIMAL_SINGLE_LINE -> Color(0xFF181A20)
                else -> Color(0xFF74394B)
            }
            Column(
                Modifier.width(144.dp).semantics { selected = chosen }
                    .higPressable(onClick = { select(style) })
                    .testTag(tagPrefix + "lyrics_window_" + style.name.lowercase(Locale.US)),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Box(Modifier.fillMaxWidth().height(96.dp).clip(shape)
                    .background(Brush.verticalGradient(listOf(backdrop, if (paper) Color(0xFFE9D8BF) else Color(0xFF10111A))))
                    .border(if (chosen) 2.dp else 1.dp, if (chosen) accent else ink.copy(alpha = 0.16f), shape)
                    .padding(HigSpacing.x2)) {
                    val centered = style in listOf(LyricsWindowStyle.KARAOKE_STAGE, LyricsWindowStyle.NOCTURNE,
                        LyricsWindowStyle.CINEMA, LyricsWindowStyle.MINIMAL_SINGLE_LINE)
                    val split = style == LyricsWindowStyle.APPLE_MUSIC_SIDE_BY_SIDE
                    if (split) Box(Modifier.align(Alignment.CenterStart).size(HigSpacing.x5)
                        .background(ink.copy(alpha = 0.25f), ContinuousRoundedShape(HigRadius.control)))
                    Column(Modifier.align(if (style == LyricsWindowStyle.CINEMA) Alignment.BottomCenter else Alignment.Center)
                        .fillMaxWidth().padding(start = if (split) HigSpacing.x6 else 0.dp),
                        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        val single = style == LyricsWindowStyle.MINIMAL_SINGLE_LINE || style == LyricsWindowStyle.CINEMA
                        if (!single) Box(Modifier.fillMaxWidth(0.55f).height(4.dp).background(ink.copy(alpha = 0.38f), CircleShape))
                        Box(Modifier.fillMaxWidth(0.89f).height(if (paper) 5.dp else 8.dp)
                            .background(if (style == LyricsWindowStyle.KARAOKE_STAGE) Color(0xFFFFD54F) else ink, CircleShape))
                        if (!single) Box(Modifier.fillMaxWidth(0.72f).height(4.dp).background(ink.copy(alpha = 0.48f), CircleShape))
                    }
                }
                Text(style.title, style = HigType.subheadline, color = if (chosen) accent else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
    Text(current.subtitle, style = HigType.footnote, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
