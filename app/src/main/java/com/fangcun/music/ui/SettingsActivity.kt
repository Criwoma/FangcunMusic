package com.fangcun.music.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.fangcun.music.BuildConfig
import com.fangcun.music.R
import com.fangcun.music.data.TrashManager

/**
 * 设置页（0.10.0 重新设计：设置 UI 随播放器样式换肤）：
 * - 内容按「当前播放器样式」构建两套皮肤，与所选风格保持一致：
 *   · 弧形版 / 完全遵循 WMD3 → MD3 卡片式设置（分区标签 + 圆角卡片 + 主色强调，随深/浅色主题）；
 *   · iPod 转盘 → 经典 iPod 浅色列表（银灰标题栏感、白底黑字行、灰色箭头 ›、蓝色按压高亮）；
 * - 分区：外观（深浅色模式）/ 播放器样式 / 音乐管理（回收站）/ 关于 / 致谢；
 * - 底部固定「使用指南」入口，可随时重看激活向导与操作说明。
 */
class SettingsActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "player_prefs"
        private const val KEY_STYLE = "player_style"
        const val STYLE_ARC = 0
        const val STYLE_WMD3 = 1
        const val STYLE_IPOD = 2
    }

    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var title: TextView
    private lateinit var btnBack: ImageButton

    private val density get() = resources.displayMetrics.density

    private var currentStyle = STYLE_ARC

    /** 当前皮肤是否为 iPod 浅色皮肤 */
    private var ipodSkin = false

    // ---- 语义 attr 缓存：onResume 时一次性解析，供构建函数复用（MD3/MIMUX 自动适配）----
    private var cBg = 0            // skin_background 页面底
    private var cSurface = 0       // skin_surface 卡片
    private var cOnSurface = 0     // skin_on_surface 正文
    private var cOnSurfaceVar = 0  // skin_on_surface_variant 次要文字
    private var cPrimary = 0       // skin_primary 强调色
    private var dCard = 0          // skin_card 卡片 drawable
    private var dPillTonal = 0     // skin_pill_tonal 次要胶囊

    /** 一次性解析当前主题的 skin_* 语义属性到缓存字段 */
    private fun resolveSkinColors() {
        val ta = obtainStyledAttributes(R.styleable.SkinAttrs)
        try {
            cBg = ta.getColor(R.styleable.SkinAttrs_skin_background, 0)
            cSurface = ta.getColor(R.styleable.SkinAttrs_skin_surface, 0)
            cOnSurface = ta.getColor(R.styleable.SkinAttrs_skin_on_surface, 0)
            cOnSurfaceVar = ta.getColor(R.styleable.SkinAttrs_skin_on_surface_variant, 0)
            cPrimary = ta.getColor(R.styleable.SkinAttrs_skin_primary, 0)
            dCard = ta.getResourceId(R.styleable.SkinAttrs_skin_card, 0)
            dPillTonal = ta.getResourceId(R.styleable.SkinAttrs_skin_pill_tonal, 0)
        } finally {
            ta.recycle()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.apply(this)
        // 按全局风格套用整套风格主题（MD3 / MIMUX），必须在 setContentView 之前
        ThemeManager.applyTheme(this)
        setContentView(R.layout.activity_settings)

        root = findViewById(R.id.settings_root)
        content = findViewById(R.id.settings_content)
        title = findViewById(R.id.text_settings_title)
        btnBack = findViewById(R.id.btn_settings_back)

        btnBack.setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_settings_guide).setOnClickListener {
            startActivity(Intent(this, GuideActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        // 每次回到设置页都按最新样式重建皮肤（样式可能在播放页切换过）
        currentStyle = ThemeManager.getPlayerStyle(this)
        // MIMUX 为全局风格：开启后设置页也统一走 MIMUX 观感（不使用 iPod 浅色皮肤）
        ipodSkin = currentStyle == STYLE_IPOD && !ThemeManager.isMimux(this)
        // 解析当前主题语义 attr 缓存，供内容构建复用
        resolveSkinColors()
        // 非 iPod 样式时，根布局背景/标题/返回钮直接引用语义 attr，已随主题自动换肤
        if (!ipodSkin) applySemanticSkin()
        buildContent()
    }

    // ==================== 皮肤层 ====================

    /**
     * 应用皮肤：iPod 样式用浅色 iPod 观感；其余读语义 attr（skin_*），
     * 使 MD3 / MIMUX 各自的色板与圆形按钮随当前主题自动套用，无需硬编码。
     */
    private fun applySkin() {
        if (ipodSkin) {
            root.setBackgroundColor(ContextCompat.getColor(this, R.color.ipod_background))
            title.setTextColor(ContextCompat.getColor(this, R.color.ipod_text_primary))
            btnBack.setBackgroundResource(R.drawable.bg_button_tonal_circle_ipod)
            btnBack.setColorFilter(ContextCompat.getColor(this, R.color.ipod_text_primary))
        } else {
            applySemanticSkin()
        }
    }

    /** 从当前主题解析 skin_* 语义属性并套用到根布局、标题与返回钮 */
    private fun applySemanticSkin() {
        val ta = obtainStyledAttributes(R.styleable.SkinAttrs)
        try {
            root.setBackgroundColor(ta.getColor(R.styleable.SkinAttrs_skin_background, 0))
            title.setTextColor(ta.getColor(R.styleable.SkinAttrs_skin_on_surface, 0))
            btnBack.setBackgroundResource(
                ta.getResourceId(R.styleable.SkinAttrs_skin_button_circle, 0))
            val icon = ta.getColor(R.styleable.SkinAttrs_skin_on_surface, 0)
            btnBack.setColorFilter(icon)
        } finally {
            ta.recycle()
        }
    }

    // ==================== 内容构建 ====================

    private fun buildContent() {
        content.removeAllViews()
        // 真正按播放器样式切换三套外观：iPod 浅色 / WMD3（Wear 卡片+圆形单选）/ 弧形版（MD3 卡片+圆点）
        when {
            ipodSkin -> buildIpodContent()
            currentStyle == STYLE_WMD3 -> buildWmd3Content()
            else -> buildMd3Content()
        }
    }

    /**
     * WMD3 皮肤：Wear OS 卡片 + 圆形单选件（明显区别于弧形版的「主色圆点」）。
     * 分组标签带左侧主色竖条；每行右侧是圆形单选圈（选中显示主色内点）；
     * 分隔线左缩进对齐文字 —— 整体观感贴近 Wear OS 系统设置，与弧形版一眼可分。
     */
    private fun buildWmd3Content() {
        /** 分区标签：左侧主色竖条 + 主色小字（WMD3 独有的分组观感） */
        fun label(text: String) {
            val wrap = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(6))
            }
            val bar = View(this@SettingsActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(cPrimary)
                    cornerRadius = dp(1).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dp(3), dp(12))
            }
            wrap.addView(bar)
            wrap.addView(TextView(this@SettingsActivity).apply {
                this.text = text
                setTextColor(cPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                letterSpacing = 0.12f
                setPadding(dp(6), 0, 0, 0)
            })
            content.addView(wrap)
        }

        /** WMD3 分隔线：左缩进对齐文字、低透明度，接近 Wear 列表分隔 */
        fun divider(last: Boolean): View? = if (last) null else View(this@SettingsActivity).apply {
            setBackgroundColor(cOnSurfaceVar)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
            ).apply {
                marginStart = dp(14)
                alpha = 0.25f
            }
        }

        /** WMD3 行：标题 +（可选）说明 + 右侧圆形单选圈（选中显示主色内点） */
        fun row(title: String, value: String, active: Boolean, onClick: () -> Unit, last: Boolean = false) {
            val r = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                minimumHeight = dp(48)  // Wear 最小触控目标 48dp
                isClickable = true
                setOnClickListener { onClick() }
            }
            val texts = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this@SettingsActivity).apply {
                text = title
                setTextColor(if (active) cPrimary else cOnSurface)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (value.isNotEmpty()) {
                texts.addView(TextView(this@SettingsActivity).apply {
                    text = value
                    setTextColor(cOnSurfaceVar)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setPadding(0, dp(2), 0, 0)
                    maxLines = 2
                })
            }
            r.addView(texts)
            // 右侧圆形单选圈：圆形 tonal 底 + 选中时中心主色实心点
            val radio = FrameLayout(this@SettingsActivity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(8) }
                background = ContextCompat.getDrawable(context, R.drawable.wmd3_radio_bg)
            }
            if (active) {
                radio.addView(View(this@SettingsActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(cPrimary)
                    }
                    layoutParams = FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER)
                })
            }
            r.addView(radio)
            r.contentDescription = title
            content.addView(r)
            divider(last)?.let { content.addView(it) }
        }

        /** WMD3 致谢行：标题 + 说明两行，无单选圈（纯展示） */
        fun credit(title: String, desc: String) {
            val wrap = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            wrap.addView(TextView(this@SettingsActivity).apply {
                text = title
                setTextColor(cOnSurface)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            wrap.addView(TextView(this@SettingsActivity).apply {
                text = desc
                setTextColor(cOnSurfaceVar)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, dp(1), 0, 0)
            })
            content.addView(wrap)
        }

        // —— 全局风格 ——
        label(getString(R.string.settings_skin_section))
        addCard {
            row(getString(R.string.settings_skin_md3), getString(R.string.settings_skin_md3_desc),
                !ThemeManager.isMimux(this@SettingsActivity), { setGlobalSkin(ThemeManager.SKIN_MD3) })
            row(getString(R.string.style_mimux), getString(R.string.style_mimux_desc),
                ThemeManager.isMimux(this@SettingsActivity), { setGlobalSkin(ThemeManager.SKIN_MIMUX) }, true)
        }

        // —— 外观（深浅色）——
        label(getString(R.string.settings_theme_section))
        addCard {
            row(getString(R.string.settings_theme_light), "",
                ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_LIGHT,
                { applyThemeMode(ThemeManager.MODE_LIGHT) })
            row(getString(R.string.settings_theme_dark), "",
                ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_DARK,
                { applyThemeMode(ThemeManager.MODE_DARK) })
            row(getString(R.string.guide_theme_system), "",
                ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_SYSTEM,
                { applyThemeMode(ThemeManager.MODE_SYSTEM) }, true)
        }

        // —— MIMUX 调色（仅全局风格为 MIMUX 时展示，0.10.2）——
        // 预设色板点选 +「自定义色」输入任意十六进制色值：强调色 11 点（首点默认 HyperOS 蓝）
        // + 页面底色 3 点（首点默认浅灰）+「恢复默认」；写入 player_prefs 后 recreate，
        // ThemeManager.applyTheme 叠加 ThemeOverlay 即时全树生效
        if (ThemeManager.isMimux(this@SettingsActivity)) {
            label(getString(R.string.settings_tint_section))
            addCard {
                addSwatchSection(
                    getString(R.string.settings_tint_accent),
                    ThemeManager.mimuxAccentPalette(this@SettingsActivity),
                    ThemeManager.getMimuxAccent(this@SettingsActivity)
                ) { pickMimuxAccent(it) }
                row(getString(R.string.settings_tint_custom),
                    getString(R.string.settings_tint_custom_desc),
                    false, { showCustomColorDialog { pickMimuxAccent(it) } })
                addSwatchSection(
                    getString(R.string.settings_tint_bg),
                    ThemeManager.mimuxBgPalette(this@SettingsActivity),
                    ThemeManager.getMimuxBg(this@SettingsActivity)
                ) { pickMimuxBg(it) }
                row(getString(R.string.settings_tint_custom),
                    getString(R.string.settings_tint_custom_desc),
                    false, { showCustomColorDialog { pickMimuxBg(it) } })
                addView(dividerMd3())
                row(getString(R.string.settings_tint_reset),
                    getString(R.string.settings_tint_reset_desc),
                    false, { resetMimuxTint() }, true)
            }
        }

        // —— 播放器样式 ——
        label(getString(R.string.style_section))
        addCard {
            row(getString(R.string.style_arc), getString(R.string.style_arc_desc),
                currentStyle == STYLE_ARC, { selectStyle(STYLE_ARC) })
            row(getString(R.string.style_native), getString(R.string.style_native_desc),
                currentStyle == STYLE_WMD3, { selectStyle(STYLE_WMD3) })
            row(getString(R.string.style_ipod), getString(R.string.style_ipod_desc),
                currentStyle == STYLE_IPOD, { selectStyle(STYLE_IPOD) }, true)
        }

        // —— 音乐管理 ——
        label(getString(R.string.manage_title))
        addCard {
            row(getString(R.string.trash_entry),
                getString(R.string.trash_count, TrashManager.count(this@SettingsActivity)),
                false, { startActivity(Intent(this@SettingsActivity, TrashActivity::class.java)) }, true)
        }

        // —— 关于 ——
        label(getString(R.string.about_section))
        addCard {
            row(getString(R.string.about_app_name), getString(R.string.app_name), false, {}, true)
            row(getString(R.string.about_version), BuildConfig.VERSION_NAME, false, {}, true)
            row(getString(R.string.about_device), getString(R.string.about_device_value), false, {}, true)
        }

        // —— 致谢 ——
        label(getString(R.string.credits_section))
        addCard {
            credit(getString(R.string.credit_kotlin_title), getString(R.string.credit_kotlin_desc))
            credit(getString(R.string.credit_android_title), getString(R.string.credit_android_desc))
            credit(getString(R.string.credit_gradle_title), getString(R.string.credit_gradle_desc))
            credit(getString(R.string.credit_media_title), getString(R.string.credit_media_desc))
            credit(getString(R.string.credit_md3_title), getString(R.string.credit_md3_desc))
            credit(getString(R.string.credit_lrclib_title), getString(R.string.credit_lrclib_desc))
            credit(getString(R.string.credit_watch_title), getString(R.string.credit_watch_desc))
            credit(getString(R.string.credit_ai_title), getString(R.string.credit_ai_desc))
        }
    }

    /** MD3 皮肤：分区标签 + 圆角卡片（随深浅色主题） */
    private fun buildMd3Content() {
        // 全局风格
        addSectionLabel(getString(R.string.settings_skin_section))
        addCard {
            addRow(
                title = getString(R.string.settings_skin_md3),
                value = getString(R.string.settings_skin_md3_desc),
                active = !ThemeManager.isMimux(this@SettingsActivity),
                onClick = { setGlobalSkin(ThemeManager.SKIN_MD3) }
            )
            addRow(
                title = getString(R.string.style_mimux),
                value = getString(R.string.style_mimux_desc),
                active = ThemeManager.isMimux(this@SettingsActivity),
                onClick = { setGlobalSkin(ThemeManager.SKIN_MIMUX) },
                last = true
            )
        }

        // 外观
        addSectionLabel(getString(R.string.settings_theme_section))
        addCard {
            addRow(
                title = getString(R.string.settings_theme_light),
                value = "",
                active = ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_LIGHT,
                onClick = { applyThemeMode(ThemeManager.MODE_LIGHT) }
            )
            addRow(
                title = getString(R.string.settings_theme_dark),
                value = "",
                active = ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_DARK,
                onClick = { applyThemeMode(ThemeManager.MODE_DARK) }
            )
            addRow(
                title = getString(R.string.guide_theme_system),
                value = "",
                active = ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_SYSTEM,
                onClick = { applyThemeMode(ThemeManager.MODE_SYSTEM) },
                last = true
            )
        }

        // MIMUX 调色（仅全局风格为 MIMUX 时展示，0.10.2）：预设色板点选 + 自定义色输入，
        // 与 WMD3 皮肤同一套逻辑（见 addSwatchSection / pickMimuxAccent）
        if (ThemeManager.isMimux(this@SettingsActivity)) {
            addSectionLabel(getString(R.string.settings_tint_section))
            addCard {
                addSwatchSection(
                    getString(R.string.settings_tint_accent),
                    ThemeManager.mimuxAccentPalette(this@SettingsActivity),
                    ThemeManager.getMimuxAccent(this@SettingsActivity)
                ) { pickMimuxAccent(it) }
                addRow(
                    title = getString(R.string.settings_tint_custom),
                    value = getString(R.string.settings_tint_custom_desc),
                    active = false,
                    onClick = { showCustomColorDialog { pickMimuxAccent(it) } }
                )
                addSwatchSection(
                    getString(R.string.settings_tint_bg),
                    ThemeManager.mimuxBgPalette(this@SettingsActivity),
                    ThemeManager.getMimuxBg(this@SettingsActivity)
                ) { pickMimuxBg(it) }
                addRow(
                    title = getString(R.string.settings_tint_custom),
                    value = getString(R.string.settings_tint_custom_desc),
                    active = false,
                    onClick = { showCustomColorDialog { pickMimuxBg(it) } }
                )
                addView(dividerMd3())
                addRow(
                    title = getString(R.string.settings_tint_reset),
                    value = getString(R.string.settings_tint_reset_desc),
                    active = false,
                    onClick = { resetMimuxTint() },
                    last = true
                )
            }
        }

        // 播放器样式
        addSectionLabel(getString(R.string.style_section))
        addCard {
            addRow(getString(R.string.style_arc), getString(R.string.style_arc_desc),
                currentStyle == STYLE_ARC, { selectStyle(STYLE_ARC) })
            addRow(getString(R.string.style_native), getString(R.string.style_native_desc),
                currentStyle == STYLE_WMD3, { selectStyle(STYLE_WMD3) })
            addRow(getString(R.string.style_ipod), getString(R.string.style_ipod_desc),
                currentStyle == STYLE_IPOD, { selectStyle(STYLE_IPOD) }, true)
        }

        // 音乐管理
        addSectionLabel(getString(R.string.manage_title))
        addCard {
            addRow(
                title = getString(R.string.trash_entry),
                value = getString(R.string.trash_count, TrashManager.count(this@SettingsActivity)),
                active = false,
                onClick = { startActivity(Intent(this@SettingsActivity, TrashActivity::class.java)) },
                last = true
            )
        }

        // 关于
        addSectionLabel(getString(R.string.about_section))
        addCard {
            addRow(getString(R.string.about_app_name), getString(R.string.app_name), false, {}, false)
            addRow(getString(R.string.about_version), BuildConfig.VERSION_NAME, false, {}, false)
            addRow(getString(R.string.about_device), getString(R.string.about_device_value), false, {}, true)
        }

        // 致谢
        addSectionLabel(getString(R.string.credits_section))
        addCard {
            addCredit(getString(R.string.credit_kotlin_title), getString(R.string.credit_kotlin_desc), false)
            addCredit(getString(R.string.credit_android_title), getString(R.string.credit_android_desc), false)
            addCredit(getString(R.string.credit_gradle_title), getString(R.string.credit_gradle_desc), false)
            addCredit(getString(R.string.credit_media_title), getString(R.string.credit_media_desc), false)
            addCredit(getString(R.string.credit_md3_title), getString(R.string.credit_md3_desc), false)
            addCredit(getString(R.string.credit_lrclib_title), getString(R.string.credit_lrclib_desc), false)
            addCredit(getString(R.string.credit_watch_title), getString(R.string.credit_watch_desc), false)
            addCredit(getString(R.string.credit_ai_title), getString(R.string.credit_ai_desc), true)
        }
    }

    /** iPod 皮肤：经典列表观感（银灰标题栏分隔、白底行、灰箭头、蓝色按压高亮） */
    private fun buildIpodContent() {
        addIpodHeader(getString(R.string.settings_skin_section))
        addIpodRow(getString(R.string.settings_skin_md3), !ThemeManager.isMimux(this@SettingsActivity)) {
            setGlobalSkin(ThemeManager.SKIN_MD3)
        }
        addIpodRow(getString(R.string.style_mimux), ThemeManager.isMimux(this@SettingsActivity)) {
            setGlobalSkin(ThemeManager.SKIN_MIMUX)
        }

        addIpodHeader(getString(R.string.settings_theme_section))
        addIpodRow(getString(R.string.guide_theme_system), ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_SYSTEM) {
            applyThemeMode(ThemeManager.MODE_SYSTEM)
        }
        addIpodRow(getString(R.string.settings_theme_light), ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_LIGHT) {
            applyThemeMode(ThemeManager.MODE_LIGHT)
        }
        addIpodRow(getString(R.string.settings_theme_dark), ThemeManager.getThemeMode(this@SettingsActivity) == ThemeManager.MODE_DARK) {
            applyThemeMode(ThemeManager.MODE_DARK)
        }

        addIpodHeader(getString(R.string.style_section))
        addIpodRow(getString(R.string.style_arc), currentStyle == STYLE_ARC) { selectStyle(STYLE_ARC) }
        addIpodRow(getString(R.string.style_native), currentStyle == STYLE_WMD3) { selectStyle(STYLE_WMD3) }
        addIpodRow(getString(R.string.style_ipod), currentStyle == STYLE_IPOD) { selectStyle(STYLE_IPOD) }

        addIpodHeader(getString(R.string.manage_title))
        addIpodRow(
            "${getString(R.string.trash_entry)}（${TrashManager.count(this@SettingsActivity)}）",
            false
        ) { startActivity(Intent(this@SettingsActivity, TrashActivity::class.java)) }

        addIpodHeader(getString(R.string.about_section))
        addIpodRow("${getString(R.string.about_version)}  ${BuildConfig.VERSION_NAME}", false) {}
        addIpodRow(getString(R.string.about_device_value), false) {}

        addIpodHeader(getString(R.string.credits_section))
        addIpodRow(getString(R.string.credit_md3_title), false) {}
        addIpodRow(getString(R.string.credit_lrclib_title), false) {}
        addIpodRow(getString(R.string.credit_watch_title), false) {}
    }

    // ==================== MD3 组件 ====================

    /** 分区标签（WMD3 ListHeader：主色小字 + 字距） */
    private fun addSectionLabel(text: String) {
        content.addView(TextView(this).apply {
            this.text = text
            setTextColor(cPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.12f
            setPadding(0, dp(10), 0, dp(6))
        })
    }

    /** 圆角卡片容器；content 内追加行 */
    private fun addCard(block: LinearLayout.() -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(context, dCard)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        card.block()
        content.addView(card)
    }

    /**
     * 调色卡片一节（0.10.2）：标题 + 色点行；选中态画 2dp 次要色描边圈。
     * current 为 ThemeManager 存的 ARGB（0 = 默认，即色板第 0 点）；
     * 色点每行最多 6 个（368×448 方屏宽度有限），点选后回调写偏好 + recreate。
     */
    private fun LinearLayout.addSwatchSection(
        title: String,
        palette: IntArray,
        current: Int,
        onPick: (Int) -> Unit
    ) {
        addView(TextView(this@SettingsActivity).apply {
            text = title
            setTextColor(cOnSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(9), 0, dp(2))
        })
        var dotsRow: LinearLayout? = null
        palette.forEachIndexed { index, color ->
            if (index % 6 == 0) {
                val row = LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                addView(row)
                dotsRow = row
            }
            dotsRow!!.addView(View(this@SettingsActivity).apply {
                val selected = (current == 0 && index == 0) || color == current
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    if (selected) setStroke(dp(2), cOnSurfaceVar)
                }
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    marginEnd = dp(8)
                }
                isClickable = true
                contentDescription = "$title ${index + 1}"
                setOnClickListener { onPick(color) }
            })
        }
    }

    /** 选择 MIMUX 强调色：写入偏好后重建页面，applyTheme 叠加 ThemeOverlay 即时换色 */
    private fun pickMimuxAccent(argb: Int) {
        ThemeManager.setMimuxAccent(this, argb)
        recreate()
    }

    /** 选择 MIMUX 页面底色：写入偏好后重建页面，页面底/窗口底同步换色 */
    private fun pickMimuxBg(argb: Int) {
        ThemeManager.setMimuxBg(this, argb)
        recreate()
    }

    /**
     * 自定义色对话框（0.10.3）：输入 #RGB / #RRGGBB / #AARRGGBB 任意十六进制色值，
     * 合法则走 pickMimuxAccent / pickMimuxBg 的落盘 + recreate 链路，非法则提示。
     */
    private fun showCustomColorDialog(onPick: (Int) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            hint = getString(R.string.settings_tint_custom_hint)
            setSingleLine(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(8), dp(4), dp(8), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.settings_tint_custom))
            .setView(wrap)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val color = parseHexColor(input.text.toString().trim())
                if (color != null) {
                    onPick(color)
                } else {
                    Toast.makeText(this, getString(R.string.settings_tint_custom_invalid),
                        Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 解析十六进制色值（须以 # 开头，拒绝 red 等颜色名单词）；非法返回 null */
    private fun parseHexColor(text: String): Int? = try {
        if (text.startsWith("#")) Color.parseColor(text) else null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** 恢复默认 MIMUX 配色：强调色/底色偏好清零（0 = 出厂 HyperOS 浅色） */
    private fun resetMimuxTint() {
        ThemeManager.setMimuxAccent(this, 0)
        ThemeManager.setMimuxBg(this, 0)
        Toast.makeText(this, getString(R.string.settings_tint_reset_done), Toast.LENGTH_SHORT).show()
        recreate()
    }

    /** 一行设置项：标题 +（可选）说明/值 +（可选）选中圆点，整行可点 */
    private fun LinearLayout.addRow(
        title: String,
        value: String,
        active: Boolean,
        onClick: () -> Unit,
        last: Boolean = false
    ) {
        val row = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(9), 0, dp(9))
            minimumHeight = dp(48)  // Wear 最小触控目标 48dp
            isClickable = true
            setOnClickListener { onClick() }
        }
        val texts = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(TextView(this@SettingsActivity).apply {
            text = title
            setTextColor(if (active) cPrimary else cOnSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (value.isNotEmpty()) {
            texts.addView(TextView(this@SettingsActivity).apply {
                text = value
                setTextColor(cOnSurfaceVar)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, dp(2), 0, 0)
                maxLines = 2
            })
        }
        row.addView(texts)
        // 选中标记：主色实心圆点
        if (active) {
            row.addView(View(this@SettingsActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(cPrimary)
                }
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    marginStart = dp(8)
                }
            })
        }
        addView(row)
        if (!last) addView(dividerMd3())
    }

    /** 致谢项：标题 + 说明两行 */
    private fun LinearLayout.addCredit(title: String, desc: String, last: Boolean) {
        val wrap = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        wrap.addView(TextView(this@SettingsActivity).apply {
            text = title
            setTextColor(cOnSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        wrap.addView(TextView(this@SettingsActivity).apply {
            text = desc
            setTextColor(cOnSurfaceVar)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(1), 0, 0)
        })
        addView(wrap)
        if (!last) addView(dividerMd3())
    }

    /** MD3 细分隔线 */
    private fun dividerMd3(): View = View(this).apply {
        setBackgroundColor(cOnSurfaceVar)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    // ==================== iPod 组件 ====================

    /** iPod 分区头：银灰底 + 深灰小字（经典 iPod 分组标题） */
    private fun addIpodHeader(text: String) {
        content.addView(TextView(this).apply {
            this.text = text
            setTextColor(ContextCompat.getColor(context, R.color.ipod_text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setBackgroundColor(ContextCompat.getColor(context, R.color.ipod_titlebar))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        })
    }

    /** iPod 行：白底黑字 + 右侧 ✓ 或 ›，按压蓝色高亮 */
    private fun addIpodRow(text: String, active: Boolean, onClick: () -> Unit) {
        val row = TextView(this).apply {
            this.text = text
            setTextColor(ContextCompat.getColor(context, R.color.ipod_text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setBackgroundColor(ContextCompat.getColor(context, R.color.ipod_background))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            setOnClickListener { onClick() }
        }
        // 选中项右侧用蓝色 ✓ 标识
        if (active) {
            row.text = "$text  ✓"
            row.setTextColor(ContextCompat.getColor(this, R.color.ipod_highlight))
            row.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        content.addView(row)
        content.addView(View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.ipod_divider))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
            ).apply { marginStart = dp(12) }
        })
    }

    // ==================== 行为 ====================

    /** 设置深浅色模式并重建（重命名避免遮蔽 AppCompatActivity.setTheme） */
    private fun applyThemeMode(mode: Int) {
        ThemeManager.setThemeMode(this@SettingsActivity, mode)
        recreate()
    }

    /** 选择播放器样式：写入偏好后 recreate，让主题、窗口背景、皮肤整体刷新 */
    private fun selectStyle(style: Int) {
        ThemeManager.setPlayerStyle(this, style)
        Toast.makeText(this, getString(R.string.style_applied, styleName(style)), Toast.LENGTH_SHORT).show()
        recreate()
    }

    /** 切换全局风格（MD3 / MIMUX）：写入偏好后重建页面，整套 UI 立即换肤 */
    private fun setGlobalSkin(skin: Int) {
        ThemeManager.setGlobalSkin(this, skin)
        val label = if (skin == ThemeManager.SKIN_MIMUX) getString(R.string.style_mimux)
        else getString(R.string.settings_skin_md3)
        Toast.makeText(this, getString(R.string.style_applied, label), Toast.LENGTH_SHORT).show()
        recreate()
    }

    private fun styleName(style: Int): String = getString(
        when (style) {
            STYLE_WMD3 -> R.string.style_native
            STYLE_IPOD -> R.string.style_ipod
            else -> R.string.style_arc
        }
    )

    private fun dp(v: Int): Int = (v * density).toInt()
}
