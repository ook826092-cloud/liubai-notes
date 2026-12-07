package com.liubai.notes

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.liubai.notes.data.FolderEntity
import com.liubai.notes.data.LiubaiDatabase
import com.liubai.notes.data.NoteFts
import com.liubai.notes.data.SQLiteConfiguration
import com.liubai.notes.data.Settings
import com.liubai.notes.data.createNoteFtsTables
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 全局依赖图：数据库、搜索索引、设置都在这里。
 *
 * 启动顺序有讲究：设置要先于数据库初始化（启动时清理回收站要读「保留 30 天」开关）。
 */
object Graph {
    lateinit var db: LiubaiDatabase
        private set

    lateinit var noteFts: NoteFts
        private set

    val folders get() = db.folderDao()

    val notes get() = db.noteDao()

    fun init(app: Application) {
        db =
            Room
                .databaseBuilder(app, LiubaiDatabase::class.java, "liubai.db")
                // 自带 SQLite + simple 分词器，搜索要用 FTS5
                .openHelperFactory(SQLiteConfiguration.openHelperFactory(app))
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            createNoteFtsTables(db)
                        }
                    },
                )
                .build()
        noteFts = NoteFts(db)
        (app as LiubaiApp).scope.launch {
            if (folders.count() == 0) {
                val id = "folder-my-notes"
                val folder =
                    FolderEntity(
                        id = id,
                        name = "我的备忘录",
                        parentId = null,
                        sortOrder = 0,
                        createdAt = System.currentTimeMillis(),
                    )
                folders.upsert(folder)
            }
            if (Settings.keepTrash30Days.value) {
                notes.purgeExpired(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
            }
            // 老笔记可能还没有索引行，每次启动补一遍（内容没变的会自动跳过），顺手清掉孤儿行
            notes.all().forEach { noteFts.indexNote(it) }
            noteFts.pruneOrphans()
        }
    }
}

class LiubaiApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        Graph.init(this)
    }
}
