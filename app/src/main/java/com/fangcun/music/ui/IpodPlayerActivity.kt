package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.data.LyricLine
import com.fangcun.music.data.LyricsData
import com.fangcun.music.data.LyricsLoader
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaylistManager
import java.util.Locale

/**
 * iPod 风格播放页（0.10.3 重写）。
 *
 * 本轮改动（相对旧版）：
 * 1. **补上封面**：旧版只有文字与进度条，视觉上空得像坏了一半；现在顶部显示专辑封面；
 * 2. **点击歌名打开歌词**（用户明确要求）：点歌名或左滑呼出全屏歌词层，
 *    点「关闭」或右滑收起；歌词高亮与滚动逻辑与弧形版一致（逐行主色 + 当前行放大）；
 * 3. **补齐停止态**：响应服务新增的 BROADCAST_GLOBAL_STOP，切歌瞬间立即清空旧曲显示，
 *    不再出现「界面还停在上一首」的错觉；
 * 4. 转盘行为保持不变：中心=播放/暂停、左右=上/下一首、上=主菜单、下=播放模式、
 *    环带扫动=快进/快退。
 *
 * 视觉域：本页属于 iPod 风格域，颜色全部取自 colors_ipod.xml，**不参与** MIMUX / MD3 换肤
 * （域隔离铁律：ipod_* 只属 iPod 域）。
 *
 * 入口：IpodHomeActivity「正在播放」/ 歌曲列表点击 / 播放页「更多」菜单。
 */
class IpodPlayerActivity : AppCompatActivity() {

    companion object {
        /** 标题栏扫动提示的停留时长（毫秒） */
        private const val HINT_MS = 1500L

        /** 歌词高亮提前量（毫秒），与弧形版一致 */
        private const val LYRIC_LEAD_MS = 300L

        /** 静态引用：供 IpodHomeActivity「退出 iPod」统一关闭 iPod 页面 */
        var instance: IpodPlayerActivity? = null
            private set
    }

    private lateinit var textTitle: TextView
    private lateinit var textArtist: TextView
    private lateinit var textTimeElapsed: TextView
    private lateinit var textTimeTotal: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var wheelView: ClickWheelView
    private lateinit var imgCover: ImageView

    private lateinit var lyricsPanel: View
    private lateinit var lyricLines: android.widget.LinearLayout
    private lateinit var lyricsScroll: android.widget.ScrollView

    /** 标题栏提示恢复计时 */
    private val uiHandler = Handler(Looper.getMainLooper())
    private val restoreTitleRunnable = Runnable { showSongTitle() }

    private var currentDurationMs = 0
    private var lastPositionMs = 0
    private var positionAtMs = 0L
    private var isPlayingFlag = false
    private var lastSpeed = 1.0f

    /** 歌词状态 */
    private var lyricKey: String? = null
    private var lyricTimed = false
    private var lyricActiveIndex = -1
    private val lyricViews = ArrayList<TextView>()
    private val lyricTimes = ArrayList<Long>()
    private var lyricLinesData: List<LyricLine> = emptyList()

    /** 封面加载的复用校验键 */
    private var coverKey: String? = null

    private val stateReceiver = object : BroadcastReceiver() {
        // minSdk 21 需用旧版 getSerializableExtra
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MusicService.BROADCAST_GLOBAL_STOP -> {
                    // 全局停止：先让界面进入静止态，避免切歌瞬间还显示上一首在走
                    isPlayingFlag = false
                    wheelView.setPlaying(false)
                    stopLyricScrollState()
                }
                MusicService.BROADCAST_STATE -> {
                    val song = intent.getSerializableExtra(MusicService.EXTRA_SONG) as? Song ?: return
                    val playing = intent.getBooleanExtra(MusicService.EXTRA_PLAYING, false)
                    val position = intent.getIntExtra(MusicService.EXTRA_POSITION, 0)
                    val duration = intent.getIntExtra(MusicService.EXTRA_DURATION, 0)
                    val speed = intent.getFloatExtra(MusicService.EXTRA_SPEED, 1f)
                    render(song, playing, position, duration, speed)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instance = this
        setContentView(R.layout.activity_ipod_player)

        textTitle = findViewById(R.id.text_ipod_title)
        textArtist = findViewById(R.id.text_ipod_artist)
        textTimeElapsed = findViewById(R.id.text_ipod_time_elapsed)
        textTimeTotal = findViewById(R.id.text_ipod_time_total)
        progressBar = findViewById(R.id.progress_ipod)
        wheelView = findViewById(R.id.click_wheel)
        imgCover = findViewById(R.id.img_ipod_cover)
        // 返回键（0.10.3）：iPod 播放页之前没有返回入口
        findViewById<android.widget.ImageButton>(R.id.btn_ipod_back).setOnClickListener { finish() }
        lyricsPanel = findViewById(R.id.ipod_lyrics_panel)
        lyricLines = findViewById(R.id.ipod_lyric_lines)
        lyricsScroll = findViewById(R.id.ipod_lyrics_scroll)

        // Now Playing 页：环带拖动 = 扫动快进/快退（真 iPod Now Playing 核心手势）
        wheelView.dragMode = ClickWheelView.DRAG_SCRUB

        wheelView.onWheelListener = object : ClickWheelView.OnWheelListener {
            override fun onWheelTap(sector: Int) {
                when (sector) {
                    ClickWheelView.SECTOR_CENTER ->
                        MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_TOGGLE)
                    ClickWheelView.SECTOR_PREV ->
                        MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_PREV)
                    ClickWheelView.SECTOR_NEXT ->
                        MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_NEXT)
                    ClickWheelView.SECTOR_MENU ->
                        startActivity(Intent(this@IpodPlayerActivity, IpodHomeActivity::class.java))
                    ClickWheelView.SECTOR_BOTTOM ->
                        MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_MODE)
                }
            }

            override fun onVolumeChanged(level: Int, max: Int) {
                // Now Playing 页不使用音量拖动
            }

            override fun onScrub(deltaMs: Long) {
                val target = (lastPositionMs + deltaMs).toInt().coerceIn(0, currentDurationMs)
                MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_SEEK) {
                    putExtra(MusicService.EXTRA_SEEK_MS, target.toLong())
                }
                // 扫动后立即本地矫正，手感不等广播
                lastPositionMs = target
                positionAtMs = SystemClock.elapsedRealtime()
                textTimeElapsed.text = formatTime(target)
                textTitle.text = if (deltaMs > 0) getString(R.string.ipod_scrub_forward)
                else getString(R.string.ipod_scrub_back)
                uiHandler.removeCallbacks(restoreTitleRunnable)
                uiHandler.postDelayed(restoreTitleRunnable, HINT_MS)
            }
        }

        // 点击歌名：打开歌词（用户要求：点歌名进歌词）
        textTitle.setOnClickListener { openLyrics() }
        findViewById<TextView>(R.id.btn_ipod_lyrics_close).setOnClickListener { closeLyrics() }

        PlaylistManager.current?.let { render(it, false, 0, it.duration.toInt()) }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(MusicService.BROADCAST_STATE)
            addAction(MusicService.BROADCAST_GLOBAL_STOP)
        }
        registerReceiver(stateReceiver, filter)
        MusicService.lastSnapshot?.let {
            render(it.song, it.playing, it.position, it.duration, it.speed)
        }
    }

    override fun onStop() {
        unregisterReceiver(stateReceiver)
        super.onStop()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(restoreTitleRunnable)
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** 根据状态刷新界面 */
    private fun render(
        song: Song,
        playing: Boolean,
        positionMs: Int,
        durationMs: Int,
        speed: Float = 1f
    ) {
        showSongTitle(song.title)
        textArtist.text = song.artist.ifEmpty { getString(R.string.unknown_artist) }
        lastPositionMs = positionMs
        positionAtMs = SystemClock.elapsedRealtime()
        currentDurationMs = durationMs
        isPlayingFlag = playing
        lastSpeed = speed

        val display = displayPosition()
        textTimeElapsed.text = formatTime(display)
        textTimeTotal.text = formatTime(durationMs)
        progressBar.progress = if (durationMs > 0) display * 1000 / durationMs else 0
        wheelView.setPlaying(playing)

        loadCover(song)
        renderLyrics(song)
        if (lyricsPanel.visibility == View.VISIBLE) {
            updateLyricHighlight(display + LYRIC_LEAD_MS.toInt())
        }
    }

    /** 封面：占位图 → 异步内嵌封面；用 tag 校验避免切歌竞态 */
    private fun loadCover(song: Song) {
        if (coverKey == song.data) return
        coverKey = song.data
        imgCover.tag = song.data
        imgCover.setImageResource(R.drawable.ic_music_note)
        val pad = (22 * resources.displayMetrics.density).toInt()
        imgCover.setPadding(pad, pad, pad, pad)
        imgCover.clipToOutline = false
        AlbumArtLoader.load(song) { bitmap ->
            if (bitmap != null && imgCover.tag == song.data) {
                imgCover.setImageBitmap(bitmap)
                imgCover.setPadding(0, 0, 0, 0)
                imgCover.clipToOutline = true
            }
        }
    }

    /** 标题栏恢复歌名 */
    private fun showSongTitle(title: String = PlaylistManager.current?.title ?: "") {
        textTitle.text = title.ifEmpty { getString(R.string.unknown_title) }
    }

    // ---------- 歌词（0.10.3 新增：点歌名进入） ----------

    private fun openLyrics() {
        PlaylistManager.current?.let { song ->
            renderLyrics(song)
            updateLyricHighlight(displayPosition() + LYRIC_LEAD_MS.toInt())
        }
        lyricsPanel.visibility = View.VISIBLE
    }

    private fun closeLyrics() {
        lyricsPanel.visibility = View.GONE
    }

    /** 全局停止时把歌词高亮复位，避免停止后仍停在某一行高亮上 */
    private fun stopLyricScrollState() {
        lyricActiveIndex = -1
    }

    /** 歌词加载：本地 .lrc → LRCLIB 在线 */
    private fun renderLyrics(song: Song) {
        if (song.data == lyricKey) return
        lyricKey = song.data
        lyricLines.removeAllViews()
        lyricViews.clear()
        lyricTimes.clear()
        lyricLinesData = emptyList()
        lyricTimed = false
        lyricActiveIndex = -1
        LyricsLoader.load(song) { data ->
            if (song.data != lyricKey) return@load   // 切歌竞态校验
            lyricLinesData = data.lines
            lyricTimed = data.isTimed
            buildLyricViews(data)
            updateLyricHighlight(displayPosition() + LYRIC_LEAD_MS.toInt())
        }
    }

    /** 逐行铺歌词（当前行放大 + iPod 蓝高亮；带时间戳的行可点跳转） */
    private fun buildLyricViews(data: LyricsData) {
        lyricLines.removeAllViews()
        lyricViews.clear()
        lyricTimes.clear()
        lyricActiveIndex = -1
        val density = resources.displayMetrics.density
        if (data.lines.isEmpty()) {
            lyricLines.addView(TextView(this).apply {
                text = getString(R.string.lyrics_none)
                gravity = android.view.Gravity.CENTER
                textSize = 12f
                setTextColor(getColorCompat(R.color.ipod_text_secondary))
                setPadding(0, (24 * density).toInt(), 0, 0)
            })
            return
        }
        val pad = (5 * density).toInt()
        for (line in data.lines) {
            val tv = TextView(this).apply {
                text = line.text.ifEmpty { " " }
                gravity = android.view.Gravity.CENTER
                textSize = 13f
                setTextColor(getColorCompat(R.color.ipod_text_secondary))
                setPadding(0, pad, 0, pad)
                setLineSpacing(2 * density, 1f)
                if (line.timeMs != null) {
                    isClickable = true
                    setOnClickListener {
                        val t = line.timeMs ?: return@setOnClickListener
                        lastPositionMs = t.toInt()
                        positionAtMs = SystemClock.elapsedRealtime()
                        MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_SEEK) {
                            putExtra(MusicService.EXTRA_SEEK_MS, t)
                        }
                        updateLyricHighlight(t.toInt() + LYRIC_LEAD_MS.toInt())
                    }
                }
            }
            lyricViews.add(tv)
            line.timeMs?.let { lyricTimes.add(it) }
            lyricLines.addView(tv)
        }
    }

    /** 高亮当前行并滚动居中 */
    private fun updateLyricHighlight(positionMs: Int) {
        if (!lyricTimed || lyricViews.isEmpty() || lyricTimes.isEmpty()) return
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
        lyricActiveIndex.takeIf { it in lyricViews.indices }?.let { old ->
            lyricViews[old].setTextColor(getColorCompat(R.color.ipod_text_secondary))
            lyricViews[old].setTextSize(13f)
            lyricViews[old].setTypeface(null, Typeface.NORMAL)
        }
        lyricActiveIndex = idx
        idx.takeIf { it in lyricViews.indices }?.let { cur ->
            val v = lyricViews[cur]
            v.setTextColor(getColorCompat(R.color.ipod_highlight))
            v.setTextSize(16f)
            v.setTypeface(null, Typeface.BOLD)
            val target = (v.top - lyricsScroll.height / 3).coerceAtLeast(0)
            lyricsScroll.smoothScrollTo(0, target)
        }
    }

    private fun getColorCompat(res: Int): Int =
        androidx.core.content.ContextCompat.getColor(this, res)

    /** 本地插值：按倍速外推位置 */
    private fun displayPosition(): Int {
        if (!isPlayingFlag || currentDurationMs <= 0) return lastPositionMs
        val elapsed = (SystemClock.elapsedRealtime() - positionAtMs).coerceAtLeast(0)
        val spd = if (lastSpeed > 0.01f) lastSpeed else 1f
        return (lastPositionMs + elapsed * spd).toInt().coerceIn(0, currentDurationMs)
    }

    /** 毫秒转为 mm:ss */
    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
    }
}
