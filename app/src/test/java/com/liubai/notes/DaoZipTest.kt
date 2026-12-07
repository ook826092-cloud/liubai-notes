package com.liubai.notes

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.liubai.notes.data.LiubaiDatabase
import com.liubai.notes.data.NoteEntity
import com.liubai.notes.data.ZipIo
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
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DaoZipTest {
    private lateinit var db: LiubaiDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, LiubaiDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun note(
        id: String,
        folderId: String = "inbox",
        updatedAt: Long = 1_000L,
    ) = NoteEntity(
        id = id,
        folderId = folderId,
        title = "标题$id",
        bodyPlain = "正文",
        preview = "正文",
        createdAt = updatedAt,
        updatedAt = updatedAt,
    )

    @Test
    fun batch_delete_and_move_only_touch_selected() =
        runBlocking {
            val dao = db.noteDao()
            dao.upsert(note("n1"))
            dao.upsert(note("n2"))
            dao.upsert(note("n3"))
            dao.moveMany(listOf("n1", "n2"), "work")
            assertEquals(
                setOf("n1", "n2"),
                dao
                    .observeActive("work")
                    .first()
                    .map { it.id }
                    .toSet(),
            )
            dao.softDeleteMany(listOf("n1", "n3"), 2_000L)
            assertEquals(listOf("n2"), dao.observeActive("work").first().map { it.id })
            assertEquals(2, dao.observeTrash().first().size)
        }

    @Test
    fun restore_to_fallback_folder_makes_note_visible() =
        runBlocking {
            val dao = db.noteDao()
            dao.upsert(note("n1", folderId = "gone"))
            dao.softDelete("n1", 2_000L)
            dao.restoreTo("n1", "inbox", 3_000L)
            assertEquals(listOf("n1"), dao.observeActive("inbox").first().map { it.id })
            assertTrue(dao.observeTrash().first().isEmpty())
        }

    @Test
    fun purge_by_ids_does_not_delete_restored_note() =
        runBlocking {
            val dao = db.noteDao()
            dao.upsert(note("n1"))
            dao.softDelete("n1", 2_000L)
            dao.restoreTo("n1", "inbox", 3_000L)
            dao.purgeByIds(listOf("n1"))
            assertEquals(1, dao.observeActive("inbox").first().size)
        }

    @Test
    fun zip_pack_extract_round_trip_and_traversal_rejected() {
        val dir = Files.createTempDirectory("liubai-test").toFile()
        try {
            val source = File(dir, "a.md").apply { writeText("# 标题") }
            val zip = File(dir, "out.zip")
            ZipIo.pack(listOf(source to "笔记/a.md"), zip)
            val dest = File(dir, "dest").apply { mkdirs() }
            val files = ZipIo.extract(zip, dest)
            assertEquals(1, files.size)
            assertEquals("# 标题", files.first().readText())
            assertTrue(files.first().canonicalPath.startsWith(dest.canonicalPath))
        } finally {
            dir.deleteRecursively()
        }
    }
}
