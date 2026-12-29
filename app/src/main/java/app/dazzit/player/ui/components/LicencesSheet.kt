package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads the bundled open-source and third-party notices off the main thread and
 * shows them as readable, paragraph-split rows inside the shared HIG sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LicencesSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = rememberHigColors()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val paragraphs by produceState<List<String>?>(initialValue = null, context) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("licenses/third-party.txt")
                    .bufferedReader()
                    .use { it.readText() }
            }.getOrDefault("")
                .replace("\r\n", "\n")
                .split(Regex("\\n\\s*\\n"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }
    }
    HigSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        val loaded = paragraphs
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .testTag("licences_sheet"),
            contentPadding = PaddingValues(vertical = HigSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            item(key = "header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    Text(
                        text = "Open-source licences",
                        style = HigType.title2,
                        color = colors.label,
                    )
                    Text(
                        text = "Third-party components included in Dazz It! and their licence texts.",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                }
            }
            if (loaded == null) {
                item(key = "loading") {
                    Text(
                        text = "Loading…",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    )
                }
            } else if (loaded.isEmpty()) {
                item(key = "unavailable") {
                    Text(
                        text = "Licence text unavailable.",
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    )
                }
            } else {
                itemsIndexed(
                    items = loaded,
                    key = { index, _ -> "licence_$index" },
                ) { _, paragraph ->
                    Text(
                        text = paragraph,
                        style = HigType.footnote,
                        color = colors.label,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1),
                    )
                }
            }
        }
    }
}
