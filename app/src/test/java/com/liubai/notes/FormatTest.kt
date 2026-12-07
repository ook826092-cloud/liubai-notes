package com.liubai.notes

import com.liubai.notes.ui.formatDateLine
import com.liubai.notes.ui.formatDeletedAt
import com.liubai.notes.ui.formatNoteCount
import com.liubai.notes.ui.formatStamp
import com.liubai.notes.ui.isToday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 时间格式是全 App 出现频率最高的一段文字，错了很难看，而且是纯函数，最该先测。
 */
class FormatTest {
    private fun at(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Long =
        Calendar
            .getInstance()
            .apply {
                set(year, month - 1, day, hour, minute, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

    @Test
    fun stamp_today_shows_time_only() {
        val now = System.currentTimeMillis()
        val out = formatStamp(now)
        // HH:mm 五个字符
        assertEquals(5, out.length)
        assertTrue(out[2] == ':')
    }

    @Test
    fun stamp_this_year_shows_month_day() {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -20)
        val out = formatStamp(cal.timeInMillis)
        assertTrue("应该是 M月d日，实际是 $out", out.contains("月") && out.contains("日"))
        assertFalse("今年的不该带年份，实际是 $out", out.contains("年"))
    }

    @Test
    fun stamp_older_year_includes_year() {
        val cal = Calendar.getInstance()
        cal.add(Calendar.YEAR, -2)
        val out = formatStamp(cal.timeInMillis)
        assertTrue("应带年份，实际是 $out", out.contains("年"))
    }

    @Test
    fun zero_and_negative_return_empty() {
        assertEquals("", formatStamp(0L))
        assertEquals("", formatStamp(-1L))
        assertEquals("", formatDateLine(0L))
        assertEquals("", formatDeletedAt(0L))
    }

    @Test
    fun date_line_has_time() {
        val out = formatDateLine(at(2026, 12, 7, 11, 31))
        assertEquals("12月7日 11:31", out)
    }

    @Test
    fun deleted_at_has_prefix() {
        val out = formatDeletedAt(at(2026, 12, 5, 9, 0))
        assertEquals("删除于 12月5日", out)
    }

    @Test
    fun note_count_text() {
        assertEquals("3 条备忘录", formatNoteCount(3))
        assertEquals("0 条备忘录", formatNoteCount(0))
    }

    @Test
    fun is_today_works() {
        assertTrue(isToday(System.currentTimeMillis()))
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -2)
        assertFalse(isToday(cal.timeInMillis))
    }
}
