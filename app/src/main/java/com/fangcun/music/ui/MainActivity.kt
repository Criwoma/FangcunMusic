package com.fangcun.music.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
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
import com.fangcun.music.data.PlaylistStore
import com.fangcun.music.data.TrashManager
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayHistory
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

    /**
     * 当前曲目 + 是否真的在响（0.10.7）。
     *
     * 由 [MusicService.BROADCAST_STATE] 驱动：曲库行的高亮与「三根音柱」都取决于它。
     * 之前曲库只是每次重组时读一次 [PlaylistManager.current]，暂停/切歌不会触发重组，
     * 音柱就会一直跳 —— 所以这里必须有一个会被广播推动的 Compose 状态。
     */
    private val nowPlaying = mutableStateOf<Song?>(PlaylistManager.current)
    private val playingNow = mutableStateOf(MusicService.lastSnapshot?.playing == true)

    /**
     * 歌单数据版本号：回到前台（可能刚在歌单页改过）或「加入歌单」成功后自增，
     * Compose 侧用它重新读 [PlaylistStore.names]。
     */
    private val libraryVersion = mutableStateOf(0)

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MusicService.BROADCAST_STATE -> {
                    nowPlaying.value = PlaylistManager.current
                    playingNow.value = intent.getBooleanExtra(MusicService.EXTRA_PLAYING, false)
                }
                MusicService.BROADCAST_GLOBAL_STOP -> playingNow.value = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = MusicRepository(this)

        setContent {
            MimuTheme.Wrap {
                val ctx = this@MainActivity
                var songs by remember { mutableStateOf(allSongs) }
                var favorites by remember { mutableStateOf(FavoriteStore.all(ctx)) }
                var favoriteOnly by remember { mutableStateOf(false) }
                // 搜索查询（0.10.4）：与「只看收藏」是「与」关系
                var query by remember { mutableStateOf("") }

                // 扫描版本变化 → 同步到 Compose 状态（含收藏集合，可能在别处被改动）
                val version = scanVersion.value
                LaunchedEffect(version) {
                    songs = allSongs
                    favorites = FavoriteStore.all(ctx)
                }

                // 每次回到前台刷新一次（用户可能刚在文件管理器加了歌）
                val lifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(lifecycleOwner) {
                    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        if (hasReadPermission()) loadSongs()
                    }
                }

                // 歌单名 / 最近播放 / 最近添加：0.10.7 曲库新增的三个分区
                val libVersion = libraryVersion.value
                val playlists = remember(libVersion) { PlaylistStore.names(ctx) }
                val recentlyPlayed = remember(libVersion, version, nowPlaying.value?.data) {
                    PlayHistory.recent(ctx)
                }
                val recentlyAdded = remember(version) { loadRecentlyAdded() }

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
                    currentPath = nowPlaying.value?.data,
                    isPlaying = playingNow.value,
                    query = query,
                    recentlyPlayed = recentlyPlayed,
                    recentlyAdded = recentlyAdded,
                    playlists = playlists,
                    onQueryChange = { query = it },
                    // 回调改为按 Song 回传：最近播放 / 最近添加 / 字母分组里的行都在 shown 里，
                    // 点击时回查下标即可，否则「最近播放」区的下标与 shown 对不上
                    onSongClick = { song ->
                        val index = shown.indexOfFirst { it.data == song.data }
                        if (index >= 0) {
                            PlaylistManager.set(shown, index)
                            MusicService.send(ctx, MusicService.ACTION_PLAY)
                            startActivity(PlayerRouter.intent(ctx))
                        }
                    },
                    onToggleFavorite = { song ->
                        val nowFav = FavoriteStore.toggle(ctx, song.data)
                        favorites = FavoriteStore.all(ctx)
                        Toast.makeText(
                            ctx,
                            if (nowFav) "已收藏「${song.title}」" else "已取消收藏「${song.title}」",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onDelete = { song -> confirmDelete(song) },
                    onPlayNext = { song ->
                        MusicService.send(ctx, MusicService.ACTION_PLAY_NEXT) {
                            putExtra(MusicService.EXTRA_SONG, song)
                        }
                        Toast.makeText(
                            ctx, getString(R.string.lib_play_next_toast, displayName(song)),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onAddToQueue = { song ->
                        MusicService.send(ctx, MusicService.ACTION_ADD_TO_QUEUE) {
                            putExtra(MusicService.EXTRA_SONG, song)
                        }
                        Toast.makeText(
                            ctx, getString(R.string.lib_add_queue_toast, displayName(song)),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onAddToPlaylist = { song, name ->
                        // PlaylistStore.add 在歌单不存在时会先建，所以「新建并加入」也是这一条路径
                        val added = PlaylistStore.add(ctx, name, song.data)
                        libraryVersion.value++
                        Toast.makeText(
                            ctx,
                            if (added) getString(R.string.lib_added_to_playlist_toast, name.trim())
                            else getString(R.string.lib_already_in_playlist_toast, name.trim()),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleFavoriteOnly = {
                        favoriteOnly = !favoriteOnly
                        if (favoriteOnly && shown.isEmpty()) {
                            Toast.makeText(ctx, "还没有收藏的歌曲", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onOpenSettings = {
                        startActivity(Intent(ctx, SettingsActivity::class.java))
                    },
                    onOpenPlayer = {
                        startActivity(PlayerRouter.intent(ctx))
                    },
                    onOpenPlaylists = {
                        startActivity(Intent(ctx, PlaylistActivity::class.java))
                    },
                    onPlayAll = {
                        // 从第一首开始顺序播放：先设为顺序模式再播，
                        // 否则用户在随机模式下点「播放全部」仍会乱序
                        if (shown.isNotEmpty()) {
                            PlaylistManager.set(shown, 0)
                            PlaylistManager.mode = com.fangcun.music.player.PlayMode.ORDER
                            MusicService.send(ctx, MusicService.ACTION_PLAY)
                            startActivity(PlayerRouter.intent(ctx))
                        }
                    },
                    onShuffleAll = {
                        // 随机播放：切到随机模式，从随机一首开始
                        if (shown.isNotEmpty()) {
                            PlaylistManager.set(shown, 0)
                            PlaylistManager.mode = com.fangcun.music.player.PlayMode.SHUFFLE
                            MusicService.send(ctx, MusicService.ACTION_NEXT)
                            startActivity(PlayerRouter.intent(ctx))
                        }
                    }
                )
            }
        }

        initGuide()
        if (hasReadPermission()) loadSongs() else requestPermission()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(MusicService.BROADCAST_STATE).apply {
                addAction(MusicService.BROADCAST_GLOBAL_STOP)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        // 进入页面时同步一次：期间可能已经换过歌、或在别的页面改过歌单
        nowPlaying.value = PlaylistManager.current
        playingNow.value = MusicService.lastSnapshot?.playing == true
    }

    override fun onResume() {
        super.onResume()
        // 从歌单页回来时歌单可能被新建/改名/删除了，让曲库侧重新读一次
        libraryVersion.value++
    }

    override fun onStop() {
        unregisterReceiver(stateReceiver)
        super.onStop()
    }

    /** 长按菜单与提示里的歌名：空标题时给一个可读的兜底 */
    private fun displayName(song: Song): String =
        song.title.ifEmpty { getString(R.string.unknown_title) }

    /**
     * 「最近添加」：按 MediaStore 的 date_added 倒序取前 [limit] 首。
     *
     * 为什么在 Activity 侧查：曲库页只拿到「已按收藏/搜索筛过」的列表，
     * 而 date_added 是 MediaStore 的元数据，不属于 UI 状态。
     * 只取 _ID 一列并按当前扫描结果映射回 Song，避免复制一遍完整投影。
     */
    private fun loadRecentlyAdded(limit: Int = 20): List<Song> {
        val byId = HashMap<Long, Song>(allSongs.size)
        allSongs.forEach { byId[it.id] = it }
        if (byId.isEmpty()) return emptyList()

        val out = ArrayList<Song>(limit)
        try {
            contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                // 只扫到凑满 limit 为止：曲库可能上千条，没必要全部走一遍
                while (cursor.moveToNext() && out.size < limit) {
                    byId[cursor.getLong(idCol)]?.let { out.add(it) }
                }
            }
        } catch (e: Exception) {
            // 权限被撤回 / provider 异常：这一块不显示，而不是整页崩掉
            return emptyList()
        }
        return out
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
        val title = song.title.ifEmpty { getString(R.string.unknown_title) }
        // 完整对话框主题（勿用 ThemeOverlay：缺 alertDialogStyle，show() 会崩 —— 见 0.10.5 修复）
        val themed = android.view.ContextThemeWrapper(
            this, R.style.Theme_WatchMusic_Mimux_AlertDialog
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
