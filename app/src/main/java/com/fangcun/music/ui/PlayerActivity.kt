package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.data.LyricLine
import com.fangcun.music.data.LyricsData
import com.fangcun.music.data.LyricsLoader
import com.fangcun.music.data.MusicBrainzClient
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayMode
import com.fangcun.music.player.PlaylistManager
import java.io.File
import java.util.Locale

/**
 * 播放界面（Wear MD3 · 弧形版）：
 * - 圆形弧形进度环（ArcProgressIndicator 形态）+ 中心大字当前时间，沿环拖动即可 seek；
 * - 点击弧环中心时间呼出/收起全屏歌词（带时间戳歌词逐行主色高亮 + 本地插值同步），
 *   向右滑亦可收起；歌词来源：同名 .lrc → LRCLIB 开源歌词库在线查询；
 * - 歌曲详情（开源曲库专辑/艺人信息与封面）收纳在右下角“更多”菜单；
 * - 「完全遵循 WMD3」与「iPod 转盘」均为独立页面，入口同样在“更多”菜单。
 */
class PlayerActivity : AppCompatActivity() {

    companion object {
        /** 歌词高亮提前量（毫秒）：唱到 B 时 B 行略微先行，避免滞后感 */
        private const val LYRIC_LEAD_MS = 300L

        /** 播放风格持久化 key（弧形版为当前页内风格；新风格为独立页面） */
        private const val KEY_STYLE = "player_style"
    }

    // —— 语义色缓存（onCreate 解析，供歌词/倒放高亮等跨方法复用，随 MD3/MIMUX 自动换肤）——
    private var cPrimary = 0        // skin_primary 强调色
    private var cOnSurface = 0      // skin_on_surface 正文
    private var cOnSurfaceVar = 0   // skin_on_surface_variant 次要文字

    /** 解析当前主题的 skin_* 语义色到字段 */
    private fun resolveSkinColors() {
        val st = obtainStyledAttributes(R.styleable.SkinAttrs)
        cPrimary = st.getColor(R.styleable.SkinAttrs_skin_primary, 0)
        cOnSurface = st.getColor(R.styleable.SkinAttrs_skin_on_surface, 0)
        cOnSurfaceVar = st.getColor(R.styleable.SkinAttrs_skin_on_surface_variant, 0)
        st.recycle()
    }

    // —— 公共视图 ——
    private lateinit var playerRoot: SwipeObserverLayout
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnPrevious: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnMode: ImageButton
    private lateinit var btnSpeed: Button
    private lateinit var btnReverse: ImageButton
    private lateinit var btnOverflow: ImageButton
    private lateinit var btnBackLibrary: ImageButton
    private lateinit var lyricsPanel: SwipeObserverLayout
    private lateinit var lyricLines: LinearLayout
    private lateinit var lyricsScroll: ScrollView
    private lateinit var textPanelTitle: TextView
    private lateinit var textPanelArtist: TextView
    private lateinit var btnCloseLyrics: Button

    // —— 弧形版视图 ——
    private lateinit var arcContent: LinearLayout
    private lateinit var coverView: CircularCoverView
    private lateinit var textNowTitle: TextView
    private lateinit var textNowArtist: TextView
    private lateinit var textCenterTime: TextView
    private lateinit var textTimeElapsed: TextView
    private lateinit var textTimeTotal: TextView

    /** 用户是否正在拖动进度环；拖动期间广播不覆盖进度显示 */
    private var isSeeking = false

    /** 最近一次状态里的曲目总时长（毫秒） */
    private var currentDurationMs = 0

    /** 最近一次广播的播放位置（毫秒）与其到达时刻，用于本地插值 */
    private var lastPositionMs = 0
    private var positionAtMs = 0L

    /** 最近一次播放状态 */
    private var isPlayingFlag = false

    /** 最近一次倍速（负值 = 倒放中） */
    private var lastSpeed = 1.0f

    /** 最近一次倒放解码准备进度；-1 = 不在准备中 */
    private var lastPreparePercent = -1

    /** 当前页内播放风格（弧形版；保留 key 供后续页内风格扩展） */
    private var style = 0

    /** 当前正在展示歌词的歌曲路径 */
    private var lyricKey: String? = null

    /** 歌词数据与视图（逐行高亮用） */
    private var lyricDataLines: List<LyricLine> = emptyList()
    private var lyricTimed = false
    private var lyricActiveIndex = -1
    private val lyricViews = ArrayList<TextView>()
    private val lyricTimes = ArrayList<Long>()

    /** 当前打开的歌曲详情对话框与对应歌曲（开源曲库异步回填用） */
    private var detailsDialog: AlertDialog? = null
    private var detailsKey: String? = null

    /** 接收播放服务广播，刷新界面 */
    private val stateReceiver = object : BroadcastReceiver() {
        // minSdk 21 需用旧版 getSerializableExtra；类型安全重载为 API 33+，故抑制该弃用警告
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != MusicService.BROADCAST_STATE) return
            val song = intent.getSerializableExtra(MusicService.EXTRA_SONG) as? Song ?: return
            val playing = intent.getBooleanExtra(MusicService.EXTRA_PLAYING, false)
            val position = intent.getIntExtra(MusicService.EXTRA_POSITION, 0)
            val duration = intent.getIntExtra(MusicService.EXTRA_DURATION, 0)
            val mode = PlayMode.fromName(intent.getStringExtra(MusicService.EXTRA_MODE))
            val speed = intent.getFloatExtra(MusicService.EXTRA_SPEED, 1f)
            val prepare = intent.getIntExtra(MusicService.EXTRA_REVERSE_PREPARE, -1)
            render(song, playing, position, duration, mode, speed, prepare)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 按全局风格套用整套风格主题（MD3 / MIMUX）
        ThemeManager.applyTheme(this)
        setContentView(R.layout.activity_player)
        resolveSkinColors()

        playerRoot = findViewById(R.id.player_root)
        arcContent = findViewById(R.id.arc_content)
        coverView = findViewById(R.id.cover_view)
        textNowTitle = findViewById(R.id.text_now_title)
        textNowArtist = findViewById(R.id.text_now_artist)
        textCenterTime = findViewById(R.id.text_center_time)
        textTimeElapsed = findViewById(R.id.text_time_elapsed)
        textTimeTotal = findViewById(R.id.text_time_total)
        btnPlayPause = findViewById(R.id.btn_play_pause)
        btnPrevious = findViewById(R.id.btn_previous)
        btnNext = findViewById(R.id.btn_next)
        btnMode = findViewById(R.id.btn_mode)
        btnSpeed = findViewById(R.id.btn_speed)
        btnReverse = findViewById(R.id.btn_reverse)
        btnOverflow = findViewById(R.id.btn_overflow)
        btnBackLibrary = findViewById(R.id.btn_back_library)
        lyricsPanel = findViewById(R.id.lyrics_panel)
        lyricLines = findViewById(R.id.lyric_lines)
        lyricsScroll = findViewById(R.id.lyrics_scroll)
        textPanelTitle = findViewById(R.id.text_panel_title)
        textPanelArtist = findViewById(R.id.text_panel_artist)
        btnCloseLyrics = findViewById(R.id.btn_close_lyrics)

        // 控制按钮：统一通过服务发送指令
        btnPlayPause.setOnClickListener { MusicService.send(this, MusicService.ACTION_TOGGLE) }
        btnPrevious.setOnClickListener { MusicService.send(this, MusicService.ACTION_PREV) }
        btnNext.setOnClickListener { MusicService.send(this, MusicService.ACTION_NEXT) }
        btnMode.setOnClickListener { MusicService.send(this, MusicService.ACTION_MODE) }
        btnSpeed.setOnClickListener { MusicService.send(this, MusicService.ACTION_SPEED) }
        btnReverse.setOnClickListener { MusicService.send(this, MusicService.ACTION_REVERSE) }
        btnBackLibrary.setOnClickListener { finish() }
        btnCloseLyrics.setOnClickListener { toggleLyrics() }

        // “更多”菜单：歌曲详情 / iPod 播放器 / 打开设置 / 完全遵循 WMD3
        btnOverflow.setOnClickListener { anchor -> showOverflowMenu(anchor) }

        // 向右滑收起全屏歌词（呼出入口改为点击弧环中心时间）
        lyricsPanel.onFlingRight = { if (lyricsPanel.visibility == View.VISIBLE) toggleLyrics() }

        // 点击弧形进度环中心时间：呼出/收起全屏歌词
        coverView.setOnClickListener { toggleLyrics() }

        // 弧形进度环：拖动实时预览时间，松手跳转（等价原 SeekBar 行为）
        coverView.onSeekListener = object : CircularCoverView.OnSeekListener {
            override fun onSeekStart() {
                isSeeking = true
            }

            override fun onSeekProgress(progress: Int) {
                if (currentDurationMs > 0) {
                    val targetMs = progress * currentDurationMs / 1000
                    textTimeElapsed.text = formatTime(targetMs)
                    textCenterTime.text = formatTime(targetMs)
                }
            }

            override fun onSeekEnd(progress: Int) {
                isSeeking = false
                if (currentDurationMs > 0) {
                    val targetMs = progress * currentDurationMs / 1000
                    // 用户调整后立即矫正歌词与插值基准（不等下一次广播）
                    lastPositionMs = targetMs
                    positionAtMs = SystemClock.elapsedRealtime()
                    updateLyricHighlight(targetMs + LYRIC_LEAD_MS.toInt())
                    MusicService.send(this@PlayerActivity, MusicService.ACTION_SEEK) {
                        putExtra(MusicService.EXTRA_SEEK_MS, targetMs.toLong())
                    }
                }
            }
        }

        // 恢复上次选择的播放风格（设置页可改：弧形版为页内风格）
        style = getSharedPreferences("player_prefs", MODE_PRIVATE).getInt(KEY_STYLE, 0).coerceIn(0, 0)
        applyStyle()

        // 进入界面时若已有当前曲目，先渲染一次静态信息
        PlaylistManager.current?.let { render(it, false, 0, it.duration.toInt()) }
    }

    override fun onStart() {
        super.onStart()
        // 动态注册状态广播（Android 8.1 兼容写法）
        registerReceiver(stateReceiver, IntentFilter(MusicService.BROADCAST_STATE))
        // 服务若已在播放，用最近一次快照立即恢复界面
        MusicService.lastSnapshot?.let {
            render(it.song, it.playing, it.position, it.duration, it.mode, it.speed)
        }
    }

    override fun onStop() {
        unregisterReceiver(stateReceiver)
        super.onStop()
    }

    override fun onDestroy() {
        // 详情对话框若在展示，随页销毁关闭，避免窗口泄漏
        detailsDialog?.dismiss()
        detailsDialog = null
        super.onDestroy()
    }

    /** 应用页内播放风格（弧形版；完全遵循 WMD3 与 iPod 转盘为独立页面，入口在更多菜单） */
    private fun applyStyle() {
        arcContent.visibility = View.VISIBLE
        val shown = arcContent
        shown.alpha = 0.5f
        shown.scaleX = 0.97f
        shown.scaleY = 0.97f
        shown.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(220)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f))
            .start()
    }

    /** “更多”菜单：歌曲详情 / iPod 播放器 / 打开设置 / 完全遵循 WMD3 */
    private fun showOverflowMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, getString(R.string.menu_song_details))
        popup.menu.add(0, 2, 0, getString(R.string.menu_ipod))
        popup.menu.add(0, 3, 0, getString(R.string.menu_open_settings))
        popup.menu.add(0, 4, 0, getString(R.string.menu_wmd3))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showSongDetails()
                2 -> startActivity(Intent(this, IpodPlayerActivity::class.java))
                3 -> startActivity(Intent(this, SettingsActivity::class.java))
                4 -> startActivity(Intent(this, Wmd3PlayerActivity::class.java))
            }
            true
        }
        popup.show()
    }

    /** 歌曲详情对话框：封面图（开源封面库）+ 专辑/年份/艺人信息 + 本地文件信息 */
    private fun showSongDetails() {
        val song = PlaylistManager.current
        if (song == null) {
            Toast.makeText(this, R.string.no_songs, Toast.LENGTH_SHORT).show()
            return
        }
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_song_details, null)
        val imgCover = view.findViewById<ImageView>(R.id.img_dialog_cover)
        val tvAlbum = view.findViewById<TextView>(R.id.dialog_album)
        val tvYear = view.findViewById<TextView>(R.id.dialog_year)
        val tvArtist = view.findViewById<TextView>(R.id.dialog_artist)
        val tvArtistInfo = view.findViewById<TextView>(R.id.dialog_artist_info)
        val tvDuration = view.findViewById<TextView>(R.id.dialog_duration)
        val tvSize = view.findViewById<TextView>(R.id.dialog_size)
        val tvFile = view.findViewById<TextView>(R.id.dialog_file)
        val file = File(song.data)
        // 本地已知信息先填；开源曲库（MusicBrainz + Cover Art Archive）数据异步补全
        tvAlbum.text = song.album.ifBlank { getString(R.string.details_querying) }
        tvArtist.text = song.artist.ifBlank { getString(R.string.unknown_artist) }
        tvYear.text = getString(R.string.details_querying)
        tvArtistInfo.text = getString(R.string.details_querying)
        tvDuration.text = formatTime(song.duration.toInt())
        tvSize.text = formatSize(file.length())
        tvFile.text = file.name
        detailsKey = song.data
        detailsDialog = AlertDialog.Builder(this)
            .setTitle(song.title.ifEmpty { getString(R.string.unknown_title) })
            .setView(view)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        // 开源曲库扩展信息（后台线程 + 内存缓存）
        MusicBrainzClient.load(song) { info ->
            // 竞态/生命周期校验：歌曲切换或对话框已关则丢弃
            if (detailsKey != song.data || detailsDialog?.isShowing != true) return@load
            if (info == null) {
                tvAlbum.text = song.album.ifBlank { getString(R.string.details_not_found) }
                tvYear.text = getString(R.string.details_not_found)
                tvArtistInfo.text = getString(R.string.details_not_found)
                return@load
            }
            info.album?.let { tvAlbum.text = it }
            tvYear.text = info.year ?: getString(R.string.details_not_found)
            info.artist?.let { tvArtist.text = it }
            tvArtistInfo.text = info.artistInfo ?: getString(R.string.details_not_found)
            info.coverUrl?.let { url ->
                MusicBrainzClient.loadCover(url) { bitmap ->
                    if (detailsKey == song.data && detailsDialog?.isShowing == true && bitmap != null) {
                        imgCover.setImageBitmap(bitmap)
                        imgCover.setPadding(0, 0, 0, 0)
                        imgCover.clipToOutline = true
                    }
                }
            }
        }
    }

    /** 根据状态刷新界面 */
    private fun render(
        song: Song,
        playing: Boolean,
        positionMs: Int,
        durationMs: Int,
        mode: PlayMode = PlaylistManager.mode,
        speed: Float = 1f,
        preparePercent: Int = -1
    ) {
        val title = song.title.ifEmpty { getString(R.string.unknown_title) }
        val artist = song.artist.ifEmpty { getString(R.string.unknown_artist) }
        textNowTitle.text = title
        textNowArtist.text = artist
        // MD3：播放/暂停通过切换图标体现下一步动作，而非文字
        btnPlayPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        btnPlayPause.contentDescription = getString(if (playing) R.string.action_pause else R.string.action_play)
        // 记录插值基准（本地按倍速外推位置，消除广播间隔造成的进度/歌词滞后）
        lastPositionMs = positionMs
        positionAtMs = SystemClock.elapsedRealtime()
        currentDurationMs = durationMs
        isPlayingFlag = playing
        lastSpeed = speed
        lastPreparePercent = preparePercent
        // 倒放按钮无障碍描述：准备中提示“准备中 n%”
        btnReverse.contentDescription = if (preparePercent >= 0)
            getString(R.string.reverse_prepare_fmt, preparePercent)
        else getString(R.string.action_reverse)
        val display = displayPosition()
        val progressScaled = if (durationMs > 0) display * 1000 / durationMs else 0
        if (!isSeeking) {
            coverView.setProgress(progressScaled)
        }
        // 中心大字时间 + 双端时间（准备中显示“准备中 n%”，位置停在发起倒放处）
        if (preparePercent >= 0) {
            textCenterTime.text = getString(R.string.reverse_prepare_fmt, preparePercent)
        } else {
            textCenterTime.text = formatTime(display)
        }
        textTimeElapsed.text = formatTime(display)
        textTimeTotal.text = formatTime(durationMs)
        // 倍速按钮文案（显示正向档位）与倒放按钮高亮（负倍速 = 倒放中）
        btnSpeed.text = formatSpeed(speed)
        // 倒放高亮走语义色字段
        btnReverse.setColorFilter(if (speed < -0.001f) cPrimary else cOnSurface)
        // 播放模式图标的无障碍描述
        btnMode.contentDescription = getString(mode.labelRes())
        // 歌词
        renderLyrics(song)
        if (lyricsPanel.visibility == View.VISIBLE) {
            updateLyricHighlight(display + LYRIC_LEAD_MS.toInt())
        }
    }

    /** 本地插值：正向按倍速外推；倒放中从发起位置往回走（真实反向进度）；准备中停在发起位置不插值 */
    private fun displayPosition(): Int {
        if (lastPreparePercent >= 0) return lastPositionMs
        if (!isPlayingFlag || currentDurationMs <= 0) return lastPositionMs
        val elapsed = (SystemClock.elapsedRealtime() - positionAtMs).coerceAtLeast(0)
        return if (lastSpeed < -0.001f) {
            // 倒放中：位置真实往回走，与服务广播的反向进度口径一致
            (lastPositionMs - elapsed).toInt().coerceIn(0, currentDurationMs)
        } else {
            val spd = Math.abs(lastSpeed).takeIf { it > 0.01f } ?: 1f
            (lastPositionMs + elapsed * spd).toInt().coerceIn(0, currentDurationMs)
        }
    }

    /** 呼出/收起全屏歌词 */
    private fun toggleLyrics() {
        val show = lyricsPanel.visibility != View.VISIBLE
        lyricsPanel.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            PlaylistManager.current?.let { song ->
                renderLyrics(song)
                updateLyricHighlight(displayPosition() + LYRIC_LEAD_MS.toInt())
            }
        }
    }

    /** 加载并构建歌词视图（本地 LRC → LRCLIB 在线；找不到显示“未找到歌词”） */
    private fun renderLyrics(song: Song) {
        if (song.data == lyricKey) return
        lyricKey = song.data
        textPanelTitle.text = song.title.ifEmpty { getString(R.string.unknown_title) }
        textPanelArtist.text = song.artist.ifEmpty { getString(R.string.unknown_artist) }
        // 清空旧行并异步加载
        lyricLines.removeAllViews()
        lyricViews.clear()
        lyricTimes.clear()
        lyricDataLines = emptyList()
        lyricTimed = false
        lyricActiveIndex = -1
        LyricsLoader.load(song) { data ->
            if (song.data != lyricKey) return@load   // 切歌竞态校验
            lyricDataLines = data.lines
            lyricTimed = data.isTimed
            buildLyricViews(data)
            updateLyricHighlight(displayPosition() + LYRIC_LEAD_MS.toInt())
        }
    }

    /** 把歌词逐行铺成 TextView（Rhythm 手表风格：当前行放大居中高亮，其余行淡出，可点击 seek） */
    private fun buildLyricViews(data: LyricsData) {
        lyricLines.removeAllViews()
        lyricViews.clear()
        lyricTimes.clear()
        lyricActiveIndex = -1
        if (data.lines.isEmpty()) {
            val empty = TextView(this).apply {
                text = getString(R.string.lyrics_none)
                gravity = android.view.Gravity.CENTER
                textSize = 13f
                setTextColor(cOnSurfaceVar)
                setPadding(0, (24 * resources.displayMetrics.density).toInt(), 0, 0)
            }
            lyricLines.addView(empty)
            return
        }
        val pad = (6 * resources.displayMetrics.density).toInt()
        val density = resources.displayMetrics.density
        for (line in data.lines) {
            val tv = TextView(this).apply {
                text = line.text.ifEmpty { " " }
                gravity = android.view.Gravity.CENTER
                // 手表可读：默认次级、稍大；当前行再放大由高亮逻辑动态调整
                textSize = 15f
                setTextColor(cOnSurfaceVar)
                setPadding(0, pad, 0, pad)
                setLineSpacing(2 * density, 1f)
                // 带时间戳的歌词行：整行可点直接 seek 到该时间
                if (line.timeMs != null) {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val t = line.timeMs ?: return@setOnClickListener
                        isSeeking = true
                        lastPositionMs = t.toInt()
                        positionAtMs = SystemClock.elapsedRealtime()
                        MusicService.send(this@PlayerActivity, MusicService.ACTION_SEEK) {
                            putExtra(MusicService.EXTRA_SEEK_MS, t)
                        }
                        // 松手后由下一帧广播矫正 isSeeking
                        lyricLines.postDelayed({ isSeeking = false }, 300)
                    }
                }
            }
            lyricViews.add(tv)
            line.timeMs?.let { lyricTimes.add(it) }
            lyricLines.addView(tv)
        }
    }

    /** 高亮当前时间对应的歌词行并滚动居中；当前行放大 + 主色，其余行淡出（Rhythm 聚焦排版） */
    private fun updateLyricHighlight(positionMs: Int) {
        if (!lyricTimed || lyricViews.isEmpty() || lyricTimes.isEmpty()) return
        // 二分查找最后一个 timeMs <= position 的行
        var lo = 0
        var hi = lyricTimes.size - 1
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lyricTimes[mid] <= positionMs) {
                idx = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (idx == lyricActiveIndex) return
        val density = resources.displayMetrics.density
        lyricActiveIndex.takeIf { it >= 0 && it < lyricViews.size }?.let { old ->
            lyricViews[old].setTextColor(cOnSurfaceVar)
            lyricViews[old].setTextSize(15f)
            lyricViews[old].setTypeface(null, Typeface.NORMAL)
            lyricViews[old].alpha = 0.62f
        }
        lyricActiveIndex = idx
        idx.takeIf { it >= 0 && it < lyricViews.size }?.let { cur ->
            val v = lyricViews[cur]
            v.setTextColor(cPrimary)
            v.setTextSize(19f)            // 当前行放大（手表聚焦可读）
            v.setTypeface(null, Typeface.BOLD)
            v.alpha = 1f
            // 滚动把当前行放到屏幕中上（约 1/3 处），Rhythm 歌词聚焦排版
            val target = (v.top - lyricsScroll.height / 3).coerceAtLeast(0)
            lyricsScroll.smoothScrollTo(0, target)
        }
    }

    /** 倍速显示：1x / 1.25x / 1.5x / 2x / 0.5x / 0.75x（倒放状态由倒放按钮高亮表达） */
    private fun formatSpeed(speed: Float): String {
        val positive = kotlin.math.abs(speed)
        return if (Math.abs(positive - positive.toInt()) < 0.01f) {
            String.format(Locale.US, "%dx", positive.toInt())
        } else {
            String.format(Locale.US, "%sx", positive)
        }
    }

    /** 文件大小显示 */
    private fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576f)
        bytes >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
        else -> String.format(Locale.US, "%d B", bytes)
    }

    /** 毫秒转为 mm:ss */
    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
    }
}
