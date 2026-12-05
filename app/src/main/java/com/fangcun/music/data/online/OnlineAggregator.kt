package com.fangcun.music.data.online

/**
 * 把三家国内源的搜索 / 推荐合并成一组结果（0.10.8）。
 *
 * 三家接口各自在后台线程执行、回调到主线程；这里只做分流、等待和合并：
 * - 默认「全部」时并发请求三家，任一家失败也不会拖垮整页；
 * - 合并用轮询（每家一条、再每家第二条），避免某一家把整页占满；
 * - 同一首歌在多家都出现时按「歌名 + 歌手」去重，保留先出现的那条。
 */
object OnlineAggregator {

    /** 默认顺序：网易云 → 酷狗 → 酷我 */
    val allKinds: List<OnlineKind> = OnlineKind.values().toList()

    fun search(kinds: List<OnlineKind>, query: String, callback: (List<OnlineTrack>) -> Unit) {
        if (query.isBlank()) {
            callback(emptyList())
            return
        }
        collect(kinds, SEARCH_LIMIT, callback) { kind, cb -> searchOne(kind, query, cb) }
    }

    fun recommend(kinds: List<OnlineKind>, callback: (List<OnlineTrack>) -> Unit) {
        collect(kinds, RECOMMEND_LIMIT, callback) { kind, cb -> recommendOne(kind, cb) }
    }

    private const val SEARCH_LIMIT = 30
    private const val RECOMMEND_LIMIT = 18

    private fun collect(
        kinds: List<OnlineKind>,
        limit: Int,
        callback: (List<OnlineTrack>) -> Unit,
        task: (OnlineKind, (List<OnlineTrack>) -> Unit) -> Unit
    ) {
        val sources = kinds.distinct()
        if (sources.isEmpty()) {
            callback(emptyList())
            return
        }
        val results = HashMap<OnlineKind, List<OnlineTrack>>()
        val lock = Any()
        var remaining = sources.size
        var finished = false

        for (kind in sources) {
            task(kind) { list ->
                val merged: List<OnlineTrack>? = synchronized(lock) {
                    if (finished) {
                        null
                    } else {
                        results[kind] = list
                        remaining--
                        if (remaining == 0) {
                            finished = true
                            merge(sources, results, limit)
                        } else {
                            null
                        }
                    }
                }
                if (merged != null) callback(merged)
            }
        }
    }

    private fun searchOne(
        kind: OnlineKind,
        query: String,
        callback: (List<OnlineTrack>) -> Unit
    ) {
        when (kind) {
            OnlineKind.NETEASE -> NeteaseApi.search(query, callback)
            OnlineKind.KUGOU -> KugouApi.search(query, callback)
            OnlineKind.KUWO -> KuwoApi.search(query, callback)
        }
    }

    private fun recommendOne(kind: OnlineKind, callback: (List<OnlineTrack>) -> Unit) {
        when (kind) {
            OnlineKind.NETEASE -> NeteaseApi.recommend(callback)
            OnlineKind.KUGOU -> KugouApi.recommend(callback)
            OnlineKind.KUWO -> KuwoApi.recommend(callback)
        }
    }

    /** 轮询合并 + 跨源去重，总条数不超过 limit */
    private fun merge(
        sources: List<OnlineKind>,
        results: Map<OnlineKind, List<OnlineTrack>>,
        limit: Int
    ): List<OnlineTrack> {
        val lists = sources.map { results[it] ?: emptyList() }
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
