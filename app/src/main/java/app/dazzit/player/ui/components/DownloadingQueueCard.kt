package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigProgressTone
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.MonoSmStyle

data class ActiveDownloadItem(
    val id: String,
    val title: String,
    val statusLabel: String = "Downloading",
    val progressPct: Int = 0,
    val artworkUrl: String? = null,
)

/**
 * Shared live download queue read by [DownloadingQueueCard] in Library -> Songs.
 */
object DownloadingQueueBus {
    val items = mutableStateListOf<ActiveDownloadItem>()

    fun upsert(item: ActiveDownloadItem) {
        val idx = items.indexOfFirst { it.id == item.id }
        if (idx >= 0) items[idx] = item else items.add(item)
    }

    fun remove(id: String) {
        items.removeAll { it.id == id }
    }

    fun clearAll() {
        items.clear()
    }
}

/**
 * Dark HIG live Downloading card matching reference design:
 * header with status dot + count + "Cancel all", and per-track progress rows.
 */
@Composable
fun DownloadingQueueCard(
    modifier: Modifier = Modifier,
    items: List<ActiveDownloadItem> = DownloadingQueueBus.items,
    onCancelOne: (String) -> Unit = { DownloadingQueueBus.remove(it) },
    onCancelAll: () -> Unit = { DownloadingQueueBus.clearAll() },
) {
    if (items.isEmpty()) return
    val colors = rememberHigColors()
    val accent = MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.secondaryGroupedBackground)
            .border(1.dp, colors.separator.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("downloading_queue_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Text(
                    text = "DOWNLOADING (${items.size})",
                    style = MonoSmStyle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.label,
                )
            }
            Text(
                text = "Cancel all",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCancelAll)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("downloading_cancel_all"),
            )
        }

        items.forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("downloading_item_${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.tertiaryGroupedBackground),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = colors.secondaryLabel,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                    )
                    HigProgressBar(
                        progress = (item.progressPct.coerceIn(0, 100) / 100f),
                        height = 4.dp,
                        tone = HigProgressTone.Accent,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    )
                }

                Text(
                    text = "${item.progressPct.coerceIn(0, 100)}%",
                    style = MonoSmStyle,
                    color = colors.secondaryLabel,
                )
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Cancel ${item.title}",
                    tint = colors.secondaryLabel,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable { onCancelOne(item.id) }
                        .padding(2.dp),
                )
            }
        }
    }
}
