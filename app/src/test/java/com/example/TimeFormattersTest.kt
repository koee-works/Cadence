package com.example

import com.example.ui.util.TimeFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.Calendar

class TimeFormattersTest {

    @Test
    fun formatHourLabel_formats12HourAnd24HourCorrectly() {
        assertEquals("12 AM", TimeFormatters.formatHourLabel(0, use24Hour = false))
        assertEquals("7 AM", TimeFormatters.formatHourLabel(7, use24Hour = false))
        assertEquals("12 PM", TimeFormatters.formatHourLabel(12, use24Hour = false))
        assertEquals("7 PM", TimeFormatters.formatHourLabel(19, use24Hour = false))

        assertEquals("00:00", TimeFormatters.formatHourLabel(0, use24Hour = true))
        assertEquals("07:00", TimeFormatters.formatHourLabel(7, use24Hour = true))
        assertEquals("19:00", TimeFormatters.formatHourLabel(19, use24Hour = true))
    }

    @Test
    fun hourAndMinute_and_localDateKey_distinguishHoursAndDays() {
        val morning = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 9, 25, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val evening = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 21, 5, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val previousDay = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 7, 21, 5, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertEquals(9 to 25, TimeFormatters.hourAndMinute(morning))
        assertEquals(21 to 5, TimeFormatters.hourAndMinute(evening))
        assertEquals(TimeFormatters.localDateKey(morning), TimeFormatters.localDateKey(evening))
        assertNotEquals(TimeFormatters.localDateKey(evening), TimeFormatters.localDateKey(previousDay))
    }
}
