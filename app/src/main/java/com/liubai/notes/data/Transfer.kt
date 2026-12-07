package com.liubai.notes.data

import android.content.Context
import android.net.Uri
import com.liubai.notes.Graph
import java.io.File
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
        return createNote(raw, fileName.substringBeforeLast('.', fileName), folderId)
    }

    /**
     * 解一个 zip，里面的每个 md / txt 落成一篇笔记，返回导进来几篇。
     * 图片这批先不挂附件，等编辑页能插图了再一起做。
     */
    suspend fun importZip(
        context: Context,
        uri: Uri,
        folderId: String?,
    ): Int {
        val temp = File(context.cacheDir, "import-${UUID.randomUUID()}.zip")
        val copied =
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { sink -> input.copyTo(sink) }
                } != null
            } catch (_: Exception) {
                false
            }
        if (!copied) return 0
        val dir = File(context.cacheDir, "import-${UUID.randomUUID()}")
        val files =
            try {
                ZipIo.unzip(temp, dir)
            } catch (_: Exception) {
                emptyList()
            } finally {
                temp.delete()
            }
        var count = 0
        files.filter { isSupported(it.name) }.forEach { file ->
            val text = runCatching { file.readText() }.getOrNull() ?: return@forEach
            val fallback = file.name.substringBeforeLast('.', file.name)
            if (createNote(text, fallback, folderId) != null) count++
        }
        dir.deleteRecursively()
        return count
    }

    /** 一篇笔记的落地：文本 → 块 → 笔记 → 索引。 */
    private suspend fun createNote(
        raw: String,
        fallback: String,
        folderId: String?,
    ): NoteEntity? {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val blocks = MarkdownCodec.decode(text)
        return createNoteFromBlocks(blocks, MarkdownCodec.guessTitle(text, fallback), fallback, folderId)
    }

    /**
     * 块已经准备好了的落地（网址导入走这条）：写库 + 更新索引。
     * [noteId] 传进来是因为附件行要先知道笔记 id 才能写。
     */
    internal suspend fun createNoteFromBlocks(
        blocks: List<Block>,
        title: String,
        fallback: String,
        folderId: String?,
        noteId: String = UUID.randomUUID().toString(),
    ): NoteEntity? {
        if (blocks.isEmpty()) return null
        val plain = BlockCodec.plainText(blocks)
        val now = System.currentTimeMillis()
        // 目标文件夹可能已经被删了，那就落成「未归档」，总比进了一个看不见的文件夹强
        val target = folderId?.let { if (Graph.folders.byId(it) != null) it else null }
        val note =
            NoteEntity(
                id = noteId,
                folderId = target,
                title = title.trim().ifBlank { fallback },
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

    private val illegalInName = Regex("[\\\\/:*?\"<>|]")

    /** 文件名里不能有 `/ \\ : * ? " < > |`，Windows 那边会直接打不开。 */
    fun safeFileName(name: String): String =
        illegalInName
            .replace(name, "_")
            .trim()
            .take(60)
            .ifBlank { "无标题" }

    /**
     * 把没删的笔记全部导出成一个 zip：每篇一个 md，附件放在 `attachments/`。
     * 重名的文件加序号，不会互相盖掉。返回写成功没有。
     */
    suspend fun exportZip(
        context: Context,
        uri: Uri,
    ): Boolean {
        val notes = Graph.notes.all().filter { it.deletedAt == null }
        val work = File(context.cacheDir, "export-${UUID.randomUUID()}").apply { mkdirs() }
        val entries = mutableListOf<Pair<String, File>>()
        val used = mutableSetOf<String>()
        notes.forEach { note ->
            val base = safeFileName(note.title.ifBlank { "无标题" })
            var name = "$base.md"
            var serial = 2
            while (!used.add(name)) {
                name = "$base-$serial.md"
                serial++
            }
            val file = File(work, name)
            runCatching { file.writeText(exportMarkdown(note)) }.getOrNull() ?: return@forEach
            entries.add(name to file)
        }
        Graph.attachments.all().forEach { attachment ->
            if (attachment.refType != AttachmentStore.REF_LOCAL) return@forEach
            val source = AttachmentStore.file(context, attachment.refValue)
            if (!source.exists()) return@forEach
            entries.add("attachments/${attachment.refValue}" to source)
        }
        val archive = File(work, "liubai.zip")
        return try {
            ZipIo.zip(entries, archive)
            context.contentResolver.openOutputStream(uri)?.use { sink ->
                archive.inputStream().use { source -> source.copyTo(sink) }
            } != null
        } catch (_: Exception) {
            false
        } finally {
            work.deleteRecursively()
        }
    }
}
