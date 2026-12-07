package com.liubai.notes.data

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 建搜索用的两张表，每次打开数据库都调一遍（都是 IF NOT EXISTS，幂等）。
 *
 * note_fts 是 FTS5 虚表，用 simple 分词器（单字 + 拼音全拼 + 拼音首字母）。
 * FTS5 虚表除 rowid 外的列无法用索引定位，按 note_id 删会扫全表，
 * 所以另用普通表 note_fts_rowid 记下每行索引属于哪条笔记，增删都先经它查 rowid。
 * note_id 上建唯一索引，一条笔记最多一行索引，重复行不会越积越多；
 * 建索引前先清掉历史重复行，免得唯一索引建不起来把打开数据库带崩。
 * 做法参考 rikkahub 的 createMessageFtsTables（AGPL-3.0，和留白同许可），按一条笔记一行简化。
 */
fun createNoteFtsTables(db: SupportSQLiteDatabase) {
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
    db.execSQL(
        """
        DELETE FROM note_fts
        WHERE rowid IN (
            SELECT fts_rowid FROM note_fts_rowid
            WHERE fts_rowid NOT IN (SELECT MIN(fts_rowid) FROM note_fts_rowid GROUP BY note_id)
        )
        """.trimIndent(),
    )
    db.execSQL(
        """
        DELETE FROM note_fts_rowid
        WHERE fts_rowid NOT IN (SELECT MIN(fts_rowid) FROM note_fts_rowid GROUP BY note_id)
        """.trimIndent(),
    )
    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_note_fts_rowid_note_id ON note_fts_rowid(note_id)")
}

/**
 * 搜索索引的读写。
 *
 * 线程与事务约定：这里所有方法都不自己开事务、不切线程，直接在当前线程用
 * db.openHelper.writableDatabase 执行。Repository 在 Room 的 withTransaction 里调用 indexNote 时，
 * 索引和笔记本体落在同一个事务里，要么一起成功要么一起回滚，不会出现搜得到已删内容、
 * 或笔记存了却搜不到的半成品。代价是调用方要自己保证在合适的线程调用（保存和搜索都应在 IO 线程）。
 *
 * 软删除不用动索引：查询时 join 回 notes 表过滤 deletedAt，恢复后立刻能搜到。
 * 真删之后调 removeNote 或 pruneOrphans 把索引行清掉。
 */
class NoteFts(
    private val db: LiubaiDatabase,
) {
    private val sqlite get() = db.openHelper.writableDatabase

    /**
     * 增量更新一条笔记的索引：内容没变就不动，变了就删旧行插新行。
     * 标题和正文都空时不留索引行，空笔记本来也没什么可搜的。
     */
    suspend fun indexNote(note: NoteEntity) {
        val text = ftsText(note)
        val existing = mutableListOf<Pair<Long, String>>()
        sqlite
            .query(
                """
                SELECT f.rowid, f.text
                FROM note_fts_rowid AS r JOIN note_fts AS f ON f.rowid = r.fts_rowid
                WHERE r.note_id = ?
                """.trimIndent(),
                arrayOf(note.id),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    existing.add(cursor.getLong(0) to cursor.getString(1).orEmpty())
                }
            }
        if (existing.size == 1 && existing.single().second == text) return
        if (existing.isEmpty() && text.isBlank()) return
        deleteRows(note.id)
        if (text.isNotBlank()) {
            sqlite.execSQL("INSERT INTO note_fts(text, note_id) VALUES (?, ?)", arrayOf(text, note.id))
            sqlite.execSQL(
                "INSERT INTO note_fts_rowid(fts_rowid, note_id) VALUES (last_insert_rowid(), ?)",
                arrayOf(note.id),
            )
        }
    }

    /** 笔记真删后清掉它的索引行。 */
    suspend fun removeNote(noteId: String) {
        deleteRows(noteId)
    }

    /** 清掉笔记本体已经不存在的索引孤儿行，批量真删后调一次兜底。 */
    suspend fun pruneOrphans() {
        sqlite.execSQL(
            """
            DELETE FROM note_fts
            WHERE rowid IN (SELECT fts_rowid FROM note_fts_rowid WHERE note_id NOT IN (SELECT id FROM notes))
            """.trimIndent(),
        )
        sqlite.execSQL("DELETE FROM note_fts_rowid WHERE note_id NOT IN (SELECT id FROM notes)")
    }

    /**
     * 搜索。folderId 传 null 是全库，传具体 id 只搜该文件夹；已软删的笔记不出现。
     * 排序：置顶在前，再按 FTS5 相关度 rank，最后按修改时间。最多返回 50 条。
     */
    suspend fun search(
        query: String,
        folderId: String?,
    ): List<NoteEntity> {
        val matchQuery = FtsQuery.build(query) { segment -> simpleQuery(segment) } ?: return emptyList()
        val results = mutableListOf<NoteEntity>()
        sqlite
            .query(
                """
                SELECT note.id, note.folderId, note.title, note.bodyPlain, note.contentJson, note.preview,
                       note.createdAt, note.updatedAt, note.pinned, note.deletedAt
                FROM note_fts
                JOIN notes AS note ON note.id = note_fts.note_id
                WHERE note_fts.text MATCH ?
                  AND note.deletedAt IS NULL
                  AND (? IS NULL OR note.folderId = ?)
                ORDER BY note.pinned DESC, note_fts.rank, note.updatedAt DESC
                LIMIT 50
                """.trimIndent(),
                arrayOf(matchQuery, folderId, folderId),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    results.add(
                        NoteEntity(
                            id = cursor.getString(0),
                            folderId = cursor.getString(1),
                            title = cursor.getString(2).orEmpty(),
                            bodyPlain = cursor.getString(3).orEmpty(),
                            contentJson = cursor.getString(4).orEmpty(),
                            preview = cursor.getString(5).orEmpty(),
                            createdAt = cursor.getLong(6),
                            updatedAt = cursor.getLong(7),
                            pinned = cursor.getInt(8) != 0,
                            deletedAt = if (cursor.isNull(9)) null else cursor.getLong(9),
                        ),
                    )
                }
            }
        return results
    }

    private fun deleteRows(noteId: String) {
        sqlite.execSQL(
            "DELETE FROM note_fts WHERE rowid IN (SELECT fts_rowid FROM note_fts_rowid WHERE note_id = ?)",
            arrayOf(noteId),
        )
        sqlite.execSQL("DELETE FROM note_fts_rowid WHERE note_id = ?", arrayOf(noteId))
    }

    /** simple 扩展生成的查询，带拼音展开和前缀匹配。 */
    private fun simpleQuery(text: String): String =
        sqlite
            .query("SELECT simple_query(?)", arrayOf(text))
            .use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }

    /** 一条笔记的索引文本：标题 + 正文，截断到一万字符，落单的代理字符换掉。 */
    private fun ftsText(note: NoteEntity): String =
        listOf(note.title, note.bodyPlain)
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .take(MAX_INDEX_CHARS)
            .replaceLoneSurrogates()

    private companion object {
        const val MAX_INDEX_CHARS = 10_000
    }
}

/**
 * 把未配对的 UTF-16 代理字符替换成 U+FFFD。
 * SQLite 把 UTF-16 文本转 UTF-8 时不校验代理对：落单的代理会和紧跟的字符拼成一个
 * 补充平面字符，把那个字符吞掉，存进去的索引文本就和这里算出来的对不上，
 * 增量更新会误判内容变了。所以写索引前先替换掉。做法参考 rikkahub 的同名函数。
 */
private fun String.replaceLoneSurrogates(): String {
    var builder: StringBuilder? = null
    var i = 0
    while (i < length) {
        val c = this[i]
        if (c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) {
            builder?.append(c)?.append(this[i + 1])
            i += 2
            continue
        }
        if (c.isSurrogate()) {
            if (builder == null) builder = StringBuilder(length).append(this, 0, i)
            builder.append('\uFFFD')
        } else {
            builder?.append(c)
        }
        i++
    }
    return builder?.toString() ?: this
}
