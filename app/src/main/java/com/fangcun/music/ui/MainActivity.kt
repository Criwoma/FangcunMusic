package com.fangcun.music.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.fangcun.music.R
import com.fangcun.music.data.FavoriteStore
import com.fangcun.music.data.MusicRepository
import com.fangcun.music.data.TrashManager
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayerRouter
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.player.ResumeStore
import com.fangcun.music.ui.compose.LibraryScreen
import com.fangcun.music.ui.compose.MimuTheme

/**
 * 主界面「我的音乐」（0.10.3 用 MIMUX 官方控件整页重做）。
 *
 * 结构变化：原来 RecyclerView + 手写 SongAdapter + 自绘圆点，观感与 HyperOS 无关
 *（被评价为「跟 AOSP 一样简陋」）。现在宿主改为 Compose，UI 交给 [LibraryScreen]，
 * 全部使用 miuix 官方组件（SmallTopAppBar / Card / SmallTitle / IconButton）。
 *
 * 保留在 Activity 侧的系统交互：运行时权限、MediaStore 扫描、收藏读写、
 * 回收站删除、断点续播、通过 [MusicService] 指令控制播放、[PlayerRouter] 路由。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_PERMISSION = 1001
        private const val REQ_WRITE = 1002

        private val audioPermission: String
            get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
    }

    private lateinit var repository: MusicRepository

    /** 最近一次扫描结果（原始，未按收藏过滤） */
    private var allSongs: List<Song> = emptyList()

    /** 待删除歌曲：写权限补求后继续原操作 */
    private var pendingSong: Song? = null

    /**
     * 扫描结果版本号：每次 loadSongs 自增。
     * Compose 侧用 snapshotFlow 观察它来触发重组 —— 用「版本号」而不是直接持有
     * Compose 状态，是为了让扫描逻辑留在 Activity（系统交互），不与 UI 状态耦合。
     */
    private val scanVersion = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = MusicRepository(this)

        setContent {
            MimuTheme.Wrap {
                var songs by remember { mutableStateOf(allSongs) }
                var favorites by remember { mutableStateOf(FavoriteStore.all(this@MainActivity)) }
                var favoriteOnly by remember { mutableStateOf(false) }

                // 扫描版本变化 → 同步到 Compose 状态（含收藏集合，可能在别处被改动）
                val version = scanVersion.value
                LaunchedEffect(version) {
                    songs = allSongs
                    favorites = FavoriteStore.all(this@MainActivity)
                }

                // 每次回到前台刷新一次（用户可能刚在文件管理器加了歌）
                val lifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(lifecycleOwner) {
                    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        if (hasReadPermission()) loadSongs()
                    }
                }

                val shown = if (favoriteOnly) songs.filter { favorites.contains(it.data) } else songs

                LibraryScreen(
                    songs = shown,
                    favoriteIds = favorites,
                    favoriteOnly = favoriteOnly,
                    currentPath = PlaylistManager.current?.data,
                    onSongClick = { index ->
                        PlaylistManager.set(shown, index)
                        MusicService.send(this@MainActivity, MusicService.ACTION_PLAY)
                        startActivity(PlayerRouter.intent(this@MainActivity))
                    },
                    onToggleFavorite = { song ->
                        val nowFav = FavoriteStore.toggle(this@MainActivity, song.data)
                        favorites = FavoriteStore.all(this@MainActivity)
                        Toast.makeText(
                            this@MainActivity,
                            if (nowFav) "已收藏「${song.title}」" else "已取消收藏「${song.title}」",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onDelete = { song -> confirmDelete(song) },
                    onToggleFavoriteOnly = {
                        favoriteOnly = !favoriteOnly
                        if (favoriteOnly && shown.isEmpty()) {
                            Toast.makeText(this@MainActivity, "还没有收藏的歌曲", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenSettings = {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    },
                    onOpenPlayer = {
                        startActivity(PlayerRouter.intent(this@MainActivity))
                    }
                )
            }
        }

        initGuide()
        if (hasReadPermission()) loadSongs() else requestPermission()
    }

    /** 首次使用 / 未完成激活向导时拉起向导 */
    private fun initGuide() {
        if (!ThemeManager.isGuideDone(this)) {
            startActivity(Intent(this, GuideActivity::class.java))
        }
    }

    /** 右滑/长按删除：API ≤32 缺写权限时先软提示并单独补求 */
    private fun confirmDelete(song: Song) {
        if (!hasWritePermission()) {
            pendingSong = song
            Toast.makeText(this, R.string.trash_needs_write, Toast.LENGTH_LONG).show()
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_WRITE
            )
            return
        }
        showDeleteConfirm(song)
    }

    private fun showDeleteConfirm(song: Song) {
        val title = song.title.ifEmpty { getString(R.string.unknown_title) }
        val themed = android.view.ContextThemeWrapper(
            this, R.style.ThemeOverlay_WatchMusic_Mimux_Dialog
        )
        androidx.appcompat.app.AlertDialog.Builder(themed)
            .setTitle(R.string.delete_confirm_title)
            .setMessage(getString(R.string.delete_confirm_body, title))
            .setPositiveButton(R.string.menu_delete) { _, _ ->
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

    private fun hasReadPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, audioPermission) == PackageManager.PERMISSION_GRANTED

    private fun hasWritePermission(): Boolean =
        Build.VERSION.SDK_INT > Build.VERSION_CODES.S_V2 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestPermission() {
        val permissions = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            arrayOf(audioPermission, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            arrayOf(audioPermission)
        }
        ActivityCompat.requestPermissions(this, permissions, REQ_PERMISSION)
    }

    /** 扫描并把结果推给 Compose（通过 scanVersion 触发） */
    private fun loadSongs() {
        val (songs, skipped) = repository.scanSongsWithReport()
        allSongs = songs
        scanVersion.value++
        if (songs.isEmpty()) {
            Toast.makeText(this, R.string.no_songs, Toast.LENGTH_SHORT).show()
        } else if (skipped > 0) {
            Toast.makeText(this, getString(R.string.scan_skipped_missing, skipped), Toast.LENGTH_SHORT).show()
        }
        // 断点续播：仅首次（播放列表为空）时定位到上次曲目，不自动播放
        if (PlaylistManager.songs.isEmpty()) {
            val idx = ResumeStore.restoreInto(this, songs)
            if (idx >= 0) {
                scanVersion.value++
                Toast.makeText(this, R.string.resume_last_done, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSION) {
            if (hasReadPermission()) loadSongs()
            else Toast.makeText(this, R.string.permission_required, Toast.LENGTH_LONG).show()
        } else if (requestCode == REQ_WRITE) {
            val pending = pendingSong
            pendingSong = null
            if (pending != null) {
                if (hasWritePermission()) showDeleteConfirm(pending)
                else Toast.makeText(this, R.string.trash_needs_write, Toast.LENGTH_LONG).show()
            }
        }
    }
}
