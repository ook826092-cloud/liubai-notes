package com.liubai.notes

import com.liubai.notes.data.ZipIo
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * zip 这块最容易出的事是文件名乱码和路径穿越，所以单测就盯这两条。
 * zip4j 是纯 Java，不碰 Android，这组测试在 CI 的 `:app:test` 里就能跑。
 */
class ZipTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun pack(
        name: String,
        entryName: String,
        charset: Charset,
    ): File {
        val payload = folder.newFile("payload-${name}.txt").apply { writeText("内容") }
        val source = folder.newFile(name)
        val zip = ZipFile(source)
        zip.charset = charset
        val parameters = ZipParameters()
        parameters.fileNameInZip = entryName
        zip.addFile(payload, parameters)
        return source
    }

    @Test
    fun utf8_names_round_trip() {
        val source = pack("utf8.zip", "中文笔记.md", Charsets.UTF_8)
        val out = folder.newFolder("out-utf8")

        val files = ZipIo.unzip(source, out)

        assertEquals(1, files.size)
        assertEquals("中文笔记.md", files[0].name)
        assertEquals("内容", files[0].readText())
    }

    @Test
    fun gbk_names_are_not_mangled() {
        // 中文 Windows 打的包：文件名是 GBK 字节、没有 UTF-8 标记。按 UTF-8 读会出替换字符，要能认出来换 GBK
        val source = pack("gbk.zip", "中文笔记.md", Charset.forName("GBK"))
        val out = folder.newFolder("out-gbk")

        val files = ZipIo.unzip(source, out)

        assertEquals(1, files.size)
        assertEquals("中文笔记.md", files[0].name)
    }

    @Test
    fun entries_escaping_the_target_are_dropped() {
        val source = folder.newFile("evil.zip")
        ZipOutputStream(source.outputStream()).use { stream ->
            stream.putNextEntry(ZipEntry("../evil.txt"))
            stream.write("坏".toByteArray())
            stream.closeEntry()
        }
        val out = folder.newFolder("out-evil")

        val files = ZipIo.unzip(source, out)

        assertTrue(files.none { it.name == "evil.txt" })
        assertFalse(File(out.parentFile, "evil.txt").exists())
    }

    @Test
    fun packing_writes_the_entry_names_given() {
        val first = folder.newFile("a.txt").apply { writeText("甲") }
        val second = folder.newFile("b.txt").apply { writeText("乙") }
        val target = File(folder.root, "packed.zip")

        ZipIo.zip(listOf("笔记/a.txt" to first, "笔记/b.txt" to second), target)

        val out = folder.newFolder("out-packed")
        val files = ZipIo.unzip(target, out)
        assertEquals(2, files.size)
        assertEquals(setOf("甲", "乙"), files.map { it.readText() }.toSet())
    }
}
