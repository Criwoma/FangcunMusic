package com.fangcun.music.player

import android.content.Context
import com.fangcun.music.model.Song

/**
 * 断点续播存储（0.10.3）：记录并恢复「上次听到哪首、听到哪」。
 *
 * 为什么单独抽一个 object 而不是放在 MusicService：
 * MusicService 的 onBind 返回 null（纯 startService + 广播模型），Activity 拿不到
 * Service 实例，无法调用它的方法。续播的「读」发生在 Activity 扫描完列表之后，
 * 「写」发生在 Service 广播状态时 —— 两边都需要，所以落到一个共享的轻量存储上。
 *
 * 设计取舍：
 * - 只存**文件路径 + 进度**，不存整个 Song：歌曲元数据会随重新扫描变化，
 *   而路径是稳定标识；恢复时按路径在当前列表里反查，找不到就静默放弃
 *   （文件被删/改名是常态，不该弹窗打扰）；
 * - 进度按 5 秒取整：广播是 300ms 一次，原值写盘会毫无意义地磨损 flash；
 * - 只恢复位置、**不自动播放**：手表戴上就自动出声很唐突，恢复成暂停态，
 *   用户按一下即续听。
 */
object ResumeStore {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_ENABLED = "resume_last_enabled"
    private const val KEY_PATH = "last_song_path"
    private const val KEY_POSITION = "last_song_position"
    private const val KEY_SAVED_AT = "last_song_saved_at"

    /** 进度取整粒度：5 秒 */
    private const val GRANULARITY_MS = 5000

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 是否启用启动时恢复（默认开启） */
    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) clear(context)
    }

    /** 已落盘的进度桶（毫秒），用于节流：广播是 300ms 一次，不能每次都写盘 */
    @Volatile
    private var lastSavedBucket = -1L

    /** 已落盘的曲目路径，配合进度桶判断是否需要写 */
    @Volatile
    private var lastSavedPath: String? = null

    /** 记录上次播放位置（Service 侧调用；同一 5 秒桶内重复调用直接跳过） */
    fun save(context: Context, song: Song, positionMs: Int) {
        val pos = (positionMs / GRANULARITY_MS) * GRANULARITY_MS
        // 节流：连续广播（300ms 一次）落在同一 5 秒桶内时不写盘，
        // 避免播放一首歌就产生上千次 SharedPreferences 写入，磨损手表 flash
        if (pos.toLong() == lastSavedBucket && song.data == lastSavedPath) return
        lastSavedBucket = pos.toLong()
        lastSavedPath = song.data
        prefs(context).edit()
            .putString(KEY_PATH, song.data)
            .putInt(KEY_POSITION, pos)
            .putLong(KEY_SAVED_AT, System.currentTimeMillis())
            .apply()
    }

    /** 清除记忆（关闭开关或用户主动重置时） */
    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY_PATH).remove(KEY_POSITION).remove(KEY_SAVED_AT).apply()
    }

    /** 上次记忆的路径；无记录返回 null */
    fun lastPath(context: Context): String? = prefs(context).getString(KEY_PATH, null)

    /** 上次记忆的进度（毫秒） */
    fun lastPosition(context: Context): Int = prefs(context).getInt(KEY_POSITION, 0)

    /**
     * 把记忆位置套到扫描好的列表上：命中则设置播放列表与当前索引，并返回该索引。
     * 未启用、无记录或路径已不存在时返回 -1（调用方保持默认行为）。
     *
     * 注意：这里只定位「哪一首」，**不自动播放、也不预置播放器进度**。
     * 预置进度需要 MediaPlayer 已 prepare，而列表扫描时播放器尚未装载该曲；
     * 因此进度留到用户按下播放时由 Service 读取并 seek（见 MusicService.play()）。
     */
    fun restoreInto(context: Context, songs: List<Song>): Int {
        if (!isEnabled(context)) return -1
        val path = lastPath(context) ?: return -1
        val idx = songs.indexOfFirst { it.data == path }
        if (idx < 0) return -1
        PlaylistManager.set(songs, idx)
        return idx
    }

    /** 该曲目是否有待恢复的进度（仅在记忆路径与给定路径一致时有效） */
    fun savedPositionFor(context: Context, path: String): Int {
        if (!isEnabled(context)) return 0
        if (lastPath(context) != path) return 0
        return lastPosition(context)
    }
}
