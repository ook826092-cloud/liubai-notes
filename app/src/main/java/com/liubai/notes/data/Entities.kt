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

/**
 * 附件。**只存引用（refType + refValue），绝不存绝对路径**——换设备、换目录都不受影响。
 *
 * refType 五种：local（内部目录里的文件）、doc（md / zip 包内的相对路径）、
 * url（https 外链）、data（内联 data URI）、asset（包内资源）。
 */
@Entity(
    tableName = "attachments",
    indices = [Index("noteId")],
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    val noteId: String,
    /** image / file */
    val kind: String,
    val name: String,
    val size: Long,
    val refType: String,
    val refValue: String,
    val mime: String,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val createdAt: Long,
)
