package com.liubai.notes.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [FolderEntity::class, NoteEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class LiubaiDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao

    abstract fun noteDao(): NoteDao
}
