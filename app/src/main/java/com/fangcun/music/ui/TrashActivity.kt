package com.fangcun.music.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fangcun.music.R
import com.fangcun.music.data.TrashManager

/**
 * 回收站页面（完全遵循 WMD3，深浅色随主题）：
 * - 列出所有被删除的音乐，可「恢复」回原位置或「永久删除」；
 * - 恢复后文件回到原路径并重新登记媒体库，主界面下次刷新即可见；
 * - 永久删除为不可恢复操作，执行前弹确认框。
 */
class TrashActivity : AppCompatActivity() {

    companion object {
        /** 回收站写权限单独补求的请求码 */
        private const val REQ_WRITE = 2001
    }

    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: View
    private lateinit var adapter: TrashAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.apply(this)
        // 按全局风格套用整套风格主题（MD3 / MIMUX）
        ThemeManager.applyTheme(this)
        setContentView(R.layout.activity_trash)

        recycler = findViewById(R.id.recycler_trash)
        emptyView = findViewById(R.id.trash_empty)
        findViewById<Button>(R.id.btn_trash_back).setOnClickListener { finish() }

        adapter = TrashAdapter(
            onRestore = { item -> confirmRestore(item) },
            onDeleteForever = { item -> confirmDeleteForever(item) }
        )
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    /** 重新读取回收站并刷新界面（含空状态切换） */
    private fun refresh() {
        val items = TrashManager.list(this)
        adapter.submit(items)
        val empty = items.isEmpty()
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        recycler.visibility = if (empty) RecyclerView.GONE else RecyclerView.VISIBLE
    }

    /** 暂存待恢复条目：写权限单独补求授权后继续原操作 */
    private var pendingRestore: TrashManager.TrashItem? = null

    /** 写权限（API ≤32）：恢复要把文件写回共享存储原路径；永久删除只动应用私有目录，无需写权限 */
    private fun hasWritePermission(): Boolean =
        Build.VERSION.SDK_INT > Build.VERSION_CODES.S_V2 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED

    /** 恢复确认：API ≤32 缺写权限时先软提示并单独补求，授权后再弹确认框 */
    private fun confirmRestore(item: TrashManager.TrashItem) {
        if (!hasWritePermission()) {
            pendingRestore = item
            Toast.makeText(this, R.string.trash_needs_write, Toast.LENGTH_LONG).show()
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_WRITE
            )
            return
        }
        showRestoreConfirm(item)
    }

    /** 写权限就绪：确认后恢复 */
    private fun showRestoreConfirm(item: TrashManager.TrashItem) {
        val title = item.title.ifEmpty { getString(R.string.unknown_title) }
        AlertDialog.Builder(this)
            .setTitle(R.string.trash_restore)
            .setMessage(title)
            .setPositiveButton(R.string.trash_restore) { _, _ ->
                val ok = TrashManager.restore(this, item)
                Toast.makeText(
                    this,
                    if (ok) R.string.trash_restored else R.string.trash_restore_failed,
                    Toast.LENGTH_SHORT
                ).show()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 写权限补求结果：授权后继续暂存的恢复操作 */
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

    /** 永久删除确认（不可恢复） */
    private fun confirmDeleteForever(item: TrashManager.TrashItem) {
        val title = item.title.ifEmpty { getString(R.string.unknown_title) }
        AlertDialog.Builder(this)
            .setTitle(R.string.trash_delete_forever)
            .setMessage(getString(R.string.trash_delete_forever_confirm) + "\n\n" + title)
            .setPositiveButton(R.string.trash_delete_forever) { _, _ ->
                val ok = TrashManager.deleteForever(this, item)
                Toast.makeText(
                    this,
                    if (ok) R.string.trash_deleted else R.string.trash_delete_failed,
                    Toast.LENGTH_SHORT
                ).show()
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
