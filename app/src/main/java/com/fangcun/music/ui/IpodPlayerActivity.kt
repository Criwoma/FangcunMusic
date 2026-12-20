package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.fangcun.music.ui.compose.SpeedSheet
import com.fangcun.music.ui.compose.warnIfMuted
import java.util.Locale
import kotlin.math.atan2
import kotlinx.coroutines.launch

/**
 * iPod 播放页（0.10.5 整页重写，Compose）。
 *
 * ★ 为什么整页重写：上一版是 View + XML + 自绘 ClickWheelView 三件套拼出来的，
 *   轮盘区域判定、进度条、文字排版各写一套，真机上观感与交互都很糟。
 *   这一版按「经典 iPod Now Playing」重新画：
 *   - 白底黑字、一条细进度条、左图右文的曲目区；
 *   - 一个真正的点击转盘：上方 MENU、左右上一首/下一首、下方播放暂停、中心也是播放暂停；
 *   - 沿轮盘拖动 = 音量（右上角出现经典音量条）；
 *   - MENU 打开经典菜单：播放模式 / 倍速 / 倒放 / 歌词 / 返回列表。
 *
 * ★ 功能与另一个播放页（MIMUX）对齐：切歌、暂停、seek、模式、倍速（滑杆 0.5×–4×）、
 *   倒放、歌词都通过 MusicService 的广播协议走，不在页面里私存状态。
 *
 * ★ 封面手势（0.10.6，借鉴 Spotify 手表版）：单击播放暂停、双击下一首、长按进歌曲详情。
 */
class IpodPlayerActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    companion object {
        /** iPod 主菜单用它关闭本页（IpodHomeActivity 里有引用） */
        var instance: IpodPlayerActivity? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterAnim()
        // 0.11.6：设置里切换播放器样式后，播放页立即按新样式重开
        installStyleReload()
        instance = this
        setContent {
            IpodPlayerScreen(onExit = { finish() })
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}

private data class IpodUi(
    val song: Song? = null,
    val playing: Boolean = false,
    val position: Int = 0,
    val duration: Int = 0,
    val mode: PlayMode = PlayMode.LOOP,
    val speed: Float = 1f
)

private val IpodInk = Color(0xFF111114)
private val IpodSecondary = Color(0xFF7C7C82)
private val IpodTertiary = Color(0xFFA6A6AD)
private val IpodBlue = Color(0xFF3B82F6)
private val IpodWheel = Color(0xFFF5F5F7)
private val IpodWheelLine = Color(0xFFD9D9DE)

// combinedClickable 在离线缓存里较旧的 foundation 上仍标实验性，显式 OptIn，新旧版本都能编过
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IpodPlayerScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    var ui by remember { mutableStateOf(IpodUi()) }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var lyrics by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricsLoading by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    // 歌词校正偏移（毫秒，正 = 提前）：按歌曲路径持久化，换歌重新读取（与 MIMUX 页同一套）
    var lyricOffset by remember { mutableIntStateOf(0) }

    // 音量：轮盘拖动调系统媒体音量
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var volumeAcc by remember { mutableFloatStateOf(0f) }
    var showVolume by remember { mutableStateOf(false) }
    var volumeTick by remember { mutableIntStateOf(0) }
    // 顶栏电池跟随系统电量
    var batteryPercent by remember { mutableIntStateOf(100) }

    // 三页顺序：封面(0) → 播放器(1) → 歌词(2)，封面是初始页。
    // 用标准 Pager 顺序（从左到右），向左滑进入下一页；不依赖 reverseLayout。
    val pageCount = 3
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
    val scope = rememberCoroutineScope()

    fun goToPage(page: Int) {
        scope.launch { pagerState.animateScrollToPage(page.coerceIn(0, pageCount - 1)) }
    }

    BackHandler {
        when {
            showSpeed -> showSpeed = false
            showMenu -> showMenu = false
            showVolume -> showVolume = false
            pagerState.currentPage > 0 -> goToPage(pagerState.currentPage - 1)
            else -> onExit()
        }
    }

    // 进入页面先立即渲染；只有快照就是当前曲目时才套用，避免刚切歌时显示上一首
    LaunchedEffect(Unit) {
        val current = PlaylistManager.current
        current?.let { s ->
            ui = ui.copy(song = s, duration = s.duration.toInt())
        }
        MusicService.lastSnapshot
            ?.takeIf { current != null && it.song.data == current.data }
            ?.let { snap ->
                ui = IpodUi(snap.song, snap.playing, snap.position, snap.duration, snap.mode, snap.speed)
            }
    }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    MusicService.BROADCAST_STATE -> {
                        val song = intent.getSerializableExtra(MusicService.EXTRA_SONG) as? Song
                            ?: return
                        ui = IpodUi(
                            song = song,
                            playing = intent.getBooleanExtra(MusicService.EXTRA_PLAYING, false),
                            position = intent.getIntExtra(MusicService.EXTRA_POSITION, 0),
                            duration = intent.getIntExtra(MusicService.EXTRA_DURATION, 0),
                            mode = PlayMode.fromName(intent.getStringExtra(MusicService.EXTRA_MODE)),
                            speed = intent.getFloatExtra(MusicService.EXTRA_SPEED, 1f)
                        )
                    }
                    MusicService.BROADCAST_GLOBAL_STOP -> ui = ui.copy(playing = false)
                    Intent.ACTION_BATTERY_CHANGED -> batteryPercent = readBatteryPercent(intent)
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter().apply {
                addAction(MusicService.BROADCAST_STATE)
                addAction(MusicService.BROADCAST_GLOBAL_STOP)
                addAction(Intent.ACTION_BATTERY_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    LaunchedEffect(ui.song?.data) {
        cover = null
        lyrics = emptyList()
        lyricsLoading = false
        val song = ui.song ?: return@LaunchedEffect
        lyricOffset = LyricOffsetStore.offset(context, song.data)
        AlbumArtLoader.load(song) { bmp -> cover = bmp }
        lyricsLoading = true
        LyricsLoader.load(song) { data ->
            // 只接受当前曲目的结果，避免上一首的迟到回调套到下一首
            if (ui.song?.data == song.data) {
                lyrics = data.lines
                lyricsLoading = false
            }
        }
    }

    // 歌词「当前行」配色跟随封面（借鉴云腕音乐）：从封面提取主色，太暗 / 太浅时回退 iPod 墨色。
    // 封面最长边只有约 256px，抽 16×16 个像素算主色，主线程上开销可以忽略
    val lyricAccent = remember(cover) { cover?.let { dominantCoverColor(it) } } ?: IpodInk

    // 音量条 900ms 后自动消失：用 Compose 的帧时钟等待，不依赖 kotlinx-coroutines 的编译期可见性
    LaunchedEffect(volumeTick) {
        if (volumeTick > 0) {
            val start = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - start < 900L) {
                withFrameNanos { }
            }
            showVolume = false
        }
    }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(360, easing = FastOutSlowInEasing)) }

    val duration = ui.duration.coerceAtLeast(0)
    val progress = dragProgress
        ?: if (duration > 0) (ui.position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    fun adjustLyricOffset(delta: Int) {
        val path = ui.song?.data ?: return
        lyricOffset = (lyricOffset + delta)
            .coerceIn(-LyricOffsetStore.MAX_OFFSET_MS, LyricOffsetStore.MAX_OFFSET_MS)
        LyricOffsetStore.setOffset(context, path, lyricOffset)
    }

    val song = ui.song
    if (song == null) {
        Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
            Text("没有正在播放的歌曲", style = MimuTheme.body(13.sp, IpodSecondary))
        }
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        Column(Modifier.fillMaxSize()) {
            // ── 经典 Now Playing 顶栏：播放状态 + 标题 + 电池 ──
            IpodStatusBar(
                playing = ui.playing,
                batteryPercent = batteryPercent,
                onLyrics = { goToPage(2) }
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = enter.value
                        translationY = (1f - enter.value) * 18f
                    }
            ) { page ->
                // 翻页视差：当前页 0，两侧按偏移淡出并轻微缩放，滑动时更有层次
                val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val a = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
                            alpha = 1f - a * 0.30f
                            translationX = pageOffset * 12.dp.toPx()
                            val s = 1f - a * 0.035f
                            scaleX = s
                            scaleY = s
                        }
                ) {
                when (page) {
                    // ── 封面（第一页，初始页）──
                    0 -> Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.weight(0.35f))
                        // 播放时封面轻微呼吸（0.10.13），与 MIMUX 页保持一致的观感
                        val breath = rememberInfiniteTransition(label = "ipodBreath")
                        val breathScale by breath.animateFloat(
                            initialValue = 0.994f,
                            targetValue = 1.012f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(3200, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "ipodCoverScale"
                        )
                        val coverBreath = if (ui.playing) breathScale else 1f
                        Box(
                            Modifier
                                .size(280.dp)
                                .graphicsLayer {
                                    scaleX = coverBreath
                                    scaleY = coverBreath
                                }
                                .shadow(4.dp, RoundedCornerShape(6.dp))
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFF1F1F4))
                                .border(1.dp, Color(0xFFE3E3E8), RoundedCornerShape(6.dp))
                                .combinedClickable(
                                    onClick = { MusicService.send(context, MusicService.ACTION_TOGGLE) },
                                    onDoubleClick = { MusicService.send(context, MusicService.ACTION_NEXT) },
                                    onLongClick = {
                                        context.startActivity(
                                            android.content.Intent(context, SongDetailsActivity::class.java).apply {
                                                putExtra(SongDetailsActivity.EXTRA_SONG_PATH, song.data)
                                            }
                                        )
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            // 换歌时封面异步加载：淡入新图，避免占位图硬切
                            Crossfade(
                                targetState = cover,
                                animationSpec = tween(320),
                                label = "ipodCover"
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
                                        modifier = Modifier.size(64.dp),
                                        tint = IpodTertiary
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier
                                .padding(top = 2.dp)
                                .width(230.dp)
                                .height(8.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0x14000000), Color.Transparent)
                                    ),
                                    RoundedCornerShape(0.dp, 0.dp, 5.dp, 5.dp)
                                )
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = song.title.ifBlank { "未知歌曲" },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { goToPage(2) },
                            style = MimuTheme.body(20.sp, IpodInk)
                                .copy(fontWeight = FontWeight.SemiBold),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist.ifBlank { "未知艺术家" },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { goToPage(2) },
                            style = MimuTheme.body(13.sp, IpodSecondary),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (song.album.isNotBlank()) {
                            Text(
                                text = song.album,
                                modifier = Modifier.fillMaxWidth(),
                                style = MimuTheme.body(10.sp, IpodTertiary),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "向左滑 · 播放器",
                            style = MimuTheme.body(9.5.sp, IpodTertiary)
                        )
                    }

                    // ── 转盘播放器（中间，索引 1）──
                    1 -> Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = song.title.ifBlank { "未知歌曲" },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { goToPage(2) },
                            style = MimuTheme.body(18.sp, IpodInk)
                                .copy(fontWeight = FontWeight.SemiBold),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist.ifBlank { "未知艺术家" },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { goToPage(2) },
                            style = MimuTheme.body(11.5.sp, IpodSecondary),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (song.album.isNotBlank()) {
                            Text(
                                text = song.album,
                                modifier = Modifier.fillMaxWidth(),
                                style = MimuTheme.body(9.5.sp, IpodTertiary),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .height(1.dp)
                                .background(Color(0xFFEDEDF0))
                        )
                        Box(Modifier.padding(top = 4.dp)) {
                            IpodSeekBar(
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
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = formatTime((progress * duration).toInt()),
                                style = MimuTheme.body(10.sp, IpodSecondary)
                            )
                            // 经典 iPod：右侧是剩余时间（带负号）
                            Text(
                                text = if (duration > 0) {
                                    "-" + formatTime(
                                        (duration - (progress * duration).toInt()).coerceAtLeast(0)
                                    )
                                } else {
                                    "--:--"
                                },
                                style = MimuTheme.body(10.sp, IpodSecondary)
                            )
                        }
                        // 轮盘按可用高度自适应：固定 238dp 在 368×448 方屏上会被底部页码点裁掉，
                        // 连底部的播放/暂停键都会点不到。这里用剩余高度做上限。
                        BoxWithConstraints(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val wheelSize = if (maxHeight < 238.dp) maxHeight else 238.dp
                            ClickWheel(
                                diameter = wheelSize,
                                playing = ui.playing,
                                onMenu = { showMenu = true },
                                // 长按 MENU = 直接返回歌曲列表（菜单里也有「返回列表」）
                                onMenuLongPress = onExit,
                                onPrev = { MusicService.send(context, MusicService.ACTION_PREV) },
                                onNext = { MusicService.send(context, MusicService.ACTION_NEXT) },
                                onPlayPause = { MusicService.send(context, MusicService.ACTION_TOGGLE) },
                                onVolume = { delta ->
                                    volumeAcc += delta
                                    val step = (volumeAcc / 30f).toInt()
                                    if (step != 0) {
                                        val next = (volume + step).coerceIn(0, maxVolume)
                                        if (next != volume) {
                                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                            volume = next
                                            showVolume = true
                                            volumeTick++
                                        }
                                        volumeAcc -= step * 30f
                                    }
                                }
                            )
                        }
                    }

                    // ── 歌词（第三页，索引 2）──
                    else -> {
                        val listState = rememberLazyListState()
                        val cur = remember(lyrics, ui.position, lyricOffset) {
                            val pos = ui.position.toLong() + lyricOffset
                            lyrics.indexOfLast { it.timeMs != null && it.timeMs <= pos }
                        }
                        LaunchedEffect(cur, pagerState.currentPage) {
                            if (pagerState.currentPage == 2 && cur >= 0) {
                                listState.animateScrollToItem((cur - 2).coerceAtLeast(0))
                            }
                        }
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = song.title.ifBlank { "歌词" },
                                modifier = Modifier.fillMaxWidth(),
                                style = MimuTheme.body(12.sp, IpodSecondary),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (lyrics.isEmpty()) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (lyricsLoading) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = "正在获取歌词…",
                                                style = MimuTheme.body(12.sp, IpodSecondary)
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            LyricProgressBar(color = IpodInk)
                                        }
                                    } else {
                                        Text(
                                            text = "未找到歌词\n可将同名 .lrc 放在歌曲同目录，或联网自动查询",
                                            style = MimuTheme.body(12.sp, IpodSecondary),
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
                                    contentPadding = PaddingValues(vertical = 6.dp)
                                ) {
                                    itemsIndexed(lyrics) { index, line ->
                                        val isCurrent = index == cur
                                        // 当前行字号 / 颜色缓动，滚动时歌词不再一格格跳
                                        val lineSize by animateFloatAsState(
                                            targetValue = if (isCurrent) 16f else 12f,
                                            animationSpec = tween(220),
                                            label = "ipodLyricSize$index"
                                        )
                                        val lineColor by animateColorAsState(
                                            targetValue = if (isCurrent) lyricAccent else IpodTertiary,
                                            animationSpec = tween(260),
                                            label = "ipodLyricColor$index"
                                        )
                                        Text(
                                            text = line.text.ifBlank { " " },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    if (line.timeMs != null) {
                                                        Modifier.clickable {
                                                            MusicService.send(context, MusicService.ACTION_SEEK) {
                                                                putExtra(
                                                                    MusicService.EXTRA_SEEK_MS,
                                                                    (line.timeMs ?: 0L).coerceAtLeast(0L)
                                                                )
                                                            }
                                                        }
                                                    } else Modifier
                                                )
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            style = MimuTheme.body(
                                                lineSize.sp,
                                                lineColor
                                            ),
                                            textAlign = TextAlign.Center,
                                            maxLines = if (isCurrent) 3 else 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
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
                                    style = MimuTheme.body(11.sp, IpodInk)
                                )
                                CalibChip("延后 0.5s") { adjustLyricOffset(-500) }
                            }
                            if (lyricOffset != 0) {
                                Text(
                                    text = "点此复位",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { adjustLyricOffset(-lyricOffset) },
                                    style = MimuTheme.body(9.sp, IpodSecondary),
                                    textAlign = TextAlign.Center
                                )
                            }
                            Text(
                                text = "点歌词可跳转 · 校正按歌曲记忆",
                                modifier = Modifier.fillMaxWidth(),
                                style = MimuTheme.body(9.sp, IpodTertiary),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                }
            }

            // 页码点：从左到右 = 封面 / 播放器 / 歌词
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (i in 0 until pageCount) {
                    val active = i == pagerState.currentPage
                    // 页码点可点：直接跳到对应页（点击区域 18dp，避免小点难点中）
                    // 激活点用 220ms 缓动放大 / 变色，翻页时更顺滑
                    val dotSize by animateDpAsState(
                        targetValue = if (active) 7.dp else 4.dp,
                        animationSpec = tween(220),
                        label = "dotSize$i"
                    )
                    val dotColor by animateColorAsState(
                        targetValue = if (active) IpodInk else IpodWheelLine,
                        animationSpec = tween(220),
                        label = "dotColor$i"
                    )
                    Box(
                        Modifier
                            .padding(horizontal = 2.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable { goToPage(i) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }
            }
        }

        // ── 音量提示：居中浮层 + 百分比（0.10.6；0.10.13 淡入淡出）──
        AnimatedVisibility(
            visible = showVolume,
            enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.92f, animationSpec = tween(160)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.96f, animationSpec = tween(160))
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xF2FFFFFF))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "音量 ${volume * 100 / maxVolume}%",
                        style = MimuTheme.body(12.sp, IpodInk)
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (i in 0 until maxVolume) {
                            Box(
                                Modifier
                                    .padding(end = 2.dp)
                                    .width(9.dp)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(if (i < volume) IpodInk else Color(0xFFDCDCE1))
                            )
                        }
                    }
                }
            }
        }

        // ── 经典菜单 ──
        if (showMenu) {
            ClassicMenu(
                ui = ui,
                onClose = { showMenu = false },
                onMode = {
                    MusicService.send(context, MusicService.ACTION_MODE)
                    showMenu = false
                },
                onSpeed = {
                    // 0.10.6：关菜单，弹 Compose 版倍速弹层（miuix 风格：滑杆 + 数字输入框）
                    showMenu = false
                    showSpeed = true
                },
                onReverse = {
                    showMenu = false
                    // 开启倒放前先确认应用音量不是 0，否则听起来像「倒放坏了」
                    if (ui.speed < 0f || !warnIfMuted(context)) {
                        MusicService.send(context, MusicService.ACTION_REVERSE)
                    }
                },
                onEq = {
                    showMenu = false
                    context.startActivity(android.content.Intent(context, EqActivity::class.java))
                },
                onSettings = {
                    showMenu = false
                    context.startActivity(android.content.Intent(context, SettingsActivity::class.java))
                },
                onLyrics = {
                    showMenu = false
                    goToPage(2)
                },
                onDetails = {
                    showMenu = false
                    context.startActivity(
                        android.content.Intent(context, SongDetailsActivity::class.java).apply {
                            putExtra(SongDetailsActivity.EXTRA_SONG_PATH, song.data)
                        }
                    )
                },
                onExit = onExit
            )
        }

        // ── 歌词层：三行（上一行 / 当前行 / 下一行） ──
        // ── 倍速弹层（0.10.6：Compose 版，替代 View 版 SpeedPickerDialog）──
        // 本页没有套 MimuTheme，弹层里的 miuix 控件需要 MiuixTheme 取色，所以只在弹层外包一层 Wrap
        if (showSpeed) {
            MimuTheme.Wrap {
                SpeedSheet(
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
}

/** 从电池广播里取百分比；拿不到时按满电显示，避免顶栏出现空电池 */
private fun readBatteryPercent(intent: Intent?): Int {
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    return if (level >= 0 && scale > 0) level * 100 / scale else 100
}

/**
 * 经典 iPod Now Playing 顶栏（参考 iPod.js / iPod Classic）：
 * 左侧播放/暂停小图标 + Now Playing，右侧电池，底部分隔线。
 */
@Composable
private fun IpodStatusBar(
    playing: Boolean,
    batteryPercent: Int,
    onLyrics: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(29.dp)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFFBFBFD), Color(0xFFE9E9EE))
                )
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 顶栏状态图标：播放中显示三根动态音柱（0.10.16），暂停时仍画暂停双竖条
        val statusEq = rememberInfiniteTransition(label = "statusEq")
        val eq1 by statusEq.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(520, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "eq1"
        )
        val eq2 by statusEq.animateFloat(
            initialValue = 0.6f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(430, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "eq2"
        )
        val eq3 by statusEq.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(610, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "eq3"
        )
        Canvas(Modifier.size(9.dp, 10.dp)) {
            if (playing) {
                val barW = size.width * 0.2f
                for ((i, hgt) in listOf(eq1, eq2, eq3).withIndex()) {
                    val barH = (size.height * hgt).coerceAtLeast(size.height * 0.12f)
                    drawRoundRect(
                        Color(0xFF4A4A50),
                        topLeft = Offset(size.width * (0.12f + i * 0.3f), size.height - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(0.8.dp.toPx(), 0.8.dp.toPx())
                    )
                }
            } else {
                val barW = size.width * 0.22f
                drawRoundRect(
                    Color(0xFF4A4A50),
                    topLeft = Offset(size.width * 0.28f, 0f),
                    size = Size(barW, size.height),
                    cornerRadius = CornerRadius(1f, 1f)
                )
                drawRoundRect(
                    Color(0xFF4A4A50),
                    topLeft = Offset(size.width * 0.62f, 0f),
                    size = Size(barW, size.height),
                    cornerRadius = CornerRadius(1f, 1f)
                )
            }
        }
        Spacer(Modifier.width(5.dp))
        Text(
            text = "Now Playing",
            style = MimuTheme.body(11.sp, IpodSecondary)
                .copy(letterSpacing = 0.3.sp)
        )
        Spacer(Modifier.weight(1f))
        if (onLyrics != null) {
            Text(
                text = "歌词",
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onLyrics)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                style = MimuTheme.body(10.sp, IpodBlue)
            )
            Spacer(Modifier.width(4.dp))
        }
        BatteryIcon(percent = batteryPercent)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(0xFFD6D6DC))
    )
}

/** 顶栏电池：外框 + 80% 电量 + 右侧正极 */
@Composable
private fun BatteryIcon(percent: Int) {
    Canvas(Modifier.size(26.dp, 13.dp)) {
        val ratio = (percent.coerceIn(0, 100) / 100f).coerceAtLeast(0.04f)
        val stroke = 1.dp.toPx()
        val bodyW = size.width - 2.5.dp.toPx()
        val top = 1.5.dp.toPx()
        val bodyH = size.height - 3.dp.toPx()
        drawRoundRect(
            color = Color(0x66000000),
            topLeft = Offset(0f, top),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(stroke)
        )
        drawRoundRect(
            color = Color(0xFF4A4A50),
            topLeft = Offset(stroke * 1.8f, top + stroke * 1.8f),
            size = Size((bodyW - stroke * 3.6f) * ratio, bodyH - stroke * 3.6f),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
        )
        drawRoundRect(
            color = Color(0x66000000),
            topLeft = Offset(bodyW + 0.6.dp.toPx(), size.height * 0.33f),
            size = Size(1.8.dp.toPx(), size.height * 0.34f),
            cornerRadius = CornerRadius(0.9.dp.toPx(), 0.9.dp.toPx())
        )
    }
}

/** 经典点击转盘：上 MENU / 右下一首 / 左上一首 / 下播放暂停；沿环拖动调音量 */
@Composable
private fun ClickWheel(
    diameter: Dp,
    playing: Boolean,
    onMenu: () -> Unit,
    onMenuLongPress: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
    onVolume: (Float) -> Unit
) {
    Box(
        Modifier
            .size(diameter)
            .pointerInput(Unit) {
                // 一个手势入口同时处理「点按」和「沿环拖动调音量」。
                // 横向意图（左右滑）不消费事件，留给外层 HorizontalPager 翻页；
                // 纵向 / 绕环拖动才消费，避免转盘把翻页手势吃掉。
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = SystemClock.elapsedRealtime()
                    val side = size.width.toFloat()
                    val center = Offset(side / 2f, side / 2f)
                    val downVec = down.position - center
                    val inCenter = downVec.getDistance() < side * 0.19f
                    var lastAngle = angleOf(down.position, side)
                    var dragging = false
                    var horizontal = false
                    var released = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            released = true
                            break
                        }
                        if (!dragging) {
                            val moved = (change.position - down.position).getDistance()
                            if (moved > viewConfiguration.touchSlop) {
                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                // 只有非常「正」的横滑（偏离水平约 18° 以内）才交给 Pager 翻页。
                                // 阈值原来是 1.2，稍微斜一点就翻页，转盘几乎没法用；3.0 后
                                // 绕环拖动 / 斜向拖动都会留在转盘上调音量。
                                if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 3.0f) {
                                    // 横向滑动：交还给外层 Pager，不消费
                                    horizontal = true
                                    break
                                }
                                dragging = true
                                lastAngle = angleOf(change.position, side)
                            }
                        } else {
                            val a = angleOf(change.position, side)
                            var delta = a - lastAngle
                            if (delta > 180f) delta -= 360f
                            if (delta < -180f) delta += 360f
                            lastAngle = a
                            if (!inCenter) onVolume(delta)
                            change.consume()
                        }
                    }
                    if (!dragging && !horizontal && released) {
                        when {
                            inCenter -> onPlayPause()
                            else -> {
                                val deg = ((Math.toDegrees(atan2(downVec.y, downVec.x).toDouble()) + 360) % 360).toFloat()
                                when {
                                    deg < 45f || deg >= 315f -> onNext()      // 右
                                    deg < 135f -> onPlayPause()               // 下
                                    deg < 225f -> onPrev()                    // 左
                                    // 上：轻点开菜单，长按（≥600ms）直接返回歌曲列表
                                    else -> if (SystemClock.elapsedRealtime() - downTime >= 600L) {
                                        onMenuLongPress()
                                    } else {
                                        onMenu()
                                    }
                                }
                            }
                        }
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(Color(0x14000000), r * 0.99f, center + Offset(0f, 2f.dp.toPx()))
            drawCircle(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFFFFFFFF), Color(0xFFE9E9EF)),
                    startY = center.y - r,
                    endY = center.y + r
                ),
                radius = r * 0.99f
            )
            drawCircle(IpodWheelLine, r * 0.99f, style = Stroke(1.dp.toPx()))
            val inner = r * 0.34f
            drawCircle(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFFFFFFFF), Color(0xFFF0F0F4)),
                    startY = center.y - inner,
                    endY = center.y + inner
                ),
                radius = inner
            )
            drawCircle(IpodWheelLine, inner, style = Stroke(1.dp.toPx()))
        }
        Text(
            "MENU",
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = diameter * 0.07f),
            style = MimuTheme.body(11.sp, IpodSecondary)
                .copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
        )
        Icon(
            painter = painterResource(R.drawable.ic_prev),
            contentDescription = "上一首",
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = diameter * 0.075f)
                .size(22.dp),
            tint = IpodSecondary
        )
        Icon(
            painter = painterResource(R.drawable.ic_next),
            contentDescription = "下一首",
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = diameter * 0.075f)
                .size(22.dp),
            tint = IpodSecondary
        )
        // 播放/暂停图标 180ms 交叉淡化，避免点击时硬切
        Crossfade(
            targetState = playing,
            animationSpec = tween(180),
            label = "wheelPlay",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = diameter * 0.06f)
        ) { p ->
            Icon(
                painter = painterResource(if (p) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = if (p) "暂停" else "播放",
                modifier = Modifier.size(21.dp),
                tint = IpodSecondary
            )
        }
        // 中心键保持空白（经典 iPod 的 Select），不放第二个播放图标：
        // 之前中心 + 环底部各有一个播放键，看起来像「下面还有一个播放键」。
    }
}

private fun angleOf(offset: Offset, side: Float): Float {
    val dx = offset.x - side / 2f
    val dy = offset.y - side / 2f
    return Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
}

/** 歌词校正小药丸（与 MIMUX 页同款） */
@Composable
private fun CalibChip(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x14000000))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(text = text, style = MimuTheme.body(10.sp, IpodInk))
    }
}

private fun offsetLabel(ms: Int): String =
    if (ms == 0) "未校正" else String.format(Locale.US, "%+.1fs", ms / 1000f)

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

/** 经典 iPod 菜单（MENU 键呼出） */
@Composable
private fun ClassicMenu(
    ui: IpodUi,
    onClose: () -> Unit,
    onMode: () -> Unit,
    onSpeed: () -> Unit,
    onReverse: () -> Unit,
    onLyrics: () -> Unit,
    onDetails: () -> Unit,
    onEq: () -> Unit,
    onSettings: () -> Unit,
    onExit: () -> Unit
) {
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(200)) }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.White)
            .graphicsLayer { alpha = enter.value }
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = "iPod",
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            style = MimuTheme.body(12.sp, IpodBlue),
            textAlign = TextAlign.Center
        )
        IpodMenuRow("播放模式", modeLabel(ui.mode), onMode)
        IpodMenuRow("倍速", speedText(ui.speed), onSpeed)
        IpodMenuRow("倒放", if (ui.speed < 0f) "已开启" else "关闭", onReverse)
        IpodMenuRow("歌词", "", onLyrics)
        IpodMenuRow("歌曲详情", "", onDetails)
        // 0.11.4：iPod 样式下原本没有任何入口能进设置 / 均衡器，这里补上
        IpodMenuRow("均衡器", "", onEq)
        IpodMenuRow("设置", "", onSettings)
        IpodMenuRow("返回列表", "", onExit)
    }
}

@Composable
private fun IpodMenuRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MimuTheme.body(13.sp, IpodInk))
        Spacer(Modifier.weight(1f))
        if (value.isNotBlank()) {
            Text(value, style = MimuTheme.body(11.sp, IpodSecondary))
            Spacer(Modifier.width(6.dp))
        }
        Text("›", style = MimuTheme.body(14.sp, IpodTertiary))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x12000000)))
}

/** 细进度条（可拖动 seek，松手提交） */
@Composable
private fun IpodSeekBar(
    progress: Float,
    onScrub: (Float) -> Unit,
    onCommit: (Float) -> Unit
) {
    var widthPx by remember { mutableStateOf(1f) }
    var last by remember { mutableStateOf(progress) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { off ->
                        val v = (off.x / widthPx).coerceIn(0f, 1f)
                        last = v
                        onScrub(v)
                    },
                    onDrag = { change, _ ->
                        val v = (change.position.x / widthPx).coerceIn(0f, 1f)
                        last = v
                        onScrub(v)
                    },
                    onDragEnd = { onCommit(last) },
                    onDragCancel = { onCommit(last) }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            widthPx = size.width
            val cy = size.height / 2f
            val h = 4.dp.toPx()
            drawRoundRect(
                color = Color(0xFFDCDCE1),
                topLeft = Offset(0f, cy - h / 2f),
                size = Size(size.width, h),
                cornerRadius = CornerRadius(h / 2f, h / 2f)
            )
            drawRoundRect(
                color = IpodInk,
                topLeft = Offset(0f, cy - h / 2f),
                size = Size(size.width * progress.coerceIn(0f, 1f), h),
                cornerRadius = CornerRadius(h / 2f, h / 2f)
            )
            val thumb = 4.5.dp.toPx()
            val x = (size.width * progress.coerceIn(0f, 1f)).coerceIn(thumb, size.width - thumb)
            drawCircle(Color.White, thumb, Offset(x, cy))
            drawCircle(IpodInk, thumb, Offset(x, cy), style = Stroke(2.dp.toPx()))
        }
    }
}

private fun modeLabel(mode: PlayMode): String = when (mode) {
    PlayMode.ORDER -> "顺序"
    PlayMode.LOOP -> "循环"
    PlayMode.ONE -> "单曲"
    PlayMode.SHUFFLE -> "随机"
}

private fun speedText(speed: Float): String {
    val abs = kotlin.math.abs(speed)
    val text = String.format(Locale.US, "%.2f×", abs)
    return if (speed < 0f) "倒放 $text" else text
}

private fun formatTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
}
