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
