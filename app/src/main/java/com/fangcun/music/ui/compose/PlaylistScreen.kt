package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.model.Song
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 歌单概览：名字 + 曲目数（列表页只用这两个字段） */
data class PlaylistInfo(val name: String, val count: Int)

/**
 * 歌单里的一条记录。
 *
 * [path] 是 [com.fangcun.music.data.PlaylistStore] 里存的文件路径；
 * [song] 是当前扫描结果里按路径查到的歌曲，为 null 表示文件已经不在设备上
 * （MediaStore 里没有、或文件被外部删掉）—— 这种条目仍然展示，但只能移除。
 */
data class PlaylistEntry(val path: String, val song: Song?)

/**
 * 本地歌单页（Compose + MIMUX 官方控件）。
 *
 * 两态一页：列表态（[openedName] == null）展示全部歌单，详情态展示某个歌单的曲目。
 * 用同一页而不是两个 Activity，是因为手表上返回栈越浅越好：
 * 进歌单、退歌单都不产生新的任务栈层级，系统返回键的语义也更好解释。
 *
 * 所有写操作（新建 / 改名 / 删除 / 移除单曲）都由 Activity 调
 * [com.fangcun.music.data.PlaylistStore] 完成，本页只负责展示与回调，
 * 保证「谁是数据源谁改数据」——与队列页的做法一致。
 */
@Composable
fun PlaylistScreen(
    playlists: List<PlaylistInfo>,
    openedName: String?,
    entries: List<PlaylistEntry>,
    currentPath: String?,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onCreate: () -> Unit,
    onMore: (String) -> Unit,
    onPlayAll: () -> Unit,
    onPlayEntry: (Song) -> Unit,
    onRemoveEntry: (String) -> Unit
) {
    if (openedName == null) {
        PlaylistListPage(
            playlists = playlists,
            onBack = onBack,
            onOpen = onOpen,
            onCreate = onCreate,
            onMore = onMore
        )
    } else {
        PlaylistDetailPage(
            name = openedName,
            entries = entries,
            currentPath = currentPath,
            onBack = onBack,
            onPlayAll = onPlayAll,
            onPlayEntry = onPlayEntry,
            onRemoveEntry = onRemoveEntry
        )
    }
}

/** 歌单列表：顶部一条「新建歌单」，下面每行一个歌单，行尾「更多」出改名/删除 */
@Composable
private fun PlaylistListPage(
    playlists: List<PlaylistInfo>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onCreate: () -> Unit,
    onMore: (String) -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        SmallTopAppBar(
            title = stringResource(R.string.lib_playlist_page_title),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_prev),
                        contentDescription = stringResource(R.string.queue_back),
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = stringResource(R.string.lib_playlist_create_entry),
                        summary = stringResource(R.string.lib_playlist_create_summary),
                        onClick = onCreate,
                        endActions = {
                            Icon(
                                painterResource(R.drawable.ic_playlist),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = c.primary
                            )
                        }
                    )
                }
            }

            if (playlists.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.lib_playlist_empty_list),
                            fontSize = 12.sp,
                            color = c.onBackgroundVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        playlists.forEach { info ->
                            SuperArrow(
                                title = info.name,
                                summary = stringResource(R.string.lib_playlist_count_fmt, info.count),
                                onClick = { onOpen(info.name) },
                                endActions = {
                                    IconButton(onClick = { onMore(info.name) }) {
                                        Icon(
                                            painterResource(R.drawable.ic_more_vert),
                                            contentDescription = stringResource(R.string.lib_playlist_more),
                                            modifier = Modifier.size(16.dp),
                                            tint = c.onBackgroundVariant
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 歌单详情：顶栏「播放全部」，每行点一下播这首、行尾叉号移出歌单 */
@Composable
private fun PlaylistDetailPage(
    name: String,
    entries: List<PlaylistEntry>,
    currentPath: String?,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayEntry: (Song) -> Unit,
    onRemoveEntry: (String) -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        SmallTopAppBar(
            title = name,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_prev),
                        contentDescription = stringResource(R.string.queue_back),
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            },
            actions = {
                // 全是失效文件时不显示「播放全部」（按下也没东西可播）
                if (entries.any { it.song != null }) {
                    IconButton(onClick = onPlayAll) {
                        Icon(
                            painterResource(R.drawable.ic_play),
                            contentDescription = stringResource(R.string.lib_playlist_play_all),
                            modifier = Modifier.size(20.dp),
                            tint = c.onBackground
                        )
                    }
                }
            }
        )

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)
        ) {
            if (entries.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.lib_playlist_empty),
                            fontSize = 12.sp,
                            color = c.onBackgroundVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(5.dp)) {
                            entries.forEach { entry ->
                                EntryRow(
                                    entry = entry,
                                    current = entry.song != null && entry.song.data == currentPath,
                                    onPlay = { entry.song?.let(onPlayEntry) },
                                    onRemove = { onRemoveEntry(entry.path) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 歌单内单曲行：与曲库行同款圆角浅底，但更简单（没有收藏/删除，只有移除）。
 * 失效文件不响应点击，只留「移出歌单」。
 */
@Composable
private fun EntryRow(
    entry: PlaylistEntry,
    current: Boolean,
    onPlay: () -> Unit,
    onRemove: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val song = entry.song
    // 失效条目的标题退回文件名，至少让用户知道是哪首歌的文件丢了
    val fallbackName = entry.path.substringAfterLast('/').ifEmpty { entry.path }
    val subtitle = when {
        song == null -> stringResource(R.string.lib_playlist_file_missing)
        song.artist.isEmpty() -> stringResource(R.string.unknown_artist)
        else -> song.artist
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 5.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (current) c.primary.copy(alpha = 0.10f) else c.secondaryContainer.copy(alpha = 0.55f))
            .clickable(enabled = song != null, onClick = onPlay)
            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (current) c.primary.copy(alpha = 0.20f) else c.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(if (current) R.drawable.ic_play else R.drawable.ic_music_note),
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = if (song == null) c.onBackgroundVariant.copy(alpha = 0.5f) else c.primary
            )
        }

        Spacer(Modifier.width(8.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = if (song == null) fallbackName else song.title.ifEmpty { fallbackName },
                fontSize = 13.sp,
                color = when {
                    song == null -> c.onBackgroundVariant
                    current -> c.primary
                    else -> c.onBackground
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 10.5.sp,
                color = c.onBackgroundVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.lib_menu_remove_from_playlist),
                modifier = Modifier.size(13.dp),
                tint = c.error.copy(alpha = 0.75f)
            )
        }
    }
}
