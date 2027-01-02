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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import app.dazzit.player.data.ownsLayout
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
                "lyrics_translation_on_top", onToggle = vm::setTranslationOnTop)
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

/** Built-in readings work offline. Consent covers only the extra Japanese dictionary. */
@Composable
internal fun RomanizationSwitchRow(
    title: String,
    checked: Boolean,
    tag: String,
    localOnly: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    var pending by rememberSaveable { mutableStateOf(false) }
    SettingsSwitchRow(Icons.Outlined.Translate, title, checked, tag) { enabled ->
        pending = enabled
        onToggle(enabled)
    }
    if (!pending) return
    val state by JapaneseDictionary.state.collectAsState()
    if (state == JapaneseDictionary.State.Checking) return
    if (!JapaneseDictionary.needsDownload(state)) {
        LaunchedEffect(Unit) { pending = false }
        return
    }
    HigSimpleAlertDialog(
        title = if (localOnly) "Japanese readings" else "Download Japanese readings?",
        message = if (localOnly) "Leave Local mode to download the 13 MB kanji dictionary."
            else "Kanji needs a 13 MB dictionary. Korean, Chinese and kana already work offline.",
        confirmLabel = if (localOnly) "OK" else "Download",
        onConfirm = {
            pending = false
            if (!localOnly) JapaneseDictionary.request(userAsked = true)
        },
        onDismissRequest = { pending = false },
        dismissLabel = if (localOnly) null else "Cancel",
    )
}

@Composable
private fun JapaneseDictionaryNote(localOnly: Boolean) {
    val state by JapaneseDictionary.state.collectAsState()
    val gutter = Modifier.padding(horizontal = HigSpacing.x2)
    val message = when (val current = state) {
        JapaneseDictionary.State.Ready, JapaneseDictionary.State.Checking -> return
        is JapaneseDictionary.State.Downloading -> "Downloading Japanese dictionary: ${current.percent}%"
        is JapaneseDictionary.State.Failed -> current.message
        JapaneseDictionary.State.Missing ->
            "Download the 13 MB dictionary to read Japanese kanji."
    }
    Text(
        if (localOnly) "Leave Local mode to download the 13 MB kanji dictionary." else message,
        gutter,
        style = HigType.footnote,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!localOnly && JapaneseDictionary.needsDownload(state)) {
        HigButton("Download", { JapaneseDictionary.request(userAsked = true) }, gutter, style = HigButtonStyle.Gray)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricDisplayButton(
    romanized: Boolean,
    onRomanize: () -> Unit,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
) {
    val vm = LocalAudioTools.current ?: return
    val state by vm.uiState.collectAsState()
    val settings = state.settings
    val target = settings.lyricLanguage
    val translation = LocalLyricTranslation.current
    val localOnly = settings.homeFeedMode == HomeFeedMode.LOCAL
    val active = settings.translateLyrics || romanized
    val colors = MaterialTheme.colorScheme
    var choosing by remember { mutableStateOf(false) }
    var pendingDictionary by rememberSaveable { mutableStateOf(false) }
    val dismiss = {
        choosing = false
        onOpenChange(false)
    }
    Box {
        Box(
            Modifier.size(HigSpacing.minTouch)
                .higPressable(onClick = { choosing = false; onOpenChange(!open) }, role = androidx.compose.ui.semantics.Role.Button)
                .testTag("lyrics_romanize_toggle"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Translate, "Lyrics language and style", Modifier.size(20.dp),
                tint = if (active) colors.primary else colors.onSurface,
            )
        }
        HigPopoverMenu(expanded = open, onDismissRequest = dismiss, alignEnd = false) {
            if (choosing) {
                val languages = remember {
                    TranslateLanguage.getAllLanguages().map { it to Locale.forLanguageTag(it).displayLanguage }
                        .sortedBy { it.second }
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch)
                        .higPressable(onClick = { choosing = false }, role = androidx.compose.ui.semantics.Role.Button)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", Modifier.size(18.dp), tint = colors.onSurface)
                    Text("Translate to", style = HigType.headline, color = colors.onSurface)
                }
                Box(Modifier.fillMaxWidth().height(higHairline()).background(colors.outlineVariant.copy(alpha = 0.4f)))
                languages.forEach { (code, name) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch)
                            .higPressable(onClick = {
                                vm.setLyricTranslation(settings.translateLyrics, code)
                                choosing = false
                            }, role = androidx.compose.ui.semantics.Role.Button)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f), style = HigType.body, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        HigCheckmark(visible = code == target)
                    }
                }
            } else {
                LyricPopoverToggleRow("Romanized lyrics", romanized, "lyrics_romanized") { enabled ->
                    pendingDictionary = enabled
                    onRomanize()
                }
                LyricPopoverToggleRow("Translated lyrics", settings.translateLyrics, "lyrics_translated") { enabled ->
                    vm.setLyricTranslation(enabled, target)
                }
                if (settings.translateLyrics) {
                    LyricPopoverToggleRow("Translation on top", settings.translationOnTop, "lyrics_translation_on_top") { enabled ->
                        vm.setTranslationOnTop(enabled)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch)
                        .higPressable(onClick = { choosing = true }, role = androidx.compose.ui.semantics.Role.Button)
                        .testTag("lyrics_translate_to")
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Translate to", Modifier.weight(1f), style = HigType.body, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Locale.forLanguageTag(target).displayLanguage, style = HigType.subheadline, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                }
                if (settings.autoRomanizeLyrics) {
                    JapaneseDictionaryNote(localOnly = localOnly)
                }
                if (settings.translateLyrics) {
                    translation.status?.let { message ->
                        Text(message, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = HigType.caption1, color = colors.onSurfaceVariant)
                        if (message.contains("retry")) {
                            HigButton("Retry", { translation.retry++ }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = HigButtonStyle.Gray)
                        }
                    }
                    Text(
                        "Automatic translations by Google may contain errors.",
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = HigType.caption1,
                        color = colors.onSurfaceVariant,
                    )
                }
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(higHairline()).background(colors.outlineVariant.copy(alpha = 0.4f)))
                Text("Style", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = HigType.caption1, color = colors.onSurfaceVariant)
                Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    LyricStyleGallery(settings.lyricsWindowStyle, vm::setLyricsWindowStyle, active = !settings.lyricsAnimationStyle.ownsLayout)
                }
            }
        }
    }
    if (pendingDictionary) {
        val dictState by JapaneseDictionary.state.collectAsState()
        if (dictState != JapaneseDictionary.State.Checking) {
            if (!JapaneseDictionary.needsDownload(dictState)) {
                LaunchedEffect(Unit) { pendingDictionary = false }
            } else {
                HigSimpleAlertDialog(
                    title = if (localOnly) "Japanese readings" else "Download Japanese readings?",
                    message = if (localOnly) "Leave Local mode to download the 13 MB kanji dictionary."
                        else "Kanji needs a 13 MB dictionary. Korean, Chinese and kana already work offline.",
                    confirmLabel = if (localOnly) "OK" else "Download",
                    onConfirm = {
                        pendingDictionary = false
                        if (!localOnly) JapaneseDictionary.request(userAsked = true)
                    },
                    onDismissRequest = { pendingDictionary = false },
                    dismissLabel = if (localOnly) null else "Cancel",
                )
            }
        }
    }
}

@Composable
private fun LyricPopoverToggleRow(
    title: String,
    checked: Boolean,
    tag: String,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch)
            .higPressable(onClick = { onToggle(!checked) }, role = androidx.compose.ui.semantics.Role.Switch)
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, Modifier.weight(1f), style = HigType.body, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        HigSwitch(checked = checked, onCheckedChange = onToggle)
    }
}

@Composable
internal fun LyricStyleGallery(
    current: LyricsWindowStyle,
    select: (LyricsWindowStyle) -> Unit,
    tagPrefix: String = "",
    active: Boolean = true,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        LyricsWindowStyle.entries.forEach { style ->
            val chosen = active && current == style
            val shape = ContinuousRoundedShape(HigRadius.menu)
            Box(
                Modifier.defaultMinSize(minHeight = HigSpacing.minTouch)
                    .background(if (chosen) accent.copy(alpha = .15f) else Color.Transparent, shape)
                    .border(1.dp, if (chosen) accent else MaterialTheme.colorScheme.outlineVariant, shape)
                    .semantics { selected = chosen }.higPressable(onClick = { select(style) })
                    .testTag(tagPrefix + "lyrics_window_" + style.name.lowercase(Locale.US))
                    .padding(horizontal = HigSpacing.x2),
                contentAlignment = Alignment.Center,
            ) {
                Text(style.title, style = HigType.subheadline, color = if (chosen) accent else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
    if (active) Text(current.subtitle, style = HigType.footnote, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
