package com.fangcun.music.onlineext

import com.fangcun.music.data.online.OnlineTrack
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 网易云音乐公开接口（0.11.0 从主程序迁出）。
 *
 * 流程：搜索拿歌曲 id → 一次批量查询播放地址 → 组装成 OnlineTrack。
 * 播放地址里的 http 直链统一改写成 https，避免被新系统的明文流量限制拦截。
 */
internal object NeteaseApi {

    private const val SEARCH_API = "https://music.163.com/api/search/get/web"
    private const val PLAYER_API = "https://music.163.com/api/song/enhance/player/url"
    private const val RECOMMEND_API = "https://music.163.com/api/personalized/newsong"
    private const val LIMIT = 20
    private const val RECOMMEND_LIMIT = 10

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36",
        "Referer" to "https://music.163.com/"
    )

    fun search(query: String): List<OnlineTrack> {
        if (query.isBlank()) return emptyList()
        return try {
            val keyword = URLEncoder.encode(query, "UTF-8")
            val body = Http.get(
                "$SEARCH_API?csrf_token=&s=$keyword&type=1&offset=0&total=true&limit=$LIMIT",
                10_000,
                headers
            ) ?: return emptyList()
            val songs = JSONObject(body)
                .optJSONObject("result")
                ?.optJSONArray("songs") ?: return emptyList()
            tracksFrom(songs.toObjectList())
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun recommend(): List<OnlineTrack> {
        return try {
            val body = Http.get("$RECOMMEND_API?limit=$RECOMMEND_LIMIT", 10_000, headers)
                ?: return emptyList()
            val array = JSONObject(body).optJSONArray("result") ?: return emptyList()
            val songs = ArrayList<JSONObject>(array.length())
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.optJSONObject("song")?.let { songs.add(it) }
            }
            tracksFrom(songs)
        } catch (e: Exception) {
            emptyList()
        }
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

    private fun JSONArray.toObjectList(): List<JSONObject> {
        val list = ArrayList<JSONObject>(length())
        for (i in 0 until length()) {
            optJSONObject(i)?.let { list.add(it) }
        }
        return list
    }

    /** 一次请求批量取播放地址：id -> https URL */
    private fun resolveUrls(ids: List<Long>): Map<Long, String> {
        val joined = ids.joinToString(",", "[", "]")
        return try {
            val body = Http.get(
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
            map
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun artistOf(song: JSONObject): String {
        val array = song.optJSONArray("artists") ?: return ""
        val names = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val name = array.optJSONObject(i)?.optString("name").orEmpty().trim()
            if (name.isNotEmpty()) names.add(name)
        }
        return names.joinToString("/")
    }
}
