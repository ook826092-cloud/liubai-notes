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
}
