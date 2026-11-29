package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.model.Song
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「我的音乐」（0.10.3 · 版式对齐官网首页的手表示意图）。
 *
 * ★ 为什么改成这样：
 *   官网里那张手表示意图（浅灰圆角行 + 浅蓝封面块 + 主标题/次标题 + 右对齐时长）
 *   被用户明确认可「做得非常好」，而 App 里原来的 `SuperArrow` 列表显得寡淡。
 *   现在把官网那套视觉语言 1:1 搬到 Compose 里，让 App 与官网是同一个设计。
 *
 * 版式要点（与官网 CSS 对应）：
 *   - 行背景用 `background` 色（浅灰），不是纯白 —— 官网 `.scr-card { background: var(--bg) }`
 *   - 行圆角 11dp、内边距 8×9dp、行间距 6dp
 *   - 封面 26dp 圆角方块、浅蓝底、蓝色音符图标
 *   - 标题 11.5sp 半粗、副标题 9.5sp 灰、时长 10sp 灰
 *   - 列表整体包在一个白色 Card 里（官网 `.watch-screen` 是白底）
 */
@Composable
fun LibraryScreen(
    songs: List<Song>,
    favoriteIds: Set<String>,
    favoriteOnly: Boolean,
    currentPath: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    onSongClick: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onDelete: (Song) -> Unit,
    onToggleFavoriteOnly: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        SmallTopAppBar(
            title = "我的音乐",
            navigationIcon = {
                IconButton(onClick = onOpenPlayer) {
                    Icon(
                        painterResource(R.drawable.ic_play),
                        contentDescription = "正在播放",
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            },
            actions = {
                IconButton(onClick = onToggleFavoriteOnly) {
                    Icon(
                        painterResource(R.drawable.ic_star),
                        contentDescription = "只看收藏",
                        modifier = Modifier.size(18.dp),
                        tint = if (favoriteOnly) c.primary else c.onBackgroundVariant
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        painterResource(R.drawable.ic_settings),
                        contentDescription = "设置",
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        if (songs.isEmpty() && query.isEmpty() && !favoriteOnly) {
            EmptyState(
                text = "没有找到音乐文件",
                modifier = Modifier.fillMaxSize()
            )
            return@Column
        }

        // 快捷操作（官网 Hero 的两个主按钮在手表上的对应物）
        Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            SuperArrow(
                title = "播放全部",
                summary = "从第一首开始顺序播放",
                onClick = onPlayAll,
                startAction = {
                    Icon(
                        painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = c.primary
                    )
                    Spacer(Modifier.width(10.dp))
                }
            )
            SuperArrow(
                title = "随机播放",
                summary = "切换随机模式并立即开始",
                onClick = onShuffleAll,
                startAction = {
                    Icon(
                        painterResource(R.drawable.ic_more_vert),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = c.primary
                    )
                    Spacer(Modifier.width(10.dp))
                }
            )
        }

        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            resultCount = songs.size,
            modifier = Modifier.padding(horizontal = 12.dp)
        )

        SmallTitle(
            text = when {
                favoriteOnly && query.isNotEmpty() -> "收藏 · 搜索（${songs.size}）"
                favoriteOnly -> "收藏（${songs.size}）"
                query.isNotEmpty() -> "搜索结果（${songs.size}）"
                else -> "全部歌曲（${songs.size}）"
            }
        )

        if (songs.isEmpty()) {
            EmptyState(
                text = if (query.isNotEmpty()) "没有匹配的歌曲" else "还没有收藏的歌曲",
                modifier = Modifier.fillMaxSize()
            )
            return@Column
        }

        // 列表面板：与官网 `.watch-screen` 一致 —— 白底卡片包住所有行
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(6.dp)) {
                        songs.forEachIndexed { index, song ->
                            SongRow(
                                song = song,
                                favorite = favoriteIds.contains(song.data),
                                playing = song.data == currentPath,
                                onClick = { onSongClick(index) },
                                onToggleFavorite = { onToggleFavorite(song) },
                                onDelete = { onDelete(song) }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 单曲行：复刻官网 `.scr-card` 的比例与配色。
 *
 * 交互：整行点击播放；右侧两个小图标按钮做收藏 / 删除。
 * 不再用 SuperArrow 的细线分隔（官网是「每行一张浅灰卡」而非「白底分隔线」）。
 */
@Composable
private fun SongRow(
    song: Song,
    favorite: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            // 官网 .scr-card：浅灰底 + 11dp 圆角 + 8×9 内边距
            .clip(RoundedCornerShape(11.dp))
            .background(c.background)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 封面块：官网 .scr-art（26dp、8dp 圆角、浅蓝底、蓝音符）
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (playing) c.primary.copy(alpha = 0.18f) else c.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = c.primary
            )
        }

        Spacer(Modifier.width(8.dp))

        // 标题 / 副标题：与官网 11.5sp / 9.5sp 同比例
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title.ifEmpty { "未知曲目" },
                fontSize = 13.sp,
                fontWeight = if (playing) FontWeight.Bold else FontWeight.Medium,
                color = if (playing) c.primary else c.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist.ifEmpty { "未知艺术家" },
                fontSize = 10.5.sp,
                color = c.onBackgroundVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (favorite) {
            Icon(
                painterResource(R.drawable.ic_star),
                contentDescription = "已收藏",
                modifier = Modifier.size(12.dp),
                tint = c.primary
            )
            Spacer(Modifier.width(4.dp))
        }

        Text(
            text = formatDuration(song.duration),
            fontSize = 10.5.sp,
            color = c.onBackgroundVariant
        )

        // 操作按钮：方屏上图标要够大才好点，给 28dp 触控区
        IconButton(onClick = onToggleFavorite) {
            Icon(
                painterResource(R.drawable.ic_star),
                contentDescription = if (favorite) "取消收藏" else "收藏",
                modifier = Modifier.size(15.dp),
                tint = if (favorite) c.primary else c.onBackgroundVariant.copy(alpha = 0.55f)
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = "删除",
                modifier = Modifier.size(14.dp),
                tint = c.error.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun EmptyState(text: String, modifier: Modifier = Modifier) {
    val c = MiuixTheme.colorScheme
    Column(
        modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painterResource(R.drawable.ic_music_note),
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = c.onBackgroundVariant.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(10.dp))
        Text(text, fontSize = 13.sp, color = c.onBackgroundVariant)
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", totalSec / 60, totalSec % 60)
}
