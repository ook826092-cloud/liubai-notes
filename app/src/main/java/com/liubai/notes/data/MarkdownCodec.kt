package com.liubai.notes.data

/**
 * Markdown 和正文块之间的转换。导入 md、导出 md 都走这里。
 *
 * 只认块级语法（标题 / 列表 / 核对清单 / 图片 / 链接），不认字符级样式——
 * 粗体斜体那些 0.3 后面才做，导进来就当普通文字，不会丢内容。
 *
 * 附件块用 `liubai://attachment/<id>` 这个内部协议写进 md，导出再导入能认回来；
 * 别人拿 md 去别处看，这就是一条普通图片 / 链接语法。
 */
object MarkdownCodec {
    private const val ATTACHMENT_SCHEME = "liubai://attachment/"

    private val headingRegex = Regex("^(#{1,6})\\s+(.*)$")
    private val checkRegex = Regex("^(\\s*)[-*+]\\s+\\[([ xX])]\\s*(.*)$")
    private val bulletRegex = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val numberRegex = Regex("^(\\s*)\\d+[.)]\\s+(.*)$")
    private val imageRegex = Regex("^!\\[(.*?)]\\((.*?)\\)$")
    private val linkRegex = Regex("^\\[(.*?)]\\((.*?)\\)$")

    /** 块 → Markdown。编号列表按 [BlockCodec.numberAt] 重新数，导出后序号不会乱。 */
    fun encode(blocks: List<Block>): String =
        blocks
            .mapIndexed { index, block ->
                val pad = "  ".repeat(block.indent.coerceIn(0, Block.MAX_INDENT))
                when (block.type) {
                    BlockType.HEADING -> "# ${block.text}"
                    BlockType.SUBHEADING -> "## ${block.text}"
                    BlockType.BULLET -> "$pad- ${block.text}"
                    BlockType.NUMBER -> "$pad${BlockCodec.numberAt(blocks, index)}. ${block.text}"
                    BlockType.CHECK -> "$pad- [${if (block.checked) "x" else " "}] ${block.text}"
                    BlockType.IMAGE -> "![${block.text}]($ATTACHMENT_SCHEME${block.attachmentId.orEmpty()})"
                    BlockType.FILE -> "[${block.text}]($ATTACHMENT_SCHEME${block.attachmentId.orEmpty()})"
                    BlockType.BODY -> block.text
                }
            }.joinToString("\n")

    /** Markdown → 块。认不出来的行原样当正文，一个字都不丢。 */
    fun decode(text: String): List<Block> {
        if (text.isEmpty()) return listOf(Block())
        return text.split('\n').map { line -> parseLine(line.trimEnd()) }
    }

    private fun parseLine(line: String): Block {
        headingRegex.find(line)?.let { match ->
            val level = match.groupValues[1].length
            val type = if (level == 1) BlockType.HEADING else BlockType.SUBHEADING
            return Block(type = type, text = match.groupValues[2])
        }
        checkRegex.find(line)?.let { match ->
            return Block(
                type = BlockType.CHECK,
                text = match.groupValues[3],
                checked = match.groupValues[2].lowercase() == "x",
                indent = indentOf(match.groupValues[1]),
            )
        }
        bulletRegex.find(line)?.let { match ->
            return Block(type = BlockType.BULLET, text = match.groupValues[2], indent = indentOf(match.groupValues[1]))
        }
        numberRegex.find(line)?.let { match ->
            return Block(type = BlockType.NUMBER, text = match.groupValues[2], indent = indentOf(match.groupValues[1]))
        }
        imageRegex.find(line)?.let { match ->
            return Block(
                type = BlockType.IMAGE,
                text = match.groupValues[1],
                attachmentId = attachmentIdOf(match.groupValues[2]),
            )
        }
        linkRegex.find(line)?.let { match ->
            return Block(
                type = BlockType.FILE,
                text = match.groupValues[1],
                attachmentId = attachmentIdOf(match.groupValues[2]),
            )
        }
        return Block(text = line)
    }

    /** 前导空格按两格算一级，制表符按两格。超过上限就压到上限。 */
    private fun indentOf(spaces: String): Int = (spaces.replace("\t", "  ").length / 2).coerceIn(0, Block.MAX_INDENT)

    private fun attachmentIdOf(target: String): String? =
        target.takeIf { it.startsWith(ATTACHMENT_SCHEME) }?.removePrefix(ATTACHMENT_SCHEME)?.takeIf { it.isNotBlank() }

    /**
     * 从 md 里猜标题：优先第一个一级标题，没有就用第一行非空文字，都没有就用文件名。
     * 标题里的 Markdown 记号（`#`、列表符号）要去掉，不然列表页会显示成 `## 标题`。
     */
    fun guessTitle(
        text: String,
        fallback: String,
    ): String {
        val lines = text.split('\n')
        val heading =
            lines
                .firstOrNull { it.trimStart().startsWith("# ") }
                ?.trimStart()
                ?.removePrefix("# ")
                ?.trim()
        if (!heading.isNullOrBlank()) return heading.take(60)
        val first = lines.firstOrNull { it.isNotBlank() }?.trim()?.take(60)
        return first?.ifBlank { fallback } ?: fallback
    }
}
