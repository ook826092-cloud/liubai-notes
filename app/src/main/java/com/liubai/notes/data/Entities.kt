package com.liubai.notes.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 文件夹。parentId 为 null 是顶层，嵌套靠它串起来，不另建关系表。
 * 不加外键：删文件夹时子文件夹和笔记怎么安置是业务决定（回落、进最近删除），
 * 外键的 CASCADE / SET NULL 会替业务做决定，容易悄悄丢东西，所以完整性由 Repository 在事务里保证。
 */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
)

/**
 * 一条备忘录。
 *
 * folderId 非空是硬约定：每条笔记必属于某个文件夹。旧版允许 null，结果恢复到已删文件夹、
 * 导入到不存在的文件夹时笔记落成 null，在任何列表里都看不见，等于丢了。
 * 所以这里从类型上堵死，调用方必须先确认目标文件夹存在，不存在就回落默认文件夹。
 *
 * title / bodyPlain / preview 都是 contentJson 的派生字段，保存时同源一次算出，
 * 列表和搜索不用解析块就能用；contentJson 才是正文的真相。
 */
@Entity(
    tableName = "notes",
    indices = [Index("folderId"), Index("updatedAt"), Index("deletedAt")],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val folderId: String,
    val title: String = "",
    val bodyPlain: String = "",
    val contentJson: String = "",
    val preview: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val deletedAt: Long? = null,
)

/**
 * 附件行。只存引用（refType + refValue），绝不存绝对路径，换设备、换目录都不受影响。
 *
 * refType 只有两种：local（refValue 是附件目录里的 UUID key，见 AttachmentStore）、
 * url（refValue 是外链地址，入库前调用方必须做 http/https 白名单校验）。
 * kind 是 image / file，决定正文里按图片块还是文件块渲染。
 */
@Entity(
    tableName = "attachments",
    indices = [Index("noteId")],
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    val noteId: String,
    val kind: String,
    val name: String,
    val size: Long,
    val refType: String,
    val refValue: String,
    val mime: String,
    val width: Int = 0,
    val height: Int = 0,
    val createdAt: Long,
)
