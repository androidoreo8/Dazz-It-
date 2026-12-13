package app.dazzit.player

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch

@Composable
internal fun JRiverDpadLibraryStage(
    items: List<LibraryBrowserItem>,
    activeTrackId: String?,
    onActivate: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout("DAP D-PAD") }
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("TITLE / ARTIST", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1.8f))
            Text("CODEC", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(0.7f))
            Text("FORMAT", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(0.9f), textAlign = TextAlign.End)
        }

        val state = androidx.compose.foundation.lazy.rememberLazyListState()
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        Row(Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(
            state = state,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(items, key = { it.id }) { item ->
                val isActive = item.id == activeTrackId
                var isFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                        .focusable()
                        .background(
                            when {
                                isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                isActive -> MaterialTheme.colorScheme.surfaceContainerHigh
                                else -> MaterialTheme.colorScheme.surface
                            },
                        )
                        .then(
                            if (isFocused || isActive) {
                                Modifier.border(
                                    width = if (isFocused) 1.5.dp else 0.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else Modifier,
                        )
                        .clickable { onActivate(item) }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("jriver_row_${item.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1.8f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = item.codecLabel,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(0.7f),
                    )
                    Text(
                        text = item.bitrateLabel,
                        style = MonoMdStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.9f),
                    )
                }
            }
        }
        VerticalAzRail(items,state.firstVisibleItemIndex,{ index ->
            scope.launch {state.scrollToItem(index)}
        },onToggleSort)
        }
    }
}
