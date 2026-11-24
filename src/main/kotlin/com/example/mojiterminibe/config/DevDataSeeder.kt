package com.example.mojiterminibe.config

import com.example.mojiterminibe.doctor.entity.Clinic
import com.example.mojiterminibe.doctor.entity.Doctor
import com.example.mojiterminibe.doctor.entity.Slot
import com.example.mojiterminibe.doctor.repository.ClinicRepository
import com.example.mojiterminibe.doctor.repository.DoctorRepository
import com.example.mojiterminibe.doctor.repository.SlotRepository
import com.example.mojiterminibe.patient.Oib
import com.example.mojiterminibe.patient.entity.Patient
import com.example.mojiterminibe.patient.repository.PatientRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.CommandLineRunner
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@Component
@Profile("dev")
class DevDataSeeder(
    private val clinicRepository: ClinicRepository,
    private val doctorRepository: DoctorRepository,
    private val slotRepository: SlotRepository,
    private val patientRepository: PatientRepository,
    private val clock: Clock,
) : CommandLineRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(vararg args: String) {
        // Spec: runs once, when the patient table is empty.
        if (patientRepository.count() > 0) {
            log.info("Database already has data, skipping seed")
            return
        }

        // Fake but checksum-valid OIB from the spec.
        patientRepository.save(Patient("Ivana Horvat", Oib.of("12345678903")))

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

        // Relative to today, so the dev data never goes stale.
        val today = LocalDate.now(clock.withZone(ZAGREB))
        val slots = slotRepository.saveAll(
            listOf(
                Slot(babic, at(today.minusDays(1), 9, 0), null),               // past: never listed
                Slot(babic, at(today.plusDays(1), 8, 0), null),
                Slot(babic, at(today.plusDays(1), 8, 30), null),
                Slot(babic, at(today.plusDays(70), 9, 0), "Ordinacija 5"),     // outside the default 60-day window
                Slot(kovac, at(today.plusDays(2), 10, 0), null),
                Slot(horvat, at(today.plusDays(3), 9, 0), null),               // inactive doctor
            ),
        )

        log.info(
            "Seeded {} patient, {} clinics, {} doctors, {} slots",
            patientRepository.count(), clinicRepository.count(), doctorRepository.count(), slots.size,
        )
    }

    private fun at(date: LocalDate, hour: Int, minute: Int): Instant =
        date.atTime(LocalTime.of(hour, minute)).atZone(ZAGREB).toInstant()

    companion object {
        private val ZAGREB: ZoneId = ZoneId.of("Europe/Zagreb")
    }
}
