package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.data.MusicRepository
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaybackPrefs
import com.fangcun.music.player.PlayMode
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.VolumeSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Cover Flow 播放页（0.10.7 新增）。
 *
 * ★ 只要「Cover Flow 的交互」，不要「iOS 6 的银灰渐变栏」：
 *   3D 封面墙、按专辑翻页、弹簧吸附这些交互是 Cover Flow 的灵魂，保留；
 *   材质上保留封面倒影与斜向玻璃高光（用户明确纠正过「倒影和高光都要」，见 CfCoverCard）；
 *   页面骨架则套 [MimuTheme.Wrap]，用 HyperOS 的语言做（浅灰页底、白色圆角卡片、蓝色强调、细描边）。
 *
 * ★ 为什么曲目列表是「点封面才浮出的弹窗」而不是常驻在下方：
 *   常驻会把方屏切成上下两半，封面墙被压到只剩 190dp，3D 效果根本铺不开（第一版就是这样，已推翻）。
 *   Cover Flow 页只负责「翻封面」，要看曲目就点封面 -> 浮层弹出专辑所有曲目，选完即播、自动收起。
 *
 * ★ 为什么必须有明显的退出按钮：
 *   Compose 页面如果只靠系统返回键，用户会觉得自己被困住（第一版就反馈「根本没有退出的方法」）。
 *   左上角做成 40dp 的圆形白底按钮，视觉上就是个按钮，而不是一根细箭头。
 *
 * ★ 为什么按「专辑」翻而不是按「歌曲」翻：
 *   Cover Flow 的灵魂就是专辑封面墙。按歌曲翻会变成一堆同专辑重复的封面，既不像也难找。
 *   分组用 Song.albumId，缺失时退回「专辑名 + 艺人」。
 *
 * ★ 性能取舍（这块表只有 1.8GB 内存 / 192MB 堆 / 弱 GPU）：
 *   只渲染中心 ±3.6 张，再远的直接跳过；绘制顺序按「离中心由远到近」，
 *   让中心封面天然压在最上层，不用额外 zIndex。
 */
class CoverFlowPlayerActivity : AppCompatActivity() {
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
                CoverFlowScreen(onExit = { finish() })
            }
        }
    }
}

/** 一个专辑（Cover Flow 的翻页单位） */
private data class CfAlbum(
    val key: String,
    val title: String,
    val artist: String,
    val songs: List<Song>
)

/** 播放状态快照，与 MIMUX / iPod 页同构 */
private data class CfUi(
    val song: Song? = null,
    val playing: Boolean = false,
    val position: Int = 0,
    val duration: Int = 0,
    val mode: PlayMode = PlayMode.LOOP,
    val speed: Float = 1f
)

/**
 * 把歌曲列表按专辑分组。
 *
 * albumId 为 0 或负数时（部分机器上 MediaStore 不提供）退回「专辑名 + 艺人」做 key，
 * 否则所有缺 albumId 的歌会被并进同一个「未知专辑」里。
 * 用 LinkedHashMap 保序：MediaStore 已经按 TITLE 排过，分组后专辑顺序天然是字母序。
 */
private fun groupByAlbum(songs: List<Song>): List<CfAlbum> {
    val map = LinkedHashMap<String, MutableList<Song>>()
    for (s in songs) {
        val key = if (s.albumId > 0) "id:${s.albumId}" else "n:${s.album}|${s.artist}"
        map.getOrPut(key) { mutableListOf() }.add(s)
    }
    return map.map { (key, list) ->
        val first = list.first()
        CfAlbum(
            key = key,
            title = first.album.ifBlank { "未知专辑" },
            artist = first.artist.ifBlank { "未知艺人" },
            songs = list
        )
    }
}

@Composable
private fun CoverFlowScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 起名 localDensity 而不是 density：graphicsLayer 的 lambda 里也有一个 density（Float），
    // 同名会被外层这个局部变量遮蔽，导致 cameraDistance 算不出来
    val localDensity = LocalDensity.current

    var ui by remember { mutableStateOf(CfUi()) }
    var albums by remember { mutableStateOf<List<CfAlbum>>(emptyList()) }
    /** 连续索引：2.4 表示「停在第 2 和第 3 张之间，偏 2」，拖动时实时变化 */
    var pos by remember { mutableFloatStateOf(0f) }
    var loaded by remember { mutableStateOf(false) }
    /** 专辑封面缓存：key = 专辑 key，value 可能为 null（无内嵌封面） */
    val covers = remember { mutableStateMapOf<String, Bitmap?>() }
    /** 曲目弹窗：null = 收起；否则是弹窗对应的专辑索引 */
    var sheetAlbum by remember { mutableStateOf<Int?>(null) }
    /** 应用音量弹层（0.10.8：MIMUX Slider，不再用系统 SeekBar） */
    var showVolume by remember { mutableStateOf(false) }

    // 进入页面先立即渲染（不等广播，否则会白一帧）
    LaunchedEffect(Unit) {
        PlaylistManager.current?.let { s ->
            ui = ui.copy(song = s, duration = s.duration.toInt())
        }
        MusicService.lastSnapshot?.let { snap ->
            ui = CfUi(snap.song, snap.playing, snap.position, snap.duration, snap.mode, snap.speed)
        }
    }

    // 扫描曲库 -> 按专辑分组。放 IO 线程，避免首次进入卡主线程
    LaunchedEffect(Unit) {
        val songs = withContext(Dispatchers.IO) {
            MusicRepository(context).scanSongsWithReport().first
        }
        albums = groupByAlbum(songs)
        loaded = true
    }

    // 初始定位：优先落到正在播放那首所属的专辑，否则第一张
    LaunchedEffect(albums) {
        if (albums.isEmpty()) return@LaunchedEffect
        val cur = ui.song
        val idx = if (cur == null) 0 else albums.indexOfFirst { a -> a.songs.any { it.data == cur.data } }
        pos = (if (idx >= 0) idx else 0).toFloat()
    }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    MusicService.BROADCAST_STATE -> {
                        val song = intent.getSerializableExtra(MusicService.EXTRA_SONG) as? Song
                            ?: return
                        ui = CfUi(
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

    // 预取「当前可见范围」的封面：中心 ±3，和绘制范围一致，避免翻页时才解码出现空框
    LaunchedEffect(albums, pos.roundToInt()) {
        if (albums.isEmpty()) return@LaunchedEffect
        val center = pos.roundToInt().coerceIn(0, albums.lastIndex)
        for (i in (center - 3)..(center + 3)) {
            val a = albums.getOrNull(i) ?: continue
            if (covers.containsKey(a.key)) continue
            // 先占位，防止同一张被并发重复解码
            covers[a.key] = null
            AlbumArtLoader.load(a.songs.first()) { bmp -> covers[a.key] = bmp }
        }
    }

    // 弹窗打开时，返回键先收弹窗（用户按返回不该直接退出整个页面）
    BackHandler(enabled = sheetAlbum != null) { sheetAlbum = null }

    // 当前专辑：跟着 pos 走（翻页时标题立刻跟着换），不是跟着播放走
    val shownIndex = pos.roundToInt().coerceIn(0, maxOf(0, albums.lastIndex))
    val shownAlbum = albums.getOrNull(shownIndex)

    // ── 播放器面板状态 ──
    // 拖动进度时只改本地预览，松手才下发 seek，避免拖动过程每帧 startService
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(ui.song?.data) { dragProgress = null }
    val trackDuration = ui.duration.coerceAtLeast(0)
    val baseProgress = if (trackDuration > 0) {
        (ui.position.toFloat() / trackDuration).coerceIn(0f, 1f)
    } else 0f
    val shownProgress = dragProgress ?: baseProgress
    val shownPosition = if (dragProgress != null && trackDuration > 0) {
        (dragProgress!! * trackDuration).toInt()
    } else {
        ui.position
    }
    // 面板优先显示「正在播放」那首；没有在播时才显示当前翻到的专辑
    val playingAlbumIndex = remember(albums, ui.song?.data) {
        val data = ui.song?.data ?: return@remember -1
        albums.indexOfFirst { album -> album.songs.any { it.data == data } }
    }
    val playerAlbum = albums.getOrNull(playingAlbumIndex) ?: shownAlbum
    val playerCover = playerAlbum?.let { covers[it.key] }

    /**
     * 0.10.8：单曲专辑切歌。
     *
     * 普通播放列表只有一首歌时，`ACTION_NEXT` 会绕回同一首，用户按了「下一首」
     * 看起来毫无反应。设置里打开「单曲专辑自动跳下一张」后，Cover Flow 自己接管：
     * 直接把播放列表换成相邻专辑并从头播放，同时把封面墙翻过去。
     *
     * @return true = 已处理（调用方不要再发 ACTION_NEXT / PREV）
     */
    fun playAdjacentAlbum(direction: Int): Boolean {
        val currentIndex = if (playingAlbumIndex in albums.indices) playingAlbumIndex else shownIndex
        val album = albums.getOrNull(currentIndex) ?: return false
        if (album.songs.size != 1 || albums.size <= 1) return false
        val targetIndex = ((currentIndex + direction) % albums.size + albums.size) % albums.size
        val target = albums[targetIndex]
        PlaylistManager.set(target.songs, 0)
        MusicService.send(context, MusicService.ACTION_PLAY)
        scope.launch {
            animate(
                initialValue = pos,
                targetValue = targetIndex.toFloat(),
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 480f)
            ) { value, _ -> pos = value }
        }
        return true
    }

    Box(Modifier.fillMaxSize().background(MimuTheme.PageBackground)) {
        Column(Modifier.fillMaxSize()) {

            // ── 顶栏：MIMUX 观感 —— 浅灰底，不做渐变。
            //    标题**居中**（对齐 iOS 6 导航栏），返回按钮独立贴在左侧，两者互不占位，
            //    所以标题是在整行正中，而不是「按钮右边剩下的空间」里居中 ──
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(38.dp)
            ) {
                // 退出按钮：32dp 白底圆形卡片，视觉上明确是按钮而不是一根细箭头
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 6.dp)
                        .size(32.dp)
                        .shadow(2.dp, CircleShape)
                        .clip(CircleShape)
                        .background(MimuTheme.CardSurface)
                        .clickable(onClick = onExit),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_back_arrow),
                        contentDescription = "返回",
                        modifier = Modifier.size(16.dp),
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MimuTheme.TextPrimary)
                    )
                }

                // 标题：整行正中间
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Cover Flow",
                        color = MimuTheme.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (albums.isNotEmpty()) {
                        Text(
                            text = "第 ${shownIndex + 1} / ${albums.size} 张专辑",
                            color = MimuTheme.TextSecondary.copy(alpha = 0.6f),
                            fontSize = 9.sp
                        )
                    }
                }

                // 0.11.4：设置入口（Cover Flow 样式之前没有任何入口能进设置 / 均衡器）
                val settingsContext = androidx.compose.ui.platform.LocalContext.current
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 6.dp)
                        .size(32.dp)
                        .shadow(2.dp, CircleShape)
                        .clip(CircleShape)
                        .background(MimuTheme.CardSurface)
                        .clickable {
                            settingsContext.startActivity(
                                android.content.Intent(settingsContext, SettingsActivity::class.java)
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_settings),
                        contentDescription = "设置",
                        modifier = Modifier.size(16.dp),
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MimuTheme.TextPrimary)
                    )
                }
            }

            // ── 3D 封面墙：占满剩余高度，这是整页的主角 ──
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
            ) {
                val wPx = constraints.maxWidth.toFloat()
                val hPx = constraints.maxHeight.toFloat()
                // 中间封面边长：以高度为主要约束，横向留出两侧封面的位置。
                // 0.57 / 0.74 是实机调出来的：再大两侧封面就只剩一条边，再小中间显得空
                val itemPx = minOf(wPx * 0.57f, hPx * 0.74f)
                // 张与张的水平间距：比封面窄一点，相邻封面会有轻微交叠，正是 Cover Flow 的观感
                val gapPx = itemPx * 0.92f
                val itemDp = with(localDensity) { itemPx.toDp() }

                Box(Modifier.fillMaxSize().pointerInput(albums.size) {
                    if (albums.size <= 1) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                val target = pos.roundToInt().coerceIn(0, albums.lastIndex).toFloat()
                                // 弹簧而不是线性：手指甩出去后有「吸附过头再回弹」的手感
                                animate(
                                    initialValue = pos,
                                    targetValue = target,
                                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f)
                                ) { value, _ -> pos = value }
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            // 手指右滑 = 看前一张 = 索引减小，所以是减
                            pos = (pos - dragAmount / gapPx).coerceIn(-0.55f, albums.lastIndex + 0.55f)
                        }
                    )
                }) {
                    // 由远到近画：中心最后画，天然在最上层
                    val order = albums.indices.sortedByDescending { abs(it - pos) }
                    for (i in order) {
                        val d = i - pos
                        val absD = abs(d)
                        if (absD > 3.6f) continue

                        val album = albums[i]
                        // rotationY 与位移反号：左侧封面法线转向右前方（正对我们偏中心），
                        // 这正是 Cover Flow 里封面「齐齐看向中间」的成因
                        val angle = -(d * 54f).coerceIn(-78f, 78f)
                        val scale = (1f - absD * 0.05f).coerceIn(0.70f, 1f)
                        val alpha = (1f - maxOf(0f, absD - 2.1f) * 0.62f).coerceIn(0f, 1f)
                        val isCenter = absD < 0.5f

                        Box(
                            Modifier
                                .graphicsLayer {
                                    translationX = d * gapPx
                                    rotationY = angle
                                    // cameraDistance 越大透视越弱（默认 8×density）。
                                    // 取 6.5× 让侧边封面有「近边高、远边矮」的梯形收缩感，
                                    // 用默认值只能看出「窄了一点」，不像 Cover Flow。
                                    // 注意 density 是 GraphicsLayerScope 自己的属性（Float），
                                    // 不是上面那个 LocalDensity。
                                    cameraDistance = 6.5f * density
                                    scaleX = scale
                                    scaleY = scale
                                    this.alpha = alpha
                                }
                                .size(itemDp)
                                .align(Alignment.Center)
                                .clickable {
                                    if (isCenter) {
                                        // 点中心封面：浮出这个专辑的曲目弹窗
                                        sheetAlbum = i
                                    } else {
                                        // 点侧边封面：先翻到那张（不弹窗，避免误触直接跳走）
                                        scope.launch {
                                            animate(
                                                initialValue = pos,
                                                targetValue = i.toFloat(),
                                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 480f)
                                            ) { value, _ -> pos = value }
                                        }
                                    }
                                }
                        ) {
                            CfCoverCard(bitmap = covers[album.key], itemDp = itemDp)
                            // 正在播放的那张专辑右上角点一个蓝点：翻到远处时也能一眼认出来
                            if (i == playingAlbumIndex) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(7.dp)
                                        .size(11.dp)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (ui.playing) MimuTheme.Primary else Color(0xFFC9CAD0)
                                            )
                                    )
                                }
                            }
                        }
                    }
                }

                // 空库提示：叠在封面墙中央，避免用户对着一片空白猜
                if (loaded && albums.isEmpty()) {
                    Text(
                        text = "曲库是空的\n先在主界面扫描本机音乐",
                        color = MimuTheme.TextSecondary.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            // ── 底部播放器面板 ──
            // Cover Flow 也是播放页，不能只有「播放 / 暂停」：封面墙之外还要能看当前曲目、
            // 拖进度、上一首 / 下一首、切播放模式、调音量。否则点完曲目就只剩干瞪眼。
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                    .shadow(4.dp, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    .background(MimuTheme.CardSurface)
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                // 当前曲目 + 专辑缩略图 + 音量
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFFF2F3F5)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playerCover != null) {
                            Image(
                                bitmap = playerCover.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Image(
                                painter = painterResource(R.drawable.ic_music_note),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFFC9CAD0))
                            )
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = ui.song?.title ?: playerAlbum?.title ?: if (loaded) "未在播放" else "正在读取…",
                            color = MimuTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = ui.song?.artist
                                ?: playerAlbum?.let { "${it.artist} · ${it.songs.size} 首" }
                                ?: "点中间封面查看专辑曲目",
                            color = MimuTheme.TextSecondary.copy(alpha = 0.7f),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    // 音量：Cover Flow 也要能直接调，否则想改音量得先退出这个页面
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0x0F000000))
                            .clickable { showVolume = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_volume),
                            contentDescription = "音量",
                            modifier = Modifier.size(17.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MimuTheme.TextSecondary)
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                // 进度：拖动时只改预览，松手才 seek
                CfSeekBar(
                    progress = shownProgress,
                    onScrub = { dragProgress = it },
                    onCommit = { value ->
                        dragProgress = null
                        if (trackDuration > 0) {
                            MusicService.send(context, MusicService.ACTION_SEEK) {
                                putExtra(MusicService.EXTRA_SEEK_MS, (value * trackDuration).toLong())
                            }
                        }
                    }
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = cfFormatTime(shownPosition),
                        color = MimuTheme.TextSecondary.copy(alpha = 0.7f),
                        fontSize = 9.sp
                    )
                    Text(
                        text = if (trackDuration > 0) cfFormatTime(trackDuration) else "--:--",
                        color = MimuTheme.TextSecondary.copy(alpha = 0.7f),
                        fontSize = 9.sp
                    )
                }

                Spacer(Modifier.height(3.dp))

                // 模式 / 上一首 / 播放暂停 / 下一首
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Color(0x0F000000))
                            .clickable { MusicService.send(context, MusicService.ACTION_MODE) }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cfModeLabel(ui.mode),
                            color = MimuTheme.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    CfRoundButton(R.drawable.ic_prev, 34.dp, MimuTheme.TextPrimary) {
                        val handled = PlaybackPrefs.isCoverFlowSkipSingleAlbum(context) &&
                            playAdjacentAlbum(-1)
                        if (!handled) MusicService.send(context, MusicService.ACTION_PREV)
                    }
                    Spacer(Modifier.width(14.dp))
                    Box(
                        Modifier
                            .size(44.dp)
                            .shadow(5.dp, CircleShape)
                            .clip(CircleShape)
                            .background(MimuTheme.Primary)
                            .clickable { MusicService.send(context, MusicService.ACTION_TOGGLE) },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(if (ui.playing) R.drawable.ic_pause else R.drawable.ic_play),
                            contentDescription = if (ui.playing) "暂停" else "播放",
                            modifier = Modifier.size(19.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    CfRoundButton(R.drawable.ic_next, 34.dp, MimuTheme.TextPrimary) {
                        val handled = PlaybackPrefs.isCoverFlowSkipSingleAlbum(context) &&
                            playAdjacentAlbum(1)
                        if (!handled) MusicService.send(context, MusicService.ACTION_NEXT)
                    }
                    // 与左侧模式药丸等宽的占位，保证三个主按钮真正居中
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(46.dp))
                }
            }
        }

        // ── 曲目弹窗：iOS 6 那种「点封面浮出曲目」，但用 MIMUX 的卡片语言 ──
        CfTrackSheet(
            visible = sheetAlbum != null,
            album = sheetAlbum?.let { albums.getOrNull(it) },
            currentPath = ui.song?.data,
            playing = ui.playing,
            cover = sheetAlbum?.let { idx -> albums.getOrNull(idx)?.let { covers[it.key] } },
            onDismiss = { sheetAlbum = null },
            onPlay = { index ->
                val album = sheetAlbum?.let { albums.getOrNull(it) } ?: return@CfTrackSheet
                PlaylistManager.set(album.songs, index)
                MusicService.send(context, MusicService.ACTION_PLAY)
                sheetAlbum = null
            },
            onPlayAll = {
                val album = sheetAlbum?.let { albums.getOrNull(it) } ?: return@CfTrackSheet
                PlaylistManager.set(album.songs, 0)
                PlaylistManager.mode = PlayMode.ORDER
                MusicService.send(context, MusicService.ACTION_PLAY)
                sheetAlbum = null
            }
        )

        // 音量弹层放在最外层：Dialog 会自己开窗，不参与封面墙布局
        if (showVolume) {
            VolumeSheet(onDismiss = { showVolume = false })
        }
    }
}

/**
 * 单张封面卡片。
 *
 * 拟物元素是 Cover Flow 的观感来源，**保留**：封面下方有倒影，封面本体带一道斜向玻璃高光
 * （曾经的误解是「只要交互不要材质」，用户明确纠正：倒影和高光都要）。
 * 外层的圆角 + 柔和投影则来自 MIMUX 的卡片语言，两者叠加起来才既不突兀又像 Cover Flow。
 */
@Composable
private fun CfCoverCard(bitmap: Bitmap?, itemDp: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(10.dp)
    Box(Modifier.fillMaxSize()) {

        // ── 卡片本体 ──
        Box(
            Modifier
                .fillMaxSize()
                .shadow(elevation = 6.dp, shape = shape, clip = false)
                .clip(shape)
                .background(MimuTheme.CardSurface)
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                // 无内嵌封面：白卡 + 灰音符，比一整块黑更像「还没加载」
                Image(
                    painter = painterResource(R.drawable.ic_music_note),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().padding(itemDp * 0.32f),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFFC9CAD0))
                )
            }
            // 玻璃高光：左上角一道斜向白光，Cover Flow 封面特有的反光感
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            0f to Color.White.copy(alpha = 0.20f),
                            0.40f to Color.White.copy(alpha = 0.03f),
                            0.41f to Color.Transparent
                        )
                    )
            )
        }

        // ── 倒影：从封面下边缘往下 0.4 张 ──
        // align(TopCenter) + offset(y = itemDp) 让倒影顶边正好落在封面底边；
        // 只写 offset 不写 align 的话 Box 默认居中，会往下多跑半张的高度。
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = itemDp)
                .width(itemDp)
                .height(itemDp * 0.40f)
                .clipToBounds()
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .width(itemDp)
                        .height(itemDp)
                        .graphicsLayer {
                            // 上下颠倒：容器只露顶部一窄条，露出的正是原图下半部分，
                            // 与封面底部自然衔接，不用手算平移量
                            scaleY = -1f
                            alpha = 0.30f
                        },
                    contentScale = ContentScale.Crop
                )
            }
            // 向下渐隐：叠一层页面同色渐变。比 BlendMode 遮罩便宜，API 27 也没有合成模式兼容风险
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to MimuTheme.PageBackground.copy(alpha = 0.10f),
                            1f to MimuTheme.PageBackground
                        )
                    )
            )
        }
    }
}

/**
 * 曲目弹窗：底部浮层卡片，遮罩点击即关。
 *
 * @param visible 是否展开（用 AnimatedVisibility 做滑入滑出，不要突然闪现）
 * @param album 当前弹窗对应的专辑
 * @param onPlay 点了某一首：从该专辑的这首开始播
 * @param onPlayAll 播放整个专辑
 */
@Composable
private fun CfTrackSheet(
    visible: Boolean,
    album: CfAlbum?,
    currentPath: String?,
    playing: Boolean,
    cover: Bitmap?,
    onDismiss: () -> Unit,
    onPlay: (Int) -> Unit,
    onPlayAll: () -> Unit
) {
    AnimatedVisibility(
        visible = visible && album != null,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it })
    ) {
        // 遮罩：半透明黑，点一下收起 —— 这是弹窗最直觉的关闭方式
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.34f))
                .clickable(onClick = onDismiss)
        ) {
            // 卡片本体。放在底部而不是居中：方屏高度只有 390dp，居中的卡片会把曲目列表挤到很小。
            // 高度用 heightIn(max) 而不是固定 74% —— 只有一两首歌的专辑如果也撑满，
            // 下面会空出大半张白纸，看起来像加载失败（第一次真机截图就是这样）。
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = 288.dp)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .background(MimuTheme.CardSurface)
                    // 空 clickable 吃掉点击：否则点卡片内部会穿透到遮罩，把弹窗关掉
                    .clickable { }
            ) {
                // 顶部小把手
                Spacer(Modifier.height(7.dp))
                Box(
                    Modifier
                        .width(34.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFFDCDDE2))
                        .align(Alignment.CenterHorizontally)
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(MimuTheme.PageBackground)
                    ) {
                        if (cover != null) {
                            Image(
                                bitmap = cover.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = album?.title ?: "",
                            color = MimuTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = album?.let { "${it.artist} · ${it.songs.size} 首" } ?: "",
                            color = MimuTheme.TextSecondary.copy(alpha = 0.6f),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // 播放全部：图标按钮，和右上角的关闭区分开
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MimuTheme.Primary.copy(alpha = 0.10f))
                            .clickable(onClick = onPlayAll),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = "播放全部",
                            modifier = Modifier.size(13.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MimuTheme.Primary)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    // 关闭：明确的 ×，比「只能点遮罩」可靠
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MimuTheme.PageBackground)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(12.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MimuTheme.TextSecondary)
                        )
                    }
                }

                Box(
                    Modifier.fillMaxWidth().height(0.6.dp).background(Color(0xFFEDEDF0))
                )

                // 列表用 heightIn 的上限兜住：曲目少时盒子自然矮，多时在这个高度里滚动。
                // 这里不能写 weight(1f) —— 父级高度已经由 heightIn 变成「最多 288dp」，
                // weight 会强行把剩余空间撑满，又回到「空一大片」的老问题。
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    album?.songs?.forEachIndexed { i, song ->
                        val active = song.data == currentPath
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .background(if (active) MimuTheme.Primary.copy(alpha = 0.07f) else Color.Transparent)
                                .clickable { onPlay(i) }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (active && playing) "▶" else "${i + 1}",
                                color = if (active) MimuTheme.Primary else MimuTheme.TextSecondary.copy(alpha = 0.5f),
                                fontSize = 10.sp,
                                modifier = Modifier.width(20.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = song.title.ifBlank { "未知曲目" },
                                    color = if (active) MimuTheme.Primary else MimuTheme.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (song.artist.isNotBlank()) {
                                    Text(
                                        text = song.artist,
                                        color = MimuTheme.TextSecondary.copy(alpha = 0.55f),
                                        fontSize = 8.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = formatDuration(song.duration),
                                color = MimuTheme.TextSecondary.copy(alpha = 0.45f),
                                fontSize = 9.sp
                            )
                        }
                        if (i != album.songs.lastIndex) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 34.dp)
                                    .height(0.6.dp)
                                    .background(Color(0xFFF2F2F5))
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 毫秒 → m:ss */
private fun formatDuration(ms: Long): String {
    if (ms <= 0) return "--:--"
    val total = ms / 1000
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}

/** 播放器面板里的圆形小按钮（上一首 / 下一首） */
@Composable
private fun CfRoundButton(
    iconRes: Int,
    size: androidx.compose.ui.unit.Dp,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0x0F000000))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(size * 0.46f),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint)
        )
    }
}

/**
 * Cover Flow 自己的进度条：拖动时只回传预览值，松手才 commit。
 * 与 MIMUX 页的实现同构，但独立一份 —— 三个播放页互不共享样式（交接指南 2.9）。
 */
@Composable
private fun CfSeekBar(
    progress: Float,
    onScrub: (Float) -> Unit,
    onCommit: (Float) -> Unit
) {
    var widthPx by remember { mutableStateOf(1f) }
    var lastValue by remember { mutableStateOf(progress) }

    Box(
        Modifier
            .fillMaxWidth()
            .height(20.dp)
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
            val trackHeight = 4.dp.toPx()
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            drawRoundRect(
                color = Color(0x1F000000),
                topLeft = Offset(0f, centerY - trackHeight / 2f),
                size = Size(size.width, trackHeight),
                cornerRadius = radius
            )
            if (progress > 0f) {
                drawRoundRect(
                    color = MimuTheme.Primary,
                    topLeft = Offset(0f, centerY - trackHeight / 2f),
                    size = Size(size.width * progress.coerceIn(0f, 1f), trackHeight),
                    cornerRadius = radius
                )
            }
            val thumbX = (size.width * progress.coerceIn(0f, 1f))
                .coerceIn(5.dp.toPx(), size.width - 5.dp.toPx())
            drawCircle(color = Color.White, radius = 5.dp.toPx(), center = Offset(thumbX, centerY))
            drawCircle(
                color = MimuTheme.Primary,
                radius = 5.dp.toPx(),
                center = Offset(thumbX, centerY),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            )
        }
    }
}

private fun cfModeLabel(mode: PlayMode): String = when (mode) {
    PlayMode.ORDER -> "顺序"
    PlayMode.LOOP -> "循环"
    PlayMode.ONE -> "单曲"
    PlayMode.SHUFFLE -> "随机"
}

private fun cfFormatTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
}
