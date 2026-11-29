package com.fangcun.music.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import com.fangcun.music.model.Song
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条曲目在开源曲库中的扩展信息（MusicBrainz，全部开放数据 CC0/CC-BY）。
 */
data class TrackInfo(
    val album: String?,      // 专辑名（release.title）
    val year: String?,       // 发行年份（release.date 前四位）
    val artist: String?,     // 艺人名（artist-credit）
    val artistInfo: String?, // 艺人地区/类型（artist 实体的 area/type）
    val coverUrl: String?    // 封面图地址（Cover Art Archive 开放封面库）
)

/**
 * 开源曲库客户端（全部开放 API，无密钥）：
 * ① MusicBrainz 开放音乐数据库（https://musicbrainz.org · GitHub 开源）——按「歌名+艺人」搜索录音，
 *    取专辑名/发行年份/艺人；② Cover Art Archive 开放封面库（https://coverartarchive.org）——按
 *    release MBID 取专辑封面。
 * - 礼仪：请求头自报身份（User-Agent），超时 4 秒，离线/失败静默返回 null；
 * - 结果按歌曲路径与封面地址分别做内存缓存；后台单线程执行，回调切回主线程。
 */
object MusicBrainzClient {

    private const val RECORDING_SEARCH = "https://musicbrainz.org/ws/2/recording"
    private const val ARTIST_LOOKUP = "https://musicbrainz.org/ws/2/artist"
    private const val CAA_FRONT = "https://coverartarchive.org/release"
    private const val USER_AGENT = "FangcunMusic/0.7 (local watch player; uses MusicBrainz + CAA)"

    /** 信息缓存：key = 歌曲文件路径（含未命中 null，避免反复查询） */
    private val infoCache = HashMap<String, TrackInfo?>()

    /** 封面缓存：key = 封面 URL */
    private val coverCache = HashMap<String, Bitmap>()

    /** 单线程后台执行器 */
    private val executor = Executors.newSingleThreadExecutor()

    /** 回调统一切回主线程 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 异步查询曲目扩展信息；未命中回调 null（不会重复查同一路径） */
    fun load(song: Song, callback: (TrackInfo?) -> Unit) {
        if (infoCache.containsKey(song.data)) {
            callback(infoCache[song.data])
            return
        }
        executor.execute {
            val info = lookup(song)
            infoCache[song.data] = info
            mainHandler.post { callback(info) }
        }
    }

    /** 异步下载封面位图（最长边约 500px）；失败回调 null（带缓存） */
    fun loadCover(url: String, callback: (Bitmap?) -> Unit) {
        coverCache[url]?.let { callback(it); return }
        executor.execute {
            val bitmap = try {
                val bytes = httpGetBytes(url)
                bytes?.let { decodeScaled(it, 500) }
            } catch (e: Exception) {
                null
            }
            if (bitmap != null) coverCache[url] = bitmap
            mainHandler.post { callback(bitmap) }
        }
    }

    /** 录音搜索 + 艺人补全（两段请求，任一失败降级返回部分信息） */
    private fun lookup(song: Song): TrackInfo? {
        if (song.title.isBlank()) return null
        // ① 录音搜索：recording:"歌名" AND artist:"艺人"（艺人缺失时只搜歌名）
        val query = buildString {
            append("recording:\"").append(song.title).append('"')
            if (song.artist.isNotBlank() && !song.artist.contains("<")) {
                append(" AND artist:\"").append(song.artist).append('"')
            }
        }
        val body = httpGetString(
            RECORDING_SEARCH + "?query=" + URLEncoder.encode(query, "UTF-8") + "&fmt=json&limit=5"
        ) ?: return null
        val recordings = JSONObject(body).optJSONArray("recordings") ?: return null

        // ② 选最佳匹配：时长与本地文件差值最小且带发行的条目
        var best: JSONObject? = null
        var bestDiff = Long.MAX_VALUE
        for (i in 0 until recordings.length()) {
            val rec = recordings.getJSONObject(i)
            val releases = rec.optJSONArray("releases") ?: continue
            if (releases.length() == 0) continue
            val diff = kotlin.math.abs(rec.optLong("length", 0L) - song.duration)
            if (diff < bestDiff) {
                bestDiff = diff
                best = rec
            }
        }
        if (bestDiff > 15_000L) best = null   // 时长差超过 15 秒视为不匹配
        val rec = best ?: return null

        // ③ 抽取专辑/年份/艺人
        val releases = rec.optJSONArray("releases")!!
        val release = releases.getJSONObject(0)
        val album = release.optString("title", "").ifBlank { null }
        val year = release.optString("date", "").take(4).ifBlank { null }
        val credit = rec.optJSONArray("artist-credit")
        var artistName: String? = null
        var artistId: String? = null
        if (credit != null && credit.length() > 0) {
            val first = credit.getJSONObject(0)
            artistName = first.optString("name", "").ifBlank {
                first.optJSONObject("artist")?.optString("name", "")?.ifBlank { null }
            }
            artistId = first.optJSONObject("artist")?.optString("id", "")?.ifBlank { null }
        }

        // ④ 艺人地区/类型（第二次请求；失败不影响其余字段）
        var artistInfo: String? = null
        if (artistId != null) {
            val artistBody = httpGetString(ARTIST_LOOKUP + "/" + artistId + "?fmt=json")
            if (artistBody != null) {
                val artistJson = JSONObject(artistBody)
                val area = artistJson.optJSONObject("area")?.optString("name", "")?.ifBlank { null }
                val type = artistJson.optString("type", "").ifBlank { null }
                artistInfo = listOfNotNull(area, type).joinToString(" · ").ifBlank { null }
            }
        }

        // ⑤ 封面地址（Cover Art Archive 开放封面库）
        val coverUrl = CAA_FRONT + "/" + release.optString("id", "") + "/front-250"
        return TrackInfo(album, year, artistName, artistInfo, coverUrl)
    }

    /** GET 文本（音乐库礼仪：自报身份 UA；非 200 或异常返回 null） */
    private fun httpGetString(url: String): String? {
        val bytes = httpGetBytes(url) ?: return null
        return String(bytes, Charset.forName("UTF-8"))
    }

    /** GET 字节（跟随重定向；CAA 的 307 会跳到 archive.org） */
    private fun httpGetBytes(url: String): ByteArray? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode != 200) null else conn.inputStream.readBytes()
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /** 位图按最长边缩放解码（控制内存） */
    private fun decodeScaled(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
