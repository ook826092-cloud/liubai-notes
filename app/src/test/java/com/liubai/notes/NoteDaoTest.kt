package com.liubai.notes

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.liubai.notes.data.LiubaiDatabase
import com.liubai.notes.data.NoteDao
import com.liubai.notes.data.NoteEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 数据库这块最容易静默出错——之前"写进去了但列表看不见"就是从这一层来的，
 * 界面完全没报错，只是查不到。所以这组测试专盯归属和可见性。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NoteDaoTest {
    private lateinit var db: LiubaiDatabase
    private lateinit var dao: NoteDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, LiubaiDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = db.noteDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun note(
        id: String,
        folderId: String? = "inbox",
        title: String = "标题",
        updatedAt: Long = 1_000L,
    ) = NoteEntity(
        id = id,
        folderId = folderId,
        title = title,
        bodyPlain = "正文",
        preview = "正文",
        createdAt = updatedAt,
        updatedAt = updatedAt,
    )

    /** 新建的笔记必须能在所属文件夹里查到，这是"保存不了"那个 bug 的根因。 */
    @Test
    fun note_lands_in_its_folder() =
        runBlocking {
            dao.upsert(note("n1", folderId = "inbox"))
            assertEquals(1, dao.observeActive("inbox").first().size)
        }

    /** folderId 为空的笔记不属于任何文件夹，列表永远看不到——这种数据不该再产生。 */
    @Test
    fun note_without_folder_is_invisible_to_every_folder() =
        runBlocking {
            dao.upsert(note("n1", folderId = null))
            assertTrue(dao.observeActive("inbox").first().isEmpty())
            assertTrue(dao.observeActive("work").first().isEmpty())
            // 只有全量查询（搜索页）能看到它
            assertEquals(1, dao.observeActive(null).first().size)
        }

    @Test
    fun soft_delete_moves_note_out_of_folder_into_trash() =
        runBlocking {
            dao.upsert(note("n1"))
            dao.softDelete("n1", 2_000L)
            assertTrue(dao.observeActive("inbox").first().isEmpty())
            assertEquals(1, dao.observeTrash().first().size)
        }

    @Test
    fun restore_brings_note_back_to_its_folder() =
        runBlocking {
            dao.upsert(note("n1"))
            dao.softDelete("n1", 2_000L)
            dao.restore("n1", 3_000L)
            assertEquals(1, dao.observeActive("inbox").first().size)
            assertTrue(dao.observeTrash().first().isEmpty())
        }

    @Test
    fun deleting_folder_sends_its_notes_to_trash() =
        runBlocking {
            dao.upsert(note("n1", folderId = "work"))
            dao.upsert(note("n2", folderId = "work"))
            dao.upsert(note("n3", folderId = "inbox"))
            dao.softDeleteByFolder("work", 2_000L)
            assertTrue(dao.observeActive("work").first().isEmpty())
            assertEquals(1, dao.observeActive("inbox").first().size)
            assertEquals(2, dao.observeTrash().first().size)
        }

    /** 清空最近删除：cutoff 给到最大值，应该把回收站里的全抹掉。 */
    @Test
    fun purge_all_empties_trash() =
        runBlocking {
            dao.upsert(note("n1"))
            dao.upsert(note("n2"))
            dao.softDelete("n1", 2_000L)
            dao.softDelete("n2", 2_000L)
            dao.purgeExpired(Long.MAX_VALUE)
            assertTrue(dao.observeTrash().first().isEmpty())
        }

    @Test
    fun counts_only_count_live_notes() =
        runBlocking {
            dao.upsert(note("n1", folderId = "inbox"))
            dao.upsert(note("n2", folderId = "inbox"))
            dao.softDelete("n2", 2_000L)
            val counts = dao.observeCounts().first()
            assertEquals(1, counts.first { it.folderId == "inbox" }.count)
        }

    @Test
    fun folder_list_order_is_pinned_then_updated() =
        runBlocking {
            dao.upsert(note("old", updatedAt = 1_000L))
            dao.upsert(note("new", updatedAt = 9_000L))
            dao.upsert(note("pinned", updatedAt = 500L).copy(pinned = true))
            val ids = dao.observeActive("inbox").first().map { it.id }
            assertEquals(listOf("pinned", "new", "old"), ids)
        }

    /** 同 id 再写一次是覆盖，不是插一条新的。 */
    @Test
    fun upsert_same_id_replaces() =
        runBlocking {
            dao.upsert(note("n1", title = "第一版"))
            dao.upsert(note("n1", title = "第二版"))
            val list = dao.observeActive("inbox").first()
            assertEquals(1, list.size)
            assertEquals("第二版", list[0].title)
        }
}
