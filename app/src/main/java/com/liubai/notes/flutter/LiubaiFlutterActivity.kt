package com.liubai.notes.flutter

import android.content.Intent
import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

/**
 * Flutter 整页的宿主 Activity（开发文档 3.5）。
 *
 * 用缓存引擎（浏览器与阅读共用），initialRoute 只在引擎首次
 * 执行 Dart 入口时生效；引擎已活着时新的打开请求经桥推
 * navigateTo / loadDocument。大 markdown 不走 intent，
 * extras 只带 route / url / noteId / title，正文经桥拉。
 *
 * manifest 注册片段见汇报（本文件不直接改 manifest）。
 */
class LiubaiFlutterActivity : FlutterActivity() {
    companion object {
        const val EXTRA_ROUTE = "liubai_route"
        const val EXTRA_URL = "liubai_url"
        const val EXTRA_NOTE_ID = "liubai_note_id"
        const val EXTRA_TITLE = "liubai_title"

        const val ROUTE_BROWSER = "/browser"
        const val ROUTE_READER = "/reader"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 首次进页才建引擎，冷启动不预初始化（开发文档 3.5）。
        LiubaiFlutterEngine.ensureEngine(this)
        super.onCreate(savedInstanceState)
        LiubaiFlutterEngine.onFlutterActivityAttached()
        FlutterBridges.closePageHandler = { finish() }
        applyIntent(intent, pushToDart = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 热启动：引擎已活着，直接经桥推新页面。
        applyIntent(intent, pushToDart = true)
    }

    override fun onDestroy() {
        if (FlutterBridges.closePageHandler != null) {
            FlutterBridges.closePageHandler = null
        }
        LiubaiFlutterEngine.onFlutterActivityDetached()
        super.onDestroy()
    }

    /** 共用缓存引擎，不随 Activity 销毁。 */
    override fun getCachedEngineId(): String = LiubaiFlutterEngine.ENGINE_ID

    override fun shouldDestroyEngineWithHost(): Boolean = false

    /** 首次执行 Dart 入口时的 route；之后靠桥推送切换。 */
    override fun getInitialRoute(): String = intent?.getStringExtra(EXTRA_ROUTE) ?: ROUTE_BROWSER

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        // super 负责插件注册（flutter_inappwebview 等），不能省。
        super.configureFlutterEngine(flutterEngine)
        FlutterBridges.register(flutterEngine, this)
    }

    private fun applyIntent(
        intent: Intent?,
        pushToDart: Boolean,
    ) {
        if (intent == null) return
        when (intent.getStringExtra(EXTRA_ROUTE)) {
            ROUTE_READER -> {
                val noteId = intent.getStringExtra(EXTRA_NOTE_ID).orEmpty()
                if (noteId.isNotEmpty()) {
                    PendingFlutterRequests.pendingReaderNoteId = noteId
                    if (pushToDart) {
                        FlutterBridges.pushLoadDocument(noteId)
                    }
                }
            }

            else -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                PendingFlutterRequests.pendingBrowserUrl = url
                if (pushToDart && url.isNotEmpty()) {
                    FlutterBridges.pushNavigateTo(url)
                }
            }
        }
    }
}
