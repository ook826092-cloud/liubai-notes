package com.liubai.notes.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// SimpleDateFormat 不是线程安全的，每次现造，不共享实例。
private fun format(
    pattern: String,
    ts: Long,
): String = SimpleDateFormat(pattern, Locale.CHINA).format(Date(ts))

private fun sameDay(
    a: Calendar,
    b: Calendar,
): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

/** 列表行的时间：今天给时刻，今年给月日，再早给年月日。 */
fun formatStamp(ts: Long): String {
    if (ts <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = ts }
    return when {
        sameDay(now, then) -> format("HH:mm", ts)
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) -> format("M月d日", ts)
        else -> format("yyyy年M月d日", ts)
    }
}

/** 条数文案：N 条备忘录。 */
fun formatNoteCount(n: Int): String = "$n 条备忘录"

/** 最近删除行副标题：删除于 M月d日。 */
fun formatDeletedAt(ts: Long): String {
    if (ts <= 0L) return ""
    return "删除于 " + format("M月d日", ts)
}

fun isToday(ts: Long): Boolean {
    if (ts <= 0L) return false
    val then = Calendar.getInstance().apply { timeInMillis = ts }
    return sameDay(Calendar.getInstance(), then)
}

/** 编辑页日期行：M月d日 HH:mm。 */
fun formatDateLine(ts: Long): String {
    if (ts <= 0L) return ""
    return format("M月d日 HH:mm", ts)
}
