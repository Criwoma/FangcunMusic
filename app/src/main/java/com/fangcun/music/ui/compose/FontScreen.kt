package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fangcun.music.R
import com.fangcun.music.data.FontStore
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

/**
 * 字体页（0.10.6 新增）。
 *
 * 结构沿用设置页的 MIMUX 范式：一个分区标题 + 一张 Card + 卡内多行官方行控件。
 * 三个分区按「用户此刻关心什么」排序：
 *   1. 当前字体 —— 现在用的是什么、怎么恢复默认；
 *   2. 已下载 / 已导入 —— 导入入口 + 本机已存在的字体（点即应用，尾按钮删除）；
 *   3. 可下载 —— 内置清单，点即下载，下载中可取消，失败可重试。
 *
 * 状态全部由宿主 [com.fangcun.music.ui.FontActivity] 持有：
 * 这个 Composable 不碰线程、不碰文件，只负责画 —— 便于在无 Context 的预览里复用，
 * 也避免重组时重复触发 IO。
 *
 * @param currentName      当前字体展示名（空串表示系统默认）
 * @param currentPath      当前字体文件绝对路径（用于给行打「使用中」标记，可为空）
 * @param installed        本机字体（已下载 + 已导入）
 * @param downloadables    内置可下载清单
 * @param downloads        按 item.id 索引的下载进度/错误
 * @param importing        是否正在导入（导入期间按钮置灰文案）
 */
@Composable
fun FontScreen(
    currentName: String,
    currentPath: String?,
    installed: List<FontStore.LocalFont>,
    downloadables: List<FontStore.FontItem>,
    downloads: Map<String, FontStore.DownloadState>,
    importing: Boolean,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onApply: (FontStore.LocalFont) -> Unit,
    onDelete: (FontStore.LocalFont) -> Unit,
    onDownload: (FontStore.FontItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onResetFont: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    // 先取到普通 String：ifBlank 的 lambda 不是 Composable 上下文，里面不能调 stringResource
    val defaultName = stringResource(R.string.font_default_name)

    Column(
        Modifier
            .fillMaxSize()
            .pageBackground()
    ) {
        SmallTopAppBar(
            title = stringResource(R.string.font_page_title),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_back_arrow),
                        contentDescription = stringResource(R.string.font_page_title),
                        modifier = Modifier.size(20.dp),
                        tint = c.onBackground
                    )
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp)
        ) {
            // ── 当前字体 ──
            item { SmallTitle(text = stringResource(R.string.font_section_current)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = currentName.ifBlank { defaultName },
                        summary = stringResource(R.string.font_current_hint),
                        onClick = {}
                    )
                    // 只有用了自定义字体才给「恢复默认」，避免默认状态下多一行无意义选项
                    if (currentPath != null) {
                        SuperArrow(
                            title = stringResource(R.string.font_reset),
                            onClick = onResetFont
                        )
                    }
                }
            }

            // ── 已下载 / 已导入 ──
            item { SmallTitle(text = stringResource(R.string.font_section_installed)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = stringResource(R.string.font_import),
                        summary = if (importing) {
                            stringResource(R.string.font_importing)
                        } else {
                            stringResource(R.string.font_import_summary)
                        },
                        // 导入期间不重复拉起选择器，避免并发拷贝同名文件
                        onClick = { if (!importing) onImport() }
                    )
                }
            }

            if (installed.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.font_installed_empty),
                        modifier = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 6.dp),
                        style = MimuTheme.body(11.sp, c.onBackgroundVariant)
                    )
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        installed.forEach { local ->
                            LocalFontRow(
                                local = local,
                                inUse = local.file.absolutePath == currentPath,
                                onApply = { onApply(local) },
                                onDelete = { onDelete(local) }
                            )
                        }
                    }
                }
            }

            // ── 可下载 ──
            item { SmallTitle(text = stringResource(R.string.font_section_available)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    downloadables.forEach { item ->
                        val local = installed.firstOrNull { it.builtinId == item.id }
                        val state = downloads[item.id]
                        val inUse = local != null && local.file.absolutePath == currentPath
                        DownloadRow(
                            item = item,
                            state = state,
                            downloaded = local != null,
                            inUse = inUse,
                            onClick = {
                                when {
                                    // 已下载：点一下直接应用
                                    local != null -> onApply(local)
                                    // 下载中：忽略点击，只能点尾部取消
                                    state != null && state.running -> Unit
                                    // 未下载 / 失败重试
                                    else -> onDownload(item)
                                }
                            },
                            onCancel = { onCancelDownload(item.id) }
                        )
                    }
                }
            }
        }
    }
}

/** 本机已有字体的一行：点应用，尾按钮删除 */
@Composable
private fun LocalFontRow(
    local: FontStore.LocalFont,
    inUse: Boolean,
    onApply: () -> Unit,
    onDelete: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val source = when {
        inUse -> stringResource(R.string.font_in_use)
        local.builtinId != null -> stringResource(R.string.font_downloaded)
        else -> stringResource(R.string.font_imported_source)
    }
    SuperArrow(
        title = local.displayName,
        summary = source + " · " + formatSize(local.file.length()),
        onClick = onApply,
        endActions = {
            IconButton(onClick = onDelete) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.font_delete),
                    modifier = Modifier.size(15.dp),
                    tint = c.error
                )
            }
        }
    )
}

/**
 * 可下载字体的一行。
 *
 * 作者、许可证、体积都必须展示（OFL 要求随字体保留作者与许可信息），
 * 但方屏宽度有限：标题行只放状态 + 作者 + 体积，许可证单独一行小字，
 * 保证不会被 ellipsize 吃掉。
 */
@Composable
private fun DownloadRow(
    item: FontStore.FontItem,
    state: FontStore.DownloadState?,
    downloaded: Boolean,
    inUse: Boolean,
    onClick: () -> Unit,
    onCancel: () -> Unit
) {
    val c = MiuixTheme.colorScheme
    val sizeText = formatSize(item.sizeBytes)
    val meta = stringResource(R.string.font_meta, item.author, sizeText)
    // 单独取出来，避免在 when 分支里对可空属性做智能转换
    val stateError = state?.error

    val summary = when {
        inUse -> stringResource(R.string.font_in_use) + " · " + meta
        stateError != null -> stringResource(R.string.font_download_fail, stateError)
        state != null && state.running ->
            if (state.progress >= 0) {
                stringResource(R.string.font_downloading, state.progress)
            } else {
                stringResource(R.string.font_downloading_unknown)
            }
        downloaded -> stringResource(R.string.font_downloaded) + " · " + meta
        else -> stringResource(R.string.font_download) + " · " + meta
    }

    Column {
        SuperArrow(
            title = item.name,
            summary = summary,
            onClick = onClick,
            endActions = {
                // 只有「正在下载」才显示取消；下载完成后的删除走「已下载」分区同一入口
                if (state != null && state.running) {
                    IconButton(onClick = onCancel) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.font_cancel),
                            modifier = Modifier.size(15.dp),
                            tint = c.error
                        )
                    }
                }
            }
        )

        Text(
            text = stringResource(R.string.font_license_line, item.license),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 6.dp),
            style = MimuTheme.body(10.sp, c.onBackgroundVariant)
        )

        if (state != null && state.running) {
            FontProgressBar(
                progress = state.progress,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            )
        }
    }
}

/**
 * 细进度条（自绘 3dp 圆角条）。
 *
 * 不引 miuix 的进度控件：0.8.8 里进度条参数表带内联类，离线环境无法校对；
 * 这里两行 Box 足够，观感也与 HyperOS 一致。
 * progress < 0 表示服务器没给长度：画一小段固定长度的条表示「在动」。
 */
@Composable
private fun FontProgressBar(progress: Int, modifier: Modifier = Modifier) {
    val c = MiuixTheme.colorScheme
    val fraction = when {
        progress < 0 -> 0.28f
        else -> (progress / 100f).coerceIn(0f, 1f)
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(c.secondaryContainer)
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction)
                .background(c.primary)
        )
    }
}

/** 体积展示：>1MB 用 MB 保留一位小数，否则用 KB */
private fun formatSize(bytes: Long): String = when {
    bytes <= 0L -> "—"
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    else -> String.format(Locale.US, "%d KB", (bytes / 1024L).coerceAtLeast(1L))
}
