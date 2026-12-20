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
import android.graphics.Bitmap
import android.media.audiofx.Equalizer
import com.fangcun.music.data.EqPrefs
import com.fangcun.music.data.FavoriteStore
import com.fangcun.music.data.LyricLine
import com.fangcun.music.data.LyricsLoader
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.fangcun.music.R
import com.fangcun.music.model.Song
import com.fangcun.music.ui.AlbumArtLoader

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
    val sleepMinutes: Int = 0, // 睡眠定时剩余档位（0 = 未启用；0.10.3）
    val sleepRemainingMs: Long = 0 // 睡眠定时剩余毫秒（0.10.17，给迷你播放条显示倒计时）
)

/**
 * 音乐播放前台服务：承载 MediaPlayer，保证切到后台/息屏后仍可持续播放。
 *
 * 通信方式（框架阶段，简单可靠）：
 * - 外部通过 startService 携带 action 发送控制指令（播放/暂停/切歌/跳转/模式/倍速/倒放等）；
 * - 播放队列：ACTION_PLAY_NEXT / ACTION_ADD_TO_QUEUE 把 Serializable 的 Song（EXTRA_SONG）
 *   交给 [PlayQueue] 排队，切歌时队列优先、放完回到播放列表（见 nextSong / onCompletion）；
 * - 软件增益：ACTION_SET_VOLUME 把 0–100 的等级套到 MediaPlayer.setVolume(g, g)（见 applyGain）；
 * - 服务通过 sendBroadcast 回传状态，Activity 注册接收器刷新 UI；
 * - 播放期间服务每 1 秒广播一次进度，保证播放页时间与进度条持续走动。
 */
class MusicService : Service(), MediaPlayer.OnCompletionListener {

    companion object {
        // 0.10.12：渠道 id 升到 v2。部分手表 ROM 会把 IMPORTANCE_LOW 的常驻通知收进
        // 「静默」分类，下拉通知栏根本看不到；新渠道用 HIGH + 无声音，保证媒体通知会弹出。
        const val CHANNEL_ID = "watch_music_playback_v2"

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

        /** 通知栏收藏开关（0.11.1）：切换当前曲目的收藏状态并立刻刷新通知 */
        const val ACTION_FAVORITE = "com.fangcun.music.action.FAVORITE"

        // 均衡器（0.11.3）：界面改设置、Service 落盘并下发到当前音频会话
        const val ACTION_EQ_TOGGLE = "com.fangcun.music.action.EQ_TOGGLE"
        const val ACTION_EQ_RESET = "com.fangcun.music.action.EQ_RESET"
        const val ACTION_EQ_PRESET = "com.fangcun.music.action.EQ_PRESET"
        const val EXTRA_EQ_PRESET = "extra_eq_preset"
        const val ACTION_EQ_SET = "com.fangcun.music.action.EQ_SET"
        const val EXTRA_EQ_BAND = "extra_eq_band"
        const val EXTRA_EQ_LEVEL = "extra_eq_level"

        /**
         * 在线电台播放（0.10.6 新增）：外部把待播的网络流曲目经 [EXTRA_STREAM_SONG] 传入，
         * 服务把它设为单曲播放列表后直接走现有播放流程。
         * 单独一条 action 的原因：ACTION_PLAY 只播放「当前列表」，而电台并不在本地扫描结果里。
         */
        const val ACTION_PLAY_STREAM = "com.fangcun.music.action.PLAY_STREAM"
        const val EXTRA_STREAM_SONG = "extra_stream_song"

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

        /**
         * 「真的在出声」判定（0.10.5）：当前播放器连续 [HEALTHY_TICKS] 个 tick
         * （5 × 300ms ≈ 1.5 秒）都有非 0 位置，才认为这首能正常播放、清空失败链。
         */
        private const val HEALTHY_TICKS = 5

        /** 播放偏好持久化用的 SharedPreferences（模式/倍速） */
        private const val PREFS_NAME = "player_prefs"
        private const val KEY_PLAY_MODE = "play_mode"
        private const val KEY_SPEED = "playback_speed"
        /** 弱硬件保底：仅倒放最近 N 分钟（0 = 关，默认关；只解码当前位置之前 N 分钟段） */
        private const val KEY_REVERSE_RECENT_MIN = "reverse_recent_minutes"

        /** 睡眠定时档位（分钟），0 = 关闭；供设置页与播放页共用 */
        const val ACTION_SLEEP_TIMER = "com.fangcun.music.action.SLEEP_TIMER"
        const val EXTRA_SLEEP_MINUTES = "extra_sleep_minutes"
        /** 睡眠定时剩余毫秒（0.10.17）：迷你播放条显示倒计时用 */
        const val EXTRA_SLEEP_REMAINING_MS = "extra_sleep_remaining_ms"

        /** 可循环的倍速档位（点击倍速按钮按此顺序切换） */
        /**
         * 通知栏「倍速」键的循环档位（0.10.5 起播放页改为滑杆 / 输入框，
         * 这里只保留一组常用档位给通知栏快速切换）。
         */
        val SPEED_STEPS = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f)

        /** 正常上限：4×（0.10.6；5× 及以上这块表的引擎会失效，不再提供） */
        const val MAX_NORMAL_SPEED = 4f

        /**
         * 历史实测记录（0.10.5，高倍速常量已随入口一并移除）：
         * >8× 只能走「静音 + ticker seek」，CPU 只占 3% 左右，
         * 真正的限制是「每 300ms 跳 speed×0.3 秒」——200× 一次跳 60 秒，完全没法看；
         * 60× 一次跳 18 秒，4 分钟的歌约 4 秒扫完，是这块表上可用的极限。
         * 但 5× 及以上 MediaPlayer 根本不做真实变速，用户开了只觉得「没反应」，所以 UI 维持 [MAX_NORMAL_SPEED] 上限。
         */

        /** 0.10.5：播放页滑杆 / 输入框直接下发目标倍速 */
        const val ACTION_SET_SPEED = "com.fangcun.music.action.SET_SPEED"
        const val EXTRA_SPEED_VALUE = "extra_speed_value"

        // ===== 播放队列（借鉴 WearJelly / Apple Watch 的「接下来播放」） =====
        /**
         * 下一首播放：曲目插到播放队列头部，当前曲目播完（或用户按下一首）后紧接着播。
         * 队列逻辑由 [PlayQueue] 承载；服务每次切歌先消费队列，队列空了才回到播放列表。
         */
        const val ACTION_PLAY_NEXT = "com.fangcun.music.action.PLAY_NEXT"
        /** 加入队列末尾：排在队列里已有曲目之后、播放列表下一首之前 */
        const val ACTION_ADD_TO_QUEUE = "com.fangcun.music.action.ADD_TO_QUEUE"
        /** 从队列移除一条（[EXTRA_QUEUE_INDEX] 为下标，越界忽略） */
        const val ACTION_QUEUE_REMOVE = "com.fangcun.music.action.QUEUE_REMOVE"
        /** 清空播放队列（不影响正在播放的曲目） */
        const val ACTION_QUEUE_CLEAR = "com.fangcun.music.action.QUEUE_CLEAR"
        /** 立即播放队列里的第 [EXTRA_QUEUE_INDEX] 条：把它从队列取出并马上起播 */
        const val ACTION_QUEUE_SKIP = "com.fangcun.music.action.QUEUE_SKIP"
        const val EXTRA_QUEUE_INDEX = "extra_queue_index"

        // ===== 软件增益（应用内 0–100% 音量，真正的 1% 细度） =====
        /**
         * 设置应用音量等级（0–100，见 [AppVolume.level]）。
         * 服务把它换算成增益 g，对 MediaPlayer.setVolume(g, g) 生效；
         * 不动系统媒体流，所以不受手表那十几档硬件音量的量化限制。
         */
        const val ACTION_SET_VOLUME = "com.fangcun.music.action.SET_VOLUME"
        const val EXTRA_VOLUME_LEVEL = "extra_volume_level"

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

    /** 通知栏封面（0.10.10）：按歌曲路径缓存，避免每 5 秒刷新通知时重复解码 */
    private var notificationCover: Bitmap? = null
    private var notificationCoverPath: String? = null

    /** 服务是否存活：封面异步回调可能在 onDestroy 之后才到，避免再发通知 */
    private var serviceAlive = true

    /** 耳机/蓝牙断开（AUDIO_BECOMING_NOISY）时自动暂停 */
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPlaying) pause()
        }
    }

    /** 当前正向倍速（正数；倒放时对播放器应用其相反数） */
    private var speed: Float = 1.0f

    /** 均衡器实例与它绑定的音频会话（切歌会换会话，需要重新挂载） */
    private var equalizer: Equalizer? = null
    private var eqSessionId: Int = 0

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

    /** 本轮倒放是否已把软件增益套到倒放 AudioTrack 上（引擎线程首次回报进度时补套一次） */
    @Volatile
    private var reverseGainApplied = false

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
                // ★ 播放健康信号（0.10.5 重写）：不能拿 `position > 0` 当判据 ——
                //   坏文件 start() 之后也会短暂报出非 0 位置，用它清空失败链会让
                //   自动跳曲重新变成死循环（0.10.4 的补丁只对「同步失败」有效）。
                //   现在要求「当前这一代播放器连续出声 ≥ HEALTHY_TICKS 个 tick」才算真能放。
                if (position > 0) {
                    audibleTicks++
                    if (audibleTicks >= HEALTHY_TICKS) markPlaybackHealthy()
                } else {
                    audibleTicks = 0
                }

                // 快进模式（>4× 或系统拒绝高倍速）：引擎按 1× 跑且已静音，
                // 由这里按倍速推进位置；尾部留 500ms 让 onCompletion 正常触发。
                if (turboSeekSpeed > 0f) {
                    val dur = mediaPlayer?.duration ?: 0
                    if (dur > 0) {
                        val step = (turboSeekSpeed * TICK_INTERVAL_MS / 1000f).toInt()
                        val next = (position + step).coerceAtMost(dur - 500)
                        if (next > position) {
                            try {
                                mediaPlayer?.seekTo(next)
                            } catch (e: Exception) {
                                // 忽略：个别数据源会拒绝 seek，不影响下一拍重试
                            }
                        }
                    }
                }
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
        // 0.10.5：开始播放前先做扬声器保护 —— 外放且开启保护时把媒体音量压到 50%，
        // 避免这块表的喇叭长时间 100% 被烧坏（耳机 / 蓝牙下不动）
        SpeakerVolume.applyGuardIfNeeded(this)
        createNotificationChannel()
        // 恢复上次的播放模式与倍速
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        PlaylistManager.mode = PlayMode.fromName(prefs.getString(KEY_PLAY_MODE, null))
        speed = prefs.getFloat(KEY_SPEED, 1.0f)
        // 倍速是连续值（滑杆 / 输入框），不再要求命中固定档位；
        // 下限 0.5×，上限 4×（MAX_NORMAL_SPEED）——5× 及以上这块表的引擎不做真实变速，
        // 设了既不变调也不出声，0.10.6 起 UI 入口与档位一并收到 4×。
        speed = speed.coerceIn(0.5f, MAX_NORMAL_SPEED)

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
                    userPlay(nextSong())
                }

                override fun onSkipToPrevious() {
                    userPlay(PlaylistManager.previous())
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
            // 用户主动切歌：先清空失败链 —— 每次按键都按「再试一次」处理，
            // 不能因为上一首失败过就把后面的歌也直接拒绝（0.10.5 重写）
            // 播放队列非空时，下一首先播队列里的（见 nextSong）
            ACTION_NEXT -> userPlay(nextSong())
            ACTION_PREV -> userPlay(PlaylistManager.previous())
            ACTION_STOP -> stopSelf()
            ACTION_SEEK -> seekTo(intent.getLongExtra(EXTRA_SEEK_MS, 0L).toInt())
            ACTION_MODE -> cyclePlayMode()
            ACTION_SPEED -> cycleSpeed()
            // 0.10.5：播放页滑杆 / 输入框直接下发目标倍速（不再只能按档位轮换）
            ACTION_SET_SPEED -> setSpeed(intent.getFloatExtra(EXTRA_SPEED_VALUE, speed))
            ACTION_REVERSE -> toggleReverse()
            // 软件增益：音量浮窗拖动时下发 0–100 的等级
            ACTION_SET_VOLUME ->
                setVolumeLevel(intent.getIntExtra(EXTRA_VOLUME_LEVEL, -1))
            // 播放队列：下一首播放 / 加入末尾共用一个入口，只是插入位置不同
            ACTION_PLAY_NEXT, ACTION_ADD_TO_QUEUE -> {
                val queued = intent.getSerializableExtra(EXTRA_SONG) as? Song
                if (queued != null) {
                    enqueue(queued, atFront = intent.action == ACTION_PLAY_NEXT)
                }
            }
            ACTION_QUEUE_REMOVE ->
                PlayQueue.removeAt(intent.getIntExtra(EXTRA_QUEUE_INDEX, -1))
            ACTION_QUEUE_CLEAR -> PlayQueue.clear()
            ACTION_QUEUE_SKIP -> {
                val song = PlayQueue.removeAt(intent.getIntExtra(EXTRA_QUEUE_INDEX, -1))
                if (song != null) playQueued(song)
            }
            // 0.10.6：在线电台。先把播放列表替换成单曲（否则上一首/下一首会落回本地列表），
            // 再走 userPlay —— 清空失败链，语义上等同用户主动点播一首。
            ACTION_PLAY_STREAM -> {
                val streamSong = intent.getSerializableExtra(EXTRA_STREAM_SONG) as? Song
                if (streamSong != null) {
                    PlaylistManager.set(listOf(streamSong), 0)
                    userPlay(streamSong)
                }
            }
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
            // 通知栏收藏：只改偏好并刷新通知，列表页下次进入时自然读到新状态
            ACTION_FAVORITE -> {
                val target = PlaylistManager.current
                if (target != null) {
                    FavoriteStore.toggle(this, target.data)
                    showNotification(target)
                }
            }
            // 均衡器（0.11.3）：界面只发指令，实际落盘与下发都在这里
            ACTION_EQ_TOGGLE -> {
                EqPrefs.setEnabled(this, !EqPrefs.enabled(this))
                applyEqualizer()
            }
            ACTION_EQ_RESET -> {
                EqPrefs.reset(this)
                applyEqualizer()
            }
            ACTION_EQ_PRESET -> {
                EqPrefs.applyPreset(this, intent.getIntExtra(EXTRA_EQ_PRESET, 0))
                applyEqualizer()
            }
            ACTION_EQ_SET -> {
                EqPrefs.setLevel(
                    this,
                    intent.getIntExtra(EXTRA_EQ_BAND, -1),
                    intent.getIntExtra(EXTRA_EQ_LEVEL, 0)
                )
                applyEqualizer()
            }
            null -> {
                // 服务被系统重启但无指令：若已有列表则恢复播放当前曲目
                if (PlaylistManager.current != null) play()
            }
        }
        return START_STICKY
    }

    /** 开始/恢复播放（用户点播放键、通知栏、耳机线控、进入应用时调用） */
    private fun play() {
        val song = PlaylistManager.current
        if (song == null) {
            Toast.makeText(this, R.string.no_songs, Toast.LENGTH_SHORT).show()
            return
        }
        // 0.10.5 重写：只有「同一首歌暂停后继续」才复用现有播放器；
        // 其余情况（冷启动 / 换了曲目 / 上次播放已失败）一律走 playSong 重建。
        // 不再复用旧实例 reset() —— 展锐 MediaPlayer 在 reset 时会回调 onError，
        // 会把刚起播的曲目误判成坏文件（见「播放失败与自动跳曲」区块）。
        if (mediaPlayer == null || loadedPath != song.data) {
            failedInChain.clear()
            setErrorState(false)
            playSong(song, applyResume = true)
            return
        }
        val player = mediaPlayer ?: return
        if (player.isPlaying) return
        try {
            // 无论是「从倒放恢复」还是「同曲暂停后继续」，都必须先让倒放通道彻底静音，
            // 否则倒放 AudioTrack 与 MediaPlayer 会同时出声（0.10.3 修复）
            exitReverse()
            applySpeed(player)   // 暂停态下改过档位的场景
            player.start()
            applyGain(player)    // 起播后重新套一次软件增益
            isPlaying = true
            startTicker()
            updateSessionState()
            showNotification(song)
            broadcastState()
            prefetchReverseCache()   // 空闲时机后台预生成当前曲倒放缓存
        } catch (e: Exception) {
            Toast.makeText(this, R.string.playback_file_missing, Toast.LENGTH_SHORT).show()
            handlePlaybackFailure(song, playerGeneration)
        }
    }

    // ===================== 播放失败与自动跳曲（0.10.5 重写） =====================
    //
    // ★ 0.10.4 那版补丁为什么不够（三个互相叠着的问题）：
    //   ① 失败集合靠 ticker 里 `position > 0` 清空，而坏文件 start() 之后也会
    //      短暂报出非 0 位置 → 集合被清 → 失败→跳→清空→再失败，循环照旧；
    //   ② 失败集合是 Service 级、跨用户操作保留 → 文件恢复后仍被当成坏文件直接拒绝
    //      （「切歌根本没用」的实际原因）；
    //   ③ stopAllPlayback() 对旧播放器 reset()，展锐 MediaPlayer 在 reset 时会回调
    //      onError，而 onError 去跳「当前曲目」→ 换曲瞬间把刚起播的新歌也跳掉。
    //
    // ★ 新模型（四条规则，别再往上糊补丁）：
    //   1. 每次播放都新建 MediaPlayer，旧的先解绑监听再 release，不复用 reset；
    //   2. 每次播放有 generation 代号，onError 必须带代号，不匹配直接丢弃；
    //   3. 失败集合只活在一条自动跳曲链里；用户任何主动操作、或当前曲目连续出声
    //      ≥ HEALTHY_TICKS 个 tick，都会清空它 —— 链外不保留任何「坏文件」记忆；
    //   4. 全列表都失败 → 停下提示，下次用户操作重新开链。

    /** 本次自动跳曲链里已失败的路径。只活在链内，链外一律清空。 */
    private val failedInChain = LinkedHashSet<String>()

    /** 当前播放器代号：每次换曲 +1；旧实例的迟到回调靠它识别并丢弃。 */
    private var playerGeneration = 0

    /** 当前曲目连续出声的 tick 数；换曲 / 停止时归零 */
    private var audibleTicks = 0

    /** 当前正在播的曲目（onError 时以它为准，不依赖 PlaylistManager 的时序） */
    private var playingSong: Song? = null

    /** >0 = 快进模式：该值即目标倍速，由 ticker 每 300ms 按它 seek 推进（>4× 或系统拒绝高倍速时） */
    private var turboSeekSpeed = 0f

    /** 是否处于「全列表都放不出来」的错误态（只影响提示，不阻止下次播放） */
    private var playbackError = false

    private fun setErrorState(error: Boolean) {
        playbackError = error
    }

    /**
     * 标记播放健康：清空本次失败链。
     * 只有「当前这一代播放器连续出声 ≥ [HEALTHY_TICKS] 个 tick」才会调用 ——
     * 不能拿 position > 0 当判据，原因见上方说明。
     */
    private fun markPlaybackHealthy() {
        if (failedInChain.isNotEmpty()) failedInChain.clear()
        if (playbackError) playbackError = false
    }

    /** 用户主动播放（点歌 / 上一首 / 下一首 / 通知栏 / 蓝牙）：开一条新的失败链 */
    private fun userPlay(song: Song?) {
        failedInChain.clear()
        setErrorState(false)
        playSong(song)
    }

    // ===================== 播放队列 =====================

    /**
     * 取「下一首」的统一入口（手动下一首 / 蓝牙下一首 / 失败跳曲都走它；
     * 自然播完走 onCompletion，那里同样队列优先）：
     * 播放队列优先 —— 队列里有歌就取走队列头，并把它登记为插播曲目
     * （PlaylistManager.current 指向它，但列表索引不动）；队列空了才回到播放列表。
     */
    private fun nextSong(): Song? =
        PlayQueue.poll()?.also { PlaylistManager.setInserted(it) }
            ?: PlaylistManager.next()

    /** 播放一条来自队列的曲目（队列页「立即播放」）：登记为插播并立即起播 */
    private fun playQueued(song: Song) {
        PlaylistManager.setInserted(song)
        userPlay(song)
    }

    /**
     * 把外部传来的曲目放进播放队列。
     * 还没有任何当前曲目时（服务刚被拉起、列表未装载），「加入队列」没有可衔接的位置，
     * 此时直接把它当作单曲列表立即播放，而不是让指令悄无声息地没有反应。
     */
    private fun enqueue(song: Song, atFront: Boolean) {
        if (PlaylistManager.current == null) {
            PlaylistManager.set(listOf(song), 0)
            userPlay(song)
            return
        }
        if (atFront) PlayQueue.playNext(song) else PlayQueue.addToEnd(song)
        Toast.makeText(
            this,
            if (atFront) R.string.queue_toast_play_next else R.string.queue_toast_added,
            Toast.LENGTH_SHORT
        ).show()
    }

    /**
     * 播放器异步报错的落点（由每代播放器的 OnErrorListener 调用）。
     * 代号不匹配 = 旧实例的迟到回调，直接丢弃。
     */
    private fun handlePlaybackFailure(failed: Song, gen: Int) {
        if (gen != playerGeneration) return
        failedInChain.add(failed.data)
        advanceAfterFailure()
    }

    /** 在自动跳曲链里找下一首没失败过的；全列表都失败则停下提示。 */
    private fun advanceAfterFailure() {
        val songs = PlaylistManager.songs
        // 候选 = 播放列表 + 播放队列（nextSong 队列优先，列表部分会绕回开头）
        val total = songs.size + PlayQueue.size
        if (total == 0) {
            stopAtEnd()
            return
        }
        // 链内失败数覆盖全部候选 → 停，不再绕圈
        if (failedInChain.size >= total) {
            stopAfterAllFailed()
            return
        }
        // 依次取候选，找第一首「本链还没失败过」的
        repeat(total) {
            val candidate = nextSong() ?: return
            if (!failedInChain.contains(candidate.data)) {
                playSong(candidate)
                return
            }
        }
        stopAfterAllFailed()
    }

    /** 全列表都放不出来：释放播放器、提示，并进入可恢复的错误态 */
    private fun stopAfterAllFailed() {
        failedInChain.clear()
        releasePlayer()
        isPlaying = false
        setErrorState(true)
        Toast.makeText(this, R.string.playback_all_failed, Toast.LENGTH_LONG).show()
        updateSessionState()
        broadcastState()
    }

    // （失败集合与健康判据的定义已上移到「播放失败与自动跳曲」区块，0.10.5 重写）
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
     * 全局停止当前所有出声通道（0.10.3 新增，0.10.5 重写「停止方式」）。
     *
     * 倒放用**独立的 AudioTrack**（ReversePlayer）播放，与 MediaPlayer 是两条完全
     * 独立的音频通道 —— 任何「开始播放另一首」都必须先走这里，否则两路声音叠在一起。
     *
     * ★ 0.10.5 改动：换曲时不再对旧播放器 `reset()`，改为**解绑监听 + release**。
     *   展锐 MediaPlayer 在 reset 时也会回调 onError，而旧实现会让这条迟到回调
     *   去跳「当前曲目」—— 也就是刚起播的新歌，表现为「一按下一首就被跳过」。
     *   换曲本来就要重建实例，直接释放最干净。
     *
     * @param keepForwardPosition true = 只暂停保留进度（暂停/恢复用）；
     *                            false = 释放播放器（换曲用，下次播放新建实例）
     */
    private fun stopAllPlayback(keepForwardPosition: Boolean = false) {
        // 1) 先广播「全局停止」：界面/通知/其他监听者立刻进入停止态，
        //    不必等新曲 prepare 完成再刷新（prepare 可能耗时数百毫秒，期间 UI 会显示旧曲在播）
        isPlaying = false
        isReversing = false
        reversePreparePercent = -1
        audibleTicks = 0
        stopTicker()
        Intent(BROADCAST_GLOBAL_STOP).setPackage(packageName).also { sendBroadcast(it) }

        // 2) 停倒放引擎（含工作线程与 AudioTrack），并重建以便下次使用
        reversePlayer?.stop()
        reversePlayer = null
        initReversePlayer()
        ReverseCacheManager.cancelPrefetches()   // 取消进行中的预生成，让出 CPU

        // 3) 正向播放器：换曲一律 release（不复用 reset，见上方说明）
        if (keepForwardPosition) {
            mediaPlayer?.let { player ->
                try {
                    if (player.isPlaying) player.pause()
                } catch (e: Exception) {
                    // 播放器可能已被释放，忽略
                }
            }
        } else {
            releasePlayer()
        }

        // 4) 同步系统侧状态：通知栏与 MediaSession 也进入暂停态，
        //    避免「音乐已停但通知栏还显示暂停键/进度在走」的错觉
        updateSessionState()
        PlaylistManager.current?.let { showNotification(it) }
    }

    /** 解绑监听并释放当前播放器（换曲专用）。 */
    private fun releasePlayer() {
        mediaPlayer?.let { player ->
            try {
                player.setOnErrorListener(null)
                player.setOnCompletionListener(null)
            } catch (e: Exception) {
                // 已释放等情况，忽略
            }
            try {
                player.release()
            } catch (e: Exception) {
                // 释放失败不影响后续新建实例
            }
        }
        mediaPlayer = null
        loadedPath = null
        playingSong = null
    }

    /**
     * 切到指定曲目并从头播放（唯一入口：点歌 / 上一首 / 下一首 / 自动跳曲都走这里）。
     *
     * @param applyResume 是否应用断点续播位置。只有「用户进入应用后点播放」才为 true；
     *                    切歌 / 自动跳曲 / 单曲循环重播一律从头开始 —— 否则单曲循环会
     *                    反复跳到上次落盘的位置（ResumeStore 每 5 秒更新一次）。
     */
    private fun playSong(song: Song?, applyResume: Boolean = false) {
        if (song == null) {
            stopAtEnd()
            return
        }
        // 关键：先把当前所有出声通道停干净（尤其是倒放的独立 AudioTrack），
        // 否则倒放中的上一首会与新曲同时发声
        stopAllPlayback(keepForwardPosition = false)

        // 每次播放都新建实例：复用旧实例（reset）在展锐 MediaPlayer 上会残留状态
        // 并回调迟到的 onError（见「播放失败与自动跳曲」区块的说明）
        val player = MediaPlayer()
        mediaPlayer = player
        playerGeneration++
        val gen = playerGeneration
        audibleTicks = 0
        playingSong = song
        player.setOnCompletionListener(this)
        player.setOnErrorListener { _, what, extra -> onPlayerError(gen, what, extra) }

        // 0.10.8：网络流必须异步 prepare。
        // 同步 prepare() 会阻塞主线程直到网络握手/首包到达；源站不可达时会卡十几秒，
        // 最终触发「方寸音乐没有响应」的 ANR（实机 2026-12-05 13:23 已复现）。
        val stream = isStreamUrl(song.data)
        try {
            player.setDataSource(song.data)
            if (stream) {
                player.setOnPreparedListener { mp ->
                    // 期间用户又切了歌：这一代已作废，丢弃迟到回调
                    if (gen != playerGeneration || mediaPlayer !== mp) return@setOnPreparedListener
                    try {
                        applySpeed(mp)   // prepare 后倍速回到 1.0，重新应用上次档位
                        mp.start()
                        loadedPath = song.data
                        isReversing = false
                        applyGain(mp)
                        attachEqualizer(mp.audioSessionId)
                        onSongStarted(song)
                    } catch (e: Exception) {
                        handlePlaybackFailure(song, gen)
                    }
                }
                player.prepareAsync()
                return
            }
            player.prepare()
            applySpeed(player)   // prepare 后倍速回到 1.0，重新应用上次档位
            loadLyricsForNotification(song)   // 通知栏歌词换源
            // 断点续播：只在「用户主动进入播放」时应用；ResumeStore 只对上次曲目返回 > 0
            if (applyResume) {
                val resumeMs = ResumeStore.savedPositionFor(this, song.data)
                if (resumeMs > 0) {
                    val dur = player.duration
                    if (dur > 0) player.seekTo(resumeMs.coerceIn(0, dur))
                }
            }
            player.start()
            loadedPath = song.data
            isReversing = false   // 切歌永远回到正向播放
            // 软件增益：每次起播后套用应用音量（MediaPlayer.setVolume(g, g)）
            applyGain(player)
            // 新播放器 = 新音频会话，均衡器要重新挂上去
            attachEqualizer(player.audioSessionId)
        } catch (e: Exception) {
            // 同步失败（文件被删/无权限）：提示后走统一的跳曲逻辑
            Toast.makeText(this, R.string.playback_file_missing, Toast.LENGTH_SHORT).show()
            handlePlaybackFailure(song, gen)
            return
        }

        onSongStarted(song)
    }

    /**
     * 起播成功后的统一收尾（本地文件同步起播与网络流异步起播共用）。
     *
     * 播放历史只记成功起播的曲目；历史落盘的异常不能被误判成播放失败。
     */
    private fun onSongStarted(song: Song) {
        PlayHistory.record(this, song)
        isPlaying = true
        startTicker()
        updateSessionState()
        showNotification(song)
        broadcastState()
        prefetchReverseCache()   // 切歌完成后空闲时机预生成新曲倒放缓存（网络流内部会跳过）
    }

    /** 一首播放结束：播放队列优先，队列为空再按当前播放模式决定下一步 */
    override fun onCompletion(mp: MediaPlayer?) {
        // 队列里排了歌就先播队列头，不受播放模式影响（单曲循环也一样：
        // 用户特意排了队，就该先把排队的放完，再回到列表的原位置）
        val queued = PlayQueue.poll()
        if (queued != null) {
            PlaylistManager.setInserted(queued)
            playSong(queued)
            return
        }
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

    /** 通知栏「倍速」键：在常用档位间循环（播放页的滑杆/输入走 [setSpeed]） */
    private fun cycleSpeed() {
        val next = SPEED_STEPS.firstOrNull { it > speed + 0.001f } ?: SPEED_STEPS.first()
        setSpeed(next)
    }

    /**
     * 直接设置倍速并持久化（0.10.5 新增）。
     *
     * 上限规则：
     * - 上限 4×（[MAX_NORMAL_SPEED]）：本机能真实变速的实际可用上限；
     * - 0.10.5 曾有「实验性」开关放宽到 8× / 60× / 200×，0.10.6 起该开关与相关档位全部移除。
     *   >4× 时 MediaPlayer 不做真实变速，服务只能退化成「静音 + 按 tick seek 快进」
     *   （见 ticker 里的 turboSeekSpeed），语义上是快进而不是把声音变调。
     *
     * 关于「到底能到几倍」的两条互相矛盾的实测记录，都留着备查：
     * - 0.10.5 用 playbackParams 回读时测到 8× 报告 7.86×；
     * - 但用户实际使用反馈 **5× 及以上直接失效**（设了没反应 / 不出声）。
     * 以用户体感为准，所以收到 4× —— 宁可少一个档，也不要留一个看起来能选、实际不生效的假选项。
     */
    private fun setSpeed(value: Float) {
        // >4× 只能静音 seek 快进，本质是「跳位置」，不配叫倍速，已停用。
        // 只保留真实出声的 0.5×–4×（5× 及以上用户实测无效，见上面的 KDoc）。
        speed = value.coerceIn(0.5f, MAX_NORMAL_SPEED)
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
        reverseGainApplied = false
        reversePlayer = ReversePlayer(
            cacheDir = cacheDir,
            onProgress = { pos, _ ->
                // 引擎直接回报原曲正向位置（真实反向进度），直接采用
                reverseResumePositionMs = pos
                // 软件增益：倒放 AudioTrack 是引擎线程里懒创建的，服务拿不到「创建完成」的时机；
                // 首次回报进度时它必然已存在，在这里补套一次用户音量（之后由 ACTION_SET_VOLUME 直接设置）
                if (!reverseGainApplied) {
                    reverseGainApplied = true
                    reversePlayer?.setVolume(currentGain())
                }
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
            applyGain(player)   // 起播后重新套一次软件增益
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

    /**
     * 把指定速度应用到播放器（仅在已 prepare 的实例上调用）。
     *
     * 系统拒绝高倍速时退化为「快进模式」—— 静音、引擎按 1× 跑，
     * 由 ticker 每 300ms 按倍速 seek 推进位置。这样弱硬件上 3× / 4× 至少还能用，
     * 代价是没有声音（快进本来也不需要声音）。
     *
     * >4× 的分支（`target > MAX_NORMAL_SPEED`）是 0.10.5 高倍速时代的遗留：
     * 0.10.6 起 UI 上送不进 >4× 的值，这条分支实际走不到，保留只为防御调用方绕过 UI 直接下发。
     */
    private fun setPlayerSpeed(target: Float) {
        val player = mediaPlayer ?: return
        if (loadedPath == null) return
        applySpeedInternal(player, target)
        // 官方契约：对已 prepare 的播放器应用非零速度等价于 start()，零速等价于 pause()；
        // 必须用引擎真实状态回同步，否则会出现“有声但界面显示暂停”的失同步
        syncEngineState(player)
    }

    /** 应用倍速的共用实现（prepare 之后恢复偏好、运行中改速都走它） */
    private fun applySpeedInternal(player: MediaPlayer, target: Float) {
        turboSeekSpeed = 0f
        if (target > MAX_NORMAL_SPEED) {
            // 超过真实变速上限：静音 + 由 ticker 推进（见 turboSeekSpeed）
            turboSeekSpeed = target
            try { player.setVolume(0f, 0f) } catch (e: Exception) { /* 忽略 */ }
            try {
                player.playbackParams = player.playbackParams.setSpeed(1f)
            } catch (e: Exception) { /* 忽略 */ }
            return
        }
        // 静音 = 0，恢复 = 软件增益 g（不再是写死的 1.0，否则会把用户设的音量顶回 100%）
        applyGain(player)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            player.playbackParams = player.playbackParams.setSpeed(target)
        } catch (e: Exception) {
            // 2× 以上个别设备会直接抛异常：退化为快进模式，保证「选了 3× / 4× 至少能走」
            if (target > 2.0f) {
                turboSeekSpeed = target
                try { player.setVolume(0f, 0f) } catch (e2: Exception) { /* 忽略 */ }
            }
        }
    }

    /**
     * 当前应当输出到的增益（0.0–1.0）：
     * 快进模式（turboSeekSpeed > 0）必须静音 → 0；否则取应用音量 AppVolume.level / 100。
     */
    private fun currentGain(): Float =
        if (turboSeekSpeed > 0f) 0f else AppVolume.gain(this)

    /** 把软件增益套到正向播放器上（MediaPlayer.setVolume(g, g)，左右声道同值） */
    private fun applyGain(player: MediaPlayer) {
        val g = currentGain()
        try { player.setVolume(g, g) } catch (e: Exception) { /* 播放器已释放等情况，忽略 */ }
    }

    /** 应用音量等级（0–100，越界则只重新套用现有值）：落盘后同时套到正向播放器与倒放 AudioTrack */
    private fun setVolumeLevel(level: Int) {
        if (level in 0..100) AppVolume.setLevel(this, level)
        applyGainToAll()
    }

    /** 把当前增益套到所有出声通道；倒放引擎的 AudioTrack 若已创建也一并设置 */
    private fun applyGainToAll() {
        mediaPlayer?.let { applyGain(it) }
        if (isReversing) reversePlayer?.setVolume(currentGain())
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
        applySpeedInternal(player, speed)
    }

    /** 为通知栏歌词加载当前曲目解析结果（复用 LyricsLoader 缓存） */
    private fun loadLyricsForNotification(song: Song) {
        lyricLines = emptyList()
        lyricTimed = false
        lastNotifiedLyric = null
        LyricsLoader.load(song) { data ->
            // 歌词请求可能比切歌慢：只接受仍在播放的这首，避免上一首歌词套到下一首
            if (playingSong?.data == song.data) {
                lyricLines = data.lines
                lyricTimed = data.isTimed && data.lines.isNotEmpty()
            }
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
        // 0.10.6：在线电台不预生成倒放缓存 —— 缓存器只认本地文件路径，网络流无处落盘
        if (isStreamUrl(song.data)) return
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

    /**
     * 播放器异步错误（每代播放器的 OnErrorListener 都会带着自己的代号进来）。
     *
     * 0.10.5：先校验代号 —— 旧实例的迟到回调直接丢弃，绝不去跳「当前曲目」。
     * 这是「一按下一首就被跳过」的根因修复。
     */
    private fun onPlayerError(gen: Int, what: Int, extra: Int): Boolean {
        if (gen != playerGeneration) return true
        // 出错时若在倒放，先彻底停掉软件倒放引擎再切歌
        if (isReversing) {
            isReversing = false
            reversePlayer?.stop()
            reversePlayer = null
            initReversePlayer()
        }
        Toast.makeText(this, R.string.playback_file_missing, Toast.LENGTH_SHORT).show()
        val failed = playingSong ?: PlaylistManager.current
        if (failed != null) {
            handlePlaybackFailure(failed, gen)
        } else {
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
        // 0.10.5：展锐 MediaPlayer 出错后 getDuration() 会返回巨大垃圾值
        // （实测 882,356,000ms → 界面显示 14705:56，还会被写进断点续播）。
        // 之前只判断「非空」就当真；现在收敛到 24 小时内，越界回落到 MediaStore 时长。
        val duration = saneDurationMs(mediaPlayer?.duration ?: 0, song.duration.toInt())
        val position = when {
            isReversing -> reverseResumePositionMs
            else -> pendingSeekMs.takeIf { it >= 0 } ?: mediaPlayer?.currentPosition ?: 0
        }.coerceIn(0, if (duration > 0) duration else MAX_SANE_DURATION_MS)
        // 倒放视为“正在播放”，让 UI 中心键显示暂停图标（下一步动作）、时间持续走动
        val playingNow = isPlaying || isReversing
        // 倒放时用负速度值向 UI 表达“倒放中”，其余取当前档位
        val currentSpeed = if (isReversing) -speed else speed
        // 倒放解码准备进度：准备中给 0-100，其余给 -1
        val preparePercent = if (isReversing && reversePlayer?.isPreparing == true)
            reversePreparePercent.coerceIn(0, 100) else -1
        val sessionId = if (loadedPath != null) (mediaPlayer?.audioSessionId ?: 0) else 0
        // 睡眠定时剩余毫秒：SleepTimer 每 30 秒回调一次 onTick → broadcastState，足够 UI 显示倒计时
        val sleepRemainingMs = sleepTimer.remainingMs()
        lastSnapshot = PlaybackSnapshot(
            song, playingNow, position, duration, PlaylistManager.mode, currentSpeed,
            sessionId, sleepTimer.minutes, sleepRemainingMs
        )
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
            putExtra(EXTRA_SLEEP_REMAINING_MS, sleepRemainingMs)
            setPackage(packageName)
        }.also { sendBroadcast(it) }
        // 断点续播：每次广播状态时顺手落盘（进度按 5 秒粒度取整，避免无意义写盘）
        // 0.10.6：网络电台不写续播 —— URL 不是文件，下次也无法按路径反查
        if (!isStreamUrl(song.data)) ResumeStore.save(this, song, position)
    }

    /**
     * 是否为网络流地址（0.10.6）：data 以 http:// 或 https:// 开头即视为在线电台。
     * 这类曲目没有本地文件，因此跳过断点续播、倒放预取与歌词文件解析。
     */
    private fun isStreamUrl(path: String): Boolean =
        path.startsWith("http://", ignoreCase = true) ||
            path.startsWith("https://", ignoreCase = true)

    /** 时长上限：24 小时。超过视为 MediaPlayer 返回的垃圾值（见 broadcastState 注释）。 */
    private val MAX_SANE_DURATION_MS = 24 * 60 * 60 * 1000

    /** 把 MediaPlayer 的时长收敛到合理范围；越界时用 MediaStore 记录的时长兜底。 */
    private fun saneDurationMs(raw: Int, fallbackMs: Int): Int =
        (if (raw in 1..MAX_SANE_DURATION_MS) raw else fallbackMs).coerceIn(0, MAX_SANE_DURATION_MS)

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
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notification_channel_desc)
                // 只用来让通知可见/可弹出，不要每次播放都响一声
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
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

        // 封面（0.10.10）：通知大图标 + 锁屏媒体卡片。每首歌只解析一次，
        // 结果回来后再刷一次通知；在线流没有本地内嵌图，跳过。
        if (song.data != notificationCoverPath) {
            notificationCoverPath = song.data
            notificationCover = null
            if (!isStreamUrl(song.data)) {
                AlbumArtLoader.load(song) { bmp ->
                    if (!serviceAlive) return@load
                    if (notificationCoverPath == song.data) {
                        notificationCover = bmp
                        PlaylistManager.current
                            ?.takeIf { it.data == song.data }
                            ?.let { showNotification(it) }
                    }
                }
            }
        }
        // 系统锁屏 / 蓝牙媒体卡片读的是 MediaSession 元数据，不只是通知本身
        if (::mediaSession.isInitialized) {
            mediaSession.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song.title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song.artist)
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, song.album)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration.toLong())
                    .apply {
                        notificationCover?.let {
                            putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
                        }
                    }
                    .build()
            )
        }

        // 模式与倒放的当前状态直接写进 action 标题，用户不用猜
        val modeLabel = getString(PlaylistManager.mode.labelRes())
        val reverseLabel = if (isReversing) getString(R.string.reverse_on) else getString(R.string.reverse_off)
        // 睡眠定时：标题带上剩余分钟，不用点开应用就能看到还剩多久
        val sleepRemaining = sleepTimer.remainingMs()
        val sleepActive = sleepRemaining > 0
        val sleepLabel = if (sleepActive) {
            val minutesLeft = ((sleepRemaining + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            getString(R.string.sleep_timer_cancel) + " · " + minutesLeft + "分"
        } else {
            getString(R.string.sleep_timer_quick)
        }
        val favorite = FavoriteStore.isFavorite(this, song.data)

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(song.title)
            // 有歌词行就显示歌词，否则退化为艺术家
            .setContentText(lyric ?: song.artist)
            // 副标题直接给「已播 / 总长」，配合进度条能一眼看到播放到哪
            .setSubText(
                if (duration > 0) "${formatTime(position)} / ${formatTime(duration)} · ${song.artist}"
                else song.artist
            )
            .setProgress(1000, progress, false)
            .setContentIntent(openApp)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // 媒体通知：系统按 MediaStyle 渲染，折叠时也保留前三个控制键
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setShowWhen(false)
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
                    sleepLabel,
                    android.R.drawable.ic_lock_idle_alarm
                )
            )
            // 收藏：标题即当前状态，点了立刻刷新通知
            .addAction(
                controlAction(
                    ACTION_FAVORITE,
                    getString(if (favorite) R.string.action_favorited else R.string.action_favorite),
                    if (favorite) android.R.drawable.btn_star_big_on else android.R.drawable.btn_star_big_off
                )
            )
            // 倍速：标题即当前倍速，点击循环切换档位（与播放页共用同一套档位）
            .addAction(
                controlAction(
                    ACTION_SPEED,
                    String.format(java.util.Locale.US, "%.2fx", speed),
                    android.R.drawable.ic_menu_zoom
                )
            )
            .apply {
                // 封面作为通知大图标（右侧缩略图），锁屏媒体卡片也会显示
                notificationCover?.let { setLargeIcon(it) }
                // MediaStyle 让通知与 MediaSession 绑定：系统控制中心 / 锁屏 / 蓝牙都能读到
                // 歌名、进度与上一首 / 暂停 / 下一首，不受展开状态影响
                if (::mediaSession.isInitialized) {
                    setStyle(
                        MediaStyle()
                            .setMediaSession(mediaSession.sessionToken)
                            .setShowActionsInCompactView(0, 1, 2)
                    )
                }
            }
            .build()
        // 保持前台服务存活（Android 8+ 要求 startForegroundService 后必须转前台）
        startForeground(1, notification)
    }

    /** 通知栏时间格式：m:ss（不足一小时不补零，和播放页一致） */
    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(java.util.Locale.US, "%d:%02d", totalSec / 60, totalSec % 60)
    }

    // ── 均衡器（0.11.3）──

    /**
     * 把均衡器挂到当前播放器的音频会话上。
     *
     * 每次切歌都会新建 MediaPlayer，会话 id 随之改变；同一个会话重复调用只刷新电平，
     * 换会话则释放旧实例再挂新的。设备不支持（部分 ROM 会直接抛异常）时静默降级。
     */
    private fun attachEqualizer(sessionId: Int) {
        if (sessionId <= 0) return
        if (equalizer != null && eqSessionId == sessionId) {
            applyEqualizer()
            return
        }
        releaseEqualizer()
        try {
            equalizer = Equalizer(0, sessionId)
            eqSessionId = sessionId
        } catch (e: Exception) {
            equalizer = null
            eqSessionId = 0
        }
        applyEqualizer()
    }

    /** 按偏好刷新开关与各频段电平；会话已失效时静默忽略 */
    private fun applyEqualizer() {
        val eq = equalizer ?: return
        try {
            eq.enabled = EqPrefs.enabled(this)
            val levels = EqPrefs.levels(this)
            val bands = eq.numberOfBands.toInt()
            for (i in 0 until bands) {
                if (i < levels.size) eq.setBandLevel(i.toShort(), levels[i].toShort())
            }
        } catch (e: Exception) {
            // 会话已销毁 / 设备不支持：保持播放，不因音效失败中断
        }
    }

    private fun releaseEqualizer() {
        try {
            equalizer?.release()
        } catch (e: Exception) {
            // 忽略
        }
        equalizer = null
        eqSessionId = 0
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceAlive = false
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
        releaseEqualizer()
        if (::mediaSession.isInitialized) {
            mediaSession.isActive = false
            mediaSession.release()
        }
        super.onDestroy()
    }
}
