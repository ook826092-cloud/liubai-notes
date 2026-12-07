package com.liubai.notes.data

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * 数据库本体。version 从 1 起步，exportSchema 打开且 schema JSON 必须入库，
 * 以后升版写迁移时有据可依，也能补迁移测试——没有 schema 文件的迁移就是盲写，写错就丢老用户的笔记。
 * 搜索用的 FTS 表不在这里声明，由 NoteFts 的 createNoteFtsTables 在打开数据库时幂等创建。
 */
@Database(
    entities = [FolderEntity::class, NoteEntity::class, AttachmentEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class LiubaiDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao

    abstract fun noteDao(): NoteDao

    abstract fun attachmentDao(): AttachmentDao
}
