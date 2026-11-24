package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.exception.InvalidDateWindowException
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DateWindowTest {

    private val today = LocalDate.of(2026, 11, 24)
    private val zagreb = ZoneId.of("Europe/Zagreb")

    @Test
    fun `defaults to today plus 60 days`() {
        val window = DateWindow.resolve(from = null, to = null, today = today)

        assertEquals(DateWindow(today, today.plusDays(60)), window)
    }

    @Test
    fun `to defaults to from plus 60 days`() {
        val from = today.plusDays(10)

        val window = DateWindow.resolve(from = from, to = null, today = today)

        assertEquals(DateWindow(from, from.plusDays(60)), window)
    }

    @Test
    fun `window of exactly 90 days is allowed`() {
        val window = DateWindow.resolve(from = today, to = today.plusDays(90), today = today)

        assertEquals(today.plusDays(90), window.to)
    }

    @Test
    fun `window longer than 90 days is rejected`() {
        assertFailsWith<InvalidDateWindowException> {
            DateWindow.resolve(from = today, to = today.plusDays(91), today = today)
        }
    }

    @Test
    fun `from before today is rejected`() {
        assertFailsWith<InvalidDateWindowException> {
            DateWindow.resolve(from = today.minusDays(1), to = null, today = today)
        }
    }

    @Test
    fun `to before from is rejected`() {
        assertFailsWith<InvalidDateWindowException> {
            DateWindow.resolve(from = today.plusDays(5), to = today.plusDays(4), today = today)
        }
    }

    @Test
    fun `bounds are start of from day and start of the day after to, in the given zone`() {
        val window = DateWindow(today, today)

        assertEquals(Instant.parse("2026-11-23T23:00:00Z"), window.startIn(zagreb))
        assertEquals(Instant.parse("2026-11-24T23:00:00Z"), window.endExclusiveIn(zagreb))
    }
}
