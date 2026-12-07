package com.liubai.notes.data

/**
 * 把用户输入拼成 FTS5 的 MATCH 表达式。做法参考 rikkahub 的 buildFtsMatchQuery
 * （AGPL-3.0，和留白同许可），按留白的接口重新组织。
 *
 * 分两路：
 * - 英文数字段交给 simple 扩展的 simple_query()，它负责拼音展开和前缀匹配。
 *   那个函数在数据库里，所以这里留一个 asciiQuery 参数由 NoteFts 注入；
 *   不注入时退化成带引号的前缀查询，纯字符串拼接也能单独测。
 * - 中文等其他字符按码位拆成单字，用 NEAR 要求这些字挨得足够近，
 *   效果接近按词匹配，又不需要词典。单字直接加引号。
 *
 * 各段之间用 AND 连接。输入里没有可搜内容（空、纯空白）时返回 null。
 * 所有拼进表达式的文字都加引号并转义内部引号，用户输入里的 FTS5 语法字符不会被当成语法执行。
 */
object FtsQuery {
    fun build(input: String): String? = build(input) { segment -> "\"$segment\"*" }

    internal fun build(
        input: String,
        asciiQuery: (String) -> String,
    ): String? {
        // 标点符号 simple 分词器不索引，留着会让整串查询无结果（搜「笔记。」「hello!」全零命中），
        // 先把标点换成空格再分段；剔完只剩标点的输入自然返回 null。
        val cleaned =
            buildString(input.length) {
                for (c in input) append(if (c.isSearchable()) c else ' ')
            }
        val terms =
            runRegex
                .findAll(cleaned)
                .mapNotNull { match ->
                    val text = match.value
                    val term = if (text.first().isAsciiLetterOrDigit()) asciiQuery(text) else nearQuery(text)
                    term.takeIf { it.isNotBlank() }
                }.toList()
        return terms.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
    }

    /** 英文数字连着算一段，其余非空白字符连着算一段。 */
    private val runRegex = Regex("[A-Za-z0-9]+|[^\\sA-Za-z0-9]+")

    // 中文片段各字之间最多允许夹几个额外的字（如标点、“的”），再大就容易把散落各处的字也算作命中。
    private const val CJK_NEAR_SLACK = 2

    private fun nearQuery(text: String): String {
        val chars = splitCodePoints(text).map { "\"" + it.replace("\"", "\"\"") + "\"" }
        if (chars.size == 1) return chars.single()
        return "NEAR(${chars.joinToString(" ")}, ${chars.size - 2 + CJK_NEAR_SLACK})"
    }

    /**
     * 按码位切开，代理对（emoji 这类）算一个整体。
     * 不用 String.codePoints()，它要更高的 API 级别才有，手写切分没有版本门槛。
     */
    private fun splitCodePoints(text: String): List<String> {
        val out = mutableListOf<String>()
        var index = 0
        while (index < text.length) {
            val c = text[index]
            if (c.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) {
                out.add(text.substring(index, index + 2))
                index += 2
            } else {
                out.add(c.toString())
                index++
            }
        }
        return out
    }

    private fun Char.isAsciiLetterOrDigit(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    /** 字母、数字、组合记号和空白可搜，其余（标点、符号、emoji）一律当分隔符。 */
    private fun Char.isSearchable(): Boolean {
        if (isWhitespace() || isLetterOrDigit()) return true
        val type = Character.getType(this)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
    }
}
