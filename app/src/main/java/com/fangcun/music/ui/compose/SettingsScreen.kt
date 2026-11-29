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
    mimuxSkin: Boolean,
    onSkinChange: (Boolean) -> Unit,
    themeMode: Int,
    onThemeModeChange: (Int) -> Unit,
    playerStyle: Int,
    onPlayerStyleChange: (Int) -> Unit,
    backdropEnabled: Boolean,
    onBackdropEnabledChange: (Boolean) -> Unit,
    backdropLevel: String,
    onBackdropLevelClick: () -> Unit,
    sleepLabel: String,
    onSleepClick: () -> Unit,
    resumeEnabled: Boolean,
    onResumeChange: (Boolean) -> Unit,
    trashCount: Int,
    onOpenTrash: () -> Unit,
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
                    SuperSwitch(
                        title = "MIMUX 风格",
                        summary = "澎湃 OS 浅色玻璃观感",
                        checked = mimuxSkin,
                        onCheckedChange = onSkinChange
                    )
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
                    SuperCheckbox(
                        title = "WMD3 弧形",
                        summary = "波浪进度环 + 中心时间",
                        checked = playerStyle == 0,
                        onCheckedChange = { if (it) onPlayerStyleChange(0) }
                    )
                    SuperCheckbox(
                        title = "iPod 转盘",
                        summary = "经典点击转盘",
                        checked = playerStyle == 2,
                        onCheckedChange = { if (it) onPlayerStyleChange(2) }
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
                    SuperArrow(
                        title = "模糊程度",
                        summary = backdropLevel,
                        onClick = onBackdropLevelClick
                    )
                }
            }

            // ── 播放控制 ──
            item { SmallTitle(text = "播放控制") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = "睡眠定时",
                        summary = sleepLabel,
                        onClick = onSleepClick
                    )
                    SuperSwitch(
                        title = "启动时恢复上次播放",
                        summary = "定位到上次曲目与进度，不自动播放",
                        checked = resumeEnabled,
                        onCheckedChange = onResumeChange
                    )
                }
            }

            // ── 音乐管理 ──
            item { SmallTitle(text = "音乐管理") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = "回收站",
                        summary = "$trashCount 首",
                        onClick = onOpenTrash
                    )
                }
            }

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
