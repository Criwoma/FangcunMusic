package com.fangcun.music.data.online

import java.net.HttpURLConnection
import java.net.URL

/**
 * 在线音源共用的 GET 请求（0.10.8）。
 *
 * 所有音源都是「读公开 JSON / 文本接口」这一种形态，统一处理超时、UA、断开与失败返回 null，
 * 各 API 客户端只负责拼 URL 和解析字段。网络失败不抛异常，界面按「没有找到」处理。
 */
internal object OnlineHttp {

    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36"

    fun get(
        url: String,
        timeoutMs: Int = 10_000,
        headers: Map<String, String> = emptyMap()
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", USER_AGENT)
            }
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
