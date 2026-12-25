package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AlbumTagOverride
import app.dazzit.player.core.AlbumTagOverridesStore
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.rememberHigColors

/**
 * Clean-room non-destructive manual album-level tag editor sheet.
 * Saves overrides in SharedPreferences without altering source FLAC/DSD files.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AlbumTagEditorSheet(
    albumKey: String,
    initialTitle: String,
    initialArtist: String,
    onSaved: (AlbumTagOverride) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val colors = rememberHigColors()
    val existing = remember(albumKey) { AlbumTagOverridesStore.loadAll(ctx)[albumKey] }
    var title by remember(albumKey) { mutableStateOf(existing?.albumTitle ?: initialTitle) }
    var artist by remember(albumKey) { mutableStateOf(existing?.albumArtist ?: initialArtist) }
    var year by remember(albumKey) { mutableStateOf(existing?.year.orEmpty()) }
    var genre by remember(albumKey) { mutableStateOf(existing?.genre.orEmpty()) }

    HigSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .testTag("album_tag_editor_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Edit Album Tags", style = MaterialTheme.typography.titleMedium, color = colors.label)
            Text(
                "Saves non-destructive overrides without modifying source audio files.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryLabel,
            )
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Album Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text("Album Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = year, onValueChange = { year = it.filter(Char::isDigit).take(4) }, label = { Text("Year") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = genre, onValueChange = { genre = it }, label = { Text("Genre") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                HigButton(
                    text = "Reset",
                    style = HigButtonStyle.Gray,
                    onClick = {
                        AlbumTagOverridesStore.remove(ctx, albumKey)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                HigButton(
                    text = "Save Tags",
                    style = HigButtonStyle.Filled,
                    onClick = {
                        val override = AlbumTagOverride(title, artist, year, genre)
                        AlbumTagOverridesStore.save(ctx, albumKey, override)
                        onSaved(override)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
