package com.fangcun.music.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地歌单（0.10.7 新增，借鉴 Apple Watch 版音乐 App 的歌单）。
 *
 * 存储沿用「播放偏好」那份 SharedPreferences（player_prefs），一个键里放一段 JSON：
 * 歌单名 → 歌曲路径列表。与 [FavoriteStore] 同样的取舍：歌单在手表上最多几份、
 * 每份几十首，用 JSON 字符串足够，不必建表、也没有迁移成本。
 *
 * 歌曲用文件路径而不是 MediaStore id 记录：路径在重新扫描后稳定，id 可能变化；
 * 文件被删掉后记录仍保留，界面层把找不到文件的条目标成「文件已不存在」并允许移除。
 *
 * 所有方法都在 [lock] 上串行化；apply 在返回前就已同步更新内存，
 * 所以「加歌后立刻读」一定拿得到最新结果。歌单名统一去首尾空白，空名视为无效。
 */
object PlaylistStore {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_PLAYLISTS = "local_playlists_json"

    private val lock = Any()
    private val innerSpaces = Regex("\\s+")

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 全部歌单：歌单名 → 路径列表（保持创建顺序） */
    fun all(context: Context): Map<String, List<String>> = synchronized(lock) { readRaw(context) }

    /** 歌单名列表（保持创建顺序） */
    fun names(context: Context): List<String> = all(context).keys.toList()

    fun exists(context: Context, name: String): Boolean =
        all(context).containsKey(normalize(name))

    /** 某个歌单里的路径列表；歌单不存在时为空 */
    fun songs(context: Context, name: String): List<String> =
        all(context)[normalize(name)] ?: emptyList()

    /**
     * 新建空歌单。
     *
     * @return true 表示创建成功；名称为空或已有同名歌单时返回 false，不做任何改动
     */
    fun create(context: Context, name: String): Boolean = synchronized(lock) {
        val key = normalize(name)
        if (key.isEmpty()) return false
        val map = readRaw(context)
        if (map.containsKey(key)) return false
        map[key] = emptyList()
        writeRaw(context, map)
        true
    }

    /**
     * 改名：保留歌单在列表中的位置与歌曲内容。
     *
     * @return true 表示成功；新名为空或与其它歌单重名时返回 false（新旧名相同视为成功）
     */
    fun rename(context: Context, oldName: String, newName: String): Boolean = synchronized(lock) {
        val oldKey = normalize(oldName)
        val newKey = normalize(newName)
        val map = readRaw(context)
        if (!map.containsKey(oldKey)) return false
        if (oldKey == newKey) return true
        if (newKey.isEmpty() || map.containsKey(newKey)) return false
        val rebuilt = LinkedHashMap<String, List<String>>()
        for ((k, v) in map) rebuilt[if (k == oldKey) newKey else k] = v
        writeRaw(context, rebuilt)
        true
    }

    /** 删除歌单（只删记录，不动歌曲文件）；歌单不存在时无操作 */
    fun delete(context: Context, name: String): Unit = synchronized(lock) {
        val key = normalize(name)
        val map = readRaw(context)
        if (map.remove(key) != null) writeRaw(context, map)
    }

    /**
     * 把歌曲加入歌单末尾；歌单不存在时会先创建（曲库行菜单里「新建歌单」可直接加歌）。
     *
     * @return true 表示已加入；名称为空或歌曲已在该歌单中时返回 false，不做改动
     */
    fun add(context: Context, name: String, path: String): Boolean = synchronized(lock) {
        val key = normalize(name)
        if (key.isEmpty() || path.isEmpty()) return false
        val map = readRaw(context)
        val list = map[key]
        if (list != null && path in list) return false
        map[key] = (list ?: emptyList()) + path
        writeRaw(context, map)
        true
    }

    /** 从歌单移除一首；歌单或歌曲不存在时无操作 */
    fun remove(context: Context, name: String, path: String): Unit = synchronized(lock) {
        val key = normalize(name)
        val map = readRaw(context)
        val list = map[key] ?: return@synchronized
        if (!list.contains(path)) return@synchronized
        map[key] = list.filter { it != path }
        writeRaw(context, map)
    }

    /** 歌单名规整：去首尾空白并压缩内部连续空白 */
    private fun normalize(name: String): String = name.trim().replace(innerSpaces, " ")

    /** 读 JSON；键缺失或整体损坏时返回空映射。单个歌单内容坏掉只跳过那一个 */
    private fun readRaw(context: Context): LinkedHashMap<String, List<String>> {
        val raw = prefs(context).getString(KEY_PLAYLISTS, null) ?: return LinkedHashMap()
        val json = try {
            JSONObject(raw)
        } catch (e: Exception) {
            return LinkedHashMap()
        }
        val result = LinkedHashMap<String, List<String>>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            try {
                val array = json.getJSONArray(name)
                val paths = ArrayList<String>(array.length())
                for (i in 0 until array.length()) {
                    val path = array.optString(i)
                    if (path.isNotEmpty()) paths.add(path)
                }
                result[name] = paths
            } catch (e: Exception) {
                // 该键不是路径数组：跳过，不影响其余歌单
            }
        }
        return result
    }

    private fun writeRaw(context: Context, map: Map<String, List<String>>) {
        val json = JSONObject()
        for ((name, paths) in map) json.put(name, JSONArray(paths))
        prefs(context).edit().putString(KEY_PLAYLISTS, json.toString()).apply()
    }
}
