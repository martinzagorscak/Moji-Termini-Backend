package com.example.mojiterminibe.config

import com.example.mojiterminibe.doctor.Clinic
import com.example.mojiterminibe.doctor.ClinicRepository
import com.example.mojiterminibe.doctor.Doctor
import com.example.mojiterminibe.doctor.DoctorRepository
import com.example.mojiterminibe.doctor.Slot
import com.example.mojiterminibe.doctor.SlotRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.CommandLineRunner
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.OffsetDateTime

@Component
@Profile("dev")
class DevDataSeeder(
    private val clinicRepository: ClinicRepository,
    private val doctorRepository: DoctorRepository,
    private val slotRepository: SlotRepository,
) : CommandLineRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(vararg args: String) {
        if (clinicRepository.count() > 0) {
            log.info("Database already has data, skipping seed")
            return
        }

        val centar = clinicRepository.save(Clinic("Poliklinika Centar", "Ilica 12, Zagreb"))
        val tresnjevka = clinicRepository.save(Clinic("Poliklinika Trešnjevka", "Ozaljska 93, Zagreb"))
        val split = clinicRepository.save(Clinic("Poliklinika Split", "Poljička cesta 35, Split"))

        val babic = doctorRepository.save(
            Doctor("dr. Marko Babić", "Kardiologija", "01 4567 890", "Ordinacija 3", centar),
        )
        val kovac = doctorRepository.save(
            Doctor("dr. Ana Kovač", "Dermatologija", "01 3333 444", null, tresnjevka),
        )
        doctorRepository.save(
            Doctor("dr. Petra Jurić", "Oftalmologija", "021 456 789", "Ordinacija 2", split),
        )
        val horvat = doctorRepository.save(
            Doctor("dr. Ivan Horvat", "Kardiologija", "01 4567 891", "Ordinacija 4", centar, active = false),
        )

        val slots = slotRepository.saveAll(
            listOf(
                Slot(babic, at("2026-12-01T08:00:00+01:00"), null),
                Slot(babic, at("2026-12-01T08:30:00+01:00"), null),
                Slot(babic, at("2027-06-15T09:00:00+02:00"), "Ordinacija 5"),
                Slot(kovac, at("2026-12-02T10:00:00+01:00"), null),
                Slot(horvat, at("2026-12-03T09:00:00+01:00"), null),
            ),
        )

        log.info("Seeded {} clinics, {} doctors, {} slots", clinicRepository.count(), doctorRepository.count(), slots.size)
    }

    private fun at(dateTime: String): Instant = OffsetDateTime.parse(dateTime).toInstant()
}
