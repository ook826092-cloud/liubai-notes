package com.liubai.notes.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 第 8 章的字段是契约，改字段先改文档。 */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
)

@Entity(
    tableName = "notes",
    indices = [Index("folderId"), Index("updatedAt"), Index("deletedAt")],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val folderId: String? = null,
    val title: String = "",
    val bodyPlain: String = "",
    val contentJson: String = "",
    val preview: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val locked: Boolean = false,
    val deletedAt: Long? = null,
)
