package com.liubai.notes.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

/**
 * 附件文件落盘。
 *
 * 文件放内部目录 `filesDir/attachments/`，**key 是随机 UUID，不是用户给的文件名**——
 * 文件名带斜杠、`..`、或者重名都会出事，所以文件名只存数据库的 `name` 字段，磁盘上只认 key。
 * 数据库里存的是 key，永远不存绝对路径。
 */
object AttachmentStore {
    private const val DIR = "attachments"

    /** 附件引用的五种类型，和 [AttachmentEntity.refType] 对应。 */
    const val REF_LOCAL = "local"
    const val REF_DOC = "doc"
    const val REF_URL = "url"
    const val REF_DATA = "data"
    const val REF_ASSET = "asset"

    fun dir(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    fun file(
        context: Context,
        key: String,
    ): File = File(dir(context), key)

    fun newKey(): String = UUID.randomUUID().toString()

    /** 把外部 uri 的内容拷进内部目录，返回 key；读不到就返回 null。 */
    fun copyIn(
        context: Context,
        uri: Uri,
    ): String? {
        val key = newKey()
        val target = file(context, key)
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { source -> target.outputStream().use { sink -> source.copyTo(sink) } }
            key
        } catch (_: Exception) {
            target.delete()
            null
        }
    }

    fun delete(
        context: Context,
        key: String,
    ) {
        runCatching { file(context, key).delete() }
    }

    /** 从 uri 读出显示用的文件名和大小；拿不到就返回 null，让调用方自己兜。 */
    fun meta(
        context: Context,
        uri: Uri,
    ): Pair<String, Long>? {
        return try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameIndex >= 0 && !cursor.isNull(nameIndex)) cursor.getString(nameIndex) else null
                    val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else 0L
                    name?.let { it to size }
                }
        } catch (_: Exception) {
            null
        }
    }

    fun mimeOf(
        context: Context,
        uri: Uri,
    ): String = context.contentResolver.getType(uri) ?: "application/octet-stream"
}
