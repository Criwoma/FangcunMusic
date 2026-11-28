package com.fangcun.music.data

import android.os.Handler
import android.os.Looper
import com.fangcun.music.model.Song
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.Executors
import org.json.JSONArray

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

    /** 内存缓存：key = 歌曲文件路径 */
    private val cache = HashMap<String, LyricsData>()

    /** 单线程后台执行器：读盘/网络/解析均在此线程，绝不阻塞主线程 */
    private val executor = Executors.newSingleThreadExecutor()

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
            cache[song.data] = data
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
        // ② 在线歌词：LRCLIB 开源歌词库（离线/超时自动跳过）
        try {
            val online = fetchLrclib(song)
            if (online != null && online.lines.isNotEmpty()) return online
        } catch (e: Exception) {
            // 网络不可用或接口异常：静默返回“未找到”
        }
        return LyricsData(emptyList(), false, "")
    }

    /**
     * LRCLIB 在线查询：GET /api/search?track_name=&artist_name=
     * 返回 JSON 数组，优先取第一条带 syncedLyrics（带时间戳）的结果，其次 plainLyrics。
     */
    private fun fetchLrclib(song: Song): LyricsData? {
        if (song.title.isBlank()) return null
        val query = StringBuilder(LRCLIB_API).append("?track_name=")
            .append(URLEncoder.encode(song.title, "UTF-8"))
        if (song.artist.isNotBlank() && !song.artist.contains("<")) {
            query.append("&artist_name=").append(URLEncoder.encode(song.artist, "UTF-8"))
        }
        val conn = URL(query.toString()).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 4000
            conn.readTimeout = 4000
            // LRCLIB 建议调用方自报身份
            conn.setRequestProperty("User-Agent", "FangcunMusic/0.6 (local watch player)")
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.readBytes().toString(Charset.forName("UTF-8"))
            val arr = JSONArray(body)
            var plainFallback: String? = null
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val synced = item.optString("syncedLyrics", "").trim()
                if (synced.isNotEmpty()) return parseLrc(synced, "LRCLIB 在线")
                if (plainFallback.isNullOrBlank()) {
                    val plain = item.optString("plainLyrics", "").trim()
                    if (plain.isNotEmpty()) plainFallback = plain
                }
            }
            plainFallback?.let {
                LyricsData(
                    it.lines().filter { l -> l.isNotBlank() }.map { l -> LyricLine(null, l.trim()) },
                    false,
                    "LRCLIB 在线"
                )
            }
        } finally {
            conn.disconnect()
        }
    }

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
