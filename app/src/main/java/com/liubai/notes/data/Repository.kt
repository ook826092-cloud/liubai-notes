package com.liubai.notes.data

import android.content.Context
import androidx.room.withTransaction
import com.liubai.notes.DEFAULT_FOLDER_ID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 全部写库动作的唯一入口。旧版的问题一半出在这里没有这一层：每个页面各写一套，
 * 保存并行竞态、恢复落进不存在的文件夹、清理和恢复打架。
 *
 * 规矩三条：
 * 1. 所有写操作过同一把 [mutex] 串行执行，旧快照不可能后写覆盖新内容，
 *    删除和保存也不会交叉出「删了又复活」。
 * 2. 多表动作放进一个 Room 事务，搜索索引和笔记本体同事务。
 * 3. 笔记落点文件夹必须真实存在，不存在一律回落默认文件夹，笔记不会消失。
 */
class Repository(
    private val db: LiubaiDatabase,
    private val context: Context,
) {
    val folders: FolderDao = db.folderDao()
    val notes: NoteDao = db.noteDao()
    val attachments: AttachmentDao = db.attachmentDao()

    private val fts = NoteFts(db)
    private val mutex = Mutex()

    /** 默认文件夹不存在就建出来。它是所有回落的落点，必须永远在。 */
    private suspend fun ensureDefaultFolder() {
        if (folders.byId(DEFAULT_FOLDER_ID) == null) {
            folders.upsert(
                FolderEntity(
                    id = DEFAULT_FOLDER_ID,
                    name = "我的备忘录",
                    parentId = null,
                    sortOrder = 0,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /** 目标文件夹存在就用它，不存在回落默认文件夹。调用方须已在事务里。 */
    private suspend fun resolveFolder(folderId: String): String {
        ensureDefaultFolder()
        return if (folders.byId(folderId) != null) folderId else DEFAULT_FOLDER_ID
    }

    /**
     * 保存一条笔记。新建和更新是两个入口：[allowCreate] 为真才许落新行，
     * 更新入口查不到已有行直接拒绝——真删之后排队的旧快照不能把笔记复活。
     * 已软删的笔记拒绝保存；比库里旧的快照（updatedAt 更小）拒绝，旧内容不盖新内容。
     * 更新时 pinned、folderId、createdAt 以库里为准，保存快照不许顺手改归属和置顶，
     * 那两件事走 setPinned / moveNotes。新建时落点文件夹不存在回落默认文件夹。
     * 索引和本体同事务。
     */
    suspend fun saveNote(
        note: NoteEntity,
        allowCreate: Boolean = false,
    ) {
        mutex.withLock {
            db.withTransaction {
                val existing = notes.byId(note.id)
                if (existing == null && !allowCreate) return@withTransaction
                if (existing?.deletedAt != null) return@withTransaction
                if (existing != null && note.updatedAt < existing.updatedAt) return@withTransaction
                val landed =
                    if (existing == null) {
                        note.copy(folderId = resolveFolder(note.folderId), deletedAt = null)
                    } else {
                        note.copy(
                            folderId = existing.folderId,
                            pinned = existing.pinned,
                            createdAt = existing.createdAt,
                            deletedAt = null,
                        )
                    }
                notes.upsert(landed)
                fts.indexNote(landed)
            }
        }
    }

    suspend fun search(
        query: String,
        folderId: String?,
    ): List<NoteEntity> = withContext(Dispatchers.IO) { fts.search(query, folderId) }

    suspend fun setPinned(
        id: String,
        pinned: Boolean,
    ) {
        mutex.withLock { notes.setPinned(id, pinned) }
    }

    /** 批量软删，分片执行避开 SQLite 绑定变量上限。 */
    suspend fun deleteNotes(ids: List<String>) {
        if (ids.isEmpty()) return
        mutex.withLock {
            val now = System.currentTimeMillis()
            db.withTransaction {
                ids.chunked(CHUNK).forEach { notes.softDeleteMany(it, now) }
            }
        }
    }

    /** 批量移动：先确认目标文件夹存在，不存在回落默认文件夹，整批不会落进虚空。 */
    suspend fun moveNotes(
        ids: List<String>,
        folderId: String,
    ) {
        if (ids.isEmpty()) return
        mutex.withLock {
            db.withTransaction {
                val target = resolveFolder(folderId)
                ids.chunked(CHUNK).forEach { notes.moveMany(it, target) }
            }
        }
    }

    /** 恢复：原文件夹还在就回原处，没了回默认文件夹，一步完成。 */
    suspend fun restoreNote(id: String) {
        mutex.withLock {
            db.withTransaction {
                val note = notes.byId(id) ?: return@withTransaction
                if (note.deletedAt == null) return@withTransaction
                val target = resolveFolder(note.folderId)
                notes.restoreTo(id, target, System.currentTimeMillis())
            }
        }
    }

    /** 单条真删：只删最近删除里的，附件行、索引、磁盘文件一起清。 */
    suspend fun purgeNote(id: String) {
        mutex.withLock { purgeLocked(listOf(id)) }
    }

    /**
     * 清理最近删除里 deletedAt 早于 cutoff 的笔记（cutoff 给 Long.MAX_VALUE 是清空）。
     * 先取 id、按 id 真删（DAO 有 deletedAt 守卫，清理途中被恢复的躲得过），
     * 再按实际删掉的 id 清附件和索引，整段一个事务，恢复和清理不会打架。
     */
    suspend fun purgeTrash(cutoff: Long) {
        mutex.withLock {
            val ids = notes.expiredIds(cutoff)
            if (ids.isNotEmpty()) purgeLocked(ids)
        }
    }

    /** 真删的共同实现。调用方须已持有 mutex。磁盘文件在事务提交后删，删失败只留孤儿文件不丢数据。 */
    private suspend fun purgeLocked(ids: List<String>) {
        val filesToDelete = mutableListOf<String>()
        db.withTransaction {
            val doomed = ids.filter { notes.byId(it)?.deletedAt != null }
            if (doomed.isEmpty()) return@withTransaction
            doomed.chunked(CHUNK).forEach { chunk ->
                attachments
                    .forNotes(chunk)
                    .filter { it.refType == AttachmentStore.REF_LOCAL }
                    .forEach { filesToDelete.add(it.refValue) }
                attachments.deleteByNotes(chunk)
                notes.purgeByIds(chunk)
            }
            doomed.forEach { fts.removeNote(it) }
        }
        filesToDelete.forEach { AttachmentStore.delete(context, it) }
    }

    suspend fun addAttachment(attachment: AttachmentEntity) {
        mutex.withLock {
            db.withTransaction {
                // 笔记已删或不存在就不写附件行，免得留指向虚空的孤儿行。
                val note = notes.byId(attachment.noteId)
                if (note != null && note.deletedAt == null) {
                    attachments.upsert(attachment)
                }
            }
        }
    }

    suspend fun createFolder(
        name: String,
        parentId: String?,
    ): String {
        val id = UUID.randomUUID().toString()
        mutex.withLock {
            db.withTransaction {
                ensureDefaultFolder()
                val parent = parentId?.takeIf { folders.byId(it) != null }
                val siblings = folders.allOnce().filter { it.parentId == parent }
                folders.upsert(
                    FolderEntity(
                        id = id,
                        name = name.trim().ifBlank { "新建文件夹" },
                        parentId = parent,
                        sortOrder = (siblings.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
        return id
    }

    suspend fun renameFolder(
        id: String,
        name: String,
    ) {
        mutex.withLock {
            db.withTransaction {
                val folder = folders.byId(id) ?: return@withTransaction
                folders.upsert(folder.copy(name = name.trim().ifBlank { folder.name }))
            }
        }
    }

    /** 按给定顺序重排顶层文件夹，顺序一次写完，不逐个 upsert 和别的写操作交叉。 */
    suspend fun reorderFolders(ids: List<String>) {
        mutex.withLock {
            db.withTransaction {
                ids.forEachIndexed { index, id ->
                    val folder = folders.byId(id) ?: return@forEachIndexed
                    if (folder.sortOrder != index) {
                        folders.upsert(folder.copy(sortOrder = index))
                    }
                }
            }
        }
    }

    /**
     * 删文件夹：后代文件夹一起删，里面所有笔记进最近删除（可恢复）。
     * 默认文件夹不许删，它是所有回落的落点。
     */
    suspend fun deleteFolderCascade(id: String) {
        if (id == DEFAULT_FOLDER_ID) return
        mutex.withLock {
            db.withTransaction {
                ensureDefaultFolder()
                val all = folders.allOnce()
                if (all.none { it.id == id }) return@withTransaction
                val doomed = mutableListOf(id)
                var frontier = listOf(id)
                while (frontier.isNotEmpty()) {
                    val next = all.filter { it.parentId in frontier }.map { it.id }
                    doomed.addAll(next)
                    frontier = next
                }
                val now = System.currentTimeMillis()
                val noteIds =
                    notes
                        .all()
                        .filter { it.folderId in doomed && it.deletedAt == null }
                        .map { it.id }
                noteIds.chunked(CHUNK).forEach { notes.softDeleteMany(it, now) }
                doomed.forEach { folders.delete(it) }
            }
        }
    }

    /** 启动时补一遍搜索索引，清掉孤儿行。索引和本体同事务维护，这里只是兜底。 */
    suspend fun rebuildIndex() {
        mutex.withLock {
            db.withTransaction {
                notes.all().forEach { fts.indexNote(it) }
                fts.pruneOrphans()
            }
        }
    }

    private companion object {
        const val CHUNK = 400
    }
}
