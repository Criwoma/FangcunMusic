package com.fangcun.music.ui

import android.graphics.Bitmap

/**
 * Stack Blur（纯 CPU 实现，滑动窗口均值，复杂度 O(w·h)、与半径无关）。
 *
 * 为什么不用系统/GPU 方案（均已核实）：
 * - `RenderEffect.createBlurEffect` + `View.setRenderEffect` 需要 **API 31（Android 12）**；
 * - `ScriptIntrinsicBlur`（RenderScript）自 Android 12 起废弃，AGP 7.2 起 API 已 deprecated；
 * - 目标设备 DW99 是 **Android 8.1 / API 27**，两者都用不了，只能自己算。
 *
 * 为什么用「滑动窗口」而不是教科书版逐像素累加：
 * 逐像素扫窗口是 O(w·h·r)，r=12 时每像素 25 次采样，368×448 放大到的工作图上会明显卡顿。
 * 滑动窗口每像素只做 3 次加减（进一个、出一个、除以窗口长度），复杂度与半径完全无关。
 *
 * 性能策略（决定手表上会不会卡）：
 * 1. **先降采样再模糊**：缩到最长边 [WORK_SIDE] 后处理，像素量降 1~2 个数量级；
 * 2. 模糊图放大铺满屏幕时由双线性插值进一步平滑，看不出块状；
 * 3. 后台单线程串行执行，不与播放/解码抢 CPU。
 */
object StackBlur {

    /** 工作分辨率最长边：368×448 屏幕放大后 112px 的模糊图足够，再高只是白烧 CPU */
    const val WORK_SIDE = 112

    /**
     * 默认半径（在工作分辨率上，单位=像素）。
     *
     * 取值依据：模糊库普遍建议半径不超过 25，因为「半径继续增大带来的模糊收益远小于
     * 提高降采样倍率，而且效率明显下降」；在 112px 工作图上 r=12 相当于原图约 30+ px
     * 的视觉模糊度，足以糊掉封面细节、只留色块氛围——正是「模糊封面当背景」要的效果。
     */
    const val DEFAULT_RADIUS = 12

    /**
     * 对位图做可分离（先横后纵）的滑动窗口模糊，返回新位图，原图不被修改。
     * @param radius 半径（内部收敛到 1..25）
     */
    fun blur(src: Bitmap, radius: Int = DEFAULT_RADIUS): Bitmap {
        val r = radius.coerceIn(1, 25)
        val w = src.width
        val h = src.height
        if (w < 3 || h < 3) return src
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val tmp = IntArray(maxOf(w, h))
        blurPass(pixels, tmp, w, h, r, horizontal = true)
        blurPass(pixels, tmp, w, h, r, horizontal = false)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * 一趟一维模糊：沿 [horizontal] 指定的方向做滑动窗口均值。
     * 窗口为 [i-r, i+r]，越界侧用边缘像素夹取（clamp），避免边缘发黑/透明。
     */
    private fun blurPass(
        pixels: IntArray,
        line: IntArray,
        w: Int,
        h: Int,
        radius: Int,
        horizontal: Boolean
    ) {
        val lines = if (horizontal) h else w          // 有多少条「线」
        val len = if (horizontal) w else h            // 每条线的长度
        val window = radius * 2 + 1
        for (l in 0 until lines) {
            // 取出一条线的像素到 line[]
            for (i in 0 until len) {
                line[i] = if (horizontal) pixels[l * w + i] else pixels[i * w + l]
            }
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            // 初始化窗口，覆盖 [-radius, radius]（越界 clamp）
            for (k in -radius..radius) {
                val c = line[k.coerceIn(0, len - 1)]
                a += (c ushr 24) and 0xFF
                r += (c ushr 16) and 0xFF
                g += (c ushr 8) and 0xFF
                b += c and 0xFF
            }
            for (i in 0 until len) {
                // 当前窗口均值写回
                val packed = ((a / window) shl 24) or
                    ((r / window) shl 16) or
                    ((g / window) shl 8) or
                    (b / window)
                if (horizontal) pixels[l * w + i] = packed else pixels[i * w + l] = packed
                // 窗口右移一格：移出 i-radius，移入 i+radius+1
                val outC = line[(i - radius).coerceIn(0, len - 1)]
                val inC = line[(i + radius + 1).coerceIn(0, len - 1)]
                a += ((inC ushr 24) and 0xFF) - ((outC ushr 24) and 0xFF)
                r += ((inC ushr 16) and 0xFF) - ((outC ushr 16) and 0xFF)
                g += ((inC ushr 8) and 0xFF) - ((outC ushr 8) and 0xFF)
                b += (inC and 0xFF) - (outC and 0xFF)
            }
        }
    }
}
