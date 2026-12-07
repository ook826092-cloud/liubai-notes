package com.liubai.notes.flutter

import android.app.Activity
import android.content.Context
import android.content.Intent

/**
 * Flutter 整页的原生入口（开发文档 3.5）。
 *
 * 只有两个整页：浏览器、Markdown 阅读。共用一个 FlutterEngine，
 * 用 route 区分；冷启动不预初始化，首次进页才建引擎。
 *
 * 大 markdown 不走 intent：openReader 把正文暂存在
 * [PendingFlutterRequests]，Dart 拿 noteId 经 ReaderBridge 拉。
 */
object FlutterPages {
    /** 打开浏览器整页。[url] 为空时进起始页（书签列表）。 */
    fun openBrowser(
        context: Context,
        url: String,
    ) {
        PendingFlutterRequests.pendingBrowserUrl = url
        val intent =
            Intent(context, LiubaiFlutterActivity::class.java).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(LiubaiFlutterActivity.EXTRA_ROUTE, LiubaiFlutterActivity.ROUTE_BROWSER)
                putExtra(LiubaiFlutterActivity.EXTRA_URL, url)
            }
        context.startActivity(intent)
    }

    /** 打开 Markdown 阅读整页。正文只进暂存表，不进 intent。 */
    fun openReader(
        context: Context,
        noteId: String,
        title: String,
        markdown: String,
    ) {
        PendingFlutterRequests.putReaderDocument(
            ReaderDocument(noteId = noteId, title = title, markdown = markdown),
        )
        PendingFlutterRequests.pendingReaderNoteId = noteId
        val intent =
            Intent(context, LiubaiFlutterActivity::class.java).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(LiubaiFlutterActivity.EXTRA_ROUTE, LiubaiFlutterActivity.ROUTE_READER)
                putExtra(LiubaiFlutterActivity.EXTRA_NOTE_ID, noteId)
                putExtra(LiubaiFlutterActivity.EXTRA_TITLE, title)
            }
        context.startActivity(intent)
    }
}

/** 阅读文档的暂存形态。进度与字号由桥从本地存储回填。 */
data class ReaderDocument(
    val noteId: String,
    val title: String,
    val markdown: String,
)

/**
 * 原生到 Dart 的待办请求暂存。
 *
 * 冷启动：Dart 注册完通道后主动拉（getPendingBrowserUrl /
 * getPendingReaderNoteId）。热启动（引擎已活着）：宿主 Activity
 * 直接经通道推 navigateTo / loadDocument，暂存同时保留，
 * 推失败时 Dart 下次拉取还能拿到。
 */
object PendingFlutterRequests {
    @Volatile
    var pendingBrowserUrl: String? = null

    @Volatile
    var pendingReaderNoteId: String? = null

    private val readerDocuments = LinkedHashMap<String, ReaderDocument>()

    @Synchronized
    fun putReaderDocument(document: ReaderDocument) {
        // 只留最近几篇，避免大 markdown 在内存里堆积。
        readerDocuments[document.noteId] = document
        while (readerDocuments.size > 4) {
            val oldest = readerDocuments.keys.first()
            readerDocuments.remove(oldest)
        }
    }

    @Synchronized
    fun readerDocument(noteId: String): ReaderDocument? = readerDocuments[noteId]
}
