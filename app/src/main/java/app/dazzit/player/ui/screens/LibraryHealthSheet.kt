package app.dazzit.player.ui.screens

import android.Manifest
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import app.dazzit.player.dap.dapScroll
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.hardware.DuplicateGroup
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.LibraryHealthSession
import app.dazzit.player.ui.LibraryHealthState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.TagFix
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigNavigationRow
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSelectRow
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.key

/** Shows what the check found. Nothing changes until "Fix ticked" is pressed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryHealthSheet(vm: DazzitViewModel, actions: @Composable () -> Unit, onDismiss: () -> Unit) {
    val session = vm.libraryHealth
    val state by session.state.collectAsStateWithLifecycle()
    val player by vm.uiState.collectAsStateWithLifecycle()
    val askToEdit = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        session.onPermission(it.resultCode == Activity.RESULT_OK)
    }
    val askForStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), session::onPermission)
    LaunchedEffect(state.permission, state.needsStoragePermission) {
        val sender = state.permission
        if (sender != null) askToEdit.launch(IntentSenderRequest.Builder(sender).build())
        else if (state.needsStoragePermission) askForStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (sender != null || state.needsStoragePermission) session.permissionShown()
    }
    HigSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LibraryHealthList(state, session, online = !player.localOnly, actions = actions)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryHealthList(state: LibraryHealthState, session: LibraryHealthSession, online: Boolean, actions: @Composable () -> Unit) {
    val colors = rememberHigColors()
    val editTags = LocalPlayerExtraActions.current.onEditTags
    val side = Modifier.padding(horizontal = HigSpacing.x2)
    val listState = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxWidth().dapScroll(listState).navigationBarsPadding().testTag("library_health_sheet"),
        state = listState,
        contentPadding = PaddingValues(vertical = HigSpacing.x2),
    ) {
        item(key = "top") {
            Column(side.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                Text("Library health", style = HigType.title2, color = colors.label)
                Text(
                    state.message ?: when {
                        state.scanning -> "Checking your songs…"
                        state.searching -> "Looking online…"
                        state.working -> "Fixing…"
                        state.healthy -> "Everything looks good."
                        state.scanned -> "Only ticked items change. Extra copies leave the library, but their files stay."
                        else -> "Finds extra copies, missing covers and bad tags."
                    },
                    style = HigType.footnote, color = colors.secondaryLabel,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("library_health_message"),
                )
                if (state.busy && state.total > 0) HigProgressBar(state.done.toFloat() / state.total)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    if (state.scanning || state.searching) {
                        HigButton("Stop", session::stop, Modifier.testTag("library_health_stop"), HigButtonStyle.Gray)
                    } else {
                        HigButton(
                            if (state.scanned) "Check again" else "Check library", session::scan,
                            Modifier.testTag("library_health_scan"),
                            if (state.scanned) HigButtonStyle.Tinted else HigButtonStyle.Filled, enabled = !state.busy,
                        )
                    }
                    if (state.canUndo) HigButton(
                        "Undo last fix", session::undo, Modifier.testTag("library_health_undo"), HigButtonStyle.Gray,
                        enabled = !state.busy,
                    )
                }
                if (state.picked.isNotEmpty() && state.scanned) HigButton(
                    "Fix ticked (${state.picked.size})", session::apply,
                    Modifier.fillMaxWidth().testTag("library_health_apply"), size = HigButtonSize.Large, enabled = !state.busy,
                )
            }
        }

        if (!state.busy) item(key = "review") {
            Column(side.fillMaxWidth()) { actions() }
        }
        section("Extra copies", state.duplicates.map { it.key }, state, session)
        items(state.duplicates, key = { it.key }) { group ->
            val keep = group.entries.first { it.track.id == group.recommendedKeepTrackId }
            Pick(group.key, "${keep.track.title} by ${keep.track.artist}", describe(group), state, session)
        }

        section("Missing covers", state.covers.map { it.key }, state, session)
        items(state.covers, key = { it.key }) { fix ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (fix.url != null) RemoteArtworkPreview(
                    fix.url, "Suggested cover for ${fix.track.title}",
                    Modifier.padding(start = HigSpacing.x2).size(44.dp).clip(ContinuousRoundedShape(HigRadius.control)),
                )
                Pick(
                    fix.key, "${fix.track.title} by ${fix.track.artist}",
                    fix.from?.let { "Use the cover from “${it.title}”" } ?: "Use the cover found online",
                    state, session, Modifier.weight(1f),
                )
            }
        }

        section("Bad tags", state.tags.map { it.key }, state, session)
        items(state.tags, key = { it.key }) { fix -> Pick(fix.key, fix.track.title, describe(fix), state, session) }

        val open = (state.coverless + state.unclear).distinctBy { it.id }
        if (open.isNotEmpty()) {
            item(key = "open_title") {
                Row(
                    side.fillMaxWidth().padding(top = HigSpacing.x3, bottom = HigSpacing.half),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Needs a look", style = HigType.headline, color = colors.label, modifier = Modifier.weight(1f))
                    HigButton(
                        "Look online", session::searchOnline, Modifier.testTag("library_health_search"),
                        HigButtonStyle.Tinted, HigButtonSize.Small, enabled = online && !state.busy,
                    )
                }
            }
            items(open, key = { "open:${it.id}" }) { song ->
                HigNavigationRow(
                    song.title, onClick = { editTags(listOf(song)) },
                    subtitle = needs(song, state), modifier = Modifier.testTag("library_health_open_${song.id}"),
                )
            }
        }
    }
}

private fun LazyListScope.section(title: String, keys: List<String>, state: LibraryHealthState, session: LibraryHealthSession) {
    if (keys.isEmpty()) return
    item(key = "title:$title") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2).padding(top = HigSpacing.x3, bottom = HigSpacing.half),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$title (${keys.size})", style = HigType.headline, color = rememberHigColors().label, modifier = Modifier.weight(1f))
            HigButton(
                if (state.picked.containsAll(keys)) "Untick all" else "Tick all", { session.toggleAll(keys) },
                style = HigButtonStyle.Plain, size = HigButtonSize.Small, enabled = !state.busy,
            )
        }
    }
}

@Composable
private fun Pick(
    key: String,
    title: String,
    detail: String,
    state: LibraryHealthState,
    session: LibraryHealthSession,
    modifier: Modifier = Modifier,
) = HigSelectRow(
    title, selected = key in state.picked, onClick = { if (!state.busy) session.toggle(key) }, subtitle = detail,
    modifier = modifier.testTag("library_health_$key"),
)

private fun describe(group: DuplicateGroup): String {
    val (keep, drop) = group.entries.partition { it.track.id == group.recommendedKeepTrackId }
    return "Keep ${keep.first().codecLabel}\nRemove " + drop.joinToString("\nRemove ") { "${it.codecLabel} (${it.fileLabel})" }
}

private fun describe(fix: TagFix): String = fix.after.entries.joinToString("\n") { (field, value) ->
    "${field.label}: ${fix.before[field].orEmpty().ifBlank { "empty" }} → $value"
}

private fun needs(song: LibraryTrack, state: LibraryHealthState): String = listOfNotNull(
    "No cover".takeIf { state.coverless.any { it.id == song.id } },
    "Unclear tags".takeIf { state.unclear.any { it.id == song.id } },
).joinToString(", ")
