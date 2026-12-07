package com.liubai.notes

import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockCodec
import com.liubai.notes.data.BlockType
import com.liubai.notes.data.MarkdownCodec
import com.liubai.notes.data.SpanMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocksMarkdownTest {
    @Test
    fun codec_round_trip_keeps_spans_and_attachment() {
        val blocks =
            listOf(
                Block(type = BlockType.BODY, text = "粗体字", spans = listOf(SpanMark(0, 2, bold = true))),
                Block(type = BlockType.IMAGE, text = "图", attachmentId = "a1"),
                Block(type = BlockType.CHECKLIST, text = "做完", checked = true, indent = 1),
            )
        val decoded = BlockCodec.decode(BlockCodec.encode(blocks))
        assertEquals(blocks.map { it.type }, decoded?.map { it.type })
        assertEquals(
            true,
            decoded
                ?.first()
                ?.spans
                ?.first()
                ?.bold,
        )
        assertEquals("a1", decoded?.get(1)?.attachmentId)
    }

    @Test
    fun codec_rejects_broken_json_instead_of_dropping_blocks() {
        assertNull(BlockCodec.decode("{\"v\":1,\"blocks\":[{\"type\":\"BODY\""))
        assertNull(BlockCodec.decode("{\"v\":99,\"blocks\":[]}"))
        assertNull(BlockCodec.decode("not json"))
    }

    @Test
    fun plain_text_excludes_attachment_blocks() {
        val blocks =
            listOf(
                Block(type = BlockType.BODY, text = "正文"),
                Block(type = BlockType.IMAGE, text = "https://example.com/a.png", attachmentId = "a1"),
            )
        assertEquals("正文", BlockCodec.plainText(blocks))
    }

    @Test
    fun markdown_import_keeps_external_link_and_image_urls() {
        val parsed =
            MarkdownCodec.fromMarkdown(
                "# 标题\n\n[链接](https://example.com/x)\n\n![图](https://example.com/a.png)\n",
            )
        assertEquals("标题", parsed.title)
        val text = parsed.blocks.joinToString("\n") { it.text }
        assertTrue(text.contains("https://example.com/x"))
        assertTrue(text.contains("https://example.com/a.png"))
    }

    @Test
    fun markdown_round_trip_does_not_stack_title() {
        val once = MarkdownCodec.fromMarkdown("# 标题\n\n正文\n")
        val exported = MarkdownCodec.toMarkdown(once.title, once.blocks)
        val twice = MarkdownCodec.fromMarkdown(exported)
        assertEquals("标题", twice.title)
        assertEquals(once.blocks.map { it.text }, twice.blocks.map { it.text })
    }

    @Test
    fun markdown_inline_styles_round_trip() {
        val parsed = MarkdownCodec.fromMarkdown("这是**粗**和~~删~~\n")
        val span = parsed.blocks.first().spans
        assertTrue(span.any { it.bold })
        assertTrue(span.any { it.strike })
        val exported = MarkdownCodec.toMarkdown("", parsed.blocks)
        assertTrue(exported.contains("**粗**"))
        assertTrue(exported.contains("~~删~~"))
    }

    @Test
    fun markdown_round_trip_keeps_empty_blocks_and_spaces() {
        val blocks =
            listOf(
                Block(type = BlockType.HEADING, text = ""),
                Block(type = BlockType.BULLET, text = ""),
                Block(type = BlockType.NUMBERED, text = ""),
                Block(type = BlockType.BODY, text = "尾巴空格  "),
                Block(type = BlockType.BODY, text = ""),
            )
        val parsed = MarkdownCodec.fromMarkdown(MarkdownCodec.toMarkdown("标题", blocks))
        assertEquals(blocks.map { it.type }, parsed.blocks.map { it.type })
        assertEquals(blocks.map { it.text }, parsed.blocks.map { it.text })
    }

    @Test
    fun markdown_monospace_fence_and_unclosed_fence() {
        val mono = listOf(Block(type = BlockType.MONOSPACE, text = "```"))
        val parsed = MarkdownCodec.fromMarkdown(MarkdownCodec.toMarkdown("", mono))
        assertEquals(BlockType.MONOSPACE, parsed.blocks.first().type)
        assertEquals("```", parsed.blocks.first().text)
        val unclosed = MarkdownCodec.fromMarkdown("```\n# 标题\n- x")
        assertEquals(listOf("```", "# 标题", "- x"), unclosed.blocks.map { it.text })
        assertTrue(unclosed.blocks.all { it.type == BlockType.BODY })
    }

    @Test
    fun markdown_body_image_line_round_trip() {
        val blocks = listOf(Block(type = BlockType.BODY, text = "![图](https://e.com/a.png)"))
        val parsed = MarkdownCodec.fromMarkdown(MarkdownCodec.toMarkdown("", blocks))
        assertEquals("![图](https://e.com/a.png)", parsed.blocks.first().text)
    }
}
