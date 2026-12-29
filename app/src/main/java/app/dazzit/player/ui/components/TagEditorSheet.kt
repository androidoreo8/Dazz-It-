package app.dazzit.player.ui.components

import android.Manifest
import android.app.Activity
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.core.FileNaming
import app.dazzit.player.core.TagField
import app.dazzit.player.ui.TagEditorSession
import app.dazzit.player.ui.TagEditorState
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.screens.RemoteArtworkPreview

/** One editor for a song, a selection or an album. Everything here is written into the files. */
@Composable
internal fun TagEditorHost(session: TagEditorSession, online: Boolean) {
    val state by session.state.collectAsStateWithLifecycle()
    val askToEdit = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        session.onPermission(it.resultCode == Activity.RESULT_OK)
    }
    val askForStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), session::onPermission)
    val now = state ?: return
    LaunchedEffect(now.permission, now.needsStoragePermission) {
        val sender = now.permission
        if (sender != null) {
            askToEdit.launch(IntentSenderRequest.Builder(sender).build())
        } else if (now.needsStoragePermission) {
            askForStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (sender != null || now.needsStoragePermission) session.permissionShown()
    }
    if (!now.hidden) TagEditorSheet(now, session, online)
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TagEditorSheet(state: TagEditorState, session: TagEditorSession, online: Boolean) {
    val colors = rememberHigColors()
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) session.pickCover(uri)
    }
    val exportOriginal = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        if (it != null) session.exportOriginal(it)
    }
    val editable = !state.loading && !state.saving && state.recoveryPath == null
    HigSheet(onDismissRequest = session::close) {
        val tagScroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxWidth()
                .dapScroll(tagScroll)
                .verticalScroll(tagScroll)
                .imePadding()
                .navigationBarsPadding()
                .padding(bottom = HigSpacing.x3)
                .testTag("tag_editor_sheet"),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2 + HigSpacing.half),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
            ) {
                CoverPreview(state, online)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                    Text(
                        if (state.single) "Edit tags" else "Edit ${state.tracks.size} songs",
                        style = HigType.title3, color = colors.label,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.half),
                    ) {
                        HigButton(
                            "Cover",
                            { pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            Modifier.testTag("tag_editor_cover"), HigButtonStyle.Tinted, enabled = editable,
                        )
                        HigButton(
                            if (state.searching) "Searching…" else "Find online", session::search,
                            Modifier.testTag("tag_editor_search"), HigButtonStyle.Tinted,
                            enabled = editable && online && !state.searching,
                        )
                    }
                }
            }

            if (online && editable) state.matches?.let { Matches(state, session) }

            HigListSection(footer = if (state.single) null else "“Mixed” fields stay as they are unless you type something.") {
                val single = listOf(TagField.TITLE, TagField.ARTIST, TagField.ALBUM, TagField.ALBUM_ARTIST, TagField.GENRE)
                single.filter { state.single || !it.perSong }.forEachIndexed { at, field ->
                    if (at > 0) Line()
                    TagRow(field, state, session, editable)
                }
                Line()
                TagRow(TagField.YEAR, state, session, editable)
                Line()
                NumberRow(
                    if (state.single) TagField.TRACK else null, TagField.TRACK_TOTAL,
                    if (state.single) "Track" else "Track count", state, session, editable,
                )
                Line()
                NumberRow(TagField.DISC, TagField.DISC_TOTAL, "Disc", state, session, editable)
                Line()
                val readable = TagField.COMMENT in state.original
                TagRow(
                    TagField.COMMENT, state, session, editable && readable,
                    hint = if (!state.loading && !readable) "Unavailable" else "",
                )
            }

            if (state.canRename) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    Text("File name", style = HigType.footnote, color = colors.secondaryLabel)
                    HigSegmentedControl(
                        options = FileNaming.entries.map { it.label },
                        selectedIndex = state.naming.ordinal,
                        onSelect = { session.setNaming(FileNaming.entries[it]) },
                        modifier = Modifier.fillMaxWidth().testTag("tag_editor_naming"),
                    )
                }
            }

            state.recoveryPath?.let { path ->
                HigButton("Export original", { exportOriginal.launch(java.io.File(path).name) },
                    Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2))
            }
            state.message?.let {
                Text(
                    it, style = HigType.footnote, color = colors.systemRed,
                    modifier = Modifier.padding(horizontal = HigSpacing.x2 + HigSpacing.half).testTag("tag_editor_message"),
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                HigButton("Cancel", session::close, Modifier.weight(1f), HigButtonStyle.Gray)
                HigButton(
                    text = when {
                        state.saving && state.total > 1 -> "Saving ${state.done} of ${state.total}"
                        state.saving -> "Saving…"
                        else -> "Save"
                    },
                    onClick = session::save,
                    modifier = Modifier.weight(1f).testTag("tag_editor_save"),
                    enabled = editable && state.hasChanges,
                )
            }
        }
    }
}

@Composable
private fun CoverPreview(state: TagEditorState, online: Boolean) {
    val shape = remember { ContinuousRoundedShape(HigRadius.control) }
    val modifier = Modifier.size(84.dp).clip(shape).background(rememberHigColors().fill)
    var picked by remember(state.cover) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(state.cover) {
        val bytes = state.cover
        picked = if (bytes == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    val longest = maxOf(opts.outWidth, opts.outHeight)
                    var sample = 1
                    if (longest > 0) {
                        while (longest / (sample * 2) >= 320) sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    val currentPicked = picked
    when {
        currentPicked != null -> Image(currentPicked, "New cover", modifier, contentScale = ContentScale.Crop)
        online && state.coverUrl != null -> RemoteArtworkPreview(state.coverUrl, "New cover", modifier, maxDimPx = 320)
        else -> StitchTrackArtwork(
            uri = state.tracks.first().uri, contentDescription = "Current cover", modifier = modifier, maxDimPx = 280,
        )
    }
}

@Composable
private fun Matches(state: TagEditorState, session: TagEditorSession) {
    val colors = rememberHigColors()
    val matches = state.matches.orEmpty()
    HigListSection(header = if (matches.isEmpty()) null else "Matches") {
        if (matches.isEmpty()) {
            Text("No matches found", style = HigType.body, color = colors.secondaryLabel, modifier = Modifier.padding(HigSpacing.x2))
        }
        matches.forEachIndexed { at, match ->
            if (at > 0) Line()
            Row(
                Modifier.fillMaxWidth()
                    .higPressable(onClick = { session.use(match) }, pressedScale = 0.99f)
                    .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)
                    .testTag("tag_editor_match_$at"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1 + HigSpacing.half),
            ) {
                RemoteArtworkPreview(match.artworkUrl, match.album, Modifier.size(44.dp).clip(ContinuousRoundedShape(6.dp)), maxDimPx = 192)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (state.single) match.title else match.album, style = HigType.body, color = colors.label,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (state.single) "${match.artist} · ${match.album}" else match.artist, style = HigType.footnote,
                        color = colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(match.sourceProvider, style = HigType.caption2, color = colors.secondaryLabel)
            }
        }
    }
}

@Composable
private fun Line() {
    Spacer(
        Modifier.fillMaxWidth().padding(start = HigSpacing.x2).height(higHairline()).background(rememberHigColors().separator),
    )
}

@Composable
private fun TagRow(field: TagField, state: TagEditorState, session: TagEditorSession, enabled: Boolean, hint: String = "") {
    Row(
        Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch).padding(horizontal = HigSpacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(field.label, style = HigType.body, color = rememberHigColors().label, modifier = Modifier.width(108.dp))
        TagInput(field, field.label, state, session, enabled, hint, Modifier.weight(1f))
    }
}

@Composable
private fun NumberRow(
    number: TagField?, total: TagField, label: String, state: TagEditorState, session: TagEditorSession, enabled: Boolean,
) {
    val colors = rememberHigColors()
    Row(
        Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch).padding(horizontal = HigSpacing.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = HigType.body, color = colors.label, modifier = Modifier.width(108.dp))
        if (number != null) {
            TagInput(number, label, state, session, enabled, "", Modifier.width(72.dp))
            Text("of", style = HigType.body, color = colors.secondaryLabel, modifier = Modifier.padding(end = HigSpacing.x2))
        }
        TagInput(total, "$label total", state, session, enabled, "", Modifier.weight(1f))
    }
}

@Composable
private fun TagInput(
    field: TagField, name: String, state: TagEditorState, session: TagEditorSession, enabled: Boolean, hint: String, modifier: Modifier,
) {
    val colors = rememberHigColors()
    val value = state.typed[field].orEmpty()
    val placeholder = if (state.original[field]?.mixed == true) "Mixed" else hint
    BasicTextField(
        value = value,
        onValueChange = { session.type(field, it) },
        enabled = enabled,
        singleLine = field != TagField.COMMENT,
        maxLines = 4,
        textStyle = HigType.body.copy(color = colors.label),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(
            capitalization = if (field.number) KeyboardCapitalization.None else KeyboardCapitalization.Words,
            keyboardType = if (field.number || field == TagField.YEAR) KeyboardType.Number else KeyboardType.Text,
            imeAction = if (field == TagField.COMMENT) ImeAction.Default else ImeAction.Next,
        ),
        modifier = modifier.semantics { contentDescription = name }.testTag("tag_editor_${field.name.lowercase()}"),
        decorationBox = { inner ->
            Box(Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, style = HigType.body, color = colors.secondaryLabel)
                inner()
            }
        },
    )
}
