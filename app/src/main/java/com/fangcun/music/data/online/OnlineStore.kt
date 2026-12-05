package com.fangcun.music.data.online

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 在线音源的本地记录（0.10.8 新增）：最近播放、收藏。
 *
 * 与歌单 / 收藏一样落在 player_prefs 的 JSON 字符串里：在线条目最多几十条，
 * 没必要建库。去重键用 [OnlineTrack.url]（同一来源的同一首歌地址稳定）。
 * 「最近播放」最多 30 条、「收藏」最多 100 条，超出从最旧的一端丢。
 */
object OnlineStore {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_RECENT = "online_recent_json"
    private const val KEY_FAVORITES = "online_favorites_json"

    private const val MAX_RECENT = 30
    private const val MAX_FAVORITES = 100

    private val lock = Any()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun recent(context: Context): List<OnlineTrack> = synchronized(lock) {
        decode(prefs(context).getString(KEY_RECENT, null))
    }

    fun favorites(context: Context): List<OnlineTrack> = synchronized(lock) {
        decode(prefs(context).getString(KEY_FAVORITES, null))
    }

    /** 起播即记录；已存在则提到最前 */
    fun addRecent(context: Context, track: OnlineTrack): Unit = synchronized(lock) {
        val list = decode(prefs(context).getString(KEY_RECENT, null))
            .filterNot { it.url == track.url }
            .toMutableList()
        list.add(0, track)
        val trimmed = list.take(MAX_RECENT)
        prefs(context).edit().putString(KEY_RECENT, encode(trimmed)).apply()
    }

    fun isFavorite(context: Context, url: String): Boolean =
        favorites(context).any { it.url == url }

    /** @return true = 现在已收藏，false = 已取消收藏 */
    fun toggleFavorite(context: Context, track: OnlineTrack): Boolean = synchronized(lock) {
        val list = decode(prefs(context).getString(KEY_FAVORITES, null)).toMutableList()
        val existing = list.indexOfFirst { it.url == track.url }
        val nowFavorite = if (existing >= 0) {
            list.removeAt(existing)
            false
        } else {
            list.add(0, track)
            true
        }
        prefs(context).edit().putString(KEY_FAVORITES, encode(list.take(MAX_FAVORITES))).apply()
        nowFavorite
    }

    private fun encode(list: List<OnlineTrack>): String {
        val array = JSONArray()
        for (t in list) {
            array.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("url", t.url)
                    .put("source", t.source)
                    .put("detail", t.detail)
                    .put("cover", t.cover)
                    .put("durationMs", t.durationMs)
            )
        }
        return array.toString()
    }

    private fun decode(raw: String?): List<OnlineTrack> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<OnlineTrack>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val url = o.optString("url")
                if (url.isBlank()) continue
                out.add(
                    OnlineTrack(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        url = url,
                        source = o.optString("source"),
                        detail = o.optString("detail"),
                        cover = o.optString("cover"),
                        durationMs = o.optLong("durationMs", 0L)
                    )
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }
}
