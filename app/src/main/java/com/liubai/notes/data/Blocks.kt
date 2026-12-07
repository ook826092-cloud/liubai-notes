package com.liubai.notes.data

import java.util.UUID

/**
 * 正文块的类型。HEADING / SUBHEADING / SUBTITLE 是三级标题样式，
 * MONOSPACE 是等宽块，BULLET / NUMBERED / CHECKLIST 是三种列表，
 * IMAGE / FILE 是附件块（text 存附件名，attachmentId 挂附件行）。
 */
enum class BlockType {
    BODY,
    HEADING,
    SUBHEADING,
    SUBTITLE,
    MONOSPACE,
    BULLET,
    NUMBERED,
    CHECKLIST,
    IMAGE,
    FILE,
}

/**
 * 字符级样式区间，[start, end) 是 text 里的下标（UTF-16 单位，和编辑器选区一致）。
 * 一个区间可以叠多种样式；不同区间允许重叠。
 */
data class SpanMark(
    val start: Int,
    val end: Int,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
)

/** 一行正文：类型 + 文字 + 勾选状态 + 缩进 + 附件引用 + 字符级样式。 */
data class Block(
    val id: String = UUID.randomUUID().toString(),
    val type: BlockType = BlockType.BODY,
    val text: String = "",
    val checked: Boolean = false,
    val indent: Int = 0,
    val attachmentId: String? = null,
    val spans: List<SpanMark> = emptyList(),
) {
    companion object {
        /** 缩进最多五级，再深在手机上没法看，Markdown 导入也按这个上限收。 */
        const val MAX_INDENT = 5
    }
}

/**
 * 块列表和 contentJson 之间的转换，格式固定为
 * {"v":1,"blocks":[{"id","type","text","checked","indent","attachmentId","spans":[...]}]}。
 *
 * 手写编解码而不引 JSON 库：结构固定、字段就这几个，不值得多一套依赖。
 * 解码严格把关：版本号不对、任一块字段缺失或类型不对、块类型不认识，一律返回 null，
 * 绝不静默丢块——旧版丢块后用户再保存一次，丢掉的内容就永久固化了。
 * 调用方拿到 null 应回落 bodyPlain 并提示，而不是把残缺结果写回去。
 * 唯一的宽容是 spans：单个样式区间不合法只丢样式不丢块，因为文字本身还在。
 * 旧格式没有 spans 字段，兼容读成空列表。
 */
object BlockCodec {
    private const val VERSION = 1

    fun encode(blocks: List<Block>): String {
        val sb = StringBuilder()
        sb.append("{\"v\":").append(VERSION).append(",\"blocks\":[")
        blocks.forEachIndexed { index, block ->
            if (index > 0) sb.append(',')
            sb.append("{\"id\":").append(quoted(block.id))
            sb.append(",\"type\":").append(quoted(block.type.name))
            sb.append(",\"text\":").append(quoted(block.text))
            sb.append(",\"checked\":").append(block.checked)
            sb.append(",\"indent\":").append(block.indent.coerceIn(0, Block.MAX_INDENT))
            sb.append(",\"attachmentId\":")
            if (block.attachmentId == null) sb.append("null") else sb.append(quoted(block.attachmentId))
            sb.append(",\"spans\":[")
            validSpans(block).forEachIndexed { spanIndex, span ->
                if (spanIndex > 0) sb.append(',')
                sb.append("{\"start\":").append(span.start)
                sb.append(",\"end\":").append(span.end)
                sb.append(",\"bold\":").append(span.bold)
                sb.append(",\"italic\":").append(span.italic)
                sb.append(",\"underline\":").append(span.underline)
                sb.append(",\"strike\":").append(span.strike)
                sb.append('}')
            }
            sb.append("]}")
        }
        sb.append("]}")
        return sb.toString()
    }

    /** 解析不出来、版本高于当前、任一块损坏都返回 null；空 blocks 数组是合法的，返回空列表。 */
    fun decode(json: String): List<Block>? {
        if (json.isBlank()) return null
        val root = JsonParser(json).parse() as? Map<*, *> ?: return null
        if (root.keys.any { it != "v" && it != "blocks" }) return null
        val version = root["v"] as? Long ?: return null
        if (version != VERSION.toLong()) return null
        val rawBlocks = root["blocks"] as? List<*> ?: return null
        val blocks = ArrayList<Block>(rawBlocks.size)
        for (raw in rawBlocks) {
            blocks.add(parseBlock(raw) ?: return null)
        }
        return blocks
    }

    /** 纯文本形态：文字块用换行连起来。附件块不进正文，免得附件名和地址污染预览与搜索。 */
    fun plainText(blocks: List<Block>): String =
        blocks
            .filter { it.type != BlockType.IMAGE && it.type != BlockType.FILE }
            .joinToString("\n") { it.text }

    /** 列表页的一行预览：文字块的非空行拼成一句，截断到 160 字，附件块不参与。 */
    fun previewOf(blocks: List<Block>): String =
        plainText(blocks)
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .take(160)

    private fun parseBlock(raw: Any?): Block? {
        val obj = raw as? Map<*, *> ?: return null
        // 新字段名之外也认旧版的短字段名（t/x/c/i/a），老数据迁过来不用先转换一遍。
        val known = setOf("id", "type", "text", "checked", "indent", "attachmentId", "spans", "t", "x", "c", "i", "a")
        if (obj.keys.any { it !in known }) return null
        val typeName = (obj["type"] ?: obj["t"]) as? String ?: return null
        val type = typeOf(typeName) ?: return null
        val text = (obj["text"] ?: obj["x"]) as? String ?: return null
        val id =
            when (val rawId = obj["id"]) {
                null -> UUID.randomUUID().toString()
                is String -> rawId.ifBlank { return null }
                else -> return null
            }
        val checked =
            when (val rawChecked = obj["checked"] ?: obj["c"]) {
                null -> false
                is Boolean -> rawChecked
                else -> return null
            }
        val indent =
            when (val rawIndent = obj["indent"] ?: obj["i"]) {
                null -> 0
                is Long -> rawIndent.coerceIn(0L, Block.MAX_INDENT.toLong()).toInt()
                else -> return null
            }
        val attachmentId =
            when (val rawAttachment = if ("attachmentId" in obj) obj["attachmentId"] else obj["a"]) {
                null -> null
                is String -> rawAttachment
                else -> return null
            }
        return Block(
            id = id,
            type = type,
            text = text,
            checked = checked,
            indent = indent,
            attachmentId = attachmentId,
            spans = parseSpans(obj["spans"], text.length),
        )
    }

    private fun typeOf(name: String): BlockType? =
        when (name) {
            "body" -> BlockType.BODY
            "h1" -> BlockType.HEADING
            "h2" -> BlockType.SUBHEADING
            "ul" -> BlockType.BULLET
            "ol", "number" -> BlockType.NUMBERED
            "check" -> BlockType.CHECKLIST
            "image" -> BlockType.IMAGE
            "file" -> BlockType.FILE
            else -> BlockType.entries.firstOrNull { it.name == name }
        }

    /**
     * spans 宽容处理：字段缺失（旧格式）读成空；单个区间范围不合法或字段类型不对，
     * 只丢这个区间，块和文字保留。样式丢了可以重加，文字丢了找不回来。
     */
    @Suppress("LoopWithTooManyJumpStatements")
    private fun parseSpans(
        raw: Any?,
        textLength: Int,
    ): List<SpanMark> {
        val list = raw as? List<*> ?: return emptyList()
        val spans = mutableListOf<SpanMark>()
        for (item in list) {
            val obj = item as? Map<*, *> ?: continue
            val start = obj["start"] as? Long ?: continue
            val end = obj["end"] as? Long ?: continue
            if (start < 0 || end <= start || end > textLength) continue
            val bold = obj["bold"] as? Boolean ?: false
            val italic = obj["italic"] as? Boolean ?: false
            val underline = obj["underline"] as? Boolean ?: false
            val strike = obj["strike"] as? Boolean ?: false
            if (!bold && !italic && !underline && !strike) continue
            spans.add(SpanMark(start.toInt(), end.toInt(), bold, italic, underline, strike))
        }
        return spans.sortedWith(compareBy({ it.start }, { it.end }))
    }

    /** 写盘前把不合法的区间滤掉并排序，保证存进去的和读回来的是一回事。 */
    private fun validSpans(block: Block): List<SpanMark> =
        block.spans
            .filter {
                it.start >= 0 && it.end > it.start && it.end <= block.text.length &&
                    (it.bold || it.italic || it.underline || it.strike)
            }.sortedWith(compareBy({ it.start }, { it.end }))

    private fun quoted(text: String): String {
        val sb = StringBuilder(text.length + 2)
        sb.append('"')
        for (c in text) {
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

                '\b' -> {
                    sb.append("\\b")
                }

                '\u000C' -> {
                    sb.append("\\f")
                }

                else -> {
                    // 控制字符和代理字符一律 \u 转义：落单代理原样进 SQLite 会和下一个字符拼坏，
                    // 转义后我们自己的解析器能原样读回来。
                    if (c < ' ' || c.isSurrogate()) {
                        sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(c)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}

/**
 * 只够读 BlockCodec 格式的严格 JSON 解析器：重复键、尾随内容、字符串里裸控制字符、
 * 非法转义都判失败。数字只认整数（Long），带小数点或指数的读成 Double，
 * 上层字段校验会因为类型不对而拒绝。嵌套深度设上限，防恶意输入把栈撑爆。
 */
private class JsonParser(
    private val src: String,
) {
    private var pos = 0

    fun parse(): Any? {
        val value = value(0) ?: return null
        skipWhitespace()
        return if (pos == src.length) value else null
    }

    private fun value(depth: Int): Any? {
        if (depth > MAX_DEPTH) return null
        skipWhitespace()
        if (pos >= src.length) return null
        return when (src[pos]) {
            '{' -> obj(depth)
            '[' -> array(depth)
            '"' -> string()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", NULL)
            else -> number()
        }
    }

    private fun obj(depth: Int): Map<String, Any?>? {
        pos++
        val out = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (consume('}')) return out
        while (true) {
            skipWhitespace()
            val key = string() ?: return null
            skipWhitespace()
            if (!consume(':')) return null
            val item = value(depth + 1) ?: return null
            if (out.containsKey(key)) return null
            out[key] = if (item === NULL) null else item
            skipWhitespace()
            if (consume('}')) return out
            if (!consume(',')) return null
        }
    }

    private fun array(depth: Int): List<Any?>? {
        pos++
        val out = mutableListOf<Any?>()
        skipWhitespace()
        if (consume(']')) return out
        while (true) {
            val item = value(depth + 1) ?: return null
            out.add(if (item === NULL) null else item)
            skipWhitespace()
            if (consume(']')) return out
            if (!consume(',')) return null
        }
    }

    private fun string(): String? {
        if (pos >= src.length || src[pos] != '"') return null
        pos++
        val sb = StringBuilder()
        while (pos < src.length) {
            val c = src[pos++]
            when {
                c == '"' -> {
                    return sb.toString()
                }

                c == '\\' -> {
                    if (pos >= src.length) return null
                    when (src[pos++]) {
                        '"' -> {
                            sb.append('"')
                        }

                        '\\' -> {
                            sb.append('\\')
                        }

                        '/' -> {
                            sb.append('/')
                        }

                        'b' -> {
                            sb.append('\b')
                        }

                        'f' -> {
                            sb.append('\u000C')
                        }

                        'n' -> {
                            sb.append('\n')
                        }

                        'r' -> {
                            sb.append('\r')
                        }

                        't' -> {
                            sb.append('\t')
                        }

                        'u' -> {
                            if (pos + 4 > src.length) return null
                            val code = src.substring(pos, pos + 4).toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            pos += 4
                        }

                        else -> {
                            return null
                        }
                    }
                }

                c < ' ' -> {
                    return null
                }

                else -> {
                    sb.append(c)
                }
            }
        }
        return null
    }

    private fun number(): Any? {
        val start = pos
        if (pos < src.length && src[pos] == '-') pos++
        var digits = 0
        while (pos < src.length && src[pos].isDigit()) {
            pos++
            digits++
        }
        if (digits == 0) return null
        var isDouble = false
        if (pos < src.length && src[pos] == '.') {
            isDouble = true
            pos++
            var fraction = 0
            while (pos < src.length && src[pos].isDigit()) {
                pos++
                fraction++
            }
            if (fraction == 0) return null
        }
        if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
            isDouble = true
            pos++
            if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
            var exponent = 0
            while (pos < src.length && src[pos].isDigit()) {
                pos++
                exponent++
            }
            if (exponent == 0) return null
        }
        val token = src.substring(start, pos)
        return if (isDouble) token.toDoubleOrNull() else token.toLongOrNull()
    }

    private fun literal(
        word: String,
        result: Any,
    ): Any? {
        if (!src.startsWith(word, pos)) return null
        pos += word.length
        return result
    }

    private fun consume(c: Char): Boolean {
        if (pos < src.length && src[pos] == c) {
            pos++
            return true
        }
        return false
    }

    private fun skipWhitespace() {
        while (pos < src.length && (src[pos] == ' ' || src[pos] == '\n' || src[pos] == '\r' || src[pos] == '\t')) pos++
    }

    private companion object {
        const val MAX_DEPTH = 32

        // null 在解析中途用哨兵表示，否则和解析失败分不清。
        val NULL = Any()
    }
}
