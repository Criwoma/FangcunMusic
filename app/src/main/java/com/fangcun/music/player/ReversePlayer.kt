package com.fangcun.music.player

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import java.io.File
import java.io.RandomAccessFile

/**
 * 真正的倒放引擎（倒放重做）：
 * 旧实现用 MediaPlayer 负倍速（setSpeed(-speed)），展锐 8541E / Android 8.1 的硬件解码器
 * 不支持负速率，一开就异常或无声。这里改为软件倒放：
 *   MediaExtractor + MediaCodec 把曲目解码成 16bit PCM 缓存文件（经 ReverseCacheManager）
 *   → 自后向前按帧反向读取 → 写入 AudioTrack 播放。
 * 全程不依赖系统的负倍速能力，任何能正常解码的曲目都能倒放。
 *
 * 设计要点：
 * - 解码与反向写 AudioTrack 统一在独立 HandlerThread 串行执行，不阻塞主线程与服务；
 * - PCM 缓存交给 ReverseCacheManager：内容敏感键（MD5），同曲只解一次，可被后台预生成命中；
 * - 解码期间通过 onPrepareProgress 实时回报 0-100%，UI 显示“准备中 n%”；
 * - 修复旧版 fromMs bug：startReverse 的 fromMs 是原曲正向位置，反向播放真正从该位置
 *   开始、播到段首/曲首结束，不再恒从曲尾开始；
 * - 弱硬件保底：recentLimitMinutes > 0 时只解码 [fromMs 所在分钟段, +N 分钟)，等待时间
 *   与 PCM 体积同步缩小（默认 0 = 整曲）；
 * - 结束原因经 onFinish 回调（自然到段首 / 解码失败 / 无音轨 / 音频输出创建失败），
 *   MusicService 据此恢复正向或 Toast 提示，不再静默退出。
 */
class ReversePlayer(
    private val cacheDir: File,
    private val onProgress: (positionMs: Int, durationMs: Int) -> Unit,
    private val onPrepareProgress: (percent: Int) -> Unit,
    private val onFinish: (reason: FinishReason) -> Unit
) {

    /** 结束/失败原因（MusicService 据此提示或恢复正向） */
    enum class FinishReason { NATURAL_END, DECODE_FAILED, NO_AUDIO_TRACK, TRACK_CREATE_FAILED }

    companion object {
        private const val MSG_DECODE = 1
        private const val MSG_PLAY = 2
        private const val MSG_PAUSE = 3
    }

    /** 音频参数（缓存文件头解析后有效） */
    private var sampleRate = 44100
    private var channels = 2

    /** 本缓存文件的段起始毫秒（整曲为 0，分段解码时为段首的正曲位置） */
    private var segStartMs = 0L
    private var segEndMs = 0L

    /** 本次反向播放的起始正曲位置（毫秒） */
    private var fromMs = 0

    /**
     * 倒放倍速（0.10.3 新增）：沿用正向播放的当前档位。
     * 旧版倒放恒定 1.0x（AudioTrack 未设 playbackParams），用户切成 1.5x 再倒放会觉得「倍速失灵」。
     * AudioTrack.setPlaybackParams 自 API 23 起支持，DW99 是 API 27，满足条件。
     */
    private var reverseSpeed = 1.0f

    /** 本次反向播放的曲目总时长提示（毫秒），进度回调用 */
    var durationMs = 0
        private set

    /** 当前 PCM 缓存文件 */
    private var pcmFile: File? = null
    private var prepared = false

    /** 反向播放引擎运行状态 */
    private var audioTrack: AudioTrack? = null
    private var playing = false
    private var quit = false

    /** 反向播放游标（PCM 数据区字节位置，“下一块要读的终点”）：暂停保留，重开清零 */
    private var playCursorBytes = -1L

    /** 是否有进行中的反向请求（含解码准备期），供服务判断 isReversing */
    @Volatile
    var reverseRequested = false
        private set

    /** 是否正在解码准备（0-100% 进度期间）；用户可再按一次取消 */
    @Volatile
    var isPreparing = false
        private set

    /** 当前反向播放对应的原曲正向位置（毫秒），UI 显示“真实反向进度” */
    @Volatile
    var currentPositionMs = 0
        private set

    /** 工作线程：解码与反向写 AudioTrack 都在这里串行执行 */
    private val thread = HandlerThread("ReversePlayer").apply { start() }
    private val handler = object : Handler(thread.looper) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                MSG_DECODE -> doDecode(msg)
                MSG_PLAY -> doPlay()
                MSG_PAUSE -> doPause()
            }
        }
    }

    /** 是否正在反向播放（已准备好且未暂停） */
    val isPlaying: Boolean
        get() = playing

    /** 是否已就绪可播放 */
    val isReady: Boolean
        get() = prepared

    /**
     * 请求开始倒放：从原曲 fromMs 位置起反向播放到段首/曲首。
     * recentLimitMinutes > 0 时只解码 fromMs 所在分钟段起的 N 分钟（弱硬件保底，默认 0 整曲）。
     * PCM 缓存命中即秒开；未命中先解码，期间 isPreparing=true 且 onPrepareProgress 回报 0-100%。
     */
    fun startReverse(sourcePath: String, fromMs: Int, durationHintMs: Int, recentLimitMinutes: Int = 0, speed: Float = 1.0f) {
        val start = fromMs.coerceAtLeast(0)
        this.fromMs = start
        this.durationMs = durationHintMs.coerceAtLeast(0)
        // 倍速限定在合理范围：低于 0.25x 基本听不清，高于 3x 在 8541E 上解码跟不上
        this.reverseSpeed = speed.coerceIn(0.25f, 3.0f)
        playCursorBytes = -1L
        reverseRequested = true
        quit = false
        // 弱硬件保底：把解码范围压缩到 [fromMs 所在分钟段, +N 分钟)
        var segStart = 0L
        var segEnd = 0L
        if (recentLimitMinutes > 0 && start > 0) {
            val s = (start / 60000L) * 60000L
            val e = s + recentLimitMinutes * 60000L
            if (e > s && e >= start) {
                segStart = s
                segEnd = e
            }
        }
        segStartMs = segStart
        segEndMs = segEnd
        pcmFile = null
        prepared = false
        isPreparing = true
        handler.removeMessages(MSG_DECODE)
        handler.removeMessages(MSG_PLAY)
        handler.removeMessages(MSG_PAUSE)
        handler.sendMessage(handler.obtainMessage(MSG_DECODE, sourcePath))
    }

    /** 暂停反向播放（保留游标，可 resume 继续） */
    fun pause() {
        if (thread.isAlive) handler.sendMessage(handler.obtainMessage(MSG_PAUSE))
    }

    /** 恢复反向播放（从暂停处继续） */
    fun resume() {
        if (thread.isAlive && prepared) handler.sendMessage(handler.obtainMessage(MSG_PLAY))
    }

    /** 彻底停止并释放资源（含取消进行中的解码准备）；之后可对新曲目重新 startReverse */
    fun stop() {
        reverseRequested = false
        playing = false
        isPreparing = false
        quit = true
        playCursorBytes = -1L
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        releaseTrack()
    }

    // —— 内部：解码（经 ReverseCacheManager，命中缓存直接进播放） ——

    private fun doDecode(msg: Message) {
        val sourcePath = msg.obj as? String ?: return fail(FinishReason.DECODE_FAILED)
        if (quit) return
        // 保底分段只在无整曲缓存时生效：有整曲缓存直接用它（覆盖任意起点）
        val file = ReverseCacheManager.cachedFile(cacheDir, sourcePath, 0)
            ?: ReverseCacheManager.cachedFile(cacheDir, sourcePath, segStartMs)
            ?: run {
                val result = ReverseCacheManager.decodePcm(
                    cacheDir, sourcePath, durationMs,
                    segStartMs = segStartMs, segEndMs = segEndMs,
                    onPercent = { p -> if (!quit && isPreparing) onPrepareProgress(p) },
                    cancelled = { quit }
                )
                if (quit) return
                result.file ?: return fail(
                    when (result.fail) {
                        ReverseCacheManager.DecodeFail.NO_AUDIO_TRACK -> FinishReason.NO_AUDIO_TRACK
                        null, ReverseCacheManager.DecodeFail.DECODE_FAILED -> FinishReason.DECODE_FAILED
                    }
                )
            }
        val header = ReverseCacheManager.readHeader(file)
        if (header == null) return fail(FinishReason.DECODE_FAILED)
        pcmFile = file
        sampleRate = header.sampleRate
        channels = header.channels
        // 段起点以文件头记录的真实首帧位置为准（seek 对齐到上一同步帧时会略有前移）
        segStartMs = header.segStartMs
        prepared = true
        isPreparing = false
        onPrepareProgress(100)
        handler.sendMessage(handler.obtainMessage(MSG_PLAY))
    }

    /** 统一失败出口：清状态并回调原因 */
    private fun fail(reason: FinishReason) {
        isPreparing = false
        playing = false
        reverseRequested = false
        onFinish(reason)
    }

    // —— 内部：反向写入 AudioTrack ——

    private fun doPlay() {
        if (!prepared || quit) return
        val file = pcmFile ?: return fail(FinishReason.DECODE_FAILED)
        val header = ReverseCacheManager.readHeader(file) ?: return fail(FinishReason.DECODE_FAILED)
        sampleRate = header.sampleRate
        channels = header.channels
        segStartMs = header.segStartMs

        playing = true
        val track = ensureTrack() ?: return fail(FinishReason.TRACK_CREATE_FAILED)
        try {
            track.play()
        } catch (e: Exception) {
            playing = false
            releaseTrack()
            return fail(FinishReason.TRACK_CREATE_FAILED)
        }

        val frameBytes = channels * 2
        val bytesPerSec = frameBytes.toLong() * sampleRate
        val chunkBytes = (bytesPerSec / 4).coerceAtLeast(frameBytes.toLong())   // 约 250ms 一块
        val dataLen = file.length() - ReverseCacheManager.HEADER_SIZE
        // 修复旧版 bug：从 fromMs 对应的 PCM 位置开始反向读，而不是恒从数据区末尾
        val startByte = startByteFor(fromMs, dataLen, bytesPerSec)
        val startPos0 = startByte
        // 暂停后恢复：playCursorBytes 存的是「下一块要读的终点」= 已写入块的起点，
        // 从它继续往前读不会重复播放已听过的块（写入成功后才更新，见循环内）。
        var endPos = playCursorBytes.takeIf { it in 1L..dataLen } ?: startByte
        try {
            RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(chunkBytes.toInt())
                while (playing && !quit && endPos > 0) {
                    val chunkStart = (endPos - chunkBytes).coerceAtLeast(0L)
                    val want = (endPos - chunkStart).toInt()
                    raf.seek(ReverseCacheManager.HEADER_SIZE + chunkStart)
                    var off = 0
                    while (off < want) {
                        val n = raf.read(buf, off, want - off)
                        if (n <= 0) break
                        off += n
                    }
                    if (off > 0) {
                        track.write(buf, 0, off)
                        playCursorBytes = chunkStart
                        // 真实反向进度：从起始位置往回退（原曲正向位置，供 UI 与恢复正向用）
                        val elapsedMs = (startPos0 - chunkStart) * 1000L / bytesPerSec
                        currentPositionMs = (fromMs - elapsedMs).coerceAtLeast(0L).toInt()
                        onProgress(currentPositionMs, durationMs)
                    }
                    endPos = chunkStart
                }
            }
        } catch (e: Exception) {
            // 写入异常（如被停止/暂停打断）忽略
        }
        if (quit) return
        if (!playing) return   // 暂停：游标已保留，等 resume 继续
        // 自然播到段首/曲首：反向结束
        playing = false
        reverseRequested = false
        playCursorBytes = -1L
        currentPositionMs = segStartMs.toInt().coerceAtMost(fromMs)
        onProgress(currentPositionMs, durationMs)
        releaseTrack()
        onFinish(FinishReason.NATURAL_END)
    }

    /** fromMs 对应的 PCM 数据区字节位置（相对段起点），并按块边界向下取整 */
    private fun startByteFor(fromMs: Int, dataLen: Long, bytesPerSec: Long): Long {
        val rel = (fromMs.coerceAtLeast(0) - segStartMs.toInt().coerceAtLeast(0)).coerceAtLeast(0)
        val raw = rel.toLong() * bytesPerSec / 1000L
        return raw.coerceIn(0L, dataLen)
    }

    private fun doPause() {
        playing = false
        try { audioTrack?.pause() } catch (e: Exception) {}
    }

    /** 懒创建 AudioTrack（在播放线程中调用） */
    private fun ensureTrack(): AudioTrack? {
        audioTrack?.let { return it }
        val frameBytes = channels * 2
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        return try {
            AudioTrack(
                AudioManager.STREAM_MUSIC,
                sampleRate,
                if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf.coerceAtLeast(frameBytes * sampleRate / 2),
                AudioTrack.MODE_STREAM
            )
        } catch (e: Exception) {
            null
        }.also { track ->
            audioTrack = track
            // 倒放倍速（0.10.3）：AudioTrack 自 API 23 起支持 playbackParams，
            // 与正向播放的倍速档位保持一致；失败则退回 1.0x 正常倒放（不影响可用性）
            if (track != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M
                && Math.abs(reverseSpeed - 1.0f) > 0.01f
            ) {
                try {
                    track.playbackParams = track.playbackParams.setSpeed(reverseSpeed)
                } catch (e: Exception) {
                    // 个别设备不支持变速：忽略，仍以原速倒放
                }
            }
        }
    }

    private fun releaseTrack() {
        try { audioTrack?.pause() } catch (e: Exception) {}
        try { audioTrack?.release() } catch (e: Exception) {}
        audioTrack = null
    }

    /** 调整倒放音量（跟随播放器音量） */
    fun setVolume(vol: Float) {
        try { audioTrack?.setVolume(vol.coerceIn(0f, 1f)) } catch (e: Exception) {}
    }
}
