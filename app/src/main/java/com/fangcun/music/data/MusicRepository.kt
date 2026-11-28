package com.fangcun.music.data

import android.content.Context
import android.database.Cursor
import android.provider.MediaStore
import com.fangcun.music.model.Song

/**
 * 音乐数据仓库：负责从系统 MediaStore 扫描本地音频文件。
 * 框架阶段提供可直接工作的扫描实现，后续可加入封面、文件夹过滤等增强。
 */
class MusicRepository(private val context: Context) {

    /**
     * 扫描设备上的全部音乐文件，按标题排序。
     *
     * 兼容要点（针对 DW99 / Android 8.1）：
     * - 使用 is_music != 0 过滤，排除非音频文件；
     * - DURATION > 0 过滤掉过短的录音/提示音碎片；
     * - 通过 _data 列拿到文件路径供 MediaPlayer 直接播放（API 27 上稳定可用）。
     *
     * @return 歌曲列表；无权限或无文件时返回空列表，不抛异常。
     */
    fun scanSongs(): List<Song> {
        val result = mutableListOf<Song>()
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        // 只取“是音乐”且时长 > 0 的条目
        val selection =
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        val cursor: Cursor? = try {
            context.contentResolver.query(uri, null, selection, null, sortOrder)
        } catch (e: SecurityException) {
            // 权限未授予时返回空列表，由上层提示用户授权
            null
        }

        cursor?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

            while (c.moveToNext()) {
                result.add(
                    Song(
                        id = c.getLong(idCol),
                        title = c.getString(titleCol) ?: "",
                        artist = c.getString(artistCol) ?: "",
                        album = c.getString(albumCol) ?: "",
                        duration = c.getLong(durationCol),
                        data = c.getString(dataCol) ?: "",
                        albumId = c.getLong(albumIdCol)
                    )
                )
            }
        }
        return result
    }
}
