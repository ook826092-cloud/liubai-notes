package com.liubai.notes.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ImportResult(
    val imported: Int,
    val failed: Int,
    val message: String,
)

data class ExportResult(
    val exported: Int,
    val failed: Int,
    val message: String,
)

/**
 * 导入导出。旧版导出包恢复不了附件、还把已删笔记的附件带出去，这一版规矩：
 * 导出只带未删笔记、只带正文真正引用的附件，包里有 manifest 记文件夹/置顶/时间/附件映射，
 * 导入按 manifest 原样恢复；没有 manifest 的普通 zip 按目录结构导入 md/txt。
 * 全部在 IO 线程跑，单文件大小和 zip 限额都在入口拦。
 */
object Transfer {
    private const val MAX_TEXT_BYTES = 10L * 1024L * 1024L
    private const val MANIFEST = "manifest.json"

    fun safeFileName(name: String): String =
        name
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
            .trim()
            .trim('.')
            .ifBlank { "无标题" }
            .take(80)

    suspend fun importText(
        context: Context,
        repo: Repository,
        uri: Uri,
        folderId: String,
    ): ImportResult =
        withContext(Dispatchers.IO) {
            val text = readText(context, uri) ?: return@withContext ImportResult(0, 1, "这个文件读不了")
            val name = displayName(context, uri).substringBeforeLast('.')
            val note = noteFromMarkdown(text, folderId, fallbackTitle = name)
            repo.saveNote(note)
            ImportResult(1, 0, "导入了 1 条备忘录")
        }

    suspend fun importZip(
        context: Context,
        repo: Repository,
        uri: Uri,
        folderId: String,
    ): ImportResult =
        withContext(Dispatchers.IO) {
            val workDir = File(context.cacheDir, "import-" + UUID.randomUUID())
            try {
                workDir.mkdirs()
                val zipFile = File(workDir, "in.zip")
                val copied =
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        zipFile.outputStream().use { input.copyTo(it) }
                        true
                    } ?: false
                if (!copied) return@withContext ImportResult(0, 1, "这个文件读不了")
                val extractDir = File(workDir, "out")
                val files =
                    try {
                        ZipIo.extract(zipFile, extractDir)
                    } catch (e: ZipIo.ZipLimitException) {
                        return@withContext ImportResult(0, 1, e.message ?: "压缩包太大了")
                    }
                val manifest = files.firstOrNull { it.name == MANIFEST && it.parentFile == extractDir }
                if (manifest != null) {
                    importManifest(context, repo, extractDir, manifest, folderId)
                } else {
                    importPlainZip(repo, extractDir, files, folderId)
                }
            } catch (e: Exception) {
                ImportResult(0, 1, "导入失败：" + (e.message ?: "未知错误"))
            } finally {
                workDir.deleteRecursively()
            }
        }

    /** 按 manifest 恢复留白自己的导出包：文件夹、置顶、时间、附件都回来。 */
    private suspend fun importManifest(
        context: Context,
        repo: Repository,
        root: File,
        manifestFile: File,
        fallbackFolderId: String,
    ): ImportResult {
        val rootJson = JSONObject(manifestFile.readText())
        val folderIdMap = mutableMapOf<String, String>()
        val foldersJson = rootJson.optJSONArray("folders") ?: JSONArray()
        // 先建顶层再建子级，保证 parentId 落点存在
        val folderEntries =
            (0 until foldersJson.length())
                .map { foldersJson.getJSONObject(it) }
                .sortedBy { if (it.isNull("parentId")) 0 else 1 }
        for (entry in folderEntries) {
            val oldId = entry.getString("id")
            if (oldId == com.liubai.notes.DEFAULT_FOLDER_ID) {
                folderIdMap[oldId] = com.liubai.notes.DEFAULT_FOLDER_ID
                continue
            }
            val parentOld = if (entry.isNull("parentId")) null else entry.getString("parentId")
            val newId = repo.createFolder(entry.optString("name", "新建文件夹"), parentOld?.let { folderIdMap[it] })
            folderIdMap[oldId] = newId
        }

        var imported = 0
        var failed = 0
        val notesJson = rootJson.optJSONArray("notes") ?: JSONArray()
        for (i in 0 until notesJson.length()) {
            val entry = notesJson.getJSONObject(i)
            try {
                val mdFile = File(root, entry.getString("file"))
                if (!mdFile.isFile) {
                    failed++
                    continue
                }
                val attachmentIdMap = mutableMapOf<String, String>()
                val attachmentKinds = mutableMapOf<String, String>()
                val pendingAttachments = mutableListOf<AttachmentEntity>()
                val attachmentsJson = entry.optJSONArray("attachments") ?: JSONArray()
                for (j in 0 until attachmentsJson.length()) {
                    val att = attachmentsJson.getJSONObject(j)
                    val oldAttId = att.getString("id")
                    val kind = att.optString("kind", "file")
                    attachmentKinds[oldAttId] = kind
                    if (att.optString("refType") == AttachmentStore.REF_URL) {
                        val url = att.optString("refValue")
                        if (url.startsWith("https://") || url.startsWith("http://")) {
                            val newAttId = UUID.randomUUID().toString()
                            attachmentIdMap[oldAttId] = newAttId
                            pendingAttachments.add(
                                AttachmentEntity(
                                    id = newAttId,
                                    noteId = "",
                                    kind = kind,
                                    name = att.optString("name", "附件"),
                                    size = att.optLong("size"),
                                    refType = AttachmentStore.REF_URL,
                                    refValue = url,
                                    mime = att.optString("mime", "application/octet-stream"),
                                    createdAt = System.currentTimeMillis(),
                                ),
                            )
                        }
                        continue
                    }
                    val attFile = File(root, att.optString("file"))
                    if (!attFile.isFile) continue
                    val stored = copyFileIn(context, attFile) ?: continue
                    val newAttId = UUID.randomUUID().toString()
                    attachmentIdMap[oldAttId] = newAttId
                    pendingAttachments.add(
                        AttachmentEntity(
                            id = newAttId,
                            noteId = "",
                            kind = kind,
                            name = att.optString("name", stored.name),
                            size = stored.size,
                            refType = AttachmentStore.REF_LOCAL,
                            refValue = stored.key,
                            mime = att.optString("mime", stored.mime),
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                }
                val parsed =
                    MarkdownCodec.fromMarkdown(
                        mdFile.readText(),
                        attachmentIdMap = attachmentIdMap,
                        attachmentKinds = attachmentKinds,
                    )
                val now = System.currentTimeMillis()
                val note =
                    buildNote(
                        title = entry.optString("title").ifBlank { parsed.title },
                        blocks = parsed.blocks,
                        folderId = folderIdMap[entry.optString("folderId")] ?: fallbackFolderId,
                        createdAt = entry.optLong("createdAt", now),
                        updatedAt = entry.optLong("updatedAt", now),
                        pinned = entry.optBoolean("pinned"),
                    )
                repo.saveNote(note)
                pendingAttachments.forEach { repo.addAttachment(it.copy(noteId = note.id)) }
                imported++
            } catch (_: Exception) {
                failed++
            }
        }
        return ImportResult(imported, failed, resultMessage("导入", imported, failed))
    }

    /** 普通 zip：目录变文件夹（只取一层父目录），md/txt 变笔记，其余文件不硬塞。 */
    private suspend fun importPlainZip(
        repo: Repository,
        root: File,
        files: List<File>,
        fallbackFolderId: String,
    ): ImportResult {
        var imported = 0
        var failed = 0
        val folderCache = mutableMapOf<String, String>()
        for (file in files) {
            val lower = file.name.lowercase()
            if (!lower.endsWith(".md") && !lower.endsWith(".txt") && !lower.endsWith(".markdown")) continue
            try {
                if (file.length() > MAX_TEXT_BYTES) {
                    failed++
                    continue
                }
                val parentName = file.parentFile?.takeIf { it != root }?.name
                val folderId =
                    if (parentName.isNullOrBlank()) {
                        fallbackFolderId
                    } else {
                        folderCache.getOrPut(parentName) { repo.createFolder(parentName, null) }
                    }
                val note =
                    noteFromMarkdown(
                        file.readText(),
                        folderId,
                        fallbackTitle = file.name.substringBeforeLast('.'),
                    )
                repo.saveNote(note)
                imported++
            } catch (_: Exception) {
                failed++
            }
        }
        return ImportResult(imported, failed, resultMessage("导入", imported, failed))
    }

    /**
     * 全库导出 zip：只导未删笔记，只带正文引用到的附件。
     * 先在缓存目录组包再拷到用户选的位置，失败不留半成品冒充备份。
     */
    suspend fun exportZip(
        context: Context,
        repo: Repository,
        uri: Uri,
    ): ExportResult =
        withContext(Dispatchers.IO) {
            val workDir = File(context.cacheDir, "export-" + UUID.randomUUID())
            try {
                workDir.mkdirs()
                val notes = repo.notes.all().filter { it.deletedAt == null }
                val folders = repo.folders.allOnce()
                val packFiles = mutableListOf<Pair<File, String>>()
                val usedNames = mutableSetOf<String>()
                var failed = 0

                val notesJson = JSONArray()
                for (note in notes) {
                    val blocks = BlockCodec.decode(note.contentJson).orEmpty()
                    val referencedIds =
                        blocks.mapNotNull { it.attachmentId }.toSet()
                    val attachments =
                        repo.attachments.byNote(note.id).filter { it.id in referencedIds }
                    val attachmentsJson = JSONArray()
                    for (att in attachments) {
                        val entry =
                            JSONObject()
                                .put("id", att.id)
                                .put("kind", att.kind)
                                .put("name", att.name)
                                .put("size", att.size)
                                .put("refType", att.refType)
                                .put("mime", att.mime)
                        if (att.refType == AttachmentStore.REF_URL) {
                            entry.put("refValue", att.refValue)
                        } else {
                            val source = AttachmentStore.fileFor(context, att.refValue)
                            if (source == null || !source.isFile) {
                                failed++
                                continue
                            }
                            val zipPath = "attachments/${att.id}/${safeFileName(att.name)}"
                            packFiles.add(source to zipPath)
                            entry.put("file", zipPath)
                        }
                        attachmentsJson.put(entry)
                    }
                    val baseName = safeFileName(note.title.ifBlank { "无标题" })
                    var fileName = "$baseName.md"
                    var suffix = 2
                    while (!usedNames.add(fileName)) {
                        fileName = "$baseName-$suffix.md"
                        suffix++
                    }
                    val mdFile = File(workDir, fileName)
                    mdFile.writeText(MarkdownCodec.toMarkdown(note.title, blocks))
                    packFiles.add(mdFile to "notes/$fileName")
                    notesJson.put(
                        JSONObject()
                            .put("id", note.id)
                            .put("title", note.title)
                            .put("folderId", note.folderId)
                            .put("pinned", note.pinned)
                            .put("createdAt", note.createdAt)
                            .put("updatedAt", note.updatedAt)
                            .put("file", "notes/$fileName")
                            .put("attachments", attachmentsJson),
                    )
                }

                val foldersJson = JSONArray()
                folders.forEach { folder ->
                    foldersJson.put(
                        JSONObject()
                            .put("id", folder.id)
                            .put("name", folder.name)
                            .put("parentId", folder.parentId ?: JSONObject.NULL),
                    )
                }
                val manifestFile = File(workDir, MANIFEST)
                manifestFile.writeText(
                    JSONObject()
                        .put("app", "liubai")
                        .put("version", 1)
                        .put("folders", foldersJson)
                        .put("notes", notesJson)
                        .toString(),
                )
                packFiles.add(manifestFile to MANIFEST)

                val zipFile = File(workDir, "liubai-export.zip")
                ZipIo.pack(packFiles, zipFile)
                val written =
                    context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                        zipFile.inputStream().use { it.copyTo(output) }
                        true
                    } ?: false
                if (!written) return@withContext ExportResult(0, 1, "导出失败，写不进选的位置")
                ExportResult(notes.size, failed, resultMessage("导出", notes.size, failed))
            } catch (e: Exception) {
                ExportResult(0, 1, "导出失败：" + (e.message ?: "未知错误"))
            } finally {
                workDir.deleteRecursively()
            }
        }

    /** 单条导出 Markdown。附件写 liubai:// 链接，外部链接原样保留。 */
    suspend fun exportMarkdown(
        context: Context,
        repo: Repository,
        note: NoteEntity,
        uri: Uri,
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val blocks = BlockCodec.decode(note.contentJson).orEmpty()
                val markdown = MarkdownCodec.toMarkdown(note.title, blocks)
                context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                    output.write(markdown.toByteArray(Charsets.UTF_8))
                    true
                } ?: false
            } catch (_: Exception) {
                false
            }
        }

    private fun noteFromMarkdown(
        text: String,
        folderId: String,
        fallbackTitle: String,
    ): NoteEntity {
        val parsed = MarkdownCodec.fromMarkdown(text)
        val now = System.currentTimeMillis()
        return buildNote(
            title = parsed.title.ifBlank { fallbackTitle },
            blocks = parsed.blocks,
            folderId = folderId,
            createdAt = now,
            updatedAt = now,
            pinned = false,
        )
    }

    private fun buildNote(
        title: String,
        blocks: List<Block>,
        folderId: String,
        createdAt: Long,
        updatedAt: Long,
        pinned: Boolean,
    ): NoteEntity {
        val safeBlocks = blocks.ifEmpty { listOf(Block()) }
        return NoteEntity(
            id = UUID.randomUUID().toString(),
            folderId = folderId,
            title = title.trim(),
            bodyPlain = BlockCodec.plainText(safeBlocks),
            contentJson = BlockCodec.encode(safeBlocks),
            preview = BlockCodec.previewOf(safeBlocks),
            createdAt = createdAt,
            updatedAt = updatedAt,
            pinned = pinned,
            deletedAt = null,
        )
    }

    private fun resultMessage(
        verb: String,
        ok: Int,
        failed: Int,
    ): String =
        when {
            ok == 0 && failed == 0 -> "没有可${verb}的备忘录"
            failed == 0 -> "${verb}了 $ok 条备忘录"
            else -> "${verb}了 $ok 条，$failed 条失败"
        }

    private fun readText(
        context: Context,
        uri: Uri,
    ): String? =
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                if (bytes.size > MAX_TEXT_BYTES) null else String(bytes, Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }

    private fun displayName(
        context: Context,
        uri: Uri,
    ): String {
        var name = "无标题"
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        name = cursor.getString(0)?.ifBlank { name } ?: name
                    }
                }
        }
        return name
    }

    /** 把解压出来的附件文件拷进附件目录，生成新 key。 */
    private fun copyFileIn(
        context: Context,
        source: File,
    ): AttachmentStore.Stored? {
        if (source.length() > AttachmentStore.MAX_ATTACHMENT_BYTES) return null
        val key = UUID.randomUUID().toString()
        val target = File(AttachmentStore.dir(context), key)
        val temp = File(AttachmentStore.dir(context), "$key.part")
        return try {
            source.inputStream().use { input ->
                temp.outputStream().use { input.copyTo(it) }
            }
            if (!temp.renameTo(target)) {
                temp.delete()
                return null
            }
            AttachmentStore.Stored(
                key = key,
                name = source.name,
                size = target.length(),
                mime = "application/octet-stream",
            )
        } catch (_: Exception) {
            temp.delete()
            target.delete()
            null
        }
    }
}
