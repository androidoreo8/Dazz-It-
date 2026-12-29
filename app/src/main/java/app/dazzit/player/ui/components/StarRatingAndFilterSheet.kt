package app.dazzit.player.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.LibraryFilterQuery
import app.dazzit.player.data.LibrarySavedViewsStore
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.data.filterTracks
import app.dazzit.player.data.starterLibraryViews
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigArmAndConfirmButton
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reports the new value, including zero when the selected star is tapped again. */
@Composable
fun StarRatingRow(
    rating: Int,
    onRatingChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val sound = LocalInterfaceSound.current
    val current = rating.coerceIn(0, 5)
    Row(modifier.horizontalScroll(rememberScrollState())) {
        for (stars in 1..5) {
            // higPressable handles LocalDazzitMotion and Deep Performance Mode.
            Box(
                modifier = Modifier.size(HigSpacing.minTouch)
                    .semantics {
                        contentDescription = if (stars == 1) "Rate 1 star" else "Rate $stars stars"
                        selected = stars == current
                    }
                    .higPressable(role = Role.Button, onClick = {
                        onRatingChange(StarRatingsStore.afterTap(current, stars))
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sound(InterfaceSound.SELECT)
                    }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (stars <= current) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = null,
                    tint = if (stars <= current) colors.accent else colors.secondaryLabel,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryFilterAndSavedViewsSheet(
    tracks: List<LibraryTrack>,
    likedIds: Set<String>,
    onApply: (LibraryFilterQuery) -> Unit,
    onDismissRequest: () -> Unit,
    initialQuery: LibraryFilterQuery = LibraryFilterQuery(),
    unavailableIds: Set<String> = emptySet(),
) {
    val context = LocalContext.current.applicationContext
    val colors = rememberHigColors()
    val inset = LocalDazzitAdaptive.current.horizontalPadding
    val ratings by StarRatingsStore.ratings.collectAsStateWithLifecycle()
    val views by LibrarySavedViewsStore.views.collectAsStateWithLifecycle()
    var query by remember(initialQuery) { mutableStateOf(initialQuery.normalized()) }
    var viewName by remember { mutableStateOf("") }
    var viewsReady by remember { mutableStateOf<Boolean?>(null) }
    var matches by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(context) {
        viewsReady = withContext(Dispatchers.IO) {
            StarRatingsStore.ensureLoaded(context)
            try {
                LibrarySavedViewsStore.ensureLoaded(context)
                true
            } catch (_: IllegalArgumentException) {
                false
            }
        }
    }
    LaunchedEffect(query, tracks, ratings, likedIds, unavailableIds, viewsReady) {
        if (viewsReady == null) return@LaunchedEffect
        matches = null
        val draft = query
        val snapshot = ratings
        matches = withContext(Dispatchers.Default) {
            filterTracks(tracks, draft, snapshot, likedIds, unavailableIds).size
        }
    }

    HigSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = inset, vertical = HigSpacing.x1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Filters", style = HigType.headline, color = colors.label)
                    Text(
                        when (matches) {
                            null -> "Counting…"
                            1 -> "1 track"
                            else -> "$matches tracks"
                        },
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                }
                HigButton("Reset", { query = LibraryFilterQuery() }, style = HigButtonStyle.Plain)
                HigButton("Apply", {
                    onApply(query.normalized())
                    onDismissRequest()
                })
            }
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                contentPadding = PaddingValues(bottom = HigSpacing.x3),
            ) {
                item("suggestions") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = inset),
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    ) {
                        starterLibraryViews.forEach { view ->
                            HigButton(view.name, { query = view.query }, style = HigButtonStyle.Tinted)
                        }
                    }
                }
                item("rating") {
                    HigListSection(header = "Minimum rating") {
                        StarRatingRow(query.minStars, { query = query.copy(minStars = it) },
                            Modifier.align(Alignment.CenterHorizontally))
                        HigToggleRow("Liked", query.onlyLiked, { query = query.copy(onlyLiked = it) })
                        HigToggleRow("Hide unavailable", query.excludeUnavailable,
                            { query = query.copy(excludeUnavailable = it) }, showDivider = false)
                    }
                }
                item("quality") {
                    HigListSection(header = "Audio quality") {
                        HigToggleRow("Lossless", query.onlyLossless, { query = query.copy(onlyLossless = it) })
                        HigToggleRow("Hi-Res", query.onlyHiRes, { query = query.copy(onlyHiRes = it) })
                        HigToggleRow("DSD", query.onlyDsd, { query = query.copy(onlyDsd = it) }, showDivider = false)
                    }
                }
                item("formats") {
                    Column(Modifier.padding(horizontal = inset), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        CodecPicker(query.codecs) { query = query.copy(codecs = it) }
                        FilterField("Minimum sample rate (Hz)", query.minSampleRateHz.takeIf { it > 0 }?.toString().orEmpty(),
                            KeyboardType.Number) { input ->
                            if (input.isEmpty()) query = query.copy(minSampleRateHz = 0)
                            else input.toIntOrNull()?.takeIf { it >= 0 }?.let { query = query.copy(minSampleRateHz = it) }
                        }
                    }
                }
                item("text") {
                    Column(Modifier.padding(horizontal = inset), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        FilterField("Search music", query.textContains) { query = query.copy(textContains = it) }
                        FilterField("Artist", query.artistContains) { query = query.copy(artistContains = it) }
                        FilterField("Album", query.albumContains) { query = query.copy(albumContains = it) }
                        FilterField("Folder", query.folderContains) { query = query.copy(folderContains = it) }
                    }
                }
                item("save") {
                    Column(Modifier.padding(horizontal = inset), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        Text("Saved views", style = HigType.headline, color = colors.label)
                        if (viewsReady == false) {
                            Text("Couldn’t read saved views.", color = colors.systemRed, style = HigType.callout)
                        } else {
                            FilterField("View name", viewName) { viewName = it }
                            HigButton("Save view", {
                                LibrarySavedViewsStore.create(context, viewName, query)
                                viewName = ""
                            }, enabled = viewsReady == true && viewName.isNotBlank(), style = HigButtonStyle.Tinted)
                        }
                    }
                }
                if (views.isNotEmpty()) {
                    item("saved_list") {
                        HigListSection {
                            views.forEachIndexed { index, view ->
                                key(view.id) {
                                    HigListRow(
                                        title = view.name,
                                        onClick = { query = view.query },
                                        showDivider = index < views.lastIndex,
                                        trailing = {
                                            HigArmAndConfirmButton(
                                                idleLabel = "Delete",
                                                armedLabel = "Confirm",
                                                onConfirm = { LibrarySavedViewsStore.delete(context, view.id) },
                                                modifier = Modifier.semantics { contentDescription = "Delete ${view.name}" },
                                                idleContentColor = colors.systemRed,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodecPicker(selectedCodecs: Set<String>, onChange: (Set<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        LocalCodec.entries.forEach { codec ->
            val name = codec.name
            val checked = name in selectedCodecs
            HigButton(
                text = name,
                modifier = Modifier.semantics { selected = checked },
                style = if (checked) HigButtonStyle.Tinted else HigButtonStyle.Gray,
                leadingIcon = if (checked) Icons.Filled.Check else null,
                onClick = { onChange(if (checked) selectedCodecs - name else selectedCodecs + name) },
            )
        }
    }
}

@Composable
private fun FilterField(
    label: String,
    value: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    val colors = rememberHigColors()
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = ContinuousRoundedShape(HigRadius.control),
        textStyle = HigType.callout.copy(color = colors.label),
        label = { Text(label, style = HigType.footnote) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
    )
}
