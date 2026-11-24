package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.exception.InvalidDateWindowException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class DateWindow(val from: LocalDate, val to: LocalDate) {

    companion object {
        const val DEFAULT_DAYS = 60L
        const val MAX_DAYS = 90L

        fun resolve(from: LocalDate?, to: LocalDate?, today: LocalDate): DateWindow {
            val start = from ?: today
            val end = to ?: start.plusDays(DEFAULT_DAYS)

            if (start.isBefore(today)) {
                throw InvalidDateWindowException("from must not be before today")
            }
            if (end.isBefore(start)) {
                throw InvalidDateWindowException("to must not be before from")
            }
            if (ChronoUnit.DAYS.between(start, end) > MAX_DAYS) {
                throw InvalidDateWindowException("window must be at most $MAX_DAYS days")
            }
            return DateWindow(start, end)
        }
    }

    fun startIn(zone: ZoneId): Instant =
        from.atStartOfDay(zone).toInstant()

    // Start of the day after `to`, so the whole `to` day is included with a strict `<`.
    fun endExclusiveIn(zone: ZoneId): Instant =
        to.plusDays(1).atStartOfDay(zone).toInstant()
}
