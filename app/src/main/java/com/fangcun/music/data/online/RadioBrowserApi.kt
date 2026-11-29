package com.fangcun.music.data.online

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import org.json.JSONArray

/**
 * 一个电台条目（Radio Browser 搜索结果）。
 * [url] 为可直接交给 MediaPlayer 的流地址，[favicon] 可能为空。
 */
data class Station(
    val name: String,
    val url: String,
    val favicon: String,
    val tags: String,
    val country: String
)

/**
 * Radio Browser 客户端（0.10.6 新增）。
 *
 * 使用官方公开镜像 de1.api.radio-browser.info，无需注册与 API key；
 * 只做「按名称搜索」，参数固定按点击量倒序、隐藏失效电台。
 * 所有网络请求在单线程后台执行，回调切回主线程。
 */
object RadioBrowserApi {

    private const val BASE_URL = "https://de1.api.radio-browser.info/json/stations/search"

    /** 官方建议的 UA 格式：应用名/版本 */
    private const val USER_AGENT = "FangcunMusic/0.10.5"

    /** 单次结果条数上限：方屏上滚动 40 条已足够，也减少流量与解析开销 */
    private const val LIMIT = 40

    private const val TIMEOUT_MS = 8000

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 按名称搜索电台；回调在主线程。
     * 网络/解析失败返回空列表（界面按「没有找到」处理，不弹错误打断）。
     */
    fun search(query: String, callback: (List<Station>) -> Unit) {
        executor.execute {
            val result = try {
                request(query)
            } catch (e: Exception) {
                emptyList()
            }
            mainHandler.post { callback(result) }
        }
    }

    private fun request(query: String): List<Station> {
        // 名称可能含中文/空格，必须编码后再拼进查询串
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$BASE_URL?limit=$LIMIT&hidebroken=true&order=clickcount&reverse=true&name=$encoded"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (conn.responseCode != 200) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val array = JSONArray(body)
            val stations = ArrayList<Station>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                // Android 的 optString 对显式 null 会返回字符串 "null"，这里统一清洗
                fun str(key: String): String {
                    val v = item.optString(key, "").trim()
                    return if (v == "null") "" else v
                }
                val streamUrl = str("url_resolved").ifBlank { str("url") }
                if (streamUrl.isEmpty()) continue
                val name = str("name").ifEmpty { streamUrl }
                stations.add(
                    Station(
                        name = name,
                        url = streamUrl,
                        favicon = str("favicon"),
                        tags = str("tags"),
                        country = str("country")
                    )
                )
            }
            return stations
        } finally {
            conn.disconnect()
        }
    }
}
