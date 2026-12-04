package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.dto.BookAppointmentRequest
import jakarta.validation.Validation
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Normalisation and validation of the booking body (SPEC.md, POST /api/v1/me/appointments), without Spring:
 * the same Bean Validation engine Spring uses, called directly.
 */
class BookAppointmentRequestTest {

    private val validator = Validation.buildDefaultValidatorFactory().validator

    // "field: message" for every violation, sorted so the assertions do not depend on order.
    private fun violations(request: BookAppointmentRequest): List<String> =
        validator.validate(request).map { "${it.propertyPath}: ${it.message}" }.sorted()

    // Normalisation

    @Test
    fun `note is trimmed`() {
        assertEquals("Donijeti nalaze", BookAppointmentRequest(5001, "  Donijeti nalaze  ").note)
    }

    @Test
    fun `blank note becomes null`() {
        assertNull(BookAppointmentRequest(5001, "   ").note)
        assertNull(BookAppointmentRequest(5001, "").note)
    }

    @Test
    fun `missing note stays null`() {
        assertNull(BookAppointmentRequest(5001, null).note)
    }

    // Validation

    @Test
    fun `valid request has no violations`() {
        assertTrue(violations(BookAppointmentRequest(5001, "Donijeti nalaze EKG-a")).isEmpty())
    }

    @Test
    fun `note of 500 characters with surrounding spaces is valid, because length is checked after trimming`() {
        val note = "  " + "a".repeat(500) + "  "

        assertTrue(violations(BookAppointmentRequest(5001, note)).isEmpty())
    }

    @Test
    fun `note of 501 characters is rejected`() {
        val note = "a".repeat(501)

        assertEquals(listOf("note: size must be between 0 and 500"), violations(BookAppointmentRequest(5001, note)))
    }

    @Test
    fun `note with a control character is rejected`() {
        assertEquals(
            listOf("note: must not contain control characters"),
            violations(BookAppointmentRequest(5001, "Donijeti\u0000nalaze")),
        )
    }

    @Test
    fun `missing slotId is reported on slotId`() {
        assertEquals(listOf("slotId: must not be null"), violations(BookAppointmentRequest(null, null)))
    }

    @Test
    fun `slotId must be positive`() {
        assertEquals(listOf("slotId: must be greater than 0"), violations(BookAppointmentRequest(0, null)))
        assertEquals(listOf("slotId: must be greater than 0"), violations(BookAppointmentRequest(-5, null)))
    }
}
