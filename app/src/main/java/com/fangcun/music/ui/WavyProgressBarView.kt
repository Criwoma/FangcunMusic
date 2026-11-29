package com.fangcun.music.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.min
import kotlin.math.sin

/**
 * WMD3 波浪线进度条（官方 LinearWavyProgressIndicator 的 View 自绘实现）：
 * - 已播段为行进的波浪线，未播段为同高度平直轨道；圆头端帽；主色进度 + 次色轨道；
 * - 三参数与官方规格一致：amplitude（波幅）/ wavelength（波长）/ waveSpeed（行进速度）；
 * - 支持横向拖动 seek（onSeekListener，刻度 0..1000，与其它进度控件一致）。
 */
class WavyProgressBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 波浪条拖动回调（进度刻度 0..1000） */
    interface OnSeekListener {
        fun onSeekStart()
        fun onSeekProgress(progress: Int)
        fun onSeekEnd(progress: Int)
    }

    var onSeekListener: OnSeekListener? = null

    /** 播放进度（0..1000），由状态广播驱动；拖动期间以触摸值为准 */
    private var progress = 0
    private var dragging = false
    private var downX = 0f
    private var moved = false

    fun setProgress(p: Int) {
        val c = p.coerceIn(0, 1000)
        if (c != progress && !dragging) {
            progress = c
            invalidate()
        }
    }

    // —— 官方三参数（px 换算）——
    private val density = resources.displayMetrics.density
    private val wavelength = 34f * density   // 波长
    private val amplitude = 8f * density     // 波幅
    private val waveSpeed = 90f * density    // 波形行进速度（px/s）
    private val strokeW = 6f * density       // 线宽

    /** 波形相位（随时间行进）与波幅呼吸调制 */
    private var phase = 0f
    private var lastFrameMs = 0L

    private val paintWave = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokeW
        color = 0xFF5EEAD4.toInt()
    }
    private val paintTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokeW
        color = 0xFF2A3533.toInt()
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
        paintWave.color = primary
        paintTrack.color = track
        paintThumb.color = primary
        // halo：主色 RGB + 固定 alpha 0x33（原写法会丢掉主色 alpha，MIMUX 蓝下会变不透明深色）
        paintHalo.color = (primary and 0x00FFFFFF) or 0x33000000
        invalidate()
    }


    // —— 触摸：横向拖动 = seek ——
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                moved = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && kotlin.math.abs(event.x - downX) > 12f * density) {
                    moved = true
                    dragging = true
                    onSeekListener?.onSeekStart()
                }
                if (dragging) updateFromTouch(event.x)
                return true
            }
            MotionEvent.ACTION_UP -> {
                return if (dragging) {
                    dragging = false
                    updateFromTouch(event.x)
                    onSeekListener?.onSeekEnd(progress)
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

    /** 触摸位置换算进度：左端 0，右端 1000 */
    private fun updateFromTouch(x: Float) {
        val w = width.coerceAtLeast(1)
        progress = (x / w * 1000f).toInt().coerceIn(0, 1000)
        onSeekListener?.onSeekProgress(progress)
        invalidate()
    }

    /** attach 时按当前风格主题刷新颜色（进入界面即套用） */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resolveColors()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.coerceAtLeast(1)
        val h = height
        val cy = h / 2f
        val usable = (w - strokeW).coerceAtLeast(1f)
        val endX = usable * progress / 1000f

        // 轨道：平直线
        canvas.drawLine(strokeW / 2f, cy, w - strokeW / 2f, cy, paintTrack)

        // 波浪进度线：从 0 到进度端点画行进正弦波（官方 amplitude/wavelength/waveSpeed 形态）
        if (endX > 3f) {
            val now = SystemClock.elapsedRealtime()
            val dt = if (lastFrameMs == 0L) 16L else (now - lastFrameMs).coerceIn(0, 64)
            lastFrameMs = now
            phase = (phase + dt * waveSpeed / 1000f) % wavelength
            // 波幅呼吸调制：让波浪“活”起来（0.75~1.0 倍渐变）
            val breath = 0.75f + 0.25f * sin(now / 700.0 * 2 * Math.PI).toFloat()
            val amp = amplitude * breath
            val step = 3f * density
            var x = strokeW / 2f
            val path = android.graphics.Path()
            path.moveTo(x, cy)
            while (x < endX) {
                val y = cy + amp * sin(2.0 * Math.PI * (x + phase) / wavelength).toFloat()
                path.lineTo(x, y)
                x += step
            }
            canvas.drawPath(path, paintWave)
            // 端点 thumb：光晕 + 实心圆
            val endY = cy + amp * sin(2.0 * Math.PI * (endX + phase) / wavelength).toFloat()
            canvas.drawCircle(min(endX, w - strokeW / 2f), endY, 8f * density, paintHalo)
            canvas.drawCircle(min(endX, w - strokeW / 2f), endY, 5f * density, paintThumb)
            // 波形持续行进
            postInvalidateOnAnimation()
        }
    }
}
