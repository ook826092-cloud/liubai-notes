package com.liubai.notes.data

import android.content.Context
import android.net.Uri
import java.util.UUID

/**
 * 导入导出。读文件、落笔记、写文件都从这里走。
 *
 * 0.3 第一步只做单文件的 md / txt：zip（多篇 + 图片）和网址导入在后面。
 */
object Transfer {
    private val textExtensions = setOf("md", "markdown", "txt")

    /** 是不是能导入的文本文件。按扩展名认——很多文件管理器根本不给 md 报对的 mime。 */
    fun isSupported(fileName: String): Boolean = fileName.substringAfterLast('.', "").lowercase() in textExtensions

    /** 读文本文件的内容；读不到返回 null。 */
    fun readText(
        context: Context,
        uri: Uri,
    ): String? =
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> input.bufferedReader().readText() }
        } catch (_: Exception) {
            null
        }

    /** 写文本到 uri；写失败返回 false。 */
    fun writeText(
        context: Context,
        uri: Uri,
        text: String,
    ): Boolean =
        try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            true
        } catch (_: Exception) {
            false
        }

    /**
     * 把一个 md / txt 落成笔记：标题猜出来，正文转块，索引跟上。
     * 换行统一成 `\n`——Windows 的 md 里是 `\r\n`，不处理会多出一堆空块。
     */
    suspend fun importText(
        context: Context,
        uri: Uri,
        folderId: String?,
    ): NoteEntity? {
        val fileName = AttachmentStore.meta(context, uri)?.first ?: return null
        if (!isSupported(fileName)) return null
        val raw = readText(context, uri) ?: return null
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val fallback = fileName.substringBeforeLast('.', fileName)
        val blocks = MarkdownCodec.decode(text)
        val plain = BlockCodec.plainText(blocks)
        val now = System.currentTimeMillis()
        // 目标文件夹可能已经被删了，那就落成「未归档」，总比进了一个看不见的文件夹强
        val target = folderId?.let { if (Graph.folders.byId(it) != null) it else null }
        val note =
            NoteEntity(
                id = UUID.randomUUID().toString(),
                folderId = target,
                title = MarkdownCodec.guessTitle(text, fallback),
                bodyPlain = plain,
                contentJson = BlockCodec.encode(blocks),
                preview = plain.replace("\n", " ").trim().take(60),
                createdAt = now,
                updatedAt = now,
            )
        Graph.notes.upsert(note)
        Graph.noteFts.indexNote(note)
        return note
    }

    /**
     * 一篇笔记导出成 Markdown 文本。
     * 标题写成一级标题；正文第一个块已经是同名标题就不再重复加。
     */
    fun exportMarkdown(note: NoteEntity): String {
        val blocks = BlockCodec.decode(note.contentJson) ?: BlockCodec.fromPlainText(note.bodyPlain)
        val body = MarkdownCodec.encode(blocks)
        val title = note.title.trim()
        if (title.isBlank()) return body
        val firstIsSameHeading =
            blocks.firstOrNull()?.let { it.type == BlockType.HEADING && it.text.trim() == title } == true
        return if (firstIsSameHeading) body else "# $title\n\n$body"
    }
}
