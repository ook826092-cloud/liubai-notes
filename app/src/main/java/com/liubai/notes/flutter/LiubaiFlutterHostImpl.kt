package com.liubai.notes.flutter

import com.liubai.notes.DEFAULT_FOLDER_ID
import com.liubai.notes.Graph
import com.liubai.notes.data.AttachmentStore
import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockCodec
import com.liubai.notes.data.MarkdownCodec
import com.liubai.notes.data.NoteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * 宿主实现：把 Flutter 整页的抓取 / 存链接 / 导出 / 转笔记接到数据层，
 * 落成默认文件夹里看得见的笔记，不再写进用户找不到的兜底文件。
 * 写库是挂起函数，桥是同步接口：保存丢进进程级作用域异步执行，
 * 这里返回 true 只表示已受理；内容为空直接返回 false 走兜底。
 */
object LiubaiFlutterHostImpl : LiubaiFlutterHost {
    override fun onCaptureMarkdown(
        title: String,
        url: String,
        markdown: String,
    ): Boolean {
        if (markdown.isBlank()) return false
        saveMarkdownNote(title, markdown)
        return true
    }

    override fun onSaveLink(
        title: String,
        url: String,
    ): Boolean {
        if (url.isBlank()) return false
        val label = title.ifBlank { url }
        saveMarkdownNote(label, "[$label]($url)")
        return true
    }

    override fun readerDocument(noteId: String): ReaderDocument? {
        if (noteId.isBlank()) return null
        val note =
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(READ_TIMEOUT_MS) { Graph.repo.notes.byId(noteId) }
            } ?: return null
        if (note.deletedAt != null) return null
        val blocks = BlockCodec.decode(note.contentJson).orEmpty()
        return ReaderDocument(
            noteId = note.id,
            title = note.title,
            markdown = MarkdownCodec.toMarkdown(note.title, blocks),
        )
    }

    override fun onExportMarkdown(
        noteId: String,
        title: String,
        markdown: String,
    ): Boolean {
        if (markdown.isBlank()) return false
        // 没有选文件位置的入口时，导出落成一条新笔记，至少看得见、找得回。
        saveMarkdownNote(title, markdown)
        return true
    }

    override fun onConvertToNote(
        noteId: String,
        title: String,
        markdown: String,
    ): Boolean {
        if (markdown.isBlank()) return false
        // 本来就是一条活笔记时不用再复制一份。
        val existing =
            if (noteId.isBlank()) {
                null
            } else {
                runBlocking(Dispatchers.IO) {
                    withTimeoutOrNull(READ_TIMEOUT_MS) { Graph.repo.notes.byId(noteId) }
                }
            }
        if (existing != null && existing.deletedAt == null) return true
        saveMarkdownNote(title, markdown)
        return true
    }

    override fun resolveImage(
        ref: String,
        noteId: String?,
    ): String? {
        if (ref.startsWith("http://") || ref.startsWith("https://") || ref.startsWith("/")) {
            return ref
        }
        val attachmentId = ref.removePrefix("liubai://attachment/").substringBefore('?')
        if (attachmentId.isBlank()) return null
        val attachment =
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(READ_TIMEOUT_MS) {
                    Graph.repo.attachments.byId(attachmentId)
                }
            } ?: return null
        return when (attachment.refType) {
            AttachmentStore.REF_LOCAL -> {
                AttachmentStore.fileFor(Graph.appContext, attachment.refValue)?.absolutePath
            }

            AttachmentStore.REF_URL -> {
                attachment.refValue
            }

            else -> {
                null
            }
        }
    }

    private fun saveMarkdownNote(
        title: String,
        markdown: String,
    ) {
        val parsed = MarkdownCodec.fromMarkdown(markdown)
        val blocks = parsed.blocks.ifEmpty { listOf(Block()) }
        val now = System.currentTimeMillis()
        val note =
            NoteEntity(
                id = UUID.randomUUID().toString(),
                folderId = DEFAULT_FOLDER_ID,
                title = title.ifBlank { parsed.title }.trim(),
                bodyPlain = BlockCodec.plainText(blocks),
                contentJson = BlockCodec.encode(blocks),
                preview = BlockCodec.previewOf(blocks),
                createdAt = now,
                updatedAt = now,
            )
        Graph.appScope.launch { Graph.repo.saveNote(note, allowCreate = true) }
    }

    private const val READ_TIMEOUT_MS = 2_000L
}
