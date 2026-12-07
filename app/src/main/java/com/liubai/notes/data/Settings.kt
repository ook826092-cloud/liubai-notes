package com.liubai.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 备忘录列表的排序方式。key 落盘，label 给界面显示，两者都不要随便改。 */
enum class NoteSort(
    val key: String,
    val label: String,
) {
    UPDATED("updated", "修改时间"),
    CREATED("created", "创建时间"),
    TITLE("title", "标题"),
    ;

    companion object {
        /** 读到不认识的 key（旧版本残留或数据损坏）就回落默认排序，不让设置把列表带崩。 */
        fun fromKey(key: String?): NoteSort = entries.firstOrNull { it.key == key } ?: UPDATED
    }
}

/**
 * 设置项，落在 SharedPreferences 里，不引新依赖。
 * 读出来的值都包成 StateFlow，界面直接 collect，改一项别的页面立刻跟着变。
 * init 必须在读设置前调一次（Application 启动时）；没 init 时 setter 只改内存值，不落盘。
 */
object Settings {
    private const val FILE = "liubai-settings"
    private const val KEY_SORT = "note-sort"
    private const val KEY_SHOW_PREVIEW = "show-preview"
    private const val KEY_KEEP_TRASH = "keep-trash-30-days"

    /** 最近删除的保留时长：30 天。过期清理的 cutoff = 现在 - 这个值。 */
    const val TRASH_RETENTION_MILLIS = 30L * 24L * 60L * 60L * 1000L

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _noteSort = MutableStateFlow(NoteSort.UPDATED)
    val noteSort: StateFlow<NoteSort> = _noteSort.asStateFlow()

    private val _showPreview = MutableStateFlow(true)
    val showPreview: StateFlow<Boolean> = _showPreview.asStateFlow()

    private val _keepTrash30Days = MutableStateFlow(true)
    val keepTrash30Days: StateFlow<Boolean> = _keepTrash30Days.asStateFlow()

    fun init(context: Context) {
        // 用 applicationContext，避免把 Activity 引用留在单例里泄漏。
        val store = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = store
        _noteSort.value = NoteSort.fromKey(store.getString(KEY_SORT, null))
        _showPreview.value = store.getBoolean(KEY_SHOW_PREVIEW, true)
        _keepTrash30Days.value = store.getBoolean(KEY_KEEP_TRASH, true)
    }

    fun setNoteSort(sort: NoteSort) {
        _noteSort.value = sort
        prefs?.edit()?.putString(KEY_SORT, sort.key)?.apply()
    }

    fun setShowPreview(enabled: Boolean) {
        _showPreview.value = enabled
        prefs?.edit()?.putBoolean(KEY_SHOW_PREVIEW, enabled)?.apply()
    }

    fun setKeepTrash30Days(enabled: Boolean) {
        _keepTrash30Days.value = enabled
        prefs?.edit()?.putBoolean(KEY_KEEP_TRASH, enabled)?.apply()
    }
}
