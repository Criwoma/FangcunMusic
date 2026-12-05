package com.fangcun.music.data.online

import android.os.Handler
import android.os.Looper
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * 酷我音乐公开接口（0.10.8 新增，替代原来的国外音源）。
 *
 * 搜索接口返回的是单引号「类 JSON」文本，org.json 无法直接解析，这里用正则按字段顺序取值；
 * 播放地址用 anti.s 换成直链，同样并发解析，付费或无版权的条目直接过滤。
 */
object KuwoApi {

    private const val SEARCH_API = "https://search.kuwo.cn/r.s"
    private const val PLAY_API = "https://antiserver.kuwo.cn/anti.s"
    private const val BANG_API = "https://kbangserver.kuwo.cn/ksong.s"
    private const val LIMIT = 12
    private const val RECOMMEND_LIMIT = 12

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36",
        "Referer" to "https://www.kuwo.cn/"
    )

    private val ridRegex = Regex("'MUSICRID':'([^']*)'")
    private val nameRegex = Regex("'SONGNAME':'([^']*)'")
    private val artistRegex = Regex("'ARTIST':'([^']*)'")
    private val albumRegex = Regex("'ALBUM':'([^']*)'")
    private val durationRegex = Regex("'DURATION':'([^']*)'")

    private val executor = Executors.newSingleThreadExecutor()
    private val resolvePool = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    private data class Item(
        val rid: String,
        val name: String,
        val artist: String,
        val album: String,
        val durationSec: Long
    )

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

    /** 热歌榜推荐：空关键词进入在线听歌时展示 */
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
            "$SEARCH_API?all=$keyword&ft=music&itemset=web_2013&client=kt" +
                "&pn=0&rn=$LIMIT&rformat=json&encoding=utf8",
            10_000,
            headers
        ) ?: return emptyList()

        val rids = ridRegex.findAll(body).map { it.groupValues[1] }.toList()
        val names = nameRegex.findAll(body).map { it.groupValues[1] }.toList()
        val artists = artistRegex.findAll(body).map { it.groupValues[1] }.toList()
        val albums = albumRegex.findAll(body).map { it.groupValues[1] }.toList()
        val durations = durationRegex.findAll(body).map { it.groupValues[1] }.toList()
        val count = minOf(rids.size, names.size, artists.size, albums.size, durations.size)
        if (count == 0) return emptyList()

        val items = ArrayList<Item>(count)
        for (i in 0 until count) {
            val rid = rids[i].trim()
            if (!rid.startsWith("MUSIC_")) continue
            items.add(
                Item(
                    rid = rid,
                    name = decode(names[i]),
                    artist = decode(artists[i]),
                    album = decode(albums[i]),
                    durationSec = durations[i].trim().toLongOrNull() ?: 0L
                )
            )
        }
        return resolveItems(items)
    }

    private fun recommendInternal(): List<OnlineTrack> {
        val body = OnlineHttp.get(
            "$BANG_API?from=pc&fmt=json&pn=0&rn=$RECOMMEND_LIMIT&type=bang" +
                "&data=content&id=16&show_copyright_off=0&pcmp4=1&isbang=1",
            10_000,
            headers
        ) ?: return emptyList()
        val list = JSONObject(body).optJSONArray("musiclist") ?: return emptyList()
        val items = ArrayList<Item>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isEmpty()) continue
            // 榜单同时给 duration（可能只是试听片段）和 song_duration（整首）
            val duration = o.optString("song_duration").trim().toLongOrNull()
                ?: o.optString("duration").trim().toLongOrNull()
                ?: 0L
            items.add(
                Item(
                    rid = "MUSIC_$id",
                    name = decode(o.optString("name")),
                    artist = decode(o.optString("artist")),
                    album = decode(o.optString("album")),
                    durationSec = duration
                )
            )
        }
        return resolveItems(items)
    }

    /** 并发解析播放地址；付费 / 无版权的条目由 [resolveUrl] 返回 null 后过滤 */
    private fun resolveItems(items: List<Item>): List<OnlineTrack> {
        if (items.isEmpty()) return emptyList()
        val tasks = items.map { item ->
            Callable {
                val url = resolveUrl(item.rid) ?: return@Callable null
                OnlineTrack(
                    id = item.rid,
                    title = item.name.ifBlank { "未命名" },
                    artist = item.artist,
                    url = url,
                    source = "酷我",
                    detail = item.album,
                    durationMs = item.durationSec * 1000L
                )
            }
        }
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

    /** anti.s 返回纯文本直链；失败时返回一段中文提示，用 http 前缀过滤 */
    private fun resolveUrl(rid: String): String? {
        val body = OnlineHttp.get(
            "$PLAY_API?type=convert_url&format=mp3&response=url" +
                "&rid=${URLEncoder.encode(rid, "UTF-8")}",
            8_000,
            headers
        ) ?: return null
        val url = body.trim()
        if (!url.startsWith("http")) return null
        return url.replaceFirst("http://", "https://")
    }

    private fun decode(text: String): String = text
        .replace("\\u0026", "&")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .trim()
}
