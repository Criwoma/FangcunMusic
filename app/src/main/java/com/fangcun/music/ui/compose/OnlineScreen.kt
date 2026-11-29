package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.fangcun.music.data.online.OnlineExtension
import com.fangcun.music.data.online.OnlineProvider
import com.fangcun.music.data.online.OnlineProviders
import com.fangcun.music.data.online.RadioBrowserApi
import com.fangcun.music.data.online.Station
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
 * 在线电台页（0.10.6 新增，MIMUX 观感）。
 *
 * 两种状态：
 * ① 未启用：说明「在线电台是什么、音源从哪来」+ 4 个音源列表 + 「下载并启用」按钮；
 * ② 已启用：搜索框 + 电台列表，点一行即播放。
 *
 * 搜索做成输入后防抖（450ms）自动请求，手表屏幕小，少一次「点搜索」就少一次误触。
 */
@Composable
fun OnlineScreen(
    onBack: () -> Unit,
    onPlay: (Station) -> Unit
) {
    val c = MiuixTheme.colorScheme
    val context = LocalContext.current

    // 扩展开关：以偏好为准，启用成功后立即刷新本页（不用重启 Activity）
    var enabled by remember { mutableStateOf(OnlineExtension.isEnabled(context)) }
    var enabling by remember { mutableStateOf(false) }
    var enableFailed by remember { mutableStateOf(false) }

    // 0.10.6：0 = 数据源选择，1 = 已进入 Radio Browser；每次重新进入页面都回到 0
    var mode by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var stations by remember { mutableStateOf(emptyList<Station>()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    // 启用后：输入防抖 450ms 再请求；首次进入用空关键词取「热门电台」
    LaunchedEffect(enabled, query) {
        if (!enabled) return@LaunchedEffect
        searching = true
        delay(450)
        val requested = query
        RadioBrowserApi.search(requested) { list ->
            // 迟到的旧结果直接丢弃，避免快速输入时列表来回跳
            if (requested == query) {
                stations = list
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
                IconButton(onClick = { if (mode == 1) mode = 0 else onBack() }) {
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
        } else if (mode == 0) {
            // 已启用也先到数据源选择；点对应源才进入，退出再进还是这里
            SourceList(
                onOpenRadio = { mode = 1 },
                onOpenSoon = {
                    android.widget.Toast.makeText(
                        context,
                        "该数据源即将支持",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            )
        } else {
            EnabledContent(
                query = query,
                onQueryChange = { query = it },
                stations = stations,
                searching = searching,
                searched = searched,
                onPlay = onPlay
            )
        }
    }
}

/** 已启用：数据源选择（每次进入先到这里，点对应源才进入） */
@Composable
private fun SourceList(onOpenRadio: () -> Unit, onOpenSoon: () -> Unit) {
    val c = MiuixTheme.colorScheme
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { SmallTitle(text = stringResource(R.string.online_providers)) }
        item {
            Card(Modifier.fillMaxWidth()) {
                OnlineProviders.ALL.forEachIndexed { index, provider ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { if (index == 0) onOpenRadio() else onOpenSoon() }
                    ) {
                        ProviderRow(provider)
                    }
                }
            }
        }
        item {
            Text(
                text = "点数据源进入；网络电台由 Radio Browser 提供，其余源会陆续接入。",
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
                    ProviderRow(provider)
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

/** 单个音源：名称 + 说明/许可，右侧标注「已接入 / 即将支持」 */
@Composable
private fun ProviderRow(provider: OnlineProvider) {
    val c = MiuixTheme.colorScheme
    SuperArrow(
        title = provider.name,
        summary = provider.desc + " · " + provider.license,
        onClick = {},
        endActions = {
            Text(
                text = if (provider.available) {
                    stringResource(R.string.online_available)
                } else {
                    stringResource(R.string.online_coming_soon)
                },
                fontSize = 11.sp,
                color = if (provider.available) c.primary else c.onBackgroundVariant
            )
        }
    )
}

/** 已启用：搜索框 + 结果列表 */
@Composable
private fun EnabledContent(
    query: String,
    onQueryChange: (String) -> Unit,
    stations: List<Station>,
    searching: Boolean,
    searched: Boolean,
    onPlay: (Station) -> Unit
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
            query.isBlank() -> stringResource(R.string.online_hot)
            else -> stringResource(R.string.online_results)
        }
        SmallTitle(text = header)

        when {
            stations.isEmpty() -> {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (searched && !searching) {
                            stringResource(R.string.online_empty)
                        } else {
                            stringResource(R.string.online_searching)
                        },
                        fontSize = 13.sp,
                        color = c.onBackgroundVariant
                    )
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)
                ) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            stations.forEach { station ->
                                StationRow(station = station, onClick = { onPlay(station) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 单个电台：名称 + 「地区 · 标签」，右侧音符图标（favicon 省略，避免额外图片依赖） */
@Composable
private fun StationRow(station: Station, onClick: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val country = station.country.ifBlank { stringResource(R.string.online_unknown_country) }
    val tagText = station.tags
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString(" ")
    val summary = if (tagText.isEmpty()) country else "$country · $tagText"

    SuperArrow(
        title = station.name,
        summary = summary,
        onClick = onClick,
        endActions = {
            Icon(
                painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = c.primary
            )
        }
    )
}
