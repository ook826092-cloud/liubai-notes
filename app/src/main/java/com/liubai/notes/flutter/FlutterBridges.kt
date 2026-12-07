package com.liubai.notes.flutter

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.Uri
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 四个桥的 Kotlin 侧实现（开发文档 3.5）。
 *
 * IDL 在 flutter/pigeons/bridges.dart。Pigeon 生成代码需要在有
 * Flutter SDK 的 CI / 本地跑生成后替换本文件的手写通道；在那之前
 * 这里就是正式实现——channel 名与方法名与 IDL 一一对应。
 *
 * [register] 时注入 [LiubaiFlutterHostImpl] 接数据层；宿主返回
 * false（没处理）时才走本地兜底（书签/进度/字号存
 * SharedPreferences，抓取与导出写 filesDir）。
 */
object FlutterBridges {
    const val CHANNEL_BROWSER = "com.liubai.notes.flutter/browser"
    const val CHANNEL_READER = "com.liubai.notes.flutter/reader"
    const val CHANNEL_IMAGE = "com.liubai.notes.flutter/image"
    const val CHANNEL_THEME = "com.liubai.notes.flutter/theme"

    /** 主工程注入的宿主实现。为 null 时用本地兜底。 */
    @Volatile
    var host: LiubaiFlutterHost? = null

    private var browserChannel: MethodChannel? = null
    private var readerChannel: MethodChannel? = null
    private var themeChannel: MethodChannel? = null

    /** 宿主 Activity 关闭整页的回调，由 Activity 注册。 */
    @Volatile
    var closePageHandler: (() -> Unit)? = null

    fun register(
        engine: FlutterEngine,
        context: Context,
    ) {
        if (host == null) host = LiubaiFlutterHostImpl
        val appContext = context.applicationContext
        val messenger = engine.dartExecutor.binaryMessenger

        browserChannel =
            MethodChannel(messenger, CHANNEL_BROWSER).apply {
                setMethodCallHandler { call, result ->
                    handleBrowserCall(appContext, call, result)
                }
            }
        readerChannel =
            MethodChannel(messenger, CHANNEL_READER).apply {
                setMethodCallHandler { call, result ->
                    handleReaderCall(appContext, call, result)
                }
            }
        MethodChannel(messenger, CHANNEL_IMAGE).setMethodCallHandler { call, result ->
            handleImageCall(call, result)
        }
        themeChannel =
            MethodChannel(messenger, CHANNEL_THEME).apply {
                setMethodCallHandler { call, result ->
                    when (call.method) {
                        "getTheme" -> result.success(themeMap(appContext))
                        else -> result.notImplemented()
                    }
                }
            }
    }

    /** 引擎销毁时清掉通道引用，避免推给已死的引擎。 */
    fun detach() {
        browserChannel = null
        readerChannel = null
        themeChannel = null
    }

    /** 引擎活着时推新地址（热启动）。推不到不报错，Dart 会拉暂存。 */
    fun pushNavigateTo(url: String) {
        browserChannel?.invokeMethod("navigateTo", mapOf("url" to url))
    }

    fun pushLoadDocument(noteId: String) {
        readerChannel?.invokeMethod("loadDocument", mapOf("noteId" to noteId))
    }

    fun pushThemeChanged(context: Context) {
        themeChannel?.invokeMethod("themeChanged", themeMap(context.applicationContext))
    }

    // ---- BrowserBridge ----

    private fun handleBrowserCall(
        context: Context,
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        when (call.method) {
            "getPendingBrowserUrl" -> {
                result.success(PendingFlutterRequests.pendingBrowserUrl)
            }

            "openUrl" -> {
                val url = call.argument<String>("url").orEmpty()
                PendingFlutterRequests.pendingBrowserUrl = url
                pushNavigateTo(url)
                result.success(null)
            }

            "captureMarkdown" -> {
                val title = call.argument<String>("title").orEmpty()
                val url = call.argument<String>("url").orEmpty()
                val markdown = call.argument<String>("markdown").orEmpty()
                val ok =
                    host?.onCaptureMarkdown(title, url, markdown) == true ||
                        writeCaptureFile(context, title, markdown)
                result.success(ok)
            }

            "saveLink" -> {
                val title = call.argument<String>("title").orEmpty()
                val url = call.argument<String>("url").orEmpty()
                val ok =
                    host?.onSaveLink(title, url) == true ||
                        run {
                            addBookmark(context, title, url)
                            true
                        }
                result.success(ok)
            }

            "addBookmark" -> {
                addBookmark(
                    context,
                    call.argument<String>("title").orEmpty(),
                    call.argument<String>("url").orEmpty(),
                )
                result.success(null)
            }

            "removeBookmark" -> {
                removeBookmark(context, call.argument<String>("url").orEmpty())
                result.success(null)
            }

            "listBookmarks" -> {
                result.success(listBookmarks(context))
            }

            "openExternal" -> {
                openExternal(context, call.argument<String>("url").orEmpty())
                result.success(null)
            }

            "closePage" -> {
                closePageHandler?.invoke()
                result.success(null)
            }

            else -> {
                result.notImplemented()
            }
        }
    }

    // ---- ReaderBridge ----

    private fun handleReaderCall(
        context: Context,
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        when (call.method) {
            "getPendingReaderNoteId" -> {
                result.success(PendingFlutterRequests.pendingReaderNoteId)
            }

            "getDocument" -> {
                val noteId = call.argument<String>("noteId").orEmpty()
                val document =
                    host?.readerDocument(noteId)
                        ?: PendingFlutterRequests.readerDocument(noteId)
                if (document == null) {
                    result.success(null)
                } else {
                    val prefs = prefs(context)
                    result.success(
                        mapOf(
                            "noteId" to document.noteId,
                            "title" to document.title,
                            "markdown" to document.markdown,
                            "fontSize" to prefs.getFloat(fontSizeKey(noteId), 17f).toDouble(),
                            "progress" to prefs.getFloat(progressKey(noteId), 0f).toDouble(),
                            "blockIndex" to prefs.getInt(blockIndexKey(noteId), 0),
                        ),
                    )
                }
            }

            "saveProgress" -> {
                val noteId = call.argument<String>("noteId").orEmpty()
                val progress = call.argument<Number>("progress")?.toDouble() ?: 0.0
                val blockIndex = call.argument<Number>("blockIndex")?.toInt() ?: 0
                host?.onReaderProgress(noteId, progress, blockIndex)
                prefs(context)
                    .edit()
                    .putFloat(progressKey(noteId), progress.toFloat())
                    .putInt(blockIndexKey(noteId), blockIndex)
                    .apply()
                result.success(null)
            }

            "saveFontSize" -> {
                val noteId = call.argument<String>("noteId").orEmpty()
                val fontSize = call.argument<Number>("fontSize")?.toDouble() ?: 17.0
                host?.onReaderFontSize(noteId, fontSize)
                prefs(context)
                    .edit()
                    .putFloat(fontSizeKey(noteId), fontSize.toFloat())
                    .apply()
                result.success(null)
            }

            "exportMarkdown" -> {
                val noteId = call.argument<String>("noteId").orEmpty()
                val title = call.argument<String>("title").orEmpty()
                val markdown = call.argument<String>("markdown").orEmpty()
                val ok =
                    host?.onExportMarkdown(noteId, title, markdown) == true ||
                        writeCaptureFile(context, title, markdown)
                result.success(ok)
            }

            "convertToNote" -> {
                val noteId = call.argument<String>("noteId").orEmpty()
                val title = call.argument<String>("title").orEmpty()
                val markdown = call.argument<String>("markdown").orEmpty()
                val ok =
                    host?.onConvertToNote(noteId, title, markdown) == true ||
                        writeCaptureFile(context, title, markdown)
                result.success(ok)
            }

            "openLink" -> {
                val url = call.argument<String>("url").orEmpty()
                val handled = host?.onReaderOpenLink(url) ?: false
                if (!handled) {
                    // 外链默认进内置浏览器（开发文档 7.11）。
                    FlutterPages.openBrowser(context, url)
                }
                result.success(null)
            }

            "closePage" -> {
                closePageHandler?.invoke()
                result.success(null)
            }

            else -> {
                result.notImplemented()
            }
        }
    }

    // ---- ImageBridge ----

    private fun handleImageCall(
        call: MethodCall,
        result: MethodChannel.Result,
    ) {
        when (call.method) {
            "resolveImage" -> {
                val ref = call.argument<String>("ref").orEmpty()
                val noteId = call.argument<String>("noteId")
                // 宿主 LiubaiImage 解析成本地路径；没接时只放行
                // 绝对路径与 http(s)，相对引用返回 null 画灰块。
                val resolved =
                    host?.resolveImage(ref, noteId)
                        ?: ref.takeIf {
                            it.startsWith("/") ||
                                it.startsWith("file://") ||
                                it.startsWith("http://") ||
                                it.startsWith("https://")
                        }
                result.success(resolved)
            }

            else -> {
                result.notImplemented()
            }
        }
    }

    // ---- ThemeBridge ----

    private fun themeMap(context: Context): Map<String, Any?> {
        val nightMode =
            context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK
        val isDark =
            host?.isDarkTheme()
                ?: (nightMode == Configuration.UI_MODE_NIGHT_YES)
        // 色值跟开发文档 5.1 逐项对齐，ARGB 整数。
        return mapOf(
            "isDark" to isDark,
            "primaryColor" to 0xFFFFD60A.toInt(),
            "backgroundColor" to if (isDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(),
            "textColor" to if (isDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
            "fontFamily" to host?.readerFontFamily(),
        )
    }

    // ---- 本地兜底存储 ----

    private const val PREFS_NAME = "liubai_flutter"
    private const val KEY_BOOKMARKS = "bookmarks"

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun progressKey(noteId: String) = "reader_progress_$noteId"

    private fun blockIndexKey(noteId: String) = "reader_block_$noteId"

    private fun fontSizeKey(noteId: String) = "reader_font_size_$noteId"

    private fun listBookmarks(context: Context): List<Map<String, String>> {
        val raw = prefs(context).getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                mapOf(
                    "title" to item.optString("title"),
                    "url" to item.optString("url"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveBookmarks(
        context: Context,
        bookmarks: List<Map<String, String>>,
    ) {
        val array = JSONArray()
        bookmarks.forEach { bookmark ->
            array.put(
                JSONObject()
                    .put("title", bookmark["title"].orEmpty())
                    .put("url", bookmark["url"].orEmpty()),
            )
        }
        prefs(context).edit().putString(KEY_BOOKMARKS, array.toString()).apply()
    }

    private fun addBookmark(
        context: Context,
        title: String,
        url: String,
    ) {
        if (url.isEmpty()) return
        val rest = listBookmarks(context).filter { it["url"] != url }
        saveBookmarks(context, listOf(mapOf("title" to title, "url" to url)) + rest)
    }

    private fun removeBookmark(
        context: Context,
        url: String,
    ) {
        saveBookmarks(context, listBookmarks(context).filter { it["url"] != url })
    }

    /** 抓取/导出/转笔记的兜底落点：filesDir/liubai_captures/。 */
    private fun writeCaptureFile(
        context: Context,
        title: String,
        markdown: String,
    ): Boolean =
        runCatching {
            val dir = File(context.filesDir, "liubai_captures").apply { mkdirs() }
            val safeTitle =
                title
                    .ifEmpty { "未命名" }
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    .take(60)
            val file = File(dir, "$safeTitle-${System.currentTimeMillis()}.md")
            file.writeText(markdown)
            true
        }.getOrDefault(false)

    private fun openExternal(
        context: Context,
        url: String,
    ) {
        if (url.isEmpty()) return
        runCatching {
            val intent =
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            context.startActivity(intent)
        }
    }
}

/**
 * 主工程接数据层时实现的宿主接口。所有方法都有默认实现，
 * 只覆盖关心的即可；返回 false 表示没处理，走本地兜底。
 */
interface LiubaiFlutterHost {
    /** 抓取为 Markdown 落地（新建笔记 / 挂到当前笔记）。 */
    fun onCaptureMarkdown(
        title: String,
        url: String,
        markdown: String,
    ): Boolean = false

    /** 只存链接。 */
    fun onSaveLink(
        title: String,
        url: String,
    ): Boolean = false

    /** 按 noteId 取阅读文档；返回 null 时用 openReader 的暂存。 */
    fun readerDocument(noteId: String): ReaderDocument? = null

    fun onReaderProgress(
        noteId: String,
        progress: Double,
        blockIndex: Int,
    ) = Unit

    fun onReaderFontSize(
        noteId: String,
        fontSize: Double,
    ) = Unit

    fun onExportMarkdown(
        noteId: String,
        title: String,
        markdown: String,
    ): Boolean = false

    fun onConvertToNote(
        noteId: String,
        title: String,
        markdown: String,
    ): Boolean = false

    /** 阅读页点外链。返回 true 表示已处理，否则进内置浏览器。 */
    fun onReaderOpenLink(url: String): Boolean = false

    /** 图片引用解析成本地路径（LiubaiImage，开发文档 3.5）。 */
    fun resolveImage(
        ref: String,
        noteId: String?,
    ): String? = null

    /** 深浅色覆盖；null 跟随系统。 */
    fun isDarkTheme(): Boolean? = null

    /** 阅读正文字体名（用户导入字体注册后的 family），null 用系统字体。 */
    fun readerFontFamily(): String? = null
}
