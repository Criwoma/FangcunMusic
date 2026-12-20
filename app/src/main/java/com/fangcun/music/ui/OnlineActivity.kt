package com.fangcun.music.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.data.online.OnlineTrack
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayerRouter
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.OnlineScreen

/**
 * 在线听歌页（0.10.6 新增，0.10.8 支持多音源）。
 *
 * 与回收站/设置页一致：整页 Compose + MIMUX，窗口主题在清单里指定；
 * 这里仍显式 setTheme 一次，保证被外部直接拉起时也不会闪一下深色底。
 */
class OnlineActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)
        super.onCreate(savedInstanceState)
        enterAnim()

        setContent {
            MimuTheme.Wrap {
                OnlineScreen(
                    onBack = { finish() },
                    onPlay = { track -> playTrack(track) }
                )
            }
        }
    }

    /**
     * 点一条在线结果：交给 MusicService 的 ACTION_PLAY_STREAM（在线流不在本地扫描结果里），
     * 再打开当前样式的播放页。
     */
    private fun playTrack(track: OnlineTrack) {
        val fallback = getString(R.string.online_network)
        // 三家源的 detail 就是专辑名；只有接口没给专辑时才退回「在线音乐」，
        // 否则详情页会把所有在线歌曲都显示成同一个专辑（用户反馈的问题）。
        val album = track.detail.ifBlank { fallback }
        // 在线曲目直接用平台 id 取歌词，避免按歌名搜到同名翻唱
        val lyricSource = when (track.source) {
            "网易云" -> "netease"
            "酷狗" -> "kugou"
            else -> ""
        }
        val song = Song(
            id = track.url.hashCode().toLong(),
            title = track.title,
            artist = track.artist.ifBlank { track.source.ifBlank { fallback } },
            album = album,
            duration = track.durationMs,
            data = track.url,
            lyricSource = lyricSource,
            lyricId = if (lyricSource.isNotEmpty()) track.id else ""
        )
        MusicService.send(this, MusicService.ACTION_PLAY_STREAM) {
            putExtra(MusicService.EXTRA_STREAM_SONG, song)
        }
        startActivity(PlayerRouter.intent(this)); enterAnim()
    }
}
