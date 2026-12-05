package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.online.KugouApi
import com.fangcun.music.data.online.KuwoApi
import com.fangcun.music.data.online.NeteaseApi
import com.fangcun.music.data.online.OnlineExtension
import com.fangcun.music.data.online.OnlineKind
import com.fangcun.music.data.online.OnlineProvider
import com.fangcun.music.data.online.OnlineProviders
import com.fangcun.music.data.online.OnlineStore
import com.fangcun.music.data.online.OnlineTrack
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 在线听歌页（0.10.6 新增，0.10.8 扩展为多音源）。
 *
 * 三种状态：
 * ① 未启用：说明 + 音源清单 + 「下载并启用」；
 * ② 已启用、未选音源：最近播放 / 收藏 / 音源列表；
 * ③ 已进入某个音源：搜索框 + 结果列表，每行可收藏。
 *
 * 所有音源共用这一套界面与「输入防抖 450ms」的搜索节奏，
 * 各家的请求与字段解析放在 data/online 下各自的 Api 文件里，界面不关心它们的差异。
 */
@Composable
fun OnlineScreen(
    onBack: () -> Unit,
    onPlay: (OnlineTrack) -> Unit
) {
    val c = MiuixTheme.colorScheme
    val context = LocalContext.current

    var enabled by remember { mutableStateOf(OnlineExtension.isEnabled(context)) }
    var enabling by remember { mutableStateOf(false) }
    var enableFailed by remember { mutableStateOf(false) }

    var provider by remember { mutableStateOf<OnlineProvider?>(null) }
    var query by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf(emptyList<OnlineTrack>()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var recent by remember { mutableStateOf(OnlineStore.recent(context)) }
    var favorites by remember { mutableStateOf(OnlineStore.favorites(context)) }

    // 起播即记录最近播放，并立即刷新本页的「最近播放」分组
    fun play(track: OnlineTrack) {
        OnlineStore.addRecent(context, track)
        recent = OnlineStore.recent(context)
        onPlay(track)
    }

    // 输入防抖 450ms；切换音源或清空关键词时也重新请求
    LaunchedEffect(enabled, provider, query) {
        val p = provider ?: return@LaunchedEffect
        if (!enabled) return@LaunchedEffect
        if (query.isBlank() && !p.browseWithoutQuery) {
            searching = false
            searched = false
            tracks = emptyList()
            return@LaunchedEffect
        }
        searching = true
        delay(450)
        val requested = query
        searchOnline(p, requested) { list ->
            // 迟到的旧结果直接丢弃，避免快速输入 / 切换音源时列表来回跳
            if (provider == p && query == requested) {
                tracks = list
                searching = false
                searched = true
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        SmallTopAppBar(
            title = provider?.name ?: stringResource(R.string.online_title),
            navigationIcon = {
                IconButton(onClick = {
                    if (provider != null) {
                        provider = null
                        query = ""
                        tracks = emptyList()
                        searched = false
                    } else {
                        onBack()
                    }
                }) {
                    Icon(
                        painterResource(R.drawable.ic_back_arrow),
                        contentDescription = stringResource(R.string.online_back),
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        val p = provider
        when {
            !enabled -> DisabledContent(
                enabling = enabling,
                enableFailed = enableFailed,
                onEnable = {
                    enabling = true
                    enableFailed = false
                    OnlineExtension.fetchManifest { ok ->
                        enabling = false
                        if (ok) {
                            OnlineExtension.setEnabled(context, true)
                            enabled = true
                        } else {
                            enableFailed = true
                        }
                    }
                }
            )

            p == null -> SourceList(
                recent = recent,
                favorites = favorites,
                onPlay = { play(it) },
                onToggleFavorite = { track ->
                    OnlineStore.toggleFavorite(context, track)
                    favorites = OnlineStore.favorites(context)
                },
                onOpen = { chosen ->
                    // 切音源先清空上一家的结果，避免搜索新源时还显示旧列表
                    query = ""
                    tracks = emptyList()
                    searched = false
                    provider = chosen
                }
            )

            else -> EnabledContent(
                provider = p,
                query = query,
                onQueryChange = { query = it },
                tracks = tracks,
                searching = searching,
                searched = searched,
                favoriteUrls = favorites.map { it.url }.toSet(),
                onPlay = { play(it) },
                onToggleFavorite = { track ->
                    OnlineStore.toggleFavorite(context, track)
                    favorites = OnlineStore.favorites(context)
                }
            )
        }

    }
}

/** 按音源分发搜索（三家国内源都不需要密钥） */
private fun searchOnline(
    provider: OnlineProvider,
    query: String,
    callback: (List<OnlineTrack>) -> Unit
) {
    when (provider.kind) {
        OnlineKind.NETEASE -> NeteaseApi.search(query, callback)
        OnlineKind.KUGOU -> KugouApi.search(query, callback)
        OnlineKind.KUWO -> KuwoApi.search(query, callback)
    }
}

/** 数据源选择页：最近播放 / 收藏 / 音源清单 */
@Composable
private fun SourceList(
    recent: List<OnlineTrack>,
    favorites: List<OnlineTrack>,
    onPlay: (OnlineTrack) -> Unit,
    onToggleFavorite: (OnlineTrack) -> Unit,
    onOpen: (OnlineProvider) -> Unit
) {
    val c = MiuixTheme.colorScheme
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (recent.isNotEmpty()) {
            item { SmallTitle(text = stringResource(R.string.online_recent)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    recent.take(6).forEach { track ->
                        OnlineTrackRow(
                            track = track,
                            favorite = favorites.any { it.url == track.url },
                            onClick = { onPlay(track) },
                            onToggleFavorite = { onToggleFavorite(track) }
                        )
                    }
                }
            }
        }

        if (favorites.isNotEmpty()) {
            item { SmallTitle(text = stringResource(R.string.online_favorites)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    // 首页只列最近收藏的 20 条：100 条一次全部组合在 1.8GB 的表上太重
                    favorites.take(20).forEach { track ->
                        OnlineTrackRow(
                            track = track,
                            favorite = true,
                            onClick = { onPlay(track) },
                            onToggleFavorite = { onToggleFavorite(track) }
                        )
                    }
                }
            }
        }

        item { SmallTitle(text = stringResource(R.string.online_providers)) }
        item {
            Card(Modifier.fillMaxWidth()) {
                OnlineProviders.ALL.forEach { provider ->
                    ProviderRow(provider = provider, onClick = { onOpen(provider) })
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.online_source_hint),
                fontSize = 11.sp,
                color = c.onBackgroundVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

/** 未启用：功能说明 + 音源清单 + 启用按钮 */
@Composable
private fun DisabledContent(
    enabling: Boolean,
    enableFailed: Boolean,
    onEnable: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        stringResource(R.string.online_intro),
                        fontSize = 13.sp,
                        color = c.onBackground
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        stringResource(R.string.online_note),
                        fontSize = 11.sp,
                        color = c.onBackgroundVariant
                    )
                }
            }
        }

        item { SmallTitle(text = stringResource(R.string.online_providers)) }

        item {
            Card(Modifier.fillMaxWidth()) {
                OnlineProviders.ALL.forEach { provider ->
                    ProviderRow(provider = provider, onClick = {})
                }
            }
        }

        item {
            Button(
                onClick = onEnable,
                enabled = !enabling,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.online_enable),
                    fontSize = 14.sp,
                    color = c.onPrimary
                )
            }
        }

        if (enabling) {
            item {
                Text(
                    stringResource(R.string.online_enabling),
                    fontSize = 12.sp,
                    color = c.onBackgroundVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
        if (enableFailed) {
            item {
                Text(
                    stringResource(R.string.online_enable_failed),
                    fontSize = 12.sp,
                    color = c.error,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

/** 单个音源：名称 + 说明/许可，右侧标注是否已可用 */
@Composable
private fun ProviderRow(
    provider: OnlineProvider,
    onClick: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    SuperArrow(
        title = provider.name,
        summary = provider.desc + " · " + provider.license,
        onClick = onClick,
        endActions = {
            Text(
                text = stringResource(R.string.online_available),
                fontSize = 11.sp,
                color = c.primary
            )
        }
    )
}

/** 已进入音源：搜索框 + 结果列表 */
@Composable
private fun EnabledContent(
    provider: OnlineProvider,
    query: String,
    onQueryChange: (String) -> Unit,
    tracks: List<OnlineTrack>,
    searching: Boolean,
    searched: Boolean,
    favoriteUrls: Set<String>,
    onPlay: (OnlineTrack) -> Unit,
    onToggleFavorite: (OnlineTrack) -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)) {
            Card(Modifier.fillMaxWidth()) {
                InputField(
                    query = query,
                    onQueryChange = onQueryChange,
                    onSearch = { },
                    expanded = true,
                    onExpandedChange = { },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.online_search_hint)
                )
            }
        }

        val header = when {
            searching -> stringResource(R.string.online_searching)
            query.isBlank() && !provider.browseWithoutQuery -> stringResource(R.string.online_type_query)
            query.isBlank() -> stringResource(R.string.online_hot)
            else -> stringResource(R.string.online_results)
        }
        SmallTitle(text = header)

        when {
            tracks.isEmpty() -> {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val emptyText = when {
                        !searched -> stringResource(R.string.online_type_query)
                        searching -> stringResource(R.string.online_searching)
                        else -> stringResource(R.string.online_empty)
                    }
                    Text(text = emptyText, fontSize = 13.sp, color = c.onBackgroundVariant)
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)
                ) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            tracks.forEach { track ->
                                OnlineTrackRow(
                                    track = track,
                                    favorite = track.url in favoriteUrls,
                                    onClick = { onPlay(track) },
                                    onToggleFavorite = { onToggleFavorite(track) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 单条在线结果：标题 + 「歌手 · 附加信息 · 来源」，右侧星标收藏 */
@Composable
private fun OnlineTrackRow(
    track: OnlineTrack,
    favorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    SuperArrow(
        title = track.title,
        summary = trackSummary(track),
        onClick = onClick,
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        painter = painterResource(R.drawable.ic_star),
                        contentDescription = stringResource(
                            if (favorite) R.string.online_unfavorite else R.string.online_favorite
                        ),
                        modifier = Modifier.size(16.dp),
                        tint = if (favorite) c.primary else c.onBackgroundVariant.copy(alpha = 0.35f)
                    )
                }
            }
        }
    )
}

private fun trackSummary(track: OnlineTrack): String {
    val parts = ArrayList<String>(3)
    if (track.artist.isNotBlank()) parts += track.artist
    if (track.detail.isNotBlank()) parts += track.detail
    if (track.source.isNotBlank()) parts += track.source
    return if (parts.isEmpty()) track.url else parts.joinToString(" · ")
}
