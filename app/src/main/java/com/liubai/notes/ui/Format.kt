package com.liubai.notes.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val timeFormat = SimpleDateFormat("HH:mm", Locale.CHINA)
private val monthDayFormat = SimpleDateFormat("M月d日", Locale.CHINA)
private val fullFormat = SimpleDateFormat("yyyy年M月d日", Locale.CHINA)

/** 列表右侧的时间：今天给时刻，今年给月日，再早给年月日。 */
fun formatStamp(millis: Long): String {
    if (millis <= 0L) return ""
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    return when {
        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) ->
            timeFormat.format(Date(millis))

        now.get(Calendar.YEAR) == then.get(Calendar.YEAR) -> monthDayFormat.format(Date(millis))

        else -> fullFormat.format(Date(millis))
    }
}

fun isToday(millis: Long): Boolean {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    return now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
}
