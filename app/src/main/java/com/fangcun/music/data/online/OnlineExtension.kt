package com.fangcun.music.data.online

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 在线扩展开关与清单获取（0.10.6 新增）。
 *
 * 设计要点：
 * - 开关落在与播放偏好同一个 SharedPreferences("player_prefs")，键名独立，
 *   不新增存储文件，迁移/备份行为与既有设置一致；
 * - 清单只从项目自己的 CDN（jsDelivr 镜像 GitHub 仓库）读取，不含上报请求；
 * - 网络失败一律按 false 回调，界面提示后由用户自行重试，不做隐式重试。
 */
object OnlineExtension {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_ONLINE_ENABLED = "online_enabled"

    /** 扩展清单地址（GitHub 仓库 docs/extensions/online.json 的 jsDelivr 镜像） */
    const val manifestUrl =
        "https://cdn.jsdelivr.net/gh/Criwoma/FangcunMusic@main/docs/extensions/online.json"

    /** 连接/读取超时：手表网络通常较慢，8 秒足够且不会长时间卡住界面 */
    private const val TIMEOUT_MS = 8000

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 在线电台扩展是否已启用（默认关闭） */
    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ONLINE_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONLINE_ENABLED, enabled).apply()
    }

    /**
     * 下载扩展清单（后台线程），结果在主线程回调。
     * @param callback true = HTTP 200 且拿到了非空清单；false = 网络/服务端任何失败
     */
    fun fetchManifest(callback: (Boolean) -> Unit) {
        executor.execute {
            val ok = try {
                val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("User-Agent", "FangcunMusic/0.10.8")
                }
                try {
                    if (conn.responseCode != 200) {
                        false
                    } else {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        // 只判断拿到的内容像是清单即可（正式解析由调用方按需进行）
                        body.isNotBlank() && body.contains("\"providers\"")
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                false
            }
            mainHandler.post { callback(ok) }
        }
    }
}
