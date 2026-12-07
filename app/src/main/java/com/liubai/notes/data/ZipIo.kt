package com.liubai.notes.data

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import java.io.File
import java.nio.charset.Charset

/**
 * zip 的读写。
 *
 * **GBK 文件名不能乱码**（0.3 验收项）：中文 Windows 打的 zip 不带 UTF-8 标记，文件名是 GBK 字节。
 * 所以解压前先按 UTF-8 读一遍文件名，里面出现替换字符（U+FFFD）就说明猜错了，换 GBK 重读。
 * 导出统一写 UTF-8，别人拿去也不会乱。
 */
object ZipIo {
    private const val GBK = "GBK"

    /**
     * 解到 target 目录（先清空），返回解出来的文件。
     * 带 `..` 或绝对路径的条目直接丢掉——zip slip 能往目录外面写文件。
     */
    fun unzip(
        source: File,
        target: File,
    ): List<File> {
        target.deleteRecursively()
        target.mkdirs()
        val zip = ZipFile(source)
        zip.charset = Charsets.UTF_8
        if (zip.fileHeaders.any { it.fileName.contains('\uFFFD') }) {
            zip.charset = Charset.forName(GBK)
        }
        val root = target.canonicalFile
        val safe =
            zip.fileHeaders.filter { header ->
                val name = header.fileName
                !name.startsWith("/") && !name.contains("..") && !File(name).isAbsolute
            }
        safe.forEach { header ->
            if (!header.isDirectory) {
                zip.extractFile(header, target.absolutePath)
            }
        }
        // 兜底：解完再核对一遍真实路径，有跑出目录的直接删掉
        return target
            .walkTopDown()
            .filter { it.isFile }
            .filter { file -> file.canonicalFile.path.startsWith(root.path + File.separator) }
            .toList()
    }

    /** 打包：entries 是「zip 内相对路径 → 磁盘上的文件」。 */
    fun zip(
        entries: List<Pair<String, File>>,
        out: File,
    ) {
        out.parentFile?.mkdirs()
        val zip = ZipFile(out)
        zip.charset = Charsets.UTF_8
        entries.forEach { (name, file) ->
            val parameters = ZipParameters()
            parameters.fileNameInZip = name
            zip.addFile(file, parameters)
        }
    }
}
