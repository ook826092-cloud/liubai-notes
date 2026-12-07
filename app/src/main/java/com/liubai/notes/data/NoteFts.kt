package com.liubai.notes.data

import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 搜索命中的一条：笔记本体 + 命中处的片段（片段两端带 `[]` 标记，0.3 做页内查找时再染色）。 */
data class NoteSearchResult(
    val note: NoteEntity,
    val snippet: String,
)

/**
 * 建搜索用的两张表，每次打开数据库都调一遍（都是 IF NOT EXISTS，幂等）。
 *
 * `note_fts` 是 FTS5 虚表，用 simple 分词器（单字 + 拼音全拼 + 拼音首字母）。
 * FTS5 虚表除 rowid 外的列都无法用索引定位，按 note_id 删会扫全表，
 * 所以另用普通表 `note_fts_rowid` 记下每行索引属于哪条笔记，增删改都先经它查出 rowid。
 *
 * 做法照抄 rikkahub 的 `createMessageFtsTables`（AGPL-3.0，和留白同许可），按「一条笔记一行」简化。
 */
internal fun createNoteFtsTables(db: SupportSQLiteDatabase) {
    db.execSQL(
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS note_fts USING fts5(
            text,
            note_id UNINDEXED,
            tokenize = 'simple'
        )
        """.trimIndent(),
    )
    db.execSQL("CREATE TABLE IF NOT EXISTS note_fts_rowid(fts_rowid INTEGER PRIMARY KEY, note_id TEXT NOT NULL)")
    db.execSQL("CREATE INDEX IF NOT EXISTS index_note_fts_rowid_note_id ON note_fts_rowid(note_id)")
}

/**
 * 搜索索引的读写。写笔记的地方只要在保存后调一次 [indexNote]，内容没变会自动跳过；
 * 真删（清空最近删除）之后调一次 [pruneOrphans] 把索引里的孤儿行清掉。
 * 软删除不用管——查询时会 join 回 notes 表过滤 `deletedAt`，恢复后立刻能搜到。
 */
class NoteFts(private val database: LiubaiDatabase) {
    private val db get() = database.openHelper.writableDatabase

    /** 一条笔记的索引文本：标题 + 正文，截断到一万字符，落单的代理字符换掉。 */
    private fun NoteEntity.ftsText(): String =
        listOf(title, bodyPlain)
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .take(10_000)
            .replaceLoneSurrogates()

    /** 增量更新一条笔记的索引：内容没变就不动，变了就删旧行插新行。 */
    suspend fun indexNote(note: NoteEntity) =
        database.withTransaction {
            val text = note.ftsText()
            val existing =
                db
                    .query(
                        """
                        SELECT f.rowid, f.text
                        FROM note_fts_rowid AS r JOIN note_fts AS f ON f.rowid = r.fts_rowid
                        WHERE r.note_id = ?
                        """.trimIndent(),
                        arrayOf(note.id),
                    )
                    .use { if (it.moveToFirst()) it.getLong(0) to it.getString(1) else null }
            if (existing != null && existing.second == text) return@withTransaction
            existing?.let { (rowid, _) ->
                db.execSQL("DELETE FROM note_fts WHERE rowid = ?", arrayOf(rowid))
                db.execSQL("DELETE FROM note_fts_rowid WHERE fts_rowid = ?", arrayOf(rowid))
            }
            if (text.isNotBlank()) {
                db.execSQL("INSERT INTO note_fts(text, note_id) VALUES (?, ?)", arrayOf(text, note.id))
                db.execSQL(
                    "INSERT OR REPLACE INTO note_fts_rowid(fts_rowid, note_id) VALUES (last_insert_rowid(), ?)",
                    arrayOf(note.id),
                )
            }
        }

    suspend fun deleteNote(noteId: String) =
        database.withTransaction {
            db.execSQL(
                "DELETE FROM note_fts WHERE rowid IN (SELECT fts_rowid FROM note_fts_rowid WHERE note_id = ?)",
                arrayOf(noteId),
            )
            db.execSQL("DELETE FROM note_fts_rowid WHERE note_id = ?", arrayOf(noteId))
        }

    /** 笔记本体已经真删了，索引里的行也要跟着走。 */
    suspend fun pruneOrphans() =
        database.withTransaction {
            db.execSQL(
                """
                DELETE FROM note_fts
                WHERE rowid IN (SELECT fts_rowid FROM note_fts_rowid WHERE note_id NOT IN (SELECT id FROM notes))
                """.trimIndent(),
            )
            db.execSQL("DELETE FROM note_fts_rowid WHERE note_id NOT IN (SELECT id FROM notes)")
        }

    /**
     * 全库搜。`folderId` 传 null 就是全库（含最近删除以外的所有文件夹）。
     * 排序：置顶在前，再按 FTS5 的相关度（`rank`），最后按修改时间。
     */
    suspend fun search(
        keyword: String,
        folderId: String?,
    ): List<NoteSearchResult> =
        withContext(Dispatchers.IO) {
            val matchQuery = buildFtsMatchQuery(keyword, ::simpleQuery) ?: return@withContext emptyList()
            val results = mutableListOf<NoteSearchResult>()
            db
                .query(
                    """
                    SELECT note.id, note.folderId, note.title, note.bodyPlain, note.contentJson, note.preview,
                           note.createdAt, note.updatedAt, note.pinned, note.locked, note.deletedAt,
                           simple_snippet(note_fts, 0, '[', ']', '...', 30) AS snippet
                    FROM note_fts
                    JOIN notes AS note ON note.id = note_fts.note_id
                    WHERE note_fts.text MATCH ?
                      AND note.deletedAt IS NULL
                      AND (? IS NULL OR note.folderId = ?)
                    ORDER BY note.pinned DESC, note_fts.rank, note.updatedAt DESC
                    LIMIT 50
                    """.trimIndent(),
                    arrayOf(matchQuery, folderId, folderId),
                )
                .use { cursor ->
                    while (cursor.moveToNext()) {
                        results.add(
                            NoteSearchResult(
                                note =
                                    NoteEntity(
                                        id = cursor.getString(0),
                                        folderId = cursor.getString(1),
                                        title = cursor.getString(2),
                                        bodyPlain = cursor.getString(3),
                                        contentJson = cursor.getString(4),
                                        preview = cursor.getString(5),
                                        createdAt = cursor.getLong(6),
                                        updatedAt = cursor.getLong(7),
                                        pinned = cursor.getInt(8) != 0,
                                        locked = cursor.getInt(9) != 0,
                                        deletedAt = if (cursor.isNull(10)) null else cursor.getLong(10),
                                    ),
                                snippet = cursor.getString(11).orEmpty(),
                            ),
                        )
                    }
                }
            results
        }

    /** simple 扩展生成的查询，带拼音展开和前缀匹配。 */
    private fun simpleQuery(text: String): String =
        db
            .query("SELECT simple_query(?)", arrayOf(text))
            .use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }
}
