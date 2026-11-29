package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.SystemClock
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaylistManager
import java.util.Locale

/**
 * 完全遵循 WMD3 播放页（独立页面 · 环形波浪版）：
 * - 波浪线进度环**围着中央播放/暂停按钮**（官方 WavyCircularProgressIndicator 形态）；
 * - 波形推进随播放位置/时长走：进度端点一整圈 = 一首歌时长，相位仅播放中行进、随倍速缩放，
 *   暂停即静止 —— 不是恒定动画；沿环拖动即可 seek；
 * - 上一首/下一首在环内两侧；底部“‹ 返回”回弧形版播放页。
 */
class Wmd3PlayerActivity : AppCompatActivity() {

    // —— 语义色缓存（onCreate 解析，倒放按钮高亮用，随 MD3/MIMUX 自动换肤）——
    private var cPrimary = 0        // skin_primary 强调色
    private var cOnSurface = 0      // skin_on_surface 正文

    private lateinit var textWmd3Title: TextView
    private lateinit var textWmd3Artist: TextView
    private lateinit var wavyCircular: WavyCircularProgressView
    private lateinit var textWmd3Elapsed: TextView
    private lateinit var textWmd3Total: TextView
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnPrevious: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnBack: Button
    private lateinit var btnWmd3Reverse: ImageButton

    /** 用户是否正在拖动波浪环；拖动期间广播不覆盖进度显示 */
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
            val prepare = intent.getIntExtra(MusicService.EXTRA_REVERSE_PREPARE, -1)
            render(song, playing, position, duration, speed, prepare)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 按全局风格套用整套风格主题（MD3 / MIMUX）
        ThemeManager.applyTheme(this)
        setContentView(R.layout.activity_wmd3_player)
        resolveSkinColors()

        textWmd3Title = findViewById(R.id.text_wmd3_title)
        textWmd3Artist = findViewById(R.id.text_wmd3_artist)
        wavyCircular = findViewById(R.id.wavy_circular)
        textWmd3Elapsed = findViewById(R.id.text_wmd3_elapsed)
        textWmd3Total = findViewById(R.id.text_wmd3_total)
        btnPlayPause = findViewById(R.id.btn_wmd3_play_pause)
        btnPrevious = findViewById(R.id.btn_wmd3_previous)
        btnNext = findViewById(R.id.btn_wmd3_next)
        btnBack = findViewById(R.id.btn_wmd3_back)
        btnWmd3Reverse = findViewById(R.id.btn_wmd3_reverse)

        // 控制按钮：统一通过服务发送指令
        btnPlayPause.setOnClickListener { MusicService.send(this, MusicService.ACTION_TOGGLE) }
        btnPrevious.setOnClickListener { MusicService.send(this, MusicService.ACTION_PREV) }
        btnNext.setOnClickListener { MusicService.send(this, MusicService.ACTION_NEXT) }
        btnWmd3Reverse.setOnClickListener { MusicService.send(this, MusicService.ACTION_REVERSE) }
        btnBack.setOnClickListener { finish() }

        // 环形波浪：拖动实时预览时间，松手跳转并即时矫正
        wavyCircular.onSeekListener = object : WavyCircularProgressView.OnSeekListener {
            override fun onSeekStart() {
                isSeeking = true
            }

            override fun onSeekProgress(progress: Int) {
                if (currentDurationMs > 0) {
                    val targetMs = progress * currentDurationMs / 1000
                    textWmd3Elapsed.text = formatTime(targetMs)
                }
            }

            override fun onSeekEnd(progress: Int) {
                isSeeking = false
                if (currentDurationMs > 0) {
                    val targetMs = progress * currentDurationMs / 1000
                    // 用户调整后立即矫正插值基准（不等下一次广播）
                    lastPositionMs = targetMs
                    positionAtMs = SystemClock.elapsedRealtime()
                    MusicService.send(this@Wmd3PlayerActivity, MusicService.ACTION_SEEK) {
                        putExtra(MusicService.EXTRA_SEEK_MS, targetMs.toLong())
                    }
                }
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

    /** 根据状态刷新界面 */
    private fun render(
        song: Song,
        playing: Boolean,
        positionMs: Int,
        durationMs: Int,
        speed: Float = 1f,
        preparePercent: Int = -1
    ) {
        textWmd3Title.text = song.title.ifEmpty { getString(R.string.unknown_title) }
        textWmd3Artist.text = song.artist.ifEmpty { getString(R.string.unknown_artist) }
        // MD3：播放/暂停通过切换图标体现下一步动作，而非文字
        btnPlayPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        btnPlayPause.contentDescription = getString(if (playing) R.string.action_pause else R.string.action_play)
        // 记录插值基准（本地按倍速外推位置，消除广播间隔造成的进度滞后）
        lastPositionMs = positionMs
        positionAtMs = SystemClock.elapsedRealtime()
        currentDurationMs = durationMs
        isPlayingFlag = playing
        lastSpeed = speed
        lastPreparePercent = preparePercent
        val display = displayPosition()
        val progressScaled = if (durationMs > 0) display * 1000 / durationMs else 0
        if (!isSeeking) {
            wavyCircular.setProgress(progressScaled)
        }
        // 波形相位行进状态与速度（随播放/倍速）；准备中不推进波形
        wavyCircular.setPlaying(playing && preparePercent < 0)
        wavyCircular.setSpeedFactor(speed)
        // 准备中显示“准备中 n%”，位置停在发起倒放处
        textWmd3Elapsed.text = if (preparePercent >= 0)
            getString(R.string.reverse_prepare_fmt, preparePercent) else formatTime(display)
        textWmd3Total.text = formatTime(durationMs)
        // 倒放按钮高亮（负倍速 = 倒放中）
        btnWmd3Reverse.setColorFilter(if (speed < -0.001f) cPrimary else cOnSurface)
    }

    /** 解析当前主题的 skin_* 语义色到字段 */
    private fun resolveSkinColors() {
        val st = obtainStyledAttributes(R.styleable.SkinAttrs)
        cPrimary = st.getColor(R.styleable.SkinAttrs_skin_primary, 0)
        cOnSurface = st.getColor(R.styleable.SkinAttrs_skin_on_surface, 0)
        st.recycle()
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

    /** 毫秒转为 mm:ss */
    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
    }
}
