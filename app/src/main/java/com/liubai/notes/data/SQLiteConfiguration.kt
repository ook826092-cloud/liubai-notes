package com.liubai.notes.data

import android.content.Context
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import io.requery.android.database.sqlite.SQLiteCustomExtension
import io.requery.android.database.sqlite.SQLiteDatabaseConfiguration

/**
 * 整个数据库换成自带的 SQLite（系统那份没编 FTS5），并把 simple 分词器当扩展挂上去。
 *
 * simple 分词器是 wangfenjin/simple 编译出来的 `libsimple.so`，放在 `app/src/main/jniLibs/arm64-v8a/`，
 * 所以打包时必须 `jniLibs { useLegacyPackaging = true }`，不然 .so 被压进 APK、按路径找不到。
 *
 * 做法照抄 rikkahub 的 `SQLiteConfiguration`（AGPL-3.0，和留白同许可）。
 */
internal object SQLiteConfiguration {
    fun openHelperFactory(context: Context): RequerySQLiteOpenHelperFactory =
        RequerySQLiteOpenHelperFactory(
            listOf(RequerySQLiteOpenHelperFactory.ConfigurationOptions { configure(context, it) }),
        )

    private fun configure(
        context: Context,
        configuration: SQLiteDatabaseConfiguration,
    ): SQLiteDatabaseConfiguration {
        configuration.customExtensions.add(
            SQLiteCustomExtension(context.applicationInfo.nativeLibraryDir + "/libsimple", null),
        )
        return configuration
    }
}
