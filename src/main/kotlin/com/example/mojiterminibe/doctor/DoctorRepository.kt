package com.example.mojiterminibe.doctor

import org.springframework.stereotype.Repository
import java.time.OffsetDateTime

@Repository
class DoctorRepository {

    private val centar = Clinic(1, "Poliklinika Centar", "Ilica 12, Zagreb")
    private val tresnjevka = Clinic(2, "Poliklinika Trešnjevka", "Ozaljska 93, Zagreb")
    private val split = Clinic(3, "Poliklinika Split", "Poljička cesta 35, Split")

    private val doctors = listOf(
        Doctor(
            id = 1,
            name = "dr. Marko Babić",
            specialty = "Kardiologija",
            phone = "01 4567 890",
            defaultRoom = "Ordinacija 3",
            clinic = centar,
            active = true,
            slots = listOf(
                Slot(5001, OffsetDateTime.parse("2026-11-24T08:00:00+01:00"), null),
                Slot(5002, OffsetDateTime.parse("2026-11-24T08:30:00+01:00"), null),
                Slot(5003, OffsetDateTime.parse("2027-06-15T09:00:00+02:00"), "Ordinacija 5"),
            ),
        ),
        Doctor(
            id = 2,
            name = "dr. Ana Kovač",
            specialty = "Dermatologija",
            phone = "01 3333 444",
            defaultRoom = null,
            clinic = tresnjevka,
            active = true,
            slots = listOf(
                Slot(5101, OffsetDateTime.parse("2026-11-25T10:00:00+01:00"), null),
            ),
        ),
        Doctor(
            id = 3,
            name = "dr. Petra Jurić",
            specialty = "Oftalmologija",
            phone = "021 456 789",
            defaultRoom = "Ordinacija 2",
            clinic = split,
            active = true,
            slots = emptyList(),
        ),
        Doctor(
            id = 4,
            name = "dr. Ivan Horvat",
            specialty = "Kardiologija",
            phone = "01 4567 891",
            defaultRoom = "Ordinacija 4",
            clinic = centar,
            active = false,
            slots = listOf(
                Slot(5201, OffsetDateTime.parse("2026-11-26T09:00:00+01:00"), null),
            ),
        ),
    )

    fun findAll(): List<Doctor> = doctors

    fun findById(id: Long): Doctor? = doctors.find { it.id == id }
}
