package com.liubai.notes.flutter

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.embedding.engine.FlutterEngineCache

/**
 * FlutterEngine 生命周期（开发文档 3.5）。
 *
 * 冷启动不预初始化；首次进 Flutter 页时建一个引擎放进
 * [FlutterEngineCache]，浏览器和阅读页共用同一个引擎；
 * 退后台 5 分钟或收到 onTrimMemory（UI 已隐藏级别）时销毁。
 *
 * 销毁只在没有 Activity 附着时真正执行：前台收到 trim 时
 * 先记账，等退后台再销毁，避免把正在显示的页面抽掉。
 */
object LiubaiFlutterEngine {
    const val ENGINE_ID = "liubai_flutter_engine"

    private const val BACKGROUND_DESTROY_DELAY_MS = 5 * 60 * 1000L

    private val handler = Handler(Looper.getMainLooper())
    private var lifecycleRegistered = false
    private var startedActivityCount = 0
    private var flutterActivityAttached = false
    private var destroyPending = false

    private val destroyRunnable = Runnable { destroyEngine() }

    /**
     * 拿到共用引擎，没有就建。只建不跑 Dart 入口：
     * [LiubaiFlutterActivity] 附着时由 embedding 按 initialRoute
     * 执行入口，插件也在那时注册（configureFlutterEngine）。
     */
    @Synchronized
    fun ensureEngine(context: Context): FlutterEngine {
        registerLifecycleCallbacks(context.applicationContext)
        handler.removeCallbacks(destroyRunnable)
        destroyPending = false
        FlutterEngineCache.getInstance().get(ENGINE_ID)?.let { return it }
        val engine = FlutterEngine(context.applicationContext)
        FlutterEngineCache.getInstance().put(ENGINE_ID, engine)
        return engine
    }

    fun cachedEngine(): FlutterEngine? = FlutterEngineCache.getInstance().get(ENGINE_ID)

    /** 宿主 Activity 附着/分离时调用，销毁时机以此为准。 */
    @Synchronized
    fun onFlutterActivityAttached() {
        flutterActivityAttached = true
        handler.removeCallbacks(destroyRunnable)
    }

    @Synchronized
    fun onFlutterActivityDetached() {
        flutterActivityAttached = false
        if (destroyPending) {
            destroyEngine()
        }
    }

    @Synchronized
    private fun destroyEngine() {
        handler.removeCallbacks(destroyRunnable)
        if (flutterActivityAttached) {
            destroyPending = true
            return
        }
        destroyPending = false
        FlutterEngineCache.getInstance().get(ENGINE_ID)?.let { engine ->
            FlutterEngineCache.getInstance().remove(ENGINE_ID)
            FlutterBridges.detach()
            engine.destroy()
        }
    }

    private fun registerLifecycleCallbacks(applicationContext: Context) {
        if (lifecycleRegistered) return
        lifecycleRegistered = true
        val application = applicationContext as? Application ?: return
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    synchronized(this@LiubaiFlutterEngine) {
                        startedActivityCount++
                        // 回到前台，取消退后台销毁计时。
                        handler.removeCallbacks(destroyRunnable)
                    }
                }

                override fun onActivityStopped(activity: Activity) {
                    synchronized(this@LiubaiFlutterEngine) {
                        startedActivityCount--
                        if (startedActivityCount <= 0) {
                            startedActivityCount = 0
                            // 退后台 5 分钟销毁引擎（开发文档 3.5）。
                            handler.removeCallbacks(destroyRunnable)
                            handler.postDelayed(destroyRunnable, BACKGROUND_DESTROY_DELAY_MS)
                        }
                    }
                }

                override fun onActivityCreated(
                    activity: Activity,
                    savedInstanceState: Bundle?,
                ) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    outState: Bundle,
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
        application.registerComponentCallbacks(
            object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    // UI 已隐藏或更严重才销毁；前台的轻量 trim 只记账，
                    // 等 Activity 分离后执行（见 destroyEngine）。
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                        synchronized(this@LiubaiFlutterEngine) { destroyEngine() }
                    }
                }

                override fun onConfigurationChanged(newConfig: Configuration) = Unit

                override fun onLowMemory() {
                    synchronized(this@LiubaiFlutterEngine) { destroyEngine() }
                }
            },
        )
    }
}
