package com.liubai.notes

import com.liubai.notes.data.buildFtsMatchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 搜索表达式的拼法（做法抄 rikkahub）：英文数字交给 simple 扩展，中文按单字用 NEAR 收紧，
 * 段与段之间 AND。这层是纯字符串拼接，不碰数据库，所以能直接跑单测；
 * 真正查 FTS5 的那部分要 native 扩展，只能上真机或模拟器验证。
 */
class FtsQueryTest {
    private fun build(keyword: String) = buildFtsMatchQuery(keyword) { "<$it>" }

    @Test
    fun chinese_run_requires_characters_to_be_near_each_other() {
        assertEquals("NEAR(\"你\" \"好\" \"世\" \"界\", 4)", build("你好世界"))
        assertEquals("\"好\"", build("好"))
    }

    @Test
    fun ascii_runs_go_to_simple_query_and_segments_join_with_and() {
        assertEquals("<GPT4> AND NEAR(\"模\" \"型\", 2)", build("GPT4模型"))
        assertEquals("NEAR(\"周\" \"杰\" \"伦\", 3) AND <jay>", build("周杰伦 jay"))
    }

    @Test
    fun quotes_are_escaped_and_surrogate_pairs_stay_whole() {
        assertEquals("NEAR(\"引\" \"\"\"\", 2)", build("引\""))
        assertEquals("NEAR(\"😀\" \"好\", 2)", build("😀好"))
    }

    @Test
    fun blank_keywords_return_null() {
        assertNull(build("   "))
        assertNull(buildFtsMatchQuery("abc") { "" })
    }
}
