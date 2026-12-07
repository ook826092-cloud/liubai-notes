package com.liubai.notes.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.UUID

/**
 * 从网址导入。旧版直接抓任意地址，内网也能打、重定向也不查，
 * 等于拿用户手机当跳板。这一版规矩：
 * 只认 http/https；主机解析到内网、回环、链路本地地址一律拒绝；
 * 手动跟重定向，每一跳都重新校验；响应体有大小上限；只收文本类内容。
 */
object WebImport {
    private const val MAX_BYTES = 5L * 1024L * 1024L
    private const val MAX_REDIRECTS = 5
    private const val TIMEOUT_MS = 15_000

    suspend fun importUrl(
        repo: Repository,
        rawUrl: String,
        folderId: String,
    ): ImportResult =
        withContext(Dispatchers.IO) {
            val start = normalize(rawUrl) ?: return@withContext ImportResult(0, 1, "网址不对，只支持 http 和 https")
            try {
                val page = fetch(start) ?: return@withContext ImportResult(0, 1, "抓不到这个页面")
                val parsed = htmlToNote(page, start)
                repo.saveNote(
                    NoteEntity(
                        id = UUID.randomUUID().toString(),
                        folderId = folderId,
                        title = parsed.title,
                        bodyPlain = BlockCodec.plainText(parsed.blocks),
                        contentJson = BlockCodec.encode(parsed.blocks),
                        preview = BlockCodec.previewOf(parsed.blocks),
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                        pinned = false,
                        deletedAt = null,
                    ),
                    allowCreate = true,
                )
                ImportResult(1, 0, "导入了 1 条备忘录")
            } catch (e: BlockedException) {
                ImportResult(0, 1, e.message ?: "这个地址不允许导入")
            } catch (e: Exception) {
                ImportResult(0, 1, "导入失败：" + (e.message ?: "未知错误"))
            }
        }

    /**
     * 给导入的 URL 附件用：只认显式 http/https，且主机必须解析到公网地址。
     * 备份包里的 URL 不查就入库，渲染时等于向内网发请求，绕过网址导入的防护。
     */
    internal fun isPublicHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) return false
        val url = normalize(trimmed) ?: return false
        return runCatching { assertPublicHost(url) }.isSuccess
    }

    private class BlockedException(
        message: String,
    ) : Exception(message)

    private fun normalize(raw: String): URL? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val withScheme =
            if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
        val url = runCatching { URL(withScheme) }.getOrNull() ?: return null
        if (url.protocol != "http" && url.protocol != "https") return null
        if (url.host.isNullOrBlank()) return null
        if (url.userInfo != null) return null
        return url
    }

    /** 主机名解析后逐个地址查，任何一个落进内网就拒绝，防 DNS 指向内网。 */
    @Suppress("ThrowsCount") // 逐项校验内网地址，抛错是本职
    private fun assertPublicHost(url: URL) {
        val host = url.host ?: throw BlockedException("网址不对")
        val addresses =
            try {
                InetAddress.getAllByName(host)
            } catch (_: Exception) {
                throw BlockedException("找不到这个网址")
            }
        for (address in addresses) {
            if (
                address.isLoopbackAddress ||
                address.isLinkLocalAddress ||
                address.isSiteLocalAddress ||
                address.isMulticastAddress ||
                address.isAnyLocalAddress ||
                isReservedRange(address)
            ) {
                throw BlockedException("内网地址不允许导入")
            }
        }
    }

    /**
     * Java 的 isSiteLocalAddress 漏掉的保留段：0.0.0.0/8、100.64.0.0/10（运营商级 NAT，
     * Tailscale 也用这段）、198.18.0.0/15（基准测试）、240.0.0.0/4（保留，含广播）。
     * IPv4 映射的 IPv6（::ffff:a.b.c.d）先解包再查，免得套壳绕过。
     */
    private fun isReservedRange(address: InetAddress): Boolean {
        var bytes = address.address
        if (bytes.size == 16 && bytes.copyOfRange(0, 10).all { it == 0.toByte() } &&
            bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
        ) {
            bytes = bytes.copyOfRange(12, 16)
        }
        if (bytes.size != 4) return false
        val a = bytes[0].toInt() and 0xFF
        val b = bytes[1].toInt() and 0xFF
        return a == 0 ||
            (a == 100 && b in 64..127) ||
            (a == 198 && b in 18..19) ||
            a >= 240
    }

    @Suppress("ThrowsCount")
    private fun fetch(start: URL): String? {
        var current = start
        repeat(MAX_REDIRECTS + 1) {
            assertPublicHost(current)
            val connection = current.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", "LiubaiNotes/0.3")
            connection.setRequestProperty("Accept", "text/html,text/plain,text/markdown,*/*;q=0.5")
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: return null
                    val next = URL(current, location)
                    if (next.protocol != "http" && next.protocol != "https") {
                        throw BlockedException("重定向到了不允许的地址")
                    }
                    current = next
                    return@repeat
                }
                if (code !in 200..299) return null
                val contentType = connection.contentType?.lowercase().orEmpty()
                if (
                    contentType.isNotEmpty() &&
                    !contentType.startsWith("text/") &&
                    !contentType.contains("json") &&
                    !contentType.contains("xml")
                ) {
                    throw BlockedException("这个网址不是文本页面")
                }
                val bytes = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) throw BlockedException("页面太大了")
                        bytes.write(buffer, 0, read)
                    }
                }
                val charset =
                    Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)
                        .find(contentType)
                        ?.groupValues
                        ?.get(1)
                        ?.let { runCatching { charset(it) }.getOrNull() }
                        ?: Charsets.UTF_8
                return String(bytes.toByteArray(), charset)
            } finally {
                connection.disconnect()
            }
        }
        throw BlockedException("重定向次数太多了")
    }

    private data class ParsedPage(
        val title: String,
        val blocks: List<Block>,
    )

    /** HTML 粗提取：去脚本样式，标题段落转块，链接保留地址。不是 Readability，够存正文。 */
    private fun htmlToNote(
        html: String,
        source: URL,
    ): ParsedPage {
        val title =
            Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)
                ?.groupValues
                ?.get(1)
                ?.let { decodeEntities(stripTags(it)).trim() }
                ?.ifBlank { null }
                ?: source.host
                ?: "网址导入"

        var body =
            html
                .replace(Regex("<script.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                .replace(Regex("<style.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
                .replace(Regex("<noscript.*?</noscript>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")

        // 链接先转成 Markdown 形态，地址不丢
        body =
            Regex(
                "<a\\s[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ).replace(body) { match ->
                val href = decodeEntities(match.groupValues[1]).trim()
                val text = decodeEntities(stripTags(match.groupValues[2])).trim()
                when {
                    href.startsWith("http://") || href.startsWith("https://") -> {
                        if (text.isBlank() || text == href) href else "[$text]($href)"
                    }

                    else -> {
                        text
                    }
                }
            }

        val blocks = mutableListOf<Block>()
        val blockRegex =
            Regex(
                "<(h1|h2|h3|h4|p|li|blockquote|pre)[^>]*>(.*?)</\\1>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            )
        for (match in blockRegex.findAll(body)) {
            val tag = match.groupValues[1].lowercase()
            val text =
                decodeEntities(
                    stripTags(
                        match.groupValues[2]
                            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n"),
                    ),
                ).trim()
            if (text.isBlank()) continue
            val type =
                when (tag) {
                    "h1" -> BlockType.HEADING
                    "h2", "h3" -> BlockType.SUBHEADING
                    "h4" -> BlockType.SUBTITLE
                    "li" -> BlockType.BULLET
                    "pre" -> BlockType.MONOSPACE
                    else -> BlockType.BODY
                }
            text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                blocks.add(Block(type = type, text = line))
            }
            if (blocks.size >= 2000) break
        }
        if (blocks.isEmpty()) {
            val text = decodeEntities(stripTags(body)).trim()
            text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(2000).forEach { line ->
                blocks.add(Block(text = line))
            }
        }
        blocks.add(Block(text = "来源：$source"))
        return ParsedPage(title = title.take(120), blocks = blocks)
    }

    private fun stripTags(html: String): String = html.replace(Regex("<[^>]+>"), " ")

    private fun decodeEntities(text: String): String =
        text
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace(Regex("\\s+"), " ")
}
