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
    private const val RECOMMEND_API = "https://music.163.com/api/personalized/newsong"
    private const val LIMIT = 20
    private const val RECOMMEND_LIMIT = 10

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

    /** 新歌推荐：空关键词进入在线听歌时展示，不需要用户先搜索 */
    fun recommend(callback: (List<OnlineTrack>) -> Unit) {
        executor.execute {
            val result = try {
                recommendInternal()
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
        return tracksFrom(songs.toObjectList())
    }

    private fun recommendInternal(): List<OnlineTrack> {
        val body = OnlineHttp.get(
            "$RECOMMEND_API?limit=$RECOMMEND_LIMIT",
            10_000,
            headers
        ) ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("result") ?: return emptyList()
        val songs = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.optJSONObject("song")?.let { songs.add(it) }
        }
        return tracksFrom(songs)
    }

    /** 把搜索 / 推荐拿到的歌曲对象统一解析成可播放结果 */
    private fun tracksFrom(songs: List<JSONObject>): List<OnlineTrack> {
        if (songs.isEmpty()) return emptyList()
        val ids = ArrayList<Long>(songs.size)
        for (song in songs) {
            val id = song.optLong("id", 0L)
            if (id > 0) ids.add(id)
        }
        if (ids.isEmpty()) return emptyList()
        val urls = resolveUrls(ids)

        val tracks = ArrayList<OnlineTrack>(songs.size)
        for (song in songs) {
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

    private fun org.json.JSONArray.toObjectList(): List<JSONObject> {
        val list = ArrayList<JSONObject>(length())
        for (i in 0 until length()) {
            optJSONObject(i)?.let { list.add(it) }
        }
        return list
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
