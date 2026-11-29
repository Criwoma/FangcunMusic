package com.fangcun.music.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.fangcun.music.R

/**
 * 可右滑露出操作的列表项容器（0.10.3 新增）。
 *
 * 交互：手指**向右**拖 → 内容右移 → 左侧露出「收藏 / 删除」两个按钮；
 * 拖过半宽（或有向右的快速滑动）就吸附展开，否则回弹收回。
 *
 * 为什么自己写而不用 ItemTouchHelper：
 * - 需求是「右滑露出两个固定操作」而不是「滑走即执行」——滑走式没法让用户在
 *   收藏和删除之间做选择，而手表上误触代价高，露出来再点更稳；
 * - 368×448 方屏横向空间紧张，两个按钮要按屏宽精确等分，自定义布局最直接。
 *
 * 布局约定（XML 里必须遵守）：
 * - child 0 = 本类 init 时创建的操作层（左侧对齐，宽度 = 半屏）；
 * - child 1 = 内容层（XML 中声明的那一个），随手指平移。
 * FrameLayout 后加的子 View 绘制在上层，所以内容自然盖住操作层。
 */
class SwipeRevealLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    /** 操作层（位于内容之下，内容右移后露出） */
    private lateinit var actionsRow: LinearLayout

    /** 内容层偏移（0 = 收起；正值 = 已向右推开） */
    private var offsetX = 0f

    /** 是否已展开 */
    var isOpen: Boolean = false
        private set

    /** 操作层宽度（半屏，两个按钮各占一半） */
    private var actionWidth = 0

    /** 当前条目对应的歌曲路径（RecyclerView 复用时区分数据） */
    var itemKey: String? = null

    var onFavorite: (() -> Unit)? = null
    var onDelete: (() -> Unit)? = null

    /** 展开状态变化，供列表收起其他项 */
    var onOpenChanged: ((SwipeRevealLayout, Boolean) -> Unit)? = null

    private var velocityTracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var tracking = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        // 操作层：靠左、半屏宽，被内容盖住；内容右移后从左侧露出。
        //
        // ★ 必须给操作层加**圆角**：内容卡片是 16dp 圆角（skin_card），
        //   底下若是直角色块，卡片四个角会透出下层颜色 —— 表现为列表项左侧
        //   出现一条紫/红色竖边（用户实测反馈的「紫色边框」就是这个）。
        //   圆角与卡片一致后，露出的部分天然贴合轮廓。
        actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16 * resources.displayMetrics.density
                setColor(0xFF000000.toInt())
            }
            clipToOutline = true
            // 默认不可见：未滑动时完全不应参与绘制，避免任何 1px 透色
            visibility = INVISIBLE
        }
        addView(actionsRow)
    }

    /**
     * 绑定两个操作按钮。
     * 收藏按钮的文案与底色随「当前是否已收藏」变化，所以每次绑定都重建。
     */
    fun setupActions(favorited: Boolean, onFav: () -> Unit, onDel: () -> Unit) {
        onFavorite = onFav
        onDelete = onDel
        actionsRow.removeAllViews()
        actionsRow.addView(
            actionButton(
                text = context.getString(
                    if (favorited) R.string.favorite_remove else R.string.favorite_add
                ),
                // 已收藏用主色（提示「再点是取消」），未收藏用紫色系做区分
                bg = if (favorited) R.color.mimux_primary else R.color.mimux_accent_6,
                onClick = { onFavorite?.invoke() }
            )
        )
        actionsRow.addView(
            actionButton(
                text = context.getString(R.string.menu_delete),
                bg = R.color.mimux_accent_5,
                onClick = { onDelete?.invoke() }
            )
        )
    }

    /** 等宽操作按钮：白字 + 底色，宽度由 onSizeChanged 统一设定 */
    private fun actionButton(text: String, bg: Int, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            isClickable = true
            setBackgroundColor(ContextCompat.getColor(context, bg))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                close()
                onClick()
            }
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 操作层占半屏：两个按钮各 1/4 屏宽，368 屏上约 92dp，触控够用
        actionWidth = (w * 0.5f).toInt()
        actionsRow.layoutParams = (actionsRow.layoutParams as LayoutParams).apply {
            width = actionWidth
            height = LayoutParams.MATCH_PARENT
        }
        actionsRow.requestLayout()
        if (isOpen) offsetX = actionWidth.toFloat() else offsetX = 0f
        applyOffset()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                tracking = true
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                velocityTracker?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                // 横向位移明显占主导才接管，否则让给列表纵向滚动
                if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    return true
                }
                return false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                // 右滑为正：从「已展开」状态继续右拖不会超过半屏，左拖可收回
                val base = if (isOpen) actionWidth.toFloat() else 0f
                offsetX = (base + dx).coerceIn(0f, actionWidth.toFloat())
                applyOffset()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                // 向右快扫直接展开；向左快扫直接收起；否则看是否过半
                val shouldOpen = when {
                    vx > 400f -> true
                    vx < -400f -> false
                    else -> offsetX > actionWidth / 2f
                }
                if (shouldOpen) open() else close()
                velocityTracker?.recycle()
                velocityTracker = null
                tracking = false
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    /** 展开：内容右移一个操作层宽度 */
    fun open() {
        val wasOpen = isOpen
        isOpen = true
        offsetX = actionWidth.toFloat()
        applyOffset()
        if (!wasOpen) onOpenChanged?.invoke(this, true)
    }

    /** 收起：内容归位 */
    fun close() {
        val wasOpen = isOpen
        isOpen = false
        offsetX = 0f
        applyOffset()
        if (wasOpen) onOpenChanged?.invoke(this, false)
    }

    /** 把偏移应用到内容层（child 1） */
    private fun applyOffset() {
        if (childCount > 1) getChildAt(1).translationX = offsetX
        // 未推动时操作层完全不绘制（INVISIBLE）：这是彻底消除「圆角透色」的最后一道保险，
        // 即便个别设备上 clipToOutline 失效，也不会在静止态露出底色
        actionsRow.visibility = if (offsetX > 0.5f) VISIBLE else INVISIBLE
    }
}
