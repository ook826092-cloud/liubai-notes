package com.liubai.notes

import android.app.Application
import androidx.room.Room
import com.liubai.notes.data.LiubaiDatabase
import com.liubai.notes.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LiubaiApp : Application() {
    lateinit var scope: CoroutineScope
        private set

    override fun onCreate() {
        super.onCreate()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // 设置要先读出来，Graph.init 里的清理要用
        Settings.init(this)
        Graph.init(this)
    }
}

/** 0.1 先手写单例，等模块多起来再换 DI。 */
object Graph {
    lateinit var db: LiubaiDatabase
        private set

    val folders get() = db.folderDao()
    val notes get() = db.noteDao()

    fun init(app: Application) {
        db =
            Room
                .databaseBuilder(app, LiubaiDatabase::class.java, "liubai.db")
                .build()
        (app as LiubaiApp).scope.launch {
            if (folders.count() == 0) {
                val now = System.currentTimeMillis()
                folders.upsert(
                    com.liubai.notes.data.FolderEntity(
                        id = "inbox",
                        name = "我的备忘录",
                        sortOrder = 0,
                        createdAt = now,
                    ),
                )
            }
            // 「最近删除保留 30 天」开了就真的清，不然这个开关是句空话
            if (Settings.keepTrash30Days.value) {
                notes.purgeExpired(System.currentTimeMillis() - Settings.TRASH_RETENTION_MILLIS)
            }
        }
    }
}
