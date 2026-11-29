package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
 * 「我的音乐」（0.10.3 · 全部使用 mihux 官方控件）。
 *
 * ★ 关键修正（上一版被指「每首歌都是单独一个选项、很丑」）：
 *   HyperOS 设置页的列表范式是「**一张 Card 里连续排多行**」，行与行之间只靠
 *   一条极细分隔线区分，而不是每行一张卡片。上一版给每首歌包了一张 Card，
 *   于是每条目都成了独立圆角块，观感完全不对。现在改为：
 *   一个 Card 容器 + N 行 `SuperArrow`，与原版设置页完全同构。
 *
 * 行控件全部是官方组件：
 *   - `SuperArrow`：可点击行（歌曲行 / 跳转行），自带标题、副标题、尾部动作与涟漪
 *   - `SuperSwitch` / `SuperCheckbox`：开关与单选（见 SettingsScreen）
 *   - `Card`：官方卡片容器
 *   - `SmallTitle`：官方分组标题
 *   - `SmallTopAppBar`：官方顶栏（含返回键）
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

        if (songs.isEmpty()) {
            EmptyState(
                text = if (favoriteOnly) "还没有收藏的歌曲" else "没有找到音乐文件",
                modifier = Modifier.fillMaxSize()
            )
            return@Column
        }

        // 快捷操作（0.10.4）：播放全部 / 随机播放
        // 放在列表上方而非顶栏：方屏顶栏只有 368dp，塞第三个图标会挤掉标题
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

        // 搜索框（0.10.4）：曲库上百首后靠滚动找人不可用
        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            resultCount = songs.size,
            modifier = Modifier.padding(horizontal = 12.dp)
        )

        SmallTitle(text = if (favoriteOnly) "收藏（${songs.size}）" else "全部歌曲（${songs.size}）")

        if (songs.isEmpty()) {
            // 有查询但无命中：与「曲库为空」区分，否则用户以为歌丢了
            EmptyState(text = "没有匹配的歌曲", modifier = Modifier.fillMaxSize())
            return@Column
        }

        // ★ 一个 Card 装全部歌曲行 —— 与原版 HyperOS 列表一致
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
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

/**
 * 单曲行：官方 `SuperArrow`。
 * - 左侧封面用 Box 包一个图标（官方没有「带头像的行」控件，这部分最小手写）
 * - 尾部动作放「收藏 / 删除」两个图标按钮 —— 比右滑更直接，
 *   也避免上一版右滑实现里「紫色边框/滑不动」的问题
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
    // 官方 SuperArrow 支持正则 startAction/endActions（RowScope）
    SuperArrow(
        title = song.title.ifEmpty { "未知曲目" },
        summary = song.artist.ifEmpty { "未知艺术家" },
        onClick = onClick,
        startAction = {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (playing) c.primary.copy(alpha = 0.12f) else c.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (playing) c.primary else c.onBackgroundVariant
                )
            }
            Spacer(Modifier.width(10.dp))
        },
        endActions = {
            if (favorite) {
                Icon(
                    painterResource(R.drawable.ic_star),
                    contentDescription = "已收藏",
                    modifier = Modifier.size(14.dp),
                    tint = c.primary
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_music_note),
                    contentDescription = if (favorite) "取消收藏" else "收藏",
                    modifier = Modifier.size(16.dp),
                    tint = if (favorite) c.primary else c.onBackgroundVariant
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    painterResource(R.drawable.ic_more_vert),
                    contentDescription = "删除",
                    modifier = Modifier.size(16.dp),
                    tint = c.error
                )
            }
        }
    )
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
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 13.sp, color = c.onBackgroundVariant)
    }
}
