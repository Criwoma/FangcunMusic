package com.fangcun.music.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.fangcun.music.model.Song
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 回收站与音乐删除管理（0.10.0 新增）：
 * - 删除 = 把音频文件移动到应用私有目录 files/trash/（无需额外存储权限，可跨重启保留），
 *   并把原路径/标题/艺术家/时长等元数据记录到 trash_index.json；
 * - 恢复 = 把文件移回原路径（原目录不在时自动重建；同名冲突自动加后缀），并刷新媒体库；
 * - 永久删除 = 直接从回收站目录物理删除文件与索引记录。
 *
 * 设计要点：
 * - 用“移动”而非“复制+删除”，避免手表存储上出现双份占用；
 * - 元数据存 JSON 索引，重启后回收站内容仍可完整展示；
 * - 所有操作对失败情况返回明确结果，不静默吞掉错误。
 */
object TrashManager {

    private const val DIR_NAME = "trash"
    private const val INDEX_NAME = "trash_index.json"

    /** 回收站中的一条记录（含原路径等还原所需信息） */
    data class TrashItem(
        val id: String,          // 回收站内唯一 ID（= 存储文件名）
        val title: String,
        val artist: String,
        val duration: Long,
        val originalPath: String,
        val storedName: String,
        val deletedAt: Long
    )

    /** 回收站目录：files/trash */
    private fun trashDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun indexFile(context: Context): File = File(trashDir(context), INDEX_NAME)

    /** 读取回收站列表（按删除时间倒序） */
    fun list(context: Context): List<TrashItem> {
        val file = indexFile(context)
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                TrashItem(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    duration = o.optLong("duration"),
                    originalPath = o.optString("originalPath"),
                    storedName = o.optString("storedName"),
                    deletedAt = o.optLong("deletedAt")
                )
            }.sortedByDescending { it.deletedAt }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 写入索引 */
    private fun saveIndex(context: Context, items: List<TrashItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("artist", item.artist)
                    put("duration", item.duration)
                    put("originalPath", item.originalPath)
                    put("storedName", item.storedName)
                    put("deletedAt", item.deletedAt)
                }
            )
        }
        indexFile(context).writeText(array.toString())
    }

    /**
     * 删除歌曲 → 移到回收站。
     * @return true 表示成功移入回收站
     */
    fun moveToTrash(context: Context, song: Song): Boolean {
        val source = File(song.data)
        if (!source.exists()) return false
        return try {
            val dir = trashDir(context)
            // 存储名：时间戳_原文件名，避免重名覆盖
            val storedName = "${System.currentTimeMillis()}_${source.name}"
            val target = File(dir, storedName)
            if (!source.renameTo(target)) {
                // 跨分区等场景 rename 会失败，退化为复制后删除
                source.copyTo(target, overwrite = true)
                if (!source.delete()) {
                    target.delete()
                    return false
                }
            }
            val items = list(context).toMutableList()
            items.add(
                TrashItem(
                    id = storedName,
                    title = song.title,
                    artist = song.artist,
                    duration = song.duration,
                    originalPath = song.data,
                    storedName = storedName,
                    deletedAt = System.currentTimeMillis()
                )
            )
            saveIndex(context, items)
            // 通知媒体库该文件已不存在，列表刷新后不再显示
            deleteMediaStoreEntry(context, song)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 从回收站恢复：把文件移回原路径。
     * @return true 表示恢复成功
     */
    fun restore(context: Context, item: TrashItem): Boolean {
        val stored = File(trashDir(context), item.storedName)
        if (!stored.exists()) {
            // 文件已丢失：清掉无效索引，避免残留脏数据
            removeIndex(context, item.id)
            return false
        }
        return try {
            val original = File(item.originalPath)
            original.parentFile?.let { if (!it.exists()) it.mkdirs() }
            // 原位置已有同名文件时，加序号避免覆盖用户数据
            var target = original
            if (target.exists()) {
                val base = original.nameWithoutExtension
                val ext = original.extension
                var n = 1
                while (target.exists()) {
                    val name = if (ext.isEmpty()) "${base}_$n" else "${base}_$n.$ext"
                    target = File(original.parentFile, name)
                    n++
                }
            }
            val ok = if (stored.renameTo(target)) true else {
                stored.copyTo(target, overwrite = false)
                if (!stored.delete()) {
                    // 副本已写到原位置但回收站原件删不掉：清掉副本避免双份占用，按失败处理
                    target.delete()
                    false
                } else {
                    true
                }
            }
            if (ok) {
                removeIndex(context, item.id)
                scanFile(context, target)
            }
            ok
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 永久删除回收站中的一项（不可恢复）。
     * @return true 表示文件与索引都已清除
     */
    fun deleteForever(context: Context, item: TrashItem): Boolean {
        return try {
            val stored = File(trashDir(context), item.storedName)
            val fileGone = !stored.exists() || stored.delete()
            removeIndex(context, item.id)
            fileGone
        } catch (e: Exception) {
            false
        }
    }

    /** 清空回收站（永久删除全部） */
    fun clearAll(context: Context): Boolean {
        var ok = true
        list(context).forEach { if (!deleteForever(context, it)) ok = false }
        return ok
    }

    /** 回收站条目数 */
    fun count(context: Context): Int = list(context).size

    /** 从索引中移除指定记录 */
    private fun removeIndex(context: Context, id: String) {
        val items = list(context).filterNot { it.id == id }
        saveIndex(context, items)
    }

    /** 让 MediaStore 移除已删除文件的记录（部分机型扫描到不存在的文件会自动清理） */
    private fun deleteMediaStoreEntry(context: Context, song: Song) {
        try {
            val uri = Uri.withAppendedPath(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id.toString()
            )
            context.contentResolver.delete(uri, null, null)
        } catch (e: Exception) {
            // 无权限或系统限制：忽略，列表刷新时文件已不存在也不会显示
        }
    }

    /** 恢复后把文件重新登记进媒体库，让播放器立刻能扫到。
     *  统一走 MediaScannerConnection（minSdk 21 即可用），避免 MediaStore.scanFile 的 API29 门槛。 */
    private fun scanFile(context: Context, file: File) {
        try {
            @Suppress("DEPRECATION")
            android.media.MediaScannerConnection.scanFile(
                context, arrayOf(file.absolutePath), null, null
            )
        } catch (e: Exception) {
            // 扫描失败不影响文件已恢复的事实，下次全量扫描会收录
        }
    }
}
