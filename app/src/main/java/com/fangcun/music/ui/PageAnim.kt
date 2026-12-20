package com.fangcun.music.ui

import android.app.Activity
import com.fangcun.music.R

/**
 * 应用内统一的页面过渡（0.11.1）。
 *
 * res/anim 下的四个动画从 0.10.5 就已就绪，但一直没有接入任何跳转，
 * 所有页面都是「啪」地直接切换。这里统一挂上：
 * - [enterAnim]：目标页 onCreate 里调用，淡入 + 自下而上轻微位移；
 * - [exitAnim]：覆盖 finish() 时调用，同时覆盖返回键与代码主动关闭两条路径。
 *
 * 为什么不在 startActivity 之后调用：那样只能覆盖「代码跳转」，
 * 系统返回键触发的关闭仍然没有动画，界面观感会前后不一致。
 */
fun Activity.enterAnim() {
    overridePendingTransition(R.anim.page_in, R.anim.page_out)
}

fun Activity.exitAnim() {
    overridePendingTransition(R.anim.page_back_in, R.anim.page_back_out)
}

/**
 * 样式切换后让播放页自行关闭（0.11.8 修正）。
 *
 * 0.11.6 的做法是播放页收到广播后「自己重开一页再关自己」，
 * 但切换样式时播放页通常在后台，Android 8.1 会拦截后台启动 Activity：
 * 旧页已经 finish、新页又没起来，结果就是**黑屏但音乐还在放**。
 *
 * 现在播放页只负责关自己，新样式的播放页由**前台**的设置页启动
 * （见 SettingsActivity 的 onPlayerStyleChange），启动一定成功。
 *
 * 同时维护 [com.fangcun.music.player.PlayerRouter.activePlayers]，
 * 设置页据此判断栈里到底有没有播放页需要重开。
 *
 * 接收器随 Activity 销毁自动注销，避免 Activity 泄漏与重复注册。
 */
fun Activity.installStyleReload() {
    com.fangcun.music.player.PlayerRouter.activePlayers++
    val receiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            // 只关自己，不在这里重开（后台启动 Activity 会被系统拦截）
            finish()
        }
    }
    androidx.core.content.ContextCompat.registerReceiver(
        this,
        receiver,
        android.content.IntentFilter(com.fangcun.music.player.PlayerRouter.ACTION_STYLE_CHANGED),
        androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
    )
    (this as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.addObserver(
        object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                com.fangcun.music.player.PlayerRouter.activePlayers--
                try {
                    unregisterReceiver(receiver)
                } catch (_: Exception) {
                    // 已注销过，忽略
                }
            }
        }
    )
}
