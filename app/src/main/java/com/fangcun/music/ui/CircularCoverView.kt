package com.fangcun.music.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.min

/**
 * WMD3 弧形进度视图（无封面形态，对应官方 ArcProgressIndicator）：
 * - 中心不放封面，仅外圈弧形进度环：轨道 + 主色进度弧 + 端点 thumb；
 * - 手指沿环拖动即可 seek（进度刻度 0..1000）；
 * - 轻点任意处回调 performClick()，由外层决定动作（呼出/收起全屏歌词）。
 * 播放器风格切换的承载视图：后续新增风格（如带封面的 iPod 风格）在此扩展。
 */
class CircularCoverView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        /** 播放页风格编号（设置中持久化；后续新风格在此扩展） */
        const val STYLE_WMD3 = 0

        /** 判定“轻点”（呼出歌词）的最大按压时长 */
        private const val TAP_MAX_MS = 250L

        /** 判定“拖动 seek”的最小位移（像素） */
        private const val TAP_SLOP_PX = 12f

        /**
         * 外圈可拖动轨道带宽度（占视图短边半径的比例）。
         * 弧形版进度环紧贴播放键后，中央会被 FAB 覆盖；只有最外圈这一带
         * 响应拖动 seek，中心区域放行给播放键自身的点击，避免抢事件。
         */
        private const val DRAG_BAND_FRACTION = 0.34f
    }

    /** 弧形进度条拖动回调（进度刻度 0..1000） */
    interface OnSeekListener {
        fun onSeekStart()
        fun onSeekProgress(progress: Int)
        fun onSeekEnd(progress: Int)
    }

    var onSeekListener: OnSeekListener? = null

    var style: Int = STYLE_WMD3
        set(value) {
            field = value
            invalidate()
        }

    /** 播放进度（0..1000），由状态广播驱动；拖动期间以触摸值为准 */
    private var progress = 0
    private var dragging = false
    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    fun setProgress(p: Int) {
        val c = p.coerceIn(0, 1000)
        if (c != progress && !dragging) {
            progress = c
            invalidate()
        }
    }

    // —— 绘制工具（全部复用，避免 onDraw 分配内存）——
    private val paintTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 8f * resources.displayMetrics.density
        color = 0xFF2A3533.toInt()
    }
    private val paintArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 8f * resources.displayMetrics.density
        color = 0xFF5EEAD4.toInt()
    }
    private val paintThumb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF5EEAD4.toInt()
    }
    private val paintHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x335EEAD4
    }
    /** 按当前风格主题刷新画笔颜色：进度色走 skin_primary，底轨走 skin_on_surface_variant */
    private fun resolveColors() {
        val ta = context.obtainStyledAttributes(com.fangcun.music.R.styleable.SkinAttrs)
        val primary = ta.getColor(com.fangcun.music.R.styleable.SkinAttrs_skin_primary, 0xFF5EEAD4.toInt())
        val track = ta.getColor(com.fangcun.music.R.styleable.SkinAttrs_skin_on_surface_variant, 0xFF2A3533.toInt())
        ta.recycle()
        paintArc.color = primary
        paintTrack.color = track
        paintThumb.color = primary
        // halo：主色 RGB + 固定 alpha 0x33（原写法会丢掉主色 alpha，MIMUX 蓝下会变不透明深色）
        paintHalo.color = (primary and 0x00FFFFFF) or 0x33000000
        invalidate()
    }

    private val arcRect = RectF()

    // —— 触摸：外圈轨道带拖动 = seek；中心区域放行给播放键；轨道轻点 = 呼出歌词 ——
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downAt = SystemClock.uptimeMillis()
                downX = event.x
                downY = event.y
                moved = false
                // 中心区域（播放键所在）不消费，放行给下方 FAB 响应播放/暂停
                if (!inDragBand(event.x, event.y)) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!moved && dx * dx + dy * dy > TAP_SLOP_PX * TAP_SLOP_PX) {
                    moved = true
                    dragging = true
                    onSeekListener?.onSeekStart()
                }
                if (dragging) updateFromTouch(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                return if (dragging) {
                    dragging = false
                    updateFromTouch(event.x, event.y)
                    onSeekListener?.onSeekEnd(progress)
                    true
                } else if (SystemClock.uptimeMillis() - downAt < TAP_MAX_MS) {
                    // 轨道带轻点：交给点击监听（呼出/收起全屏歌词）
                    performClick()
                    true
                } else {
                    false
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    onSeekListener?.onSeekEnd(progress)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * 判断触摸点是否落在外圈可拖动轨道带上（沿半径方向）。
     * 中央会被播放键覆盖，只有这一带响应 seek，避免抢播放键点击事件。
     */
    private fun inDragBand(x: Float, y: Float): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val radius = Math.min(width, height) / 2f
        if (radius <= 0f) return false
        val dist = Math.hypot((x - cx).toDouble(), (y - cy).toDouble()).toFloat()
        return dist >= radius * (1f - DRAG_BAND_FRACTION)
    }

    /** 触摸位置换算为进度：以 12 点钟方向为 0，顺时针一周 = 0..1000 */
    private fun updateFromTouch(x: Float, y: Float) {
        val cx = width / 2f
        val cy = height / 2f
        var deg = Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat() + 90f
        if (deg < 0f) deg += 360f
        progress = (deg / 360f * 1000f).toInt().coerceIn(0, 1000)
        onSeekListener?.onSeekProgress(progress)
        invalidate()
    }

    /** attach 时按当前风格主题刷新颜色（进入界面即套用） */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resolveColors()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) / 2f
        if (radius <= 0f) return

        val density = resources.displayMetrics.density
        val ringStroke = 8f * density
        val ringR = radius - ringStroke / 2f - 2f * density

        drawProgressRing(canvas, cx, cy, ringR)
    }

    /** 弧形进度环（WMD3 ArcProgressIndicator 形态）：轨道 + 主色进度弧 + 端点 thumb */
    private fun drawProgressRing(canvas: Canvas, cx: Float, cy: Float, ringR: Float) {
        canvas.drawCircle(cx, cy, ringR, paintTrack)
        if (progress > 0) {
            val sweep = progress / 1000f * 360f
            arcRect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
            canvas.drawArc(arcRect, -90f, sweep, false, paintArc)
        }
        // 端点 thumb：光晕 + 实心圆
        val angle = Math.toRadians((progress / 1000f * 360f - 90f).toDouble())
        val tx = cx + Math.cos(angle).toFloat() * ringR
        val ty = cy + Math.sin(angle).toFloat() * ringR
        canvas.drawCircle(tx, ty, 8f * resources.displayMetrics.density, paintHalo)
        canvas.drawCircle(tx, ty, 5f * resources.displayMetrics.density, paintThumb)
    }
}
