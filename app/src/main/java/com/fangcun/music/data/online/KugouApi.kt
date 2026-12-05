package com.fangcun.music.data.online

import android.os.Handler
import android.os.Looper
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * 酷狗音乐公开接口（0.10.8 新增，替代原来的国外音源）。
 *
 * 搜索接口只返回歌曲信息（hash / 歌名 / 歌手），播放地址需要再按 hash 查一次，
 * 因此这里用 4 个线程并发解析，最多取前 12 条，避免一条条串行把搜索拖到十几秒。
 * 付费 / 版权受限的曲目会返回空地址，直接过滤掉，列表里只留真正能播的。
 */
object KugouApi {

    private const val SEARCH_API = "https://mobileservice.kugou.com/api/v3/search/song"
    private const val PLAY_API = "https://m.kugou.com/app/i/getSongInfo.php"
    private const val LIMIT = 12

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36",
        "Referer" to "https://m.kugou.com/"
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val resolvePool = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun search(query: String, callback: (List<OnlineTrack>) -> Unit) {
        if (query.isBlank()) {
            callback(emptyList())
            return
        }
        executor.execute {
            val result = try {
                request(query)
            } catch (e: Exception) {
                emptyList()
            }
            mainHandler.post { callback(result) }
        }
    }

    private fun request(query: String): List<OnlineTrack> {
        val keyword = URLEncoder.encode(query, "UTF-8")
        val body = OnlineHttp.get(
            "$SEARCH_API?format=json&keyword=$keyword&page=1&pagesize=$LIMIT&showtype=1",
            10_000,
            headers
        ) ?: return emptyList()
        val info = JSONObject(body)
            .optJSONObject("data")
            ?.optJSONArray("info") ?: return emptyList()

        val items = ArrayList<JSONObject>(info.length())
        for (i in 0 until info.length()) {
            info.optJSONObject(i)?.let { items.add(it) }
        }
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
        val hash = item.optString("hash").trim()
        if (hash.isEmpty()) return null
        val body = OnlineHttp.get(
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

        return OnlineTrack(
            id = hash,
            title = o.optString("songName").ifBlank { item.optString("songname") }
                .trim().ifBlank { "未命名" },
            artist = o.optString("author_name").ifBlank { item.optString("singername") }.trim(),
            url = url,
            source = "酷狗",
            detail = item.optString("album_name").trim(),
            cover = cover,
            durationMs = durationMs
        )
    }
}
