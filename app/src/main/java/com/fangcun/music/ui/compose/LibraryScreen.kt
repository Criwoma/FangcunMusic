package com.fangcun.music.ui.compose

import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.Pinyin
import com.fangcun.music.model.Song
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「我的音乐」曲库页（0.10.7：最近分区 + 拼音索引 + 行菜单 + 歌单入口）。
 *
 * 版式沿用 0.10.4 的紧凑版：顶栏一行图标 + 两个小操作按钮 + 可展开搜索框，
 * 列表仍然是一行 52dp 左右，方屏上一屏能看到 4~5 首。
 *
 * 本次新增的三块内容都放在**同一个 LazyColumn** 里，靠「分组块」组织：
 * 1. 最近播放（[PlayHistory] 前 20）与最近添加（MediaStore date_added 倒序前 20）；
 * 2. 全部歌曲按 [Pinyin.sectionOf] 分组，右侧 A-Z 索引条点字母跳组，# 归数字/符号；
 * 3. 行内长按弹出 MIMUX 菜单（下一首播放 / 加入队列 / 加入歌单）。
 *
 * 为什么分区条目与「全部歌曲」共用一份 [songs]：全部区块都从当前筛选后的列表派生，
 * 所以任何一行都属于这个列表，点击时用 Song 回查下标即可，不会出现「点了没反应」。
 */
@Composable
fun LibraryScreen(
    songs: List<Song>,
    favoriteIds: Set<String>,
    favoriteOnly: Boolean,
    currentPath: String?,
    isPlaying: Boolean,
    query: String,
    recentlyPlayed: List<Song>,
    recentlyAdded: List<Song>,
    playlists: List<String>,
    onQueryChange: (String) -> Unit,
    onSongClick: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onDelete: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song, String) -> Unit,
    onToggleFavoriteOnly: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenPlaylists: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        // 0.10.6：搜索收进标题左侧的放大镜，点一下才展开输入框
        var searchOpen by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenPlayer) {
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = stringResource(R.string.lib_now_playing),
                    modifier = Modifier.size(20.dp),
                    tint = c.onBackground
                )
            }
            // 放大镜：紧贴标题左侧、离屏幕边缘留 6dp（用户反馈贴边会找不到）
            IconButton(onClick = { searchOpen = !searchOpen }) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = stringResource(R.string.lib_search),
                    modifier = Modifier.size(18.dp),
                    tint = c.onBackgroundVariant
                )
            }
            Text(
                text = "我的音乐",
                color = c.onBackground,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.weight(1f))
            // 队列入口（已有）
            IconButton(onClick = {
                ctx.startActivity(
                    android.content.Intent(ctx, com.fangcun.music.ui.QueueActivity::class.java)
                )
            }) {
                Icon(
                    painter = painterResource(R.drawable.ic_queue),
                    contentDescription = stringResource(R.string.lib_queue),
                    modifier = Modifier.size(18.dp),
                    tint = c.onBackgroundVariant
                )
            }
            // 0.10.7：本地歌单入口，紧挨队列图标。
            // 用 34dp 自绘触控区而不是第 6 个 IconButton：顶栏已有 5 个 48dp 按钮，
            // 再加一个会把「我的音乐」挤成省略号（368px 宽的方屏没有余量）。
            TopBarTap(onClick = onOpenPlaylists) {
                Icon(
                    painter = painterResource(R.drawable.ic_playlist),
                    contentDescription = stringResource(R.string.lib2_open_playlists),
                    modifier = Modifier.size(18.dp),
                    tint = c.onBackgroundVariant
                )
            }
            IconButton(onClick = onToggleFavoriteOnly) {
                Icon(
                    painter = painterResource(R.drawable.ic_star),
                    contentDescription = stringResource(R.string.lib_favorite_only),
                    modifier = Modifier.size(18.dp),
                    tint = if (favoriteOnly) c.primary else c.onBackgroundVariant
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.lib_settings),
                    modifier = Modifier.size(20.dp),
                    tint = c.onBackground
                )
            }
        }

        // ── 紧凑操作区：两个小按钮并排（原为两条 SuperArrow，占掉 112dp）──
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactAction(
                text = "播放全部",
                iconRes = R.drawable.ic_play,
                modifier = Modifier.weight(1f),
                onClick = onPlayAll
            )
            CompactAction(
                text = "随机播放",
                iconRes = R.drawable.ic_shuffle,
                modifier = Modifier.weight(1f),
                onClick = onShuffleAll
            )
        }

        // ── 紧凑搜索（点放大镜才出现）──
        if (searchOpen) {
            SearchField(
                query = query,
                onQueryChange = onQueryChange,
                resultCount = songs.size,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
            )
        }

        // ── 列表：数量并入标题行，省掉一个独立分区标题的高度 ──
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    favoriteOnly && query.isNotEmpty() -> "收藏 · 搜索"
                    favoriteOnly -> "收藏"
                    query.isNotEmpty() -> "搜索结果"
                    else -> stringResource(R.string.lib2_all_songs)
                },
                fontSize = 12.5.sp,
                // 0.10.4：不用 Medium —— 设备 CJK 字库只有 400 档，非 400 会让繁体字变 □
                color = c.primary
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = stringResource(R.string.lib2_song_count_fmt, songs.size),
                fontSize = 11.sp,
                color = c.onBackgroundVariant
            )
        }

        if (songs.isEmpty()) {
            EmptyState(
                text = when {
                    query.isNotEmpty() -> "没有匹配的歌曲"
                    favoriteOnly -> "还没有收藏的歌曲"
                    else -> "没有找到音乐文件"
                },
                modifier = Modifier.fillMaxSize()
            )
            return@Column
        }

        // ── 分组：最近播放 / 最近添加 / 全部歌曲（拼音字母分组）──
        // 最近两块只在没有搜索时出现：搜索是在找一首具体的歌，夹着两组「最近」只会挡路
        val recentPlayedShown = remember(recentlyPlayed, songs, query) {
            if (query.isNotEmpty()) emptyList() else intersect(recentlyPlayed, songs, 20)
        }
        val recentAddedShown = remember(recentlyAdded, songs, query) {
            if (query.isNotEmpty()) emptyList() else intersect(recentlyAdded, songs, 20)
        }
        val blocks = remember(songs, recentPlayedShown, recentAddedShown, query) {
            buildBlocks(songs, recentPlayedShown, recentAddedShown, query)
        }
        // 字母分组在 blocks 里的下标：点索引条时直接滚过去
        val letterTargets = remember(blocks) {
            val map = LinkedHashMap<String, Int>()
            blocks.forEachIndexed { index, b -> if (b.letter) map[b.title] = index }
            map
        }

        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val activeLetter = remember(listState.firstVisibleItemIndex, blocks) {
            blocks.take(listState.firstVisibleItemIndex + 1).lastOrNull { it.letter }?.title
        }

        // 行菜单：长按弹 MIMUX 气泡（完整 AlertDialog 主题），事件回调里直接弹，无需额外状态
        val onLongPress: (Song) -> Unit = { song ->
            showSongMenu(ctx, song, playlists, onPlayNext, onAddToQueue, onAddToPlaylist)
        }

        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // 右侧留出索引条的宽度，避免最后一行文字压到字母上
                contentPadding = PaddingValues(start = 0.dp, end = 20.dp, bottom = 14.dp)
            ) {
                itemsIndexed(
                    items = blocks,
                    key = { _, block -> block.title }
                ) { _, block ->
                    Column {
                        GroupHeader(title = block.title, subtitle = block.subtitle, letter = block.letter)
                        if (block.songs.isNotEmpty()) {
                            Card(Modifier.padding(horizontal = 12.dp)) {
                                Column(Modifier.padding(5.dp)) {
                                    block.songs.forEach { song ->
                                        SongRow(
                                            song = song,
                                            favorite = favoriteIds.contains(song.data),
                                            playing = song.data == currentPath,
                                            isPlaying = isPlaying,
                                            onClick = { onSongClick(song) },
                                            onLongClick = { onLongPress(song) },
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

            // 右侧 A-Z 索引条：只列当前实际存在的分组字母，点一下跳到该组
            if (letterTargets.size > 1) {
                // 方屏高度只有 ~390dp，字母多时压缩行高，否则索引条会顶出列表区
                val rowSize = if (letterTargets.size > 18) 9.dp else 12.dp
                Column(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 3.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(c.surface.copy(alpha = 0.82f))
                        .padding(vertical = 3.dp, horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    letterTargets.forEach { (letter, target) ->
                        val active = letter == activeLetter
                        Box(
                            Modifier
                                .size(rowSize)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (active) c.primary.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable { scope.launch { listState.animateScrollToItem(target) } },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = letter,
                                fontSize = 7.sp,
                                color = if (active) c.primary else c.onBackgroundVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 一个列表块：标题 + （可选）一张装着若干歌曲行的卡片 */
private class LibBlock(
    val title: String,
    val subtitle: String,
    val songs: List<Song>,
    /** true 表示拼音字母分组（索引条跳转目标），false 表示「最近」这类固定分区 */
    val letter: Boolean
)

/**
 * 组装列表块：最近播放 → 最近添加 → 全部歌曲标题 → 每个字母分组。
 * 字母顺序直接沿用 [Pinyin.orderBySection] 的排序结果，不再二次排序。
 */
private fun buildBlocks(
    songs: List<Song>,
    recentPlayed: List<Song>,
    recentAdded: List<Song>,
    query: String
): List<LibBlock> {
    val out = ArrayList<LibBlock>()
    if (recentPlayed.isNotEmpty()) {
        out.add(LibBlock("最近播放", "${recentPlayed.size} 首", recentPlayed, false))
    }
    if (recentAdded.isNotEmpty()) {
        out.add(LibBlock("最近添加", "${recentAdded.size} 首", recentAdded, false))
    }
    if (query.isEmpty()) {
        out.add(LibBlock("全部歌曲", "${songs.size} 首", emptyList(), false))
    }
    val sections = LinkedHashMap<String, MutableList<Song>>()
    Pinyin.orderBySection(songs).forEach { song ->
        sections.getOrPut(Pinyin.sectionOf(song.title)) { mutableListOf() }.add(song)
    }
    sections.forEach { (letter, list) ->
        out.add(LibBlock(letter, "${list.size} 首", list, true))
    }
    return out
}

/** 取 [from] 里仍在当前筛选结果中的前 [limit] 首（顺序保持 [from] 原样） */
private fun intersect(from: List<Song>, songs: List<Song>, limit: Int): List<Song> {
    val shown = songs.mapTo(HashSet(songs.size)) { it.data }
    val out = ArrayList<Song>(limit)
    for (s in from) {
        if (out.size >= limit) break
        if (s.data in shown) out.add(s)
    }
    return out
}

/** 分组标题：字母组用主色字母 + 数量；「最近」组用中文标题 */
@Composable
private fun GroupHeader(title: String, subtitle: String, letter: Boolean) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 15.dp, end = 15.dp, top = 7.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = if (letter) 13.sp else 12.5.sp,
            color = c.primary
        )
        Spacer(Modifier.width(5.dp))
        Text(text = subtitle, fontSize = 10.5.sp, color = c.onBackgroundVariant)
    }
}

/**
 * 紧凑操作按钮：圆角浅色块 + 图标 + 文字，高 36dp。
 * 相比 SuperArrow 省掉副标题与行内边距，一行能放下两个。
 */
@Composable
private fun CompactAction(
    text: String,
    iconRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    Row(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(c.secondaryContainer)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = c.primary
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text,
            fontSize = 12.sp,
            color = c.onBackground
        )
    }
}

/**
 * 单曲行（0.10.4 压缩到 52dp；0.10.7 加长按菜单与音柱）。
 *
 * 关键取舍：
 * - 操作图标不用 `IconButton`（它自带 48dp 最小触控区，两个就把行撑到 96dp 宽、
 *   还把文字挤成两行）。改为 30dp 的自定义点击区 —— 方屏上 30dp 仍然好点，
 *   视觉上也不会在时长旁边留出一大片空白。
 * - 行背景用略深的 `secondaryContainer`（浅蓝灰），与白色卡片形成明确对比；
 *   之前用 `background` 与页面同色，行与行糊在一起看不出卡片感。
 * - 长按用 `combinedClickable`：单击播放的语义不变，长按才出菜单。
 */
// combinedClickable 在离线缓存里较旧的 foundation 上仍标实验性，显式 OptIn，新旧版本都能编过
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(
    song: Song,
    favorite: Boolean,
    playing: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 5.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (playing) c.primary.copy(alpha = 0.10f) else c.secondaryContainer.copy(alpha = 0.55f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 8.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 封面块（官网 .scr-art 的对应物）：这首正在响时换成三根跳动的音柱
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (playing) c.primary.copy(alpha = 0.20f) else c.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            if (playing && isPlaying) {
                PlayingBars(tint = c.primary)
            } else {
                Icon(
                    painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = c.primary
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = song.title.ifEmpty { "未知曲目" },
                // 强调靠「主色 + 稍大字号」，不靠字重（见 MimuTheme 的字体说明）
                fontSize = if (playing) 13.5.sp else 13.sp,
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

        Text(
            text = formatDuration(song.duration),
            fontSize = 10.5.sp,
            color = c.onBackgroundVariant
        )

        // 30dp 触控区（不用 IconButton 的 48dp，否则行被撑爆）
        SmallIconTap(onClick = onToggleFavorite) {
            Icon(
                painterResource(R.drawable.ic_star),
                contentDescription = if (favorite) "取消收藏" else "收藏",
                modifier = Modifier.size(15.dp),
                tint = if (favorite) c.primary else c.onBackgroundVariant.copy(alpha = 0.45f)
            )
        }
        SmallIconTap(onClick = onDelete) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = "删除",
                modifier = Modifier.size(13.dp),
                tint = c.error.copy(alpha = 0.75f)
            )
        }
    }
}

/**
 * 三根跳动的音柱（0.10.7）。
 *
 * 用 Compose 的无限动画而不是自绘帧：方屏小、元素少，三根 `animateFloat` 的开销
 * 可以忽略；三根柱子用不同的周期（520/380/460ms）并反向播放，看起来才不像同步呼吸。
 * 只在这一行「既是当前曲目、播放器又真的在响」时渲染，暂停后自动回到音符图标。
 */
@Composable
private fun PlayingBars(tint: Color) {
    val transition = rememberInfiniteTransition(label = "playing-bars")
    val first by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar-1"
    )
    val second by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(380, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar-2"
    )
    val third by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(460, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bar-3"
    )

    Row(
        Modifier.size(width = 16.dp, height = 14.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Bar(fraction = first, tint = tint)
        Bar(fraction = second, tint = tint)
        Bar(fraction = third, tint = tint)
    }
}

/** 单根音柱：按动画比例占满所在高度 */
@Composable
private fun Bar(fraction: Float, tint: Color) {
    Box(
        Modifier
            .width(3.dp)
            .fillMaxHeight(fraction.coerceIn(0.15f, 1f))
            .clip(RoundedCornerShape(1.5.dp))
            .background(tint)
    )
}

/** 紧凑图标点击区：30dp，无涟漪（方屏上涟漪会显得很脏） */
@Composable
private fun SmallIconTap(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

/** 顶栏用的 34dp 触控区：比 IconButton 的 48dp 窄，专门留给新加的入口 */
@Composable
private fun TopBarTap(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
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
            modifier = Modifier.size(36.dp),
            tint = c.onBackgroundVariant.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(8.dp))
        Text(text, fontSize = 12.5.sp, color = c.onBackgroundVariant)
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", totalSec / 60, totalSec % 60)
}

/**
 * 长按一首歌弹出的 MIMUX 菜单：下一首播放 / 加入队列 / 加入歌单。
 *
 * 这里用 AppCompat 的 AlertDialog（不是 Compose Dialog）：
 * 对话框是独立窗口，不继承 Compose 主题，只有套上**完整**的
 * `Theme.WatchMusic.Mimux.AlertDialog` 才和其余页面同观感。
 * 用 `ThemeOverlay` 作为基础主题会在 show() 时崩（0.10.5 已踩过）。
 */
private fun showSongMenu(
    context: Context,
    song: Song,
    playlists: List<String>,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onAddToPlaylist: (Song, String) -> Unit
) {
    val res = context.resources
    val items = arrayOf(
        res.getString(R.string.lib_menu_play_next),
        res.getString(R.string.lib_menu_add_queue),
        res.getString(R.string.lib_menu_add_playlist)
    )
    AlertDialog.Builder(mimuxDialogContext(context))
        .setTitle(song.title.ifBlank { res.getString(R.string.unknown_title) })
        .setItems(items) { _, which ->
            when (which) {
                0 -> onPlayNext(song)
                1 -> onAddToQueue(song)
                2 -> showPlaylistPicker(context, song, playlists, onAddToPlaylist)
            }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/** 二级菜单：已有歌单列表 + 「新建歌单…」（新建后直接把这歌加进去） */
private fun showPlaylistPicker(
    context: Context,
    song: Song,
    playlists: List<String>,
    onAddToPlaylist: (Song, String) -> Unit
) {
    val res = context.resources
    val labels = playlists + res.getString(R.string.lib_menu_new_playlist)
    AlertDialog.Builder(mimuxDialogContext(context))
        .setTitle(R.string.lib_menu_pick_playlist)
        .setItems(labels.toTypedArray()) { _, which ->
            if (which < playlists.size) {
                onAddToPlaylist(song, playlists[which])
            } else {
                promptPlaylistName(
                    context = context,
                    titleRes = R.string.lib_playlist_create_title,
                    initial = "",
                    onOk = { name -> onAddToPlaylist(song, name) }
                )
            }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/**
 * 歌单名称输入框。
 *
 * 手表上没有输入法弹层的空间，用 AlertDialog + 单行 EditText 是最省事且可用的做法；
 * 名称为空时只提示、不落盘（PlaylistStore 自己也会拒绝空名）。
 */
private fun promptPlaylistName(
    context: Context,
    titleRes: Int,
    initial: String,
    onOk: (String) -> Unit
) {
    val dialogContext = mimuxDialogContext(context)
    val input = EditText(dialogContext).apply {
        hint = context.getString(R.string.lib_playlist_name_hint)
        setSingleLine()
        setText(initial)
        setSelection(initial.length)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    }
    val pad = (context.resources.displayMetrics.density * 18).toInt()
    AlertDialog.Builder(dialogContext)
        .setTitle(titleRes)
        .setView(input, pad, pad / 3, pad, 0)
        .setPositiveButton(R.string.lib_playlist_name_ok) { _, _ ->
            val name = input.text.toString().trim()
            if (name.isEmpty()) {
                android.widget.Toast.makeText(
                    context, R.string.lib_playlist_name_invalid, android.widget.Toast.LENGTH_SHORT
                ).show()
            } else {
                onOk(name)
            }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/** 对话框统一 MIMUX 浅色：必须是完整对话框主题，见 [showSongMenu] 的说明 */
private fun mimuxDialogContext(context: Context): Context =
    ContextThemeWrapper(context, R.style.Theme_WatchMusic_Mimux_AlertDialog)
