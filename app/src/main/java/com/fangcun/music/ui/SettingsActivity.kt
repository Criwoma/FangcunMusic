package com.fangcun.music.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.fangcun.music.BuildConfig
import com.fangcun.music.R
import com.fangcun.music.data.TrashManager
import com.fangcun.music.data.UpdateChecker
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaybackPrefs
import com.fangcun.music.player.ResumeStore
import com.fangcun.music.player.SleepTimer
import com.fangcun.music.ui.compose.MimuTheme
import com.fangcun.music.ui.compose.SettingsScreen

/**
 * 设置页（0.10.3 用 MIMUX 官方控件整页重做）。
 *
 * 重做前的实现是 971 行手写 View 代码：三套皮肤分支（MD3 / WMD3 / iPod）、
 * 自绘圆点、手工拼圆角 —— 观感与 HyperOS 无关，且每加一个设置项都要在
 * 三个 build*Content 里各写一遍。现在改为 Compose + miuix 官方组件，
 * 数据由本 Activity 读写偏好，UI 只负责展示与回调。
 *
 * 保留的行为：
 * - 全局风格（MD3 / MIMUX）、深浅色、播放器样式（WMD3 弧形 / iPod）；
 * - 模糊封面背景开关与档位；
 * - 睡眠定时档位（下发 MusicService 指令，倒计时活在 Service 内）；
 * - 启动时恢复上次播放（ResumeStore）；
 * - 回收站入口、使用指南、版本号。
 */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MimuTheme.Wrap {
                // 界面状态从偏好初始化；改动后立即回写偏好并同步状态
                var mimuxSkin by remember { mutableStateOf(ThemeManager.isMimux(this)) }
                var themeMode by remember { mutableIntStateOf(ThemeManager.getThemeMode(this)) }
                var playerStyle by remember { mutableIntStateOf(normalizeStyle(ThemeManager.getPlayerStyle(this))) }
                var backdropEnabled by remember { mutableStateOf(PlaybackPrefs.isBackdropEnabled(this)) }
                var backdropRadius by remember { mutableIntStateOf(PlaybackPrefs.backdropRadius(this)) }
                var sleepMinutes by remember { mutableIntStateOf(PlaybackPrefs.sleepMinutes(this)) }
                var resumeEnabled by remember { mutableStateOf(ResumeStore.isEnabled(this)) }
                // 检查更新状态：初始为「点击检查」，检查后显示结果
                var updateSummary by remember { mutableStateOf("点击检查更新") }

                SettingsScreen(
                    mimuxSkin = mimuxSkin,
                    onSkinChange = { on ->
                        ThemeManager.setGlobalSkin(
                            this,
                            if (on) ThemeManager.SKIN_MIMUX else ThemeManager.SKIN_MD3
                        )
                        mimuxSkin = on
                        // 风格是整树换肤：必须重建 Activity 才生效（Compose 主题只包住本页）
                        recreate()
                    },
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        ThemeManager.setThemeMode(this, mode)
                        themeMode = mode
                        recreate()
                    },
                    playerStyle = playerStyle,
                    onPlayerStyleChange = { style ->
                        ThemeManager.setPlayerStyle(this, style)
                        playerStyle = style
                        toast(getString(R.string.style_applied, styleName(style)))
                    },
                    backdropEnabled = backdropEnabled,
                    onBackdropEnabledChange = { on ->
                        PlaybackPrefs.setBackdropEnabled(this, on)
                        backdropEnabled = on
                    },
                    backdropLevel = backdropLabel(backdropRadius),
                    onBackdropLevelClick = {
                        backdropRadius = cycleBackdropLevel(backdropRadius)
                        PlaybackPrefs.setBackdropRadius(this, backdropRadius)
                    },
                    sleepLabel = if (sleepMinutes > 0) "$sleepMinutes 分钟" else "关闭",
                    onSleepClick = {
                        sleepMinutes = nextSleepMinutes(sleepMinutes)
                        PlaybackPrefs.setSleepMinutes(this, sleepMinutes)
                        // 下发到 Service：真正的倒计时在 Service 里，锁屏/退出设置页仍继续
                        MusicService.send(this, MusicService.ACTION_SLEEP_TIMER) {
                            putExtra(MusicService.EXTRA_SLEEP_MINUTES, sleepMinutes)
                        }
                    },
                    resumeEnabled = resumeEnabled,
                    onResumeChange = { on ->
                        ResumeStore.setEnabled(this, on)
                        resumeEnabled = on
                    },
                    trashCount = TrashManager.count(this),
                    onOpenTrash = { startActivity(android.content.Intent(this, TrashActivity::class.java)) },
                    versionName = BuildConfig.VERSION_NAME,
                    updateSummary = updateSummary,
                    onCheckUpdate = {
                        updateSummary = "正在检查…"
                        UpdateChecker.check(BuildConfig.VERSION_NAME) { r ->
                            updateSummary = when {
                                r.error != null -> "检查失败（${r.error}）"
                                r.hasUpdate -> "发现新版本 ${r.latestVersion}"
                                else -> "已是最新版本"
                            }
                            // 有更新时弹详情，让用户能直接去下载
                            if (r.hasUpdate && r.downloadUrl != null) {
                                showUpdateDialog(r)
                            }
                        }
                    },
                    onOpenLicense = { showLicense() },
                    onBack = { finish() },
                    onOpenGuide = { startActivity(android.content.Intent(this, GuideActivity::class.java)) }
                )
            }
        }
    }

    /**
     * 播放器样式归一化：「完全遵循 WMD3」播放页已下线，
     * 历史偏好值 1 一律视为弧形版（否则老用户会卡在一个打不开的样式上）。
     */
    private fun normalizeStyle(style: Int): Int =
        if (style == ThemeManager.STYLE_IPOD) ThemeManager.STYLE_IPOD else ThemeManager.STYLE_ARC

    private fun styleName(style: Int): String = getString(
        if (style == ThemeManager.STYLE_IPOD) R.string.style_ipod else R.string.style_arc
    )

    /** 模糊档位循环：轻 6 → 标准 12 → 重 20 → 轻 */
    private fun cycleBackdropLevel(current: Int): Int = when {
        current <= 8 -> 12
        current <= 14 -> 20
        else -> 6
    }

    private fun backdropLabel(radius: Int): String {
        val name = when {
            radius <= 8 -> getString(R.string.backdrop_light)
            radius >= 16 -> getString(R.string.backdrop_heavy)
            else -> getString(R.string.backdrop_normal)
        }
        return getString(R.string.backdrop_level_fmt, name, radius)
    }

    /** 睡眠档位循环：关 → 15 → 30 → 60 → 关 */
    private fun nextSleepMinutes(current: Int): Int = when {
        current <= 0 -> 15
        current < 30 -> 30
        current < 60 -> 60
        else -> 0
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /**
     * 发现新版本时的对话框：展示版本号、更新说明，并提供「前往下载」。
     *
     * 不在这里直接下载安装：手表存储与安装权限受限，直接拉起系统浏览器
     * 让用户自己决定何时下载，比应用内静默下载更可控。
     */
    private fun showUpdateDialog(result: UpdateChecker.Result) {
        val notes = result.releaseNotes?.take(500) ?: "（该版本没有填写更新说明）"
        androidx.appcompat.app.AlertDialog.Builder(
            android.view.ContextThemeWrapper(this, R.style.ThemeOverlay_WatchMusic_Mimux_Dialog)
        )
            .setTitle("发现新版本 ${result.latestVersion}")
            .setMessage("当前版本：${result.currentVersion}\n\n$notes")
            .setPositiveButton("前往下载") { _, _ ->
                try {
                    startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(result.downloadUrl)
                        )
                    )
                } catch (e: Exception) {
                    toast("无法打开浏览器，请手动访问项目主页")
                }
            }
            .setNegativeButton("以后再说", null)
            .show()
    }

    /**
     * 开源许可说明。
     *
     * 为什么要有这一项：项目以 GPL-3.0 开源并附加「禁止商用」条款，
     * 用户有权在应用内看到这些约束，而不是只能去仓库翻 LICENSE。
     */
    private fun showLicense() {
        androidx.appcompat.app.AlertDialog.Builder(
            android.view.ContextThemeWrapper(this, R.style.ThemeOverlay_WatchMusic_Mimux_Dialog)
        )
            .setTitle("开源许可")
            .setMessage(
                "本软件以 GNU GPL v3 开源，并依 GPLv3 第 7 条附加「禁止盈利」条款：\n\n" +
                    "· 可自由使用、修改、分发；\n" +
                    "· 分发修改版须同样以 GPL-3.0 开源；\n" +
                    "· 禁止付费销售、广告/内购变现、付费服务捆绑等营利行为；\n" +
                    "· 软件按现状提供，不附带担保。\n\n" +
                    "完整条款见仓库根目录 LICENSE 文件。\n" +
                    "商业授权需另行联系作者。"
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
