package com.fangcun.music.data

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 检查更新（0.10.3 新增）：对比 GitHub Releases 的最新 tag 与当前版本。
 *
 * 设计要点：
 * - **只用公开 API、不做任何上报**：本功能只「读」GitHub Releases，
 *   不发送任何设备标识、安装 ID、使用数据。开源项目里这类「偷偷上报」是
 *   最容易被质疑的地方，因此这里刻意保持单向只读。
 * - 失败静默：网络不可用、仓库无 Release、JSON 结构变化都只返回「检查失败」，
 *   不打断用户操作，也不重试轰炸。
 * - 版本比较不依赖 SemVer 库：项目版本形如 `0.10.1-beta`，
 *   这里把它切成数字段逐段比，遇到 beta/rc 等后缀视为「低于同号正式版」。
 */
object UpdateChecker {

    /** 仓库坐标（开源地址；改仓库时同步这里） */
    private const val OWNER = "Criwoma"
    private const val REPO = "FangcunMusic"
    private const val LATEST_RELEASE = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"

    private const val USER_AGENT = "FangcunMusic-UpdateCheck"

    /** 检查结果 */
    data class Result(
        val hasUpdate: Boolean,
        val currentVersion: String,
        val latestVersion: String?,
        val releaseNotes: String?,
        val downloadUrl: String?,
        val error: String? = null
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 异步检查更新；回调在主线程。
     * @param currentVersion 当前 versionName（如 `0.10.1-beta`）
     */
    fun check(currentVersion: String, callback: (Result) -> Unit) {
        executor.execute {
            val result = try {
                fetchLatest(currentVersion)
            } catch (e: Exception) {
                // 网络异常 / 解析失败：统一视为「检查失败」，不暴露内部细节
                Result(false, currentVersion, null, null, null, e.javaClass.simpleName)
            }
            mainHandler.post { callback(result) }
        }
    }

    /** 请求 GitHub Releases 最新一条并解析 */
    private fun fetchLatest(currentVersion: String): Result {
        val conn = (URL(LATEST_RELEASE).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = conn.responseCode
            if (code != 200) {
                return Result(false, currentVersion, null, null, null, "HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim().removePrefix("v")
            if (tag.isEmpty()) {
                return Result(false, currentVersion, null, null, null, "no tag")
            }
            val notes = json.optString("body").takeIf { it.isNotBlank() }
            // 优先用 Release 里的 APK 附件，没有则回落到 Release 页面
            val assets = json.optJSONArray("assets")
            var apkUrl: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url")
                        break
                    }
                }
            }
            val page = json.optString("html_url").takeIf { it.isNotBlank() }
            return Result(
                hasUpdate = compareVersion(tag, currentVersion) > 0,
                currentVersion = currentVersion,
                latestVersion = tag,
                releaseNotes = notes,
                downloadUrl = apkUrl ?: page
            )
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 版本比较：按 `.` 切段逐段比数字；`1.2.0-beta` < `1.2.0`。
     * 返回 >0 表示 a 比 b 新。
     */
    fun compareVersion(a: String, b: String): Int {
        val (aNums, aPre) = splitVersion(a)
        val (bNums, bPre) = splitVersion(b)
        val size = maxOf(aNums.size, bNums.size)
        for (i in 0 until size) {
            val x = aNums.getOrElse(i) { 0 }
            val y = bNums.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        // 数字段相同：带预发布后缀的低于正式版
        return when {
            aPre.isEmpty() && bPre.isNotEmpty() -> 1
            aPre.isNotEmpty() && bPre.isEmpty() -> -1
            aPre == bPre -> 0
            else -> if (aPre > bPre) 1 else -1
        }
    }

    /** 拆成（数字段列表，预发布后缀） */
    private fun splitVersion(v: String): Pair<List<Int>, String> {
        val cleaned = v.trim().removePrefix("v")
        val parts = cleaned.split("-", limit = 2)
        val nums = parts[0].split(".").mapNotNull { it.toIntOrNull() }
        val pre = parts.getOrElse(1) { "" }
        return nums to pre
    }
}
