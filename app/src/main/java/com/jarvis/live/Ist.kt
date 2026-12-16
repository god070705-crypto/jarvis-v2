package com.jarvis.live

import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

object Ist {
    val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
    fun now(): ZonedDateTime = ZonedDateTime.now(ZONE)
    fun dateStr(d: ZonedDateTime = now()) = String.format(Locale.US, "%02d/%02d/%04d", d.dayOfMonth, d.monthValue, d.year)
    fun clock24(d: ZonedDateTime = now()) = String.format(Locale.US, "%02d:%02d", d.hour, d.minute)
    fun dayName(d: ZonedDateTime = now()): String = when (d.dayOfWeek) {
        DayOfWeek.MONDAY -> "Monday"; DayOfWeek.TUESDAY -> "Tuesday"; DayOfWeek.WEDNESDAY -> "Wednesday"
        DayOfWeek.THURSDAY -> "Thursday"; DayOfWeek.FRIDAY -> "Friday"; DayOfWeek.SATURDAY -> "Saturday"
        else -> "Sunday"
    }
    fun spoken(d: ZonedDateTime = now()): String {
        val h = d.hour; val m = d.minute
        val part = when { h < 4 -> "रात"; h < 12 -> "सुबह"; h < 16 -> "दोपहर"; h < 20 -> "शाम"; else -> "रात" }
        val h12 = if (h % 12 == 0) 12 else h % 12
        return if (m == 0) "$part $h12 बजे" else "$part $h12:${String.format(Locale.US, "%02d", m)}"
    }
    fun summary(d: ZonedDateTime = now()) = "${dayName(d)}, ${dateStr(d)}, ${clock24(d)} (24h) = ${spoken(d)} IST"
}
