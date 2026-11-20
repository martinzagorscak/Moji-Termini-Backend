package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.dto.DoctorResponse
import com.example.mojiterminibe.doctor.dto.FreeSlotResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.time.OffsetDateTime

@RestController
@RequestMapping("/api/v1/doctors")
class DoctorController {

    private val doctors = listOf(
        DoctorResponse(
            id = 1,
            name = "dr. Marko Babić",
            specialty = "Kardiologija",
            clinic = "Poliklinika Centar",
            address = "Ilica 12, Zagreb",
            phone = "01 4567 890",
            room = "Ordinacija 3",
            freeSlots = listOf(
                FreeSlotResponse(5001, OffsetDateTime.parse("2026-11-24T08:00:00+01:00"), "Ordinacija 3"),
                FreeSlotResponse(5002, OffsetDateTime.parse("2026-11-24T08:30:00+01:00"), "Ordinacija 3"),
                FreeSlotResponse(5003, OffsetDateTime.parse("2027-06-15T09:00:00+02:00"), "Ordinacija 3"),
            ),
        ),
        DoctorResponse(
            id = 2,
            name = "dr. Ana Kovač",
            specialty = "Dermatologija",
            clinic = "Poliklinika Trešnjevka",
            address = "Ozaljska 93, Zagreb",
            phone = "01 3333 444",
            room = null,
            freeSlots = listOf(
                FreeSlotResponse(5101, OffsetDateTime.parse("2026-11-25T10:00:00+01:00"), null),
            ),
        ),
        DoctorResponse(
            id = 3,
            name = "dr. Petra Jurić",
            specialty = "Oftalmologija",
            clinic = "Poliklinika Split",
            address = "Poljička cesta 35, Split",
            phone = "021 456 789",
            room = "Ordinacija 2",
            freeSlots = emptyList(),
        ),
    )

    @GetMapping
    fun getDoctors(
        @RequestParam specialty: String? = null,
    ): List<DoctorResponse> =
        doctors
            .filter { specialty == null || it.specialty.equals(specialty, ignoreCase = true) }
            .sortedWith(compareBy({ it.name }, { it.id }))

    @GetMapping("/{id}")
    fun getDoctor(@PathVariable id: Long): ResponseEntity<DoctorResponse> {
        val doctor = doctors.find { it.id == id } ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok(doctor)
    }

    @GetMapping("/{id}/slots")
    fun getDoctorSlots(@PathVariable id: Long): ResponseEntity<List<FreeSlotResponse>> {
        val doctor = doctors.find { it.id == id } ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok(doctor.freeSlots)
    }
}
