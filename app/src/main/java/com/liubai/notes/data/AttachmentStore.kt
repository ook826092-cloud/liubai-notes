package com.liubai.notes.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * 附件文件落盘。文件放内部目录 filesDir/attachments/，key 是随机 UUID，不是用户给的文件名——
 * 文件名带斜杠、.. 或者重名都会出事，所以文件名只存数据库的 name 字段，磁盘上只认 key。
 * 数据库里存的是 key，永远不存绝对路径。
 */
object AttachmentStore {
    const val REF_LOCAL = "local"
    const val REF_URL = "url"

    /** 单个附件上限 100MB，超了直接拒绝，不让一个大文件把内部存储吃满。 */
    const val MAX_ATTACHMENT_BYTES = 100L * 1024L * 1024L

    private const val DIR = "attachments"
    private const val FALLBACK_NAME = "未命名附件"
    private const val FALLBACK_MIME = "application/octet-stream"
    private const val HEADER_BYTES = 16

    // key 必须是标准 UUID 形态，别的字符串一律不当文件名用，路径穿越从入口堵死。
    private val keyRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    data class Stored(
        val key: String,
        val name: String,
        val size: Long,
        val mime: String,
    )

    fun dir(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    /**
     * key 对应的文件。key 不是 UUID 形态、或解析后的真实路径跑出附件目录，都返回 null。
     * 返回的文件可能不存在，调用方自己判断存在性。
     */
    fun fileFor(
        context: Context,
        key: String,
    ): File? {
        if (!keyRegex.matches(key)) return null
        val root = dir(context).canonicalFile
        val file = File(root, key).canonicalFile
        return if (file.parentFile == root) file else null
    }

    /**
     * 把外部 uri 的内容拷进附件目录，在 IO 线程执行。
     * 文件名和 mime 从 provider 读，但 mime 不全信 provider 自报值：嗅探文件头，
     * 认出常见图片格式就以文件头为准，免得改名的文件按错类型渲染。
     * 超过大小上限、读不到、拷贝中途失败都返回 null 且不留半成品文件。
     */
    suspend fun copyIn(
        context: Context,
        uri: Uri,
    ): Stored? =
        withContext(Dispatchers.IO) {
            val meta = queryMeta(context, uri)
            if (meta.second > MAX_ATTACHMENT_BYTES) return@withContext null
            val key = UUID.randomUUID().toString()
            val target = File(dir(context), key)
            val temp = File(dir(context), "$key.part")
            try {
                val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
                var total = 0L
                val header = ByteArray(HEADER_BYTES)
                var headerLength = 0
                input.use { source ->
                    temp.outputStream().use { sink ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = source.read(buffer)
                            if (read < 0) break
                            if (headerLength < HEADER_BYTES) {
                                val copy = minOf(read, HEADER_BYTES - headerLength)
                                System.arraycopy(buffer, 0, header, headerLength, copy)
                                headerLength += copy
                            }
                            total += read
                            if (total > MAX_ATTACHMENT_BYTES) {
                                sink.close()
                                temp.delete()
                                return@withContext null
                            }
                            sink.write(buffer, 0, read)
                        }
                    }
                }
                if (!temp.renameTo(target)) {
                    temp.delete()
                    return@withContext null
                }
                val providerMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                Stored(
                    key = key,
                    name = meta.first,
                    size = total,
                    mime = sniffImageMime(header, headerLength) ?: providerMime ?: FALLBACK_MIME,
                )
            } catch (e: CancellationException) {
                temp.delete()
                target.delete()
                throw e
            } catch (_: Exception) {
                temp.delete()
                target.delete()
                null
            }
        }

    /** 删附件文件。key 不合法就什么都不做，绝不按任意字符串拼路径删文件。 */
    fun delete(
        context: Context,
        key: String,
    ) {
        runCatching { fileFor(context, key)?.delete() }
    }

    /** 从 provider 读显示名和大小，读不到就给兜底名和 0，拷贝本身还能继续。 */
    private fun queryMeta(
        context: Context,
        uri: Uri,
    ): Pair<String, Long> {
        val fallback = FALLBACK_NAME to 0L
        return try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use fallback
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val rawName =
                        if (nameIndex >= 0 && !cursor.isNull(nameIndex)) cursor.getString(nameIndex) else null
                    // 显示名只留最后一段，provider 给的路径成分不带进数据库。
                    val name =
                        rawName
                            ?.substringAfterLast('/')
                            ?.substringAfterLast('\\')
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?: FALLBACK_NAME
                    val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else 0L
                    name to size
                } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    /** 按文件头认常见图片格式，认不出返回 null，调用方再用 provider 的说法。 */
    private fun sniffImageMime(
        header: ByteArray,
        length: Int,
    ): String? {
        fun byteAt(index: Int): Int = if (index < length) header[index].toInt() and 0xFF else -1

        fun ascii(
            start: Int,
            text: String,
        ): Boolean = text.indices.all { byteAt(start + it) == text[it].code }

        return when {
            byteAt(0) == 0xFF && byteAt(1) == 0xD8 && byteAt(2) == 0xFF -> "image/jpeg"
            byteAt(0) == 0x89 && ascii(1, "PNG") -> "image/png"
            ascii(0, "GIF87a") || ascii(0, "GIF89a") -> "image/gif"
            ascii(0, "RIFF") && ascii(8, "WEBP") -> "image/webp"
            ascii(0, "BM") -> "image/bmp"
            ascii(4, "ftyp") && (ascii(8, "heic") || ascii(8, "heix") || ascii(8, "hevc")) -> "image/heic"
            ascii(4, "ftyp") && (ascii(8, "mif1") || ascii(8, "msf1")) -> "image/heif"
            ascii(4, "ftyp") && (ascii(8, "avif") || ascii(8, "avis")) -> "image/avif"
            else -> null
        }
    }
}
