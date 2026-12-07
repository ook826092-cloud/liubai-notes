package com.liubai.notes

import com.liubai.notes.data.Block
import com.liubai.notes.data.BlockCodec
import com.liubai.notes.data.BlockType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正文块是 0.2 的地基：存进 `contentJson` 再读出来必须一模一样，
 * 读坏了要能退回纯文本，一条脏数据不该让整篇笔记打不开。
 */
class BlocksTest {
    @Test
    fun blocks_round_trip() {
        val source =
            listOf(
                Block(type = BlockType.HEADING, text = "标题"),
                Block(type = BlockType.SUBHEADING, text = "小标题"),
                Block(type = BlockType.BULLET, text = "项目符号", indent = 1),
                Block(type = BlockType.NUMBER, text = "编号"),
                Block(type = BlockType.CHECK, text = "核对清单", checked = true),
                Block(type = BlockType.BODY, text = "正文"),
            )

        val decoded = BlockCodec.decode(BlockCodec.encode(source))

        assertEquals(source.size, decoded?.size)
        source.forEachIndexed { index, block ->
            val back = decoded!!.getOrNull(index)
            assertEquals(block.type, back?.type)
            assertEquals(block.text, back?.text)
            assertEquals(block.checked, back?.checked)
            assertEquals(block.indent, back?.indent)
        }
    }

    @Test
    fun special_characters_survive() {
        val source =
            listOf(
                Block(text = "他说：\"你好\""),
                Block(text = "C:\\Users\\念安"),
                Block(text = "第一行\n第二行\t后面"),
            )

        val decoded = BlockCodec.decode(BlockCodec.encode(source))

        assertEquals(3, decoded?.size)
        assertEquals("他说：\"你好\"", decoded?.get(0)?.text)
        assertEquals("C:\\Users\\念安", decoded?.get(1)?.text)
        assertEquals("第一行\n第二行\t后面", decoded?.get(2)?.text)
    }

    @Test
    fun broken_json_returns_null() {
        assertNull(BlockCodec.decode(""))
        assertNull(BlockCodec.decode("   "))
        assertNull(BlockCodec.decode("{\"v\":1}"))
        assertNull(BlockCodec.decode("这不是 JSON"))
        // 数组在但一个块都解析不出来，也算坏数据
        assertNull(BlockCodec.decode("{\"v\":1,\"blocks\":[]}"))
    }

    @Test
    fun unknown_type_falls_back_to_body() {
        val decoded = BlockCodec.decode("{\"v\":1,\"blocks\":[{\"t\":\"quote\",\"x\":\"引用\"}]}")

        assertEquals(1, decoded?.size)
        assertEquals(BlockType.BODY, decoded?.get(0)?.type)
        assertEquals("引用", decoded?.get(0)?.text)
    }

    @Test
    fun indent_is_clamped() {
        val source = listOf(Block(type = BlockType.BULLET, text = "深", indent = 9))

        val decoded = BlockCodec.decode(BlockCodec.encode(source))

        assertEquals(Block.MAX_INDENT, decoded?.get(0)?.indent)
    }

    @Test
    fun plain_text_joins_with_newline() {
        val blocks =
            listOf(
                Block(type = BlockType.HEADING, text = "周会"),
                Block(type = BlockType.BULLET, text = "同步进度"),
                Block(text = ""),
                Block(text = "下周三再对一次"),
            )

        assertEquals("周会\n同步进度\n\n下周三再对一次", BlockCodec.plainText(blocks))
    }

    @Test
    fun plain_text_splits_into_body_blocks() {
        val empty = BlockCodec.fromPlainText("")
        assertEquals(1, empty.size)
        assertEquals("", empty[0].text)
        assertEquals(BlockType.BODY, empty[0].type)

        val two = BlockCodec.fromPlainText("第一行\n第二行")
        assertEquals(2, two.size)
        assertEquals("第一行", two[0].text)
        assertEquals("第二行", two[1].text)
    }

    @Test
    fun numbering_counts_by_indent() {
        val blocks =
            listOf(
                Block(type = BlockType.NUMBER, text = "一"),
                Block(type = BlockType.NUMBER, text = "二"),
                Block(type = BlockType.NUMBER, text = "三", indent = 1),
                Block(type = BlockType.NUMBER, text = "四", indent = 1),
                Block(type = BlockType.BODY, text = "断开"),
                Block(type = BlockType.NUMBER, text = "重新开始"),
            )

        assertEquals(1, BlockCodec.numberAt(blocks, 0))
        assertEquals(2, BlockCodec.numberAt(blocks, 1))
        // 缩进变了，重新从 1 数
        assertEquals(1, BlockCodec.numberAt(blocks, 2))
        assertEquals(2, BlockCodec.numberAt(blocks, 3))
        // 中间插了正文，编号重新开始
        assertEquals(1, BlockCodec.numberAt(blocks, 5))
        // 不是编号块就没有序号
        assertEquals(0, BlockCodec.numberAt(blocks, 4))
        // 越界也不炸
        assertEquals(0, BlockCodec.numberAt(blocks, 99))
    }

    @Test
    fun attachment_blocks_round_trip() {
        val source =
            listOf(
                Block(type = BlockType.IMAGE, text = "照片.jpg", attachmentId = "att-1"),
                Block(type = BlockType.FILE, text = "合同.pdf", attachmentId = "att-2"),
                Block(text = "正文"),
            )

        val decoded = BlockCodec.decode(BlockCodec.encode(source))

        assertEquals(BlockType.IMAGE, decoded?.get(0)?.type)
        assertEquals("att-1", decoded?.get(0)?.attachmentId)
        assertEquals(BlockType.FILE, decoded?.get(1)?.type)
        assertEquals("att-2", decoded?.get(1)?.attachmentId)
        // 文字块不带附件
        assertNull(decoded?.get(2)?.attachmentId)
    }

    @Test
    fun old_json_without_attachment_id_still_parses() {
        // 0.2 存的 JSON 没有 a 字段，升级上来必须照读不误
        val decoded = BlockCodec.decode("""{"v":1,"blocks":[{"t":"h1","x":"标题","c":false,"i":0}]}""")

        assertEquals(1, decoded?.size)
        assertEquals(BlockType.HEADING, decoded?.get(0)?.type)
        assertEquals("标题", decoded?.get(0)?.text)
        assertNull(decoded?.get(0)?.attachmentId)
    }

    @Test
    fun checked_state_survives() {
        val source =
            listOf(
                Block(type = BlockType.CHECK, text = "买牛奶", checked = true),
                Block(type = BlockType.CHECK, text = "取快递", checked = false),
            )

        val decoded = BlockCodec.decode(BlockCodec.encode(source))

        assertTrue(decoded?.get(0)?.checked == true)
        assertFalse(decoded?.get(1)?.checked == true)
    }
}
