package com.example.mojiterminibe.doctor

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DoctorServiceTest {

    private val service = DoctorService(DoctorRepository())

    @Test
    fun `inactive doctor is not listed`() {
        val ids = service.getDoctors(specialty = null).map { it.id }

        assertEquals(listOf(2L, 1L, 3L), ids)
    }

    @Test
    fun `specialty filter ignores case and skips inactive doctors`() {
        val ids = service.getDoctors(specialty = "KARDIOLOGIJA").map { it.id }

        assertEquals(listOf(1L), ids)
    }

    @Test
    fun `inactive doctor is not found`() {
        assertFailsWith<DoctorNotFoundException> { service.getDoctor(4) }
        assertFailsWith<DoctorNotFoundException> { service.getFreeSlots(4) }
    }

    @Test
    fun `unknown doctor is not found`() {
        assertFailsWith<DoctorNotFoundException> { service.getDoctor(999) }
    }

    @Test
    fun `slot room falls back to doctor's default room`() {
        val rooms = service.getFreeSlots(1).associate { it.id to it.room }

        assertEquals("Ordinacija 3", rooms[5001])
        assertEquals("Ordinacija 5", rooms[5003])
    }
}
