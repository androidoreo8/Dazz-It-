package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.dazzit.player.core.SongVersion
import app.dazzit.player.core.SongVersions
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.screens.LocalAudioTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Which recording this is, why the app thinks so, and the other recordings you own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SongVersionSheet(track: LibraryTrack, library: List<LibraryTrack>, onDismiss: () -> Unit) {
    val vm = LocalAudioTools.current
    val version = remember(track) { SongVersions.describe(track) }
    val others by produceState(emptyList<Pair<LibraryTrack, SongVersion>>(), track, library) {
        value = withContext(Dispatchers.Default) { SongVersions.others(track, library) }
    }
    HigSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(HigSpacing.x2).testTag("song_version_sheet"),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Text(version.label, style = HigType.title2)
            version.kinds.forEach { Text(it.meaning, style = HigType.body) }
            HigListSection(header = "Why") {
                version.reasons.forEachIndexed { index, reason ->
                    HigListRow(reason, showDivider = index < version.reasons.lastIndex)
                }
            }
            if (others.isNotEmpty()) HigListSection(header = "Also in your library") {
                others.forEach { (song, kind) ->
                    HigListRow(
                        kind.label,
                        subtitle = listOf(song.album, songLength(song.durationMs)).filter { it.isNotBlank() }.joinToString(" · "),
                        onClick = vm?.let { player ->
                            {
                                player.selectTrackAndPlay(song)
                                onDismiss()
                            }
                        },
                    )
                }
            }
            Text(
                "Based on names, not on the sound.",
                style = HigType.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun songLength(ms: Long): String =
    if (ms <= 0L) "" else String.format(Locale.US, "%d:%02d", ms / 60_000L, ms / 1_000L % 60L)
