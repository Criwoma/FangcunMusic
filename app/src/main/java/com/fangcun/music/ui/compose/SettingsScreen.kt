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
    turboSpeed: Boolean,
    onTurboSpeedChange: (Boolean) -> Unit,
    speakerGuard: Boolean,
    onSpeakerGuardChange: (Boolean) -> Unit,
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
                        painterResource(R.drawable.ic_prev),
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
            // ── 外观：一张 Card，内部多行 ──
            item { SmallTitle(text = "外观") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    // 0.10.5：MIMUX 风格开关已移除 —— 全局只有这一套风格，留着只会误导
                    SuperCheckbox(
                        title = "浅色",
                        checked = themeMode == 1,
                        onCheckedChange = { if (it) onThemeModeChange(1) }
                    )
                    SuperCheckbox(
                        title = "深色",
                        checked = themeMode == 2,
                        onCheckedChange = { if (it) onThemeModeChange(2) }
                    )
                    SuperCheckbox(
                        title = "跟随系统",
                        checked = themeMode == 0,
                        onCheckedChange = { if (it) onThemeModeChange(0) }
                    )
                }
            }

            // ── 播放器样式 ──
            item { SmallTitle(text = "播放器样式") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    // 0.10.5：三种样式改用下拉选择，避免在方屏上堆三行单选
                    MimuxDropdownRow(
                        title = "当前样式",
                        options = listOf("MIMUX 播放器", "iPod 转盘"),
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
                }
            }

            // ── 音乐管理 ──
            item { SmallTitle(text = "音乐管理") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = "在线电台",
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

            // （0.10.5：>8× 静音快进没有实际意义，实验性分组已移除，倍速只保留 0.5–8×）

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

/** 播放器样式：只剩 MIMUX / iPod（WMD3 已整页下线，历史值 0/1 都归到 MIMUX） */
private fun styleIndex(style: Int): Int =
    if (style == ThemeManager.STYLE_IPOD) 1 else 0

private fun styleValue(index: Int): Int =
    if (index == 1) ThemeManager.STYLE_IPOD else ThemeManager.STYLE_MIMUX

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
