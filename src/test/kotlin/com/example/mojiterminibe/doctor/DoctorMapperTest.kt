package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.entity.Clinic
import com.example.mojiterminibe.doctor.entity.Doctor
import com.example.mojiterminibe.doctor.entity.Slot
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.test.assertEquals

class DoctorMapperTest {

    private val clinic = Clinic("Poliklinika Centar", "Ilica 12, Zagreb", zoneId = "Europe/Zagreb")
    private val doctor = Doctor("dr. Marko Babić", "Kardiologija", "01 4567 890", "Ordinacija 3", clinic)
        .apply { id = 1 }

    private fun slotAt(instant: String) = Slot(doctor, Instant.parse(instant), null).apply { id = 1 }

    // Europe/Zagreb switches to summer time on 2027-03-28 at 02:00 local time.
    @Test
    fun `slot before the DST switch gets the winter offset`() {
        val response = slotAt("2027-03-28T00:30:00Z").toResponse(doctor)

        assertEquals(OffsetDateTime.parse("2027-03-28T01:30:00+01:00"), response.startsAt)
    }

    @Test
    fun `slot after the DST switch gets the summer offset`() {
        val response = slotAt("2027-03-28T07:00:00Z").toResponse(doctor)

        assertEquals(OffsetDateTime.parse("2027-03-28T09:00:00+02:00"), response.startsAt)
    }

    @Test
    fun `slot without its own room uses the doctor's default room`() {
        val response = slotAt("2027-03-28T07:00:00Z").toResponse(doctor)

        assertEquals("Ordinacija 3", response.room)
    }
}
