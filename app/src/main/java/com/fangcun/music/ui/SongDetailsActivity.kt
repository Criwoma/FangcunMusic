package com.fangcun.music.ui

import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.data.MusicBrainzClient
import com.fangcun.music.model.Song
import com.fangcun.music.player.PlaylistManager
import java.io.File
import java.util.Locale

/**
 * 歌曲详情页（0.10.3 整页重做，原为 AlertDialog 对话框）。
 *
 * 重做理由：
 * - 原对话框在 368×448 方屏上被挤成窄条，专辑/艺人信息只能各占一行、中间省略，
 *   且 AlertDialog 的窗口背景与 MIMUX 浅色玻璃割裂；
 * - 改成独立页面后可用满整屏：大封面 + 歌名/艺人 + 两张信息卡片，纵向滚动，
 *   信息不再被截断。
 *
 * 视觉：整页 MIMUX（清单里指定 Theme.WatchMusic.Mimux.Window），
 *      不受当前全局风格影响 —— 按用户要求「除设置页外其余窗口统一 MIMUX」。
 *
 * 数据：本地 MediaStore 信息立即展示；专辑/年份/艺人/封面由 MusicBrainz +
 *       Cover Art Archive 异步补全（结果带内存缓存，重复进入不再请求）。
 *       网络失败时显示「未查询到」，不阻塞页面。
 */
class SongDetailsActivity : AppCompatActivity() {

    companion object {
        /** 外部传入曲目路径；不传则取当前播放曲目 */
        const val EXTRA_SONG_PATH = "extra_song_path"
    }

    private lateinit var imgCover: ImageView
    private lateinit var textTitle: TextView
    private lateinit var textArtist: TextView
    private lateinit var tvAlbum: TextView
    private lateinit var tvYear: TextView
    private lateinit var tvArtistFull: TextView
    private lateinit var tvArtistInfo: TextView
    private lateinit var tvDuration: TextView
    private lateinit var tvSize: TextView
    private lateinit var tvFile: TextView

    /** 当前展示的曲目路径，用于异步回调的竞态校验 */
    private var detailKey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 整页固定 MIMUX：直接用 Mimux 主题，不按全局风格切换（用户要求）
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)
        setContentView(R.layout.activity_song_details)

        imgCover = findViewById(R.id.img_details_cover)
        textTitle = findViewById(R.id.text_details_title)
        textArtist = findViewById(R.id.text_details_artist)
        tvAlbum = findViewById(R.id.details_album)
        tvYear = findViewById(R.id.details_year)
        tvArtistFull = findViewById(R.id.details_artist_full)
        tvArtistInfo = findViewById(R.id.details_artist_info)
        tvDuration = findViewById(R.id.details_duration)
        tvSize = findViewById(R.id.details_size)
        tvFile = findViewById(R.id.details_file)

        findViewById<ImageButton>(R.id.btn_details_back).setOnClickListener { finish() }

        val song = resolveSong(intent.getStringExtra(EXTRA_SONG_PATH))
        if (song == null) {
            Toast.makeText(this, R.string.no_songs, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        bind(song)
    }

    /** 优先用调用方指定的路径在播放列表里反查；否则退化为当前播放曲目 */
    private fun resolveSong(path: String?): Song? {
        if (path != null) {
            PlaylistManager.songs.firstOrNull { it.data == path }?.let { return it }
        }
        return PlaylistManager.current
    }

    /** 先填本地已知信息，再异步补全曲库信息 */
    private fun bind(song: Song) {
        detailKey = song.data
        textTitle.text = song.title.ifEmpty { getString(R.string.unknown_title) }
        textArtist.text = song.artist.ifEmpty { getString(R.string.unknown_artist) }
        // 本地信息立即可用；曲库字段先显示查询中，避免空白
        tvAlbum.text = song.album.ifBlank { getString(R.string.details_querying) }
        tvYear.text = getString(R.string.details_querying)
        tvArtistFull.text = song.artist.ifBlank { getString(R.string.unknown_artist) }
        tvArtistInfo.text = getString(R.string.details_querying)

        val file = File(song.data)
        tvDuration.text = formatTime(song.duration.toInt())
        tvSize.text = formatSize(file.length())
        tvFile.text = file.name

        MusicBrainzClient.load(song) { info ->
            // 竞态校验：页面已关闭或换了曲目就丢弃结果
            if (isFinishing || detailKey != song.data) return@load
            if (info == null) {
                tvAlbum.text = song.album.ifBlank { getString(R.string.details_not_found) }
                tvYear.text = getString(R.string.details_not_found)
                tvArtistInfo.text = getString(R.string.details_not_found)
                return@load
            }
            info.album?.let { tvAlbum.text = it }
            tvYear.text = info.year ?: getString(R.string.details_not_found)
            info.artist?.let {
                tvArtistFull.text = it
                textArtist.text = it
            }
            tvArtistInfo.text = info.artistInfo ?: getString(R.string.details_not_found)
            info.coverUrl?.let { url ->
                MusicBrainzClient.loadCover(url) { bitmap ->
                    if (isFinishing || detailKey != song.data) return@loadCover
                    if (bitmap != null) {
                        imgCover.setImageBitmap(bitmap)
                        // 有封面时去掉占位内边距，改由 clipToOutline 做圆角裁切
                        imgCover.setPadding(0, 0, 0, 0)
                        imgCover.clipToOutline = true
                    }
                }
            }
        }
    }

    /** 文件大小显示 */
    private fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576f)
        bytes >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
        else -> String.format(Locale.US, "%d B", bytes)
    }

    /** 毫秒转为 mm:ss */
    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
    }
}
