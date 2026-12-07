package com.liubai.notes

import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockType
import com.liubai.notes.data.MarkdownCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 导入导出都要过这一层：md 进块、块出 md，认不出来的行不能丢字。 */
class MarkdownTest {
    @Test
    fun decodes_block_level_syntax() {
        val blocks =
            MarkdownCodec.decode(
                """
                # 大标题
                ## 小标题
                正文一行
                - 项目符号
                  - 二级项目
                1. 编号一
                2. 编号二
                - [ ] 没做
                - [x] 做了
                """.trimIndent(),
            )

        assertEquals(BlockType.HEADING, blocks[0].type)
        assertEquals("大标题", blocks[0].text)
        assertEquals(BlockType.SUBHEADING, blocks[1].type)
        assertEquals(BlockType.BODY, blocks[2].type)
        assertEquals(BlockType.BULLET, blocks[3].type)
        assertEquals(0, blocks[3].indent)
        assertEquals(1, blocks[4].indent)
        assertEquals(BlockType.NUMBER, blocks[5].type)
        assertEquals(BlockType.CHECK, blocks[7].type)
        assertEquals(false, blocks[7].checked)
        assertEquals(true, blocks[8].checked)
    }

    @Test
    fun unknown_lines_become_body_verbatim() {
        val blocks = MarkdownCodec.decode("**粗体**和> 引用还有|表格|")

        assertEquals(1, blocks.size)
        assertEquals(BlockType.BODY, blocks[0].type)
        // 字符级样式这版不认，但一个字都不能丢
        assertEquals("**粗体**和> 引用还有|表格|", blocks[0].text)
    }

    @Test
    fun encodes_blocks_back_to_markdown() {
        val blocks =
            listOf(
                Block(type = BlockType.HEADING, text = "标题"),
                Block(type = BlockType.BULLET, text = "项目", indent = 1),
                Block(type = BlockType.NUMBER, text = "一"),
                Block(type = BlockType.NUMBER, text = "二"),
                Block(type = BlockType.CHECK, text = "做了", checked = true),
                Block(text = "正文"),
            )

        val md = MarkdownCodec.encode(blocks)

        assertEquals("# 标题\n  - 项目\n1. 一\n2. 二\n- [x] 做了\n正文", md)
    }

    @Test
    fun markdown_round_trip_is_stable() {
        val source = "# 标题\n- 项目\n1. 编号\n- [x] 做了\n正文"

        val once = MarkdownCodec.encode(MarkdownCodec.decode(source))
        val twice = MarkdownCodec.encode(MarkdownCodec.decode(once))

        assertEquals(source, once)
        assertEquals(once, twice)
    }

    @Test
    fun attachment_blocks_use_internal_scheme() {
        val blocks =
            listOf(
                Block(type = BlockType.IMAGE, text = "照片.jpg", attachmentId = "att-1"),
                Block(type = BlockType.FILE, text = "合同.pdf", attachmentId = "att-2"),
            )

        val md = MarkdownCodec.encode(blocks)
        val decoded = MarkdownCodec.decode(md)

        assertEquals("![照片.jpg](liubai://attachment/att-1)", md.lines()[0])
        assertEquals(BlockType.IMAGE, decoded[0].type)
        assertEquals("att-1", decoded[0].attachmentId)
        assertEquals(BlockType.FILE, decoded[1].type)
        assertEquals("att-2", decoded[1].attachmentId)
    }

    @Test
    fun external_links_stay_links_without_attachment_id() {
        val decoded = MarkdownCodec.decode("[苹果](https://apple.com)")

        assertEquals(BlockType.FILE, decoded[0].type)
        assertEquals("苹果", decoded[0].text)
        assertNull(decoded[0].attachmentId)
    }

    @Test
    fun guess_title_prefers_first_h1_then_first_line_then_fallback() {
        assertEquals("真标题", MarkdownCodec.guessTitle("前言\n# 真标题\n正文", "文件名"))
        assertEquals("前言", MarkdownCodec.guessTitle("前言\n## 小标题", "文件名"))
        assertEquals("文件名", MarkdownCodec.guessTitle("", "文件名"))
        assertEquals("文件名", MarkdownCodec.guessTitle("   \n  \n", "文件名"))
    }

    @Test
    fun empty_text_still_gives_one_editable_block() {
        val blocks = MarkdownCodec.decode("")

        assertEquals(1, blocks.size)
        assertEquals(BlockType.BODY, blocks[0].type)
        assertTrue(blocks[0].text.isEmpty())
    }
}
