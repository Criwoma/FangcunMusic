package com.fangcun.music.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.fangcun.music.R

/**
 * 睡眠定时器（0.10.3）：到点自动暂停播放。
 *
 * 设计要点：
 * - 手表场景刚需：戴着表听歌入睡，定时到点自动停，避免整夜耗电与耳机扰人；
 * - 与 Service 生命周期绑定：Service 被杀时定时器随之失效（Handler 在主线程，
 *   onDestroy 里显式 stop，避免残留 Runnable 让已销毁的 Service 被强引用）；
 * - 只做「暂停」不做「停止」：暂停保留进度，醒来按下播放即可续听，
 *   符合手表端操作成本高的现实；真正的停止交给用户主动操作；
 * - 剩余时间按 30 秒粒度广播给 UI（[remainingMinuteLabel]），
 *   避免每秒广播导致手表端 UI 反复重绘耗电。
 */
class SleepTimer(
    private val onExpire: () -> Unit,
    private val onTick: (remainingMs: Long) -> Unit
) {
    companion object {
        /** 可选时长档位（分钟）：手表屏幕小，档位化比拼输入更可靠 */
        val OPTIONS_MIN = intArrayOf(5, 10, 15, 20, 30, 45, 60, 90)

        private const val TICK_MS = 30_000L
    }

    private val handler = Handler(Looper.getMainLooper())

    /** 到期时间点（SystemClock.elapsedRealtime 基准），0 = 未启用 */
    private var deadlineMs = 0L

    /** 当前档位（分钟），0 = 未启用；供 UI 显示 */
    var minutes: Int = 0
        private set

    val isActive: Boolean get() = minutes > 0

    /** 剩余毫秒；未启用返回 0 */
    fun remainingMs(): Long {
        if (deadlineMs == 0L) return 0
        return (deadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    }

    /** 设置定时（分钟）；0 或负数表示关闭 */
    fun set(context: Context, min: Int) {
        cancel()
        if (min <= 0) {
            toast(context, context.getString(R.string.sleep_timer_off))
            return
        }
        minutes = min
        // 用 elapsedRealtime 而非 currentTimeMillis：休眠时后者会跳变，前者单调递增
        deadlineMs = SystemClock.elapsedRealtime() + min * 60_000L
        scheduleTick()
        toast(context, context.getString(R.string.sleep_timer_set, min))
    }

    /** 取消定时（不提示，供内部复用） */
    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        deadlineMs = 0L
        minutes = 0
    }

    /** 关闭并提示 */
    fun cancelWithToast(context: Context) {
        val wasActive = isActive
        cancel()
        if (wasActive) toast(context, context.getString(R.string.sleep_timer_off))
    }

    private fun scheduleTick() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (deadlineMs == 0L) return
                val remaining = remainingMs()
                if (remaining <= 0) {
                    // 到点：先清状态再回调，避免回调内再次读到旧值
                    deadlineMs = 0L
                    minutes = 0
                    onExpire()
                } else {
                    onTick(remaining)
                    // 剩余不足一轮时收敛到到期那一刻，避免最后一段拖长
                    handler.postDelayed(this, minOf(TICK_MS, remaining))
                }
            }
        }, minOf(TICK_MS, remainingMs()))
    }

    /** 剩余时间的粗粒度文案：“12 分钟”/“不足 1 分钟”；未启用返回 null */
    fun remainingLabel(context: Context): String? {
        if (!isActive) return null
        val mins = ((remainingMs() + 59_999L) / 60_000L).toInt()
        return if (mins <= 0) context.getString(R.string.sleep_timer_less_than_min)
        else context.getString(R.string.sleep_timer_remaining, mins)
    }

    private fun toast(context: Context, msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}
