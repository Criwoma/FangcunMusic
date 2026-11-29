package com.fangcun.music.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.fangcun.music.model.Song
import java.util.concurrent.Executors

/**
 * 播放页模糊背景加载器（0.10.3 新增）。
 *
 * 职责：把歌曲内嵌封面 → 降采样 → Stack Blur → 交给 UI 铺满整屏当背景。
 * **模糊是我们自己算的**，不依赖封面文件自带的效果（用户明确要求）。
 *
 * 流程与取舍：
 * 1. 读内嵌封面（MediaMetadataRetriever），**直接用 inSampleSize 解码到 [StackBlur.WORK_SIDE]**
 *    以内 —— 先降采样再模糊，比「解大图再糊」快 1~2 个数量级，这是手表上能否流畅的关键；
 * 2. Stack Blur（CPU 滑动窗口，O(n)）；
 * 3. 结果按路径缓存（LruCache），来回切歌不重复计算；
 * 4. 全部在后台单线程串行执行，回调切回主线程；
 * 5. 无封面时回调 null，由 UI 回落到普通背景色（不会留黑块）。
 *
 * 内存：工作图 112px 见方 ARGB_8888 ≈ 50KB，缓存 8 张 ≈ 400KB，对 512MB 级设备安全。
 */
object BlurBackdropLoader {

    /** 缓存条目数（每张约 50KB） */
    private const val CACHE_SIZE = 8

    private val cache = LruCache<String, Bitmap>(CACHE_SIZE)

    private val executor = Executors.newSingleThreadExecutor()

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 异步获取「已模糊的背景图」。
     * @param song 目标歌曲
     * @param radius 模糊半径（工作分辨率上的像素，默认见 [StackBlur.DEFAULT_RADIUS]）
     * @param callback 主线程回调；无封面/失败时为 null
     */
    fun load(song: Song, radius: Int = StackBlur.DEFAULT_RADIUS, callback: (Bitmap?) -> Unit) {
        val key = "${song.data}#$radius"
        cache.get(key)?.let { callback(it); return }
        executor.execute {
            val backdrop = try {
                buildBlurredCover(song.data, radius)
            } catch (e: Exception) {
                null
            }
            if (backdrop != null) cache.put(key, backdrop)
            mainHandler.post { callback(backdrop) }
        }
    }

    /** 同步构建（仅在工作线程调用）：解码小图 → Stack Blur */
    private fun buildBlurredCover(path: String, radius: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        val scaled = try {
            retriever.setDataSource(path)
            val bytes = retriever.embeddedPicture ?: return null
            decodeSmall(bytes, StackBlur.WORK_SIDE)
        } catch (e: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                // 释放失败可忽略
            }
        } ?: return null
        val blurred = StackBlur.blur(scaled, radius)
        if (blurred !== scaled) scaled.recycle()
        return blurred
    }

    /**
     * 只解码到最长边 <= maxSide。
     * 先用 inJustDecodeBounds 拿原图尺寸算 inSampleSize（2 的幂），
     * 再按精确比例 createScaledBitmap 补一次，保证结果确实落在目标尺寸内。
     */
    private fun decodeSmall(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val longest = maxOf(decoded.width, decoded.height)
        if (longest <= maxSide) return decoded
        val ratio = maxSide.toFloat() / longest
        val w = (decoded.width * ratio).toInt().coerceAtLeast(1)
        val h = (decoded.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }
}
