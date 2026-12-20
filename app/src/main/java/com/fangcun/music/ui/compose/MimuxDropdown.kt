package com.fangcun.music.ui.compose

import androidx.compose.runtime.Composable
import top.yukonga.miuix.kmp.extra.WindowDropdown

/**
 * MIMUX 下拉选择行（0.11.6 起改为 miuix 官方 [WindowDropdown]）。
 *
 * 之前自己用「官方 SuperArrow 行 + Compose Dialog 列表」拼，是因为 0.8.8 的
 * SuperDropdown 依赖 Scaffold 里的 MiuixPopupHost，而播放页/列表页没有 miuix Scaffold。
 * 窗口级的 [WindowDropdown] 不依赖 Scaffold，行本体与弹层都是官方实现，
 * 选中态、箭头、弹层动效与设置页其它官方控件完全一致。
 */
@Composable
fun MimuxDropdownRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    WindowDropdown(
        items = options,
        selectedIndex = selectedIndex,
        title = title,
        onSelectedIndexChange = { onSelect(it) }
    )
}
