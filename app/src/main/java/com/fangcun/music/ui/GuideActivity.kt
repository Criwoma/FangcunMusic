package com.fangcun.music.ui

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R

/**
 * 激活向导（完全遵循 WMD3，深浅色随主题）：
 * 首次使用 / 未完成向导时由 MainActivity 直接拉起；设置页也可手动触发重看。
 * 五步（STEP_COUNT=5）：欢迎 → 选择全局风格 → 选择深色/浅色模式 → 选择播放器样式 → 使用教学。
 * - 深浅色选择写入 ThemeManager（theme_mode）并即时生效；全局风格写入 global_skin；
 * - 播放器样式写入 player_prefs 的 player_style，供 PlayerActivity 读取；
 * - 完成后写 guide_done 标记，下次启动不再自动出现；可在设置里重看。
 * 左右滑动切换步骤（复用 SwipeObserverLayout）。
 */
class GuideActivity : AppCompatActivity() {

    companion object {
        /** 步骤总数 */
        private const val STEP_COUNT = 5

        /** 播放器样式取值（与 ThemeManager.STYLE_* 一致） */
        private const val STYLE_ARC = 0
        private const val STYLE_WMD3 = 1
        private const val STYLE_IPOD = 2
    }

    private lateinit var steps: Array<ScrollView>
    private lateinit var dots: Array<View>
    private lateinit var btnNext: Button
    private lateinit var textSkip: TextView

    private var currentStep = 0

    /** 用户在向导中选定的主题模式（默认跟随系统） */
    private var selectedTheme = ThemeManager.MODE_SYSTEM

    /** 用户在向导中选定的全局风格（默认 MD3） */
    private var selectedSkin = ThemeManager.SKIN_MD3

    /** 用户在向导中选定的播放器样式（默认弧形版） */
    private var selectedStyle = STYLE_ARC

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeManager.apply(this)   // 确保按当前设置渲染
        // 向导页跟随当前全局风格套用主题，使选择风格后下一步立即反映新观感
        ThemeManager.applyTheme(this)
        setContentView(R.layout.activity_guide)

        steps = arrayOf(
            findViewById(R.id.step_welcome),
            findViewById(R.id.step_skin),
            findViewById(R.id.step_theme),
            findViewById(R.id.step_style),
            findViewById(R.id.step_tips)
        )
        dots = arrayOf(
            findViewById(R.id.dot_0),
            findViewById(R.id.dot_1),
            findViewById(R.id.dot_2),
            findViewById(R.id.dot_3),
            findViewById(R.id.dot_4)
        )
        btnNext = findViewById(R.id.btn_guide_next)
        textSkip = findViewById(R.id.text_guide_skip)

        // 进入时读取已有偏好，向导里预选当前值
        selectedTheme = ThemeManager.getThemeMode(this)
        selectedSkin = ThemeManager.getGlobalSkin(this)
        selectedStyle = ThemeManager.getPlayerStyle(this)

        setupSkinOptions()
        setupThemeOptions()
        setupStyleOptions()

        textSkip.setOnClickListener { finishGuide() }
        btnNext.setOnClickListener {
            if (currentStep < STEP_COUNT - 1) goToStep(currentStep + 1) else finishGuide()
        }

        // 左右滑切步骤（SwipeObserverLayout 的 fling 回调）
        (findViewById<View>(R.id.guide_container) as? SwipeObserverLayout)?.apply {
            onFlingLeft = { if (currentStep < STEP_COUNT - 1) goToStep(currentStep + 1) }
            onFlingRight = { if (currentStep > 0) goToStep(currentStep - 1) }
        }

        goToStep(0)
    }

    /** 全局风格选项：点选记录选择并高亮（完成向导时统一写入） */
    private fun setupSkinOptions() {
        findViewById<LinearLayout>(R.id.option_skin_md3).setOnClickListener {
            selectedSkin = ThemeManager.SKIN_MD3; highlightSkin()
        }
        findViewById<LinearLayout>(R.id.option_skin_mimux).setOnClickListener {
            selectedSkin = ThemeManager.SKIN_MIMUX; highlightSkin()
        }
        highlightSkin()
    }

    /** 高亮当前全局风格选项 */
    private fun highlightSkin() {
        setCardActive(
            findViewById(R.id.option_skin_md3),
            selectedSkin == ThemeManager.SKIN_MD3
        )
        setCardActive(
            findViewById(R.id.option_skin_mimux),
            selectedSkin == ThemeManager.SKIN_MIMUX
        )
    }

    /** 主题选项：点选立即生效并高亮 */
    private fun setupThemeOptions() {
        val light = findViewById<LinearLayout>(R.id.option_theme_light)
        val dark = findViewById<LinearLayout>(R.id.option_theme_dark)
        val system = findViewById<LinearLayout?>(R.id.option_theme_system)

        fun applyTheme(mode: Int) {
            selectedTheme = mode
            ThemeManager.setThemeMode(this, mode)
            highlightTheme()
        }
        light?.setOnClickListener { applyTheme(ThemeManager.MODE_LIGHT) }
        dark?.setOnClickListener { applyTheme(ThemeManager.MODE_DARK) }
        system?.setOnClickListener { applyTheme(ThemeManager.MODE_SYSTEM) }
        highlightTheme()
    }

    /** 高亮当前主题选项（选中卡描边用主色，未选中恢复默认） */
    private fun highlightTheme() {
        setCardActive(findViewById(R.id.option_theme_light), selectedTheme == ThemeManager.MODE_LIGHT)
        setCardActive(findViewById(R.id.option_theme_dark), selectedTheme == ThemeManager.MODE_DARK)
        findViewById<LinearLayout?>(R.id.option_theme_system)?.let {
            setCardActive(it, selectedTheme == ThemeManager.MODE_SYSTEM)
        }
    }

    /** 播放器样式选项：点选高亮，完成时统一写入 */
    private fun setupStyleOptions() {
        findViewById<LinearLayout>(R.id.option_style_arc).setOnClickListener {
            selectedStyle = STYLE_ARC; highlightStyle()
        }
        findViewById<LinearLayout>(R.id.option_style_wmd3).setOnClickListener {
            selectedStyle = STYLE_WMD3; highlightStyle()
        }
        findViewById<LinearLayout>(R.id.option_style_ipod).setOnClickListener {
            selectedStyle = STYLE_IPOD; highlightStyle()
        }
        highlightStyle()
    }

    private fun highlightStyle() {
        setCardActive(findViewById(R.id.option_style_arc), selectedStyle == STYLE_ARC)
        setCardActive(findViewById(R.id.option_style_wmd3), selectedStyle == STYLE_WMD3)
        setCardActive(findViewById(R.id.option_style_ipod), selectedStyle == STYLE_IPOD)
    }

    /** 选中卡片用主色描边强调，未选中恢复默认卡片底（drawable 随当前风格主题解析） */
    private fun setCardActive(view: View?, active: Boolean) {
        val ta = obtainStyledAttributes(R.styleable.SkinAttrs)
        val selRes = ta.getResourceId(R.styleable.SkinAttrs_skin_card_selected, R.drawable.bg_card_selected)
        val cardRes = ta.getResourceId(R.styleable.SkinAttrs_skin_card, R.drawable.bg_card)
        ta.recycle()
        view?.setBackgroundResource(if (active) selRes else cardRes)
    }

    /** 切换到指定步骤，刷新步骤可见性、页码点与按钮文案 */
    private fun goToStep(step: Int) {
        currentStep = step.coerceIn(0, STEP_COUNT - 1)
        for (i in steps.indices) {
            steps[i].visibility = if (i == currentStep) View.VISIBLE else View.GONE
        }
        for (i in dots.indices) {
            dots[i].setBackgroundResource(
                if (i == currentStep) R.drawable.bg_dot_active else R.drawable.bg_dot_inactive
            )
        }
        btnNext.setText(if (currentStep == STEP_COUNT - 1) R.string.guide_start else R.string.guide_next)
    }

    /** 完成向导：写入全局风格、样式与完成标记，回到主界面 */
    private fun finishGuide() {
        ThemeManager.setPlayerStyle(this, selectedStyle)
        ThemeManager.setGlobalSkin(this, selectedSkin)
        ThemeManager.setThemeMode(this, selectedTheme)
        ThemeManager.setGuideDone(this, true)
        finish()
    }

    override fun onResume() {
        super.onResume()
    }

    override fun onBackPressed() {
        // 向导中按返回：逐步回退，第一步返回则视为完成（避免卡死）
        if (currentStep > 0) goToStep(currentStep - 1) else finishGuide()
    }
}
