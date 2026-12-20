package com.fangcun.music.ui

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import com.fangcun.music.R
import com.fangcun.music.data.FontStore
import com.fangcun.music.ui.compose.FontScreen
import com.fangcun.music.ui.compose.MimuxDialog
import com.fangcun.music.ui.compose.MimuTheme

/**
 * 字体页（0.10.6 新增）。
 *
 * 宿主只做三件事：
 *   1. 用系统文件选择器（OpenDocument，mime = 任意类型）拿到 content:// ——
 *      不用 READ_EXTERNAL_STORAGE，也不必申请任何新权限；
 *   2. 把「导入 / 下载 / 删除 / 应用」转交给 [FontStore]（IO 全在它的后台线程池）；
 *   3. 持有 Compose 状态并回填 [FontScreen]。
 *
 * ★ 为什么点「应用」后还提示重启页面：
 *   MimuTheme 已经监听 FontStore.fontVersion 并即时换字体，但部分页面（例如
 *   正在播放的通知栏、已经测量过的长歌词）要等下一次重组/重绘才会刷新，
 *   所以文案上依然提示「重启页面后全部生效」，避免用户以为没换成功。
 *
 * ★ 清单里需注册（本任务不允许改 AndroidManifest.xml）：
 *   <activity android:name=".ui.FontActivity" android:exported="false"
 *             android:theme="@style/Theme.WatchMusic.Mimux.Window" />
 */
class FontActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    /** 本机字体（已下载 + 已导入） */
    private val installedState = mutableStateOf<List<FontStore.LocalFont>>(emptyList())

    private val currentNameState = mutableStateOf("")
    private val currentPathState = mutableStateOf<String?>(null)
    private val importingState = mutableStateOf(false)

    /** item.id → 下载进度 / 错误 */
    private val downloadState = mutableStateOf<Map<String, FontStore.DownloadState>>(emptyMap())

    /** 正在跑的下载句柄（用于取消） */
    private val tasks = mutableMapOf<String, FontStore.DownloadTask>()

    /** 已发起但还没回调的下载 id —— 防止取消后迟到的进度把条目又画出来 */
    private val running = mutableSetOf<String>()

    /** 删除确认弹层（0.10.8：Compose MIMUX） */
    private val deleteConfirm = mutableStateOf<FontStore.LocalFont?>(null)

    private val pickFont =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) startImport(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterAnim()

        refreshCurrent()
        refreshInstalled()

        setContent {
            MimuTheme.Wrap {
                FontScreen(
                    currentName = currentNameState.value,
                    currentPath = currentPathState.value,
                    installed = installedState.value,
                    downloadables = FontStore.DOWNLOADABLE,
                    downloads = downloadState.value,
                    importing = importingState.value,
                    onBack = { finish() },
                    // */* 是因为不少文件管理器把 ttf 报成 application/octet-stream；
                    // 真正的类型校验在 FontStore 里（扩展名优先 + 文件头魔数 + Typeface 解析）
                    onImport = { pickFont.launch(arrayOf("*/*")) },
                    onApply = { applyFont(it) },
                    onDelete = { confirmDelete(it) },
                    onDownload = { startDownload(it) },
                    onCancelDownload = { tasks[it]?.cancel() },
                    onResetFont = { resetFont() }
                )

                deleteConfirm.value?.let { font ->
                    MimuxDialog(
                        title = getString(R.string.font_delete_confirm, font.displayName),
                        message = getString(R.string.font_delete_confirm_msg),
                        confirmText = getString(R.string.font_delete),
                        dismissText = getString(android.R.string.cancel),
                        onDismiss = { deleteConfirm.value = null },
                        onConfirm = {
                            deleteConfirm.value = null
                            deleteFont(font)
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        // 页面退出就放弃未完成的下载：回调里会拿本 Activity 的状态，
        // 让它继续跑只会造成无意义的后台流量与短暂泄漏
        tasks.values.forEach { it.cancel() }
        tasks.clear()
        running.clear()
        super.onDestroy()
    }

    // ── 状态刷新 ──────────────────────────────────────────────────────────────

    /** 只读偏好里的一行路径 + 一次 stat，不解码字体，可以在主线程直接做 */
    private fun refreshCurrent() {
        val file = FontStore.selectedFont(this)
        currentPathState.value = file?.absolutePath
        currentNameState.value = FontStore.selectedName(this)
            ?: file?.nameWithoutExtension
            ?: ""
    }

    private fun refreshInstalled() {
        FontStore.listInstalled(this) { list -> installedState.value = list }
    }

    // ── 应用 / 恢复默认 ────────────────────────────────────────────────────────

    private fun applyFont(font: FontStore.LocalFont) {
        // id 优先用内置 id，导入字体用文件名：两者都稳定，且不会因为改名失配
        val id = font.builtinId ?: font.file.name
        FontStore.setSelected(this, id, font.file, font.displayName)
        currentNameState.value = font.displayName
        currentPathState.value = font.file.absolutePath
        toast(getString(R.string.font_applied, font.displayName))
    }

    private fun resetFont() {
        FontStore.clearSelection(this)
        refreshCurrent()
        toast(getString(R.string.font_reset_done))
    }

    // ── 导入 ──────────────────────────────────────────────────────────────────

    private fun startImport(uri: Uri) {
        importingState.value = true
        FontStore.importFromUri(this, uri) { result ->
            importingState.value = false
            when (result) {
                is FontStore.ImportResult.Success -> {
                    toast(getString(R.string.font_import_ok, result.file.nameWithoutExtension))
                    refreshInstalled()
                }
                is FontStore.ImportResult.Failure ->
                    toast(getString(R.string.font_import_fail, result.reason))
            }
        }
    }

    // ── 下载 ──────────────────────────────────────────────────────────────────

    private fun startDownload(item: FontStore.FontItem) {
        // 同一条目只允许一个任务，重复点击直接忽略
        if (!running.add(item.id)) return
        updateDownload(item.id, FontStore.DownloadState(progress = 0))

        val task = FontStore.download(
            context = this,
            item = item,
            onProgress = { percent ->
                // 取消后迟到的进度不再回写
                if (item.id in running) {
                    updateDownload(item.id, FontStore.DownloadState(progress = percent))
                }
            },
            onResult = { result ->
                running.remove(item.id)
                tasks.remove(item.id)
                when (result) {
                    is FontStore.DownloadResult.Success -> {
                        clearDownload(item.id)
                        toast(getString(R.string.font_download_ok, item.name))
                        refreshInstalled()
                    }
                    FontStore.DownloadResult.Cancelled -> {
                        clearDownload(item.id)
                        toast(getString(R.string.font_download_cancelled))
                    }
                    is FontStore.DownloadResult.Failure -> {
                        // 保留错误状态：条目文案变成「下载失败：…」，再点一次即重试
                        updateDownload(
                            item.id,
                            FontStore.DownloadState(progress = 0, error = result.reason)
                        )
                    }
                }
            }
        )
        tasks[item.id] = task
        // 极快的失败可能在赋值前就回调完了，顺手清掉这条悬挂的句柄
        if (item.id !in running) tasks.remove(item.id)
    }

    private fun updateDownload(id: String, state: FontStore.DownloadState) {
        downloadState.value = downloadState.value.toMutableMap().apply { put(id, state) }
    }

    private fun clearDownload(id: String) {
        downloadState.value = downloadState.value.toMutableMap().apply { remove(id) }
    }

    // ── 删除 ──────────────────────────────────────────────────────────────────

    private fun confirmDelete(font: FontStore.LocalFont) {
        deleteConfirm.value = font
    }

    private fun deleteFont(font: FontStore.LocalFont) {
        // 删文件在 FontStore 的后台线程；若删的是当前字体，它会顺带清掉选中
        FontStore.delete(this, font) { ok ->
            if (ok) {
                toast(getString(R.string.font_deleted, font.displayName))
                refreshCurrent()
                refreshInstalled()
            } else {
                toast(getString(R.string.font_delete_failed))
            }
        }
    }

    // ── 杂项 ──────────────────────────────────────────────────────────────────

    private fun toast(text: String) {
        if (isFinishing || isDestroyed) return
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

}
