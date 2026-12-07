package com.liubai.notes.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [FolderEntity::class, NoteEntity::class, AttachmentEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class LiubaiDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao

    abstract fun noteDao(): NoteDao

    abstract fun attachmentDao(): AttachmentDao
}
