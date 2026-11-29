package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.data.LyricLine
import com.fangcun.music.data.LyricsLoader
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayMode
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.ui.compose.MimuTheme
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.roundToInt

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
 * ★ 功能与另外两个播放页对齐：切歌、暂停、seek、模式、倍速（滑杆 / 实验性输入）、
 *   倒放、歌词都通过 MusicService 的广播协议走，不在页面里私存状态。
 */
class IpodPlayerActivity : AppCompatActivity() {

    companion object {
        /** iPod 主菜单用它关闭本页（IpodHomeActivity 里有引用） */
        var instance: IpodPlayerActivity? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

@Composable
private fun IpodPlayerScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    var ui by remember { mutableStateOf(IpodUi()) }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var lyrics by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var showMenu by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableStateOf<Float?>(null) }

    // 音量：轮盘拖动调系统媒体音量
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var volumeAcc by remember { mutableFloatStateOf(0f) }
    var showVolume by remember { mutableStateOf(false) }
    var volumeTick by remember { mutableIntStateOf(0) }

    // 进入页面先立即渲染
    LaunchedEffect(Unit) {
        PlaylistManager.current?.let { s ->
            ui = ui.copy(song = s, duration = s.duration.toInt())
        }
        MusicService.lastSnapshot?.let { snap ->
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

    LaunchedEffect(ui.song?.data) {
        cover = null
        lyrics = emptyList()
        showLyrics = false
        val song = ui.song ?: return@LaunchedEffect
        AlbumArtLoader.load(song) { bmp -> cover = bmp }
        LyricsLoader.load(song) { data -> lyrics = data.lines }
    }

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
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .graphicsLayer {
                    alpha = enter.value
                    translationY = (1f - enter.value) * 18f
                }
        ) {
            // ── 经典顶栏：iPod + 电池 ──
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("iPod", style = MimuTheme.body(12.sp, IpodInk))
                Spacer(Modifier.weight(1f))
                Text("|||", style = MimuTheme.body(8.sp, IpodTertiary))
            }

            // ── 封面与歌曲信息居中（0.10.6：与 iPod 一致，不再左图右文）──
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .size(72.dp)
                        .shadow(1.dp, RoundedCornerShape(4.dp))
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFFEDEDF0))
                        .clickable {
                            context.startActivity(
                                android.content.Intent(context, SongDetailsActivity::class.java).apply {
                                    putExtra(SongDetailsActivity.EXTRA_SONG_PATH, song.data)
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = cover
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
                            modifier = Modifier.size(28.dp),
                            tint = IpodTertiary
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = song.title.ifBlank { "未知歌曲" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLyrics = true },
                    style = MimuTheme.body(14.sp, IpodInk),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist.ifBlank { "未知艺术家" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLyrics = true },
                    style = MimuTheme.body(11.sp, IpodSecondary),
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
            }

            // ── 进度条 ──
            Box(Modifier.padding(top = 12.dp)) {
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
                    style = MimuTheme.body(9.5.sp, IpodSecondary)
                )
                Text(
                    text = if (duration > 0) formatTime(duration) else "--:--",
                    style = MimuTheme.body(9.5.sp, IpodSecondary)
                )
            }

            Spacer(Modifier.weight(1f))

            // ── 点击转盘 ──
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                ClickWheel(
                    diameter = 206.dp,
                    playing = ui.playing,
                    onMenu = { showMenu = true },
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
            Spacer(Modifier.height(4.dp))
        }

        // ── 音量提示：居中浮层 + 百分比（0.10.6）──
        if (showVolume) {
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
                    showMenu = false
                    (context as? android.app.Activity)?.let { act ->
                        SpeedPickerDialog.show(act, kotlin.math.abs(ui.speed)) { target ->
                            MusicService.send(context, MusicService.ACTION_SET_SPEED) {
                                putExtra(MusicService.EXTRA_SPEED_VALUE, target)
                            }
                        }
                    }
                },
                onReverse = {
                    MusicService.send(context, MusicService.ACTION_REVERSE)
                    showMenu = false
                },
                onLyrics = {
                    showMenu = false
                    showLyrics = true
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
        if (showLyrics) {
            val listState = rememberLazyListState()
            val cur = remember(lyrics, ui.position) {
                lyrics.indexOfLast { it.timeMs != null && it.timeMs <= ui.position }
            }
            LaunchedEffect(showLyrics, cur) {
                if (cur >= 0) listState.animateScrollToItem((cur - 2).coerceAtLeast(0))
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xF7FFFFFF))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = song.title.ifBlank { "歌词" },
                        modifier = Modifier.weight(1f),
                        style = MimuTheme.body(12.sp, IpodSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "收起",
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showLyrics = false }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MimuTheme.body(10.sp, IpodInk)
                    )
                }
                if (lyrics.isEmpty()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "未找到歌词\n可将同名 .lrc 放在歌曲同目录，或联网自动查询",
                            style = MimuTheme.body(12.sp, IpodSecondary),
                            textAlign = TextAlign.Center
                        )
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
                            val isCurrent = index == cur
                            Text(
                                text = line.text.ifBlank { " " },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (line.timeMs != null) {
                                            Modifier.clickable {
                                                MusicService.send(context, MusicService.ACTION_SEEK) {
                                                    putExtra(MusicService.EXTRA_SEEK_MS, (line.timeMs ?: 0L).coerceAtLeast(0L))
                                                }
                                            }
                                        } else Modifier
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                style = MimuTheme.body(
                                    if (isCurrent) 16.sp else 12.sp,
                                    if (isCurrent) IpodInk else IpodTertiary
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = if (isCurrent) 3 else 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Text(
                    text = "点歌词可跳转 · 轻点收起",
                    modifier = Modifier.fillMaxWidth(),
                    style = MimuTheme.body(9.sp, IpodTertiary),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** 经典点击转盘：上 MENU / 右下一首 / 左上一首 / 下播放暂停；沿环拖动调音量 */
@Composable
private fun ClickWheel(
    diameter: Dp,
    playing: Boolean,
    onMenu: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
    onVolume: (Float) -> Unit
) {
    Box(
        Modifier
            .size(diameter)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val s = size.width.toFloat()
                    val d = offset - Offset(s / 2f, s / 2f)
                    if (d.getDistance() < s * 0.19f) {
                        onPlayPause()
                        return@detectTapGestures
                    }
                    val deg = ((Math.toDegrees(atan2(d.y, d.x).toDouble()) + 360) % 360).toFloat()
                    when {
                        deg < 45f || deg >= 315f -> onNext()      // 右
                        deg < 135f -> onPlayPause()               // 下
                        deg < 225f -> onPrev()                    // 左
                        else -> onMenu()                          // 上
                    }
                }
            }
            .pointerInput(Unit) {
                var last = 0f
                detectDragGestures(
                    onDragStart = { off ->
                        last = angleOf(off, size.width.toFloat())
                    },
                    onDrag = { change, _ ->
                        val a = angleOf(change.position, size.width.toFloat())
                        var delta = a - last
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        last = a
                        onVolume(delta)
                    }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(Color(0x14000000), r * 0.99f, center + Offset(0f, 2f.dp.toPx()))
            drawCircle(IpodWheel, r * 0.99f)
            drawCircle(IpodWheelLine, r * 0.99f, style = Stroke(1.2.dp.toPx()))
            drawCircle(Color.White, r * 0.35f)
            drawCircle(IpodWheelLine, r * 0.35f, style = Stroke(1.2.dp.toPx()))
        }
        Text(
            "MENU",
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = diameter * 0.07f),
            style = MimuTheme.body(10.sp, IpodSecondary)
        )
        Icon(
            painter = painterResource(R.drawable.ic_prev),
            contentDescription = "上一首",
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = diameter * 0.075f)
                .size(19.dp),
            tint = IpodSecondary
        )
        Icon(
            painter = painterResource(R.drawable.ic_next),
            contentDescription = "下一首",
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = diameter * 0.075f)
                .size(19.dp),
            tint = IpodSecondary
        )
        Icon(
            painter = painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
            contentDescription = if (playing) "暂停" else "播放",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = diameter * 0.06f)
                .size(19.dp),
            tint = IpodSecondary
        )
        Icon(
            painter = painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.Center)
                .size(22.dp),
            tint = IpodInk
        )
    }
}

private fun angleOf(offset: Offset, side: Float): Float {
    val dx = offset.x - side / 2f
    val dy = offset.y - side / 2f
    return Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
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
            .height(18.dp)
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
            val h = 3.dp.toPx()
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
            val x = (size.width * progress.coerceIn(0f, 1f)).coerceIn(3.dp.toPx(), size.width - 3.dp.toPx())
            drawCircle(Color.White, 3.dp.toPx(), Offset(x, cy))
            drawCircle(IpodInk, 3.dp.toPx(), Offset(x, cy), style = Stroke(1.6.dp.toPx()))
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
