package com.liubai.notes.data

/**
 * 把未配对的 UTF-16 代理字符替换成 U+FFFD。
 *
 * SQLite 把 UTF-16 文本转成 UTF-8 时不校验代理对：落单的代理字符会和紧跟的下一个字符拼成一个
 * 补充平面字符，把那个字符吞掉。存进去的内容和这里算出来的就永远对不上，所以写入索引前先替换掉。
 *
 * 做法照抄 rikkahub 的 `replaceLoneSurrogates`（AGPL-3.0，和留白同许可）。
 */
internal fun String.replaceLoneSurrogates(): String {
    var builder: StringBuilder? = null
    var i = 0
    while (i < length) {
        val c = this[i]
        if (c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) {
            builder?.append(c)?.append(this[i + 1])
            i += 2
            continue
        }
        if (c.isSurrogate()) {
            if (builder == null) builder = StringBuilder(length).append(this, 0, i)
            builder.append('\uFFFD')
        } else {
            builder?.append(c)
        }
        i++
    }
    return builder?.toString() ?: this
}
