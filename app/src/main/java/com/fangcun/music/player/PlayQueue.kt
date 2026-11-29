package com.fangcun.music.player

import com.fangcun.music.model.Song

/**
 * 播放队列（借鉴 WearJelly / Apple Watch 的「接下来播放」）。
 *
 * 定位：队列是插在「当前曲目」与「播放列表下一首」之间的一段临时曲目，
 * 它**不改动** PlaylistManager 的列表与索引 —— 队列放完后，播放自然回到
 * 原列表被打断的位置继续。切歌时的消费顺序见 MusicService.nextSong：
 * 先取队列头，队列空了才轮到 PlaylistManager.next()。
 *
 * 设计要点：
 * - 进程内单例（与 PlaylistManager 同一模式），Activity 与 Service 直接共享，
 *   不做跨进程序列化；
 * - 所有读写都在 [lock] 内完成，对外只给不可变的快照（[snapshot]），
 *   监听器拿到的是变化后的快照而不是内部列表；
 * - 同一首歌（按文件路径判重）不能在队列里出现两次：再次加入时视为「移动到新位置」，
 *   这也是 Apple Music 对已在「接下来播放」里的歌的处理方式。
 *
 * 线程约定：监听器在「触发变化的那条线程」上同步回调（实际是 Service 所在的主线程），
 * 不做线程切换；需要切线程的监听方自行 post。
 */
object PlayQueue {

    /** 队列变化监听；参数为变化后的队列快照（头部队列先播） */
    fun interface Listener {
        fun onQueueChanged(queue: List<Song>)
    }

    private val lock = Any()

    /** 队列本体：下标 0 是队列头（下一首要播的） */
    private val items = ArrayList<Song>()

    private val listeners = ArrayList<Listener>()

    /** 变化版本号：每次增删 +1，UI 可用它判断是否需要重新取快照 */
    @Volatile
    var version: Int = 0
        private set

    /** 队列快照（副本，头部队列先播）；外部可随意持有，不会随内部变化 */
    val snapshot: List<Song>
        get() = synchronized(lock) { ArrayList<Song>(items) }

    /** 队列长度 */
    val size: Int
        get() = synchronized(lock) { items.size }

    /** 队列是否为空 */
    val isEmpty: Boolean
        get() = synchronized(lock) { items.isEmpty() }

    /** 队列头（下一首要播的）；队列为空返回 null */
    val head: Song?
        get() = synchronized(lock) { items.firstOrNull() }

    /** 下一首播放：插到队列头 */
    fun playNext(song: Song) = insert(song, atFront = true)

    /** 加入队列末尾 */
    fun addToEnd(song: Song) = insert(song, atFront = false)

    /**
     * 取走并移除队列头；队列为空返回 null。
     * 服务每次切歌都先调用它，拿到即播放。
     */
    fun poll(): Song? {
        val head: Song?
        synchronized(lock) {
            if (items.isEmpty()) return null
            head = items.removeAt(0)
            version++
        }
        notifyChanged()
        return head
    }

    /**
     * 移除指定下标的曲目并返回它（越界返回 null）。
     * 「立即播放」也走它：先把条目从队列里拿掉再交给服务播放，
     * 这样正在播的那首不会同时留在队列里。
     */
    fun removeAt(index: Int): Song? {
        val removed: Song?
        synchronized(lock) {
            removed = items.getOrNull(index)
            if (removed == null) return null
            items.removeAt(index)
            version++
        }
        notifyChanged()
        return removed
    }

    /** 清空队列（不影响当前正在播放的曲目） */
    fun clear() {
        synchronized(lock) {
            if (items.isEmpty()) return
            items.clear()
            version++
        }
        notifyChanged()
    }

    fun addListener(listener: Listener) {
        synchronized(lock) {
            if (!listeners.contains(listener)) listeners.add(listener)
        }
    }

    fun removeListener(listener: Listener) {
        synchronized(lock) { listeners.remove(listener) }
    }

    /** 插入统一入口：先按路径去重（旧位置移除），再插到目标位置 */
    private fun insert(song: Song, atFront: Boolean) {
        synchronized(lock) {
            items.removeAll { it.data == song.data }
            if (atFront) items.add(0, song) else items.add(song)
            version++
        }
        notifyChanged()
    }

    /** 在锁外回调监听器：拿快照发给它们，单个监听器抛异常不影响其余与调用方 */
    private fun notifyChanged() {
        val targets = synchronized(lock) { ArrayList<Listener>(listeners) }
        if (targets.isEmpty()) return
        val queue = snapshot
        targets.forEach { listener ->
            try {
                listener.onQueueChanged(queue)
            } catch (e: Exception) {
                // 监听器自身的问题不应打断播放服务的切歌流程
            }
        }
    }
}
