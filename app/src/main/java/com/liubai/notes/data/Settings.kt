package com.liubai.notes.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 备忘录列表的排序方式。 */
enum class NoteSort(
    val key: String,
    val label: String,
) {
    UPDATED("updated", "修改时间"),
    CREATED("created", "创建时间"),
    TITLE("title", "标题"),
    ;

    companion object {
        fun fromKey(key: String?): NoteSort = entries.firstOrNull { it.key == key } ?: UPDATED
    }
}

/**
 * 设置项，落在 SharedPreferences 里，不引新依赖。
 * 读出来的值都包成 StateFlow，界面直接 collect，改一项别的页面立刻跟着变。
 */
object Settings {
    private const val FILE = "liubai-settings"
    private const val KEY_SORT = "note-sort"
    private const val KEY_SHOW_PREVIEW = "show-preview"
    private const val KEY_KEEP_TRASH = "keep-trash-30-days"

    /** 最近删除的保留时长：30 天。 */
    const val TRASH_RETENTION_MILLIS = 30L * 24L * 60L * 60L * 1000L

    private var prefs: SharedPreferences? = null

    private val _noteSort = MutableStateFlow(NoteSort.UPDATED)
    val noteSort: StateFlow<NoteSort> = _noteSort.asStateFlow()

    private val _showPreview = MutableStateFlow(true)
    val showPreview: StateFlow<Boolean> = _showPreview.asStateFlow()

    private val _keepTrash30Days = MutableStateFlow(true)
    val keepTrash30Days: StateFlow<Boolean> = _keepTrash30Days.asStateFlow()

    fun init(context: Context) {
        val store = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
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
