package com.liubai.notes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun allOnce(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun byId(id: String): FolderEntity?

    @Query("SELECT COUNT(*) FROM folders")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun delete(id: String)

    /** 某个文件夹的直接子文件夹。顶层列表走 observeAll 后按 parentId 过滤，这里只查非空父级。 */
    @Query("SELECT * FROM folders WHERE parentId = :parentId ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun childrenOf(parentId: String): List<FolderEntity>
}

/** 文件夹行尾的条数：每个文件夹里没被删的备忘录数量。 */
data class FolderCount(
    val folderId: String,
    val count: Int,
)

@Dao
interface NoteDao {
    /** 某个文件夹里的活笔记：置顶在前，再按修改时间倒序。 */
    @Query(
        """
        SELECT * FROM notes
        WHERE deletedAt IS NULL AND folderId = :folderId
        ORDER BY pinned DESC, updatedAt DESC
        """,
    )
    fun observeActive(folderId: String): Flow<List<NoteEntity>>

    /** 全库活笔记（所有文件夹），排序同上。 */
    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY pinned DESC, updatedAt DESC")
    fun observeAllActive(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<NoteEntity>>

    /** 不过滤 deletedAt：调用方拿到后必须自己判断已删就别进编辑页，否则保存会把已删笔记复活。 */
    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun byId(id: String): NoteEntity?

    /** 全部笔记（含最近删除），给搜索建索引和导出前筛选用；导出时调用方必须过滤掉已删的。 */
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    suspend fun all(): List<NoteEntity>

    @Query(
        """
        SELECT folderId AS folderId, COUNT(*) AS count FROM notes
        WHERE deletedAt IS NULL
        GROUP BY folderId
        """,
    )
    fun observeCounts(): Flow<List<FolderCount>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    /** 只对活笔记生效：重复删除不刷新 deletedAt，免得保留期被无意延长。 */
    @Query("UPDATE notes SET deletedAt = :ts, updatedAt = :ts WHERE id = :id AND deletedAt IS NULL")
    suspend fun softDelete(
        id: String,
        ts: Long,
    )

    /** 批量软删同理，已在最近删除里的不重复打时间。ids 为空时 IN () 在 SQLite 里合法且不命中任何行。 */
    @Query("UPDATE notes SET deletedAt = :ts, updatedAt = :ts WHERE id IN (:ids) AND deletedAt IS NULL")
    suspend fun softDeleteMany(
        ids: List<String>,
        ts: Long,
    )

    /**
     * 批量移动只改归属，不动 updatedAt——搬家不是编辑，不该把顺序顶到最前。
     * 只移动活笔记；目标文件夹是否存在由调用方在同一事务里先确认，避免笔记落进不存在的文件夹而消失。
     * ids 很长时调用方要分片，SQLite 有绑定变量上限。
     */
    @Query("UPDATE notes SET folderId = :folderId WHERE id IN (:ids) AND deletedAt IS NULL")
    suspend fun moveMany(
        ids: List<String>,
        folderId: String,
    )

    @Query("UPDATE notes SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(
        id: String,
        pinned: Boolean,
    )

    /**
     * 恢复并指定落点文件夹，一步完成：原文件夹可能已被删，调用方先确认存在性，
     * 不存在就传默认文件夹，笔记不会恢复到一个看不见的地方。只对已删笔记生效。
     */
    @Query(
        """
        UPDATE notes SET deletedAt = NULL, folderId = :folderId, updatedAt = :ts
        WHERE id = :id AND deletedAt IS NOT NULL
        """,
    )
    suspend fun restoreTo(
        id: String,
        folderId: String,
        ts: Long,
    )

    @Query("SELECT id FROM notes WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun expiredIds(cutoff: Long): List<String>

    /**
     * 按 id 真删，但只删仍在最近删除里的：清理流程先取 expiredIds 再删，
     * 中间用户恢复了某条，这道 deletedAt 守卫能让它躲过删除，附件也就不会被误删。
     * 调用方应按实际删除的 id 清附件，并把整段放进一个事务。
     */
    @Query("DELETE FROM notes WHERE id IN (:ids) AND deletedAt IS NOT NULL")
    suspend fun purgeByIds(ids: List<String>)

    /** 无条件真删。调用方必须在同一事务里先确认这条确实该删（例如已在最近删除里），这里不替它把关。 */
    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY createdAt ASC")
    fun observeByNote(noteId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY createdAt ASC")
    suspend fun byNote(noteId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun byId(id: String): AttachmentEntity?

    /** 全部附件行。导出备份时调用方必须只取未删笔记的附件，否则已删笔记的私密附件会跟着分享出去。 */
    @Query("SELECT * FROM attachments ORDER BY createdAt ASC")
    suspend fun all(): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE noteId IN (:noteIds) ORDER BY createdAt ASC")
    suspend fun forNotes(noteIds: List<String>): List<AttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(attachment: AttachmentEntity)

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM attachments WHERE noteId = :noteId")
    suspend fun deleteByNote(noteId: String)

    @Query("DELETE FROM attachments WHERE noteId IN (:noteIds)")
    suspend fun deleteByNotes(noteIds: List<String>)
}
