package com.fangcun.music.data.online

import android.os.Handler
import android.os.Looper
import java.net.URLEncoder
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * 网易云音乐公开接口（0.10.8 新增，替代原来的国外音源）。
 *
 * 流程：搜索拿歌曲 id → 批量查询播放地址 → 组装成 [OnlineTrack]。
 * 播放地址接口支持一次传多个 id，所以整页结果只需两次请求；
 * 返回的部分 CDN 地址是 http，这里统一改写成 https，避免被 Android 9+ 的明文流量限制拦截。
 */
object NeteaseApi {

    private const val SEARCH_API = "https://music.163.com/api/search/get/web"
    private const val PLAYER_API = "https://music.163.com/api/song/enhance/player/url"
    private const val LIMIT = 20

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36",
        "Referer" to "https://music.163.com/"
    )

    private val executor = Executors.newSingleThreadExecutor()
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
            "$SEARCH_API?csrf_token=&s=$keyword&type=1&offset=0&total=true&limit=$LIMIT",
            10_000,
            headers
        ) ?: return emptyList()
        val songs = JSONObject(body)
            .optJSONObject("result")
            ?.optJSONArray("songs") ?: return emptyList()

        val ids = ArrayList<Long>(songs.length())
        for (i in 0 until songs.length()) {
            val id = songs.optJSONObject(i)?.optLong("id", 0L) ?: 0L
            if (id > 0) ids.add(id)
        }
        if (ids.isEmpty()) return emptyList()
        val urls = resolveUrls(ids)

        val tracks = ArrayList<OnlineTrack>(songs.length())
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val id = song.optLong("id", 0L)
            val url = urls[id] ?: continue
            tracks.add(
                OnlineTrack(
                    id = id.toString(),
                    title = song.optString("name").trim().ifBlank { "未命名" },
                    artist = artistOf(song),
                    url = url,
                    source = "网易云",
                    detail = song.optJSONObject("album")?.optString("name").orEmpty().trim(),
                    durationMs = song.optLong("duration", 0L)
                )
            )
        }
        return tracks
    }

    /** 一次请求批量取播放地址：id -> https URL */
    private fun resolveUrls(ids: List<Long>): Map<Long, String> {
        val joined = ids.joinToString(",", "[", "]")
        val body = OnlineHttp.get(
            "$PLAYER_API?ids=${URLEncoder.encode(joined, "UTF-8")}&br=128000",
            10_000,
            headers
        ) ?: return emptyMap()
        val data = JSONObject(body).optJSONArray("data") ?: return emptyMap()
        val map = HashMap<Long, String>(data.length())
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0L)
            val url = o.optString("url").trim()
            if (id > 0 && url.startsWith("http")) {
                map[id] = url.replaceFirst("http://", "https://")
            }
        }
        return map
    }

    private fun artistOf(song: JSONObject): String {
        val arr = song.optJSONArray("artists") ?: return ""
        val names = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val name = arr.optJSONObject(i)?.optString("name").orEmpty().trim()
            if (name.isNotEmpty()) names.add(name)
        }
        return names.joinToString("/")
    }
}
