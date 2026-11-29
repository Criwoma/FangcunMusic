package com.fangcun.music.data

import android.icu.text.Transliterator
import android.os.Build
import com.fangcun.music.model.Song
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * 拼音首字母（0.10.7 新增，借鉴 WearJelly 的 A-Z 索引）。
 *
 * 曲库要按「歌名首字母」分组并在右缘显示字母索引条。中文字符没有天然的字母序，
 * 所以用系统 ICU 的 `Han-Latin` 转写把汉字变成带声调的拼音，再去声调取首字母：
 * 「晴天」→「qíng tiān」→「Q」。
 *
 * 为什么不用第三方拼音库：离线 Gradle、不能加依赖；而 `android.icu` 自 API 24 起
 * 内置于系统，目标设备 API 27 直接可用。API 23 没有 ICU，按任务约定回退到原字符：
 * 拉丁字母仍归入对应字母，汉字等其它文字以字符自身作为分组。
 *
 * ICU 类型只出现在嵌套对象 [Icu] 里：老系统加载本类时不会去解析 `android.icu` 的类型，
 * 避免 API 23 上出现 NoClassDefFoundError。
 *
 * 性能：曲库每次重组都会重新分组，转写结果按歌名缓存在 [sectionCache] 与 [keyCache]。
 * 手表上歌曲数最多几百首，两个缓存不设上限也不会有明显内存占用。
 */
object Pinyin {

    /** 数字与符号归入的分组标记 */
    const val OTHER = "#"

    private val sectionCache = ConcurrentHashMap<String, String>()
    private val keyCache = ConcurrentHashMap<String, String>()

    /** 组合用附加符号（声调符号都属于这一类），用于去掉拼音的声调 */
    private val combiningMarks = Regex("\\p{Mn}+")

    /** ICU 转写单独隔离，宿主类不直接持有 ICU 类型 */
    private object Icu {
        private val hanToLatin: Transliterator? = try {
            Transliterator.getInstance("Han-Latin")
        } catch (e: Throwable) {
            null
        }

        fun transliterate(text: String): String? = hanToLatin?.transliterate(text)
    }

    /**
     * 歌名所在的分组字母：A-Z 之一，或 [OTHER]。
     *
     * 取第一个「字母或数字」字符判断，跳过书名号、括号、引号等前导符号
     * （「《晴天》」归到 Q 而不是 #）；数字开头的歌名归入 #。
     */
    fun sectionOf(title: String): String = sectionCache.getOrPut(title) { computeSection(title) }

    /** 歌名的排序键：整句去声调拼音（大写），用于同组内按拼音排序；无 ICU 时为原小写歌名 */
    fun sortKey(title: String): String = keyCache.getOrPut(title) { computeKey(title) }

    /**
     * 按分组字母排序：A-Z 在前、[OTHER] 在最后，同组内按拼音排序键。
     * 输入顺序相同键时保持原有相对顺序（稳定排序）。
     */
    fun orderBySection(songs: List<Song>): List<Song> {
        if (songs.size < 2) return songs
        return songs.sortedWith(
            compareBy<Song> { sectionRank(sectionOf(it.title)) }.thenBy { sortKey(it.title) }
        )
    }

    /** 分组在界面上的先后：字母按字母序，# 与汉字等非字母分组排在字母之后 */
    fun compareSections(a: String, b: String): Int {
        val letterA = isLetterSection(a)
        val letterB = isLetterSection(b)
        return when {
            letterA && letterB -> a.compareTo(b)
            letterA -> -1
            letterB -> 1
            else -> a.compareTo(b)
        }
    }

    private fun isLetterSection(section: String): Boolean =
        section.length == 1 && section[0] in 'A'..'Z'

    private fun sectionRank(section: String): Int =
        if (isLetterSection(section)) section[0] - 'A' else 26

    private fun computeSection(title: String): String {
        val ch = title.trim().firstOrNull { Character.isLetterOrDigit(it) } ?: return OTHER
        if (Character.isDigit(ch)) return OTHER
        val latin = toLatin(ch.toString())
        val first = latin.firstOrNull { it in 'A'..'Z' }
        if (first != null) return first.toString()
        // 无法转成拉丁字母：有转写结果就取首字符，否则回退到原字符
        return latin.take(1).ifEmpty { ch.toString().uppercase() }
    }

    private fun computeKey(title: String): String =
        toLatin(title).ifEmpty { title.lowercase() }

    /** 汉字 → 拼音，去声调、去空格并转大写；API 24 以下只做去声调处理 */
    private fun toLatin(text: String): String {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Icu.transliterate(text) ?: text
        } else {
            text
        }
        val stripped = Normalizer.normalize(raw, Normalizer.Form.NFD).replace(combiningMarks, "")
        return stripped.replace(" ", "").replace("'", "").uppercase()
    }
}
