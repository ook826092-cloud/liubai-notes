package com.liubai.notes.data

/**
 * Markdown 和正文块之间的转换，导入导出都走这里。第一原则是不丢字：
 * 认不出来的行原样当正文，外部链接和图片地址原样保留，不成对的行内标记原样保留。
 *
 * 标题层级：# 是笔记标题（首个 h1 取作 title，不留在正文；之后再出现的 # 是 HEADING 块），
 * ## 是小标题（SUBHEADING），#### 是副标题（SUBTITLE）。
 * ### 和 #####、###### 没有对应块类型，保留原文当正文，不把层级信息降级丢掉。
 * 等宽块用 ``` 围栏导出（单行一块），导入时围栏内每行还原成一个等宽块。
 *
 * 行内样式：**粗**、*斜*、~~删~~，下划线用 __下划线__——标准 Markdown 没有下划线语法，
 * <u> 标签在纯文本里太扎眼，__ 在别处会被读成粗体，但留白自己的往返是自洽的。
 * 附件块写成 ![名字](liubai://attachment/<id>) 或 [名字](liubai://attachment/<id>)，
 * 导入时 id 必须在调用方给的映射表里才还原成附件块，否则整行原样保留，地址不丢。
 */
@Suppress("LargeClass") // 编解码一体，拆开反而难维护
object MarkdownCodec {
    private const val ATTACHMENT_SCHEME = "liubai://attachment/"

    // 标记后只吃一个分隔空格，内容自己的前导空格原样保留；空块就是标记加一个空格。
    private val headingRegex = Regex("^(#{1,6}) (.*)$")
    private val emptyHeadingRegex = Regex("^(#{1,6})$")
    private val checkRegex = Regex("^([ \\t]*)[-*+] \\[([ xX])] ?(.*)$")
    private val bulletRegex = Regex("^([ \\t]*)[-*+] (.*)$")
    private val emptyBulletRegex = Regex("^([ \\t]*)[-*+]$")
    private val numberRegex = Regex("^([ \\t]*)\\d+[.)] (.*)$")
    private val emptyNumberRegex = Regex("^([ \\t]*)\\d+[.)]$")

    // 链接文字的字符类必须排除反斜杠，否则 \\. 和 [^\]] 两种匹配方式在失败时指数回溯，
    // 一行 ![ 加几十个反斜杠就能卡死导入。
    private val imageRegex = Regex("^!\\[((?:\\\\.|[^\\\\\\]])*)]\\(([^\\s()]+)\\)$")
    private val linkRegex = Regex("^\\[((?:\\\\.|[^\\\\\\]])*)]\\(([^\\s()]+)\\)$")

    data class Parsed(
        val title: String,
        val blocks: List<Block>,
    )

    /**
     * 块 → Markdown。标题非空时写成首行 # 标题加一个空行，正文里不再重复，
     * 这样导出再导入标题不会越叠越多。编号列表按连续同缩进重新数，序号不会乱。
     */
    fun toMarkdown(
        title: String,
        blocks: List<Block>,
    ): String {
        val lines = mutableListOf<String>()
        val cleanTitle = title.replace('\n', ' ').replace('\r', ' ').trim()
        if (cleanTitle.isNotEmpty()) {
            lines.add("# " + escapeInline(cleanTitle))
            lines.add("")
        }
        blocks.forEachIndexed { index, block ->
            val pad = "  ".repeat(block.indent.coerceIn(0, Block.MAX_INDENT))
            when (block.type) {
                BlockType.HEADING -> {
                    lines.add("# " + inlineOf(block))
                }

                BlockType.SUBHEADING -> {
                    lines.add("## " + inlineOf(block))
                }

                BlockType.SUBTITLE -> {
                    lines.add("#### " + inlineOf(block))
                }

                BlockType.MONOSPACE -> {
                    // 内容里有反引号串就用更长的围栏，免得内容自己把围栏提前闭合。
                    val longestRun =
                        Regex("`+").findAll(block.text).maxOfOrNull { it.value.length } ?: 0
                    val fence = "`".repeat(maxOf(3, longestRun + 1))
                    lines.add(fence)
                    lines.add(block.text)
                    lines.add(fence)
                }

                BlockType.BULLET -> {
                    lines.add(pad + "- " + inlineOf(block))
                }

                BlockType.NUMBERED -> {
                    lines.add(pad + numberAt(blocks, index) + ". " + inlineOf(block))
                }

                BlockType.CHECKLIST -> {
                    lines.add(pad + "- [" + (if (block.checked) "x" else " ") + "] " + inlineOf(block))
                }

                BlockType.IMAGE -> {
                    lines.add(attachmentLine(block, image = true))
                }

                BlockType.FILE -> {
                    lines.add(attachmentLine(block, image = false))
                }

                BlockType.BODY -> {
                    lines.add(protectLineStart(inlineOf(block)))
                }
            }
        }
        val joined = lines.joinToString("\n")
        // 文末空正文块多补一个换行：导入只剥文件结尾那一层，空块才留得住。
        val last = blocks.lastOrNull()
        return if (last != null && last.type == BlockType.BODY && last.text.isEmpty()) joined + "\n" else joined
    }

    /**
     * Markdown → 标题 + 块。attachmentIdMap 是 md 里的附件 id 到本地附件 id 的映射，
     * attachmentKinds 说明每个 md 附件 id 是 image 还是 file（以它为准，覆盖语法形态）。
     * 映射里没有的附件链接和一切外部链接都原样保留为正文，一个字不丢。
     */
    @Suppress("LoopWithTooManyJumpStatements")
    fun fromMarkdown(
        text: String,
        attachmentIdMap: Map<String, String> = emptyMap(),
        attachmentKinds: Map<String, String> = emptyMap(),
    ): Parsed {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<Block>()
        var title = ""
        var titleTaken = false
        var skipSeparatorBlank = false
        var index = 0
        while (index < lines.size) {
            // 行尾空格是内容的一部分，不 trimEnd，导回来才不变样。
            val line = lines[index]
            index++
            if (skipSeparatorBlank) {
                skipSeparatorBlank = false
                if (line.isBlank()) continue
            }
            // 围栏代码块：闭合行必须是整行反引号且不短于开围栏（导出按内容加长过）。
            // 没闭合说明不是围栏，剩余行全部原样当正文，不重新解释成标题列表。
            val fenceOpen = fenceLengthOf(line)
            if (fenceOpen >= 3) {
                var end = index
                while (end < lines.size && !isFenceClose(lines[end], fenceOpen)) end++
                if (end < lines.size) {
                    val content = lines.subList(index, end)
                    if (content.isEmpty()) {
                        blocks.add(Block(type = BlockType.MONOSPACE))
                    } else {
                        content.forEach { blocks.add(Block(type = BlockType.MONOSPACE, text = it)) }
                    }
                    index = end + 1
                    continue
                }
                blocks.add(Block(text = line))
                while (index < lines.size) {
                    blocks.add(Block(text = lines[index]))
                    index++
                }
                break
            }
            val emptyHeading = emptyHeadingRegex.find(line)
            if (emptyHeading != null) {
                when (emptyHeading.groupValues[1].length) {
                    1 -> blocks.add(Block(type = BlockType.HEADING))
                    2 -> blocks.add(Block(type = BlockType.SUBHEADING))
                    4 -> blocks.add(Block(type = BlockType.SUBTITLE))
                    else -> blocks.add(Block(text = line))
                }
                continue
            }
            val heading = headingRegex.find(line)
            if (heading != null) {
                val level = heading.groupValues[1].length
                val content = heading.groupValues[2]
                when {
                    level == 1 && !titleTaken && content.isNotBlank() -> {
                        title = parseInline(content).first.trim()
                        titleTaken = true
                        skipSeparatorBlank = true
                    }

                    level == 1 -> {
                        blocks.add(inlineBlock(BlockType.HEADING, content))
                    }

                    // 空的 # 已在上面分流，这里 level==1 只剩标题已取或内容为空两种，都算标题块。

                    level == 2 -> {
                        blocks.add(inlineBlock(BlockType.SUBHEADING, content))
                    }

                    level == 4 -> {
                        blocks.add(inlineBlock(BlockType.SUBTITLE, content))
                    }

                    else -> {
                        blocks.add(Block(text = line))
                    }
                }
                continue
            }
            val emptyBullet = emptyBulletRegex.find(line)
            if (emptyBullet != null) {
                blocks.add(Block(type = BlockType.BULLET, indent = indentOf(emptyBullet.groupValues[1])))
                continue
            }
            val emptyNumber = emptyNumberRegex.find(line)
            if (emptyNumber != null) {
                blocks.add(Block(type = BlockType.NUMBERED, indent = indentOf(emptyNumber.groupValues[1])))
                continue
            }
            val check = checkRegex.find(line)
            if (check != null) {
                val parsed = parseInline(check.groupValues[3])
                blocks.add(
                    Block(
                        type = BlockType.CHECKLIST,
                        text = parsed.first,
                        checked = check.groupValues[2].lowercase() == "x",
                        indent = indentOf(check.groupValues[1]),
                        spans = parsed.second,
                    ),
                )
                continue
            }
            val bullet = bulletRegex.find(line)
            if (bullet != null) {
                val parsed = parseInline(bullet.groupValues[2])
                blocks.add(
                    Block(
                        type = BlockType.BULLET,
                        text = parsed.first,
                        indent = indentOf(bullet.groupValues[1]),
                        spans = parsed.second,
                    ),
                )
                continue
            }
            val numbered = numberRegex.find(line)
            if (numbered != null) {
                val parsed = parseInline(numbered.groupValues[2])
                blocks.add(
                    Block(
                        type = BlockType.NUMBERED,
                        text = parsed.first,
                        indent = indentOf(numbered.groupValues[1]),
                        spans = parsed.second,
                    ),
                )
                continue
            }
            val attachment = attachmentBlock(line.trim(), attachmentIdMap, attachmentKinds)
            if (attachment != null) {
                blocks.add(attachment)
                continue
            }
            // 整行是外部链接 / 图片，或附件 id 不在映射里：整行原样当正文，
            // 不走行内解析，免得地址里的符号被误认成样式而改样。
            if (imageRegex.containsMatchIn(line.trim()) || linkRegex.containsMatchIn(line.trim())) {
                blocks.add(Block(text = line))
                continue
            }
            val parsed = parseInline(line)
            blocks.add(Block(text = parsed.first, spans = parsed.second))
        }
        // 只剥一层：文件结尾的换行多出一块空正文，剥掉它；再往前的空块是真内容，保留。
        if (blocks.size > 1 && blocks.last().type == BlockType.BODY && blocks.last().text.isEmpty()) {
            blocks.removeAt(blocks.lastIndex)
        }
        if (blocks.isEmpty()) blocks.add(Block())
        return Parsed(title = title, blocks = blocks)
    }

    /** 开围栏的反引号个数：行首至少三个反引号才算，后面可以跟语言名。不是围栏返回 0。 */
    private fun fenceLengthOf(line: String): Int {
        val trimmed = line.trimStart()
        val run = trimmed.takeWhile { it == '`' }.length
        return if (run >= 3) run else 0
    }

    /** 闭合行：整行只有反引号（可带首尾空白）且个数不短于开围栏。 */
    private fun isFenceClose(
        line: String,
        openLength: Int,
    ): Boolean {
        val trimmed = line.trim()
        return trimmed.length >= openLength && trimmed.all { it == '`' }
    }

    private fun inlineBlock(
        type: BlockType,
        content: String,
    ): Block {
        val parsed = parseInline(content)
        return Block(type = type, text = parsed.first, spans = parsed.second)
    }

    /** 前导空格每两格算一级，制表符按两格，上限五级。 */
    private fun indentOf(spaces: String): Int = (spaces.replace("\t", "  ").length / 2).coerceIn(0, Block.MAX_INDENT)

    /** 编号序号：往前数同缩进的连续编号块。 */
    private fun numberAt(
        blocks: List<Block>,
        index: Int,
    ): Int {
        val indent = blocks[index].indent
        var count = 1
        var cursor = index - 1
        while (cursor >= 0 && blocks[cursor].type == BlockType.NUMBERED && blocks[cursor].indent == indent) {
            count++
            cursor--
        }
        return count
    }

    private fun attachmentLine(
        block: Block,
        image: Boolean,
    ): String {
        val id = block.attachmentId
        // 没有附件 id 就写文字原样（行首像构造就转义），绝不写空 id 的假链接。
        if (id.isNullOrBlank()) return protectLineStart(escapeInline(block.text))
        val name = escapeLinkText(block.text)
        val target = ATTACHMENT_SCHEME + encodeId(id)
        return if (image) "![$name]($target)" else "[$name]($target)"
    }

    private fun attachmentBlock(
        line: String,
        attachmentIdMap: Map<String, String>,
        attachmentKinds: Map<String, String>,
    ): Block? {
        val image = imageRegex.find(line)
        val link = if (image == null) linkRegex.find(line) else null
        val match = image ?: link ?: return null
        val target = match.groupValues[2]
        if (!target.startsWith(ATTACHMENT_SCHEME)) return null
        val rawId = target.removePrefix(ATTACHMENT_SCHEME)
        // 导出时 id 做过百分号编码，导入先按原样查映射，查不到再按解码后的查。
        val key =
            when {
                rawId in attachmentIdMap -> rawId
                decodeId(rawId) in attachmentIdMap -> decodeId(rawId)
                else -> return null
            }
        val kind = attachmentKinds[key] ?: attachmentKinds[rawId]
        val type =
            when {
                kind == "image" -> BlockType.IMAGE
                kind == "file" -> BlockType.FILE
                image != null -> BlockType.IMAGE
                else -> BlockType.FILE
            }
        return Block(
            type = type,
            text = unescapeLinkText(match.groupValues[1]),
            attachmentId = attachmentIdMap.getValue(key),
        )
    }

    /** id 里可能有空格和括号，原样写进链接会把语法撑破，所以非安全字符百分号编码。 */
    private fun encodeId(id: String): String {
        val sb = StringBuilder()
        for (byte in id.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt().toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append(c)
            } else {
                sb.append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
            }
        }
        return sb.toString()
    }

    private fun decodeId(id: String): String {
        if (!id.contains('%')) return id
        val bytes = mutableListOf<Byte>()
        var index = 0
        while (index < id.length) {
            val c = id[index]
            if (c == '%' && index + 2 < id.length) {
                val value = id.substring(index + 1, index + 3).toIntOrNull(16)
                if (value != null) {
                    bytes.add(value.toByte())
                    index += 3
                    continue
                }
            }
            c.toString().toByteArray(Charsets.UTF_8).forEach { bytes.add(it) }
            index++
        }
        return bytes.toByteArray().toString(Charsets.UTF_8)
    }

    private fun escapeLinkText(text: String): String = text.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")

    private fun unescapeLinkText(text: String): String {
        val sb = StringBuilder()
        var index = 0
        while (index < text.length) {
            if (text[index] == '\\' && index + 1 < text.length && text[index + 1] in "\\[]") {
                sb.append(text[index + 1])
                index += 2
            } else {
                sb.append(text[index])
                index++
            }
        }
        return sb.toString()
    }

    /**
     * 正文行首如果长得像标题、列表、围栏或附件链接，导回来会被误认成别的块，
     * 所以把首字符转义掉；导入的行内解析会把转义还原，文字不变。
     */
    private fun protectLineStart(line: String): String {
        if (line.isEmpty()) return line
        val looksLikeConstruct =
            headingRegex.containsMatchIn(line) ||
                emptyHeadingRegex.containsMatchIn(line) ||
                checkRegex.containsMatchIn(line) ||
                bulletRegex.containsMatchIn(line) ||
                emptyBulletRegex.containsMatchIn(line) ||
                numberRegex.containsMatchIn(line) ||
                emptyNumberRegex.containsMatchIn(line) ||
                line.trimStart().startsWith("```") ||
                imageRegex.containsMatchIn(line.trim()) ||
                linkRegex.containsMatchIn(line.trim())
        if (!looksLikeConstruct) return line
        // 编号行转义点号（1\.），其余在标记字符前加转义（缩进保留在转义前面）。
        val number = Regex("^([ \\t]*\\d+)([.)])").find(line)
        if (number != null) {
            return number.groupValues[1] + "\\" + number.groupValues[2] + line.substring(number.value.length)
        }
        val markerIndex = line.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        return line.substring(0, markerIndex) + "\\" + line.substring(markerIndex)
    }

    /** 块文字 + spans → 行内 Markdown。按样式边界切段，每段按叠加的样式套标记。 */
    private fun inlineOf(block: Block): String {
        val text = block.text
        val spans =
            block.spans.filter {
                it.start >= 0 && it.end > it.start && it.end <= text.length &&
                    (it.bold || it.italic || it.underline || it.strike)
            }
        if (spans.isEmpty()) return escapeInline(text)
        val boundaries = sortedSetOf(0, text.length)
        spans.forEach {
            boundaries.add(it.start)
            boundaries.add(it.end)
        }
        val points = boundaries.toList()
        val sb = StringBuilder()
        for (i in 0 until points.size - 1) {
            val start = points[i]
            val end = points[i + 1]
            if (start >= end) continue
            val active = spans.filter { it.start <= start && it.end >= end }
            val segment = text.substring(start, end)
            if (active.isEmpty()) {
                sb.append(escapeInline(segment))
                continue
            }
            // 标记内侧贴着空格时导入会判不成对，所以段首尾的空白挪到标记外面。
            val leading = segment.takeWhile { it == ' ' || it == '\t' }
            val trailing = segment.takeLastWhile { it == ' ' || it == '\t' }
            val core = segment.substring(leading.length, segment.length - trailing.length)
            if (core.isEmpty()) {
                sb.append(escapeInline(segment))
                continue
            }
            sb.append(leading)
            var wrapped = escapeInline(core)
            // 由内到外套：斜、粗、下划线、删除线，和导入解析的嵌套顺序对应。
            if (active.any { it.italic }) wrapped = "*$wrapped*"
            if (active.any { it.bold }) wrapped = "**$wrapped**"
            if (active.any { it.underline }) wrapped = "__${wrapped}__"
            if (active.any { it.strike }) wrapped = "~~$wrapped~~"
            sb.append(wrapped)
            sb.append(trailing)
        }
        return sb.toString()
    }

    /**
     * 转义会改变行内解析的字符，保证普通文字导回来还是普通文字。
     * 只转这几个，其余原样，导出的 md 尽量保持可读。
     */
    private fun escapeInline(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            if (c in "\\`*_~") sb.append('\\')
            sb.append(c)
        }
        return sb.toString()
    }

    private fun parseInline(text: String): Pair<String, List<SpanMark>> {
        val parser = InlineParser(text)
        val result = parser.parse(stop = null)
        return result.text to normalizeSpans(result.spans)
    }

    /** 同区间合并样式、相邻同样式合并，让读回来的 spans 形态稳定。 */
    private fun normalizeSpans(spans: List<SpanMark>): List<SpanMark> {
        if (spans.isEmpty()) return emptyList()
        val merged = mutableListOf<SpanMark>()
        for (span in spans.sortedWith(compareBy({ it.start }, { it.end }))) {
            val sameRange = merged.indexOfFirst { it.start == span.start && it.end == span.end }
            if (sameRange >= 0) {
                val old = merged[sameRange]
                merged[sameRange] =
                    SpanMark(
                        start = old.start,
                        end = old.end,
                        bold = old.bold || span.bold,
                        italic = old.italic || span.italic,
                        underline = old.underline || span.underline,
                        strike = old.strike || span.strike,
                    )
            } else {
                merged.add(span)
            }
        }
        val out = mutableListOf<SpanMark>()
        for (span in merged.sortedWith(compareBy({ it.start }, { it.end }))) {
            val last = out.lastOrNull()
            if (
                last != null && last.end == span.start &&
                last.bold == span.bold && last.italic == span.italic &&
                last.underline == span.underline && last.strike == span.strike
            ) {
                out[out.lastIndex] = last.copy(end = span.end)
            } else {
                out.add(span)
            }
        }
        return out
    }

    /**
     * 行内样式解析，保守优先：标记必须成对、内容非空、内侧不贴空白才算样式，
     * 否则原样当文字（例如 "2 * 3 * 4" 不会被误认成斜体）。
     * 嵌套靠递归：遇到起始标记先试着解析到它的结束标记，失败就回退成普通文字继续。
     */
    private class InlineParser(
        private val src: String,
    ) {
        private var pos = 0

        class Result(
            val text: String,
            val spans: List<SpanMark>,
            val closed: Boolean,
        )

        fun parse(
            stop: String?,
            depth: Int = 0,
        ): Result {
            val sb = StringBuilder()
            val spans = mutableListOf<SpanMark>()
            while (pos < src.length) {
                if (stop != null && src.startsWith(stop, pos) && sb.isNotEmpty() && !sb.last().isWhitespace()) {
                    pos += stop.length
                    return Result(sb.toString(), spans, closed = true)
                }
                val c = src[pos]
                if (c == '\\' && pos + 1 < src.length && src[pos + 1] in ESCAPABLE) {
                    sb.append(src[pos + 1])
                    pos += 2
                    continue
                }
                val marker = markerAt(pos)
                if (marker != null && marker != stop) {
                    val afterMarker = pos + marker.length
                    val opensCleanly = afterMarker < src.length && !src[afterMarker].isWhitespace()
                    // 深度上限：交替标记能把递归顶到爆栈，超限后标记当普通文字。
                    if (opensCleanly && depth < MAX_DEPTH) {
                        val saved = pos
                        pos = afterMarker
                        val inner = parse(stop = marker, depth = depth + 1)
                        if (inner.closed && inner.text.isNotEmpty()) {
                            val start = sb.length
                            sb.append(inner.text)
                            inner.spans.forEach { spans.add(it.copy(start = it.start + start, end = it.end + start)) }
                            spans.add(markFor(marker, start, sb.length))
                            continue
                        }
                        pos = saved
                    }
                }
                sb.append(c)
                pos++
            }
            return Result(sb.toString(), spans, closed = false)
        }

        /** 当前位置的样式标记，长标记优先：*** 是粗斜一体，** 粗，__ 下划线，~~ 删除，* 斜。 */
        private fun markerAt(index: Int): String? =
            when {
                src.startsWith("***", index) -> "***"
                src.startsWith("**", index) -> "**"
                src.startsWith("__", index) -> "__"
                src.startsWith("~~", index) -> "~~"
                src[index] == '*' -> "*"
                else -> null
            }

        private fun markFor(
            marker: String,
            start: Int,
            end: Int,
        ): SpanMark =
            when (marker) {
                "***" -> SpanMark(start, end, bold = true, italic = true)
                "**" -> SpanMark(start, end, bold = true)
                "__" -> SpanMark(start, end, underline = true)
                "~~" -> SpanMark(start, end, strike = true)
                else -> SpanMark(start, end, italic = true)
            }

        private companion object {
            const val ESCAPABLE = "\\`*_~#[]().-+>!"
            const val MAX_DEPTH = 64
        }
    }
}
