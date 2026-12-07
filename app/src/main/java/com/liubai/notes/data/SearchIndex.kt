package com.liubai.notes.data

import android.icu.text.Transliterator
import java.text.Normalizer

/**
 * 搜索用的文本索引：原文 + 拼音全拼 + 拼音首字母，全部转小写，用空格和换行隔开。
 *
 * 拼音走系统自带的 ICU（`android.icu`），不引第三方库：许可证、体积、依赖准入都不用再过一遍。
 * 设备上万一拿不到 Han-Latin 转写器，就退回只搜原文，不会崩。
 *
 * 为什么不是 FTS5 + 分词器：《开发文档》原先定的是自建 SQLite AAR 带 simple 分词器，
 * 但安卓公共 API 注册不了自定义分词器，自建 AAR 要一整套 NDK 工具链和长期维护。
 * 笔记量级下「预拼好的索引文本 + 包含匹配」足够快，而且是同一行数据，不存在索引和正文对不上的问题。
 * 改方案的记录见《留白-设计决策记录》ADR-011。
 */
object SearchIndex {
    private val transliterator: Transliterator? by lazy {
        try {
            Transliterator.getInstance("Han-Latin")
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** 一条笔记的索引文本。 */
    fun of(
        title: String,
        body: String,
    ): String {
        val raw = (title + "\n" + body).lowercase()
        val spaced = pinyin(raw)
        if (spaced.isBlank()) return raw
        val full = StringBuilder()
        val initials = StringBuilder()
        var atWordStart = true
        spaced.forEach { c ->
            if (c.isLetter()) {
                full.append(c.lowercaseChar())
                if (atWordStart) initials.append(c.lowercaseChar())
                atWordStart = false
            } else if (c.isDigit()) {
                full.append(c)
                atWordStart = false
            } else {
                atWordStart = true
            }
        }
        return raw + "\n" + full + "\n" + initials
    }

    /** 查询串按空格切词，段间是「且」：每个词都要在索引里出现。 */
    fun matches(
        index: String,
        query: String,
    ): Boolean {
        val tokens = query.trim().lowercase().split(' ', '\t', '\n').filter { it.isNotEmpty() }
        return tokens.all { index.contains(it) }
    }

    /** 转成不带声调的拼音，音节之间保留空格，方便后面取首字母。 */
    private fun pinyin(text: String): String {
        val t = transliterator ?: return ""
        return try {
            val marked = t.transliterate(text)
            Normalizer.normalize(marked, Normalizer.Form.NFD).filter { it.code !in 0x0300..0x036F }
        } catch (_: Exception) {
            ""
        }
    }
}

/**
 * 索引按笔记缓存：修改时间没变就不重算，搜过一次之后每个字只转一次拼音。
 * 放在界面层用 `remember` 持有，不落库——正文改了 updatedAt 就会变，缓存自然失效。
 */
class SearchCache {
    private val entries = mutableMapOf<String, Pair<Long, String>>()

    fun indexOf(note: NoteEntity): String {
        val hit = entries[note.id]
        if (hit != null && hit.first == note.updatedAt) return hit.second
        val built = SearchIndex.of(note.title, note.bodyPlain)
        entries[note.id] = note.updatedAt to built
        return built
    }

    fun matches(
        note: NoteEntity,
        query: String,
    ): Boolean = SearchIndex.matches(indexOf(note), query)
}
