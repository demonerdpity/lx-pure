package com.lxpure.music.ui.karaoke

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lxpure.music.core.karaoke.KaraokePlaylistItem
import com.lxpure.music.core.karaoke.KaraokeQueueItemStatus
import com.lxpure.music.core.karaoke.KaraokeQueueProgress
import com.lxpure.music.ui.components.AlbumArtwork
import com.lxpure.music.ui.components.GlassCard
import com.lxpure.music.ui.theme.LocalLxColors
import kotlin.math.roundToInt

@Composable
fun MobileKaraokePlaylistScreen(
    items: List<KaraokePlaylistItem>,
    statuses: Map<String, KaraokeQueueProgress>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onStartKaraoke: (KaraokePlaylistItem) -> Unit,
    onRemove: (KaraokePlaylistItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val lxColors = LocalLxColors.current
    val readyCount = items.count { item ->
        val status = statuses[item.songKey]?.status
        status == KaraokeQueueItemStatus.READY_LOCAL ||
            status == KaraokeQueueItemStatus.READY_CLOUD ||
            (status == null && item.stemReady)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = lxColors.textPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "卡拉OK 歌单",
                    style = MaterialTheme.typography.titleLarge,
                    color = lxColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "共 ${items.size} 首 · $readyCount 首已就绪",
                    style = MaterialTheme.typography.bodyMedium,
                    color = lxColors.textSecondary
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "刷新并重新排队",
                    tint = lxColors.accent
                )
            }
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "歌单里还没有歌曲",
                        style = MaterialTheme.typography.titleMedium,
                        color = lxColors.textPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "在歌曲菜单中点击「加入卡拉OK歌单」，后台会自动排队解析，随时开唱",
                        style = MaterialTheme.typography.bodyMedium,
                        color = lxColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.songKey }) { item ->
                    KaraokePlaylistRow(
                        item = item,
                        progress = statuses[item.songKey],
                        onStartKaraoke = { onStartKaraoke(item) },
                        onRemove = { onRemove(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun KaraokePlaylistRow(
    item: KaraokePlaylistItem,
    progress: KaraokeQueueProgress?,
    onStartKaraoke: () -> Unit,
    onRemove: () -> Unit
) {
    val lxColors = LocalLxColors.current
    val status = progress?.status
        ?: if (item.stemReady) KaraokeQueueItemStatus.READY_CLOUD else KaraokeQueueItemStatus.PENDING

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        cornerRadius = 18.dp,
        onClick = onStartKaraoke
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlbumArtwork(
                url = item.coverUrl.ifBlank { null },
                contentDescription = item.title,
                size = 52.dp,
                cornerRadius = 12.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = lxColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = lxColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                KaraokeStatusBadge(status = status, progress = progress)
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = onStartKaraoke,
                shape = RoundedCornerShape(50),
                color = lxColors.accentSoft
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = lxColors.accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "开唱",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = lxColors.accent
                    )
                }
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "移出卡拉OK歌单",
                    tint = lxColors.textTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun KaraokeStatusBadge(
    status: KaraokeQueueItemStatus,
    progress: KaraokeQueueProgress?
) {
    val lxColors = LocalLxColors.current
    val detail = progress?.detail.orEmpty()
    val (label, color) = when (status) {
        KaraokeQueueItemStatus.READY_LOCAL -> "✅ 已就绪" to lxColors.success
        KaraokeQueueItemStatus.READY_CLOUD -> "☁️ 云端已就绪" to lxColors.accent
        KaraokeQueueItemStatus.PREPARING -> {
            val percent = ((progress?.progress ?: 0f).coerceIn(0f, 1f) * 100f).roundToInt()
            "解析中 $percent%" to Color(0xFF38BDF8)
        }
        KaraokeQueueItemStatus.QUEUED,
        KaraokeQueueItemStatus.PENDING -> "排队中" to lxColors.textSecondary
        KaraokeQueueItemStatus.FAILED -> "失败" to lxColors.danger
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (status == KaraokeQueueItemStatus.FAILED && detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = lxColors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (status == KaraokeQueueItemStatus.PREPARING) {
            Spacer(Modifier.height(5.dp))
            LinearProgressIndicator(
                progress = { (progress?.progress ?: 0f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(50)),
                color = Color(0xFF38BDF8),
                trackColor = lxColors.hairline
            )
        }
    }
}
