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
 * 专辑封面加载器：从音频文件的内嵌图片解析封面位图。
 * - 后台单线程顺序解析，避免手表设备上的并发开销；
 * - 结果按文件路径做内存 LruCache，列表滑动时不重复解码；
 * - 位图统一缩到最长边约 256px 控制内存占用（列表 44dp / 播放页 48dp 足够）。
 */
object AlbumArtLoader {

    /** 目标位图最长边（像素） */
    private const val TARGET_SIDE = 256

    /** 内存缓存：key = 歌曲文件路径 */
    private val cache = LruCache<String, Bitmap>(64)

    /** 单线程后台执行器：封面解析属于轻量 IO，串行即可 */
    private val executor = Executors.newSingleThreadExecutor()

    /** 回调统一切回主线程 */
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 异步加载歌曲内嵌封面；无封面或解析失败时回调 null。
     * @param callback 主线程回调
     */
    fun load(song: Song, callback: (Bitmap?) -> Unit) {
        cache.get(song.data)?.let { callback(it); return }
        executor.execute {
            var bitmap: Bitmap? = null
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(song.data)
                val bytes = retriever.embeddedPicture
                if (bytes != null) bitmap = decodeScaled(bytes, TARGET_SIDE)
            } catch (e: Exception) {
                // 文件不可读或无内嵌封面：静默返回 null，界面显示占位图
            } finally {
                try {
                    retriever.release()
                } catch (e: Exception) {
                    // 释放失败可忽略
                }
            }
            if (bitmap != null) cache.put(song.data, bitmap)
            mainHandler.post { callback(bitmap) }
        }
    }

    /** 解码内嵌图片并按 inSampleSize 缩到最长边约 maxSide 像素 */
    private fun decodeScaled(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
