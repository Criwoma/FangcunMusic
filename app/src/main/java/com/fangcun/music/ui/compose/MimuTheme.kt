package com.fangcun.music.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * MIMUX 官方控件主题封装（0.10.3）。
 *
 * 为什么需要它：miuix 的组件（Card / SmallTitle / Button / Switch ...）都从
 * `MiuixTheme.colorScheme` 取色，必须用 `MiuixTheme { }` 包住整棵 Compose 树，
 * 否则取到的是默认色板、观感不对。
 *
 * ★ 0.10.4 修复「繁体字变方块」（真机实测的真 bug）：
 *   目标设备的 /system/fonts/NotoSansCJK-Regular.ttc 只注册了 **400 字重**，
 *   而 `sans-serif` 家族里只有 Roboto（无 CJK 字形）。
 *   当文本用 FontWeight.Medium(500) / Bold(700) 时，系统在 500/700 里
 *   找不到带中文的字体，回退到 Roboto → `師 / 東 / 鳳` 等字显示成 □。
 *
 *   修法：全局默认字体统一走 **Normal(400)**，需要强调时改用颜色/字号，
 *   不再用字重。这样任何生僻字、繁体字都能命中 CJK 字库。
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
     * 全局字体：只声明 400 字重。
     * 显式给 `FontFamily.SansSerif` + Normal，确保走系统 CJK 回退链的 400 档。
     */
    val AppFontFamily: FontFamily = FontFamily.SansSerif

    /** 中文安全的基础文本样式：永远 400，靠颜色/字号做层次 */
    fun body(size: androidx.compose.ui.unit.TextUnit, color: Color, lineHeight: androidx.compose.ui.unit.TextUnit? = null) =
        TextStyle(
            fontFamily = AppFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = size,
            color = color,
            lineHeight = lineHeight ?: size
        )

    /**
     * 在 Compose 树外层套 MIMUX 官方主题。
     * 色键只覆盖与 HyperOS 观感强相关的几个，其余沿用官方 lightColorScheme。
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
        // 0.10.5：真机 368×448 / 184dpi 上 14sp 正文偏小，全局把字体放大约 18%。
        // 只放大 fontScale、不动 density —— dp 布局与触控区域保持原样，
        // 行高由 Compose 文本测量自适应撑开，不需要逐页改字号。
        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(baseDensity.density, baseDensity.fontScale * 1.18f)
        ) {
            MiuixTheme(colors = colors) { content() }
        }
    }
}