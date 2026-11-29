package com.fangcun.music.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.fangcun.music.R
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sqrt

/**
 * iPod 经典点击转盘（Click Wheel）自绘视图（浅色配色，适配 DW99 方屏）：
 * - 外环四分区：上=Menu、左=上一首、右=下一首、下=播放模式循环切换（分区中心绘标签/图标）；
 * - 中心圆形按键 = 播放/暂停（播放中显示暂停图标、暂停中显示播放图标，与 WMD3 播放页同约定）；
 * - 环带（内缘与外缘之间）沿环拖动，按 [dragMode] 分两种手势：
 *   · DRAG_VOLUME（主菜单页）：音量调节，对齐真 iPod 主菜单的转盘音量手势，
 *     按拖动角度步进（每 VOLUME_STEP_DEG 一格，顺时针加、逆时针减），
 *     直接写 AudioManager STREAM_MUSIC 并夹在 min..max，
 *     调节时中心短暂显示「音量 level/max」并以蓝色弧显示当前音量比例，1.5 秒无操作后恢复；
 *   · DRAG_SCRUB（Now Playing 页）：扫动快进/快退，对齐真 iPod Now Playing 的核心手势，
 *     顺时针扫 = 快进、逆时针扫 = 快退（每 SCRUB_STEP_DEG 一格、每格 SCRUB_STEP_MS），
 *     通过 onScrub(deltaMs) 回调给 Activity 做进度 seek，中心同步显示「‹‹ / ››」提示；
 * - 轻点（位移小于触摸 slop 且未进入拖动）触发分区/中心回调，并给出触觉反馈。
 * 轻点与拖动的判定模式参考 CircularCoverView 的实现。
 */
class ClickWheelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        /** 转盘分区编号（onWheelTap 回调值） */
        const val SECTOR_CENTER = 0   // 中心键：播放/暂停
        const val SECTOR_MENU = 1     // 上扇区：Menu 打开 iPod 主界面
        const val SECTOR_PREV = 2     // 左扇区：上一首
        const val SECTOR_NEXT = 3     // 右扇区：下一首
        const val SECTOR_BOTTOM = 4   // 下扇区：播放模式循环切换

        /** 环带拖动模式 */
        const val DRAG_VOLUME = 0   // 音量调节（主菜单页）
        const val DRAG_SCRUB = 1    // 扫动快进/快退（Now Playing 页）

        /** 判定“拖动”的最小位移（像素） */
        private const val TAP_SLOP_PX = 12f

        /** 环带每拖动该角度（度）改变一格音量：顺时针加、逆时针减 */
        private const val VOLUME_STEP_DEG = 15f

        /** 扫动模式每拖动该角度（度）触发一格 seek：顺时针快进、逆时针快退 */
        private const val SCRUB_STEP_DEG = 10f

        /** 扫动模式每格对应的时间偏移（毫秒） */
        private const val SCRUB_STEP_MS = 3000L

        /** 音量浮层（中心「音量 level/max」+ 蓝色音量弧）显示时长（毫秒） */
        private const val VOLUME_OVERLAY_MS = 1500L

        // 转盘几何比例（按 330dp 转盘标定：外半径 165 / 环带内缘 118 / 中心键 80，
        // 环厚 47dp ≥ 44dp 最小触控目标，按视图实际尺寸等比缩放）
        private const val CENTER_R_FRACTION = 80f / 165f
        private const val INNER_R_FRACTION = 118f / 165f

        /** 顶部扇区文字标签 */
        private const val MENU_LABEL = "MENU"
    }

    /** 转盘交互回调：轻点分区 + 环带拖动音量 + 环带扫动快进/快退 */
    interface OnWheelListener {
        fun onWheelTap(sector: Int)

        /** 环带拖动改变音量后回调（level/max），供 Activity 在标题栏做同步提示 */
        fun onVolumeChanged(level: Int, max: Int)

        /** 环带扫动快进/快退：deltaMs 为相对当前位置的偏移（正=快进、负=快退），供 Activity seek */
        fun onScrub(deltaMs: Long)
    }

    var onWheelListener: OnWheelListener? = null

    /** 音量调节直接走系统 AudioManager（STREAM_MUSIC） */
    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /** 音量浮层的延时清除 */
    private val overlayHandler = Handler(Looper.getMainLooper())
    private val clearOverlayRunnable = Runnable {
        volumeText = null
        invalidate()
    }

    /** 播放状态（决定中心键图标：播放中显示暂停、暂停中显示播放） */
    private var playing = false

    /** 环带拖动模式：DRAG_VOLUME（音量）/ DRAG_SCRUB（扫动快进快退），由 Activity 在进入页面时设置 */
    var dragMode = DRAG_VOLUME
        set(value) {
            field = value
            invalidate()
        }

    /** 环带是否处于音量/扫动拖动态 */
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    /** 按下时落点所在分区（抬起时若判定为轻点则回调该分区） */
    private var downSector = -1

    /** 按下时是否落在可拖动的环带内（中心键与间隙只做轻点，不做拖动） */
    private var canDragFromDown = false

    /** 当前按压高亮的分区（-1 = 无） */
    private var pressedSector = -1

    /** 音量浮层文字（null = 不显示浮层），中心短暂显示「音量 level/max」 */
    private var volumeText: String? = null

    /** 最近一次调节后的音量与上限（绘制蓝色音量弧用） */
    private var volumeLevel = 0
    private var volumeMax = 0

    /** 环带拖动的角度跟踪：上次角度与不足一格的累计角度 */
    private var lastAngle = 0f
    private var angleAccum = 0f

    fun setPlaying(value: Boolean) {
        if (value != playing) {
            playing = value
            invalidate()
        }
    }

    // —— 绘制工具（全部复用，避免 onDraw 分配内存）——
    private val density = resources.displayMetrics.density

    private val paintRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_wheel)
    }
    private val paintOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = ContextCompat.getColor(context, R.color.ipod_wheel_edge)
    }
    private val paintCenter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_panel)
    }
    private val paintCenterPressed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_highlight)
    }
    private val paintHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_highlight)
        alpha = 90
    }
    private val paintIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_text_primary)
    }
    private val paintGlyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_text_secondary)
    }
    private val paintLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_text_secondary)
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val paintOverlayText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ipod_text_primary)
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val fontMetrics = Paint.FontMetrics().also { paintLabel.getFontMetrics(it) }
    private val overlayFontMetrics = Paint.FontMetrics().also { paintOverlayText.getFontMetrics(it) }

    private val sectorPath = Path()
    private val prevPath = Path()
    private val nextPath = Path()
    private val loopPath = Path()
    private val centerIconPath = Path()
    private val arcRectOuter = RectF()
    private val arcRectInner = RectF()

    // —— 触摸：轻点 = 分区/中心回调；环带内沿环拖动 = 音量（主菜单）或扫动快进快退（Now Playing）——
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cx = width / 2f
                val cy = height / 2f
                val outerR = min(width, height) / 2f
                if (outerR <= 0f) return false
                val dx = event.x - cx
                val dy = event.y - cy
                val r = sqrt(dx * dx + dy * dy)
                if (r > outerR) return false   // 转盘圆外不响应
                downX = event.x
                downY = event.y
                moved = false
                // 记录落点分区与是否在可拖动的环带内（中心键/间隙只做轻点，不做拖动）
                downSector = if (r <= outerR * CENTER_R_FRACTION) SECTOR_CENTER
                else sectorAt(event.x, event.y)
                canDragFromDown = r >= outerR * INNER_R_FRACTION
                pressedSector = downSector
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!moved && dx * dx + dy * dy > TAP_SLOP_PX * TAP_SLOP_PX) {
                    moved = true
                    if (canDragFromDown) {
                        // 从环带内起手且位移超过 slop：进入拖动态
                        dragging = true
                        pressedSector = -1
                        lastAngle = angleAt(event.x, event.y)
                        angleAccum = 0f
                        if (dragMode == DRAG_VOLUME) {
                            // 音量模式：立即显示当前音量
                            showVolume(
                                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
                                audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            )
                        } else {
                            // 扫动模式：中心显示快进/快退提示（首次进入先标 ‹‹，随后按角度方向更新）
                            volumeText = context.getString(R.string.ipod_scrub_back)
                            overlayHandler.removeCallbacks(clearOverlayRunnable)
                            overlayHandler.postDelayed(clearOverlayRunnable, VOLUME_OVERLAY_MS)
                            invalidate()
                        }
                    }
                }
                if (dragging) {
                    if (dragMode == DRAG_VOLUME) handleVolumeDrag(event.x, event.y)
                    else handleScrubDrag(event.x, event.y)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                return if (dragging) {
                    // 拖动结束：浮层按最后一次操作的时间继续停留 1.5 秒后自动恢复
                    dragging = false
                    pressedSector = -1
                    invalidate()
                    true
                } else if (!moved) {
                    // 轻点判定口径：抬起时无位移且未进入拖动，不限按压时长；
                    // 触觉反馈后回调分区动作（中心=播放/暂停、左/右=切歌、上=Menu、下=播放模式）
                    pressedSector = -1
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onWheelListener?.onWheelTap(downSector)
                    performClick()
                    invalidate()
                    true
                } else {
                    pressedSector = -1
                    invalidate()
                    false
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedSector = -1
                dragging = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /** 触摸点 → 分区编号（角度分区：上=Menu、右=下一首、下=播放模式、左=上一首） */
    private fun sectorAt(x: Float, y: Float): Int {
        val deg = angleAt(x, y)
        return when {
            deg < 45f || deg >= 315f -> SECTOR_MENU
            deg < 135f -> SECTOR_NEXT
            deg < 225f -> SECTOR_BOTTOM
            else -> SECTOR_PREV
        }
    }

    /** 触摸位置 → 极角：以 12 点钟方向为 0，顺时针 0..360 */
    private fun angleAt(x: Float, y: Float): Float {
        var deg = Math.toDegrees(atan2((y - height / 2f).toDouble(), (x - width / 2f).toDouble())).toFloat() + 90f
        if (deg < 0f) deg += 360f
        if (deg >= 360f) deg -= 360f
        return deg
    }

    /** 角度增量按最短方向折算（跨越 ±180° 时避免跳变） */
    private fun angleDelta(from: Float, to: Float): Float {
        var d = to - from
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    /** 环带拖动 → 音量：按角度步进（顺时针加、逆时针减），每 VOLUME_STEP_DEG 一格 */
    private fun handleVolumeDrag(x: Float, y: Float) {
        val a = angleAt(x, y)
        angleAccum += angleDelta(lastAngle, a)
        lastAngle = a
        var steps = 0
        while (angleAccum >= VOLUME_STEP_DEG) {
            steps++
            angleAccum -= VOLUME_STEP_DEG
        }
        while (angleAccum <= -VOLUME_STEP_DEG) {
            steps--
            angleAccum += VOLUME_STEP_DEG
        }
        if (steps != 0) applyVolumeStep(steps)
    }

    /** 环带拖动 → 扫动快进/快退：按角度步进，顺时针快进、逆时针快退，每 SCRUB_STEP_DEG 一格 */
    private fun handleScrubDrag(x: Float, y: Float) {
        val a = angleAt(x, y)
        angleAccum += angleDelta(lastAngle, a)
        lastAngle = a
        var steps = 0
        while (angleAccum >= SCRUB_STEP_DEG) {
            steps++
            angleAccum -= SCRUB_STEP_DEG
        }
        while (angleAccum <= -SCRUB_STEP_DEG) {
            steps--
            angleAccum += SCRUB_STEP_DEG
        }
        if (steps != 0) applyScrubStep(steps)
    }

    /** 按格数调节 STREAM_MUSIC 音量，夹在 min..max，并刷新音量浮层 */
    private fun applyVolumeStep(steps: Int) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        // getStreamMinVolume 实际 API 28（P）才可用，低于 P 用 0 作为下限
        val min = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC) else 0
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val target = (cur + steps).coerceIn(min, max)
        if (target != cur) {
            // flags=0：不弹系统音量条，由转盘中心的音量浮层呈现
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        showVolume(target, max)
    }

    /** 按格数触发扫动快进/快退（每格 SCRUB_STEP_MS，正=快进、负=快退），中心显示方向提示 */
    private fun applyScrubStep(steps: Int) {
        val deltaMs = steps.toLong() * SCRUB_STEP_MS
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        volumeText = context.getString(if (deltaMs > 0) R.string.ipod_scrub_forward else R.string.ipod_scrub_back)
        overlayHandler.removeCallbacks(clearOverlayRunnable)
        overlayHandler.postDelayed(clearOverlayRunnable, VOLUME_OVERLAY_MS)
        onWheelListener?.onScrub(deltaMs)
        invalidate()
    }

    /** 显示音量浮层（中心「音量 level/max」+ 蓝色音量弧），1.5 秒无操作后自动恢复 */
    private fun showVolume(level: Int, max: Int) {
        volumeText = context.getString(R.string.ipod_volume_fmt, level, max)
        volumeLevel = level
        volumeMax = max
        overlayHandler.removeCallbacks(clearOverlayRunnable)
        overlayHandler.postDelayed(clearOverlayRunnable, VOLUME_OVERLAY_MS)
        onWheelListener?.onVolumeChanged(level, max)
        invalidate()
    }

    /** 环带扇区路径（canvas 角度制：0° = 3 点方向，顺时针为正） */
    private fun annulusSector(
        path: Path,
        cx: Float,
        cy: Float,
        startDeg: Float,
        sweepDeg: Float,
        outerR: Float,
        innerR: Float
    ) {
        path.reset()
        if (sweepDeg <= 0f) return
        arcRectOuter.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        arcRectInner.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
        path.arcTo(arcRectOuter, startDeg, sweepDeg, false)
        path.arcTo(arcRectInner, startDeg + sweepDeg, -sweepDeg, false)
        path.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val outerR = min(width, height) / 2f
        if (outerR <= 0f) return
        val innerR = outerR * INNER_R_FRACTION
        val centerR = outerR * CENTER_R_FRACTION
        val rm = (innerR + outerR) / 2f

        // 外环（浅灰）+ 外缘细描边
        canvas.drawCircle(cx, cy, outerR, paintRing)
        canvas.drawCircle(cx, cy, outerR - paintOutline.strokeWidth / 2f, paintOutline)

        // 轻点反馈：按压扇区高亮（中心键的按压高亮在下方绘制中心圆时条件选色）
        when (pressedSector) {
            SECTOR_MENU -> {
                annulusSector(sectorPath, cx, cy, -135f, 90f, outerR, innerR)
                canvas.drawPath(sectorPath, paintHighlight)
            }
            SECTOR_NEXT -> {
                annulusSector(sectorPath, cx, cy, -45f, 90f, outerR, innerR)
                canvas.drawPath(sectorPath, paintHighlight)
            }
            SECTOR_BOTTOM -> {
                annulusSector(sectorPath, cx, cy, 45f, 90f, outerR, innerR)
                canvas.drawPath(sectorPath, paintHighlight)
            }
            SECTOR_PREV -> {
                annulusSector(sectorPath, cx, cy, 135f, 90f, outerR, innerR)
                canvas.drawPath(sectorPath, paintHighlight)
            }
        }

        // 音量弧：自 12 点方向顺时针按 level/max 扫过的蓝色扇区（音量浮层期间显示）
        if (volumeText != null && volumeMax > 0 && dragMode == DRAG_VOLUME) {
            annulusSector(
                sectorPath, cx, cy, -90f,
                volumeLevel.coerceIn(0, volumeMax) / volumeMax.toFloat() * 360f,
                outerR, innerR
            )
            canvas.drawPath(sectorPath, paintHighlight)
        }

        // 外环四分区标签：上=MENU、左=上一首、右=下一首、下=播放模式循环
        drawLabels(canvas, cx, cy, rm, innerR, outerR)

        // 中心键（按压时高亮蓝、平时浅灰面板色）+ 播放/暂停图标或浮层文字
        canvas.drawCircle(
            cx, cy, centerR,
            if (pressedSector == SECTOR_CENTER) paintCenterPressed else paintCenter
        )
        if (volumeText != null) {
            // 中心短暂显示「音量 level/max」或「快进/快退」提示（按字体度量垂直居中）
            val baseline = cy - (overlayFontMetrics.ascent + overlayFontMetrics.descent) / 2f
            canvas.drawText(volumeText!!, cx, baseline, paintOverlayText)
        } else {
            drawCenterIcon(canvas, cx, cy, centerR)
        }
    }

    /** 外环标签：MENU 文字 + 上一首/下一首/播放模式 图形 */
    private fun drawLabels(canvas: Canvas, cx: Float, cy: Float, rm: Float, innerR: Float, outerR: Float) {
        val g = (outerR - innerR) * 0.42f   // 图形基准尺寸（随环厚等比缩放）
        // 上：MENU 文字（按字体度量垂直居中于扇区中线）
        val baseline = cy - rm - (fontMetrics.ascent + fontMetrics.descent) / 2f
        canvas.drawText(MENU_LABEL, cx, baseline, paintLabel)
        // 左：上一首
        buildPrevGlyph(prevPath, cx - rm, cy, g)
        canvas.drawPath(prevPath, paintGlyph)
        // 右：下一首
        buildNextGlyph(nextPath, cx + rm, cy, g)
        canvas.drawPath(nextPath, paintGlyph)
        // 下：播放模式循环
        buildLoopGlyph(loopPath, cx, cy + rm, g)
        canvas.drawPath(loopPath, paintGlyph)
    }

    /** 上一首图形：右缘竖条 + 指向左侧的三角形 */
    private fun buildPrevGlyph(path: Path, lx: Float, ly: Float, g: Float) {
        path.reset()
        path.moveTo(lx - g * 0.55f, ly)
        path.lineTo(lx + g * 0.20f, ly - g * 0.5f)
        path.lineTo(lx + g * 0.20f, ly + g * 0.5f)
        path.close()
        path.addRect(lx + g * 0.30f, ly - g * 0.5f, lx + g * 0.50f, ly + g * 0.5f, Path.Direction.CW)
    }

    /** 下一首图形：左缘竖条 + 指向右侧的三角形 */
    private fun buildNextGlyph(path: Path, lx: Float, ly: Float, g: Float) {
        path.reset()
        path.moveTo(lx + g * 0.55f, ly)
        path.lineTo(lx - g * 0.20f, ly - g * 0.5f)
        path.lineTo(lx - g * 0.20f, ly + g * 0.5f)
        path.close()
        path.addRect(lx - g * 0.50f, ly - g * 0.5f, lx - g * 0.30f, ly + g * 0.5f, Path.Direction.CW)
    }

    /** 播放模式图形：细环弧 + 顺时针箭头（对应下扇区的播放模式循环切换） */
    private fun buildLoopGlyph(path: Path, lx: Float, ly: Float, g: Float) {
        val rg = g * 0.62f   // 弧半径
        val w = g * 0.18f    // 弧厚度
        // 主弧：自 150° 顺时针扫 240° 至 30°（canvas 角度制），底部留缺口
        annulusSector(path, lx, ly, 150f, 240f, rg + w / 2f, rg - w / 2f)
        // 箭头：弧末端（30° 方向）沿顺时针切线 (-0.5, 0.866) 伸出的小三角
        val ex = lx + rg * 0.866f
        val ey = ly + rg * 0.5f
        val ah = g * 0.30f
        val bw = g * 0.18f
        path.moveTo(ex - 0.5f * ah, ey + 0.866f * ah)
        path.lineTo(ex + 0.866f * bw, ey + 0.5f * bw)
        path.lineTo(ex - 0.866f * bw, ey - 0.5f * bw)
        path.close()
    }

    /** 中心键图标：播放中显示暂停（下一步动作），暂停中显示播放 */
    private fun drawCenterIcon(canvas: Canvas, cx: Float, cy: Float, centerR: Float) {
        val s = centerR * 0.52f   // 图标半尺寸
        if (playing) {
            val barW = s * 0.34f
            val gap = s * 0.30f
            canvas.drawRect(cx - gap / 2f - barW, cy - s * 0.85f, cx - gap / 2f, cy + s * 0.85f, paintIcon)
            canvas.drawRect(cx + gap / 2f, cy - s * 0.85f, cx + gap / 2f + barW, cy + s * 0.85f, paintIcon)
        } else {
            centerIconPath.reset()
            centerIconPath.moveTo(cx - s * 0.7f, cy - s * 0.85f)
            centerIconPath.lineTo(cx - s * 0.7f, cy + s * 0.85f)
            centerIconPath.lineTo(cx + s * 0.85f, cy)
            centerIconPath.close()
            canvas.drawPath(centerIconPath, paintIcon)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        overlayHandler.removeCallbacks(clearOverlayRunnable)
    }
}
