package com.example.mojiterminibe.config

import com.example.mojiterminibe.appointment.entity.Appointment
import com.example.mojiterminibe.appointment.entity.AppointmentStatus
import com.example.mojiterminibe.appointment.repository.AppointmentRepository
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
import java.time.Duration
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
    private val appointmentRepository: AppointmentRepository,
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
        val ivana = patientRepository.save(Patient("Ivana Horvat", Oib.of("12345678903")))
        // A second patient, to check that Ivana cannot see his appointments (R-09).
        val marko = patientRepository.save(Patient("Marko Marić", Oib.of("69435151530")))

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
                // Same time as Ivana's booked appointment with dr. Babić below: booking it gives PATIENT_BUSY (R-04).
                Slot(kovac, at(today.plusDays(7), 10, 0), null),
            ),
        )

        // Every appointment gets its own slot. Together they cover every case of R-07.
        val appointments = appointmentRepository.saveAll(
            listOf(
                appointment(ivana, Slot(babic, at(today.minusDays(20), 9, 0), null),
                    AppointmentStatus.DONE, "Donijeti nalaze EKG-a"),
                appointment(ivana, Slot(kovac, at(today.minusDays(10), 11, 0), null),
                    AppointmentStatus.CANCELLED, null),
                // Past but still BOOKED: the job that marks it DONE comes in M15.
                appointment(ivana, Slot(babic, at(today.minusDays(2), 14, 0), null),
                    AppointmentStatus.BOOKED, null),
                // Cancelled in the future: still "upcoming", so the patient sees it was cancelled.
                appointment(ivana, Slot(kovac, at(today.plusDays(5), 9, 30), null),
                    AppointmentStatus.CANCELLED, "Ne mogu doći"),
                appointment(ivana, Slot(babic, at(today.plusDays(7), 10, 0), "Ordinacija 1"),
                    AppointmentStatus.BOOKED, "Kontrola tlaka"),
                appointment(marko, Slot(kovac, at(today.plusDays(4), 12, 0), null),
                    AppointmentStatus.BOOKED, null),
            ),
        )

        log.info(
            "Seeded {} patients, {} clinics, {} doctors, {} free slots, {} appointments",
            patientRepository.count(), clinicRepository.count(), doctorRepository.count(), slots.size, appointments.size,
        )
    }

    private fun at(date: LocalDate, hour: Int, minute: Int): Instant =
        date.atTime(LocalTime.of(hour, minute)).atZone(ZAGREB).toInstant()

    private fun appointment(patient: Patient, slot: Slot, status: AppointmentStatus, note: String?): Appointment {
        val now = Instant.now(clock)
        return Appointment(
            patient = patient,
            slot = slotRepository.save(slot),
            status = status,
            note = note,
            createdAt = now.minus(Duration.ofDays(30)),
            cancelledAt = if (status == AppointmentStatus.CANCELLED) now.minus(Duration.ofDays(1)) else null,
        )
    }

    companion object {
        private val ZAGREB: ZoneId = ZoneId.of("Europe/Zagreb")
    }
}
