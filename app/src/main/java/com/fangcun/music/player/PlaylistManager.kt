package com.fangcun.music.player

import com.fangcun.music.model.Song
import kotlin.random.Random

/**
 * 播放列表单例：在同一进程内被 Activity 与 Service 共享。
 * 框架阶段用单例避免跨组件序列化 Song 列表；后续若要支持进程隔离可改为数据库/Binder。
 */
object PlaylistManager {
    /** 当前播放列表 */
    var songs: List<Song> = emptyList()
        private set

    /** 当前曲目在列表中的索引 */
    var currentIndex: Int = 0
        private set

    /** 当前播放模式（顺序/列表循环/单曲循环/随机）；持久化由 MusicService 负责 */
    var mode: PlayMode = PlayMode.LOOP

    /** 随机模式下已播放过的索引栈，供“上一首”沿历史回退 */
    private val shuffleHistory = ArrayDeque<Int>()

    /**
     * 队列插播中的曲目（播放队列功能新增）：队列里的歌不属于列表顺序，
     * 播放它时**不改动** currentIndex，而是用这个字段覆盖 [current] ——
     * 这样通知栏 / 状态广播 / 续播记忆 / 倒放读到的「当前曲目」才是真正在响的那首。
     * 队列放完、或 next / previous / set 任一发生时清空，播放即回到列表原位置。
     */
    private var inserted: Song? = null

    /** 当前曲目；列表为空且没有插播曲目时返回 null */
    val current: Song?
        get() = inserted ?: songs.getOrNull(currentIndex)

    /** 设置列表并指定起始索引 */
    fun set(songs: List<Song>, startIndex: Int) {
        this.songs = songs
        // 列表为空时索引置 0；否则把起始索引限制在合法范围内
        this.currentIndex = if (songs.isEmpty()) 0 else startIndex.coerceIn(0, songs.size - 1)
        // 更换列表后随机历史失效，一并清空
        shuffleHistory.clear()
        inserted = null
    }

    /**
     * 标记「正在播放队列插播曲目」（null = 清除，回到列表当前索引的曲目）。
     * 由 MusicService 在消费播放队列时调用，UI 不需要碰它。
     */
    fun setInserted(song: Song?) {
        inserted = song
    }

    /**
     * 移动到下一首，返回当前曲目：
     * - 随机模式：随机挑一个与当前不同的索引（单曲目列表固定留在原处），旧索引入栈供回退；
     * - 其余模式：到末尾回到开头（手动切歌即使顺序播放也可绕回）。
     * 插播曲目播放中调用：清除插播标记并从列表**原索引**前进一格（即队列放完后接着原位置播）。
     */
    fun next(): Song? {
        if (songs.isEmpty()) return null
        inserted = null
        currentIndex = when (mode) {
            PlayMode.SHUFFLE -> pickRandomOther().also { shuffleHistory.addLast(currentIndex) }
            else -> (currentIndex + 1) % songs.size
        }
        return current
    }

    /**
     * 移动到上一首，返回当前曲目：
     * - 随机模式：优先沿随机历史回退，无历史时随机跳转；
     * - 其余模式：到开头绕回末尾。
     * 插播曲目播放中调用：只清除插播标记，回到列表里**被打断的那首**，不再往前多退一格。
     */
    fun previous(): Song? {
        if (songs.isEmpty()) return null
        if (inserted != null) {
            inserted = null
            return current
        }
        currentIndex = when (mode) {
            PlayMode.SHUFFLE -> shuffleHistory.removeLastOrNull() ?: pickRandomOther()
            else -> (currentIndex - 1 + songs.size) % songs.size
        }
        return current
    }

    /** 随机挑一个与当前不同的索引；列表只有一首时留在原处 */
    private fun pickRandomOther(): Int {
        if (songs.size <= 1) return 0
        var r = currentIndex
        while (r == currentIndex) r = Random.nextInt(songs.size)
        return r
    }
}
