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

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun byId(id: String): FolderEntity?

    @Query("SELECT COUNT(*) FROM folders")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun delete(id: String)
}

/** 文件夹行尾的条数：每个文件夹里没被删的备忘录数量。 */
data class FolderCount(
    val folderId: String,
    val count: Int,
)

@Dao
interface NoteDao {
    @Query(
        """
        SELECT * FROM notes
        WHERE deletedAt IS NULL AND (:folderId IS NULL OR folderId = :folderId)
        ORDER BY pinned DESC, updatedAt DESC
        """,
    )
    fun observeActive(folderId: String?): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun byId(id: String): NoteEntity?

    // 搜索索引用：含最近删除里的笔记，这样恢复之后立刻能搜到
    @Query("SELECT * FROM notes")
    suspend fun all(): List<NoteEntity>

    @Query("SELECT COUNT(*) FROM notes WHERE folderId = :folderId AND deletedAt IS NULL")
    fun observeCount(folderId: String): Flow<Int>

    @Query(
        """
        SELECT folderId AS folderId, COUNT(*) AS count FROM notes
        WHERE deletedAt IS NULL AND folderId IS NOT NULL
        GROUP BY folderId
        """,
    )
    fun observeCounts(): Flow<List<FolderCount>>

    @Query("SELECT COUNT(*) FROM notes WHERE deletedAt IS NULL")
    fun observeActiveTotal(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    @Query("UPDATE notes SET deletedAt = :ts, updatedAt = :ts WHERE id = :id")
    suspend fun softDelete(
        id: String,
        ts: Long,
    )

    /** 删文件夹时，里面的备忘录一起进最近删除。 */
    @Query("UPDATE notes SET deletedAt = :ts, updatedAt = :ts WHERE folderId = :folderId AND deletedAt IS NULL")
    suspend fun softDeleteByFolder(
        folderId: String,
        ts: Long,
    )

    /** 恢复时原文件夹没了，回落「我的备忘录」。 */
    @Query("UPDATE notes SET folderId = :folderId WHERE id = :id")
    suspend fun moveTo(
        id: String,
        folderId: String?,
    )

    @Query("SELECT id FROM notes WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun expiredIds(cutoff: Long): List<String>

    @Query("DELETE FROM notes WHERE deletedAt IS NOT NULL AND deletedAt < :cutoff")
    suspend fun purgeExpired(cutoff: Long)

    @Query("UPDATE notes SET deletedAt = NULL, updatedAt = :ts WHERE id = :id")
    suspend fun restore(
        id: String,
        ts: Long,
    )

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun purge(id: String)
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY createdAt ASC")
    fun observeByNote(noteId: String): Flow<List<AttachmentEntity>>

    @Query("SELECT * FROM attachments WHERE noteId = :noteId ORDER BY createdAt ASC")
    suspend fun byNote(noteId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun byId(id: String): AttachmentEntity?

    @Query("SELECT * FROM attachments")
    suspend fun all(): List<AttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(attachment: AttachmentEntity)

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM attachments WHERE noteId = :noteId")
    suspend fun deleteByNote(noteId: String)
}
