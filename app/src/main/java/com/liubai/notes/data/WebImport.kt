package com.liubai.notes.data

import com.liubai.notes.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.util.UUID

/**
 * 网址导入：抓一个网页，把正文拆成块，落成一篇笔记。
 *
 * 不引 HTML 解析库：只认块级标签（h1-h6 / p / li / pre / blockquote / img），
 * 认不出的容器直接跳过。手写扫描够用，也不用为它多背一个依赖和它的许可证。
 *
 * 图片不下载进包：存成 [AttachmentStore.REF_URL] 的附件行，预览时直接拉网址，
 * 导出 zip 时跳过（那时再下载会把导出变成一次爬虫）。
 */
object WebImport {
    private const val MAX_HTML_BYTES = 2 * 1024 * 1024
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) Liubai/0.3"

    private val openTag = Regex("""<(h[1-6]|p|li|pre|blockquote|img)\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val anyTag = Regex("""<[^>]*>""")
    private val dropWhole =
        Regex(
            """<(script|style|noscript|svg|iframe)\b.*?</\1>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
    private val srcAttr = Regex("""\bsrc\s*=\s*["']?([^"'\s>]+)""", RegexOption.IGNORE_CASE)
    private val titleTag =
        Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ogTitle =
        Regex(
            """<meta[^>]+property\s*=\s*["']og:title["'][^>]+content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
    private val metaCharset = Regex("""<meta[^>]+charset\s*=\s*["']?([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
    private val charsetInType = Regex("""charset=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
    private val numericEntity = Regex("""&#(\d+);""")
    private val whitespace = Regex("""\s+""")

    /** 把一个网址抓成一篇笔记；网址不对、抓不到、正文是空的就返回 null。 */
    suspend fun importUrl(
        rawUrl: String,
        folderId: String?,
    ): NoteEntity? {
        val url = normalize(rawUrl) ?: return null
        val html = fetchHtml(url) ?: return null
        val raw = parseBlocks(pickBody(html), url)
        if (raw.isEmpty()) return null
        val title = extractTitle(html) ?: url
        val noteId = UUID.randomUUID().toString()
        val entities = mutableListOf<AttachmentEntity>()
        val blocks =
            raw.map { block ->
                if (block.type != BlockType.IMAGE) return@map block
                val entity =
                    AttachmentEntity(
                        id = UUID.randomUUID().toString(),
                        noteId = noteId,
                        kind = "image",
                        name =
                            block.text
                                .substringAfterLast('/')
                                .substringBefore('?')
                                .ifBlank { "图片" },
                        size = 0L,
                        refType = AttachmentStore.REF_URL,
                        refValue = block.text,
                        mime = "image/*",
                        createdAt = System.currentTimeMillis(),
                    )
                entities.add(entity)
                block.copy(attachmentId = entity.id)
            }
        val note = Transfer.createNoteFromBlocks(blocks, title, url, folderId, noteId) ?: return null
        entities.forEach { Graph.attachments.upsert(it) }
        return note
    }

    /** 补上协议头；只认 http / https，别的（file://、javascript:）一律不碰。 */
    private fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val withScheme =
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
        return try {
            if (URI(withScheme).host.isNullOrBlank()) null else withScheme
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchHtml(url: String): String? =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection =
                    (URL(url).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 15_000
                        readTimeout = 20_000
                        setRequestProperty("User-Agent", USER_AGENT)
                        setRequestProperty("Accept", "text/html,application/xhtml+xml")
                    }
                if (connection.responseCode !in 200..299) return@withContext null
                val bytes = connection.inputStream.use { readLimited(it) }
                val declared = charsetInType.find(connection.contentType ?: "")?.groupValues?.get(1)
                val charset = declared ?: metaCharset.find(String(bytes, Charsets.ISO_8859_1))?.groupValues?.get(1)
                String(bytes, runCatching { Charset.forName(charset ?: "UTF-8") }.getOrDefault(Charsets.UTF_8))
            } catch (_: Exception) {
                null
            } finally {
                connection?.disconnect()
            }
        }

    /** 最多读 2 MB：网页再长，正文也就前面这些；不设上限一个巨型页面能把内存吃满。 */
    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (total < MAX_HTML_BYTES) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    /** 正文优先 article，其次 main，再其次 body；都没有能用的就整篇扫。 */
    private fun pickBody(html: String): String {
        val cleaned = dropWhole.replace(html, " ")
        return sequenceOf("article", "main", "body")
            .mapNotNull { containerOf(cleaned, it) }
            .firstOrNull { it.contains("<p", ignoreCase = true) || it.contains("<h", ignoreCase = true) }
            ?: cleaned
    }

    private fun containerOf(
        html: String,
        name: String,
    ): String? {
        val open = Regex("""<$name\b[^>]*>""", RegexOption.IGNORE_CASE).find(html) ?: return null
        val close = html.indexOf("</$name>", open.range.last + 1, ignoreCase = true)
        if (close < 0) return null
        return html.substring(open.range.last + 1, close)
    }

    private fun parseBlocks(
        html: String,
        base: String,
    ): List<Block> {
        val blocks = mutableListOf<Block>()
        var cursor = 0
        while (cursor < html.length) {
            val match = openTag.find(html, cursor) ?: break
            cursor = appendBlock(html, match, base, blocks)
        }
        return blocks
    }

    /** 处理一个开标签：能落成块就加进 [out]，返回下一个扫描位置。 */
    private fun appendBlock(
        html: String,
        match: MatchResult,
        base: String,
        out: MutableList<Block>,
    ): Int {
        val name = match.groupValues[1].lowercase()
        val attrs = match.groupValues[2]
        val contentStart = match.range.last + 1
        if (name == "img") {
            val src =
                srcAttr
                    .find(attrs)
                    ?.groupValues
                    ?.get(1)
                    ?.let { absolute(it, base) }
            if (src != null) out.add(Block(type = BlockType.IMAGE, text = src))
            return contentStart
        }
        val close = html.indexOf("</$name>", contentStart, ignoreCase = true)
        if (close < 0) return contentStart
        val text = clean(html.substring(contentStart, close))
        if (text.isNotBlank()) {
            val type =
                when (name) {
                    "h1" -> BlockType.HEADING
                    "h2", "h3" -> BlockType.SUBHEADING
                    "li" -> BlockType.BULLET
                    else -> BlockType.BODY
                }
            out.add(Block(type = type, text = text))
        }
        return close + name.length + 3
    }

    private fun extractTitle(html: String): String? {
        val og =
            ogTitle
                .find(html)
                ?.groupValues
                ?.get(1)
                ?.let { clean(it) }
        if (!og.isNullOrBlank()) return og
        return titleTag
            .find(html)
            ?.groupValues
            ?.get(1)
            ?.let { clean(it) }
            ?.takeIf { it.isNotBlank() }
    }

    /** 标签剥掉、实体还原、空白收成一个空格。 */
    private fun clean(html: String): String = decodeEntities(anyTag.replace(html, " ")).let { whitespace.replace(it, " ").trim() }

    private fun decodeEntities(text: String): String {
        val named =
            text
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                // &amp; 必须最后解：先解它的话 &amp;lt; 会被解两次，变成一个真的 <
                .replace("&amp;", "&")
        return numericEntity.replace(named) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else match.value
        }
    }

    /** 相对地址补成绝对地址；data: 之类的不碰。 */
    private fun absolute(
        src: String,
        base: String,
    ): String? {
        if (src.startsWith("data:")) return null
        return try {
            URI(base).resolve(src.trim()).toString()
        } catch (_: Exception) {
            null
        }
    }
}
