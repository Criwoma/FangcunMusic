package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaylistManager
import java.util.Locale

/**
 * iPod 风格播放页（Now Playing 精简版，适配 DW99 方屏 368×448，浅色主题）：
 * - 顶部小标题栏歌名（单行省略）；中部艺术家、双端时间与细线性只读进度条（不提供 seek）；
 * - 底部经典点击转盘（ClickWheelView，对齐真 iPod Now Playing）：
 *   中心键=播放/暂停（ACTION_TOGGLE）、左=上一首、右=下一首、
 *   上=Menu 打开 iPod 主界面（IpodHomeActivity）、下=播放模式循环切换（ACTION_MODE），
 *   环带扫动=快进/快退（DRAG_SCRUB：顺时针快进、逆时针快退，onScrub 回调相对 seek，
 *   中心显示「‹‹ 快退 / ›› 快进」，标题栏同步提示 1.5 秒后恢复；音量拖动仅主菜单页用）；
 * - 状态刷新走 MusicService 的 BROADCAST_STATE 广播（onStart 注册 / onStop 注销），
 *   进入页面先用 lastSnapshot 立即渲染；全部控制指令通过 MusicService.send(...) 发送；
 * - 入口：IpodHomeActivity「音乐」歌曲列表或 WMD3 播放页“更多”菜单 →「iPod 播放器」。
 */
class IpodPlayerActivity : AppCompatActivity() {

    companion object {
        /** 标题栏扫动快进/快退提示的停留时长（毫秒），与转盘中心浮层同步 */
        private const val VOLUME_HINT_MS = 1500L

        /** 静态引用：供 IpodHomeActivity「退出 iPod」统一关闭 iPod 页面（finishAll 惯用法） */
        var instance: IpodPlayerActivity? = null
            private set
    }

    private lateinit var textTitle: TextView
    private lateinit var textArtist: TextView
    private lateinit var textTimeElapsed: TextView
    private lateinit var textTimeTotal: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var wheelView: ClickWheelView

    /** 标题栏提示恢复计时：扫动快进/快退时临时显示方向提示，1.5 秒后恢复歌名 */
    private val uiHandler = Handler(Looper.getMainLooper())
    private val restoreTitleRunnable = Runnable { showSongTitle() }

    /** 最近一次状态里的曲目总时长（毫秒） */
    private var currentDurationMs = 0

    /** 最近一次广播的播放位置（毫秒）与其到达时刻，用于本地插值 */
    private var lastPositionMs = 0
    private var positionAtMs = 0L

    /** 最近一次播放状态与倍速（本地插值用） */
    private var isPlayingFlag = false
    private var lastSpeed = 1.0f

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
            val speed = intent.getFloatExtra(MusicService.EXTRA_SPEED, 1f)
            render(song, playing, position, duration, speed)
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
        // Now Playing 页：转盘环带拖动 = 扫动快进/快退（真 iPod Now Playing 核心手势）
        wheelView.dragMode = ClickWheelView.DRAG_SCRUB

        // 转盘交互：轻点分区走服务指令；环带拖动 = 扫动快进快退，本页 seek 并同步标题栏提示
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
                        // Menu：打开 iPod 主界面（主菜单页，不再直接 finish 回 WMD3）
                        startActivity(Intent(this@IpodPlayerActivity, IpodHomeActivity::class.java))
                    ClickWheelView.SECTOR_BOTTOM ->
                        // 下扇区：播放模式循环切换（顺序/列表循环/单曲循环/随机，切换后服务 Toast 提示）
                        MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_MODE)
                }
            }

            override fun onVolumeChanged(level: Int, max: Int) {
                // Now Playing 页不使用音量拖动，保留空实现
            }

            override fun onScrub(deltaMs: Long) {
                // 环带扫动快进/快退：相对当前位置 seek，标题栏短暂显示方向提示
                val target = (lastPositionMs + deltaMs).toInt().coerceIn(0, currentDurationMs)
                MusicService.send(this@IpodPlayerActivity, MusicService.ACTION_SEEK) {
                    putExtra(MusicService.EXTRA_SEEK_MS, target.toLong())
                }
                textTitle.text = if (deltaMs > 0) getString(R.string.ipod_scrub_forward)
                else getString(R.string.ipod_scrub_back)
                uiHandler.removeCallbacks(restoreTitleRunnable)
                uiHandler.postDelayed(restoreTitleRunnable, VOLUME_HINT_MS)
            }
        }

        // 进入界面时若已有当前曲目，先渲染一次静态信息
        PlaylistManager.current?.let { render(it, false, 0, it.duration.toInt()) }
    }

    override fun onStart() {
        super.onStart()
        // 动态注册状态广播（Android 8.1 兼容写法）
        registerReceiver(stateReceiver, IntentFilter(MusicService.BROADCAST_STATE))
        // 服务若已在播放，用最近一次快照立即恢复界面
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

    /** 根据状态刷新界面（进度条与时间为只读展示，仅随状态广播与本地插值走动） */
    private fun render(
        song: Song,
        playing: Boolean,
        positionMs: Int,
        durationMs: Int,
        speed: Float = 1f
    ) {
        showSongTitle(song.title)
        textArtist.text = song.artist.ifEmpty { getString(R.string.unknown_artist) }
        // 记录插值基准（本地按倍速外推位置，消除广播间隔造成的时间滞后）
        lastPositionMs = positionMs
        positionAtMs = SystemClock.elapsedRealtime()
        currentDurationMs = durationMs
        isPlayingFlag = playing
        lastSpeed = speed
        val display = displayPosition()
        textTimeElapsed.text = formatTime(display)
        textTimeTotal.text = formatTime(durationMs)
        val p = if (durationMs > 0) display * 1000 / durationMs else 0
        progressBar.progress = p
        // 播放/暂停通过中心键图标切换体现（播放中显示暂停、暂停中显示播放）
        wheelView.setPlaying(playing)
    }

    /** 标题栏恢复歌名（扫动提示结束后调用）；不传参时取当前曲目 */
    private fun showSongTitle(title: String = PlaylistManager.current?.title ?: "") {
        textTitle.text = title.ifEmpty { getString(R.string.unknown_title) }
    }

    /** 本地插值：按倍速把最近一次广播位置外推到当前时刻 */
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
