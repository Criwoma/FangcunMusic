package com.fangcun.music.player

import android.content.Context
import com.fangcun.music.model.Song
import org.json.JSONArray
import org.json.JSONObject

/**
 * 播放历史：按「最近播放时间」记下听过哪些歌，给曲库页的「最近播放」用。
 *
 * 存储选择：沿用播放偏好的 player_prefs，整段历史序列化成一个 JSON 字符串。
 * 量很小（上限 200 首，约几十 KB），不值得为它建数据库或单独建文件；
 * 与 FavoriteStore / AppVolume 共用同一份偏好也省掉一个存储入口。
 *
 * 排序与去重：
 * - 列表按最近播放时间倒序，下标 0 就是刚播的那首；
 * - 同一首歌（按文件路径判重）只保留一条，再次播放时挪到最前并刷新时间；
 * - 超过 [MAX_ITEMS] 时从尾部（最久远的）裁掉。
 *
 * 历史只记录「成功开始播放」的曲目：由 MusicService 在 MediaPlayer 起播后调用，
 * 坏文件 / 被删掉的歌不会被记进去。
 */
object PlayHistory {

    /** 最多保留多少首（按最近播放时间，超出裁掉最旧的） */
    const val MAX_ITEMS = 200

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_ITEMS = "play_history_items"

    private val lock = Any()

    /** 内存里的历史缓存：首次读取时从偏好加载，之后只在这里改、改完落盘 */
    @Volatile
    private var cache: MutableList<Song>? = null

    /**
     * 记录一次播放：把 song 挪到历史最前，并裁剪到 [MAX_ITEMS]。
     * 每首歌每次「开始播放」调用一次（暂停后继续不重复记）。
     */
    fun record(context: Context, song: Song) {
        synchronized(lock) {
            val list = load(context)
            list.removeAll { it.data == song.data }
            list.add(0, song)
            while (list.size > MAX_ITEMS) list.removeAt(list.size - 1)
            cache = list
            prefs(context).edit().putString(KEY_ITEMS, toJson(list)).apply()
        }
    }

    /**
     * 最近播放列表（下标 0 = 最新播放），最多 [MAX_ITEMS] 首；没有记录时返回空列表。
     * 返回的是副本，调用方可以随意排序 / 过滤。
     */
    fun recent(context: Context): List<Song> =
        synchronized(lock) { ArrayList<Song>(load(context)) }

    /** 清空播放历史 */
    fun clear(context: Context) {
        synchronized(lock) {
            cache = null
            prefs(context).edit().remove(KEY_ITEMS).apply()
        }
    }

    /** 取内存缓存；未加载时从偏好解析（解析失败按空历史处理，下次 record 会覆盖掉坏数据） */
    private fun load(context: Context): MutableList<Song> {
        cache?.let { return it }
        val loaded = ArrayList<Song>()
        try {
            val raw = prefs(context).getString(KEY_ITEMS, null)
            if (!raw.isNullOrEmpty()) {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val data = o.optString("data", "")
                    if (data.isEmpty()) continue
                    loaded.add(
                        Song(
                            id = o.optLong("id", 0L),
                            title = o.optString("title", ""),
                            artist = o.optString("artist", ""),
                            album = o.optString("album", ""),
                            duration = o.optLong("duration", 0L),
                            data = data,
                            albumId = o.optLong("albumId", 0L)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // JSON 损坏 / 字段类型不符：当作没有历史，不向上抛
            loaded.clear()
        }
        cache = loaded
        return loaded
    }

    private fun toJson(list: List<Song>): String {
        val array = JSONArray()
        list.forEach { song ->
            array.put(
                JSONObject()
                    .put("id", song.id)
                    .put("title", song.title)
                    .put("artist", song.artist)
                    .put("album", song.album)
                    .put("duration", song.duration)
                    .put("data", song.data)
                    .put("albumId", song.albumId)
            )
        }
        return array.toString()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
