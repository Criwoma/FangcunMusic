package com.fangcun.music.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.player.PlayerRouter
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.PlaylistScreen

/**
 * 本地歌单页（0.10.7 新增）。
 *
 * 整页 Compose + MIMUX：Activity 只负责窗口主题、返回、以及「起播后打开播放页」的路由，
 * 歌单的读写与路径还原都在 [PlaylistScreen] 内部完成（IO 走后台线程）。
 *
 * 播放沿用现有服务协议：界面侧把列表交给 PlaylistManager，再发 MusicService.ACTION_PLAY，
 * 与曲库页 / 队列页同一套做法，不新增任何 Service 常量。
 *
 * 清单里需要注册（待接线）：android:theme="@style/Theme.WatchMusic.Mimux.Window"。
 */
class PlaylistActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 先换主题再 super.onCreate：窗口背景从第一帧起就是 MIMUX 浅色，避免进页黑屏
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)
        super.onCreate(savedInstanceState)
        enterAnim()

        setContent {
            MimuTheme.Wrap {
                PlaylistScreen(
                    onBack = { finish() },
                    onOpenPlayer = {
                        startActivity(PlayerRouter.intent(this@PlaylistActivity)); enterAnim()
                    }
                )
            }
        }
    }
}
