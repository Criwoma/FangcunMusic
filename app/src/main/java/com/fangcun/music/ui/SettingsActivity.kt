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
import com.fangcun.music.player.AppVolume
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlaybackPrefs
import com.fangcun.music.player.SpeakerVolume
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
                var themeMode by remember { mutableIntStateOf(ThemeManager.getThemeMode(this)) }
                var playerStyle by remember { mutableIntStateOf(normalizeStyle(ThemeManager.getPlayerStyle(this))) }
                var backdropEnabled by remember { mutableStateOf(PlaybackPrefs.isBackdropEnabled(this)) }
                var backdropRadius by remember { mutableIntStateOf(PlaybackPrefs.backdropRadius(this)) }
                var sleepMinutes by remember { mutableIntStateOf(PlaybackPrefs.sleepMinutes(this)) }
                // 实验性：200× 倍速（0.10.5），打开后倍速弹层从滑杆变为数字输入
                var turboSpeed by remember { mutableStateOf(PlaybackPrefs.isTurboSpeedEnabled(this)) }
                // 扬声器保护（0.10.5）：外放默认 50%，设置里可关
                var speakerGuard by remember { mutableStateOf(SpeakerVolume.isGuardEnabled(this)) }
                // 音量细度（0.10.6）：滑杆步进，默认 7%
                var volumeStep by remember { mutableStateOf(AppVolume.step(this)) }
                var resumeEnabled by remember { mutableStateOf(ResumeStore.isEnabled(this)) }
                // 检查更新状态：初始为「点击检查」，检查后显示结果
                var updateSummary by remember { mutableStateOf("点击检查更新") }

                SettingsScreen(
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
                    backdropRadius = backdropRadius,
                    onBackdropRadiusChange = { radius ->
                        backdropRadius = radius
                        PlaybackPrefs.setBackdropRadius(this, radius)
                    },
                    sleepMinutes = sleepMinutes,
                    onSleepMinutesChange = { minutes ->
                        sleepMinutes = minutes
                        PlaybackPrefs.setSleepMinutes(this, minutes)
                        // 下发到 Service：真正的倒计时在 Service 里，锁屏/退出设置页仍继续
                        MusicService.send(this, MusicService.ACTION_SLEEP_TIMER) {
                            putExtra(MusicService.EXTRA_SLEEP_MINUTES, minutes)
                        }
                    },
                    volumeStep = volumeStep,
                    onVolumeStepChange = { step ->
                        AppVolume.setStep(this, step)
                        volumeStep = step
                    },
                    speakerGuard = speakerGuard,
                    onSpeakerGuardChange = { on ->
                        SpeakerVolume.setGuardEnabled(this, on)
                        speakerGuard = on
                        // 打开时立刻生效一次（当前若在外放且音量偏高，会降到 50%）
                        if (on) SpeakerVolume.applyGuardIfNeeded(this)
                    },
                    turboSpeed = turboSpeed,
                    onTurboSpeedChange = { on ->
                        PlaybackPrefs.setTurboSpeedEnabled(this, on)
                        turboSpeed = on
                        // 关掉时把当前倍速拉回 8× 以内：否则服务里还挂着 60× / 200× 的快进
                        if (!on) {
                            val cur = kotlin.math.abs(MusicService.lastSnapshot?.speed ?: 1f)
                            if (cur > MusicService.MAX_NORMAL_SPEED) {
                                MusicService.send(this, MusicService.ACTION_SET_SPEED) {
                                    putExtra(MusicService.EXTRA_SPEED_VALUE, MusicService.MAX_NORMAL_SPEED)
                                }
                            }
                        }
                    },
                    resumeEnabled = resumeEnabled,
                    onResumeChange = { on ->
                        ResumeStore.setEnabled(this, on)
                        resumeEnabled = on
                    },
                    trashCount = TrashManager.count(this),
                    onOpenTrash = { startActivity(android.content.Intent(this, TrashActivity::class.java)) },
                    onOpenOnline = { startActivity(android.content.Intent(this, OnlineActivity::class.java)) },
                    onOpenFonts = { startActivity(android.content.Intent(this, FontActivity::class.java)) },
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
     * 播放器样式归一化：WMD3 弧形页已整页下线（历史值 0/1），一律回到 MIMUX；
     * 只有 iPod 是另一个独立样式。
     */
    private fun normalizeStyle(style: Int): Int =
        if (style == ThemeManager.STYLE_IPOD) ThemeManager.STYLE_IPOD else ThemeManager.STYLE_MIMUX

    private fun styleName(style: Int): String =
        if (style == ThemeManager.STYLE_IPOD) getString(R.string.style_ipod) else "MIMUX 播放器"

    // 0.10.5：模糊档位与睡眠档位改由 MIMUX 下拉控件直接给出真实值，
    // 原来的 cycleBackdropLevel / backdropLabel / nextSleepMinutes 已删除。

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /**
     * 发现新版本时的对话框：展示版本号、更新说明，并提供「前往下载」。
     *
     * 不在这里直接下载安装：手表存储与安装权限受限，直接拉起系统浏览器
     * 让用户自己决定何时下载，比应用内静默下载更可控。
     */
    private fun showUpdateDialog(result: UpdateChecker.Result) {
        val notes = result.releaseNotes?.take(500) ?: "（该版本没有填写更新说明）"
        // 0.10.5 修复：这里原来传的是 ThemeOverlay.WatchMusic.Mimux.Dialog。
        // ThemeOverlay 只覆盖颜色，不带 AppCompat 的 alertDialogStyle / 按钮色属性，
        // show() 时 inflate 按钮会抛「Failed to resolve attribute」→ 直接闪退
        // （2026-11-29 真机 dropbox 崩溃记录）。必须用**完整**的对话框主题。
        androidx.appcompat.app.AlertDialog.Builder(
            this, R.style.Theme_WatchMusic_Mimux_AlertDialog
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
        // 同 showUpdateDialog：必须用完整对话框主题（overlay 会让 Button 解析不到属性 → 闪退）
        androidx.appcompat.app.AlertDialog.Builder(
            this, R.style.Theme_WatchMusic_Mimux_AlertDialog
        )
            .setTitle("开源许可与致谢")
            .setMessage(
                "本软件以 GNU GPL v3 开源，并依 GPLv3 第 7 条附加「禁止盈利」条款：\n\n" +
                    "· 可自由使用、修改、分发；\n" +
                    "· 分发修改版须同样以 GPL-3.0 开源；\n" +
                    "· 禁止付费销售、广告/内购变现、付费服务捆绑等营利行为；\n" +
                    "· 软件按现状提供，不附带担保。\n\n" +
                    "完整条款见仓库根目录 LICENSE 文件。\n" +
                    "商业授权需另行联系作者。\n\n" +
                    "—— 致谢 ——\n" +
                    "Kotlin · Jetpack Compose · AndroidX · Miuix 官方控件\n" +
                    "Gradle / AGP · Android 开源项目（MediaPlayer / MediaStore）\n" +
                    "LRCLIB 歌词 · MusicBrainz 曲库 · Cover Art Archive 封面\n" +
                    "Radio Browser 网络电台\n" +
                    "得意黑 Smiley Sans · 霞鹜新晰黑 LXGW Neo XiHei · Space Grotesk（均为 OFL）\n\n" +
                    "本项目全部使用 AI 开发，无法保证代码质量，请评估后果后使用。"
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
