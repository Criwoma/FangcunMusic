package com.fangcun.music.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.data.TrashManager
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.TrashScreen

/**
 * 回收站（0.10.3 改为 Compose + MIMUX 官方控件）。
 *
 * 修复的真实问题：原页面是 WMD3 时代的 View 布局，自身没有 Activity 主题，
 * 继承应用级主题 → 进入瞬间窗口底是深色，用户看到「黑屏一下」；
 * 而且整页仍是老旧的 WMD3 观感，与已重做的其他页面割裂。
 *
 * 现在：整页 MIMUX 浅色底（无黑屏），行控件用官方 SuperArrow。
 * 权限逻辑保持不变：恢复需要写共享存储（API ≤32），永久删除只动应用私有目录。
 */
class TrashActivity : AppCompatActivity() {

    companion object {
        private const val REQ_WRITE = 2001
    }

    /** 待恢复条目：写权限补求后继续 */
    private var pendingRestore: TrashManager.TrashItem? = null

    /** 回收站列表版本号：变更后自增以触发 Compose 刷新 */
    private val listVersion = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MimuTheme.Wrap {
                val version = listVersion.value
                // 每次版本变化重新读列表（条目少，直接同步读取代价可忽略）
                val items = remember(version) { TrashManager.list(this) }

                TrashScreen(
                    items = items,
                    onBack = { finish() },
                    onRestore = { item -> confirmRestore(item) },
                    onDeleteForever = { item -> confirmDeleteForever(item) }
                )
            }
        }
    }

    private fun hasWritePermission(): Boolean =
        Build.VERSION.SDK_INT > Build.VERSION_CODES.S_V2 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /** 恢复：API ≤32 缺写权限时先软提示并单独补求 */
    private fun confirmRestore(item: TrashManager.TrashItem) {
        if (!hasWritePermission()) {
            pendingRestore = item
            Toast.makeText(this, R.string.trash_needs_write, Toast.LENGTH_LONG).show()
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_WRITE
            )
            return
        }
        showRestoreConfirm(item)
    }

    private fun showRestoreConfirm(item: TrashManager.TrashItem) {
        val title = item.title.ifEmpty { getString(R.string.unknown_title) }
        AlertDialog.Builder(mimuxDialogContext())
            .setTitle(R.string.trash_restore)
            .setMessage(title)
            .setPositiveButton(R.string.trash_restore) { _, _ ->
                val ok = TrashManager.restore(this, item)
                Toast.makeText(
                    this,
                    if (ok) R.string.trash_restored else R.string.trash_restore_failed,
                    Toast.LENGTH_SHORT
                ).show()
                listVersion.value++
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDeleteForever(item: TrashManager.TrashItem) {
        val title = item.title.ifEmpty { getString(R.string.unknown_title) }
        AlertDialog.Builder(mimuxDialogContext())
            .setTitle(R.string.trash_delete_forever)
            .setMessage(getString(R.string.trash_delete_forever_confirm) + "\n\n" + title)
            .setPositiveButton(R.string.trash_delete_forever) { _, _ ->
                val ok = TrashManager.deleteForever(this, item)
                Toast.makeText(
                    this,
                    if (ok) R.string.trash_deleted else R.string.trash_delete_failed,
                    Toast.LENGTH_SHORT
                ).show()
                listVersion.value++
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_WRITE) {
            val pending = pendingRestore
            pendingRestore = null
            if (pending != null && hasWritePermission()) showRestoreConfirm(pending)
        }
    }

    /** 对话框统一 MIMUX 浅色（AlertDialog 是独立窗口，不继承 Compose 主题）。
     *  注意：这里必须用**完整**的对话框主题，不能把 ThemeOverlay 当基础主题 ——
     *  overlay 缺少 alertDialogStyle / 按钮色属性，show() 时 inflate 按钮会崩
     *  （2026-11-29 真机崩溃，与检查更新对话框同一根因，见 0.10.5 修复）。 */
    private fun mimuxDialogContext(): android.content.Context =
        android.view.ContextThemeWrapper(this, R.style.Theme_WatchMusic_Mimux_AlertDialog)
}
