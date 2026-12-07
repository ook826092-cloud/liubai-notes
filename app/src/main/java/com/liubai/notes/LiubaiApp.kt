package com.liubai.notes

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.liubai.notes.data.FolderEntity
import com.liubai.notes.data.LiubaiDatabase
import com.liubai.notes.data.Repository
import com.liubai.notes.data.SQLiteConfiguration
import com.liubai.notes.data.Settings
import com.liubai.notes.data.createNoteFtsTables
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 全局依赖图。写库只认 [repo] 一个入口，页面不直接碰 DAO 写方法；
 * [appScope] 是进程级作用域，页面关掉保存也不会被取消。
 */
object Graph {
    lateinit var appContext: Context
        private set

    lateinit var repo: Repository
        private set

    // 单线程串行：保存快照按提交顺序落库，旧快照不会后到盖掉新内容；
    // 置顶、移动、删除等所有写都走这一条通道，顺序才有保证。
    @OptIn(ExperimentalCoroutinesApi::class)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    fun init(app: Application) {
        appContext = app.applicationContext
        val db =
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
                ).build()
        repo = Repository(db, appContext)
        appScope.launch {
            if (repo.folders.byId(DEFAULT_FOLDER_ID) == null) {
                repo.folders.upsert(
                    FolderEntity(
                        id = DEFAULT_FOLDER_ID,
                        name = "我的备忘录",
                        parentId = null,
                        sortOrder = 0,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
            if (Settings.keepTrash30Days.value) {
                repo.purgeTrash(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
            }
            repo.rebuildIndex()
        }
    }
}

class LiubaiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        Graph.init(this)
    }
}
