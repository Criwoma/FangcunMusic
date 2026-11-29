package com.fangcun.music.player

import android.content.Context
import android.content.Intent
import com.fangcun.music.ui.IpodPlayerActivity
import com.fangcun.music.ui.PlayerActivity
import com.fangcun.music.ui.ThemeManager

/**
 * 播放页路由（0.10.3 新增）。
 *
 * 为什么需要单独抽出来：主界面、通知栏、iPod 主菜单、播放页「更多」菜单
 * 都要「打开当前用户所选样式的播放页」。此前只有主界面按样式分发，
 * 通知栏与部分入口写死进弧形版 —— 用户选了 iPod，点通知却跳到弧形版，
 * 表现上就像「iPod 播放器不见了」。所有入口统一走这里，杜绝再写死。
 */
object PlayerRouter {

    /**
     * 目标播放页 Class。
     * 「完全遵循 WMD3」播放页已下线，历史偏好值 1 与弧形版一样回到 PlayerActivity。
     */
    fun targetClass(context: Context): Class<*> =
        if (ThemeManager.getPlayerStyle(context) == ThemeManager.STYLE_IPOD) {
            IpodPlayerActivity::class.java
        } else {
            PlayerActivity::class.java
        }

    /** 构造打开播放页的 Intent（不含 FLAG，由调用方按场景决定） */
    fun intent(context: Context): Intent =
        Intent(context, targetClass(context))
}
