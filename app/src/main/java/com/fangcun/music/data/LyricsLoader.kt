package com.fangcun.music.data

import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.fangcun.music.model.Song
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一行歌词：timeMs 为 null 表示该行无时间戳（纯文本歌词）。
 */
data class LyricLine(val timeMs: Long?, val text: String)

/**
 * 歌词加载结果：lines 为空表示未找到歌词。
 */
data class LyricsData(
    val lines: List<LyricLine>,
    val isTimed: Boolean,   // 是否带时间戳（可逐行高亮）
    val source: String      // 来源说明："LRC 文件" / "LRCLIB 在线"
)

/**
 * 歌词加载器（两级来源，依次尝试）：
 * ① 音频同目录同名 .lrc 文件（本地最常见，离线优先）；
 * ② 在线查询 LRCLIB 开源歌词库（https://lrclib.net · GitHub 开源项目 · 免密钥），
 *    优先取带时间戳的 syncedLyrics，其次 plainLyrics；手表离线时自动跳过。
 *   （系统 MediaMetadataRetriever 未暴露歌词元数据键，内嵌歌词无法直接读取，故不含该来源）
 * - 解析 [mm:ss.xx]（兼容 [mm:ss] 与 [mm:ss.xxx]）多时间标签行，按时间排序，
 *   支持 [offset:毫秒] 全局偏移；无时间戳的纯文本行也可展示；
 * - 本地编码自动兜底：UTF-8 优先，出现乱码（替换符）时回退 GBK；
 * - 结果按歌曲路径做进程内缓存。
 */
object LyricsLoader {

    /** LRCLIB 开源歌词库的公开 API 地址 */
    private const val LRCLIB_API = "https://lrclib.net/api/search"

    /** QQ 音乐公开搜索 / 歌词接口（0.10.8：目标设备实测可直连） */
    private const val QQ_SEARCH_API = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp"
    private const val QQ_LYRIC_API = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg"

    /** 这些接口要求带浏览器 UA 与 Referer，否则可能返回 -1310 / 空结果 */
    private const val QQ_UA = "Mozilla/5.0 (Linux; Android 8.1; Watch) AppleWebKit/537.36"

    /** 网易云公开搜索 / 歌词接口（0.10.8：新增歌词来源） */
    private const val NETEASE_SEARCH_API = "https://music.163.com/api/search/get/web"
    private const val NETEASE_LYRIC_API = "https://music.163.com/api/song/lyric"

    /** 酷狗公开搜索 / 歌词接口（0.10.8：新增歌词来源） */
    private const val KUGOU_SEARCH_API = "https://mobileservice.kugou.com/api/v3/search/song"
    private const val KUGOU_LYRIC_SEARCH_API = "https://krcs.kugou.com/search"
    private const val KUGOU_LYRIC_DOWNLOAD_API = "https://lyrics.kugou.com/download"

    private val NETEASE_HEADERS = mapOf(
        "User-Agent" to QQ_UA,
        "Referer" to "https://music.163.com/"
    )
    private val KUGOU_HEADERS = mapOf(
        "User-Agent" to QQ_UA,
        "Referer" to "https://m.kugou.com/"
    )
    private val KUGOU_LYRIC_HEADERS = mapOf(
        "User-Agent" to QQ_UA,
        "Referer" to "https://www.kugou.com/"
    )

    /** 内存缓存：key = 歌曲文件路径。只缓存成功结果，失败下次还能重试 */
    private val cache = ConcurrentHashMap<String, LyricsData>()

    /**
     * 后台执行器（2 线程）：读盘/网络/解析都不在主线程。
     * 用两条线程而不是单线程 —— 快速切歌时，新歌的歌词请求不必排在上一首的超时后面。
     */
    private val executor = Executors.newFixedThreadPool(2)

    /** 回调统一切回主线程 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 异步加载歌词；无论是否找到都会回调（lines 为空表示未找到）。
     * @param callback 主线程回调
     */
    fun load(song: Song, callback: (LyricsData) -> Unit) {
        cache[song.data]?.let { callback(it); return }
        executor.execute {
            val data = parse(song)
            // 空结果不落缓存：网络抖动 / 超时造成的一次失败，下次播放还能重试
            if (data.lines.isNotEmpty()) cache[song.data] = data
            mainHandler.post { callback(data) }
        }
    }

    /** 阻塞解析（仅在后台线程调用） */
    private fun parse(song: Song): LyricsData {
        // ① 音频同目录同名 .lrc 文件
        val audio = File(song.data)
        val lrcFile = File(audio.parentFile, audio.nameWithoutExtension + ".lrc")
        if (lrcFile.isFile) {
            try {
                val data = parseLrc(readTextSmart(lrcFile), "LRC 文件")
                if (data.lines.isNotEmpty()) return data
            } catch (e: Exception) {
                // 读盘/解码失败则继续尝试在线查询
            }
        }
        // 在线查询总时长上限：避免某一家持续超时把「正在获取」拖到一分钟以上。
        // 界面有进度条，25 秒后仍无结果才显示「未找到」。
        val deadline = System.currentTimeMillis() + 25_000L

        // ② 在线曲目：按平台 id / hash 精确取词（最准，优先于按歌名搜索）
        try {
            val direct = fetchDirectLyric(song)
            if (direct != null && direct.lines.isNotEmpty()) return direct
        } catch (e: Exception) {
            // 平台接口异常时继续走通用搜索
        }

        // ③ QQ 音乐（目标设备实测可直连、中文曲库全）
        if (System.currentTimeMillis() < deadline) {
            try {
                val qq = fetchQqMusic(song)
                if (qq != null && qq.lines.isNotEmpty()) return qq
            } catch (e: Exception) {
                // 忽略，继续下一家
            }
        }

        // ④ 网易云（0.10.8 新增）
        if (System.currentTimeMillis() < deadline) {
            try {
                val netease = fetchNetease(song)
                if (netease != null && netease.lines.isNotEmpty()) return netease
            } catch (e: Exception) {
                // 忽略，继续下一家
            }
        }

        // ⑤ 酷狗（0.10.8 新增）
        if (System.currentTimeMillis() < deadline) {
            try {
                val kugou = fetchKugou(song)
                if (kugou != null && kugou.lines.isNotEmpty()) return kugou
            } catch (e: Exception) {
                // 忽略，继续下一家
            }
        }

        // ⑥ LRCLIB（海外 / 西文曲目更全；目标设备上 TLS 可能被重置）
        if (System.currentTimeMillis() < deadline) {
            try {
                val online = fetchLrclib(song)
                if (online != null && online.lines.isNotEmpty()) return online
            } catch (e: Exception) {
                // 网络不可用或接口异常：静默返回“未找到”
            }
        }
        return LyricsData(emptyList(), false, "")
    }

    /** 在线曲目：按平台 id / hash 直接取词 */
    private fun fetchDirectLyric(song: Song): LyricsData? {
        if (song.lyricId.isBlank()) return null
        return when (song.lyricSource) {
            "netease" -> fetchNeteaseLyricById(song.lyricId)
            "kugou" -> fetchKugouLyricByHash(song.lyricId)
            else -> null
        }
    }

    /** 网易云：按 id 取 LRC */
    private fun fetchNeteaseLyricById(id: String): LyricsData? {
        if (id.isBlank()) return null
        val body = httpGet(
            "$NETEASE_LYRIC_API?id=${URLEncoder.encode(id, "UTF-8")}&lv=1&kv=1&tv=-1",
            6000,
            NETEASE_HEADERS
        ) ?: return null
        val jo = JSONObject(body)
        if (jo.optInt("code", -1) != 200) return null
        val lyric = lyricText(jo.optJSONObject("lrc")?.optString("lyric")).trim()
        if (lyric.isBlank()) return null
        val data = parseLrc(lyric, "网易云（在线）")
        return if (data.isTimed && data.lines.isNotEmpty()) data else null
    }

    /** 网易云：按歌名搜索 → 匹配歌名/歌手/时长 → 取 LRC */
    private fun fetchNetease(song: Song): LyricsData? {
        if (song.title.isBlank()) return null
        val keyword = URLEncoder.encode(song.title, "UTF-8")
        val body = httpGet(
            "$NETEASE_SEARCH_API?csrf_token=&s=$keyword&type=1&offset=0&total=true&limit=10",
            5000,
            NETEASE_HEADERS
        ) ?: return null
        val list = JSONObject(body)
            .optJSONObject("result")
            ?.optJSONArray("songs") ?: return null

        val targetTitle = normalizeForMatch(song.title)
        val targetArtist = normalizeForMatch(song.artist)
        var bestId = 0L
        var bestScore = -1
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val artistArr = item.optJSONArray("artists")
            val artist = buildString {
                if (artistArr != null) {
                    for (j in 0 until artistArr.length()) {
                        val name = artistArr.optJSONObject(j)?.optString("name").orEmpty()
                        if (name.isNotBlank()) {
                            if (isNotEmpty()) append('/')
                            append(name)
                        }
                    }
                }
            }
            val score = scoreCandidate(
                targetTitle, targetArtist, song.duration,
                item.optString("name"), artist, item.optLong("duration", 0L)
            ) ?: continue
            if (score > bestScore) {
                bestScore = score
                bestId = item.optLong("id", 0L)
            }
        }
        return if (bestId > 0) fetchNeteaseLyricById(bestId.toString()) else null
    }

    /** 酷狗：按歌名搜索 → 匹配 → 用 hash 取 LRC */
    private fun fetchKugou(song: Song): LyricsData? {
        if (song.title.isBlank()) return null
        val keyword = URLEncoder.encode(song.title, "UTF-8")
        val body = httpGet(
            "$KUGOU_SEARCH_API?format=json&keyword=$keyword&page=1&pagesize=10&showtype=1",
            5000,
            KUGOU_HEADERS
        ) ?: return null
        val list = JSONObject(body)
            .optJSONObject("data")
            ?.optJSONArray("info") ?: return null

        val targetTitle = normalizeForMatch(song.title)
        val targetArtist = normalizeForMatch(song.artist)
        var bestHash = ""
        var bestScore = -1
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val filename = item.optString("filename").trim()
            val artist = item.optString("singername")
                .ifBlank { if (filename.contains(" - ")) filename.substringBefore(" - ") else "" }
            val score = scoreCandidate(
                targetTitle, targetArtist, song.duration,
                item.optString("songname"), artist, item.optLong("duration", 0L) * 1000L
            ) ?: continue
            if (score > bestScore) {
                bestScore = score
                bestHash = item.optString("hash").trim()
            }
        }
        return if (bestHash.isNotBlank()) fetchKugouLyricByHash(bestHash) else null
    }

    /** 酷狗：hash → 歌词候选 → 下载 base64 LRC */
    private fun fetchKugouLyricByHash(hash: String): LyricsData? {
        if (hash.isBlank()) return null
        val searchBody = httpGet(
            "$KUGOU_LYRIC_SEARCH_API?ver=1&man=yes&client=mobi&keyword=&duration=" +
                "&hash=${URLEncoder.encode(hash, "UTF-8")}",
            6000,
            KUGOU_LYRIC_HEADERS
        ) ?: return null
        val candidates = JSONObject(searchBody).optJSONArray("candidates") ?: return null
        // content_format = 3 是纯 LRC，优先选它，避免拿到 KRC 后转换失败
        var candidate: JSONObject? = null
        for (i in 0 until candidates.length()) {
            val c = candidates.optJSONObject(i) ?: continue
            if (candidate == null) candidate = c
            if (c.optInt("content_format", 0) == 3) {
                candidate = c
                break
            }
        }
        val selected = candidate ?: return null
        val id = selected.optString("id").trim()
        val accessKey = selected.optString("accesskey").trim()
        if (id.isEmpty() || accessKey.isEmpty()) return null

        val downloadBody = httpGet(
            "$KUGOU_LYRIC_DOWNLOAD_API?ver=1&client=pc" +
                "&id=${URLEncoder.encode(id, "UTF-8")}" +
                "&accesskey=${URLEncoder.encode(accessKey, "UTF-8")}" +
                "&fmt=lrc&charset=utf8",
            6000,
            KUGOU_LYRIC_HEADERS
        ) ?: return null
        val content = lyricText(JSONObject(downloadBody).optString("content"))
        if (content.isEmpty()) return null
        val text = decodeBase64(content)
        if (text.isBlank()) return null
        val data = parseLrc(text, "酷狗（在线）")
        return if (data.isTimed && data.lines.isNotEmpty()) data else null
    }

    /** 酷狗歌词接口返回 base64；UTF-8 出现替换符时回退 GBK */
    private fun decodeBase64(content: String): String {
        val bytes = try {
            Base64.decode(content, Base64.DEFAULT)
        } catch (e: Exception) {
            return ""
        }
        val utf8 = String(bytes, Charset.forName("UTF-8"))
        return if (utf8.contains('\uFFFD')) String(bytes, Charset.forName("GBK")) else utf8
    }

    /**
     * 候选打分：歌名必须相等或互相包含；歌手匹配 +60；时长越接近加分越高。
     * 歌手对不上且时长差 >5 秒直接丢弃，避免拿到同名翻唱。
     * @return null = 不采用
     */
    private fun scoreCandidate(
        targetTitleN: String,
        targetArtistN: String,
        targetDurationMs: Long,
        name: String,
        artist: String,
        durationMs: Long
    ): Int? {
        val nameN = normalizeForMatch(name)
        if (targetTitleN.isBlank() || nameN.isBlank()) return null
        if (nameN != targetTitleN &&
            !nameN.contains(targetTitleN) &&
            !targetTitleN.contains(nameN)
        ) return null

        val artistN = normalizeForMatch(artist)
        val durationDiff = if (targetDurationMs > 0 && durationMs > 0) {
            kotlin.math.abs(targetDurationMs - durationMs)
        } else {
            Long.MAX_VALUE
        }
        var score = 100
        if (nameN == targetTitleN) score += 100
        val artistMatched = targetArtistN.isNotBlank() &&
            (artistN.contains(targetArtistN) || targetArtistN.contains(artistN))
        if (artistMatched) score += 60
        if (!artistMatched && targetArtistN.isNotBlank() && durationDiff > 5000L) return null
        score += when {
            durationDiff <= 3000L -> 40
            durationDiff <= 10000L -> 20
            else -> 0
        }
        return score
    }

    /**
     * QQ 音乐在线歌词（0.10.8 新增）。
     *
     * 目标设备访问 lrclib.net 会 TLS reset，而 c.y.qq.com 可直连且中文曲库覆盖好。
     * 流程：按歌名搜索 → 用「歌名 + 歌手 + 时长」挑最可信的一条 → 取 LRC。
     * 接口必须带浏览器 UA 与 Referer，否则返回 -1310。
     */
    private fun fetchQqMusic(song: Song): LyricsData? {
        if (song.title.isBlank()) return null
        val keyword = URLEncoder.encode(song.title, "UTF-8")
        val searchUrl = "$QQ_SEARCH_API?w=$keyword&format=json&n=10&cr=1&g_tk=5381"
        val body = httpGet(searchUrl, 6000, mapOf(
            "User-Agent" to QQ_UA,
            "Referer" to "https://y.qq.com/"
        )) ?: return null

        val list = org.json.JSONObject(body)
            .optJSONObject("data")
            ?.optJSONObject("song")
            ?.optJSONArray("list") ?: return null

        val targetTitle = normalizeForMatch(song.title)
        val targetArtist = normalizeForMatch(song.artist)
        var bestMid: String? = null
        var bestScore = -1

        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val name = item.optString("songname")
            val nameN = normalizeForMatch(name)
            if (targetTitle.isBlank() || nameN.isBlank()) continue
            // 标题必须相等或互相包含，避免「晴天」匹配到「晴天 (Live)」之外的无关歌
            if (nameN != targetTitle &&
                !nameN.contains(targetTitle) &&
                !targetTitle.contains(nameN)
            ) continue

            val singerArr = item.optJSONArray("singer")
            val artist = buildString {
                if (singerArr != null) {
                    for (j in 0 until singerArr.length()) {
                        val s = singerArr.optJSONObject(j)?.optString("name").orEmpty()
                        if (s.isNotBlank()) {
                            if (isNotEmpty()) append('/')
                            append(s)
                        }
                    }
                }
            }
            val artistN = normalizeForMatch(artist)
            val intervalSec = item.optInt("interval", 0)
            val durationDiff = if (song.duration > 0 && intervalSec > 0) {
                kotlin.math.abs(song.duration - intervalSec * 1000L)
            } else {
                Long.MAX_VALUE
            }

            var score = 100
            if (nameN == targetTitle) score += 100
            val artistMatched = targetArtist.isNotBlank() &&
                (artistN.contains(targetArtist) || targetArtist.contains(artistN))
            if (artistMatched) score += 60
            // 歌手对不上时，至少时长要接近，否则很容易拿到翻唱
            if (!artistMatched && targetArtist.isNotBlank() && durationDiff > 5000L) continue
            score += when {
                durationDiff <= 3000L -> 40
                durationDiff <= 10000L -> 20
                else -> 0
            }
            if (score > bestScore) {
                bestScore = score
                bestMid = item.optString("songmid").trim().takeIf { it.isNotEmpty() }
            }
        }

        val mid = bestMid ?: return null
        val lyricUrl = "$QQ_LYRIC_API?songmid=${URLEncoder.encode(mid, "UTF-8")}&format=json&nobase64=1"
        val lyricBody = httpGet(lyricUrl, 6000, mapOf(
            "User-Agent" to QQ_UA,
            "Referer" to "https://y.qq.com/"
        )) ?: return null
        val jo = org.json.JSONObject(lyricBody)
        if (jo.optInt("retcode", -1) != 0) return null
        val lyric = decodeHtml(jo.optString("lyric", "")).trim()
        if (lyric.isBlank()) return null
        val data = parseLrc(lyric, "QQ 音乐（在线）")
        return if (data.lines.isNotEmpty()) data else null
    }

    /**
     * LRCLIB 在线查询：GET /api/search?track_name=&artist_name=
     * 返回 JSON 数组，优先取第一条带 syncedLyrics（带时间戳）的结果，其次 plainLyrics。
     * 歌手查询无结果时再用歌名单独查一次，兼容艺术家字段带拼接符的情况。
     */
    private fun fetchLrclib(song: Song): LyricsData? {
        if (song.title.isBlank()) return null
        searchLrclib(song.title, song.artist)?.let { return it }
        return if (song.artist.isNotBlank()) searchLrclib(song.title, "") else null
    }

    private fun searchLrclib(title: String, artist: String): LyricsData? {
        val query = StringBuilder(LRCLIB_API).append("?track_name=")
            .append(URLEncoder.encode(title, "UTF-8"))
        if (artist.isNotBlank() && !artist.contains("<")) {
            query.append("&artist_name=").append(URLEncoder.encode(artist, "UTF-8"))
        }
        val body = httpGet(
            query.toString(),
            6000,
            mapOf("User-Agent" to "FangcunMusic/0.10.8 (local watch player)")
        ) ?: return null
        val arr = JSONArray(body)
        var plainFallback: String? = null
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val synced = lyricText(item.optString("syncedLyrics", "")).trim()
            if (synced.isNotEmpty()) return parseLrc(synced, "LRCLIB 在线")
            if (plainFallback.isNullOrBlank()) {
                val plain = lyricText(item.optString("plainLyrics", "")).trim()
                if (plain.isNotEmpty()) plainFallback = plain
            }
        }
        return plainFallback?.let {
            LyricsData(
                it.lines().filter { l -> l.isNotBlank() }.map { l -> LyricLine(null, l.trim()) },
                false,
                "LRCLIB 在线"
            )
        }
    }

    /** 统一 GET：超时、UA/Referer、非 200 与异常一律返回 null */
    private fun httpGet(url: String, timeoutMs: Int, headers: Map<String, String>): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (conn.responseCode != 200) return null
            conn.inputStream.readBytes().toString(Charset.forName("UTF-8"))
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /** 匹配用归一化：小写、去掉空白/括号/常见中英文标点 */
    private fun normalizeForMatch(text: String): String {
        val noExt = text.replace(Regex("\\((?i:live|remaster(?:ed)?|伴奏|纯音乐)[^)]*\\)"), "")
            .replace(Regex("\\[(?i:live|remaster(?:ed)?|伴奏|纯音乐)[^]]*]"), "")
        return noExt.lowercase()
            .replace(Regex("[\\s()\\[\\]{}<>《》「」【】（）·・,，.。:：;；!！?？'\"“”‘’\\-—_/\\\\]+"), "")
    }

    /**
     * 部分平台的 JSON 在「没有歌词」时返回 null，Android 的 optString 会把它变成字符串 "null"。
     * 这里统一按空处理，避免把 "null" 当成一行歌词显示。
     */
    private fun lyricText(raw: String?): String {
        val text = raw?.trim().orEmpty()
        return if (text.equals("null", ignoreCase = true)) "" else text
    }

    /** QQ 返回的 LRC 里可能带 HTML 实体 */
    private fun decodeHtml(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")

    /** 智能编码读文本：UTF-8 出现替换符时回退 GBK */
    private fun readTextSmart(file: File): String {
        val bytes = file.readBytes()
        val utf8 = String(bytes, Charset.forName("UTF-8"))
        return if (utf8.contains('\uFFFD')) String(bytes, Charset.forName("GBK")) else utf8
    }

    /**
     * 解析 LRC 文本：带时间戳则按时间排序并标记可逐行高亮；
     * 全部无时间戳时按原顺序纯文本展示。
     */
    private fun parseLrc(text: String, source: String): LyricsData {
        // [offset:毫秒] 全局偏移：正值整体前移
        val offset = Regex("\\[offset:\\s*(-?\\d+)\\]", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        // 时间标签：[mm:ss]、[mm:ss.xx]、[mm:ss.xxx]（分隔符兼容 . 与 :）
        val timeTag = Regex("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")
        // 纯元数据标签行（[ti:]/[ar:]/[al:]/[by:] 等）
        val metaTag = Regex("^\\[[A-Za-z]+:.*]$")
        val out = mutableListOf<LyricLine>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (metaTag.matches(line)) continue
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) {
                // 无时间戳行：按纯文本保留
                out.add(LyricLine(null, line))
                continue
            }
            val content = line.substring(tags.last().range.last + 1).trim()
            for (m in tags) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val fracMs = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out.add(LyricLine(min * 60_000 + sec * 1000 + fracMs + offset, content))
            }
        }
        if (out.isEmpty()) return LyricsData(emptyList(), false, source)
        val allTimed = out.all { it.timeMs != null }
        if (allTimed) {
            out.sortBy { it.timeMs }
        }
        return LyricsData(out, allTimed, source)
    }
}
