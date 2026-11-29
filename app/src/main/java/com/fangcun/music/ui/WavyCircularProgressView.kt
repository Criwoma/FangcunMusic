package com.fangcun.music.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * WMD3 环形波浪进度视图（官方 WavyCircularProgressIndicator 形态）：
 * - 波浪线环绕中心：已播段为主色波浪（半径随正弦起伏），未播段为同半径平直轨道圆；
 * - 进度端点随「播放位置/时长」顺时针推进 —— 一整圈 = 一首歌的时长；
 * - 波形相位仅在播放中行进、随倍速缩放，暂停即静止 —— 变化速度跟随歌曲而非恒定动画；
 * - 沿环拖动 = seek（刻度 0..1000），中心留空放播放/暂停按钮。
 */
class WavyCircularProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** 环形进度条拖动回调（进度刻度 0..1000） */
    interface OnSeekListener {
        fun onSeekStart()
        fun onSeekProgress(progress: Int)
        fun onSeekEnd(progress: Int)
    }

    var onSeekListener: OnSeekListener? = null

    /** 播放进度（0..1000），由状态广播驱动；拖动期间以触摸值为准 */
    private var progress = 0
    private var dragging = false

    fun setProgress(p: Int) {
        val c = p.coerceIn(0, 1000)
        if (c != progress && !dragging) {
            progress = c
            invalidate()
        }
    }

    /** 播放状态：控制波形相位是否行进 */
    private var playing = false
    private var speedFactor = 1.0f

    fun setPlaying(p: Boolean) {
        if (playing == p) return
        playing = p
        if (p) lastFrameMs = SystemClock.elapsedRealtime()
        invalidate()
    }

    /** 倍速缩放波形行进速度（倒放取绝对值的下限） */
    fun setSpeedFactor(factor: Float) {
        speedFactor = kotlin.math.abs(factor).coerceAtLeast(0.5f)
    }

    // —— 绘制参数（官方 amplitude/wavelength/waveSpeed 的环形对应）——
    private val density = resources.displayMetrics.density
    private val strokeW = 6f * density
    private val waveCount = 10          // 每整圈波峰数（波长 = 圆周/10）
    private val amplitude = 7f * density // 波幅
    private val phaseSpeedDeg = 110f     // 波形相位行进速度（度/秒，播放中）

    /** 波形相位（度）与帧计时 */
    private var phaseDeg = 0f
    private var lastFrameMs = 0L

    private val paintWave = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokeW
        color = 0xFF5EEAD4.toInt()
    }
    private val paintTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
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

    private val wavePath = Path()

    // —— 触摸：沿环拖动 = seek ——
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    dragging = true
                    onSeekListener?.onSeekStart()
                }
                updateFromTouch(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                return if (dragging) {
                    dragging = false
                    updateFromTouch(event.x, event.y)
                    onSeekListener?.onSeekEnd(progress)
                    true
                } else {
                    // 轻点：无默认动作（留空），保证不误触 seek
                    true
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

    /** 触摸位置换算进度：以 12 点钟方向为 0，顺时针一周 = 0..1000 */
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
        val ringR = radius - strokeW / 2f - 2f * density

        // 波形相位推进：仅播放中行进（暂停静止 —— 变化速度跟随歌曲而非恒定动画）
        val now = SystemClock.elapsedRealtime()
        if (playing) {
            val dt = (now - lastFrameMs).coerceIn(0, 64)
            phaseDeg = (phaseDeg + dt * phaseSpeedDeg * speedFactor / 1000f) % 360f
            postInvalidateOnAnimation()
        }
        lastFrameMs = now

        // 轨道：平直圆
        canvas.drawCircle(cx, cy, ringR, paintTrack)

        // 波浪已播段：从 12 点钟方向到当前进度的正弦调制弧线
        val endA = progress / 1000f * 360f
        if (endA > 1.5f) {
            wavePath.reset()
            var a = 0f
            val step = 2f
            while (a <= endA) {
                val rad = Math.toRadians((a - 90f).toDouble())
                val r = ringR + amplitude * sin(2.0 * Math.PI * waveCount * a / 360.0 + Math.toRadians(phaseDeg.toDouble())).toFloat()
                val px = cx + cos(rad).toFloat() * r
                val py = cy + sin(rad).toFloat() * r
                if (a == 0f) wavePath.moveTo(px, py) else wavePath.lineTo(px, py)
                a += step
            }
            // 收尾补上精确端点，避免 step 取整造成毛刺
            val endRad = Math.toRadians((endA - 90f).toDouble())
            val endR = ringR + amplitude * sin(2.0 * Math.PI * waveCount * endA / 360.0 + Math.toRadians(phaseDeg.toDouble())).toFloat()
            wavePath.lineTo(cx + cos(endRad).toFloat() * endR, cy + sin(endRad).toFloat() * endR)
            canvas.drawPath(wavePath, paintWave)
            // 端点 thumb：光晕 + 实心圆
            val tx = cx + cos(endRad).toFloat() * endR
            val ty = cy + sin(endRad).toFloat() * endR
            canvas.drawCircle(tx, ty, 8f * density, paintHalo)
            canvas.drawCircle(tx, ty, 5f * density, paintThumb)
        }
    }
}
