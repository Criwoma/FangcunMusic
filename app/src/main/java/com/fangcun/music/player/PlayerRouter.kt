package com.fangcun.music.player

import android.content.Context
import android.content.Intent
import com.fangcun.music.ui.CoverFlowPlayerActivity
import com.fangcun.music.ui.IpodPlayerActivity
import com.fangcun.music.ui.MimuxPlayerActivity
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
     * 0.10.5：WMD3 弧形页整页下线（连同专属视图一起删除），历史偏好值 0/1 一律回到 MIMUX 播放页。
     * 0.10.7：新增 Cover Flow（iOS 6 风格 3D 封面墙），值 4。
     */
    fun targetClass(context: Context): Class<*> =
        when (ThemeManager.getPlayerStyle(context)) {
            ThemeManager.STYLE_IPOD -> IpodPlayerActivity::class.java
            ThemeManager.STYLE_COVERFLOW -> CoverFlowPlayerActivity::class.java
            else -> MimuxPlayerActivity::class.java
        }

    /** 构造打开播放页的 Intent（不含 FLAG，由调用方按场景决定） */
    fun intent(context: Context): Intent =
        Intent(context, targetClass(context))

    /**
     * 播放器样式已切换（0.11.6）。
     * 设置页写完偏好后发这条广播，压在栈里的播放页收到就关掉自己。
     */
    const val ACTION_STYLE_CHANGED = "com.fangcun.music.action.PLAYER_STYLE_CHANGED"

    fun notifyStyleChanged(context: Context) {
        context.sendBroadcast(Intent(ACTION_STYLE_CHANGED))
    }

    /**
     * 当前存活的播放页数量（0.11.8）。
     * 设置页据此判断「栈里有没有播放页需要重开」，没有就不必跳转。
     */
    @Volatile
    var activePlayers: Int = 0
}
