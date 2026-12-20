package com.fangcun.music.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import com.fangcun.music.data.FontStore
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

    /**
     * 页面背景渐变（0.11.2）。
     *
     * 整屏一块死灰在方屏上会显得很平：顶部略亮、向下过渡到标准页面灰，
     * 给标题区一点「被照亮」的层次，卡片仍然靠纯白与它拉开对比。
     */
    val PageGradient: Brush
        @Composable get() = Brush.verticalGradient(
            0f to Color(0xFFFFFFFF),
            0.32f to Color(0xFFF8F9FB),
            1f to PageBackground
        )
    val TextPrimary = Color(0xFF0F0F10)
    val TextSecondary = Color(0xFF3C3C43)

    /**
     * 全局字体：只声明 400 字重。
     * 显式给 `FontFamily.SansSerif` + Normal，确保走系统 CJK 回退链的 400 档。
     * 这是「没有自定义字体」时的兜底，也是 [LocalAppFontFamily] 的默认值。
     */
    val AppFontFamily: FontFamily = FontFamily.SansSerif

    /**
     * 当前生效的正文家族（0.10.6 新增）。
     *
     * 为什么要 CompositionLocal 而不是全局变量：字体页换字体时只需要写偏好，
     * Wrap 里重建一次 FontFamily 并通过它下发，所有读 [body] 的文本会一起重组，
     * 不必重启 Activity；同时又能保证「没有选中 / 文件丢了」时安静回落到系统字体。
     */
    val LocalAppFontFamily = compositionLocalOf { AppFontFamily }

    /**
     * 中文安全的基础文本样式：永远 400，靠颜色/字号做层次。
     *
     * 0.10.6 起改为 @Composable：字体家族来自 CompositionLocal（用户可在
     * 字体页导入/下载任意 TTF），非 Composable 的普通函数读不到当前值。
     * 调用签名（size / color / lineHeight）保持原样，原有调用点无需改动。
     */
    @Composable
    fun body(
        size: TextUnit,
        color: Color,
        lineHeight: TextUnit? = null
    ) = TextStyle(
        fontFamily = LocalAppFontFamily.current,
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

        // 0.10.6：用户选中的自定义字体。fontVersion 变化（字体页点了「应用」/「恢复默认」）
        // 时重新取一次；composeFontFamily 内部按路径缓存，路径没变时只是取缓存，
        // 不会反复构造 FontFamily，也不会在主线程解码字体。
        val context = LocalContext.current
        val fontRevision = FontStore.fontVersion.value
        val appFontFamily = remember(fontRevision) {
            FontStore.composeFontFamily(context) ?: AppFontFamily
        }

        CompositionLocalProvider(
            LocalAppFontFamily provides appFontFamily,
            LocalDensity provides Density(baseDensity.density, baseDensity.fontScale * 1.18f)
        ) {
            MiuixTheme(colors = colors) { content() }
        }
    }
}