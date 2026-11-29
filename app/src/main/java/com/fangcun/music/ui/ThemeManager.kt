package com.fangcun.music.ui

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import com.fangcun.music.R

/**
 * 主题与全局风格管理器（0.10.0 · 风格化重构）：
 *
 * ★ 核心思路变更：MIMUX 不再是「运行时逐 View 着色」，而是「套用整套风格库」。
 *
 * 全局风格（Global Skin）通过语义主题属性（skin_*）落地：
 *   - 布局与代码只引用 skin_* 语义 attr，不写死 md3_* / mimux_*；
 *   - Theme.WatchMusic（MD3）与 Theme.WatchMusic.Mimux（MIMUX）各自把同一批
 *     skin_* 属性映射到对应的色板 + drawable + 尺寸；
 *   - applyTheme() 在每个 Activity 的 setContentView 之前调用 setTheme，
 *     系统在 inflate 时即解析整套风格资源，整棵视图树一次性套用。
 *
 * MIMUX 风格资源真实来源：com.mimu.ui.pro
 *   · core/Palette.kt        —— 色值（miuix 官方 lightColorScheme 派生）
 *   · ui/watch/WatchTheme.kt —— HyperOS 浅色分层（mimuxColors()）
 *
 * 用户选择持久化在 player_prefs：theme_mode / global_skin / player_style。
 *
 * 0.10.2（任务 A · MIMUX 调色）：新增 mimux_accent / mimux_bg 两个偏好
 *   （Int ARGB，0 = 默认 HyperOS 浅色）。仅 MIMUX 域读取与生效：
 *   applyTheme() 先 setTheme(Mimux)，再按用户所选 ARGB 查表叠加
 *   ThemeOverlay（styles_mimux_accent.xml，force=true 属性级覆盖）。
 *   mimux_* drawable 已参数化为 ?attr/skin_*，因此预设强调色整树生效，
 *   包括 drawable 内部色值。MD3 / iPod 域不读这两个 key，行为不变。
 */
object ThemeManager {

    /** 深浅色模式 */
    const val MODE_SYSTEM = 0
    const val MODE_LIGHT = 1
    const val MODE_DARK = 2

    /** 全局风格 */
    const val SKIN_MD3 = 0
    const val SKIN_MIMUX = 1

    /** 播放器样式（与 PlayerActivity / SettingsActivity 共用） */
    // 0.10.5：WMD3 弧形页整页下线，0 / 1 只作为历史偏好值保留（读到一律回 MIMUX）
    const val STYLE_ARC = 0
    const val STYLE_WMD3 = 1
    const val STYLE_IPOD = 2

    /** MIMUX 播放页（Compose 整页，模糊封面 + 药丸快捷区）—— 现在的默认样式 */
    const val STYLE_MIMUX = 3

    /**
     * Cover Flow 播放页（0.10.7 新增）—— iOS 6 同款 3D 封面墙。
     *
     * 为什么放在 4 而不是复用 0/1：0/1 是已下线的 WMD3 历史值，读到一律归 MIMUX；
     * 新样式必须取一个从未用过的值，否则老用户升级后会被历史值覆盖。
     */
    const val STYLE_COVERFLOW = 4

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_GLOBAL_SKIN = "global_skin"
    private const val KEY_GUIDE_DONE = "guide_done"
    const val KEY_STYLE = "player_style"

    /** MIMUX 调色（0.10.2）：Int ARGB，0 = 默认 HyperOS 浅色 */
    private const val KEY_MIMUX_ACCENT = "mimux_accent"
    private const val KEY_MIMUX_BG = "mimux_bg"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---------- 深色 / 浅色 ----------

    fun getThemeMode(context: Context): Int = prefs(context).getInt(KEY_THEME_MODE, MODE_SYSTEM)

    fun setThemeMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_THEME_MODE, mode).apply()
        apply(context)
    }

    /**
     * 应用深/浅色模式（幂等）。
     * MD3 风格随此切换（values / values-night 成对 md3_* 色键整体变色）。
     * MIMUX 风格固定走 HyperOS 浅色，不受此影响（见 applyTheme 注释）。
     */
    fun apply(context: Context) {
        val mode = when (getThemeMode(context)) {
            MODE_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            MODE_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        if (AppCompatDelegate.getDefaultNightMode() != mode) {
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }

    // ---------- 全局风格 ----------

    fun getGlobalSkin(context: Context): Int = prefs(context).getInt(KEY_GLOBAL_SKIN, SKIN_MD3)

    fun isMimux(context: Context): Boolean = getGlobalSkin(context) == SKIN_MIMUX

    /** 切换全局风格；下次 Activity 套用对应主题（调用方通常 recreate 生效） */
    fun setGlobalSkin(context: Context, skin: Int) {
        prefs(context).edit().putInt(KEY_GLOBAL_SKIN, skin).apply()
    }

    // ---------- MIMUX 调色（0.10.2 · 仅 MIMUX 域消费） ----------

    /**
     * 强调色色板（设置页色板圆点与查表共用，顺序即 UI 顺序）：
     * [0] = HyperOS 蓝（默认），[1..10] = 青/绿/橙/红/紫/粉/金/玫红/咖啡/橄榄。
     * 资源定义见 colors_mimux.xml 的 mimux_accent_1..11 系列。
     */
    private val accentPaletteRes = intArrayOf(
        R.color.mimux_accent_1, R.color.mimux_accent_2, R.color.mimux_accent_3,
        R.color.mimux_accent_4, R.color.mimux_accent_5, R.color.mimux_accent_6,
        R.color.mimux_accent_7, R.color.mimux_accent_8, R.color.mimux_accent_9,
        R.color.mimux_accent_10, R.color.mimux_accent_11
    )

    /**
     * 强调色对应的 ThemeOverlay（styles_mimux_accent.xml），与 accentPaletteRes
     * 的 [1..10] 一一对应；[0] 蓝（默认）无 overlay —— 用户选回默认蓝时存 0，
     * 不叠加任何 overlay，完全等价出厂 HyperOS 浅色。
     */
    private val accentOverlayRes = intArrayOf(
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent2,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent3,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent4,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent5,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent6,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent7,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent8,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent9,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent10,
        R.style.ThemeOverlay_WatchMusic_Mimux_Accent11
    )

    /**
     * 页面底色色板（设置页色板圆点与查表共用）：
     * [0] = 浅灰（默认 mimux_background），[1] = 米白，[2] = 淡青。
     */
    private val bgPaletteRes = intArrayOf(
        R.color.mimux_background, R.color.mimux_bg_warm, R.color.mimux_bg_mint
    )

    /** 底色对应的 ThemeOverlay，与 bgPaletteRes 的 [1..2] 一一对应。 */
    private val bgOverlayRes = intArrayOf(
        R.style.ThemeOverlay_WatchMusic_Mimux_BgWarm,
        R.style.ThemeOverlay_WatchMusic_Mimux_BgMint
    )

    /** 设置页色板：强调色圆点（11 色，[0] = 默认 HyperOS 蓝） */
    fun mimuxAccentPalette(context: Context): IntArray =
        accentPaletteRes.map { ContextCompat.getColor(context, it) }.toIntArray()

    /** 设置页色板：页面底色圆点（3 色，[0] = 默认浅灰） */
    fun mimuxBgPalette(context: Context): IntArray =
        bgPaletteRes.map { ContextCompat.getColor(context, it) }.toIntArray()

    /** 用户自选强调色（Int ARGB；0 = 默认 HyperOS 蓝） */
    fun getMimuxAccent(context: Context): Int = prefs(context).getInt(KEY_MIMUX_ACCENT, 0)

    fun setMimuxAccent(context: Context, argb: Int) {
        prefs(context).edit().putInt(KEY_MIMUX_ACCENT, argb).apply()
    }

    /** 用户自选页面底色（Int ARGB；0 = 默认浅灰 #F2F3F5） */
    fun getMimuxBg(context: Context): Int = prefs(context).getInt(KEY_MIMUX_BG, 0)

    fun setMimuxBg(context: Context, argb: Int) {
        prefs(context).edit().putInt(KEY_MIMUX_BG, argb).apply()
    }

    /** ARGB → 强调色 ThemeOverlay 资源 id；0 或查不到（防御旧/非法值）→ 0 = 不叠加 */
    private fun accentOverlayFor(context: Context, argb: Int): Int {
        if (argb == 0) return 0
        for (i in 1 until accentPaletteRes.size) {
            if (ContextCompat.getColor(context, accentPaletteRes[i]) == argb) {
                return accentOverlayRes[i - 1]
            }
        }
        return 0
    }

    /** ARGB → 底色 ThemeOverlay 资源 id；0 或查不到 → 0 = 不叠加 */
    private fun bgOverlayFor(context: Context, argb: Int): Int {
        if (argb == 0) return 0
        for (i in 1 until bgPaletteRes.size) {
            if (ContextCompat.getColor(context, bgPaletteRes[i]) == argb) {
                return bgOverlayRes[i - 1]
            }
        }
        return 0
    }

    // ---------- 风格主题套用 ----------

    /**
     * 按全局风格为 Activity 套用整套风格主题。
     *
     * ★ 必须在 setContentView 之前调用：setTheme 决定 inflate 时 skin_* 属性
     *   解析到哪套资源，之后整棵视图树使用的都是该风格的色板与 drawable。
     *
     * MIMUX 走 Theme.WatchMusic.Mimux（HyperOS 浅色，固定浅色不翻转）；
     * MD3 走 Theme.WatchMusic（青绿 tonal，随深浅色模式切换）。
     *
     * ★ 0.10.2 MIMUX 调色：仅当 MIMUX 激活时，按用户所选强调色/底色 ARGB
     *   在 Mimux 之上叠加 ThemeOverlay（force=true 属性级覆盖，先强调色后底色，
     *   两者覆盖项互不相交可共存）。MD3 / iPod 域不读 mimux_accent / mimux_bg，
     *   不会叠加任何 overlay，行为与 0.10.x 完全一致。
     */
    fun applyTheme(activity: Activity) {
        // 0.10.5：全局只保留 MIMUX 一套风格（设置里的风格开关已移除，因为「只有这一个」）。
        // 强调色 / 底色 overlay 仍然叠加在完整主题之上，二者是叠加关系，不是替代关系。
        activity.setTheme(R.style.Theme_WatchMusic_Mimux)
        val accentOverlay = accentOverlayFor(activity, getMimuxAccent(activity))
        if (accentOverlay != 0) activity.theme.applyStyle(accentOverlay, true)
        val bgOverlay = bgOverlayFor(activity, getMimuxBg(activity))
        if (bgOverlay != 0) activity.theme.applyStyle(bgOverlay, true)
    }

    // ---------- 播放器样式 ----------

    fun getPlayerStyle(context: Context): Int = prefs(context).getInt(KEY_STYLE, STYLE_MIMUX)

    fun setPlayerStyle(context: Context, style: Int) {
        prefs(context).edit().putInt(KEY_STYLE, style).apply()
    }

    // ---------- 向导状态 ----------

    fun isGuideDone(context: Context): Boolean = prefs(context).getBoolean(KEY_GUIDE_DONE, false)

    fun setGuideDone(context: Context, done: Boolean) {
        prefs(context).edit().putBoolean(KEY_GUIDE_DONE, done).apply()
    }
}
