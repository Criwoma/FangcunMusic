package com.fangcun.music.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.DisposableEffect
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
import com.fangcun.music.player.PlaybackSnapshot
import com.fangcun.music.player.PlayerRouter
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.player.ResumeStore
import com.fangcun.music.ui.compose.LibraryScreen
import com.fangcun.music.ui.compose.MimuxDialog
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
    override fun finish() {
        super.finish()
        exitAnim()
    }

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

    /** 删除确认弹层（0.10.8：Compose MIMUX 对话框，不再用系统 AlertDialog） */
    private val deleteConfirm = mutableStateOf<Song?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterAnim()
        repository = MusicRepository(this)

        setContent {
            MimuTheme.Wrap {
                var songs by remember { mutableStateOf(allSongs) }
                var favorites by remember { mutableStateOf(FavoriteStore.all(this@MainActivity)) }
                var favoriteOnly by remember { mutableStateOf(false) }
                // 搜索查询（0.10.4）：与「只看收藏」是「与」关系
                var query by remember { mutableStateOf("") }

                // 曲库底部迷你播放条（0.10.13）：监听服务广播，拿到当前曲目与进度
                var nowPlaying by remember { mutableStateOf(MusicService.lastSnapshot) }
                DisposableEffect(Unit) {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(c: Context?, intent: Intent?) {
                            when (intent?.action) {
                                MusicService.BROADCAST_STATE -> {
                                    val song = intent.getSerializableExtra(MusicService.EXTRA_SONG) as? Song
                                    if (song != null) {
                                        nowPlaying = PlaybackSnapshot(
                                            song = song,
                                            playing = intent.getBooleanExtra(MusicService.EXTRA_PLAYING, false),
                                            position = intent.getIntExtra(MusicService.EXTRA_POSITION, 0),
                                            duration = intent.getIntExtra(MusicService.EXTRA_DURATION, 0),
                                            mode = com.fangcun.music.player.PlayMode.fromName(
                                                intent.getStringExtra(MusicService.EXTRA_MODE)
                                            ),
                                            speed = intent.getFloatExtra(MusicService.EXTRA_SPEED, 1f),
                                            sessionId = intent.getIntExtra(MusicService.EXTRA_SESSION_ID, 0),
                                            sleepMinutes = intent.getIntExtra(MusicService.EXTRA_SLEEP_MINUTES, 0),
                                            sleepRemainingMs = intent.getLongExtra(
                                                MusicService.EXTRA_SLEEP_REMAINING_MS, 0L
                                            )
                                        )
                                    }
                                }
                                MusicService.BROADCAST_GLOBAL_STOP ->
                                    nowPlaying = nowPlaying?.copy(playing = false)
                            }
                        }
                    }
                    ContextCompat.registerReceiver(
                        this@MainActivity,
                        receiver,
                        IntentFilter().apply {
                            addAction(MusicService.BROADCAST_STATE)
                            addAction(MusicService.BROADCAST_GLOBAL_STOP)
                        },
                        ContextCompat.RECEIVER_NOT_EXPORTED
                    )
                    onDispose { this@MainActivity.unregisterReceiver(receiver) }
                }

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

                val shown = buildList {
                    // 先按收藏筛选，再按查询过滤：两个条件是「与」关系，
                    // 顺序不影响结果，但先筛收藏能让搜索只在一个更小的集合里跑
                    for (s in songs) {
                        if (favoriteOnly && !favorites.contains(s.data)) continue
                        if (!matches(s, query)) continue
                        add(s)
                    }
                }

                LibraryScreen(
                    songs = shown,
                    favoriteIds = favorites,
                    favoriteOnly = favoriteOnly,
                    currentPath = nowPlaying?.song?.data ?: PlaylistManager.current?.data,
                    nowPlaying = nowPlaying,
                    query = query,
                    onQueryChange = { query = it },
                    onSongClick = { index ->
                        PlaylistManager.set(shown, index)
                        MusicService.send(this@MainActivity, MusicService.ACTION_PLAY)
                        startActivity(PlayerRouter.intent(this@MainActivity)); enterAnim()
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
                        startActivity(PlayerRouter.intent(this@MainActivity)); enterAnim()
                    },
                    onTogglePlay = {
                        MusicService.send(this@MainActivity, MusicService.ACTION_TOGGLE)
                    },
                    onPlayAll = {
                        // 从第一首开始顺序播放：先设为顺序模式再播，
                        // 否则用户在随机模式下点「播放全部」仍会乱序
                        if (shown.isNotEmpty()) {
                            PlaylistManager.set(shown, 0)
                            PlaylistManager.mode = com.fangcun.music.player.PlayMode.ORDER
                            MusicService.send(this@MainActivity, MusicService.ACTION_PLAY)
                            startActivity(PlayerRouter.intent(this@MainActivity)); enterAnim()
                        }
                    },
                    onShuffleAll = {
                        // 随机播放：切到随机模式，从随机一首开始
                        if (shown.isNotEmpty()) {
                            PlaylistManager.set(shown, 0)
                            PlaylistManager.mode = com.fangcun.music.player.PlayMode.SHUFFLE
                            MusicService.send(this@MainActivity, MusicService.ACTION_NEXT)
                            startActivity(PlayerRouter.intent(this@MainActivity)); enterAnim()
                        }
                    }
                )

                deleteConfirm.value?.let { song ->
                    val title = song.title.ifEmpty { getString(R.string.unknown_title) }
                    MimuxDialog(
                        title = getString(R.string.delete_confirm_title),
                        message = getString(R.string.delete_confirm_body, title),
                        confirmText = getString(R.string.menu_delete),
                        dismissText = getString(android.R.string.cancel),
                        onDismiss = { deleteConfirm.value = null },
                        onConfirm = {
                            deleteConfirm.value = null
                            deleteSong(song)
                        }
                    )
                }
            }
        }

        initGuide()
        if (hasReadPermission()) loadSongs() else requestPermission()
    }

    /** 首次使用 / 未完成激活向导时拉起向导 */
    /**
     * 歌曲是否匹配查询（0.10.4）。
     *
     * 匹配歌名 / 艺术家 / 专辑三者之一，大小写不敏感、去首尾空格。
     * 空查询恒为 true（显示全部）。
     *
     * 用 `contains` 而非前缀匹配：手表上打字少，用户往往只记得名字中间几个字
     *（例如「晴天」记得「天」），子串匹配命中率更高。
     */
    private fun matches(song: Song, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return song.title.contains(q, ignoreCase = true) ||
            song.artist.contains(q, ignoreCase = true) ||
            song.album.contains(q, ignoreCase = true)
    }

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
        deleteConfirm.value = song
    }

    /** 确认后的实际删除：停掉当前播放 → 移入回收站 → 刷新列表 */
    private fun deleteSong(song: Song) {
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
