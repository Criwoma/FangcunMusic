package com.fangcun.music.onlineext

import java.net.HttpURLConnection
import java.net.URL

/**
 * 扩展自己的 HTTP GET（0.11.0）。
 *
 * 目标设备是 Android 8.1，只用 HttpURLConnection，不引第三方库：
 * 扩展 dex 越小，下载与校验越快。失败一律返回 null，由各音源按「没有结果」处理。
 */
internal object Http {

    private const val UA = "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36"

    fun get(url: String, timeoutMs: Int = 10_000, headers: Map<String, String> = emptyMap()): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", UA)
            }
            for ((key, value) in headers) conn.setRequestProperty(key, value)
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
