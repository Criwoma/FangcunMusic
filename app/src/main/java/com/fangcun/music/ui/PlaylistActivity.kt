package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.widget.EditText
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.data.MusicRepository
import com.fangcun.music.data.PlaylistStore
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayMode
import com.fangcun.music.player.PlayerRouter
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.PlaylistEntry
import com.fangcun.music.ui.compose.PlaylistInfo
import com.fangcun.music.ui.compose.PlaylistScreen

/**
 * 本地歌单页（Compose + MIMUX 官方控件，窗口主题固定 Theme.WatchMusic.Mimux.Window）。
 *
 * 数据来源：
 * - 歌单本身：进程内的 [PlaylistStore]（SharedPreferences 里的一段 JSON），
 *   任何写操作成功后自增 [version] 触发 Compose 重新取快照 —— 与队列页看
 *   [com.fangcun.music.player.PlayQueue.version] 是同一套思路；
 * - 路径 → 歌曲：进入页面时扫一次 MediaStore 建索引（切歌不改数据，不需要反复扫）。
 *
 * 播放动作（播放全部 / 单曲）仍旧交给 [PlaylistManager] + [MusicService]，
 * 本页不直接碰 MediaPlayer，也不改写歌单记录以外的任何状态。
 */
class PlaylistActivity : AppCompatActivity() {

    /** 歌单数据版本号：新建 / 改名 / 删除 / 加歌 / 移歌后自增 */
    private val version = mutableIntStateOf(0)

    /** 当前打开的歌单名；null 表示停在歌单列表 */
    private var opened by mutableStateOf<String?>(null)

    /** 扫描结果（只用于把路径解析成 Song，含标题/艺术家/时长） */
    private var library: List<Song> = emptyList()

    /** 当前播放曲目路径：用于详情页高亮 */
    private val currentPath = mutableStateOf(PlaylistManager.current?.data)

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MusicService.BROADCAST_STATE -> currentPath.value = PlaylistManager.current?.data
                MusicService.BROADCAST_GLOBAL_STOP -> currentPath.value = null
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先换主题再 super.onCreate：窗口背景从第一帧起就是 MIMUX 浅色，避免进页黑屏一下
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)
        super.onCreate(savedInstanceState)
        library = MusicRepository(this).scanSongs()

        setContent {
            MimuTheme.Wrap {
                // 版本号变化才重新读歌单（读的是进程内 SharedPreferences，代价很小）
                val v = version.intValue
                val names = remember(v) { PlaylistStore.names(this) }
                val infos = remember(v) {
                    names.map { name -> PlaylistInfo(name, PlaylistStore.songs(this, name).size) }
                }

                // 路径 → Song 的索引只建一次：MediaStore 扫描结果在本页生命周期内不变
                val byPath = remember(library) { library.associateBy { it.data } }
                val openedName = opened
                val paths = remember(openedName, v) {
                    openedName?.let { PlaylistStore.songs(this, it) } ?: emptyList()
                }
                val entries = remember(paths, byPath) {
                    paths.map { path -> PlaylistEntry(path, byPath[path]) }
                }

                // 系统返回键：详情页先退回歌单列表，列表页才真的退出
                BackHandler(enabled = opened != null) { opened = null }

                PlaylistScreen(
                    playlists = infos,
                    openedName = openedName,
                    entries = entries,
                    currentPath = currentPath.value,
                    onBack = {
                        // 详情页的返回先退回列表，列表页的返回才结束 Activity
                        if (opened != null) opened = null else finish()
                    },
                    onOpen = { opened = it },
                    onCreate = {
                        promptPlaylistName(R.string.lib_playlist_create_title, "") { name ->
                            if (PlaylistStore.create(this, name)) {
                                version.value++
                                toast(getString(R.string.lib_playlist_created_toast, name))
                            } else {
                                toast(getString(R.string.lib_playlist_name_exists))
                            }
                        }
                    },
                    onMore = { name -> showPlaylistMenu(name) },
                    onPlayAll = { playAll(entries) },
                    onPlayEntry = { song -> playEntry(entries, song) },
                    onRemoveEntry = { path ->
                        val name = opened
                        if (name != null) {
                            PlaylistStore.remove(this, name, path)
                            version.value++
                            toast(getString(R.string.lib_playlist_removed_toast))
                        }
                    }
                )
            }
        }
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
        // 进入页面时同步一次：期间可能已经换过歌
        currentPath.value = PlaylistManager.current?.data
    }

    override fun onStop() {
        unregisterReceiver(stateReceiver)
        super.onStop()
    }

    /** 播放全部：按歌单里的顺序，从第一首开始（先切顺序模式，避免随机模式下列表乱序） */
    private fun playAll(entries: List<PlaylistEntry>) {
        val songs = entries.mapNotNull { it.song }
        if (songs.isEmpty()) {
            toast(getString(R.string.lib_playlist_empty))
            return
        }
        PlaylistManager.set(songs, 0)
        PlaylistManager.mode = PlayMode.ORDER
        MusicService.send(this, MusicService.ACTION_PLAY)
        startActivity(PlayerRouter.intent(this))
    }

    /** 播放歌单里的某一首：以「当前歌单里的有效曲目」为播放列表 */
    private fun playEntry(entries: List<PlaylistEntry>, song: Song) {
        val songs = entries.mapNotNull { it.song }
        val index = songs.indexOfFirst { it.data == song.data }
        if (index < 0) return
        PlaylistManager.set(songs, index)
        MusicService.send(this, MusicService.ACTION_PLAY)
        startActivity(PlayerRouter.intent(this))
    }

    /** 歌单行的「更多」：改名 / 删除 */
    private fun showPlaylistMenu(name: String) {
        val items = arrayOf(
            getString(R.string.lib_menu_rename),
            getString(R.string.lib_menu_delete_playlist)
        )
        AlertDialog.Builder(mimuxDialogContext())
            .setTitle(name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> promptPlaylistName(R.string.lib_playlist_rename_title, name) { newName ->
                        if (PlaylistStore.rename(this, name, newName)) {
                            version.value++
                            if (opened == name) opened = newName
                            toast(getString(R.string.lib_playlist_renamed_toast, newName))
                        } else {
                            toast(getString(R.string.lib_playlist_name_exists))
                        }
                    }
                    1 -> confirmDelete(name)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 删除前确认：只会删歌单记录，不动歌曲文件 —— 这句必须写在对话框里 */
    private fun confirmDelete(name: String) {
        AlertDialog.Builder(mimuxDialogContext())
            .setTitle(R.string.lib_menu_delete_playlist)
            .setMessage(getString(R.string.lib_playlist_delete_confirm, name))
            .setPositiveButton(R.string.lib_menu_delete_playlist) { _, _ ->
                PlaylistStore.delete(this, name)
                version.value++
                if (opened == name) opened = null
                toast(getString(R.string.lib_playlist_deleted_toast, name))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * 歌单名称输入框（新建 / 改名共用）。
     *
     * 手表上没有余量做一套完整的输入页，AlertDialog + 单行 EditText 是这块屏上
     * 最省空间也最好点的做法；名称为空时只提示、不落盘。
     */
    private fun promptPlaylistName(titleRes: Int, initial: String, onOk: (String) -> Unit) {
        val ctx = mimuxDialogContext()
        val input = EditText(ctx).apply {
            hint = getString(R.string.lib_playlist_name_hint)
            setSingleLine()
            setText(initial)
            setSelection(initial.length)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        val pad = (resources.displayMetrics.density * 18).toInt()
        AlertDialog.Builder(ctx)
            .setTitle(titleRes)
            .setView(input, pad, pad / 3, pad, 0)
            .setPositiveButton(R.string.lib_playlist_name_ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) toast(getString(R.string.lib_playlist_name_invalid))
                else onOk(name)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    /** 对话框统一 MIMUX 浅色：必须用**完整**对话框主题，ThemeOverlay 会在 show() 时崩 */
    private fun mimuxDialogContext(): Context =
        ContextThemeWrapper(this, R.style.Theme_WatchMusic_Mimux_AlertDialog)
}
