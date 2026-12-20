package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.data.LyricLine
import com.fangcun.music.data.LyricOffsetStore
import com.fangcun.music.data.LyricsLoader
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayMode
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.ui.compose.LyricProgressBar
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.MimuxSpeedSheet
import com.fangcun.music.ui.compose.MimuxVolumeSheet
import com.fangcun.music.ui.compose.warnIfMuted
import java.util.Locale

/**
 * MIMUX 播放页（0.10.5 新增，当时是第三种播放器样式；WMD3 下线后现在是两种之一，且为默认）。
 *
 * ★ 为什么用 Compose 新写一页：
 *   WMD3 弧形页与 iPod 页都是 View + XML 时代的产物，观感与 0.10.3 之后全面 MIMUX
 *   化的设置 / 列表割裂。这一页整页用 Compose + MIMUX 语义色，作为「官方观感」的播放页。
 *
 * ★ 交互与另两页保持一致（都通过 MusicService 广播协议）：
 *   上一首 / 播放暂停 / 下一首、拖动进度、播放模式、倍速、倒放、歌词。
 *
 * ★ 动画全部用 animation-core 原语（animateFloatAsState / Animatable / InfiniteTransition），
 *   不额外引入 compose-animation 依赖 —— 这台机器的离线构建只认缓存里已有的 artifact。
 *
 * ★ 封面手势（0.10.6，借鉴 Spotify 手表版）：单击播放暂停、双击下一首、长按进歌曲详情。
 */
class MimuxPlayerActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterAnim()
        // 0.11.6：设置里切换播放器样式后，播放页立即按新样式重开
        installStyleReload()
        setContent {
            MimuTheme.Wrap {
                MimuxPlayerScreen(onBack = { finish() })
            }
        }
    }
}

/** 播放页的整页状态快照（由广播驱动） */
private data class PlayerUiState(
    val song: Song? = null,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val mode: PlayMode = PlayMode.LOOP,
    val speed: Float = 1f,
    val preparePercent: Int = -1
)

// combinedClickable 在离线缓存里较旧的 foundation 上仍标实验性，显式 OptIn，新旧版本都能编过
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MimuxPlayerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var ui by remember { mutableStateOf(PlayerUiState()) }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var lyrics by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricsLoading by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showVolume by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    // 歌词校正偏移（毫秒，正 = 提前）：按歌曲路径持久化，换歌重新读取
    var lyricOffset by remember { mutableIntStateOf(0) }

    // 进入页面先立即渲染（不用等第一次 300ms 广播）：当前曲目 + 服务端最近一次快照
    LaunchedEffect(Unit) {
        val current = PlaylistManager.current
        current?.let { s ->
            ui = ui.copy(song = s, durationMs = s.duration.toInt())
        }
        // 只有快照就是当前曲目时才套用：切到在线流时首包可能要等一会儿，
        // 若仍用上一首的快照会把刚点的歌覆盖掉，看起来像「点了没反应」。
        MusicService.lastSnapshot
            ?.takeIf { current != null && it.song.data == current.data }
            ?.let { snap ->
                ui = PlayerUiState(
                    song = snap.song,
                    playing = snap.playing,
                    positionMs = snap.position,
                    durationMs = snap.duration,
                    mode = snap.mode,
                    speed = snap.speed
                )
            }
    }

    // 状态广播 / 全局停止
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    MusicService.BROADCAST_STATE -> {
                        val song = intent.getSerializableExtra(MusicService.EXTRA_SONG) as? Song
                            ?: return
                        ui = PlayerUiState(
                            song = song,
                            playing = intent.getBooleanExtra(MusicService.EXTRA_PLAYING, false),
                            positionMs = intent.getIntExtra(MusicService.EXTRA_POSITION, 0),
                            durationMs = intent.getIntExtra(MusicService.EXTRA_DURATION, 0),
                            mode = PlayMode.fromName(intent.getStringExtra(MusicService.EXTRA_MODE)),
                            speed = intent.getFloatExtra(MusicService.EXTRA_SPEED, 1f),
                            preparePercent = intent.getIntExtra(MusicService.EXTRA_REVERSE_PREPARE, -1)
                        )
                    }
                    MusicService.BROADCAST_GLOBAL_STOP -> ui = ui.copy(playing = false)
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter().apply {
                addAction(MusicService.BROADCAST_STATE)
                addAction(MusicService.BROADCAST_GLOBAL_STOP)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    // 换歌才重新取封面 / 模糊背景 / 歌词（同曲 300ms 广播不重复触发）
    LaunchedEffect(ui.song?.data) {
        cover = null
        lyrics = emptyList()
        lyricsLoading = false
        showLyrics = false
        val song = ui.song ?: return@LaunchedEffect
        lyricOffset = LyricOffsetStore.offset(context, song.data)
        AlbumArtLoader.load(song) { bmp -> cover = bmp }
        lyricsLoading = true
        LyricsLoader.load(song) { data ->
            // 上一首的请求可能更晚返回：只接受当前曲目的结果，避免串词
            if (ui.song?.data == song.data) {
                lyrics = data.lines
                lyricsLoading = false
            }
        }
    }

    // 歌词「当前行」配色跟随封面（借鉴云腕音乐）：从封面提取主色，太暗 / 太浅时回退 MIMUX 主色。
    // 封面最长边只有约 256px，抽 16×16 个像素算主色，主线程上开销可以忽略
    val lyricAccent = remember(cover) { cover?.let { dominantCoverColor(it) } } ?: MimuTheme.Primary

    // 整页入场：淡入 + 轻微上移（比 Activity 默认转场更「一体化」）
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }

    // 封面呼吸：播放时 0.985 ↔ 1.015 缓慢往复；暂停时回到 1.0
    val breath = rememberInfiniteTransition(label = "breath")
    val breathScale by breath.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.015f,
        animationSpec = infiniteRepeatable(
            animation = tween(3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathScale"
    )
    val coverScale by animateFloatAsState(
        targetValue = if (ui.playing) breathScale else 1f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "coverScale"
    )

    val duration = ui.durationMs.coerceAtLeast(0)
    val progress = dragProgress
        ?: if (duration > 0) (ui.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shownPosition = (progress * duration).toInt()

    // 高亮位置 = 播放位置 + 校正偏移（正 = 提前），偏移按歌曲记忆
    val lyricIndex = remember(lyrics, ui.positionMs, lyricOffset) {
        val pos = ui.positionMs.toLong() + lyricOffset
        lyrics.indexOfLast { it.timeMs != null && it.timeMs <= pos }
    }

    fun adjustLyricOffset(delta: Int) {
        val path = ui.song?.data ?: return
        lyricOffset = (lyricOffset + delta)
            .coerceIn(-LyricOffsetStore.MAX_OFFSET_MS, LyricOffsetStore.MAX_OFFSET_MS)
        LyricOffsetStore.setOffset(context, path, lyricOffset)
    }
    val lyricAlpha by animateFloatAsState(
        targetValue = if (showLyrics) 1f else 0f,
        animationSpec = tween(240),
        label = "lyricAlpha"
    )

    // 歌词面板打开时，返回键先收起它，而不是直接退出播放页
    BackHandler(enabled = showLyrics) { showLyrics = false }

    Box(Modifier.fillMaxSize()) {
        // 背景：白色到浅灰的渐变，保证 MIMUX 浅色观感
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xF2FFFFFF), Color(0xF7F2F3F5))
                    )
                )
        )

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .graphicsLayer {
                    alpha = enter.value
                    translationY = (1f - enter.value) * 26f
                }
        ) {
            // ── 顶栏：返回 + 标题（左右各留一个等宽占位，标题真正居中）──
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_back_arrow),
                        contentDescription = "返回",
                        modifier = Modifier.size(18.dp),
                        tint = MimuTheme.TextPrimary
                    )
                }
                Text(
                    text = "正在播放",
                    modifier = Modifier.weight(1f),
                    style = MimuTheme.body(12.sp, MimuTheme.TextSecondary),
                    textAlign = TextAlign.Center
                )
                // 0.11.4：设置入口（MIMUX 样式之前得先退回曲库才找得到设置）
                val settingsContext = androidx.compose.ui.platform.LocalContext.current
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable {
                            settingsContext.startActivity(
                                android.content.Intent(settingsContext, SettingsActivity::class.java)
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_settings),
                        contentDescription = "设置",
                        modifier = Modifier.size(18.dp),
                        tint = MimuTheme.TextPrimary
                    )
                }
                // 0.10.5：右上角三个点 → 应用音量浮层（0.10.8 改为 MIMUX 控件）
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { showVolume = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        // 0.10.8：改成喇叭图标，避免被当成「更多」
                        painter = painterResource(R.drawable.ic_volume),
                        contentDescription = "音量",
                        modifier = Modifier.size(18.dp),
                        tint = MimuTheme.TextPrimary
                    )
                }
            }

            // ── 封面（占满剩余空间，保证不同字号下都不挤）──
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(148.dp)
                        .graphicsLayer {
                            scaleX = coverScale
                            scaleY = coverScale
                        }
                        .shadow(16.dp, RoundedCornerShape(22.dp))
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFFE7EBF1))
                        // 0.10.6 修复：点封面 = 歌曲详情。
                        // 之前误改成「单击播放/暂停、双击下一首」，用户实测以为详情没了，明确要求改回。
                        .clickable {
                            ui.song?.let { s ->
                                context.startActivity(
                                    Intent(context, SongDetailsActivity::class.java).apply {
                                        putExtra(SongDetailsActivity.EXTRA_SONG_PATH, s.data)
                                    }
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    // 换歌时封面异步加载：Crossfade 避免从占位图硬切到新封面
                    Crossfade(
                        targetState = cover,
                        animationSpec = tween(320),
                        label = "coverFade"
                    ) { bmp ->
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
                                modifier = Modifier.size(52.dp),
                                tint = Color(0xFFB9C2CF)
                            )
                        }
                    }
                }
            }

            // ── 歌名 / 艺术家（换歌时重新淡入，避免文字「硬切」）──
            val textAlpha = remember(ui.song?.id) { Animatable(0f) }
            LaunchedEffect(ui.song?.id) { textAlpha.animateTo(1f, tween(320)) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = textAlpha.value
                        translationY = (1f - textAlpha.value) * 8f
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = ui.song?.title?.ifBlank { "未知歌曲" } ?: "未在播放",
                    style = MimuTheme.body(19.sp, MimuTheme.TextPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    // 0.10.5：倒放准备期间在艺术家位置显示进度（preparePercent = -1 表示未在准备）
                    text = if (ui.preparePercent >= 0) {
                        "倒放准备 ${ui.preparePercent}%"
                    } else {
                        ui.song?.artist?.ifBlank { "未知艺术家" } ?: ""
                    },
                    style = MimuTheme.body(
                        12.sp,
                        if (ui.preparePercent >= 0) MimuTheme.Primary else MimuTheme.TextSecondary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(10.dp))

            // ── 进度：可拖动（拖动时只更新本地预览，松手才下发 seek）──
            MimuxSeekBar(
                progress = progress,
                onScrub = { dragProgress = it },
                onCommit = { value ->
                    dragProgress = null
                    if (duration > 0) {
                        MusicService.send(context, MusicService.ACTION_SEEK) {
                            putExtra(MusicService.EXTRA_SEEK_MS, (value * duration).toLong())
                        }
                    }
                }
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatTime(shownPosition),
                    style = MimuTheme.body(11.sp, MimuTheme.TextSecondary)
                )
                Text(
                    text = if (duration > 0) formatTime(duration) else "--:--",
                    style = MimuTheme.body(11.sp, MimuTheme.TextSecondary)
                )
            }

            Spacer(Modifier.height(6.dp))

            // ── 主控制：上一首 / 播放暂停 / 下一首 ──
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoundControl(R.drawable.ic_prev, 42.dp) {
                    MusicService.send(context, MusicService.ACTION_PREV)
                }
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier
                        .size(60.dp)
                        .shadow(10.dp, CircleShape)
                        .clip(CircleShape)
                        .background(MimuTheme.Primary)
                        .clickable {
                            MusicService.send(context, MusicService.ACTION_TOGGLE)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(
                            if (ui.playing) R.drawable.ic_pause else R.drawable.ic_play
                        ),
                        contentDescription = if (ui.playing) "暂停" else "播放",
                        modifier = Modifier.size(28.dp),
                        tint = Color.White
                    )
                }
                Spacer(Modifier.width(20.dp))
                RoundControl(R.drawable.ic_next, 42.dp) {
                    MusicService.send(context, MusicService.ACTION_NEXT)
                }
            }

            Spacer(Modifier.height(10.dp))

            // ── 快捷药丸：模式 / 倍速 / 倒放 / 歌词 ──
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                QuickPill(text = modeLabel(ui.mode), active = false, modifier = Modifier.weight(1f)) {
                    MusicService.send(context, MusicService.ACTION_MODE)
                }
                QuickPill(text = speedLabel(ui.speed), active = ui.speed < 0f, modifier = Modifier.weight(1f)) {
                    // 0.10.6：点一下打开 Compose 版倍速弹层（miuix 风格：滑杆 + 数字输入框）
                    showSpeed = true
                }
                QuickPill(text = "倒放", active = ui.speed < 0f, modifier = Modifier.weight(1f)) {
                    // 开启倒放前先确认应用音量不是 0，否则听起来像「倒放坏了」
                    if (ui.speed < 0f || !warnIfMuted(context)) {
                        MusicService.send(context, MusicService.ACTION_REVERSE)
                    }
                }
                QuickPill(text = "词", active = showLyrics, modifier = Modifier.weight(0.8f)) {
                    showLyrics = !showLyrics
                }
            }
        }

        // ── 歌词面板（0.10.5）：全量歌词，可滚动，当前行高亮并自动居中 ──
        if (lyricAlpha > 0.01f) {
            val listState = rememberLazyListState()
            LaunchedEffect(showLyrics, lyricIndex) {
                if (showLyrics && lyricIndex >= 0) {
                    // 当前行放到屏幕中上部（上面留 2 行上下文），和常见播放器一致
                    listState.animateScrollToItem((lyricIndex - 2).coerceAtLeast(0))
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xF7FFFFFF))
                    .graphicsLayer { alpha = lyricAlpha }
                    // 0.10.8 修复：歌词面板是整页浮层，必须吃掉未被歌词行接住的点击，
                    // 否则收起动画期间点到空白会把触摸透传给底下的播放/切歌按钮。
                    .pointerInput(Unit) { detectTapGestures { } }
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .graphicsLayer { translationY = (1f - lyricAlpha) * 18f }
                ) {
                    // 顶栏：歌名 + 收起
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = ui.song?.title?.ifBlank { "歌词" } ?: "歌词",
                            modifier = Modifier.weight(1f),
                            style = MimuTheme.body(12.sp, MimuTheme.TextSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "收起",
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showLyrics = false }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MimuTheme.body(10.sp, MimuTheme.Primary)
                        )
                    }

                    if (lyrics.isEmpty()) {
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            if (lyricsLoading) {
                                // 在线歌词要依次尝试多家，先明确告诉用户「正在获取」
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "正在获取歌词…",
                                        style = MimuTheme.body(12.sp, MimuTheme.TextSecondary)
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    LyricProgressBar()
                                }
                            } else {
                                Text(
                                    text = "未找到歌词\n可将同名 .lrc 放在歌曲同目录，或联网自动查询",
                                    style = MimuTheme.body(12.sp, MimuTheme.TextSecondary),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            itemsIndexed(lyrics) { index, line ->
                                val isCurrent = index == lyricIndex
                                // 当前行切换时字号与颜色缓动，避免逐行「跳变」
                                val lyricSize by animateFloatAsState(
                                    targetValue = if (isCurrent) 16f else 12f,
                                    animationSpec = tween(220),
                                    label = "lyricSize$index"
                                )
                                val lyricColor by animateColorAsState(
                                    targetValue = if (isCurrent) lyricAccent else Color(0xFF9AA0AA),
                                    animationSpec = tween(260),
                                    label = "lyricColor$index"
                                )
                                Text(
                                    text = line.text.ifBlank { " " },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (line.timeMs != null) {
                                                Modifier.clickable {
                                                    // 0.10.5 修复：跳转用**原始时间戳**。
                                                    // 高亮时会再加 lyricOffset，这里再加会算两次，表现为点一句跳到上上一句。
                                                    val target = (line.timeMs ?: 0L).coerceAtLeast(0L)
                                                    MusicService.send(context, MusicService.ACTION_SEEK) {
                                                        putExtra(MusicService.EXTRA_SEEK_MS, target)
                                                    }
                                                }
                                            } else Modifier
                                        )
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    style = MimuTheme.body(
                                        lyricSize.sp,
                                        // 当前行用封面主色（没有封面 / 太暗太浅时是 MIMUX 主色）
                                        lyricColor
                                    ),
                                    textAlign = TextAlign.Center,
                                    maxLines = if (isCurrent) 3 else 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 底部：歌词校正（按歌曲记忆）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CalibChip("提前 0.5s") { adjustLyricOffset(500) }
                        Text(
                            text = offsetLabel(lyricOffset),
                            modifier = Modifier.padding(horizontal = 8.dp),
                            style = MimuTheme.body(11.sp, MimuTheme.Primary)
                        )
                        CalibChip("延后 0.5s") { adjustLyricOffset(-500) }
                    }
                    if (lyricOffset != 0) {
                        Text(
                            text = "点此复位",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { adjustLyricOffset(-lyricOffset) },
                            style = MimuTheme.body(9.sp, MimuTheme.TextSecondary),
                            textAlign = TextAlign.Center
                        )
                    }
                    Text(
                        text = "点歌词可跳转 · 校正按歌曲记忆",
                        modifier = Modifier.fillMaxWidth(),
                        style = MimuTheme.body(9.sp, Color(0xFFC5CAD3)),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // ── 音量弹层（0.11.6：MIMUX 样式改用官方 WindowBottomSheet）──
        if (showVolume) {
            MimuxVolumeSheet(onDismiss = { showVolume = false })
        }

        // ── 倍速弹层（0.11.6：MIMUX 样式改用官方 WindowBottomSheet）──
        if (showSpeed) {
            MimuxSpeedSheet(
                current = kotlin.math.abs(ui.speed),
                onDismiss = { showSpeed = false },
                onApply = { target ->
                    showSpeed = false
                    MusicService.send(context, MusicService.ACTION_SET_SPEED) {
                        putExtra(MusicService.EXTRA_SPEED_VALUE, target)
                    }
                }
            )
        }
    }
}

// ── 封面取主色（歌词配色跟随封面）────────────────────────────────────────────

/** 封面横向 / 纵向各抽约 16 个点 */
private const val SAMPLE_GRID = 16

/** 色相分桶数：12 个桶，每个桶占 30° */
private const val HUE_BUCKETS = 12

/** 主色 HSV 明度低于它算「太暗」（纯黑封面的高亮会失去强调感） */
private const val MIN_VALUE = 0.30f

/** 主色相对亮度高于它算「太浅」（在白色歌词面板上看不清） */
private const val MAX_LUMA = 0.80f

/**
 * 从封面位图提取主色，给歌词「当前行」上色；拿不到合适颜色时返回 null。
 *
 * 做法：按约 16×16 网格抽样，每个像素按色相分到 12 个桶里，按「饱和度 × 明度」加权累加，
 * 取总分最高的桶做加权平均 —— 比单纯取像素平均更不容易被大面积背景带偏，
 * 也只用 Bitmap.getPixel 和 android.graphics.Color，不需要新依赖。
 *
 * 返回 null 的情况：没有有效像素（整张透明 / 全灰），或颜色太暗 / 太浅。
 * 调用方回退到原有主色。
 */
private fun dominantCoverColor(bitmap: Bitmap): Color? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null
    val stepX = maxOf(1, width / SAMPLE_GRID)
    val stepY = maxOf(1, height / SAMPLE_GRID)
    val hsv = FloatArray(3)
    val weights = FloatArray(HUE_BUCKETS)
    val reds = FloatArray(HUE_BUCKETS)
    val greens = FloatArray(HUE_BUCKETS)
    val blues = FloatArray(HUE_BUCKETS)
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val pixel = bitmap.getPixel(x, y)
            // 半透明以下的像素不参与
            if ((pixel ushr 24) >= 0x40) {
                android.graphics.Color.colorToHSV(pixel, hsv)
                val weight = hsv[1] * hsv[2]
                if (weight > 0f) {
                    val bucket = (hsv[0] / 360f * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
                    weights[bucket] += weight
                    reds[bucket] += ((pixel shr 16) and 0xFF) * weight
                    greens[bucket] += ((pixel shr 8) and 0xFF) * weight
                    blues[bucket] += (pixel and 0xFF) * weight
                }
            }
            x += stepX
        }
        y += stepY
    }
    var best = -1
    for (i in 0 until HUE_BUCKETS) {
        if (best < 0 || weights[i] > weights[best]) best = i
    }
    if (best < 0 || weights[best] <= 0f) return null
    val total = weights[best]
    val r = reds[best] / total
    val g = greens[best] / total
    val b = blues[best] / total
    val maxChannel = maxOf(r, g, b)
    val luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    if (maxChannel / 255f < MIN_VALUE || luma > MAX_LUMA) return null
    return Color(r / 255f, g / 255f, b / 255f)
}

/** 圆形次级控制键（上一首 / 下一首） */
@Composable
private fun RoundControl(iconRes: Int, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xCCFFFFFF))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(size * 0.46f),
            tint = MimuTheme.TextPrimary
        )
    }
}

/** 快捷药丸（模式 / 倍速 / 倒放 / 歌词）：选中态用主色实底 */
@Composable
private fun QuickPill(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // 用 0→1 的插值 + lerp 手动混色：只依赖 animation-core，不引 compose-animation
    val activeF by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(220),
        label = "pillFactor"
    )
    val bg = androidx.compose.ui.graphics.lerp(Color(0xCCFFFFFF), MimuTheme.Primary, activeF)
    val fg = androidx.compose.ui.graphics.lerp(MimuTheme.TextSecondary, Color.White, activeF)
    Box(
        modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MimuTheme.body(11.sp, fg),
            maxLines = 1
        )
    }
}

/**
 * 自绘进度条：细轨道 + 主色已播段 + 白色描边圆点。
 * 拖动过程中只回调 [onScrub]（本地预览），松手才回调 [onCommit] —— 避免拖动时
 * 每帧都往 Service 发 seek 指令。
 */
@Composable
private fun MimuxSeekBar(
    progress: Float,
    onScrub: (Float) -> Unit,
    onCommit: (Float) -> Unit
) {
    var widthPx by remember { mutableStateOf(1f) }
    var lastValue by remember { mutableStateOf(progress) }

    Box(
        Modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val v = (offset.x / widthPx).coerceIn(0f, 1f)
                        lastValue = v
                        onScrub(v)
                    },
                    onDrag = { change, _ ->
                        val v = (change.position.x / widthPx).coerceIn(0f, 1f)
                        lastValue = v
                        onScrub(v)
                    },
                    onDragEnd = { onCommit(lastValue) },
                    onDragCancel = { onCommit(lastValue) }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            widthPx = size.width
            val centerY = size.height / 2f
            val trackHeight = 5.dp.toPx()
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            // 轨道
            drawRoundRect(
                color = Color(0x33000000),
                topLeft = Offset(0f, centerY - trackHeight / 2f),
                size = Size(size.width, trackHeight),
                cornerRadius = radius
            )
            // 已播段
            if (progress > 0f) {
                drawRoundRect(
                    color = MimuTheme.Primary,
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width * progress.coerceIn(0f, 1f), trackHeight),
                    cornerRadius = radius
                )
            }
            // 拖拽圆点
            val thumbX = (size.width * progress.coerceIn(0f, 1f))
                .coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
            drawCircle(color = Color.White, radius = 6.dp.toPx(), center = Offset(thumbX, centerY))
            drawCircle(
                color = MimuTheme.Primary,
                radius = 6.dp.toPx(),
                center = Offset(thumbX, centerY),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            )
        }
    }
}

/** 歌词校正小药丸 */
@Composable
private fun CalibChip(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14000000))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(text = text, style = MimuTheme.body(10.sp, MimuTheme.TextPrimary))
    }
}

private fun offsetLabel(ms: Int): String =
    if (ms == 0) "未校正" else String.format(Locale.US, "%+.1fs", ms / 1000f)

private fun modeLabel(mode: PlayMode): String = when (mode) {
    PlayMode.ORDER -> "顺序"
    PlayMode.LOOP -> "循环"
    PlayMode.ONE -> "单曲"
    PlayMode.SHUFFLE -> "随机"
}

private fun speedLabel(speed: Float): String {
    val abs = kotlin.math.abs(speed)
    val text = String.format(Locale.US, "%.1fx", abs)
    return if (speed < 0f) "倒 $text" else text
}

private fun formatTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
}
