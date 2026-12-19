package com.fangcun.music.data.online

import android.content.Context
import android.os.Handler
import android.os.Looper
import dalvik.system.DexClassLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 在线听歌扩展的运行时（0.11.0）。
 *
 * 与 0.10.x 的「假下载」区别：
 * - 0.10.x 只是去 CDN 取一份 JSON，音源代码其实一直在 APK 里；
 * - 0.11.0 把音源实现整体移到独立 dex，主程序只保留本类：
 *   真实 HTTP 下载 → 体积/魔数/sha256 校验 → DexClassLoader 加载 → 反射实例化。
 *
 * 设计取舍：
 * - dex 按版本放在 filesDir/online_ext/vN/ 下：同一路径被 DexClassLoader 加载过之后
 *   系统会缓存该 dex，覆盖同名文件可能导致新旧代码混用，换目录最稳；
 * - 下载先写 .part，全部校验通过才 rename，失败一律删干净，不留半成品；
 * - 所有回调都切回主线程，UI 侧不需要自己 post。
 */
object OnlineRuntime {

    /** 扩展根目录（应用私有），卸载时整目录删除 */
    const val EXT_DIR = "online_ext"
    const val DEX_NAME = "online-ext.dex"

    /** 扩展入口类，manifest 未指定时使用 */
    const val DEFAULT_ENTRY = "com.fangcun.music.onlineext.OnlineBridgeImpl"

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_VERSION = "online_ext_version"
    private const val KEY_ENTRY = "online_ext_entry"
    private const val KEY_PROVIDERS = "online_ext_providers"
    private const val KEY_LEGACY_ENABLED = "online_enabled"

    /** 扩展清单位于仓库 docs/extensions/online.json，用 jsDelivr 镜像保证国内可访问 */
    private const val MANIFEST_URL =
        "https://cdn.jsdelivr.net/gh/Criwoma/FangcunMusic@main/docs/extensions/online.json"

    private const val TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    /** dex 体积下限/上限：正常扩展约 20–80KB，超出范围直接判为异常 */
    private const val MIN_DEX_BYTES = 4L * 1024
    private const val MAX_DEX_BYTES = 5L * 1024 * 1024

    /** 远程清单里的扩展描述 */
    data class Remote(
        val version: Int,
        val url: String,
        val sha256: String,
        val size: Long,
        val entry: String,
        val providers: List<OnlineProviderInfo>,
        val notes: String = ""
    )

    /** 本地安装状态 */
    data class Status(val installed: Boolean, val version: Int, val size: Long) {
        companion object {
            val NONE = Status(false, 0, 0L)
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val installing = AtomicBoolean(false)

    @Volatile
    private var cachedBridge: OnlineBridge? = null

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun dexDir(context: Context, version: Int) =
        File(context.filesDir, "$EXT_DIR/v$version")

    private fun dexFile(context: Context): File =
        File(dexDir(context, prefs(context).getInt(KEY_VERSION, 0)), DEX_NAME)

    /** 扩展是否已真实下载并加载成功过 */
    fun status(context: Context): Status {
        val version = prefs(context).getInt(KEY_VERSION, 0)
        if (version <= 0) return Status.NONE
        val dex = dexFile(context)
        if (!dex.isFile || dex.length() < MIN_DEX_BYTES) return Status.NONE
        return Status(true, version, dex.length())
    }

    fun isInstalled(context: Context): Boolean = status(context).installed

    /** 已安装扩展的音源列表；不加载 dex，直接读安装时缓存下来的 JSON */
    fun providers(context: Context): List<OnlineProviderInfo> {
        val raw = prefs(context).getString(KEY_PROVIDERS, null)
        val cached = decodeProviders(raw)
        if (cached.isNotEmpty()) return cached
        return bridge(context)?.providers().orEmpty()
    }

    /**
     * 取扩展实例（懒加载 + 单例缓存）。
     * 任何加载失败都返回 null，UI 按「未安装」处理并提示重新下载。
     */
    fun bridge(context: Context): OnlineBridge? {
        cachedBridge?.let { return it }
        if (!status(context).installed) return null
        synchronized(this) {
            cachedBridge?.let { return it }
            val loaded = try {
                load(context.applicationContext)
            } catch (e: Exception) {
                null
            } ?: return null
            cachedBridge = loaded
            return loaded
        }
    }

    private fun load(context: Context): OnlineBridge {
        val entry = prefs(context).getString(KEY_ENTRY, DEFAULT_ENTRY) ?: DEFAULT_ENTRY
        return loadDex(context, dexFile(context), entry)
    }

    /**
     * 从指定 dex 加载入口类。
     *
     * parent 用主程序 ClassLoader：扩展实现的 OnlineBridge / OnlineTrack 都由宿主提供。
     * 故意与 prefs 解耦：安装新版本时先用临时文件验证能加载，再写 prefs，
     * 加载失败时旧版本的状态不会被破坏。
     */
    private fun loadDex(context: Context, dex: File, entry: String): OnlineBridge {
        val optimized = File(context.codeCacheDir, EXT_DIR).apply { mkdirs() }
        val loader = DexClassLoader(
            dex.absolutePath,
            optimized.absolutePath,
            null,
            context.classLoader
        )
        val clazz = Class.forName(entry, true, loader)
        return clazz.getDeclaredConstructor().newInstance() as OnlineBridge
    }

    /** 拉取扩展清单（主线程回调）；网络失败或清单里没有 extension 字段都返回 null */
    fun fetchRemote(callback: (Remote?) -> Unit) {
        executor.execute {
            val remote = try {
                val body = httpGet(MANIFEST_URL)
                if (body == null) null else parseRemote(body)
            } catch (e: Exception) {
                null
            }
            mainHandler.post { callback(remote) }
        }
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "FangcunMusic/OnlineRuntime")
            }
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseRemote(json: String): Remote? {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return null
        }
        val ext = root.optJSONObject("extension") ?: return null
        val url = ext.optString("url").trim()
        if (url.isEmpty()) return null
        return Remote(
            version = ext.optInt("version", 1).coerceAtLeast(1),
            url = url,
            sha256 = ext.optString("sha256").trim(),
            size = ext.optLong("size", 0L),
            entry = ext.optString("entry").trim().ifBlank { DEFAULT_ENTRY },
            providers = parseProviders(root.optJSONArray("providers")),
            notes = ext.optString("notes").trim()
        )
    }

    private fun parseProviders(array: JSONArray?): List<OnlineProviderInfo> {
        if (array == null) return emptyList()
        val out = ArrayList<OnlineProviderInfo>(array.length())
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isEmpty()) continue
            out.add(
                OnlineProviderInfo(
                    id = id,
                    name = o.optString("name").trim().ifBlank { id },
                    desc = o.optString("desc").trim(),
                    license = o.optString("license").trim()
                )
            )
        }
        return out
    }

    /**
     * 真实下载并安装扩展。
     *
     * @param onProgress 0f..1f，主线程回调
     * @param onDone 成功 / 失败原因，主线程回调；失败时本地不会留下任何残余文件
     */
    fun install(
        context: Context,
        remote: Remote,
        onProgress: (Float) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {
        if (!installing.compareAndSet(false, true)) return
        executor.execute {
            var ok = false
            var message = ""
            val dir = dexDir(context, remote.version).apply { mkdirs() }
            val part = File(dir, "$DEX_NAME.part")
            try {
                val bytes = download(remote.url, part, remote.size, onProgress)
                validate(part, bytes, remote.sha256)
                val target = File(dir, DEX_NAME)
                if (target.exists() && !target.delete()) throw IOException("无法覆盖旧扩展")
                if (!part.renameTo(target)) throw IOException("扩展写入失败")
                // 先用新文件实例化，能加载才写 prefs：失败时旧版本仍可用
                val loaded = loadDex(context, target, remote.entry)
                prefs(context).edit()
                    .putInt(KEY_VERSION, remote.version)
                    .putString(KEY_ENTRY, remote.entry)
                    .putString(KEY_PROVIDERS, encodeProviders(remote.providers))
                    .remove(KEY_LEGACY_ENABLED)
                    .apply()
                cachedBridge = loaded
                cleanupOldVersions(context, remote.version)
                ok = true
            } catch (e: Exception) {
                message = e.message ?: "扩展下载失败"
                part.delete()
                // 只清理本次版本目录，旧版本（若已安装）保持原样
                File(dir, DEX_NAME).delete()
                if (dir.listFiles()?.isEmpty() == true) dir.delete()
            } finally {
                installing.set(false)
            }
            mainHandler.post { onDone(ok, message) }
        }
    }

    private fun download(
        url: String,
        part: File,
        expectedSize: Long,
        onProgress: (Float) -> Unit
    ): Long {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "FangcunMusic/OnlineRuntime")
            }
            val code = conn.responseCode
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            val total = conn.getHeaderField("Content-Length")?.toLongOrNull()
                ?.takeIf { it > 0 }
                ?: expectedSize
            var read = 0L
            var lastPercent = -1
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue
                        output.write(buffer, 0, n)
                        read += n
                        if (read > MAX_DEX_BYTES) throw IOException("扩展体积超出预期")
                        if (total > 0) {
                            val percent = (read * 100 / total).toInt().coerceIn(0, 99)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                mainHandler.post { onProgress(percent / 100f) }
                            }
                        }
                    }
                }
            }
            mainHandler.post { onProgress(1f) }
            return read
        } finally {
            conn?.disconnect()
        }
    }

    private fun validate(file: File, bytes: Long, sha256: String) {
        if (bytes < MIN_DEX_BYTES) throw IOException("扩展文件不完整（$bytes B）")
        if (sha256.isNotBlank() && !sha256.equals(sha256Of(file), ignoreCase = true)) {
            throw IOException("扩展校验失败，请重试")
        }
        val head = ByteArray(4)
        FileInputStream(file).use { it.read(head) }
        if (String(head, Charsets.US_ASCII) != "dex\n") {
            throw IOException("扩展格式无效")
        }
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun cleanupOldVersions(context: Context, keepVersion: Int) {
        val root = File(context.filesDir, EXT_DIR)
        root.listFiles()?.forEach { child ->
            if (child.name != "v$keepVersion") child.deleteRecursively()
        }
    }

    /** 卸载扩展：删目录 + 清偏好，在线听歌立即回到「未下载」状态 */
    fun uninstall(context: Context) {
        cachedBridge = null
        File(context.filesDir, EXT_DIR).deleteRecursively()
        clearPrefs(context)
    }

    private fun clearPrefs(context: Context) {
        prefs(context).edit()
            .remove(KEY_VERSION)
            .remove(KEY_ENTRY)
            .remove(KEY_PROVIDERS)
            .remove(KEY_LEGACY_ENABLED)
            .apply()
    }

    private fun encodeProviders(list: List<OnlineProviderInfo>): String {
        val array = JSONArray()
        for (p in list) {
            array.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("desc", p.desc)
                    .put("license", p.license)
            )
        }
        return array.toString()
    }

    private fun decodeProviders(raw: String?): List<OnlineProviderInfo> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<OnlineProviderInfo>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isEmpty()) continue
                out.add(
                    OnlineProviderInfo(
                        id = id,
                        name = o.optString("name").trim().ifBlank { id },
                        desc = o.optString("desc").trim(),
                        license = o.optString("license").trim()
                    )
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }
}
