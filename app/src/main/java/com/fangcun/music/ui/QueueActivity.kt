package com.fangcun.music.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayQueue
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.ui.compose.MimuxDialog
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.QueueScreen

/**
 * 播放队列页（Compose + MIMUX 官方控件，窗口主题固定 Theme.WatchMusic.Mimux.Window）。
 *
 * 数据来源都是进程内单例，不经过序列化：
 * - 队列：监听 [PlayQueue] 的变化版本号，变了就重新取快照；
 * - 当前曲目：听 [MusicService.BROADCAST_STATE]，插播队列曲目时也会同步高亮。
 *
 * 所有修改（移除 / 清空 / 立即播放）都通过 MusicService 的 ACTION_QUEUE_* 下发，
 * 队列页本身不直接改队列，保证「谁播放谁改队列」。
 */
class QueueActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    /** 队列版本号：PlayQueue 每次变化 +1，用它驱动 Compose 重新取快照 */
    private val queueVersion = mutableIntStateOf(PlayQueue.version)

    /** 当前播放曲目（队列插播时 PlaylistManager.current 会指向队列里的歌） */
    private val currentSong = mutableStateOf<Song?>(PlaylistManager.current)

    /** 清空队列确认弹层（0.10.8：Compose MIMUX） */
    private val clearConfirm = mutableStateOf(false)

    private val queueListener = PlayQueue.Listener { queueVersion.intValue = PlayQueue.version }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == MusicService.BROADCAST_STATE) {
                currentSong.value = PlaylistManager.current
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先换主题再 super.onCreate：窗口背景从第一帧起就是 MIMUX 浅色，避免进页黑屏一下
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)
        super.onCreate(savedInstanceState)
        enterAnim()

        setContent {
            MimuTheme.Wrap {
                val version = queueVersion.intValue
                // 版本变化才重新取快照，平常的重组不复制列表
                val queue = remember(version) { PlayQueue.snapshot }
                QueueScreen(
                    current = currentSong.value,
                    queue = queue,
                    onBack = { finish() },
                    onPlay = { song -> playNow(song) },
                    onRemove = { song -> remove(song) },
                    onClear = { confirmClear() }
                )

                if (clearConfirm.value) {
                    MimuxDialog(
                        title = getString(R.string.queue_clear),
                        message = getString(R.string.queue_clear_confirm),
                        confirmText = getString(R.string.queue_clear),
                        dismissText = getString(android.R.string.cancel),
                        onDismiss = { clearConfirm.value = false },
                        onConfirm = {
                            clearConfirm.value = false
                            MusicService.send(this@QueueActivity, MusicService.ACTION_QUEUE_CLEAR)
                        }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        PlayQueue.addListener(queueListener)
        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(MusicService.BROADCAST_STATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        // 进入页面时同步一次：期间可能已经换过歌
        currentSong.value = PlaylistManager.current
    }

    override fun onStop() {
        unregisterReceiver(stateReceiver)
        PlayQueue.removeListener(queueListener)
        super.onStop()
    }

    /** 点击某条「立即播放」：按下标下发，队列里该条被取出并马上起播 */
    private fun playNow(song: Song) {
        val index = indexOf(song)
        if (index < 0) return
        MusicService.send(this, MusicService.ACTION_QUEUE_SKIP) {
            putExtra(MusicService.EXTRA_QUEUE_INDEX, index)
        }
    }

    /** 移除单条：按文件路径找回它此刻在队列里的下标（页面快照可能已过期） */
    private fun remove(song: Song) {
        val index = indexOf(song)
        if (index < 0) return
        MusicService.send(this, MusicService.ACTION_QUEUE_REMOVE) {
            putExtra(MusicService.EXTRA_QUEUE_INDEX, index)
        }
    }

    /** 清空前确认：手表屏小，误触顶栏叉号就丢掉整个队列不值得 */
    private fun confirmClear() {
        clearConfirm.value = true
    }

    private fun indexOf(song: Song): Int =
        PlayQueue.snapshot.indexOfFirst { it.data == song.data }
}
