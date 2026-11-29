package com.fangcun.music.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.media.session.MediaButtonReceiver
import com.fangcun.music.data.LyricLine
import com.fangcun.music.data.LyricsLoader
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.fangcun.music.R
import com.fangcun.music.model.Song

/**
 * 播放状态快照：Activity 进入播放页时可立即读取渲染，无需等待下一次广播。
 */
data class PlaybackSnapshot(
    val song: Song,
    val playing: Boolean,
    val position: Int,
    val duration: Int,
    val mode: PlayMode,
    val speed: Float,     // 当前倍速；负值表示倒放中
    val sessionId: Int,   // 播放器音频会话 ID（真实频谱可视化用）
    val sleepMinutes: Int = 0  // 睡眠定时剩余档位（0 = 未启用；0.10.3）
)

/**
 * 音乐播放前台服务：承载 MediaPlayer，保证切到后台/息屏后仍可持续播放。
 *
 * 通信方式（框架阶段，简单可靠）：
 * - 外部通过 startService 携带 action 发送控制指令（播放/暂停/切歌/跳转/模式/倍速/倒放等）；
 * - 服务通过 sendBroadcast 回传状态，Activity 注册接收器刷新 UI；
 * - 播放期间服务每 1 秒广播一次进度，保证播放页时间与进度条持续走动。
 */
class MusicService : Service(), MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener {

    companion object {
        const val CHANNEL_ID = "watch_music_playback"

        // 控制指令 action
        const val ACTION_PLAY = "com.fangcun.music.action.PLAY"
        const val ACTION_PAUSE = "com.fangcun.music.action.PAUSE"
        const val ACTION_TOGGLE = "com.fangcun.music.action.TOGGLE"
        const val ACTION_NEXT = "com.fangcun.music.action.NEXT"
        const val ACTION_PREV = "com.fangcun.music.action.PREV"
        const val ACTION_STOP = "com.fangcun.music.action.STOP"
        const val ACTION_SEEK = "com.fangcun.music.action.SEEK"     // 跳转播放进度
        const val ACTION_MODE = "com.fangcun.music.action.MODE"     // 切换播放模式
        const val ACTION_SPEED = "com.fangcun.music.action.SPEED"   // 切换倍速档位
        const val ACTION_REVERSE = "com.fangcun.music.action.REVERSE" // 倒放开/关

        // 状态广播 action 与附加字段
        const val BROADCAST_STATE = "com.fangcun.music.STATE"

        /**
         * 全局停止广播（0.10.3 新增）：在「开始播放另一首」之前先行发出，
         * 让界面/通知/任何监听者立即进入停止态。
         * 之所以单独一条广播而不是复用 BROADCAST_STATE：状态广播必须携带 Song，
         * 而停止时还没有新曲目，无法构造合法状态；用独立动作语义更清晰。
         */
        const val BROADCAST_GLOBAL_STOP = "com.fangcun.music.GLOBAL_STOP"
        const val EXTRA_SONG = "extra_song"
        const val EXTRA_PLAYING = "extra_playing"
        const val EXTRA_POSITION = "extra_position"
        const val EXTRA_DURATION = "extra_duration"
        const val EXTRA_MODE = "extra_mode"          // 当前播放模式（PlayMode.name）
        const val EXTRA_SEEK_MS = "extra_seek_ms"    // 跳转目标位置（毫秒）
        const val EXTRA_SPEED = "extra_speed"        // 当前倍速（负值 = 倒放中）
        const val EXTRA_SESSION_ID = "extra_session_id" // 音频会话 ID（频谱可视化用）
        const val EXTRA_REVERSE_PREPARE = "extra_reverse_prepare" // 倒放解码准备进度 0-100；-1 = 不在准备中

        /** 播放期间状态广播间隔（毫秒）：300ms 高频刷新，供弧形进度环与歌词逐行同步 */
        private const val TICK_INTERVAL_MS = 300L

        /** 播放偏好持久化用的 SharedPreferences（模式/倍速） */
        private const val PREFS_NAME = "player_prefs"
        private const val KEY_PLAY_MODE = "play_mode"
        private const val KEY_SPEED = "playback_speed"
        /** 弱硬件保底：仅倒放最近 N 分钟（0 = 关，默认关；只解码当前位置之前 N 分钟段） */
        private const val KEY_REVERSE_RECENT_MIN = "reverse_recent_minutes"

        /** 睡眠定时档位（分钟），0 = 关闭；供设置页与播放页共用 */
        const val ACTION_SLEEP_TIMER = "com.fangcun.music.action.SLEEP_TIMER"
        const val EXTRA_SLEEP_MINUTES = "extra_sleep_minutes"

        /** 可循环的倍速档位（点击倍速按钮按此顺序切换） */
        val SPEED_STEPS = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.5f, 0.75f)

        /** 最近一次状态快照，供播放页启动时立即渲染 */
        @Volatile
        var lastSnapshot: PlaybackSnapshot? = null

        /** 便捷方法：向服务发送一个控制指令（自动兼容 Android 8+ 的前台服务启动限制；configure 可附加 Extra） */
        fun send(context: Context, action: String, configure: Intent.() -> Unit = {}) {
            val intent = Intent(context, MusicService::class.java).setAction(action).apply(configure)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private var mediaPlayer: MediaPlayer? = null
    private lateinit var mediaSession: MediaSessionCompat
    private var isPlaying = false

    /** 记录 MediaPlayer 当前已加载的文件路径，用于判断是否需要重新装载数据源 */
    private var loadedPath: String? = null

    /** 手动跳转后 MediaPlayer 的 currentPosition 可能尚未到位，先以该目标值广播一次 */
    private var pendingSeekMs: Int = -1

    /** 通知栏歌词状态：当前曲目解析结果与上次已通知内容（节流用） */
    private var lyricLines: List<LyricLine> = emptyList()
    private var lyricTimed = false
    private var lastNotifiedLyric: String? = null
    private var lastNotifiedProgressBucket = -1

    /** 耳机/蓝牙断开（AUDIO_BECOMING_NOISY）时自动暂停 */
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPlaying) pause()
        }
    }

    /** 当前正向倍速（正数；倒放时对播放器应用其相反数） */
    private var speed: Float = 1.0f

    /** 是否处于倒放状态（0.9.0 起改为软件倒放：PCM 反向 + AudioTrack，不再依赖系统负倍速） */
    private var isReversing = false

    /**
     * 真正的倒放引擎（0.9.0 完全重做）：
     * 旧实现 MediaPlayer.setSpeed(-speed) 在展锐 8541E / Android 8.1 上硬件解码器不支持
     * 负速率，一开就异常或无声。改为解码整曲 PCM → 反向写入 AudioTrack 播放。
     */
    private var reversePlayer: ReversePlayer? = null

    /** 倒放时被暂停的正向播放进度（毫秒），退出倒放时从此处恢复 MediaPlayer */
    private var reverseResumePositionMs = 0

    /** 倒放解码准备进度 0-100；-1 = 不在准备中 */
    @Volatile
    private var reversePreparePercent = -1

    /**
     * 睡眠定时器（0.10.3）：到点自动暂停。
     * 回调里只暂停不停止 —— 暂停保留进度，手表端醒来按一下即可续听。
     */
    private val sleepTimer = SleepTimer(
        onExpire = {
            if (isPlaying || isReversing) {
                pause()
                Toast.makeText(this, R.string.sleep_timer_paused, Toast.LENGTH_SHORT).show()
            }
            broadcastState()
        },
        onTick = {
            // 剩余时间变化时刷新一次状态（30 秒粒度，避免手表端 UI 反复重绘）
            if (isPlaying) broadcastState()
        }
    )

    /** 播放期间定时广播进度的处理器 */
    private val tickerHandler = Handler(Looper.getMainLooper())

    /** 主线程处理器：倒放引擎在工作线程回调，切回主线程更新状态/广播 */
    private val mainHandler = Handler(Looper.getMainLooper())
    private val tickerRunnable = object : Runnable {
        override fun run() {
            if (isPlaying) {
                broadcastState()
                // 通知栏进度与歌词更新（节流：歌词行变化或每 5 秒刷新一次进度）
                val position = mediaPlayer?.currentPosition ?: 0
                // ★ 播放健康信号（0.10.4）：进度真的推进了才认为这首是好的。
                //   这是唯一可靠的判据 —— 坏文件的 start() 往往也返回成功，
                //   真正失败要等异步 onError，所以不能拿 start() 当成功。
                if (position > 0) markPlaybackHealthy()
                val line = activeLyricLine(position)
                val bucket = (position / 5000).toInt()
                if (line != lastNotifiedLyric || bucket != lastNotifiedProgressBucket) {
                    lastNotifiedLyric = line
                    lastNotifiedProgressBucket = bucket
                    PlaylistManager.current?.let { showNotification(it) }
                }
                tickerHandler.postDelayed(this, TICK_INTERVAL_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        // 恢复上次的播放模式与倍速
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        PlaylistManager.mode = PlayMode.fromName(prefs.getString(KEY_PLAY_MODE, null))
        speed = prefs.getFloat(KEY_SPEED, 1.0f)
        if (speed <= 0f || SPEED_STEPS.none { Math.abs(it - speed) < 0.001f }) speed = 1.0f

        // 初始化软件倒放引擎（倒放重做）：解码 PCM 反向写入 AudioTrack
        initReversePlayer()

        // Service 启动时清理超限缓存（LRU 驱逐，总上限见 ReverseCacheManager.DEFAULT_MAX_BYTES）
        ReverseCacheManager.enforceLimit(cacheDir)

        mediaSession = MediaSessionCompat(this, "WatchMusicSession").apply {
            isActive = true
            // 蓝牙 AVRCP / 耳机线控：MediaSession 回调统一接管
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    play()
                }

                override fun onPause() {
                    pause()
                }

                override fun onSkipToNext() {
                    playSong(PlaylistManager.next())
                }

                override fun onSkipToPrevious() {
                    playSong(PlaylistManager.previous())
                }

                override fun onSeekTo(pos: Long) {
                    seekTo(pos.toInt())
                }
            })
        }
        // 耳机/蓝牙断开时自动暂停
        registerReceiver(noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService 拉起后必须在 5 秒内置前台（Android 8.0 后台限制），
        // 任何指令路径都先确保前台通知存在，再处理指令，避免无曲目时的 ANR
        ensureForeground()
        when (intent?.action) {
            ACTION_PLAY -> play()
            ACTION_PAUSE -> pause()
            ACTION_TOGGLE -> if (isPlaying) pause() else play()
            ACTION_NEXT -> playSong(PlaylistManager.next())
            ACTION_PREV -> playSong(PlaylistManager.previous())
            ACTION_STOP -> stopSelf()
            ACTION_SEEK -> seekTo(intent.getLongExtra(EXTRA_SEEK_MS, 0L).toInt())
            ACTION_MODE -> cyclePlayMode()
            ACTION_SPEED -> cycleSpeed()
            ACTION_REVERSE -> toggleReverse()
            ACTION_SLEEP_TIMER -> {
                // 通知栏 action 不带 extra（PendingIntent 只带 action），此时语义是「切换」：
                // 未计时 → 设 15 分钟；已在计时 → 取消。设置页则显式传分钟数（0=取消）。
                val hasExtra = intent.hasExtra(EXTRA_SLEEP_MINUTES)
                val minutes = intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0)
                val effective = when {
                    hasExtra -> minutes
                    sleepTimer.isActive -> 0
                    else -> 15
                }
                if (effective <= 0) sleepTimer.cancelWithToast(this)
                else sleepTimer.set(this, effective)
                // 档位落盘：设置页跨进程读取它渲染（Service 拿不到实例，只能靠偏好共享）
                PlaybackPrefs.setSleepMinutes(this, sleepTimer.minutes)
                broadcastState()
            }
            null -> {
                // 服务被系统重启但无指令：若已有列表则恢复播放当前曲目
                if (PlaylistManager.current != null) play()
            }
        }
        return START_STICKY
    }

    /** 开始/恢复播放 */
    private fun play() {
        val song = PlaylistManager.current
        if (song == null) {
            Toast.makeText(this, R.string.no_songs, Toast.LENGTH_SHORT).show()
            return
        }
        // 若 MediaPlayer 尚未初始化或已释放，则重新创建并设置数据源
        if (mediaPlayer == null) {
            mediaPlayer = MediaPlayer().apply {
                setOnCompletionListener(this@MusicService)
                setOnErrorListener(this@MusicService)
            }
        }
        val player = mediaPlayer ?: return
        if (!player.isPlaying) {
            try {
                // 仅在“尚未加载任何曲目”或“切换了曲目”时重新装载数据源；
                // 同一首歌的暂停后播放保留原进度。
                if (loadedPath != song.data) {
                    player.reset()
                    player.setDataSource(song.data)
                    player.prepare()
                    loadedPath = song.data
                    applySpeed(player)   // prepare 后倍速会回到 1.0，需重新应用
                    loadLyricsForNotification(song)   // 通知栏歌词换源
                    // 断点续播：首次装载该曲时若存在记忆进度，先跳到那里再播放。
                    // 只在「刚装载」时做——同曲暂停后继续播必须保留当前进度，不能回跳。
                    val resumeMs = ResumeStore.savedPositionFor(this, song.data)
                    if (resumeMs > 0) {
                        val dur = player.duration
                        if (dur > 0) player.seekTo(resumeMs.coerceIn(0, dur))
                    }
                } else {
                    applySpeed(player)   // 同曲恢复也应用当前倍速（暂停态下改过档位的场景）
                }
                // 无论是「从倒放恢复」还是「同曲暂停后继续」，都必须先让倒放通道彻底静音，
                // 否则倒放 AudioTrack 与 MediaPlayer 会同时出声（0.10.3 修复）
                exitReverse()
                player.start()
                isPlaying = true
                startTicker()
                updateSessionState()
                showNotification(song)
                broadcastState()
                prefetchReverseCache()   // 空闲时机后台预生成当前曲倒放缓存
            } catch (e: Exception) {
                // 0.10.3：文件被删/无权限时不再只弹一句“播放失败”卡住，
                // 而是提示后自动跳到下一首（与 onError 的兜底行为保持一致）
                Toast.makeText(this, R.string.playback_file_missing, Toast.LENGTH_SHORT).show()
                skipToNextAfterFailure(song)
            }
        }
    }

/**
     * 播放失败后跳过当前曲目（0.10.4 重写，修复「无限切歌」）。
     *
     * ★ 修复的真实缺陷（用户实测：切歌时一直提示「文件不可访问」并疯狂跳曲）：
     *   旧实现把「连续失败计数」清零写在 `playSong` 的 `start()` 之后，
     *   而 `MediaPlayer.start()` 成功不代表解码成功 —— 坏文件会在 start 之后
     *   由 `onError` 异步回调报错。于是顺序变成：
     *     playSong → start() 成功 → 计数清零 → 异步 onError → skip → playSong → …
     *   计数永远清不到底，循环无终止。
     *
     *   另外旧实现只比对「失败次数 vs 列表长度」，但 ORDER 模式下 `next()`
     *   到末尾会绕回开头，同一首歌可能被反复尝试，次数统计失去意义。
     *
     * 新策略（三重保险）：
     *   1. **按路径记录已失败集合**，而不是只数次数 —— 同一首不会重试第二次；
     *   2. 只有「真正开始出声」才清空集合（由播放进度推进判定，见 markPlaybackHealthy）；
     *   3. 已失败集合覆盖全列表时立刻停下并提示，不再绕圈。
     */
    private fun skipToNextAfterFailure(failed: Song) {
        val songs = PlaylistManager.songs
        if (songs.isEmpty()) return

        // 1) 记录本次失败（按路径，跨 ORDER 绕回也能识别）
        failedPaths.add(failed.data)

        // 2) 全部曲目都失败过 → 停止并如实告知，不再继续跳
        if (failedPaths.size >= songs.size) {
            failedPaths.clear()
            isPlaying = false
            setErrorState(true)
            Toast.makeText(this, R.string.playback_all_failed, Toast.LENGTH_LONG).show()
            updateSessionState()
            broadcastState()
            return
        }

        // 3) 找下一首「还没失败过」的曲目；找不到就停
        var next: Song? = null
        var probe = PlaylistManager.next()
        var guard = 0
        while (probe != null && guard < songs.size) {
            if (!failedPaths.contains(probe.data)) {
                next = probe
                break
            }
            probe = PlaylistManager.next()
            guard++
        }
        if (next == null) {
            failedPaths.clear()
            isPlaying = false
            setErrorState(true)
            updateSessionState()
            broadcastState()
            return
        }
        playSong(next)
    }

    /**
     * 本次「连续失败会话」中已失败过的曲目路径。
     * 与 [markPlaybackHealthy] 配对使用：真正开始出声后清空。
     */
    private val failedPaths = HashSet<String>()

    /** 是否处于「全列表都放不出来」的错误态（供 UI 显示提示而非继续重试） */
    private var playbackError = false

    private fun setErrorState(error: Boolean) {
        playbackError = error
    }

    /**
     * 标记播放健康：只有「进度真的在走」时才调用。
     *
     * 为什么不能简单地「start() 成功就清零」：坏文件的 start() 往往也返回成功，
     * 真正失败发生在之后的异步 onError。用「进度推进」作为健康信号才可靠。
     */
    private fun markPlaybackHealthy() {
        if (failedPaths.isNotEmpty()) failedPaths.clear()
        if (playbackError) playbackError = false
    }
    /** 暂停播放（保留进度） */
    private fun pause() {
        stopTicker()
        exitReverse()   // 暂停即退出倒放，恢复正向倍速
        mediaPlayer?.takeIf { it.isPlaying }?.pause()
        isPlaying = false
        updateSessionState()
        PlaylistManager.current?.let { showNotification(it) }
        broadcastState()
        prefetchReverseCache()   // 空闲时机后台预生成当前曲倒放缓存
    }

    /**
     * 全局停止当前所有出声通道（0.10.3 新增）。
     *
     * 修复的真实缺陷：倒放用**独立的 AudioTrack**（ReversePlayer）播放，与 MediaPlayer 是
     * 两条完全独立的音频通道。此前切歌/播下一首只 `mediaPlayer.reset()`，
     * 倒放引擎的 AudioTrack 仍在写 PCM —— 结果上一首在倒放、下一首在正向播放，
     * 两路声音叠在一起。
     *
     * 所以任何「开始播放另一首」的动作都必须先走这里：先广播通知全局停止，
     * 再真正停掉两套引擎，最后才装载新曲。
     *
     * @param keepForwardPosition 是否保留正向播放器进度（切歌=false 会丢弃；暂停=true 保留）
     */
    private fun stopAllPlayback(keepForwardPosition: Boolean = false) {
        // 1) 先广播「全局停止」：界面/通知/其他监听者立刻进入停止态，
        //    不必等新曲 prepare 完成再刷新（prepare 可能耗时数百毫秒，期间 UI 会显示旧曲在播）
        isPlaying = false
        isReversing = false
        reversePreparePercent = -1
        stopTicker()
        Intent(BROADCAST_GLOBAL_STOP).setPackage(packageName).also { sendBroadcast(it) }

        // 2) 停倒放引擎（含工作线程与 AudioTrack），并重建以便下次使用
        reversePlayer?.stop()
        reversePlayer = null
        initReversePlayer()
        ReverseCacheManager.cancelPrefetches()   // 取消进行中的预生成，让出 CPU

        // 3) 停正向播放器
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.pause()
            } catch (e: Exception) {
                // 播放器可能已被释放，忽略
            }
            if (!keepForwardPosition) {
                try {
                    player.reset()   // 丢弃数据源，确保不再出声
                } catch (e: Exception) {
                    // reset 失败时至少已 pause，不影响后续重建
                }
                loadedPath = null
            }
        }

        // 4) 同步系统侧状态：通知栏与 MediaSession 也进入暂停态，
        //    避免「音乐已停但通知栏还显示暂停键/进度在走」的错觉
        updateSessionState()
        PlaylistManager.current?.let { showNotification(it) }
    }

    /** 切到指定曲目并从头播放 */
    private fun playSong(song: Song?) {
        if (song == null) return
        // 关键：先把当前所有出声通道停干净（尤其是倒放的独立 AudioTrack），
        // 否则倒放中的上一首会与新曲同时发声
        stopAllPlayback(keepForwardPosition = false)
        mediaPlayer?.apply {
            setOnCompletionListener(this@MusicService)
            setOnErrorListener(this@MusicService)
            try {
                setDataSource(song.data)
                prepare()
                applySpeed(this)   // prepare 后倍速回到 1.0，重新应用上次档位
                loadLyricsForNotification(song)   // 通知栏歌词换源
                start()
                loadedPath = song.data
                isReversing = false   // 切歌永远回到正向播放
                // 注意：这里不清空失败集合 —— start() 成功 ≠ 解码成功，
                // 坏文件的失败是异步 onError 才回报的。清空时机见 markPlaybackHealthy()
            } catch (e: Exception) {
                // 0.10.3：切到坏文件（被删/无权限）时跳过，不再停在错误提示上
                Toast.makeText(this@MusicService, R.string.playback_file_missing, Toast.LENGTH_SHORT).show()
                skipToNextAfterFailure(song)
                return
            }
        } ?: run {
            // mediaPlayer 为空时先创建再递归播放
            mediaPlayer = MediaPlayer().apply {
                setOnCompletionListener(this@MusicService)
                setOnErrorListener(this@MusicService)
            }
            playSong(song)
            return
        }
        isPlaying = true
        startTicker()
        updateSessionState()
        showNotification(song)
        broadcastState()
        prefetchReverseCache()   // 切歌完成后空闲时机预生成新曲倒放缓存
    }

    /** 一首播放结束：按当前播放模式决定下一步 */
    override fun onCompletion(mp: MediaPlayer?) {
        when (PlaylistManager.mode) {
            PlayMode.ONE ->
                // 单曲循环：重播当前曲目
                playSong(PlaylistManager.current)
            PlayMode.ORDER -> {
                // 顺序播放：列表最后一首播完即停止，不自动循环
                val isLast = PlaylistManager.currentIndex >= PlaylistManager.songs.size - 1
                if (isLast) stopAtEnd() else playSong(PlaylistManager.next())
            }
            else ->
                // 列表循环 / 随机：自动切下一首
                playSong(PlaylistManager.next())
        }
    }

    /** 顺序播放到列表末尾：停止播放并同步状态与通知 */
    private fun stopAtEnd() {
        isPlaying = false
        isReversing = false
        stopTicker()
        updateSessionState()
        PlaylistManager.current?.let { showNotification(it) }
        broadcastState()
    }

    /** 切换播放模式并持久化，随后广播新状态 */
    private fun cyclePlayMode() {
        PlaylistManager.mode = PlaylistManager.mode.next()
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PLAY_MODE, PlaylistManager.mode.name).apply()
        Toast.makeText(this, getString(PlaylistManager.mode.labelRes()), Toast.LENGTH_SHORT).show()
        updateSessionState()
        broadcastState()
    }

    /** 切换倍速档位并持久化；若处于倒放，先退出倒放再应用新倍速 */
    private fun cycleSpeed() {
        // 从档位表里找当前值切到下一个；找不到（异常值）则回到 1.0x
        val idx = SPEED_STEPS.indexOfFirst { Math.abs(it - speed) < 0.001f }
        speed = if (idx < 0) SPEED_STEPS[0] else SPEED_STEPS[(idx + 1) % SPEED_STEPS.size]
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_SPEED, speed).apply()
        // 倒放中切倍速：先退出倒放（停引擎，让 play/pause 自行恢复正向），再改正向倍速
        if (isReversing) exitReverse()
        setPlayerSpeed(speed)
        updateSessionState()
        broadcastState()
    }

    /** 切换倒放（软件倒放：PCM 反向 + AudioTrack，不依赖系统负倍速能力） */
    private fun toggleReverse() {
        val song = PlaylistManager.current
        if (song == null || loadedPath == null) {
            Toast.makeText(this, "没有正在播放的歌曲", Toast.LENGTH_SHORT).show()
            return
        }
        if (isReversing) {
            // 再按一次退出/取消：停掉软件倒放，从当前反向进度（或发起位置）恢复正向播放
            val cancelled = reversePlayer?.isPreparing == true
            // 关键顺序（0.10.3 修复）：先取倒放当前所在位置，再 exitReverse 释放引擎。
            // 原实现在 exitReverse 之后才恢复，此时 reversePlayer 已被置空，
            // 位置只能回落到「发起倒放处」——倒放到一半退出会白跳回去。
            val resumeAt = if (cancelled) reverseResumePositionMs
            else reversePlayer?.currentPositionMs ?: reverseResumePositionMs
            exitReverse()
            restoreForwardFrom(resumeAt)
            if (cancelled) {
                Toast.makeText(this, R.string.reverse_prepare_cancelled, Toast.LENGTH_SHORT).show()
            }
            updateSessionState()
            broadcastState()
        } else {
            // 进入倒放：暂停正向播放，反向引擎从当前位置开始（修复旧版恒从曲尾开始的 bug）
            val pos = mediaPlayer?.currentPosition ?: 0
            reverseResumePositionMs = pos
            reversePreparePercent = 0
            mediaPlayer?.takeIf { it.isPlaying }?.pause()
            isReversing = true
            val recentMin = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_REVERSE_RECENT_MIN, 0)
            reversePlayer?.startReverse(song.data, pos, song.duration.toInt(), recentMin)
            // 先立即广播一次“倒放准备中”状态，解码耗时期间 UI 也同步
            updateSessionState()
            broadcastState()
        }
    }

    /** 初始化倒放引擎：准备进度/反向进度驱动 UI，播到段首自动恢复正向，失败按原因 Toast */
    private fun initReversePlayer() {
        reversePlayer = ReversePlayer(
            cacheDir = cacheDir,
            onProgress = { pos, _ ->
                // 引擎直接回报原曲正向位置（真实反向进度），直接采用
                reverseResumePositionMs = pos
                // 工作线程回调，切回主线程广播，让 UI 持续刷新
                if (isReversing) mainHandler.post { if (isReversing) broadcastState() }
            },
            onPrepareProgress = { percent ->
                // 解码准备进度 0-100，广播给播放页显示“准备中 n%”
                reversePreparePercent = percent
                if (isReversing) mainHandler.post { if (isReversing) broadcastState() }
            },
            onFinish = { reason ->
                // 反向自然播到段首，或三类失败：都在主线程统一处理
                mainHandler.post {
                    if (!isReversing) return@post
                    isReversing = false
                    reversePreparePercent = -1
                    if (reason == ReversePlayer.FinishReason.NATURAL_END) {
                        // 关键顺序（0.10.3）：先读引擎当前位置，再释放引擎，最后恢复正向。
                        // 引擎此时仍持有 AudioTrack，必须先 stop 再恢复，否则会有残留通道。
                        val endPos = reversePlayer?.currentPositionMs
                        reversePlayer?.stop()
                        reversePlayer = null
                        initReversePlayer()
                        restoreForwardFrom(
                            if (endPos != null && endPos >= 0) endPos else reverseResumePositionMs
                        )
                    } else {
                        // 失败可见：停引擎并按原因提示，正向播放器保持在发起倒放时的位置
                        reversePlayer?.stop()
                        reversePlayer = null
                        initReversePlayer()
                        val msgRes = when (reason) {
                            ReversePlayer.FinishReason.DECODE_FAILED -> R.string.reverse_fail_decode
                            ReversePlayer.FinishReason.NO_AUDIO_TRACK -> R.string.reverse_fail_no_track
                            else -> R.string.reverse_fail_track
                        }
                        Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
                        updateSessionState()
                        broadcastState()
                    }
                }
            }
        )
    }

    /** 倒放结束后恢复正向播放（在主线程调用） */
    /**
     * 从指定位置恢复正向播放（0.10.3）。
     * 抽出来是为了让「退出倒放」能先把位置读进局部变量、释放引擎后再恢复，
     * 避免依赖已被置空的引擎实例。
     */
    private fun restoreForwardFrom(resumeMs: Int) {
        val player = mediaPlayer ?: return
        if (loadedPath == null) return
        try {
            if (player.duration > 0) {
                player.seekTo(resumeMs.coerceIn(0, player.duration))
            }
            // 恢复时重新应用当前倍速：倒放期间倍速可能被改过，且 seek 后引擎会回到 1.0x
            applySpeed(player)
            player.start()
            isPlaying = true
            startTicker()
        } catch (e: Exception) {
            // 恢复失败则保持暂停态
        }
        updateSessionState()
        broadcastState()
    }

    /**
     * 倒放结束（自然播到段首）后恢复正向播放（0.10.3 修正）。
     *
     * 原实现的错误：无论倒放到哪里，都用 `reverseResumePositionMs`（发起倒放时的位置）恢复，
     * 于是「倒放到曲首」后会瞬间跳回发起处——听起来像倒放白做了。
     * 自然结束时引擎已把 currentPositionMs 归到段首/曲首，那正是应当继续的位置。
     */
    private fun restoreForwardAfterReverse() {
        val atEnd = reversePlayer?.currentPositionMs
        val resumeMs = if (atEnd != null && atEnd >= 0) atEnd else reverseResumePositionMs
        restoreForwardFrom(resumeMs)
    }

    /** 把指定速度应用到播放器（仅在已 prepare 的实例上调用；异常静默保证播放继续） */
    private fun setPlayerSpeed(target: Float) {
        val player = mediaPlayer ?: return
        if (loadedPath == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            player.playbackParams = player.playbackParams.setSpeed(target)
        } catch (e: Exception) {
            // 个别设备/数据源可能拒绝该速度：忽略，保持正常播放
            return
        }
        // 官方契约：对已 prepare 的播放器应用非零速度等价于 start()，零速等价于 pause()；
        // 必须用引擎真实状态回同步，否则会出现“有声但界面显示暂停”的失同步
        syncEngineState(player)
    }

    /** 用引擎真实播放状态回同步服务状态（速度变更会隐式 start/pause 引擎） */
    private fun syncEngineState(player: MediaPlayer) {
        val enginePlaying = try {
            player.isPlaying
        } catch (e: Exception) {
            false
        }
        isPlaying = enginePlaying
        if (isPlaying) startTicker() else stopTicker()
        PlaylistManager.current?.let { showNotification(it) }
        updateSessionState()
        broadcastState()
    }

    /** prepare 之后调用：恢复用户上次选择的倍速 */
    private fun applySpeed(player: MediaPlayer) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            player.playbackParams = player.playbackParams.setSpeed(speed)
        } catch (e: Exception) {
            // 同上：应用失败不影响播放
        }
    }

    /** 为通知栏歌词加载当前曲目解析结果（复用 LyricsLoader 缓存） */
    private fun loadLyricsForNotification(song: Song) {
        lyricLines = emptyList()
        lyricTimed = false
        lastNotifiedLyric = null
        LyricsLoader.load(song) { data ->
            lyricLines = data.lines
            lyricTimed = data.isTimed && data.lines.isNotEmpty()
        }
    }

    /** 当前位置的歌词行文本（未启用时间轴歌词时返回 null） */
    private fun activeLyricLine(positionMs: Int): String? {
        if (!lyricTimed || lyricLines.isEmpty()) return null
        var lo = 0
        var hi = lyricLines.size - 1
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            val t = lyricLines[mid].timeMs ?: 0L
            if (t <= positionMs) {
                idx = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return idx.takeIf { it >= 0 }?.let { lyricLines[it].text.ifBlank { null } }
    }

    /**
     * 退出倒放状态（手动播放/暂停/跳转/出错时调用）：停掉软件倒放引擎。
     * 注意：这里只负责停倒放，不负责恢复正向播放——调用方（play/seekTo）自行 start 播放器；
     * 仅当倒放自然播到开头时，才由 onFinish → restoreForwardAfterReverse 恢复正向。
     */
    /**
     * 退出倒放并确保倒放通道静音（0.10.3 加固）。
     *
     * 原实现有 `if (!isReversing) return` 的早退：当状态标志与引擎实际状态不同步时
     * （例如上一首的倒放引擎还在跑、但标志已被别处清掉），这条早退会让 AudioTrack
     * 继续出声。现在改为**无条件停引擎**，只是标志已为 false 时少做一次重建。
     */
    private fun exitReverse() {
        val hadEngine = reversePlayer != null
        if (!isReversing && !hadEngine) return
        isReversing = false
        reversePreparePercent = -1
        ReverseCacheManager.cancelPrefetches()   // 倒放结束，取消后台预生成让路
        reversePlayer?.stop()
        reversePlayer = null
        initReversePlayer()   // 重新初始化，供下次倒放使用
    }

    /** 空闲时机后台预生成当前曲的倒放缓存（prepare 完成/暂停/切歌完成后调用） */
    private fun prefetchReverseCache() {
        if (isReversing) return
        val song = PlaylistManager.current ?: return
        ReverseCacheManager.enqueuePrefetch(cacheDir, song.data, song.duration.toInt())
    }

    /** 跳转到指定进度（播放/暂停状态均可） */
    private fun seekTo(ms: Int) {
        val player = mediaPlayer ?: return
        if (loadedPath == null) return
        exitReverse()   // 倒放中手动跳转语义混乱，先回到正向
        val target = if (player.duration > 0) ms.coerceIn(0, player.duration) else ms.coerceAtLeast(0)
        try {
            player.seekTo(target)
        } catch (e: Exception) {
            return
        }
        // 手动跳转后先以目标位置广播一次，随后由定时广播接管真实进度
        pendingSeekMs = target
        updateSessionState()
        broadcastState()
        pendingSeekMs = -1
    }

    /** 开始定时广播进度（播放中每秒一次） */
    private fun startTicker() {
        tickerHandler.removeCallbacks(tickerRunnable)
        tickerHandler.postDelayed(tickerRunnable, TICK_INTERVAL_MS)
    }

    /** 停止定时广播 */
    private fun stopTicker() {
        tickerHandler.removeCallbacks(tickerRunnable)
    }

    override fun onError(mp: MediaPlayer?, what: Int, extra: Int): Boolean {
        // 0.10.3：出错时不再只弹一句提示，走统一的跳过逻辑（含死循环保护）
        // 出错时若在倒放，先彻底停掉软件倒放引擎再切歌
        if (isReversing) {
            isReversing = false
            reversePlayer?.stop()
            reversePlayer = null
            initReversePlayer()
        }
        Toast.makeText(this, R.string.playback_file_missing, Toast.LENGTH_SHORT).show()
        val failed = PlaylistManager.current
        if (failed != null) skipToNextAfterFailure(failed) else {
            isPlaying = false
            updateSessionState()
            broadcastState()
        }
        return true
    }

    /** 更新 MediaSession 的播放状态（供系统/蓝牙/通知读取） */
    private fun updateSessionState() {
        val state = if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        val position = (pendingSeekMs.takeIf { it >= 0 } ?: mediaPlayer?.currentPosition ?: 0).toLong()
        val speedForSession = if (isReversing) -speed else speed
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO
                )
                .setState(state, position, speedForSession)
                .build()
        )
    }

    /** 把当前播放状态广播出去，供 Activity 刷新界面 */
    private fun broadcastState() {
        val song = PlaylistManager.current ?: return
        // 倒放中：进度取软件倒放引擎记录的原曲正向位置；否则取 MediaPlayer 真实位置
        val position = when {
            isReversing -> reverseResumePositionMs
            else -> pendingSeekMs.takeIf { it >= 0 } ?: mediaPlayer?.currentPosition ?: 0
        }
        val duration = mediaPlayer?.duration ?: song.duration.toInt()
        // 倒放视为“正在播放”，让 UI 中心键显示暂停图标（下一步动作）、时间持续走动
        val playingNow = isPlaying || isReversing
        // 倒放时用负速度值向 UI 表达“倒放中”，其余取当前档位
        val currentSpeed = if (isReversing) -speed else speed
        // 倒放解码准备进度：准备中给 0-100，其余给 -1
        val preparePercent = if (isReversing && reversePlayer?.isPreparing == true)
            reversePreparePercent.coerceIn(0, 100) else -1
        val sessionId = if (loadedPath != null) (mediaPlayer?.audioSessionId ?: 0) else 0
        lastSnapshot = PlaybackSnapshot(song, playingNow, position, duration, PlaylistManager.mode, currentSpeed, sessionId, sleepTimer.minutes)
        Intent(BROADCAST_STATE).apply {
            putExtra(EXTRA_SONG, song)
            putExtra(EXTRA_PLAYING, playingNow)
            putExtra(EXTRA_POSITION, position)
            putExtra(EXTRA_DURATION, duration)
            putExtra(EXTRA_MODE, PlaylistManager.mode.name)
            putExtra(EXTRA_SPEED, currentSpeed)
            putExtra(EXTRA_SESSION_ID, sessionId)
            putExtra(EXTRA_REVERSE_PREPARE, preparePercent)
            putExtra(EXTRA_SLEEP_MINUTES, sleepTimer.minutes)
            setPackage(packageName)
        }.also { sendBroadcast(it) }
        // 断点续播：每次广播状态时顺手落盘（进度按 5 秒粒度取整，避免无意义写盘）
        ResumeStore.save(this, song, position)
    }

    /** 确保 startForeground 已被调用（无论是否有正在播放的曲目） */
    private fun ensureForeground() {
        val song = PlaylistManager.current
        if (song != null) {
            showNotification(song)
        } else {
            startIdleNotification()
        }
    }

    /** 无曲目时的最小前台通知（占位，点击打开播放页） */
    private fun startIdleNotification() {
        val openApp = PendingIntent.getActivity(
            this, 0,
            PlayerRouter.intent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.now_playing))
            .setContentIntent(openApp)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .build()
        startForeground(1, notification)
    }
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.notification_channel_desc) }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }


    /**
     * 播放通知（0.10.3 重做）：在原有「上一首 / 播放暂停 / 下一首」基础上补齐常用控制。
     *
     * 设计依据：手表上解锁进应用操作成本高，能直接在通知上完成的操作就不该进应用。
     * 因此把「播放模式 / 倒放 / 睡眠定时」也搬上来，并让模式与倒放的**当前状态**
     * 直接体现在按钮标题上（如「顺序播放」→点一下变「列表循环」），
     * 用户不必进应用确认现在是哪种模式。
     *
     * 两点约束（改代码时别破坏）：
     * - Android 通知最多展示 3 个 action（Wear/部分 ROM 会折叠），所以核心三键
     *   固定在前三位；扩展项（模式/倒放）放在后面，超出部分在折叠视图中不可见，
     *   折叠时仍能完成最基本的播放控制；
     * - 所有 action 都走 PendingIntent.getService 直达 MusicService，
     *   不经过 Activity，锁屏/后台都能生效。
     */
    private fun showNotification(song: Song) {
        val openApp = PendingIntent.getActivity(
            this, 0,
            PlayerRouter.intent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun controlAction(action: String, title: String, icon: Int): NotificationCompat.Action {
            val pi = PendingIntent.getService(
                this, action.hashCode(),
                Intent(this, MusicService::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Action(icon, title, pi)
        }

        val position = mediaPlayer?.currentPosition ?: 0
        val duration = (mediaPlayer?.duration?.takeIf { it > 0 }) ?: song.duration.toInt()
        val progress = if (duration > 0) (position * 1000 / duration).coerceIn(0, 1000) else 0
        val lyric = activeLyricLine(position)

        // 模式与倒放的当前状态直接写进 action 标题，用户不用猜
        val modeLabel = getString(PlaylistManager.mode.labelRes())
        val reverseLabel = if (isReversing) getString(R.string.reverse_on) else getString(R.string.reverse_off)
        val sleepActive = PlaybackPrefs.sleepMinutes(this) > 0

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(song.title)
            // 有歌词行就显示歌词，否则退化为艺术家
            .setContentText(lyric ?: song.artist)
            .setSubText(song.artist)
            .setProgress(1000, progress, false)
            .setContentIntent(openApp)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // 核心三键：锁屏折叠时也能用
            .addAction(controlAction(ACTION_PREV, getString(R.string.action_previous), android.R.drawable.ic_media_previous))
            .addAction(
                controlAction(
                    if (isPlaying) ACTION_PAUSE else ACTION_PLAY,
                    getString(if (isPlaying) R.string.action_pause else R.string.action_play),
                    if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                )
            )
            .addAction(controlAction(ACTION_NEXT, getString(R.string.action_next), android.R.drawable.ic_media_next))
            // 扩展项：模式切换（标题即当前模式）、倒放开关（标题即当前状态）
            .addAction(
                controlAction(
                    ACTION_MODE, modeLabel, android.R.drawable.ic_menu_rotate
                )
            )
            .addAction(
                controlAction(
                    ACTION_REVERSE, reverseLabel, android.R.drawable.ic_media_ff
                )
            )
            // 睡眠定时：点一下就设 15 分钟；已在计时则点击取消
            .addAction(
                controlAction(
                    ACTION_SLEEP_TIMER,
                    if (sleepActive) getString(R.string.sleep_timer_cancel) else getString(R.string.sleep_timer_quick),
                    android.R.drawable.ic_lock_idle_alarm
                )
            )
            .build()
        // 保持前台服务存活（Android 8+ 要求 startForegroundService 后必须转前台）
        startForeground(1, notification)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopTicker()
        // 睡眠定时器持有 Service 引用（主线程 Handler），必须显式取消，
        // 否则销毁后仍可能触发回调
        sleepTimer.cancel()
        // 释放软件倒放引擎（含工作线程）与预生成线程，避免线程与 AudioTrack 泄漏
        isReversing = false
        reversePreparePercent = -1
        reversePlayer?.stop()
        reversePlayer = null
        ReverseCacheManager.shutdown()
        unregisterReceiver(noisyReceiver)
        mediaPlayer?.release()
        mediaPlayer = null
        if (::mediaSession.isInitialized) {
            mediaSession.isActive = false
            mediaSession.release()
        }
        super.onDestroy()
    }
}
