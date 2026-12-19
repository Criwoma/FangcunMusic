package com.fangcun.music.onlineext

import android.os.Handler
import android.os.Looper
import com.fangcun.music.data.online.OnlineBridge
import com.fangcun.music.data.online.OnlineCallback
import com.fangcun.music.data.online.OnlineProviderInfo
import com.fangcun.music.data.online.OnlineTrack
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 在线扩展入口（0.11.0）。
 *
 * 由宿主用 DexClassLoader 反射实例化，必须保持 public 无参构造器。
 * 三家源并发请求，结果按「每家一条」轮询合并，并按歌名 + 歌手跨源去重。
 */
class OnlineBridgeImpl : OnlineBridge {

    companion object {
        /** 与清单里的 version 对应；改扩展时同步改 online.json 的 extension.version */
        private const val VERSION = "1"
    }

    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(6)

    override fun version(): String = VERSION

    override fun providers(): List<OnlineProviderInfo> = listOf(
        OnlineProviderInfo(
            id = "netease",
            name = "网易云音乐",
            desc = "国内曲库，搜索歌名或歌手后直接播放完整歌曲。",
            license = "公开网页接口 · 版权归各唱片公司"
        ),
        OnlineProviderInfo(
            id = "kugou",
            name = "酷狗音乐",
            desc = "国内曲库，优先列出可直接播放的免费曲目。",
            license = "公开接口 · 版权归各唱片公司"
        ),
        OnlineProviderInfo(
            id = "kuwo",
            name = "酷我音乐",
            desc = "国内曲库，搜索后直接播放可用的曲目。",
            license = "公开接口 · 版权归各唱片公司"
        )
    )

    override fun search(kinds: List<String>, query: String, callback: OnlineCallback) {
        run(kinds, query, false, callback)
    }

    override fun recommend(kinds: List<String>, callback: OnlineCallback) {
        run(kinds, "", true, callback)
    }

    private fun run(
        kinds: List<String>,
        query: String,
        recommend: Boolean,
        callback: OnlineCallback
    ) {
        val order = normalize(kinds)
        val results = HashMap<String, List<OnlineTrack>>()
        val latch = CountDownLatch(order.size)

        for (kind in order) {
            pool.execute {
                val list = try {
                    fetch(kind, query, recommend)
                } catch (e: Exception) {
                    emptyList()
                }
                synchronized(results) { results[kind] = list }
                latch.countDown()
            }
        }

        // 合并放到独立任务：不占用主线程，也不让最后一家卡住回调
        pool.execute {
            try {
                latch.await(25, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            val merged = synchronized(results) {
                merge(order, results, if (recommend) 18 else 30)
            }
            main.post { callback.onResult(merged) }
        }
    }

    private fun normalize(kinds: List<String>): List<String> {
        val picked = LinkedHashSet<String>()
        for (kind in kinds) {
            if (kind.isNotBlank()) picked.add(kind.trim())
        }
        if (picked.isEmpty()) {
            picked.add("netease")
            picked.add("kugou")
            picked.add("kuwo")
        }
        return picked.toList()
    }

    private fun fetch(kind: String, query: String, recommend: Boolean): List<OnlineTrack> =
        when (kind) {
            "netease" -> if (recommend) NeteaseApi.recommend() else NeteaseApi.search(query)
            "kugou" -> if (recommend) KugouApi.recommend() else KugouApi.search(query)
            "kuwo" -> if (recommend) KuwoApi.recommend() else KuwoApi.search(query)
            else -> emptyList()
        }

    /** 轮询合并 + 跨源去重，总条数不超过 limit */
    private fun merge(
        order: List<String>,
        results: Map<String, List<OnlineTrack>>,
        limit: Int
    ): List<OnlineTrack> {
        val lists = order.map { results[it] ?: emptyList() }
        val out = ArrayList<OnlineTrack>(limit)
        val seen = HashSet<String>()
        var index = 0
        while (out.size < limit) {
            var added = false
            for (list in lists) {
                if (index >= list.size) continue
                added = true
                val track = list[index]
                if (seen.add(keyOf(track))) {
                    out.add(track)
                    if (out.size >= limit) break
                }
            }
            if (!added) break
            index++
        }
        return out
    }

    private fun keyOf(track: OnlineTrack): String =
        (track.title + "|" + track.artist)
            .lowercase()
            .replace(Regex("[\\s\\-_—·,，.。:：;；!！?？'\"“”‘’()（）\\[\\]【】]+"), "")
}
