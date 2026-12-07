package com.liubai.notes.data

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.FileHeader
import net.lingala.zip4j.model.ZipParameters
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.nio.file.Files

/**
 * zip 的读写，导入导出都走这里。导入的 zip 是不可信输入，所以限额和路径校验都在这一层做死：
 * 条目数、解压总量、单条大小都有上限，超限整包拒绝；绝对路径、.. 穿越、符号链接条目一律不落盘。
 *
 * GBK 文件名不能乱码：中文 Windows 打的 zip 不带 UTF-8 标记，文件名是 GBK 字节。
 * 解压前先按 UTF-8 读一遍文件名，出现替换字符就说明猜错了，换 GBK 重读。导出统一写 UTF-8。
 */
object ZipIo {
    const val MAX_ENTRIES = 2000
    const val MAX_TOTAL_BYTES = 200L * 1024L * 1024L
    const val MAX_ENTRY_BYTES = 50L * 1024L * 1024L

    private const val GBK = "GBK"
    private val skippedNames = setOf(".ds_store", "thumbs.db")

    /** 超过条目数或大小上限时抛这个，调用方据此给用户明确提示，而不是笼统的导入失败。 */
    class ZipLimitException(
        message: String,
    ) : Exception(message)

    /**
     * 把 zipFile 解到 destDir，返回解出来的文件列表。
     * destDir 应是调用方准备好的空目录，这里不清空它——清空任意目录太危险，删错了没法恢复。
     * 跳过 __MACOSX、.DS_Store、Thumbs.db 这类系统垃圾文件。
     * 限额先按条目头预检，解压时再按实际写入字节数复检，条目头谎报大小也拦得住；
     * 超限时删掉正在写的半成品并抛 ZipLimitException，已解出的文件由调用方清理整个目录。
     */
    @Suppress("LoopWithTooManyJumpStatements")
    fun extract(
        zipFile: File,
        destDir: File,
    ): List<File> {
        destDir.mkdirs()
        val root = destDir.canonicalFile
        ZipFile(zipFile).use { zip ->
            zip.charset = Charsets.UTF_8
            if (zip.fileHeaders.any { it.fileName.contains('\uFFFD') }) {
                zip.charset = Charset.forName(GBK)
            }
            val headers = zip.fileHeaders
            if (headers.size > MAX_ENTRIES) {
                throw ZipLimitException("压缩包条目过多（${headers.size} 条，上限 $MAX_ENTRIES 条）")
            }
            precheckSizes(headers)
            val extracted = mutableListOf<File>()
            val seen = mutableSetOf<String>()
            var total = 0L
            for (header in headers) {
                if (header.isDirectory) continue
                val name = header.fileName.replace('\\', '/')
                if (isSkipped(name)) continue
                // 同名条目只取第一个，后面的不许覆盖已解出的文件。
                if (!seen.add(name)) continue
                val target = safeTarget(root, name) ?: continue
                if (!prepareParent(root, target)) continue
                // 目标位置已有符号链接或目录时不往里写，防止借链接把内容写到目录外。
                if (Files.isSymbolicLink(target.toPath())) {
                    target.delete()
                } else if (target.isDirectory) {
                    continue
                }
                val written = extractEntry(zip, header, target, MAX_TOTAL_BYTES - total)
                total += written
                // 解完再核对真实路径，跑出目录或变成符号链接的直接删掉，不留在磁盘上。
                val canonical = target.canonicalFile
                if (!canonical.path.startsWith(root.path + File.separator) || Files.isSymbolicLink(target.toPath())) {
                    target.delete()
                    continue
                }
                extracted.add(target)
            }
            return extracted
        }
    }

    /**
     * 打包：files 是「磁盘文件 → zip 内相对路径」。
     * 目标文件已存在时先删掉再写，避免 zip4j 往旧包里追加、留下上一版的残留条目冒充新备份。
     * 打包中途失败删掉半成品，不留一个看起来像备份的坏包。
     */
    fun pack(
        files: List<Pair<File, String>>,
        dest: File,
    ) {
        val names = mutableSetOf<String>()
        for ((file, name) in files) {
            require(file.isFile) { "要打包的文件不存在：${file.path}" }
            val normalized = name.replace('\\', '/')
            require(normalized.isNotBlank() && !normalized.startsWith("/") && normalized.split('/').none { it == ".." }) {
                "zip 内路径不合法：$name"
            }
            require(names.add(normalized)) { "zip 内路径重复：$name" }
            require(file.canonicalFile != dest.canonicalFile) { "不能把目标包打进它自己" }
        }
        dest.parentFile?.mkdirs()
        if (dest.exists()) dest.delete()
        try {
            ZipFile(dest).use { zip ->
                zip.charset = Charsets.UTF_8
                for ((file, name) in files) {
                    val parameters = ZipParameters()
                    parameters.fileNameInZip = name.replace('\\', '/')
                    zip.addFile(file, parameters)
                }
            }
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
    }

    /** 按条目头声明的大小预检，明显超限的包不用开始解压就拒绝。声明为 -1（未知）的靠解压时复检。 */
    private fun precheckSizes(headers: List<FileHeader>) {
        var total = 0L
        for (header in headers) {
            val size = header.uncompressedSize
            if (size < 0) continue
            if (size > MAX_ENTRY_BYTES) {
                throw ZipLimitException("压缩包内单个文件过大（${header.fileName}，上限 ${MAX_ENTRY_BYTES / 1024 / 1024}MB）")
            }
            total += size
            if (total > MAX_TOTAL_BYTES) {
                throw ZipLimitException("压缩包解压后过大（上限 ${MAX_TOTAL_BYTES / 1024 / 1024}MB）")
            }
        }
    }

    private fun isSkipped(name: String): Boolean {
        val segments = name.split('/')
        if (segments.any { it == "__MACOSX" }) return true
        return segments.lastOrNull()?.lowercase() in skippedNames
    }

    /** 条目名 → 目标文件。绝对路径、盘符、.. 段、空段都判不安全，返回 null 跳过该条目。 */
    private fun safeTarget(
        root: File,
        name: String,
    ): File? {
        if (name.isBlank() || name.startsWith("/")) return null
        if (name.length >= 2 && name[1] == ':' && name[0].isLetter()) return null
        val segments = name.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        val target = File(root, segments.joinToString(File.separator))
        val canonical = target.canonicalFile
        return if (canonical.path.startsWith(root.path + File.separator)) target else null
    }

    /**
     * 建好目标的父目录。路径中间任何一段已是符号链接就放弃该条目，
     * 不然先放一个指向目录外的链接、再往链接里写文件，就能绕过路径校验。
     */
    private fun prepareParent(
        root: File,
        target: File,
    ): Boolean {
        val parent = target.parentFile ?: return false
        val relative =
            parent.canonicalFile.path
                .removePrefix(root.path)
                .trim(File.separatorChar)
        var current = root
        if (relative.isNotEmpty()) {
            for (segment in relative.split(File.separatorChar)) {
                current = File(current, segment)
                if (Files.isSymbolicLink(current.toPath())) return false
                if (current.exists() && !current.isDirectory) return false
            }
        }
        return parent.mkdirs() || parent.isDirectory
    }

    /**
     * 流式解出一个条目，边写边数实际字节：超过单条上限或剩余总量上限就删半成品并抛 ZipLimitException。
     * 自己流式写而不是用 zip4j 的 extractFile，是为了在写满磁盘之前就拦住解压炸弹。
     */
    @Suppress("ThrowsCount") // 解压上限逐项校验
    private fun extractEntry(
        zip: ZipFile,
        header: FileHeader,
        target: File,
        remainingTotal: Long,
    ): Long {
        val cap = minOf(MAX_ENTRY_BYTES, remainingTotal)
        var written = 0L
        try {
            val input = zip.getInputStream(header) ?: throw IOException("读不到压缩包条目：${header.fileName}")
            input.use { source ->
                target.outputStream().use { sink ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > cap) {
                            throw ZipLimitException("压缩包解压后过大（上限 ${MAX_TOTAL_BYTES / 1024 / 1024}MB）")
                        }
                        sink.write(buffer, 0, read)
                    }
                }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return written
    }
}
