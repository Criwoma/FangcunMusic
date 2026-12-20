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
 * 样式切换后强制刷新播放页（0.11.6）。
 *
 * 此前在设置里换播放器样式只是写偏好，必须退回到主界面再点进播放页才生效；
 * 如果播放页还压在栈里，用户看到的就是「切了没反应」。
 * 播放页在 onCreate 里调用本方法注册监听，收到
 * [com.fangcun.music.player.PlayerRouter.ACTION_STYLE_CHANGED] 后
 * 立刻按新样式重开一页并关掉自己。
 *
 * 接收器随 Activity 销毁自动注销，避免 Activity 泄漏与重复注册。
 */
fun Activity.installStyleReload() {
    val receiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            startActivity(com.fangcun.music.player.PlayerRouter.intent(this@installStyleReload))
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
                try {
                    unregisterReceiver(receiver)
                } catch (_: Exception) {
                    // 已注销过，忽略
                }
            }
        }
    )
}
