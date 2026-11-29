package com.fangcun.music.data

import android.content.Context

/**
 * 收藏管理（0.10.3 新增）。
 *
 * 为什么用「路径集合」而不是数据库：
 * 收藏只是给歌曲打一个布尔标记，数据量在手表上最多几百条；用 SharedPreferences
 * 存一个字符串集合（同一份 preferences 与播放偏好共用）读写都简单、无需建表迁移。
 * 键用文件路径而非 MediaStore id —— 路径在重新扫描后仍然稳定，而 id 可能变。
 *
 * 一致性取舍：文件被删除/移入回收站后，收藏记录仍保留（不主动清理）。
 * 这样用户从回收站恢复歌曲时，收藏状态自动回来；代价是集合里可能有指向已删除文件的
 * 残留项，读取时按当前歌曲列表过滤即可，不影响展示与播放。
 */
object FavoriteStore {

    private const val PREFS_NAME = "player_prefs"
    private const val KEY_FAVORITES = "favorite_paths"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 收藏路径集合（副本，避免外部修改内部状态） */
    fun all(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun isFavorite(context: Context, path: String): Boolean = all(context).contains(path)

    /**
     * 切换收藏状态，返回切换后的状态（true = 已收藏）。
     * 注意 SharedPreferences 的 getStringSet 返回的是内部实例，
     * 必须复制一份再改，否则修改不会落盘。
     */
    fun toggle(context: Context, path: String): Boolean {
        val current = all(context).toMutableSet()
        val nowFavorite = if (current.contains(path)) {
            current.remove(path)
            false
        } else {
            current.add(path)
            true
        }
        prefs(context).edit().putStringSet(KEY_FAVORITES, current).apply()
        return nowFavorite
    }

    /** 清除某个路径的收藏（删除歌曲时可选用；默认不清，保留恢复后的收藏） */
    fun remove(context: Context, path: String) {
        val current = all(context).toMutableSet()
        if (current.remove(path)) {
            prefs(context).edit().putStringSet(KEY_FAVORITES, current).apply()
        }
    }

    /** 已收藏数量（用于设置页/入口展示） */
    fun count(context: Context): Int = all(context).size
}
