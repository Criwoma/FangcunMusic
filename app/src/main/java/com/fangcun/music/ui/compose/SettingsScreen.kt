package com.fangcun.music.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.fangcun.music.R
import com.fangcun.music.ui.ThemeManager
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.SuperCheckbox
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 设置页（0.10.3 · 全部使用 miuix 官方控件）。
 *
 * ★ 结构对齐 HyperOS 设置页的真实范式：
 *   每一「组」是 **一个 Card 容器**，组内多行用官方行控件连续排列，行间由
 *   组件自带的细分隔线分隔 —— 不是每行一张卡片。上一版给每行包了 Card，
 *   导致每个选项都成了独立圆角块，观感与系统设置完全不像。
 *
 * 行控件（全部官方）：
 *   - `SuperArrow`    ：可点击跳转行（回收站 / 使用指南 / 值选择）
 *   - `SuperSwitch`   ：开关行（MIMUX 风格 / 模糊背景 / 断点续播）
 *   - `SuperCheckbox` ：单选行（深浅色 / 播放器样式）
 *
 * 返回键：顶栏左上角固定一个（用户要求「应用内增加返回键」）。
 */
@Composable
fun SettingsScreen(
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    playerStyle: Int,
    onPlayerStyleChange: (Int) -> Unit,
    backdropEnabled: Boolean,
    onBackdropEnabledChange: (Boolean) -> Unit,
    backdropRadius: Int,
    onBackdropRadiusChange: (Int) -> Unit,
    sleepMinutes: Int,
    onSleepMinutesChange: (Int) -> Unit,
    coverFlowSkipSingleAlbum: Boolean,
    onCoverFlowSkipSingleAlbumChange: (Boolean) -> Unit,
    speakerGuard: Boolean,
    onSpeakerGuardChange: (Boolean) -> Unit,
    volumeStep: Int,
    onVolumeStepChange: (Int) -> Unit,
    resumeEnabled: Boolean,
    onResumeChange: (Boolean) -> Unit,
    trashCount: Int,
    onOpenTrash: () -> Unit,
    onOpenOnline: () -> Unit,
    onOpenFonts: () -> Unit,
    versionName: String,
    updateSummary: String,
    onCheckUpdate: () -> Unit,
    onOpenLicense: () -> Unit,
    onBack: () -> Unit,
    onOpenGuide: () -> Unit
) {
    val c = MiuixTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
    ) {
        SmallTopAppBar(
            title = "设置",
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_back_arrow),
                        contentDescription = "返回",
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
            // ── 外观（0.10.6：只保留浅色，整组移除，不再让用户选深浅/跟随系统）──

            // ── 播放器样式 ──
            item { SmallTitle(text = "播放器样式") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    // 0.10.5：三种样式改用下拉选择，避免在方屏上堆三行单选
                    // 0.10.7：加回第三项 —— Cover Flow（iOS 6 同款 3D 封面墙）
                    MimuxDropdownRow(
                        title = "当前样式",
                        options = listOf("MIMUX 播放器", "iPod 转盘", "Cover Flow"),
                        selectedIndex = styleIndex(playerStyle),
                        onSelect = { onPlayerStyleChange(styleValue(it)) }
                    )
                }
            }

            // ── 封面背景 ──
            item { SmallTitle(text = "封面背景") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperSwitch(
                        title = "模糊封面背景",
                        summary = "用当前歌曲封面模糊后作为播放页背景",
                        checked = backdropEnabled,
                        onCheckedChange = onBackdropEnabledChange
                    )
                    MimuxDropdownRow(
                        title = "模糊程度",
                        options = listOf("轻", "标准", "重"),
                        selectedIndex = backdropIndex(backdropRadius),
                        onSelect = { onBackdropRadiusChange(backdropValue(it)) }
                    )
                }
            }

            // ── 播放控制 ──
            item { SmallTitle(text = "播放控制") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    // 0.10.5：档位改用下拉，比「点一下轮一档」更直观
                    MimuxDropdownRow(
                        title = "睡眠定时",
                        options = listOf("关闭", "15 分钟", "30 分钟", "60 分钟"),
                        selectedIndex = sleepIndex(sleepMinutes),
                        onSelect = { onSleepMinutesChange(sleepValue(it)) }
                    )
                    SuperSwitch(
                        title = "启动时恢复上次播放",
                        summary = "定位到上次曲目与进度，不自动播放",
                        checked = resumeEnabled,
                        onCheckedChange = onResumeChange
                    )
                    // 0.10.8：Cover Flow 的单曲专辑切歌（默认开启）
                    SuperSwitch(
                        title = "单曲专辑自动跳下一张",
                        summary = "Cover Flow 里专辑只有一首歌时，下一首会切到相邻专辑",
                        checked = coverFlowSkipSingleAlbum,
                        onCheckedChange = onCoverFlowSkipSingleAlbumChange
                    )
                }
            }

            // ── 音量（0.10.5）──
            item { SmallTitle(text = "音量") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperSwitch(
                        title = "扬声器保护",
                        summary = "外放时默认 50%，避免长时间高音量损伤喇叭",
                        checked = speakerGuard,
                        onCheckedChange = onSpeakerGuardChange
                    )
                    // 0.10.6：音量滑杆的细度（1% 最细，默认 7%）
                    MimuxDropdownRow(
                        title = "音量细度",
                        options = listOf("1%", "2%", "5%", "7%", "10%"),
                        selectedIndex = volumeStepIndex(volumeStep),
                        onSelect = { onVolumeStepChange(com.fangcun.music.player.AppVolume.STEP_OPTIONS[it]) }
                    )
                }
            }

            // ── 音乐管理 ──
            item { SmallTitle(text = "音乐管理") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = "在线听歌",
                        summary = "网络电台 · Radio Browser（扩展）",
                        onClick = onOpenOnline
                    )
                    SuperArrow(
                        title = "字体",
                        summary = "导入 TTF / 下载中文字体",
                        onClick = onOpenFonts
                    )
                    SuperArrow(
                        title = "回收站",
                        summary = "$trashCount 首",
                        onClick = onOpenTrash
                    )
                }
            }

            // （倍速不在这里露出入口：0.10.5 移除了「实验性」分组，>4× 静音快进没有实际意义；
            //  0.10.6 又把上限从 8× 收到 4×，倍速只在播放页的 SpeedSheet 里调。）

            // ── 关于 ──
            item { SmallTitle(text = "关于") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = "检查更新",
                        summary = updateSummary,
                        onClick = onCheckUpdate
                    )
                    SuperArrow(title = "版本", summary = versionName, onClick = {})
                    SuperArrow(title = "开源许可", summary = "GPL-3.0 · 禁止商用", onClick = onOpenLicense)
                    SuperArrow(title = "使用指南", onClick = onOpenGuide)
                }
            }
        }
    }
}

// ── 0.10.5：下拉控件的取值映射 ─────────────────────────────────────────────
// 偏好里存的是真实值（样式码 / 模糊半径 / 分钟数），下拉只认索引；
// 互转集中在这里，Activity 与界面都不用各自记一套。

/**
 * 播放器样式索引：MIMUX 0 / iPod 1 / Cover Flow 2。
 * WMD3 已整页下线，历史值 0、1 都归到 MIMUX（索引 0）。
 */
private fun styleIndex(style: Int): Int = when (style) {
    ThemeManager.STYLE_IPOD -> 1
    ThemeManager.STYLE_COVERFLOW -> 2
    else -> 0
}

private fun volumeStepIndex(step: Int): Int =
    com.fangcun.music.player.AppVolume.STEP_OPTIONS.indexOf(step).takeIf { it >= 0 } ?: 3

private fun styleValue(index: Int): Int = when (index) {
    1 -> ThemeManager.STYLE_IPOD
    2 -> ThemeManager.STYLE_COVERFLOW
    else -> ThemeManager.STYLE_MIMUX
}

/** 模糊档位：轻 6 / 标准 12 / 重 20 */
private fun backdropIndex(radius: Int): Int = when {
    radius <= 8 -> 0
    radius >= 16 -> 2
    else -> 1
}

private fun backdropValue(index: Int): Int = when (index) {
    0 -> 6
    2 -> 20
    else -> 12
}

/** 睡眠档位：关闭 / 15 / 30 / 60 分钟 */
private fun sleepIndex(minutes: Int): Int = when {
    minutes <= 0 -> 0
    minutes <= 20 -> 1
    minutes <= 45 -> 2
    else -> 3
}

private fun sleepValue(index: Int): Int = when (index) {
    1 -> 15
    2 -> 30
    3 -> 60
    else -> 0
}
