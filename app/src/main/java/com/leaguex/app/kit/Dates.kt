package com.leaguex.app.kit

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Dates as the design writes them, "Sat 15 Nov" and "7:00 pm", in the phone's time zone and with non-breaking spaces,
 * so a date or time never splits across lines. Supabase stores timestamps as ISO-8601 text.
 */
object Dates {

    private const val NBSP = '\u00A0'
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    val zone: ZoneId get() = ZoneId.systemDefault()

    fun parse(iso: String?): Instant? = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

    fun now(): String = Instant.now().toString()

    fun day(at: Instant): String = DAY.format(at.atZone(zone)).replace(' ', NBSP)

    fun time(at: Instant): String = TIME.format(at.atZone(zone)).lowercase(Locale.ENGLISH).replace(' ', NBSP)

    fun dayTime(at: Instant): String = day(at) + ", " + time(at)

    fun day(iso: String?): String? = parse(iso)?.let(::day)

    fun time(iso: String?): String? = parse(iso)?.let(::time)

    fun dayTime(iso: String?): String? = parse(iso)?.let(::dayTime)

    /** [date] at [time] in the phone's time zone, as ISO-8601 for Supabase. */
    fun iso(date: LocalDate, time: LocalTime): String = date.atTime(time).atZone(zone).toInstant().toString()

    fun isToday(iso: String?): Boolean = parse(iso)?.atZone(zone)?.toLocalDate() == LocalDate.now(zone)
}
