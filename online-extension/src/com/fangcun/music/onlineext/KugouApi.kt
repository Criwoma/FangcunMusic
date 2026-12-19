package com.fangcun.music.onlineext

import com.fangcun.music.data.online.OnlineTrack
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 酷狗音乐公开接口（0.11.0 从主程序迁出）。
 *
 * 搜索接口只给歌曲信息，播放地址要按 hash 再查一次；
 * 这里用 4 线程并发解析，整页最多等 12 秒，付费 / 无版权条目自动过滤。
 */
internal object KugouApi {

    private const val SEARCH_API = "https://mobileservice.kugou.com/api/v3/search/song"
    private const val PLAY_API = "https://m.kugou.com/app/i/getSongInfo.php"
    private const val RANK_API = "https://m.kugou.com/rank/info/"
    private const val LIMIT = 12
    private const val RECOMMEND_RANK_ID = 8888 // TOP500
    private const val RECOMMEND_LIMIT = 12

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36",
        "Referer" to "https://m.kugou.com/"
    )

    private val resolvePool = Executors.newFixedThreadPool(4)

    fun search(query: String): List<OnlineTrack> {
        if (query.isBlank()) return emptyList()
        return try {
            val keyword = URLEncoder.encode(query, "UTF-8")
            val body = Http.get(
                "$SEARCH_API?format=json&keyword=$keyword&page=1&pagesize=$LIMIT&showtype=1",
                10_000,
                headers
            ) ?: return emptyList()
            val info = JSONObject(body)
                .optJSONObject("data")
                ?.optJSONArray("info") ?: return emptyList()
            resolveItems(info.toObjectList(info.length()))
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun recommend(): List<OnlineTrack> {
        return try {
            val body = Http.get(
                "$RANK_API?rankid=$RECOMMEND_RANK_ID&page=1&json=true",
                10_000,
                headers
            ) ?: return emptyList()
            val list = JSONObject(body)
                .optJSONObject("songs")
                ?.optJSONArray("list") ?: return emptyList()
            resolveItems(list.toObjectList(RECOMMEND_LIMIT))
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun JSONArray.toObjectList(limit: Int): List<JSONObject> {
        val count = minOf(length(), limit)
        val items = ArrayList<JSONObject>(count)
        for (i in 0 until count) {
            optJSONObject(i)?.let { items.add(it) }
        }
        return items
    }

    /** 并发解析播放地址；付费 / 无版权的条目由 [resolve] 返回 null 后过滤 */
    private fun resolveItems(items: List<JSONObject>): List<OnlineTrack> {
        if (items.isEmpty()) return emptyList()
        val tasks = items.map { item -> Callable { resolve(item) } }
        val futures = try {
            resolvePool.invokeAll(tasks, 12, TimeUnit.SECONDS)
        } catch (e: Exception) {
            return emptyList()
        }
        val tracks = ArrayList<OnlineTrack>(futures.size)
        for (future in futures) {
            try {
                future.get()?.let { tracks.add(it) }
            } catch (e: Exception) {
                // 单条解析失败 / 超时取消：跳过这一条
            }
        }
        return tracks
    }

    /** 按 hash 取播放地址；付费或无版权时 url 为空，返回 null */
    private fun resolve(item: JSONObject): OnlineTrack? {
        return try {
            val hash = item.optString("hash").trim()
            if (hash.isEmpty()) return null
            val body = Http.get(
                "$PLAY_API?cmd=playInfo&hash=${URLEncoder.encode(hash, "UTF-8")}",
                8_000,
                headers
            ) ?: return null
            val o = JSONObject(body)
            val url = o.optString("url").trim()
            if (url.isEmpty() || o.optString("error").isNotBlank()) return null

            val cover = o.optString("album_img")
                .ifBlank { item.optJSONObject("trans_param")?.optString("union_cover").orEmpty() }
                .replace("{size}", "240")
                .replaceFirst("http://", "https://")
            val durationMs = o.optLong("timeLength", 0L)
                .takeIf { it > 0 }
                ?: (item.optLong("duration", 0L) * 1000L)

            // 榜单条目经常只给 filename（"歌手 - 歌名"），从 filename 拆一份兜底
            val filename = item.optString("filename").trim()
            val fileArtist = if (filename.contains(" - ")) filename.substringBefore(" - ") else ""
            val fileTitle = if (filename.contains(" - ")) filename.substringAfter(" - ") else filename
            val title = o.optString("songName")
                .ifBlank { item.optString("songname") }
                .ifBlank { fileTitle }
                .trim().ifBlank { "未命名" }
            val artist = o.optString("author_name")
                .ifBlank { item.optString("singername") }
                .ifBlank { item.optString("h5_author_name") }
                .ifBlank { fileArtist }
                .trim()

            OnlineTrack(
                id = hash,
                title = title,
                artist = artist,
                url = url,
                source = "酷狗",
                detail = item.optString("album_name").trim(),
                cover = cover,
                durationMs = durationMs
            )
        } catch (e: Exception) {
            null
        }
    }
}
