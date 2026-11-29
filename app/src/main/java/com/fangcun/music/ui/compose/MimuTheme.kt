package com.fangcun.music.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * MIMUX 官方控件主题封装（0.10.3）。
 *
 * 为什么需要它：miuix 的组件（Card / SmallTitle / Button / Switch ...）都从
 * `MiuixTheme.colorScheme` 取色，必须用 `MiuixTheme { }` 包住整棵 Compose 树，
 * 否则取到的是默认色板、观感不对。
 *
 * 色板对齐 HyperOS 设置页（与项目既有的 colors_mimux.xml 同源）：
 * 页面底 #F2F3F5 / 卡片纯白 / 主色 #3482FF。
 */
object MimuTheme {

    /** 主色：HyperOS 蓝，与 View 体系里的 mimux_primary 完全一致 */
    val Primary = Color(0xFF3482FF)
    val PrimaryVariant = Color(0xFF4E93FF)
    val PageBackground = Color(0xFFF2F3F5)
    val CardSurface = Color(0xFFFFFFFF)
    val TextPrimary = Color(0xFF0F0F10)
    val TextSecondary = Color(0xFF3C3C43)

    /**
     * 在 Compose 树外层套 MIMUX 官方主题。
     * 只覆盖必要色键：miuix 的 Colors 字段很多，全部手写容易与版本漂移，
     * 因此以官方 lightColorScheme() 为基底，只改与 HyperOS 观感强相关的几个。
     */
    @Composable
    fun Wrap(content: @Composable () -> Unit) {
        val base = lightColorScheme()
        val colors = base.copy(
            primary = Primary,
            primaryVariant = PrimaryVariant,
            onPrimary = Color.White,
            // miuix 的次要按钮拿 secondary 当底色；必须是浅色，否则手表上是一块深灰
            secondary = Color(0xFFDCE2EA),
            onSecondary = TextPrimary,
            secondaryContainer = Color(0xFFF0F1F3),
            background = PageBackground,
            surface = CardSurface
        )
        MiuixTheme(colors = colors) { content() }
    }
}
