package com.fangcun.music.ui

import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.LinearLayout

/**
 * 手势观察容器：不拦截、不消费子 View 的触摸事件，只在 dispatch 阶段“旁听”，
 * 用于识别整页的横向快扫（fling）：向左滑/向右滑各回调一次。
 * - 播放页主内容层用它实现「向左滑呼出全屏歌词」（覆盖盘面区域也生效）；
 * - 全屏歌词层用它实现「向右滑收起」。
 * 注意：继承 LinearLayout（而非 FrameLayout），保持原布局的 orientation/weight 语义。
 */
class SwipeObserverLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    /** 向左快扫（打开歌词） */
    var onFlingLeft: (() -> Unit)? = null

    /** 向右快扫（收起歌词） */
    var onFlingRight: (() -> Unit)? = null

    private val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onFling(
            e1: MotionEvent?,
            e2: MotionEvent,
            velocityX: Float,
            velocityY: Float
        ): Boolean {
            if (e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            // 横向位移与速度都占主导，且越过阈值才算有效滑动
            if (kotlin.math.abs(dx) < 100f || kotlin.math.abs(dx) <= kotlin.math.abs(dy)) return false
            if (kotlin.math.abs(velocityX) < 600f) return false
            return if (dx < 0) {
                onFlingLeft?.invoke()
                true
            } else {
                onFlingRight?.invoke()
                true
            }
        }
    })

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // 只观察不消费：子 View（盘面 seek、歌词滚动）行为不受影响
        detector.onTouchEvent(event)
        return super.dispatchTouchEvent(event)
    }
}
