package com.fangcun.music.ui

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.MusicBrainzClient
import com.fangcun.music.data.TrackInfo
import com.fangcun.music.model.Song
import com.fangcun.music.player.PlaylistManager
import com.fangcun.music.ui.compose.MimuTheme
import java.io.File
import java.util.Locale

/**
 * 歌曲详情页（0.10.5 整页重写，Compose + MIMUX）。
 *
 * 为什么重写：上一版是 View + XML 拼的「两张信息卡片」，字号与行距在 368×448 上
 * 又小又散，滚动区与封面比例也不稳。这一版整页交给 Compose：
 * - 大封面（优先 MusicBrainz / Cover Art Archive 的图，没有则用内嵌封面）；
 * - 曲库信息 / 文件信息两张卡片，行高与字号按方屏重定；
 * - 整页淡入 + 上移、封面轻微放大入场，进页不再「啪」地出现。
 *
 * 数据：本地 MediaStore 立即可用；MusicBrainz + Cover Art Archive 异步补全，
 * 失败显示「未查询到」，不阻塞页面。
 */
class SongDetailsActivity : AppCompatActivity() {

    companion object {
        /** 外部传入曲目路径；不传则取当前播放曲目 */
        const val EXTRA_SONG_PATH = "extra_song_path"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 整页固定 MIMUX（与列表 / 设置同一观感）
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)

        val path = intent.getStringExtra(EXTRA_SONG_PATH)
        val song = PlaylistManager.songs.firstOrNull { it.data == path }
            ?: PlaylistManager.current
        if (song == null) {
            finish()
            return
        }
        setContent {
            MimuTheme.Wrap {
                SongDetailsScreen(song = song, onBack = { finish() })
            }
        }
    }
}

@Composable
private fun SongDetailsScreen(song: Song, onBack: () -> Unit) {
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var backdrop by remember { mutableStateOf<Bitmap?>(null) }
    var info by remember { mutableStateOf<TrackInfo?>(null) }
    var infoLoaded by remember { mutableStateOf(false) }
    var netCover by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(song.data) {
        AlbumArtLoader.load(song) { bmp -> cover = bmp }
        BlurBackdropLoader.load(song, 16) { bmp -> backdrop = bmp }
        MusicBrainzClient.load(song) { ti ->
            info = ti
            infoLoaded = true
            ti?.coverUrl?.let { url ->
                MusicBrainzClient.loadCover(url) { bmp -> netCover = bmp }
            }
        }
    }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFF2F3F5))
    ) {
        backdrop?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.22f
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .graphicsLayer {
                    alpha = enter.value
                    translationY = (1f - enter.value) * 22f
                }
        ) {
            // 顶栏
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_back_arrow),
                        contentDescription = "返回",
                        modifier = Modifier.size(18.dp),
                        tint = MimuTheme.TextPrimary
                    )
                }
                Text(
                    text = "歌曲详情",
                    modifier = Modifier.weight(1f),
                    style = MimuTheme.body(12.sp, MimuTheme.TextSecondary),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.size(34.dp))
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 10.dp)
            ) {
                // 大封面：入场时从 0.92 放大到 1.0
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(128.dp)
                            .graphicsLayer {
                                val s = 0.92f + 0.08f * enter.value
                                scaleX = s
                                scaleY = s
                            }
                            .shadow(16.dp, RoundedCornerShape(22.dp))
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(0xFFE7EBF1)),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = netCover ?: cover
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_cover_note),
                                contentDescription = null,
                                modifier = Modifier.size(46.dp),
                                tint = Color(0xFFB9C2CF)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = song.title.ifBlank { "未知歌曲" },
                    modifier = Modifier.fillMaxWidth(),
                    style = MimuTheme.body(18.sp, MimuTheme.TextPrimary),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = song.artist.ifBlank { "未知艺术家" },
                    modifier = Modifier.fillMaxWidth(),
                    style = MimuTheme.body(12.sp, MimuTheme.TextSecondary),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                InfoCard("曲库信息") {
                    // 本地能给的先给，曲库结果回来再覆盖
                    DetailRow("专辑", info?.album ?: song.album.ifBlank { statusText(infoLoaded) })
                    DetailRow("年份", info?.year ?: statusText(infoLoaded))
                    DetailRow("艺人", info?.artist ?: song.artist.ifBlank { statusText(infoLoaded) })
                    info?.artistInfo?.takeIf { it.isNotBlank() }?.let { DetailRow("艺人信息", it) }
                }

                InfoCard("文件信息") {
                    DetailRow("时长", formatTime(song.duration.toInt()))
                    DetailRow("大小", formatSize(File(song.data).length()))
                    DetailRow("文件", File(song.data).name)
                }

                Text(
                    text = "曲库信息来自 MusicBrainz，封面来自 Cover Art Archive",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    style = MimuTheme.body(10.sp, Color(0xFFB3B8C2)),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** 未查询到 / 查询中：只用于曲库信息，避免三行都写「查询中…」显得吵 */
private fun statusText(loaded: Boolean): String =
    if (loaded) "未查询到" else "查询中…"

@Composable
private fun InfoCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = title,
            modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp),
            style = MimuTheme.body(11.sp, MimuTheme.TextSecondary)
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White)
                .padding(vertical = 3.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            modifier = Modifier.width(58.dp),
            style = MimuTheme.body(11.sp, MimuTheme.TextSecondary)
        )
        Text(
            text = value.ifBlank { "—" },
            modifier = Modifier.weight(1f),
            style = MimuTheme.body(12.sp, MimuTheme.TextPrimary),
            textAlign = TextAlign.End,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(Color(0x0F000000))
    )
}

/** 毫秒转 mm:ss */
private fun formatTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
}

/** 文件大小 */
private fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576f)
    bytes >= 1L shl 10 -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> String.format(Locale.US, "%d B", bytes)
}
