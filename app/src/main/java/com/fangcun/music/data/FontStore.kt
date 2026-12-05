package com.fangcun.music.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * 应用内自定义字体（0.10.6 新增）。
 *
 * 为什么需要：MIMU UI 自带的 sans-serif 在方屏上只有 400 一档，用户希望换成
 * 更有性格的字体（得意黑 / 霞鹜新晰黑 / Space Grotesk）。系统层面改字体需要 root，
 * 因此这里做「应用内字体」：字体文件放 filesDir/fonts/，Compose 侧用
 * `FontFamily(Font(file))` 单独渲染文本，不改系统设置、也不需要额外权限。
 *
 * ★ 线程约束（全部 IO 在后台）：
 *   - 导入（content:// → 私有目录）、下载（HttpURLConnection）、扫描/删除字体目录
 *     都跑在本对象的线程池里；结果统一切回主线程回调。
 *   - 只有「读 SharedPreferences 里的一行路径 + File.isFile」这种微操作留在调用线程，
 *     真正的字体解码由 Compose 自己的字体加载线程完成，不在主线程读几 MB 文件。
 *
 * ★ 文件命名：下载的字体固定用 [FontItem.fileName]（便于和内置列表对应）；
 *   导入的字体沿用原文件名（去掉非法字符），重名时追加 _2/_3，绝不覆盖。
 *
 * ★ 校验：写盘后先看文件头魔数（TTF/OTF/TTC），再 `Typeface.createFromFile`
 *   试解析；任一步失败就删掉半成品并回失败，避免留下坏文件让下次启动崩。
 */
object FontStore {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_SELECTED_ID = "font_selected_id"
    private const val KEY_SELECTED_PATH = "font_selected_path"
    private const val KEY_SELECTED_NAME = "font_selected_name"

    /** 字体目录名（filesDir/fonts） */
    private const val FONT_DIR = "fonts"

    /** 下载/导入时的临时后缀：写完校验通过才改名，中途失败不会污染正式文件 */
    private const val TMP_SUFFIX = ".part"

    private const val BUFFER_SIZE = 64 * 1024
    private const val USER_AGENT = "FangcunMusic-FontDownload"

    /**
     * 字体版本号：每次切换/清除选中字体自增。
     * MimuTheme 在 Composition 里读它，版本一变就重建 FontFamily —— 这样在字体页
     * 点「应用」后，回到播放页/列表页已经立即是新字体，不必真正重启 Activity。
     */
    val fontVersion = mutableStateOf(0)

    private val io = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())

    // ── 内置可下载字体 ────────────────────────────────────────────────────────

    /**
     * 一套可下载字体。
     *
     * @param id        稳定标识（偏好里存它，改名字不影响已选状态）
     * @param name      展示名
     * @param author    作者/项目（界面上必须显示）
     * @param license   许可证（界面上必须显示）
     * @param url       下载直链（GitHub raw / release）
     * @param fileName  落到 filesDir/fonts 下的文件名
     * @param sizeBytes 预估大小（用于界面展示，真实大小以 Content-Length 为准）
     */
    data class FontItem(
        val id: String,
        val name: String,
        val author: String,
        val license: String,
        val url: String,
        val fileName: String,
        val sizeBytes: Long
    )

    /**
     * 只收 OFL / 可自用授权的字体，且都是「单个 .ttf 直链」——
     * 不做 zip 解包：手表上内存紧张，能少一层就少一层。
     *
     * 0.10.8 修复：原来三套都直连 raw.githubusercontent.com / GitHub Release。
     * 目标设备在国内网络下会拿到被运营商/代理替换的 HTML（进度能到 100%，
     * 但文件头不是字体，界面报「下载内容不是字体」）。全部改走 jsDelivr CDN，
     * 它在国内有节点，且分别镜像 GitHub 仓库与 npm 包：
     * - 得意黑：deepin 社区镜像仓库（OFL-1.1），jsDelivr gh 路径；
     * - 霞鹜新晰黑：npm 包 @fontpkg/lxgw-neo-xi-hei 内的完整 ttf（OFL-1.1）；
     * - Space Grotesk：Google Fonts 官方仓库的 ofl 目录。
     */
    val DOWNLOADABLE: List<FontItem> = listOf(
        FontItem(
            id = "smiley_sans",
            name = "得意黑 Smiley Sans",
            author = "atelier-anchor · 得意黑项目组",
            license = "SIL Open Font License 1.1",
            url = "https://cdn.jsdelivr.net/gh/deepin-community/fonts-smiley-sans@master/SmileySans-Oblique.ttf",
            fileName = "SmileySans-Oblique.ttf",
            sizeBytes = 2_629_764L
        ),
        FontItem(
            id = "lxgw_neo_xihei",
            name = "霞鹜新晰黑 LXGW Neo XiHei",
            author = "lxgw（霞鹜）",
            license = "SIL Open Font License 1.1",
            url = "https://cdn.jsdelivr.net/npm/@fontpkg/lxgw-neo-xi-hei@1.110.0/LXGWNeoXiHei.ttf",
            fileName = "LXGWNeoXiHei.ttf",
            sizeBytes = 5_470_824L
        ),
        FontItem(
            id = "space_grotesk",
            name = "Space Grotesk",
            author = "Florian Karsten",
            license = "SIL Open Font License 1.1",
            url = "https://cdn.jsdelivr.net/gh/google/fonts@main/ofl/spacegrotesk/SpaceGrotesk%5Bwght%5D.ttf",
            fileName = "SpaceGrotesk.ttf",
            sizeBytes = 136_676L
        )
    )

    // ── 本机字体（已下载 / 已导入）────────────────────────────────────────────

    /**
     * 一个已经落在 filesDir/fonts 里的字体。
     *
     * @param builtinId 非空表示这是内置列表下载下来的（界面上可以合并展示）
     */
    data class LocalFont(
        val file: File,
        val displayName: String,
        val builtinId: String? = null
    )

    /** 下载进度 / 失败信息：进度 -1 表示服务器没给 Content-Length（不确定进度） */
    data class DownloadState(
        val progress: Int = 0,
        val error: String? = null
    ) {
        val running: Boolean get() = error == null
    }

    sealed class ImportResult {
        data class Success(val file: File) : ImportResult()
        data class Failure(val reason: String) : ImportResult()
    }

    sealed class DownloadResult {
        data class Success(val file: File) : DownloadResult()
        object Cancelled : DownloadResult()
        data class Failure(val reason: String) : DownloadResult()
    }

    /** 可取消的下载句柄：持有 connection 引用，cancel() 时直接 disconnect 打断阻塞读 */
    class DownloadTask internal constructor(
        private val connection: AtomicReference<HttpURLConnection?>
    ) {
        @Volatile
        private var cancelled = false

        val isCancelled: Boolean get() = cancelled

        fun cancel() {
            cancelled = true
            // disconnect 会让正在 read() 的线程抛 IOException，从而实现「立即取消」
            runCatching { connection.get()?.disconnect() }
        }
    }

    // ── 选中字体 ──────────────────────────────────────────────────────────────

    /**
     * 当前选中的字体文件；没选、文件被删、长度异常都返回 null（调用方回落到系统字体）。
     * 注意：它只做一次 stat，不读文件内容。
     */
    fun selectedFont(context: Context): File? {
        val path = prefs(context).getString(KEY_SELECTED_PATH, null) ?: return null
        val file = File(path)
        return if (file.isFile && file.length() > 0L) file else null
    }

    fun selectedId(context: Context): String? =
        prefs(context).getString(KEY_SELECTED_ID, null)

    /** 界面上「当前使用：xxx」用的名字；没选返回 null */
    fun selectedName(context: Context): String? =
        prefs(context).getString(KEY_SELECTED_NAME, null)

    fun setSelected(context: Context, id: String, file: File, displayName: String) {
        prefs(context).edit()
            .putString(KEY_SELECTED_ID, id)
            .putString(KEY_SELECTED_PATH, file.absolutePath)
            .putString(KEY_SELECTED_NAME, displayName)
            .apply()
        fontVersion.value = fontVersion.value + 1
    }

    /** 路径版重载：调用方只有路径（例如从别处恢复选择）时用 */
    fun setSelected(context: Context, id: String, path: String, displayName: String) {
        setSelected(context, id, File(path), displayName)
    }

    /** 恢复系统字体（清偏好 + 丢掉缓存的 FontFamily） */
    fun clearSelection(context: Context) {
        prefs(context).edit()
            .remove(KEY_SELECTED_ID)
            .remove(KEY_SELECTED_PATH)
            .remove(KEY_SELECTED_NAME)
            .apply()
        cachedPath = null
        cachedFamily = null
        fontVersion.value = fontVersion.value + 1
    }

    // ── FontFamily（Compose 侧）───────────────────────────────────────────────

    @Volatile
    private var cachedPath: String? = null

    @Volatile
    private var cachedFamily: FontFamily? = null

    /**
     * 用当前选中字体构建 Compose FontFamily；没有可用字体返回 null。
     *
     * 为什么带缓存：Compose 要求 FontFamily 实例稳定，每次重组都 new 一个会让
     * 文本测量缓存全部失效；而且 `Font(file)` 是惰性解码，重复构建虽不读盘，
     * 仍会制造垃圾对象。这里按绝对路径做一把缓存，路径不变直接复用。
     */
    fun composeFontFamily(context: Context): FontFamily? {
        val path = prefs(context).getString(KEY_SELECTED_PATH, null)
        if (path.isNullOrEmpty()) {
            cachedPath = null
            cachedFamily = null
            return null
        }
        if (path == cachedPath) {
            cachedFamily?.let { return it }
        }
        val file = File(path)
        if (!file.isFile || file.length() <= 0L) return null
        return try {
            // 注意：Font(file) 只是登记来源，真正的 Typeface 由 Compose 在后台加载
            val family = FontFamily(listOf(Font(file)))
            cachedPath = path
            cachedFamily = family
            family
        } catch (e: Exception) {
            // 文件损坏/被外部删除：当作没有自定义字体，不让整页崩
            cachedPath = null
            cachedFamily = null
            null
        }
    }

    // ── 导入 ──────────────────────────────────────────────────────────────────

    /**
     * 把 content:// 拷进 filesDir/fonts 并校验，回调在主线程。
     * 只接受 .ttf / .otf：mime 是「任意类型」选择器，文件管理器给的类型经常不可靠，
     * 所以以「扩展名优先、mime 兜底」判断。
     */
    fun importFromUri(context: Context, uri: Uri, callback: (ImportResult) -> Unit) {
        val appContext = context.applicationContext
        io.execute {
            val result = try {
                copyInto(appContext, uri)
            } catch (t: Throwable) {
                ImportResult.Failure(t.message ?: t.javaClass.simpleName)
            }
            main.post { callback(result) }
        }
    }

    private fun copyInto(context: Context, uri: Uri): ImportResult {
        val displayName = queryDisplayName(context, uri)
        val ext = extensionOf(displayName)
            ?: extensionFromMime(context.contentResolver.getType(uri))
            ?: return ImportResult.Failure("仅支持 .ttf 或 .otf")

        val dir = ensureDir(context)
        val target = uniqueFile(dir, sanitizeBaseName(displayName), ext)
        val tmp = File(dir, target.name + TMP_SUFFIX)

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return ImportResult.Failure("无法读取所选文件")
            input.use { ins ->
                FileOutputStream(tmp).use { out ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var read = ins.read(buffer)
                    while (read >= 0) {
                        if (read > 0) out.write(buffer, 0, read)
                        read = ins.read(buffer)
                    }
                    out.flush()
                }
            }
        } catch (e: Exception) {
            tmp.delete()
            return ImportResult.Failure(e.message ?: "读取失败")
        }

        if (tmp.length() <= 0L) {
            tmp.delete()
            return ImportResult.Failure("文件为空")
        }
        if (!looksLikeFont(tmp)) {
            tmp.delete()
            return ImportResult.Failure("不是有效的字体文件")
        }
        if (!tmp.renameTo(target)) {
            tmp.delete()
            return ImportResult.Failure("写入失败")
        }
        return validate(target)
    }

    /** 校验：Typeface 能解析才算成功，否则删掉文件避免下次启动时反复报错 */
    private fun validate(file: File): ImportResult = try {
        Typeface.createFromFile(file)
        ImportResult.Success(file)
    } catch (e: Exception) {
        file.delete()
        ImportResult.Failure("字体无法解析")
    }

    // ── 下载 ──────────────────────────────────────────────────────────────────

    /**
     * 后台下载一套内置字体。
     *
     * @param onProgress 0..100；服务器不给长度时给 -1（界面画成不确定进度）
     * @param onResult   主线程回调：成功 / 取消 / 失败（失败可再次调用 download 重试）
     */
    fun download(
        context: Context,
        item: FontItem,
        onProgress: (Int) -> Unit,
        onResult: (DownloadResult) -> Unit
    ): DownloadTask {
        val appContext = context.applicationContext
        val connectionRef = AtomicReference<HttpURLConnection?>(null)
        val task = DownloadTask(connectionRef)

        io.execute {
            val result = try {
                fetch(appContext, item, task, connectionRef, onProgress)
            } catch (t: Throwable) {
                if (task.isCancelled) DownloadResult.Cancelled
                else DownloadResult.Failure(t.message ?: t.javaClass.simpleName)
            }
            main.post { onResult(result) }
        }
        return task
    }

    private fun fetch(
        context: Context,
        item: FontItem,
        task: DownloadTask,
        connectionRef: AtomicReference<HttpURLConnection?>,
        onProgress: (Int) -> Unit
    ): DownloadResult {
        val dir = ensureDir(context)
        val tmp = File(dir, item.fileName + TMP_SUFFIX)
        tmp.delete()

        val conn = (URL(item.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/octet-stream,*/*")
        }
        connectionRef.set(conn)

        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                tmp.delete()
                return DownloadResult.Failure("HTTP $code")
            }

            val total = conn.contentLength.toLong()
            var lastPercent = -1
            var written = 0L
            var indeterminateMark = 0L
            var cancelledMidway = false

            conn.inputStream.use { ins ->
                FileOutputStream(tmp).use { out ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        // 取消只置标记 + 断连接，循环在这里退出；不在 use 块里删文件
                        if (task.isCancelled) {
                            cancelledMidway = true
                            break
                        }
                        val read = ins.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        out.write(buffer, 0, read)
                        written += read

                        if (total > 0L) {
                            val percent = ((written * 100L) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                postProgress(onProgress, percent)
                            }
                        } else if (written - indeterminateMark >= 256 * 1024) {
                            // 没有 Content-Length：每 256 KB 报一次 -1，让界面画不确定进度
                            indeterminateMark = written
                            postProgress(onProgress, -1)
                        }
                    }
                    out.flush()
                }
            }

            if (cancelledMidway || task.isCancelled) {
                tmp.delete()
                return DownloadResult.Cancelled
            }
            if (!looksLikeFont(tmp)) {
                // 带上字节数，方便区分「被代理换成 HTML」和「0 字节空文件」
                val size = tmp.length()
                tmp.delete()
                return DownloadResult.Failure("下载内容不是字体（$size 字节）")
            }

            val target = File(dir, item.fileName)
            if (target.exists() && !target.delete()) {
                tmp.delete()
                return DownloadResult.Failure("无法覆盖旧文件")
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return DownloadResult.Failure("保存失败")
            }
            // 覆盖了同名旧文件：把按路径缓存的 FontFamily 丢掉，否则界面还会用旧字形
            if (cachedPath == target.absolutePath) {
                cachedPath = null
                cachedFamily = null
            }

            return when (val checked = validate(target)) {
                is ImportResult.Success -> {
                    postProgress(onProgress, 100)
                    DownloadResult.Success(target)
                }
                is ImportResult.Failure -> DownloadResult.Failure(checked.reason)
            }
        } finally {
            connectionRef.set(null)
            runCatching { conn.disconnect() }
        }
    }

    /** 进度必须回主线程：Compose 状态只能在主线程写 */
    private fun postProgress(onProgress: (Int) -> Unit, percent: Int) {
        main.post { onProgress(percent) }
    }

    // ── 本地字体列表 / 删除 ───────────────────────────────────────────────────

    /** 扫描 filesDir/fonts（后台线程），回调主线程 */
    fun listInstalled(context: Context, callback: (List<LocalFont>) -> Unit) {
        val appContext = context.applicationContext
        io.execute {
            val dir = File(appContext.filesDir, FONT_DIR)
            val files = dir.listFiles { f ->
                f.isFile && !f.name.endsWith(TMP_SUFFIX, ignoreCase = true) &&
                    isFontExtension(f.extension)
            } ?: emptyArray()

            val result = files.sortedBy { it.name.lowercase() }.map { file ->
                val builtin = DOWNLOADABLE.firstOrNull {
                    it.fileName.equals(file.name, ignoreCase = true)
                }
                LocalFont(
                    file = file,
                    displayName = builtin?.name ?: file.nameWithoutExtension,
                    builtinId = builtin?.id
                )
            }
            main.post { callback(result) }
        }
    }

    /** 删除一个本地字体（后台删文件，若删的是当前选中项则同时清选中） */
    fun delete(context: Context, font: LocalFont, callback: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        io.execute {
            val selected = prefs(appContext).getString(KEY_SELECTED_PATH, null)
            val removed = font.file.delete()
            main.post {
                // 删掉的正好是当前字体：顺手清掉偏好，界面立刻回落到系统字体
                if (removed && selected == font.file.absolutePath) clearSelection(appContext)
                callback(removed)
            }
        }
    }

    // ── 内部工具 ──────────────────────────────────────────────────────────────

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun ensureDir(context: Context): File {
        val dir = File(context.filesDir, FONT_DIR)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建字体目录")
        return dir
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else null
            }
    } catch (e: Exception) {
        null
    }

    private fun extensionOf(name: String?): String? {
        val ext = name?.substringAfterLast('.', "")?.lowercase()
        return if (ext == "ttf" || ext == "otf") ext else null
    }

    /** 文件管理器可能报 application/octet-stream；mime 只作为兜底 */
    private fun extensionFromMime(mime: String?): String? = when (mime?.lowercase()) {
        "font/ttf", "application/x-font-ttf", "application/font-sfnt" -> "ttf"
        "font/otf", "application/x-font-opentype", "application/vnd.ms-opentype" -> "otf"
        else -> null
    }

    private fun isFontExtension(ext: String?): Boolean {
        val e = ext?.lowercase() ?: return false
        return e == "ttf" || e == "otf"
    }

    private fun sanitizeBaseName(name: String?): String {
        val raw = name?.substringBeforeLast('.') ?: "font"
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_', ' ', '.')
        return cleaned.take(48).ifBlank { "font" }
    }

    private fun uniqueFile(dir: File, base: String, ext: String): File {
        var candidate = File(dir, "$base.$ext")
        var index = 2
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$index.$ext")
            index++
        }
        return candidate
    }

    /**
     * 字体文件头校验：SFNT 版本号或 TTC/OTTO/true/typ1 标签。
     * 只读 4 字节，不加载整个文件 —— 用来挡掉「用户误选了一张 jpg」这种情况。
     */
    private fun looksLikeFont(file: File): Boolean {
        if (file.length() < 12L) return false
        val head = ByteArray(4)
        try {
            FileInputStream(file).use { it.read(head) }
        } catch (e: Exception) {
            return false
        }
        val tag = String(head, Charsets.US_ASCII)
        if (tag == "OTTO" || tag == "true" || tag == "ttcf" || tag == "typ1") return true
        // TrueType 的 SFNT 版本号是大端 0x00010000，字节顺序 00 01 00 00。
        // 0.10.8 修复：这里原来写成了 00 00 01 00，导致所有 .ttf 都被判成
        // 「不是字体」——下载与导入同时失效（.otf 走 OTTO 分支所以没事）。
        return head[0].toInt() == 0x00 && head[1].toInt() == 0x01 &&
            head[2].toInt() == 0x00 && head[3].toInt() == 0x00
    }
}
