package com.example.mojiterminibe.patient

import com.example.mojiterminibe.patient.exception.InvalidOibException
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OibTest {

    @Test
    fun `accepts a valid OIB`() {
        val oib = Oib.of("12345678903")

        assertEquals("12345678903", oib.value)
    }

    @Test
    fun `rejects OIB with wrong check digit`() {
        assertFailsWith<InvalidOibException> { Oib.of("12345678901") }
    }

    @Test
    fun `rejects OIB with 10 digits`() {
        assertFalse(Oib.isValid("1234567890"))
    }

    @Test
    fun `rejects OIB with 12 digits`() {
        assertFalse(Oib.isValid("123456789030"))
    }

    @Test
    fun `rejects OIB with a letter`() {
        assertFalse(Oib.isValid("1234567890a"))
    }

    @Test
    fun `check digit 0 is computed correctly`() {
        // (11 - a) is 10 for this OIB, which maps to check digit 0.
        assertTrue(Oib.isValid("69435151530"))
    }

    @Test
    fun `masks all but the last two digits`() {
        assertEquals("*********03", Oib.of("12345678903").masked())
    }

    @Test
    fun `toString is masked so the OIB never ends up in logs`() {
        assertEquals("*********03", Oib.of("12345678903").toString())
    }

    @Test
    fun `two OIBs with the same digits are equal`() {
        assertEquals(Oib.of("12345678903"), Oib.of("12345678903"))
        assertEquals(Oib.of("12345678903").hashCode(), Oib.of("12345678903").hashCode())
    }

    @Test
    fun `exception message does not contain the OIB`() {
        val exception = assertFailsWith<InvalidOibException> { Oib.of("12345678901") }

        assertFalse(exception.message.orEmpty().contains("12345678901"))
    }
}
