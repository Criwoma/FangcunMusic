package com.fangcun.music.ui.compose

import android.content.Context
import android.database.Cursor
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.PlaylistStore
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayMode
import com.fangcun.music.player.PlaylistManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 本地歌单页（0.10.7 新增）。
 *
 * 两个状态在同一页内切换，不额外开 Activity：
 * - 列表态：顶栏「歌单」+ 返回；顶部一个新建输入框；每个歌单一行（名称 + 歌曲数 + 「更多」）；
 * - 详情态：顶栏换成歌单名 + 返回（退回列表）；「播放全部」；歌曲行点击播放、行尾移除。
 *
 * 数据源是 [PlaylistStore]：它只存「歌单名 → 文件路径列表」。界面这边负责把路径
 * 还原成 [Song]（见 [resolveItems]）：先在 MediaStore 里按 `_data` 查；
 * 查不到（文件被删 / 移走 / 没授权）就给一个只有 data 与 title 的占位 Song，
 * 行上标「文件已不存在」，点击不播放、只允许移除 —— 与 PlaylistStore 的取舍一致。
 *
 * 所有读写（SharedPreferences、MediaStore、File.exists）都在 IO 线程；
 * 只有播放列表的替换与 Service 指令留在主线程。
 *
 * @param onBack 列表态按返回时退出页面
 * @param onOpenPlayer 起播后打开播放页（由 Activity 决定用哪个播放器样式）
 */
@Composable
fun PlaylistScreen(
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit = {}
) {
    val c = MiuixTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    /** 歌单快照（保持创建顺序） */
    var playlists by remember { mutableStateOf<List<Pair<String, List<String>>>>(emptyList()) }
    var listLoaded by remember { mutableStateOf(false) }

    /** 详情态：非 null 表示已进入某个歌单 */
    var opened by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<PlaylistItem>>(emptyList()) }
    var detailLoaded by remember { mutableStateOf(false) }

    /** 数据版本号：任何写操作后 +1，驱动上面两个 LaunchedEffect 重新读取 */
    var version by remember { mutableIntStateOf(0) }

    var newName by remember { mutableStateOf("") }
    var newHint by remember { mutableStateOf<String?>(null) }

    var menuTarget by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var renameHint by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }

    // 列表快照
    LaunchedEffect(version) {
        val loaded = withContext(Dispatchers.IO) { PlaylistStore.all(context).toList() }
        playlists = loaded
        listLoaded = true
    }

    // 详情：路径 → Song（含失效判定）
    LaunchedEffect(opened, version) {
        val name = opened ?: return@LaunchedEffect
        detailLoaded = false
        val resolved = withContext(Dispatchers.IO) {
            resolveItems(context, PlaylistStore.songs(context, name))
        }
        items = resolved
        detailLoaded = true
    }

    // 详情态的系统返回先退回列表，而不是直接退出页面
    BackHandler(enabled = opened != null) { opened = null }

    fun toast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    /** 新建：先做本地校验（空名 / 重名），再交给 PlaylistStore */
    fun submitCreate() {
        if (!listLoaded) return
        val name = normalizeName(newName)
        if (name.isEmpty()) {
            newHint = context.getString(R.string.pl_name_invalid)
            return
        }
        if (playlists.any { it.first == name }) {
            newHint = context.getString(R.string.pl_name_exists)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { PlaylistStore.create(context, name) }
            if (ok) {
                newName = ""
                newHint = null
                version++
                toast(context.getString(R.string.pl_created_fmt, name))
            } else {
                newHint = context.getString(R.string.pl_create_failed)
            }
        }
    }

    /** 改名：保留位置与歌曲，详情态打开着的名字同步换掉 */
    fun submitRename() {
        val target = renameTarget ?: return
        val name = normalizeName(renameText)
        if (name.isEmpty()) {
            renameHint = context.getString(R.string.pl_name_invalid)
            return
        }
        if (name != target && playlists.any { it.first == name }) {
            renameHint = context.getString(R.string.pl_name_exists)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { PlaylistStore.rename(context, target, name) }
            if (ok) {
                if (opened == target) opened = name
                renameTarget = null
                renameText = ""
                renameHint = null
                version++
                toast(context.getString(R.string.pl_renamed_fmt, name))
            } else {
                renameHint = context.getString(R.string.pl_rename_failed)
            }
        }
    }

    /** 删除歌单：只删记录，不动歌曲文件 */
    fun submitDelete() {
        val target = deleteTarget ?: return
        scope.launch {
            withContext(Dispatchers.IO) { PlaylistStore.delete(context, target) }
            deleteTarget = null
            if (opened == target) opened = null
            version++
            toast(context.getString(R.string.pl_deleted_fmt, target))
        }
    }

    fun removeSong(playlist: String, path: String) {
        scope.launch {
            withContext(Dispatchers.IO) { PlaylistStore.remove(context, playlist, path) }
            version++
            toast(context.getString(R.string.pl_removed))
        }
    }

    /**
     * 起播：失效文件不进入播放列表（否则 MediaPlayer 装载时会抛异常）。
     * 列表与起始索引交给 [PlaylistManager]，再发 ACTION_PLAY —— 与曲库页同一套做法。
     *
     * @param startPath 从哪首开始；null 表示「播放全部」从第一首开始
     * @param ordered 播放全部时切成顺序模式，避免用户当前是随机时结果看着乱
     */
    fun startPlayback(startPath: String?, ordered: Boolean) {
        val songs = items.filter { !it.missing }.map { it.song }
        if (songs.isEmpty()) {
            Toast.makeText(context, R.string.pl_nothing_to_play, Toast.LENGTH_SHORT).show()
            return
        }
        val index = if (startPath == null) {
            0
        } else {
            songs.indexOfFirst { it.data == startPath }.coerceAtLeast(0)
        }
        PlaylistManager.set(songs, index)
        if (ordered) PlaylistManager.mode = PlayMode.ORDER
        MusicService.send(context, MusicService.ACTION_PLAY)
        onOpenPlayer()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        SmallTopAppBar(
            title = opened ?: stringResource(R.string.pl_title),
            navigationIcon = {
                IconButton(onClick = { if (opened != null) opened = null else onBack() }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_back_arrow),
                        contentDescription = stringResource(R.string.pl_back),
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        val openName = opened
        if (openName == null) {
            // ── 列表态：新建输入框 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Card(Modifier.weight(1f)) {
                    InputField(
                        query = newName,
                        onQueryChange = {
                            newName = it
                            newHint = null
                        },
                        onSearch = { submitCreate() },
                        expanded = true,
                        onExpandedChange = { },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.pl_new_hint)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(c.primary)
                        .clickable { submitCreate() }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.pl_new_action),
                        fontSize = 12.sp,
                        color = c.onPrimary
                    )
                }
            }

            val hint = newHint
            if (hint != null) {
                Text(
                    text = hint,
                    fontSize = 10.5.sp,
                    color = c.error,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 1.dp)
                )
            }

            // ── 列表态：歌单行 ──
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 14.dp)
            ) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(5.dp)) {
                            if (playlists.isEmpty()) {
                                Text(
                                    text = stringResource(
                                        if (listLoaded) R.string.pl_empty_list else R.string.pl_loading
                                    ),
                                    fontSize = 12.sp,
                                    color = c.onBackgroundVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            } else {
                                playlists.forEach { (name, paths) ->
                                    SuperArrow(
                                        title = name,
                                        summary = stringResource(R.string.pl_count_fmt, paths.size),
                                        onClick = {
                                            items = emptyList()
                                            detailLoaded = false
                                            opened = name
                                        },
                                        endActions = {
                                            IconButton(onClick = { menuTarget = name }) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_more_vert),
                                                    contentDescription = stringResource(R.string.pl_more),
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
        } else {
            // ── 详情态：播放全部 ──
            Button(
                onClick = { startPlayback(null, ordered = true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp)
                    .height(42.dp)
            ) {
                Text(
                    text = stringResource(R.string.pl_play_all),
                    fontSize = 13.sp,
                    color = c.onPrimary
                )
            }

            // ── 详情态：歌曲行 ──
            val currentPath = PlaylistManager.current?.data
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 14.dp)
            ) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(5.dp)) {
                            if (items.isEmpty()) {
                                Text(
                                    text = stringResource(
                                        if (detailLoaded) R.string.pl_empty_detail else R.string.pl_loading
                                    ),
                                    fontSize = 12.sp,
                                    color = c.onBackgroundVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            } else {
                                items.forEach { item ->
                                    SongLine(
                                        item = item,
                                        playing = !item.missing && item.path == currentPath,
                                        onPlay = { startPlayback(item.path, ordered = false) },
                                        onRemove = { removeSong(openName, item.path) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 「更多」菜单：改名 / 删除 ──
    val menu = menuTarget
    if (menu != null) {
        AlertDialog(
            onDismissRequest = { menuTarget = null },
            title = { Text(text = menu, fontSize = 14.sp) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.pl_rename),
                        fontSize = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                menuTarget = null
                                renameTarget = menu
                                renameText = menu
                                renameHint = null
                            }
                            .padding(vertical = 10.dp)
                    )
                    Text(
                        text = stringResource(R.string.pl_delete),
                        fontSize = 14.sp,
                        color = c.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                menuTarget = null
                                deleteTarget = menu
                            }
                            .padding(vertical = 10.dp)
                    )
                }
            },
            confirmButton = {
                Text(
                    text = stringResource(R.string.pl_cancel),
                    fontSize = 13.sp,
                    color = c.primary,
                    modifier = Modifier
                        .clickable { menuTarget = null }
                        .padding(8.dp)
                )
            }
        )
    }

    // ── 改名对话框 ──
    val rename = renameTarget
    if (rename != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(text = stringResource(R.string.pl_rename_title), fontSize = 14.sp) },
            text = {
                Column {
                    Card(Modifier.fillMaxWidth()) {
                        InputField(
                            query = renameText,
                            onQueryChange = {
                                renameText = it
                                renameHint = null
                            },
                            onSearch = { submitRename() },
                            expanded = true,
                            onExpandedChange = { },
                            modifier = Modifier.fillMaxWidth(),
                            label = stringResource(R.string.pl_name_hint)
                        )
                    }
                    val hint = renameHint
                    if (hint != null) {
                        Text(
                            text = hint,
                            fontSize = 11.sp,
                            color = c.error,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Text(
                    text = stringResource(R.string.pl_ok),
                    fontSize = 13.sp,
                    color = c.primary,
                    modifier = Modifier
                        .clickable { submitRename() }
                        .padding(8.dp)
                )
            },
            dismissButton = {
                Text(
                    text = stringResource(R.string.pl_cancel),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clickable { renameTarget = null }
                        .padding(8.dp)
                )
            }
        )
    }

    // ── 删除确认 ──
    val deleting = deleteTarget
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(text = stringResource(R.string.pl_delete_title), fontSize = 14.sp) },
            text = {
                Text(
                    text = stringResource(R.string.pl_delete_confirm_fmt, deleting),
                    fontSize = 12.sp
                )
            },
            confirmButton = {
                Text(
                    text = stringResource(R.string.pl_delete),
                    fontSize = 13.sp,
                    color = c.error,
                    modifier = Modifier
                        .clickable { submitDelete() }
                        .padding(8.dp)
                )
            },
            dismissButton = {
                Text(
                    text = stringResource(R.string.pl_cancel),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clickable { deleteTarget = null }
                        .padding(8.dp)
                )
            }
        )
    }
}

/**
 * 详情态的一行歌曲。
 *
 * 失效行（[PlaylistItem.missing]）整行不可点、副标题固定显示「文件已不存在」，
 * 只有行尾的叉号可点 —— 需求就是「只能移除」。
 */
@Composable
private fun SongLine(
    item: PlaylistItem,
    playing: Boolean,
    onPlay: () -> Unit,
    onRemove: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val unknownTitle = stringResource(R.string.pl_unknown_title)
    val unknownArtist = stringResource(R.string.pl_unknown_artist)
    val missingLabel = stringResource(R.string.pl_file_missing)

    val background = when {
        item.missing -> c.error.copy(alpha = 0.06f)
        playing -> c.primary.copy(alpha = 0.10f)
        else -> c.secondaryContainer.copy(alpha = 0.55f)
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 5.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .clickable(enabled = !item.missing, onClick = onPlay)
            .padding(start = 8.dp, end = 2.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(c.primary.copy(alpha = if (item.missing) 0.05f else 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = if (item.missing) {
                    c.onBackgroundVariant.copy(alpha = 0.4f)
                } else {
                    c.primary
                }
            )
        }

        Spacer(Modifier.width(8.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = item.song.title.ifBlank { unknownTitle },
                fontSize = 13.sp,
                color = when {
                    item.missing -> c.onBackgroundVariant
                    playing -> c.primary
                    else -> c.onBackground
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (item.missing) {
                    missingLabel
                } else {
                    item.song.artist.ifBlank { unknownArtist }
                },
                fontSize = 10.5.sp,
                color = if (item.missing) c.error else c.onBackgroundVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // 30dp 触控区：与曲库行同尺寸，方屏上够点且不把行撑高
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = stringResource(R.string.pl_remove),
                modifier = Modifier.size(13.dp),
                tint = c.error.copy(alpha = 0.75f)
            )
        }
    }
}

/** 详情态的一行：路径 + 还原出的 Song + 是否失效 */
private data class PlaylistItem(
    val path: String,
    val song: Song,
    val missing: Boolean
)

/** 与 PlaylistStore 内部一致的名称规整：去首尾空白、压缩连续空白 */
private fun normalizeName(raw: String): String = raw.trim().replace(Regex("\\s+"), " ")

/** 一次 MediaStore 查询最多带多少个 `?` 占位符 */
private const val QUERY_CHUNK = 100

/**
 * 把歌单里的路径批量还原成 [PlaylistItem]。
 *
 * 判定顺序：MediaStore 能查到 + 文件真实存在 → 可播放；否则一律标失效。
 * 查不到时仍给一个占位 [Song]（duration = 0，标题取文件名），保证行能显示出来。
 */
private fun resolveItems(context: Context, paths: List<String>): List<PlaylistItem> {
    if (paths.isEmpty()) return emptyList()
    val found = querySongs(context, paths)
    return paths.map { path ->
        val hit = found[path]
        PlaylistItem(
            path = path,
            song = hit ?: placeholderSong(path),
            missing = hit == null || !File(path).exists()
        )
    }
}

/**
 * 按 `_data` 批量查 MediaStore。
 *
 * 分块拼 `IN (?, ?, …)`：歌单里可能有上百首，一次性带太多参数会触发
 * SQLite 的变量上限；查不到（无权限 / 条目已删）就当这一批为空，不抛给界面。
 */
private fun querySongs(context: Context, paths: List<String>): Map<String, Song> {
    val result = HashMap<String, Song>()
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.ALBUM_ID
    )

    for (chunk in paths.distinct().chunked(QUERY_CHUNK)) {
        val selection = "${MediaStore.Audio.Media.DATA} IN (${chunk.joinToString(",") { "?" }})"
        val cursor: Cursor? = try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                chunk.toTypedArray(),
                null
            )
        } catch (e: Exception) {
            null
        }
        if (cursor == null) continue
        try {
            cursor.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                while (c.moveToNext()) {
                    val path = c.getString(dataCol) ?: continue
                    if (path.isEmpty()) continue
                    result[path] = Song(
                        id = c.getLong(idCol),
                        title = c.getString(titleCol) ?: "",
                        artist = c.getString(artistCol) ?: "",
                        album = c.getString(albumCol) ?: "",
                        duration = c.getLong(durationCol),
                        data = path,
                        albumId = c.getLong(albumIdCol)
                    )
                }
            }
        } catch (e: Exception) {
            // 列缺失 / 数据损坏：这一批当查不到，界面按失效处理
        }
    }
    return result
}

/** 查不到条目时的占位 Song：只保留路径与文件名 */
private fun placeholderSong(path: String): Song = Song(
    id = 0L,
    title = File(path).nameWithoutExtension.ifEmpty { path },
    artist = "",
    album = "",
    duration = 0L,
    data = path,
    albumId = 0L
)
