package com.fangcun.music.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fangcun.music.R
import com.fangcun.music.data.MusicRepository
import com.fangcun.music.data.TrashManager
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaylistManager

/**
 * 主界面：展示本地歌曲列表，并提供进入播放页与设置页的入口。
 * 负责：运行时权限申请 → 扫描本地音乐 → 填充列表 → 点击歌曲开始播放。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_PERMISSION = 1001

        /** 回收站写权限单独补求的请求码（与读权限合并申请的 REQ_PERMISSION 区分） */
        private const val REQ_WRITE = 1002

        /** 根据系统版本返回所需的读音频权限 */
        private val audioPermission: String
            get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO          // Android 13+
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE     // Android 12 及以下（含 DW99 的 8.1）
            }
    }

    private lateinit var repository: MusicRepository
    private lateinit var recyclerView: RecyclerView
    private lateinit var textEmpty: View
    private lateinit var btnOpenPlayer: Button
    private lateinit var btnSettings: ImageButton
    private lateinit var adapter: SongAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 按全局风格套用整套风格主题（MD3 / MIMUX），必须在 setContentView 之前
        ThemeManager.applyTheme(this)
        setContentView(R.layout.activity_main)

        repository = MusicRepository(this)
        recyclerView = findViewById(R.id.recycler_songs)
        textEmpty = findViewById(R.id.text_empty)
        btnOpenPlayer = findViewById(R.id.btn_open_player)
        btnSettings = findViewById(R.id.btn_settings)

        // 列表点击：设置播放列表并通过服务开始播放，然后进入播放界面
        adapter = SongAdapter(
            onItemClick = { position, _ ->
                PlaylistManager.set(lastScannedSongs, position)
                MusicService.send(this, MusicService.ACTION_PLAY)
                startActivity(Intent(this, PlayerActivity::class.java))
            },
            onItemLongClick = { position, song -> confirmDelete(position, song) }
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        btnOpenPlayer.setOnClickListener {
            startActivity(Intent(this, PlayerActivity::class.java))
        }

        // 圆形设置钮：进入设置页（关于 + 致谢 + 使用指南 + 回收站）
        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        initGuide()
        // 降级绑定：读权限授予即可进列表正常播放；写权限缺失只在回收站操作前单独补求
        if (hasReadPermission()) loadSongs() else requestPermission()
    }

    /** 首次使用 / 未完成激活向导时，直接拉起向导（设置页也可手动重看） */
    private fun initGuide() {
        if (!ThemeManager.isGuideDone(this)) {
            startActivity(Intent(this, GuideActivity::class.java))
        }
    }

    /** 暂存待删除歌曲：写权限单独补求授权后继续原操作 */
    private var pendingDelete: Pair<Int, Song>? = null

    /** 长按歌曲：API ≤32 缺写权限时先软提示并单独补求（回收站删除要写共享存储），授权后再弹确认框 */
    private fun confirmDelete(position: Int, song: Song) {
        if (!hasWritePermission()) {
            pendingDelete = position to song
            Toast.makeText(this, R.string.trash_needs_write, Toast.LENGTH_LONG).show()
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_WRITE
            )
            return
        }
        showDeleteConfirm(position, song)
    }

    /** 写权限就绪：确认后删除到回收站 */
    private fun showDeleteConfirm(position: Int, song: Song) {
        val title = song.title.ifEmpty { getString(R.string.unknown_title) }
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_confirm_title)
            .setMessage(getString(R.string.delete_confirm_body, title))
            .setPositiveButton(R.string.menu_delete) { _, _ ->
                // 正在播放这首时先停掉服务，避免播放已移走的文件
                if (PlaylistManager.current?.data == song.data) {
                    MusicService.send(this, MusicService.ACTION_STOP)
                }
                val ok = TrashManager.moveToTrash(this, song)
                Toast.makeText(
                    this,
                    if (ok) R.string.delete_done else R.string.delete_failed,
                    Toast.LENGTH_SHORT
                ).show()
                if (ok) loadSongs()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 缓存最近一次扫描结果，供点击回调设置播放列表 */
    private var lastScannedSongs: List<com.fangcun.music.model.Song> = emptyList()

    /** 读音频权限：进入列表与播放的基本门槛（降级绑定——读权限授予即可扫描、列表与播放） */
    private fun hasReadPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, audioPermission) == PackageManager.PERMISSION_GRANTED

    /** 写权限：仅回收站对共享存储做移动/删除时需要（API ≤32）。
     *  从未声明写权限的旧版本升级上来时，读权限可能已授予而写权限是新增危险权限，
     *  系统不会自动授予——缺它只影响回收站的删除/恢复，由操作前单独补求，不绑架基本播放 */
    private fun hasWritePermission(): Boolean =
        Build.VERSION.SDK_INT > Build.VERSION_CODES.S_V2 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED

    /** 申请读音频权限（API ≤32 时与 WRITE_EXTERNAL_STORAGE 合并为同一数组申请，全新安装一次拿齐；
     *  升级安装若只授权读权限，基本播放不受影响，写权限由回收站操作前单独补求） */
    private fun requestPermission() {
        val permissions = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            // Android 12L 及以下（含 DW99 的 8.1）：读 + 写一起申请
            arrayOf(audioPermission, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            // Android 13+：细粒度音频读权限（回收站目录为应用私有，无需写权限）
            arrayOf(audioPermission)
        }
        // ActivityCompat 版本兼容 minSdk 21（Activity.requestPermissions 为 API 23+ 方法）
        ActivityCompat.requestPermissions(this, permissions, REQ_PERMISSION)
    }

    /** 扫描并展示歌曲列表 */
    private fun loadSongs() {
        lastScannedSongs = repository.scanSongs()
        adapter.submit(lastScannedSongs)
        val empty = lastScannedSongs.isEmpty()
        textEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        recyclerView.visibility = if (empty) RecyclerView.GONE else RecyclerView.VISIBLE
        if (empty) {
            Toast.makeText(this, R.string.no_songs, Toast.LENGTH_SHORT).show()
        }
    }

    /** 权限申请结果回调 */
    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSION) {
            // 降级绑定：读权限授予即进列表正常播放，写权限没给也不拦
            // （grantResults.all 会把基本播放绑架在写权限上；删除失败在回收站操作前单独补求）
            if (hasReadPermission()) {
                loadSongs()
            } else {
                Toast.makeText(this, R.string.permission_required, Toast.LENGTH_LONG).show()
                textEmpty.visibility = View.VISIBLE
                recyclerView.visibility = RecyclerView.GONE
            }
        } else if (requestCode == REQ_WRITE) {
            val pending = pendingDelete
            pendingDelete = null
            if (pending != null) {
                if (hasWritePermission()) showDeleteConfirm(pending.first, pending.second)
                else Toast.makeText(this, R.string.trash_needs_write, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** 从播放界面返回后重新扫描（用户可能新增了音乐文件；只看读权限，写权限缺失不影响列表） */
    override fun onResume() {
        super.onResume()
        if (hasReadPermission()) loadSongs()
    }
}
