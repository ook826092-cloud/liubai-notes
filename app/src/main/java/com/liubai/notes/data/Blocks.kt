package com.liubai.notes.data

import java.util.UUID

/**
 * 正文块的类型。0.2 的六种是纯文字块；0.3 加两种附件块。
 * 字符级样式（粗体 / 斜体 / 下划线）还在后面。
 */
enum class BlockType(
    val key: String,
) {
    BODY("body"),
    HEADING("h1"),
    SUBHEADING("h2"),
    BULLET("ul"),
    NUMBER("ol"),
    CHECK("check"),
    IMAGE("image"),
    FILE("file"),
    ;

    companion object {
        fun fromKey(key: String?): BlockType = entries.firstOrNull { it.key == key } ?: BODY
    }
}

/**
 * 一个正文块：一行文字 + 类型 + 勾选状态 + 缩进。
 * id 只活在内存里，用来当 Compose 的 key，不落库。
 */
data class Block(
    val id: String = UUID.randomUUID().toString(),
    val type: BlockType = BlockType.BODY,
    val text: String = "",
    val checked: Boolean = false,
    val indent: Int = 0,
    /** 附件块挂的附件 id（对应 attachments 表）；文字块为 null。 */
    val attachmentId: String? = null,
) {
    companion object {
        /** 缩进最多三级，再深在手机上没法看。 */
        const val MAX_INDENT = 3
    }
}

/**
 * 块列表和 `contentJson` 之间的转换。
 *
 * 手写而不是引 JSON 库：这个结构固定、字段就四个，自己转没有第二套依赖，
 * 而且解析失败能回落成纯文本——一条脏数据不该让整篇笔记打不开。
 */
object BlockCodec {
    private const val VERSION = 1

    fun encode(blocks: List<Block>): String {
        val sb = StringBuilder()
        sb.append("{\"v\":").append(VERSION).append(",\"blocks\":[")
        blocks.forEachIndexed { index, block ->
            if (index > 0) sb.append(',')
            sb.append("{\"t\":\"").append(escape(block.type.key))
            sb.append("\",\"x\":\"").append(escape(block.text))
            sb.append("\",\"c\":").append(block.checked)
            sb.append(",\"i\":").append(block.indent.coerceIn(0, Block.MAX_INDENT))
            block.attachmentId?.let { sb.append(",\"a\":\"").append(escape(it)).append('"') }
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    /** 解析不出来就返回 null，调用方回落成 bodyPlain 拆出来的正文块。 */
    fun decode(json: String): List<Block>? {
        if (json.isBlank()) return null
        return try {
            val keyIndex = json.indexOf("\"blocks\"")
            if (keyIndex < 0) return null
            val arrayStart = json.indexOf('[', keyIndex)
            val arrayEnd = json.lastIndexOf(']')
            if (arrayStart < 0 || arrayEnd <= arrayStart) return null
            val blocks = splitObjects(json.substring(arrayStart + 1, arrayEnd)).mapNotNull { parseBlock(it) }
            if (blocks.isEmpty()) null else blocks
        } catch (_: Exception) {
            null
        }
    }

    /** 纯文本形态：块文字用换行连起来。搜索、预览、排序都吃这个。 */
    fun plainText(blocks: List<Block>): String = blocks.joinToString("\n") { it.text }

    /** 0.1 的老笔记只有 bodyPlain：按行拆成正文块。空的也要留一块，不然编辑页没有能打字的地方。 */
    fun fromPlainText(text: String): List<Block> {
        if (text.isEmpty()) return listOf(Block())
        return text.split('\n').map { Block(text = it) }
    }

    /** 编号列表的序号：往前数同缩进的连续编号块。 */
    fun numberAt(
        blocks: List<Block>,
        index: Int,
    ): Int {
        val target = blocks.getOrNull(index) ?: return 0
        if (target.type != BlockType.NUMBER) return 0
        var count = 1
        var cursor = index - 1
        while (cursor >= 0 && blocks[cursor].type == BlockType.NUMBER && blocks[cursor].indent == target.indent) {
            count++
            cursor--
        }
        return count
    }

    private fun escape(text: String): String {
        val sb = StringBuilder()
        text.forEach { c ->
            when (c) {
                '"' -> {
                    sb.append("\\\"")
                }

                '\\' -> {
                    sb.append("\\\\")
                }

                '\n' -> {
                    sb.append("\\n")
                }

                '\r' -> {
                    sb.append("\\r")
                }

                '\t' -> {
                    sb.append("\\t")
                }

                else -> {
                    if (c < ' ') {
                        sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(c)
                    }
                }
            }
        }
        return sb.toString()
    }

    /** 把数组里的对象一个个切出来，字符串里的花括号不算数。 */
    private fun splitObjects(src: String): List<String> {
        val out = mutableListOf<String>()
        var index = src.indexOf('{')
        while (index >= 0) {
            val end = objectEnd(src, index)
            if (end < 0) break
            out.add(src.substring(index, end + 1))
            index = src.indexOf('{', end + 1)
        }
        return out
    }

    /** 从 start（一个 `{`）找到和它配对的 `}``，字符串里的花括号不算数；找不到返回 -1。 */
    private fun objectEnd(
        src: String,
        start: Int,
    ): Int {
        var depth = 0
        var inString = false
        var escaped = false
        var cursor = start
        while (cursor < src.length) {
            val c = src[cursor]
            when {
                escaped -> {
                    escaped = false
                }

                inString && c == '\\' -> {
                    escaped = true
                }

                c == '"' -> {
                    inString = !inString
                }

                inString -> {
                    Unit
                }

                c == '{' -> {
                    depth++
                }

                c == '}' -> {
                    depth--
                    if (depth == 0) return cursor
                }
            }
            cursor++
        }
        return -1
    }

    private fun parseBlock(obj: String): Block? {
        var type = BlockType.BODY
        var text = ""
        var checked = false
        var indent = 0
        var attachmentId: String? = null
        var index = 0
        while (index < obj.length) {
            val c = obj[index]
            if (c == '{' || c == ',' || c == '}' || c.isWhitespace()) {
                index++
                continue
            }
            if (c != '"') return null
            val key = readString(obj, index) ?: return null
            index = key.second
            while (index < obj.length && (obj[index] == ':' || obj[index].isWhitespace())) index++
            if (index >= obj.length) return null
            if (obj[index] == '"') {
                val value = readString(obj, index) ?: return null
                index = value.second
                when (key.first) {
                    "t" -> type = BlockType.fromKey(value.first)
                    "x" -> text = value.first
                    "a" -> attachmentId = value.first
                }
            } else {
                val start = index
                while (index < obj.length && obj[index] != ',' && obj[index] != '}') index++
                val literal = obj.substring(start, index).trim()
                when (key.first) {
                    "c" -> checked = literal == "true"
                    "i" -> indent = literal.toIntOrNull() ?: 0
                }
            }
        }
        return Block(
            type = type,
            text = text,
            checked = checked,
            indent = indent.coerceIn(0, Block.MAX_INDENT),
            attachmentId = attachmentId,
        )
    }

    /** 从 src[start]（必须是引号）读一个 JSON 字符串，返回解码后的内容和下一个位置。 */
    private fun readString(
        src: String,
        start: Int,
    ): Pair<String, Int>? {
        if (start >= src.length || src[start] != '"') return null
        val sb = StringBuilder()
        var index = start + 1
        while (index < src.length) {
            val c = src[index]
            when {
                c == '\\' -> {
                    index++
                    if (index >= src.length) return null
                    when (val escaped = src[index]) {
                        'n' -> {
                            sb.append('\n')
                        }

                        'r' -> {
                            sb.append('\r')
                        }

                        't' -> {
                            sb.append('\t')
                        }

                        'b' -> {
                            sb.append('\b')
                        }

                        'f' -> {
                            sb.append('\u000C')
                        }

                        'u' -> {
                            if (index + 4 >= src.length) return null
                            val code = src.substring(index + 1, index + 5).toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            index += 4
                        }

                        else -> {
                            sb.append(escaped)
                        }
                    }
                }

                c == '"' -> {
                    return sb.toString() to (index + 1)
                }

                else -> {
                    sb.append(c)
                }
            }
            index++
        }
        return null
    }
}
