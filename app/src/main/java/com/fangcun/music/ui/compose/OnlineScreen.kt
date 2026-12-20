package com.fangcun.music.ui.compose

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.online.OnlineCallback
import com.fangcun.music.data.online.OnlineProviderInfo
import com.fangcun.music.data.online.OnlineRuntime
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
 * 在线听歌页（0.11.0：真实下载扩展后才会出现）。
 *
 * 与 0.10.x 最大的变化：页面本身不再内置任何音源。
 * - 未安装：展示扩展说明、体积、音源列表与「下载并启用」按钮，下载进度是真实字节数；
 * - 已安装：音源筛选与结果来自 DexClassLoader 加载的扩展；
 * - 页面底部可卸载扩展，卸载后立即回到未安装状态，本地音乐不受影响。
 */
@Composable
fun OnlineScreen(
    onBack: () -> Unit,
    onPlay: (OnlineTrack) -> Unit
) {
    val c = MiuixTheme.colorScheme
    val context = LocalContext.current

    var installed by remember { mutableStateOf(OnlineRuntime.isInstalled(context)) }
    var installedVersion by remember { mutableIntStateOf(OnlineRuntime.status(context).version) }
    var providers by remember { mutableStateOf(OnlineRuntime.providers(context)) }

    var remote by remember { mutableStateOf<OnlineRuntime.Remote?>(null) }
    var remoteLoading by remember { mutableStateOf(!installed) }
    var remoteFailed by remember { mutableStateOf(false) }

    var installing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var installError by remember { mutableStateOf<String?>(null) }

    fun refreshRemote() {
        remoteLoading = true
        remoteFailed = false
        OnlineRuntime.fetchRemote { r ->
            remote = r
            remoteLoading = false
            remoteFailed = r == null
        }
    }

    // 未安装时进入页面就拉一次清单；已安装不打扰用户
    LaunchedEffect(installed) {
        if (!installed) refreshRemote()
    }

    fun startInstall() {
        val target = remote ?: return
        if (installing) return
        installing = true
        progress = 0f
        installError = null
        OnlineRuntime.install(
            context = context,
            remote = target,
            onProgress = { progress = it },
            onDone = { ok, message ->
                installing = false
                if (ok) {
                    installed = true
                    installedVersion = OnlineRuntime.status(context).version
                    providers = OnlineRuntime.providers(context)
                } else {
                    installError = message
                }
            }
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .pageBackground()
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

        AnimatedContent(
            targetState = installed,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                (fadeIn(tween(240)) + slideInVertically { it / 12 }) togetherWith
                    (fadeOut(tween(160)) + slideOutVertically { -it / 12 })
            },
            label = "onlinePhase"
        ) { ready ->
            if (ready) {
                BrowseContent(
                    providers = providers,
                    installedVersion = installedVersion,
                    onPlay = onPlay,
                    onUninstall = {
                        OnlineRuntime.uninstall(context)
                        installed = false
                        installedVersion = 0
                        providers = emptyList()
                        remote = null
                    }
                )
            } else {
                SetupContent(
                    remote = remote,
                    remoteLoading = remoteLoading,
                    remoteFailed = remoteFailed,
                    installing = installing,
                    progress = progress,
                    installError = installError,
                    onRetry = { refreshRemote() },
                    onInstall = { startInstall() }
                )
            }
        }
    }
}

/** 未安装：说明 + 真实下载按钮 + 字节级进度 */
@Composable
private fun SetupContent(
    remote: OnlineRuntime.Remote?,
    remoteLoading: Boolean,
    remoteFailed: Boolean,
    installing: Boolean,
    progress: Float,
    installError: String?,
    onRetry: () -> Unit,
    onInstall: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(220),
        label = "onlineDownloadProgress"
    )

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        text = stringResource(R.string.online_ext_title),
                        fontSize = 15.sp,
                        color = c.onBackground
                    )
                    Text(
                        text = stringResource(R.string.online_ext_intro),
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = c.onBackgroundVariant
                    )

                    // 音源列表：来自清单；清单没拉到时不显示假内容
                    val list = remote?.providers.orEmpty()
                    if (list.isNotEmpty()) {
                        Row(
                            Modifier.padding(top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            list.forEach { p ->
                                Text(
                                    text = p.name.removeSuffix("音乐"),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(c.primary.copy(alpha = 0.10f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 10.sp,
                                    color = c.primary
                                )
                            }
                        }
                    }

                    // 版本与体积：下载前就告诉用户要装多大
                    if (remote != null) {
                        Text(
                            text = stringResource(
                                R.string.online_ext_meta,
                                remote.version,
                                formatSize(remote.size)
                            ),
                            modifier = Modifier.padding(top = 10.dp),
                            fontSize = 11.sp,
                            color = c.onBackgroundVariant
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = onInstall,
                enabled = !installing && remote != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        installing -> stringResource(
                            R.string.online_ext_downloading,
                            (animatedProgress * 100).toInt()
                        )
                        remoteLoading -> stringResource(R.string.online_ext_manifest_loading)
                        else -> stringResource(R.string.online_ext_download)
                    },
                    fontSize = 14.sp,
                    color = c.onPrimary
                )
            }
        }

        // 进度条：真实字节数驱动，不做匀速假动画
        if (installing) {
            item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(c.onBackground.copy(alpha = 0.08f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(c.primary)
                    )
                }
            }
        }

        if (remoteFailed) {
            item {
                Column {
                    Text(
                        text = stringResource(R.string.online_ext_manifest_failed),
                        fontSize = 12.sp,
                        color = c.error,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Text(
                        text = stringResource(R.string.online_ext_retry),
                        modifier = Modifier
                            .padding(top = 6.dp, start = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        fontSize = 12.sp,
                        color = c.primary
                    )
                }
            }
        }

        item {
            AnimatedVisibility(
                visible = installError != null,
                enter = fadeIn(tween(180)) + slideInVertically { it / 6 },
                exit = fadeOut(tween(140))
            ) {
                Text(
                    text = installError.orEmpty(),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    fontSize = 12.sp,
                    color = c.error
                )
            }
        }

        item {
            Text(
                text = stringResource(R.string.online_note),
                modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
                fontSize = 10.sp,
                lineHeight = 15.sp,
                color = c.onBackgroundVariant.copy(alpha = 0.75f)
            )
        }
    }
}

/** 已安装：正常的搜索 / 推荐页，数据全部来自扩展 */
@Composable
private fun BrowseContent(
    providers: List<OnlineProviderInfo>,
    installedVersion: Int,
    onPlay: (OnlineTrack) -> Unit,
    onUninstall: () -> Unit
) {
    val context = LocalContext.current

    // null = 全部，非空 = 只看某一家（id 由扩展提供）
    var filter by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf(emptyList<OnlineTrack>()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var recommends by remember { mutableStateOf(emptyList<OnlineTrack>()) }
    var recommending by remember { mutableStateOf(true) }
    var recent by remember { mutableStateOf(OnlineStore.recent(context)) }
    var favorites by remember { mutableStateOf(OnlineStore.favorites(context)) }
    var confirmUninstall by remember { mutableStateOf(false) }

    val sourceIds = remember(filter) { filter?.let { listOf(it) } ?: emptyList() }

    fun play(track: OnlineTrack) {
        OnlineStore.addRecent(context, track)
        recent = OnlineStore.recent(context)
        onPlay(track)
    }

    // 推荐：进入页面 / 切换筛选时取一次
    LaunchedEffect(filter) {
        val bridge = OnlineRuntime.bridge(context) ?: return@LaunchedEffect
        recommending = true
        bridge.recommend(sourceIds, OnlineCallback { list ->
            recommends = list
            recommending = false
        })
    }

    // 搜索：防抖 450ms，迟到结果丢弃
    LaunchedEffect(filter, query) {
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
        OnlineRuntime.bridge(context)?.search(sourceIds, requested, OnlineCallback { list ->
            if (query == requested && filter == requestedFilter) {
                tracks = list
                searching = false
                searched = true
            }
        })
    }

    Column(Modifier.fillMaxSize()) {
        FilterRow(providers = providers, selected = filter, onSelect = { filter = it })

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
                        HintText(
                            if (!searched) stringResource(R.string.online_searching)
                            else stringResource(R.string.online_empty)
                        )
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

            // 扩展信息 + 卸载入口：放在最底部，正常使用时不会误触
            item {
                Spacer(Modifier.height(2.dp))
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = stringResource(R.string.online_ext_installed, installedVersion),
                        summary = stringResource(R.string.online_ext_uninstall_hint),
                        onClick = { confirmUninstall = true }
                    )
                }
            }
        }

        if (confirmUninstall) {
            MimuxDialog(
                title = stringResource(R.string.online_ext_uninstall_title),
                message = stringResource(R.string.online_ext_uninstall_body),
                confirmText = stringResource(R.string.online_ext_uninstall_confirm),
                dismissText = stringResource(android.R.string.cancel),
                onDismiss = { confirmUninstall = false },
                onConfirm = {
                    confirmUninstall = false
                    onUninstall()
                }
            )
        }
    }
}

/** 音源筛选：全部 + 扩展提供的音源，选中态用颜色缓动 */
@Composable
private fun FilterRow(
    providers: List<OnlineProviderInfo>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    if (providers.isEmpty()) return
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
        providers.forEach { provider ->
            FilterChip(
                text = provider.name.removeSuffix("音乐"),
                active = selected == provider.id,
                onClick = { onSelect(provider.id) }
            )
        }
    }
}

@Composable
private fun FilterChip(text: String, active: Boolean, onClick: () -> Unit) {
    val background by animateColorAsState(
        targetValue = if (active) MimuTheme.Primary else MimuTheme.CardSurface,
        animationSpec = tween(180),
        label = "onlineChipBg"
    )
    Text(
        text = text,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(background)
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

/** 体积展示：清单里的 size 为 0 时显示「未知」，不编造数字 */
private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "未知大小"
    bytes < 1024 -> "$bytes B"
    else -> "%.1f KB".format(bytes / 1024f)
}
