package com.fangcun.music.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.fangcun.music.R
import com.fangcun.music.ui.compose.GuideScreen
import com.fangcun.music.ui.compose.MimuTheme

/**
 * 激活向导（整页重写为 Compose + MIMUX）。
 *
 * 首次使用 / 未完成向导时由 MainActivity 拉起；设置页「使用指南」也可重看，
 * 两条入口都只 startActivity(GuideActivity)，所以类名、包名、清单项保持不变。
 *
 * ★ 这一版删掉的过时内容：
 *   - 全局风格选择（global_skin）：全应用已固定 MIMUX，不再让用户选一套不存在的风格；
 *   - 「完全遵循 WMD3」与「更多菜单换样式」的说法：WMD3 播放页已整页下线。
 *
 * ★ 保留的行为：
 *   - 播放器样式写入 ThemeManager.setPlayerStyle（选中即写，等同于原来的「完成时统一写入」）；
 *   - 「开始使用 / 跳过」写 ThemeManager.setGuideDone(this, true)，下次启动不再自动出现；
 *   - 从设置页重看：不读 guide_done 做拦截，随时可再次打开。
 *
 * 窗口主题显式指定 MIMUX Window（清单里 GuideActivity 没有 android:theme，
 * 不指定会继承应用主题，进页瞬间闪一下旧底色）。
 */
class GuideActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须在 super.onCreate 之前：窗口底色在 Activity 创建时就已确定
        setTheme(R.style.Theme_WatchMusic_Mimux_Window)
        super.onCreate(savedInstanceState)
        enterAnim()

        val activity = this
        val initialStyle = ThemeManager.getPlayerStyle(activity)

        setContent {
            MimuTheme.Wrap {
                GuideScreen(
                    initialStyle = initialStyle,
                    onStyleChange = { style -> ThemeManager.setPlayerStyle(activity, style) },
                    onFinish = { completeGuide() },
                    onSkip = { completeGuide() }
                )
            }
        }
    }

    /** 完成 / 跳过向导：只写完成标记并退出，其余偏好已在选择时落盘 */
    private fun completeGuide() {
        ThemeManager.setGuideDone(this, true)
        finish()
    }
}
