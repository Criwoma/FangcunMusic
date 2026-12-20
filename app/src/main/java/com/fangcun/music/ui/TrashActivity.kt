package com.fangcun.music.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.data.TrashManager
import com.fangcun.music.ui.compose.MimuxDialog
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
    override fun finish() {
        super.finish()
        exitAnim()
    }

    companion object {
        private const val REQ_WRITE = 2001
    }

    /** 待恢复条目：写权限补求后继续 */
    private var pendingRestore: TrashManager.TrashItem? = null

    /** 回收站列表版本号：变更后自增以触发 Compose 刷新 */
    private val listVersion = mutableStateOf(0)

    /** 确认弹层（0.10.8：Compose MIMUX，不再用系统 AlertDialog） */
    private val restoreConfirm = mutableStateOf<TrashManager.TrashItem?>(null)
    private val deleteConfirm = mutableStateOf<TrashManager.TrashItem?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterAnim()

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

                restoreConfirm.value?.let { item ->
                    val title = item.title.ifEmpty { getString(R.string.unknown_title) }
                    MimuxDialog(
                        title = getString(R.string.trash_restore),
                        message = title,
                        confirmText = getString(R.string.trash_restore),
                        dismissText = getString(android.R.string.cancel),
                        onDismiss = { restoreConfirm.value = null },
                        onConfirm = {
                            restoreConfirm.value = null
                            performRestore(item)
                        }
                    )
                }

                deleteConfirm.value?.let { item ->
                    val title = item.title.ifEmpty { getString(R.string.unknown_title) }
                    MimuxDialog(
                        title = getString(R.string.trash_delete_forever),
                        message = getString(R.string.trash_delete_forever_confirm) + "\n\n" + title,
                        confirmText = getString(R.string.trash_delete_forever),
                        dismissText = getString(android.R.string.cancel),
                        onDismiss = { deleteConfirm.value = null },
                        onConfirm = {
                            deleteConfirm.value = null
                            performDeleteForever(item)
                        }
                    )
                }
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
        restoreConfirm.value = item
    }

    private fun performRestore(item: TrashManager.TrashItem) {
        val ok = TrashManager.restore(this, item)
        Toast.makeText(
            this,
            if (ok) R.string.trash_restored else R.string.trash_restore_failed,
            Toast.LENGTH_SHORT
        ).show()
        listVersion.value++
    }

    private fun confirmDeleteForever(item: TrashManager.TrashItem) {
        deleteConfirm.value = item
    }

    private fun performDeleteForever(item: TrashManager.TrashItem) {
        val ok = TrashManager.deleteForever(this, item)
        Toast.makeText(
            this,
            if (ok) R.string.trash_deleted else R.string.trash_delete_failed,
            Toast.LENGTH_SHORT
        ).show()
        listVersion.value++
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

}
