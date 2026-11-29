package com.fangcun.music.player

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * 倒放 PCM 缓存管理器（倒放重做配套）：
 * - 缓存目录 cacheDir/reverse/，文件名 = MD5(源路径|文件长度|lastModified)，内容变更自动失效；
 * - PCM 文件格式 RVP2：魔数4 + 采样率4 + 声道4 + 总帧数8 + 段起始毫秒4 = 24 字节；
 *   段起始毫秒 = 本文件第一个 PCM 字节对应的原曲正向位置（整曲解码为 0，
 *   “仅倒放最近 N 分钟”分段解码时 > 0）；
 * - 独立低优先级 HandlerThread 执行后台预生成（Service 在 prepare 完成 / 暂停 / 切歌完成等
 *   空闲时机入队），与用户点倒放触发的解码共用一把锁，同曲只需解一次；
 * - LRU 驱逐：按文件 lastModified 从旧到新删除，直到总占用 ≤ 上限（默认 64MB）；
 * - 解码提速：输出缓冲零拷贝直写 FileChannel（复用 MediaCodec 输出缓冲 + 顺序写，
 *   不再每块 seek(length())），保持 MediaCodec 硬解路径。
 */
object ReverseCacheManager {

    /** 解码失败原因 */
    enum class DecodeFail { NO_AUDIO_TRACK, DECODE_FAILED }

    /** 一次解码的结果：成功带缓存文件；取消时两者皆空；失败带原因 */
    class DecodeResult(val file: File?, val fail: DecodeFail?)

    /** PCM 文件头解析结果 */
    class PcmHeader(val sampleRate: Int, val channels: Int, val totalFrames: Long, val segStartMs: Long)

    private const val DIR_NAME = "reverse"
    private const val MAGIC = "RVP2"
    /** 文件头长度：魔数4 + 采样率4 + 声道4 + 总帧数8 + 段起始毫秒4 = 24 字节 */
    const val HEADER_SIZE = 24
    /** 缓存总上限（字节）：64MB ≈ 44.1kHz 立体声 16bit 约 6 分钟 PCM */
    const val DEFAULT_MAX_BYTES = 64L * 1024L * 1024L

    /** 解码进度回调节流间隔（毫秒） */
    private const val PROGRESS_INTERVAL_MS = 200L
    private const val PREFETCH_THREAD_NAME = "ReversePrefetch"

    /** 解码互斥：预生成与用户触发共用，同曲只解一次 */
    private val decodeLock = Any()

    /** 预生成代次：换歌/取消时 +1，排队中与执行中的旧预生成随即自行退出 */
    @Volatile
    private var prefetchGeneration = 0

    private var prefetchThread: HandlerThread? = null
    private var prefetchHandler: Handler? = null

    // —— 缓存键与文件 ——

    /** 内容敏感缓存键：源路径 + 文件长度 + lastModified 的 MD5（内容变更自动失效，碰撞概率可忽略） */
    fun keyFor(sourcePath: String): String {
        val f = File(sourcePath)
        val identity = "$sourcePath|${f.length()}|${f.lastModified()}"
        val digest = MessageDigest.getInstance("MD5").digest(identity.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    /** 缓存目录（cacheDir/reverse/） */
    fun reverseDir(baseDir: File): File = File(baseDir, DIR_NAME)

    private fun fileFor(baseDir: File, sourcePath: String, segStartMs: Long): File {
        val suffix = if (segStartMs > 0) "_s$segStartMs" else ""
        return File(reverseDir(baseDir), "rv_${keyFor(sourcePath)}$suffix.pcm")
    }

    /** 命中的缓存文件（不存在或头部无效返回 null）；命中时刷新 lastModified 作为 LRU 新鲜度 */
    fun cachedFile(baseDir: File, sourcePath: String, segStartMs: Long = 0): File? {
        val f = fileFor(baseDir, sourcePath, segStartMs)
        if (!f.isFile) return null
        if (readHeader(f) == null) {
            f.delete()
            return null
        }
        f.setLastModified(System.currentTimeMillis())
        return f
    }

    /** 读取 PCM 文件头，无效返回 null */
    fun readHeader(file: File): PcmHeader? {
        if (!file.isFile || file.length() < HEADER_SIZE) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(HEADER_SIZE)
                raf.readFully(head)
                val buf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
                val magic = StringBuilder().apply {
                    repeat(4) { append(buf.get().toInt().toChar()) }
                }.toString()
                if (magic != MAGIC) return null
                val sampleRate = buf.int
                val channels = buf.int
                val frames = buf.long
                val segStart = buf.int
                if (sampleRate <= 0 || channels <= 0 || frames <= 0 || segStart < 0) return null
                PcmHeader(sampleRate, channels, frames, segStart.toLong())
            }
        } catch (e: Exception) {
            null
        }
    }

    // —— 解码入口 ——

    /**
     * 取得（或解码生成）sourcePath 的倒放 PCM 缓存。
     * segStartMs/segEndMs 非 0 时只解码 [segStartMs, segEndMs) 段（“仅倒放最近 N 分钟”保底）；
     * 预生成与用户触发共用一把锁，同一时刻只解一个——后者排队等前者完成后直接命中缓存。
     * onPercent：解码进度 0-100（解码线程回调，节流约 200ms）；cancelled：轮询取消。
     */
    fun decodePcm(
        baseDir: File,
        sourcePath: String,
        durationHintMs: Int,
        segStartMs: Long = 0,
        segEndMs: Long = 0,
        onPercent: ((Int) -> Unit)? = null,
        cancelled: () -> Boolean = { false }
    ): DecodeResult = synchronized(decodeLock) {
        cachedFile(baseDir, sourcePath, segStartMs)?.let { return DecodeResult(it, null) }
        val dir = reverseDir(baseDir)
        if (!dir.exists()) dir.mkdirs()
        if (!dir.isDirectory) return DecodeResult(null, DecodeFail.DECODE_FAILED)
        val target = fileFor(baseDir, sourcePath, segStartMs)
        val tmp = File(dir, target.name + ".tmp")
        val fail = decodeToPcm(sourcePath, tmp, durationHintMs, segStartMs, segEndMs, onPercent, cancelled)
        if (cancelled()) {
            tmp.delete()
            return DecodeResult(null, null)   // 取消：不算失败，调用方以 cancelled 判断
        }
        if (fail != null) {
            tmp.delete()
            return DecodeResult(null, fail)
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.delete()
            return DecodeResult(null, DecodeFail.DECODE_FAILED)
        }
        // 新缓存落盘后按 LRU 驱逐超限文件
        enforceLimit(baseDir)
        DecodeResult(target, null)
    }

    /**
     * 后台低优先级预生成：空闲时机入队当前曲。
     * 同一时刻只排一个——新请求使代次 +1，排队中与执行中的旧解码循环随即自行退出。
     */
    fun enqueuePrefetch(baseDir: File, sourcePath: String, durationHintMs: Int) {
        cancelPrefetches()
        val gen = prefetchGeneration
        ensureThread().post {
            if (gen != prefetchGeneration) return@post
            decodePcm(baseDir, sourcePath, durationHintMs, cancelled = { gen != prefetchGeneration })
        }
    }

    /** 取消全部排队/执行中的预生成（换歌、退出倒放等场景调用） */
    fun cancelPrefetches() {
        prefetchGeneration++
    }

    /** 释放预生成线程（Service 销毁时调用） */
    fun shutdown() {
        cancelPrefetches()
        synchronized(this) {
            prefetchThread?.quitSafely()
            prefetchThread = null
            prefetchHandler = null
        }
    }

    /** LRU 驱逐：按 lastModified 从旧到新删除 *.pcm，直到总占用 ≤ maxBytes（Service 启动与每次落盘后调用）；至少保留最近使用的一个 */
    fun enforceLimit(baseDir: File, maxBytes: Long = DEFAULT_MAX_BYTES) {
        val dir = reverseDir(baseDir)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".pcm") } ?: return
        var total = 0L
        for (f in files) total += f.length()
        if (total <= maxBytes) return
        // 最旧的先删；dropLast(1) 保住最近使用的一个——单曲 PCM 本身超上限时不误删刚生成的缓存
        for (f in files.sortedBy { it.lastModified() }.dropLast(1)) {
            if (total <= maxBytes) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    /** 缓存总占用（字节），供设置页“倒放缓存占用”入口使用 */
    fun totalBytes(baseDir: File): Long {
        val files = reverseDir(baseDir).listFiles { f -> f.isFile && f.name.endsWith(".pcm") } ?: return 0
        var total = 0L
        for (f in files) total += f.length()
        return total
    }

    // —— 内部：MediaCodec 硬解 → PCM 文件 ——

    /** 成功返回 null（tmp 已完整写好，调用方改名），失败返回原因（tmp 已删除） */
    private fun decodeToPcm(
        sourcePath: String,
        tmp: File,
        durationHintMs: Int,
        segStartMs: Long,
        segEndMs: Long,
        onPercent: ((Int) -> Unit)?,
        cancelled: () -> Boolean
    ): DecodeFail? {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        var sampleRate = 0
        var channels = 0
        var totalBytes = 0L
        try {
            if (!File(sourcePath).isFile) return DecodeFail.DECODE_FAILED
            extractor = MediaExtractor()
            extractor.setDataSource(sourcePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return DecodeFail.NO_AUDIO_TRACK
            extractor.selectTrack(trackIndex)
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            // 进度分母：分段时取段跨度，整曲时取总时长（宿主传入优先，其次格式自带）
            val totalMs = durationHintMs.takeIf { it > 0 }
                ?: (if (format.containsKey(MediaFormat.KEY_DURATION))
                    (format.getLong(MediaFormat.KEY_DURATION) / 1000L).toInt() else 0)
            val spanMs = when {
                segStartMs > 0 && segEndMs > segStartMs -> segEndMs - segStartMs
                totalMs > 0 -> totalMs.toLong()
                else -> 0L
            }
            val segStartUs = segStartMs * 1000L
            val segEndUs = if (segEndMs > segStartMs) segEndMs * 1000L else Long.MAX_VALUE
            if (segStartMs > 0) {
                extractor.seekTo(segStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var eosQueued = false
            var wroteOutput = false
            var firstOutputPtsUs = -1L
            var lastTick = System.currentTimeMillis()
            RandomAccessFile(tmp, "rw").use { out ->
                out.setLength(0)
                out.write(ByteArray(HEADER_SIZE))   // 头占位，解码完成后回填
                val fileChannel = out.channel
                while (!outputDone && !cancelled()) {
                    if (!inputDone && !eosQueued) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf == null) {
                                inputDone = true
                            } else {
                                inBuf.clear()
                                val size = extractor.readSampleData(inBuf, 0)
                                if (size < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    eosQueued = true
                                } else {
                                    val pts = extractor.sampleTime
                                    if (pts > segEndUs) {
                                        // 分段解码到达段尾：提前收尾
                                        codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        eosQueued = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, size, pts, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                if (firstOutputPtsUs < 0) firstOutputPtsUs = info.presentationTimeUs
                                // 复用输出缓冲零拷贝顺序写（不再每块 seek(length())）
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                while (outBuf.hasRemaining()) fileChannel.write(outBuf)
                                totalBytes += info.size
                                wroteOutput = true
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        else -> {
                            // INFO_TRY_AGAIN_LATER：继续循环
                        }
                    }

                    // 解码进度 0-100：按最近入队的采样时间相对段起点推进，节流约 200ms
                    val now = System.currentTimeMillis()
                    if (onPercent != null && spanMs > 0 && now - lastTick >= PROGRESS_INTERVAL_MS) {
                        lastTick = now
                        val refUs = if (firstOutputPtsUs >= 0 && segStartMs == 0L) firstOutputPtsUs else segStartUs
                        val pct = ((info.presentationTimeUs - refUs) * 100L / (spanMs * 1000L)).toInt()
                            .coerceIn(0, 100)
                        onPercent(pct)
                    }
                }
            }

            if (cancelled()) return DecodeFail.DECODE_FAILED   // 调用方先查 cancelled，区分取消与失败
            if (!wroteOutput || totalBytes <= 0) return DecodeFail.DECODE_FAILED

            val frames = totalBytes / (channels * 2)
            if (frames <= 0 || sampleRate <= 0 || channels <= 0) return DecodeFail.DECODE_FAILED
            // 回填真实文件头：段起点用首帧真实 PTS（seek 对齐到上一同步帧时略有前移）
            val actualSegStartMs = when {
                segStartMs > 0 && firstOutputPtsUs >= 0 -> firstOutputPtsUs / 1000L
                segStartMs > 0 -> segStartMs
                else -> (firstOutputPtsUs.takeIf { it > 0 } ?: 0L) / 1000L
            }
            writeHeader(tmp, sampleRate, channels, frames, actualSegStartMs)
            return null
        } catch (e: Exception) {
            return DecodeFail.DECODE_FAILED
        } finally {
            try { codec?.stop() } catch (e: Exception) {}
            try { codec?.release() } catch (e: Exception) {}
            try { extractor?.release() } catch (e: Exception) {}
        }
    }

    /** 回填文件头（魔数 + 采样率 + 声道 + 总帧数 + 段起始毫秒） */
    private fun writeHeader(file: File, sampleRate: Int, channels: Int, frames: Long, segStartMs: Long) {
        val buf = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MAGIC.toByteArray(Charsets.US_ASCII))
        buf.putInt(sampleRate)
        buf.putInt(channels)
        buf.putLong(frames)
        buf.putInt(segStartMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        RandomAccessFile(file, "rw").use { out ->
            out.seek(0)
            out.write(buf.array())
        }
    }

    // —— 预生成线程 ——

    /** 懒创建低优先级预生成线程 */
    private fun ensureThread(): Handler {
        synchronized(this) {
            if (prefetchHandler == null) {
                val t = object : HandlerThread(PREFETCH_THREAD_NAME) {
                    override fun run() {
                        // 后台优先级：预生成忙在正常播放的空闲里，不抢占前台播放与 UI
                        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                        super.run()
                    }
                }
                t.start()
                prefetchThread = t
                prefetchHandler = Handler(t.looper)
            }
            return prefetchHandler!!
        }
    }
}
