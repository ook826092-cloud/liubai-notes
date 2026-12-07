package com.liubai.notes.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val timeFormat = SimpleDateFormat("HH:mm", Locale.CHINA)
private val monthDayTimeFormat = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
private val monthDayFormat = SimpleDateFormat("M月d日", Locale.CHINA)
private val fullFormat = SimpleDateFormat("yyyy年M月d日", Locale.CHINA)

/** 列表行尾的时间：今天给时刻，今年给月日，再早给年月日。 */
fun formatStamp(millis: Long): String {
    if (millis <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    return when {
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) -> {
            timeFormat.format(Date(millis))
        }

        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) -> {
            monthDayFormat.format(Date(millis))
        }

        else -> {
            fullFormat.format(Date(millis))
        }
    }
}

/** 编辑页日期行：12月7日 09:41。 */
fun formatDateLine(millis: Long): String {
    if (millis <= 0L) return ""
    return monthDayTimeFormat.format(Date(millis))
}

/** 最近删除行副标题：删除于 12月5日。 */
fun formatDeletedAt(millis: Long): String {
    if (millis <= 0L) return ""
    return "删除于 " + monthDayFormat.format(Date(millis))
}

/** 大标题下的副标题：4 个备忘录。 */
fun formatNoteCount(count: Int): String = "$count 条备忘录"

fun isToday(millis: Long): Boolean {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    return now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
}
