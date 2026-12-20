package com.fangcun.music.ui.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import com.fangcun.music.player.MusicService
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import com.fangcun.music.player.PlaybackSnapshot
import com.fangcun.music.player.PlayHistory
import com.fangcun.music.ui.AlbumArtLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.model.Song
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「我的音乐」（0.10.4 · 紧凑版，版式对齐官网手表示意图）。
 *
 * ★ 0.10.4 重排的起因（真机实测）：
 *   上一版把「播放全部 / 随机播放」做成两条 SuperArrow（各 ~56dp）+ 搜索框 +
 *   两个分区标题，在 448px 高的方屏上把纵向空间吃掉了约 280px，
 *   结果一屏**只能看到 1 首歌**——功能都对，但完全不是能用的列表。
 *
 *   现在把顶部压缩成「一行两个小按钮 + 一个紧凑搜索框」，去掉冗余分区标题
 *   （数量并入标题行），单行高度也从 ~64dp 压到 52dp，一屏可见 4~5 首。
 *
 * 视觉仍沿用官网那张手表示意图：
 *   浅底圆角行 + 浅蓝圆角封面块 + 标题/艺术家双行 + 右对齐时长。
 */
@Composable
fun LibraryScreen(
    songs: List<Song>,
    favoriteIds: Set<String>,
    favoriteOnly: Boolean,
    currentPath: String?,
    nowPlaying: PlaybackSnapshot?,
    query: String,
    onQueryChange: (String) -> Unit,
    onSongClick: (Int) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onDelete: (Song) -> Unit,
    onToggleFavoriteOnly: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .pageBackground()
    ) {
        // 0.10.6：搜索收进标题左侧的放大镜，点一下才展开输入框
        val ctx = androidx.compose.ui.platform.LocalContext.current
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
                    contentDescription = "正在播放",
                    modifier = Modifier.size(20.dp),
                    tint = c.onBackground
                )
            }
            // 放大镜：紧贴标题左侧、离屏幕边缘留 6dp（用户反馈贴边会找不到）
            IconButton(onClick = { searchOpen = !searchOpen }) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = "搜索",
                    modifier = Modifier.size(18.dp),
                    tint = c.onBackgroundVariant
                )
            }
            Text(
                text = "我的音乐",
                // 强调靠字号与颜色，不靠字重：500/700 会让 CJK 回退成方块（见 MimuTheme）
                color = c.onBackground,
                fontSize = 18.sp
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                ctx.startActivity(
                    android.content.Intent(ctx, com.fangcun.music.ui.QueueActivity::class.java)
                )
            }) {
                Icon(
                    painter = painterResource(R.drawable.ic_queue),
                    contentDescription = "播放队列",
                    modifier = Modifier.size(18.dp),
                    tint = c.onBackgroundVariant
                )
            }
            IconButton(onClick = {
                ctx.startActivity(
                    android.content.Intent(ctx, com.fangcun.music.ui.PlaylistActivity::class.java)
                )
            }) {
                Icon(
                    painter = painterResource(R.drawable.ic_playlist),
                    contentDescription = "歌单",
                    modifier = Modifier.size(18.dp),
                    tint = c.onBackgroundVariant
                )
            }
            IconButton(onClick = onToggleFavoriteOnly) {
                Icon(
                    painter = painterResource(R.drawable.ic_star),
                    contentDescription = "只看收藏",
                    modifier = Modifier.size(18.dp),
                    tint = if (favoriteOnly) c.primary else c.onBackgroundVariant
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = "设置",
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
            // 0.11.5：主界面直接给一个带文字的「设置」入口。
            // 之前只有右上角的小齿轮，方屏上很容易被忽略，用户反馈「找不到设置」。
            CompactAction(
                text = "设置",
                iconRes = R.drawable.ic_settings,
                modifier = Modifier.weight(1f),
                onClick = onOpenSettings
            )
        }

        // ── 紧凑搜索（点放大镜才出现，0.10.14 展开/收起带动画）──
        AnimatedVisibility(
            visible = searchOpen,
            enter = expandVertically(animationSpec = tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(animationSpec = tween(200)) + fadeOut(tween(140))
        ) {
            SearchField(
                query = query,
                onQueryChange = onQueryChange,
                resultCount = songs.size,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
            )
        }

        // 0.10.6：最近播放（本地历史）/ 最近添加（MediaStore date_added 倒序）
        var recentlyPlayed by remember { mutableStateOf(emptyList<Song>()) }
        var recentlyAdded by remember { mutableStateOf(emptyList<Song>()) }
        LaunchedEffect(songs) {
            recentlyPlayed = PlayHistory.recent(ctx)
                .filter { r -> songs.any { it.data == r.data } }
                .take(3)
            recentlyAdded = withContext(Dispatchers.IO) { queryRecentlyAdded(ctx, songs) }
        }

        // 排序（0.11.3）：只在展示层重排，点击时仍按原始索引播放
        var sortMode by remember { mutableStateOf(SortMode.DEFAULT) }
        val displaySongs = remember(songs, sortMode) {
            when (sortMode) {
                SortMode.NAME -> songs.sortedBy { it.title.lowercase() }
                SortMode.DURATION -> songs.sortedByDescending { it.duration }
                SortMode.DEFAULT -> songs
            }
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
                    else -> "曲库"
                },
                fontSize = 12.5.sp,
                // 0.10.4：不用 Medium —— 设备 CJK 字库只有 400 档，非 400 会让繁体字变 □
                color = c.primary
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "${songs.size} 首",
                fontSize = 11.sp,
                color = c.onBackgroundVariant
            )
            Spacer(Modifier.weight(1f))
            // 排序切换：点一下换一种顺序，当前方式直接写在标签上
            Text(
                text = "排序 · " + sortMode.label,
                fontSize = 11.sp,
                color = c.onBackgroundVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(c.secondaryContainer.copy(alpha = 0.7f))
                    .clickable { sortMode = sortMode.next() }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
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

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 14.dp)
        ) {
            if (!favoriteOnly && query.isEmpty() && recentlyPlayed.isNotEmpty()) {
                item {
                    Text(
                        text = "最近播放",
                        fontSize = 12.5.sp,
                        color = c.primary,
                        modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp)
                    )
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(5.dp)) {
                            recentlyPlayed.forEach { song ->
                                val idx = songs.indexOfFirst { it.data == song.data }.coerceAtLeast(0)
                                SongRow(
                                    song = song,
                                    favorite = favoriteIds.contains(song.data),
                                    playing = song.data == currentPath,
                                    onClick = { onSongClick(idx) },
                                    onToggleFavorite = { onToggleFavorite(song) },
                                    onDelete = { onDelete(song) }
                                )
                            }
                        }
                    }
                }
            }
            if (!favoriteOnly && query.isEmpty() && recentlyAdded.isNotEmpty()) {
                item {
                    Text(
                        text = "最近添加",
                        fontSize = 12.5.sp,
                        color = c.primary,
                        modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 2.dp)
                    )
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(5.dp)) {
                            recentlyAdded.forEach { song ->
                                val idx = songs.indexOfFirst { it.data == song.data }.coerceAtLeast(0)
                                SongRow(
                                    song = song,
                                    favorite = favoriteIds.contains(song.data),
                                    playing = song.data == currentPath,
                                    onClick = { onSongClick(idx) },
                                    onToggleFavorite = { onToggleFavorite(song) },
                                    onDelete = { onDelete(song) }
                                )
                            }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(5.dp)) {
                        displaySongs.forEach { song ->
                            val idx = songs.indexOfFirst { it.data == song.data }.coerceAtLeast(0)
                            SongRow(
                                song = song,
                                favorite = favoriteIds.contains(song.data),
                                playing = song.data == currentPath,
                                onClick = { onSongClick(idx) },
                                onToggleFavorite = { onToggleFavorite(song) },
                                onDelete = { onDelete(song) }
                            )
                        }
                    }
                }
            }
        }

        // ── 底部迷你播放条（0.10.13）：当前曲目 + 进度线 + 播放暂停，点击进播放页 ──
        MiniPlayerBar(
            snapshot = nowPlaying,
            onOpen = onOpenPlayer,
            onTogglePlay = onTogglePlay
        )
    }
}

/**
 * 底部迷你播放条：从下方滑入；封面按歌曲缓存，进度线用 600ms 缓动跟随。
 * 只在有当前曲目时显示，避免曲库为空时占一条空条。
 */
@Composable
private fun MiniPlayerBar(
    snapshot: PlaybackSnapshot?,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    // 退出动画需要最后一次快照：snapshot 变 null 时如果直接用 null，内容会先消失、只剩空滑出
    var lastSnapshot by remember { mutableStateOf<PlaybackSnapshot?>(snapshot) }
    LaunchedEffect(snapshot) { if (snapshot != null) lastSnapshot = snapshot }
    AnimatedVisibility(
        visible = snapshot != null,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
    ) {
        val snap = lastSnapshot ?: return@AnimatedVisibility
        val fraction by animateFloatAsState(
            targetValue = if (snap.duration > 0) {
                (snap.position.toFloat() / snap.duration).coerceIn(0f, 1f)
            } else 0f,
            animationSpec = tween(600),
            label = "miniProgress"
        )
        // 顶部圆角 + 轻阴影，让迷你条像从内容区「浮」起来
        val shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .shadow(10.dp, shape)
                .clip(shape)
                // 纯白卡片 + 阴影：与下方列表拉开层次，比跟随页面底色更立体
                .background(c.surface)
                .clickable(onClick = onOpen)
        ) {
            // 顶部 2dp 进度线：底轨 + 已播部分
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(c.onBackground.copy(alpha = 0.08f))
            )
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(2.dp)
                    .background(c.primary)
            )
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniCover(snap.song)
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 播放中的动态音柱，暂停时隐藏
                        if (snap.playing) {
                            MiniPlayingBars(color = c.primary)
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = snap.song.title.ifBlank { "未知歌曲" },
                            modifier = Modifier.weight(1f),
                            color = c.onBackground,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = snap.song.artist.ifBlank { "未知艺术家" },
                            modifier = Modifier.weight(1f, fill = false),
                            color = c.onBackgroundVariant,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        // 睡眠定时（0.10.17）：开启时在艺术家后显示剩余分钟，随广播每 30s 更新
                        val sleepLabel = if (snap.sleepMinutes > 0) {
                            // 优先用剩余毫秒；老广播没带该字段时退回档位分钟数，避免显示成 1 分
                            val minutes = if (snap.sleepRemainingMs > 0) {
                                ((snap.sleepRemainingMs + 59_999L) / 60_000L)
                                    .toInt()
                                    .coerceAtLeast(1)
                            } else {
                                snap.sleepMinutes
                            }
                            " · 睡眠 $minutes 分"
                        } else {
                            ""
                        }
                        AnimatedVisibility(
                            visible = sleepLabel.isNotEmpty(),
                            enter = fadeIn(tween(200)),
                            exit = fadeOut(tween(150))
                        ) {
                            Text(
                                text = sleepLabel,
                                color = c.primary,
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
                IconButton(onClick = onTogglePlay) {
                    Crossfade(
                        targetState = snap.playing,
                        animationSpec = tween(180),
                        label = "miniPlay"
                    ) { playing ->
                        Icon(
                            painter = painterResource(
                                if (playing) R.drawable.ic_pause else R.drawable.ic_play
                            ),
                            contentDescription = if (playing) "暂停" else "播放",
                            modifier = Modifier.size(20.dp),
                            tint = c.primary
                        )
                    }
                }
            }
        }
    }
}

/** 迷你条封面：36dp 圆角，缺封面时回退音符图标 */
@Composable
private fun MiniCover(song: Song) {
    var bitmap by remember(song.data) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(song.data) { AlbumArtLoader.load(song) { bitmap = it } }
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFFE7EBF1)),
        contentAlignment = Alignment.Center
    ) {
        // 封面异步到达时淡入，避免占位音符硬切
        Crossfade(targetState = bitmap, animationSpec = tween(260), label = "miniCover") { bmp ->
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_cover_note),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = Color(0xFFB9C2CF)
                )
            }
        }
    }
}

/** 迷你条播放中音柱：三根不同相位的竖条，复用列表行的动画原语 */
@Composable
private fun MiniPlayingBars(color: Color) {
    val transition = rememberInfiniteTransition(label = "miniBars")
    val h1 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "miniBar1"
    )
    val h2 by transition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(430, easing = LinearEasing), RepeatMode.Reverse),
        label = "miniBar2"
    )
    val h3 by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(610, easing = LinearEasing), RepeatMode.Reverse),
        label = "miniBar3"
    )
    Row(Modifier.height(12.dp), verticalAlignment = Alignment.Bottom) {
        for ((i, h) in listOf(h1, h2, h3).withIndex()) {
            Box(
                Modifier
                    .padding(end = if (i < 2) 1.5.dp else 0.dp)
                    .width(2.dp)
                    .height((10f * h).dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
            )
        }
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
    // 0.11.6：改用 miuix 官方 Button（自带按压反馈与官方圆角/配色），
    // 只把最小尺寸压到方屏能并排放下三个按钮
    Button(
        onClick = onClick,
        modifier = modifier,
        cornerRadius = 11.dp,
        minWidth = 0.dp,
        minHeight = 36.dp,
        colors = ButtonDefaults.buttonColors(
            color = c.secondaryContainer,
            contentColor = c.onBackground
        ),
        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(13.dp),
            tint = c.primary
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text,
            fontSize = 11.sp,
            color = c.onBackground,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * 单曲行（0.10.4 压缩到 52dp）。
 *
 * 关键取舍：
 * - 操作图标不用 `IconButton`（它自带 48dp 最小触控区，两个就把行撑到 96dp 宽、
 *   还把文字挤成两行）。改为 30dp 的自定义点击区 —— 方屏上 30dp 仍然好点，
 *   视觉上也不会在时长旁边留出一大片空白。
 * - 行背景用略深的 `secondaryContainer`（浅蓝灰），与白色卡片形成明确对比；
 *   之前用 `background` 与页面同色，行与行糊在一起看不出卡片感。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    // 0.10.6：长按行 → 下一首播放 / 加入队列（队列真正可用的入口）
    var showMenu by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    if (showMenu) {
        MimuxMenuDialog(
            title = song.title.ifEmpty { "未知曲目" },
            items = listOf(
                MimuxMenuItem("下一首播放") {
                    MusicService.send(ctx, MusicService.ACTION_PLAY_NEXT) {
                        putExtra(MusicService.EXTRA_SONG, song)
                    }
                },
                MimuxMenuItem("加入队列") {
                    MusicService.send(ctx, MusicService.ACTION_ADD_TO_QUEUE) {
                        putExtra(MusicService.EXTRA_SONG, song)
                    }
                }
            ),
            onDismiss = { showMenu = false }
        )
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 5.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (playing) c.primary.copy(alpha = 0.12f) else c.secondaryContainer.copy(alpha = 0.55f))
            // 极淡描边：非播放态给卡片一点边界，播放态用主色描边强调
            .border(
                width = 1.dp,
                color = if (playing) c.primary.copy(alpha = 0.24f) else c.onBackground.copy(alpha = 0.05f),
                shape = RoundedCornerShape(12.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = { showMenu = true })
            .padding(start = 8.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 正在播放：左侧主色竖条作为视觉锚点，一眼找到当前曲目
        if (playing) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(c.primary)
            )
            Spacer(Modifier.width(6.dp))
        }
        // 封面块（官网 .scr-art 的对应物）
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (playing) c.primary.copy(alpha = 0.20f) else c.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            if (playing) {
                // 0.10.6：正在播放的那一行用三根跳动柱子代替音符（借鉴 WearJelly）
                PlayingBars(color = c.primary)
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

private fun queryRecentlyAdded(context: Context, songs: List<Song>): List<Song> {
    val byData = songs.associateBy { it.data }
    val result = mutableListOf<Song>()
    try {
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media.DATA),
            null,
            null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            while (cursor.moveToNext() && result.size < 3) {
                byData[cursor.getString(0)]?.let { result.add(it) }
            }
        }
    } catch (_: Exception) {
        // 没授权或媒体库异常：当作没有「最近添加」，不影响其它分区
    }
    return result
}

@Composable
private fun PlayingBars(color: Color) {    val transition = rememberInfiniteTransition(label = "playing-bars")
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf(0, 1, 2).forEach { index ->
            val h by transition.animateFloat(
                initialValue = 4f,
                targetValue = 13f,
                animationSpec = infiniteRepeatable(
                    animation = tween(340 + index * 110, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "bar-$index"
            )
            Box(
                Modifier
                    .width(2.dp)
                    .height(h.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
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
            modifier = Modifier.size(36.dp),
            tint = c.onBackgroundVariant.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(8.dp))
        Text(text, fontSize = 12.5.sp, color = c.onBackgroundVariant)
    }
}

/** 曲库排序方式（0.11.3）：点标题行右侧的标签循环切换 */
private enum class SortMode(val label: String) {
    DEFAULT("默认"),
    NAME("名称"),
    DURATION("时长");

    fun next(): SortMode = when (this) {
        DEFAULT -> NAME
        NAME -> DURATION
        DURATION -> DEFAULT
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format("%02d:%02d", totalSec / 60, totalSec % 60)
}
