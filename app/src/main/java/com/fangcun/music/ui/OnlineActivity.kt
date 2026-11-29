package com.fangcun.music.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.data.online.Station
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayerRouter
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.OnlineScreen

/**
 * 在线电台页（0.10.6 新增）。
 *
 * 与回收站/设置页一致：整页 Compose + MIMUX，窗口主题在清单里指定；
 * 这里仍显式 setTheme 一次，保证被外部直接拉起时也不会闪一下深色底。
 */
class OnlineActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)
        super.onCreate(savedInstanceState)

        setContent {
            MimuTheme.Wrap {
                OnlineScreen(
                    onBack = { finish() },
                    onPlay = { station -> playStation(station) }
                )
            }
        }
    }

    /**
     * 点一个电台：把单曲列表交给 MusicService 播放（ACTION_PLAY_STREAM），
     * 再打开当前样式的播放页。电台不是本地文件，duration 固定 0。
     */
    private fun playStation(station: Station) {
        val networkAlbum = getString(R.string.online_network)
        val song = Song(
            id = station.url.hashCode().toLong(),
            title = station.name,
            artist = station.country.ifBlank { networkAlbum },
            album = networkAlbum,
            duration = 0L,
            data = station.url
        )
        MusicService.send(this, MusicService.ACTION_PLAY_STREAM) {
            putExtra(MusicService.EXTRA_STREAM_SONG, song)
        }
        startActivity(PlayerRouter.intent(this))
    }
}
