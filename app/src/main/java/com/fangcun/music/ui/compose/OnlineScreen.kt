package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.online.OnlineAggregator
import com.fangcun.music.data.online.OnlineExtension
import com.fangcun.music.data.online.OnlineKind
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
 * 在线听歌页（0.10.6 新增，0.10.8 改为三家国内源聚合）。
 *
 * 页面结构：
 * - 顶部「全部 / 网易云 / 酷狗 / 酷我」筛选，默认全部；
 * - 搜索框为空时显示最近播放、收藏，以及三家网页端的热歌/新歌推荐；
 * - 输入关键词后并发搜索所选音源，结果按来源轮询混排；
 * - 每一行都能收藏，起播即写入最近播放。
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

    // null = 全部，非空 = 只看某一家
    var filter by remember { mutableStateOf<OnlineKind?>(null) }
    var query by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf(emptyList<OnlineTrack>()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var recommends by remember { mutableStateOf(emptyList<OnlineTrack>()) }
    var recommending by remember { mutableStateOf(true) }
    var recent by remember { mutableStateOf(OnlineStore.recent(context)) }
    var favorites by remember { mutableStateOf(OnlineStore.favorites(context)) }

    val sourceKinds = remember(filter) {
        filter?.let { listOf(it) } ?: OnlineAggregator.allKinds
    }

    // 起播即记录最近播放，并立即刷新本页的「最近播放」分组
    fun play(track: OnlineTrack) {
        OnlineStore.addRecent(context, track)
        recent = OnlineStore.recent(context)
        onPlay(track)
    }

    // 推荐：进入页面 / 切换筛选时从三家网页端取一次
    LaunchedEffect(enabled, filter) {
        if (!enabled) return@LaunchedEffect
        recommending = true
        OnlineAggregator.recommend(sourceKinds) { list ->
            recommends = list
            recommending = false
        }
    }

    // 搜索：输入防抖 450ms，切换筛选 / 清空关键词时重新处理
    LaunchedEffect(enabled, filter, query) {
        if (!enabled) return@LaunchedEffect
        if (query.isBlank()) {
            searching = false
            searched = false
            tracks = emptyList()
            return@LaunchedEffect
        }
        searching = true
        delay(450)
        val requested = query
        val requestedFilter = filter
        OnlineAggregator.search(sourceKinds, requested) { list ->
            // 迟到的旧结果直接丢弃，避免快速输入 / 切换筛选时列表来回跳
            if (query == requested && filter == requestedFilter) {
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
            title = stringResource(R.string.online_title),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_back_arrow),
                        contentDescription = stringResource(R.string.online_back),
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        if (!enabled) {
            DisabledContent(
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
        } else {
            FilterRow(selected = filter, onSelect = { filter = it })

        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)) {
            Card(Modifier.fillMaxWidth()) {
                InputField(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = { },
                    expanded = true,
                    onExpandedChange = { },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.online_search_hint)
                )
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (query.isBlank()) {
                if (recent.isNotEmpty()) {
                    item { SmallTitle(text = stringResource(R.string.online_recent)) }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            recent.take(6).forEach { track ->
                                OnlineTrackRow(
                                    track = track,
                                    favorite = favorites.any { it.url == track.url },
                                    onClick = { play(track) },
                                    onToggleFavorite = {
                                        OnlineStore.toggleFavorite(context, track)
                                        favorites = OnlineStore.favorites(context)
                                    }
                                )
                            }
                        }
                    }
                }

                if (favorites.isNotEmpty()) {
                    item { SmallTitle(text = stringResource(R.string.online_favorites)) }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            // 首页只列最近收藏的 20 条：全部展开在 1.8GB 的表上太重
                            favorites.take(20).forEach { track ->
                                OnlineTrackRow(
                                    track = track,
                                    favorite = true,
                                    onClick = { play(track) },
                                    onToggleFavorite = {
                                        OnlineStore.toggleFavorite(context, track)
                                        favorites = OnlineStore.favorites(context)
                                    }
                                )
                            }
                        }
                    }
                }

                item { SmallTitle(text = stringResource(R.string.online_recommend)) }
                when {
                    recommends.isNotEmpty() -> item {
                        Card(Modifier.fillMaxWidth()) {
                            recommends.forEach { track ->
                                OnlineTrackRow(
                                    track = track,
                                    favorite = favorites.any { it.url == track.url },
                                    onClick = { play(track) },
                                    onToggleFavorite = {
                                        OnlineStore.toggleFavorite(context, track)
                                        favorites = OnlineStore.favorites(context)
                                    }
                                )
                            }
                        }
                    }

                    recommending -> item {
                        HintText(stringResource(R.string.online_recommending))
                    }

                    else -> item {
                        HintText(stringResource(R.string.online_recommend_empty))
                    }
                }
            } else {
                item {
                    SmallTitle(
                        text = stringResource(
                            if (searching) R.string.online_searching else R.string.online_results
                        )
                    )
                }

                if (tracks.isEmpty()) {
                    item {
                        val emptyText = when {
                            !searched -> stringResource(R.string.online_searching)
                            else -> stringResource(R.string.online_empty)
                        }
                        HintText(emptyText)
                    }
                } else {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            tracks.forEach { track ->
                                OnlineTrackRow(
                                    track = track,
                                    favorite = favorites.any { it.url == track.url },
                                    onClick = { play(track) },
                                    onToggleFavorite = {
                                        OnlineStore.toggleFavorite(context, track)
                                        favorites = OnlineStore.favorites(context)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/** 音源筛选：全部 / 网易云 / 酷狗 / 酷我 */
@Composable
private fun FilterRow(selected: OnlineKind?, onSelect: (OnlineKind?) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            text = stringResource(R.string.online_all),
            active = selected == null,
            onClick = { onSelect(null) }
        )
        OnlineProviders.ALL.forEach { provider ->
            FilterChip(
                text = provider.name.removeSuffix("音乐"),
                active = selected == provider.kind,
                onClick = { onSelect(provider.kind) }
            )
        }
    }
}

@Composable
private fun FilterChip(text: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) MimuTheme.Primary else MimuTheme.CardSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = MimuTheme.body(10.sp, if (active) Color.White else MimuTheme.TextSecondary)
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        fontSize = 12.sp,
        color = MiuixTheme.colorScheme.onBackgroundVariant,
        textAlign = TextAlign.Center
    )
}

/** 未启用：功能说明 + 启用按钮 */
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
                    Text(
                        stringResource(R.string.online_note),
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 11.sp,
                        color = c.onBackgroundVariant
                    )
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

/** 单条在线结果：标题 + 「歌手 · 专辑 · 来源」，右侧星标收藏 */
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
