package com.example.mojiterminibe.appointment.repository

import com.example.mojiterminibe.appointment.entity.Appointment
import com.example.mojiterminibe.appointment.entity.AppointmentStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface AppointmentRepository : JpaRepository<Appointment, Long> {

    @EntityGraph(attributePaths = ["doctor", "doctor.clinic", "slot"])
    fun findByIdAndPatientId(id: Long, patientId: Long): Appointment?

    @EntityGraph(attributePaths = ["doctor", "doctor.clinic", "slot"])
    fun findAllByPatientId(patientId: Long, pageable: Pageable): Page<Appointment>

    // R-07: upcoming = starts in the future and is not DONE.
    @EntityGraph(attributePaths = ["doctor", "doctor.clinic", "slot"])
    @Query("select a from Appointment a where a.patient.id = :patientId and a.startsAt > :now and a.status <> :done")
    fun findUpcoming(patientId: Long, now: Instant, done: AppointmentStatus, pageable: Pageable): Page<Appointment>

    // R-07: past = everything that is not upcoming.
    @EntityGraph(attributePaths = ["doctor", "doctor.clinic", "slot"])
    @Query("select a from Appointment a where a.patient.id = :patientId and (a.startsAt <= :now or a.status = :done)")
    fun findPast(patientId: Long, now: Instant, done: AppointmentStatus, pageable: Pageable): Page<Appointment>

    fun existsBySlotIdAndStatusNot(slotId: Long, status: AppointmentStatus): Boolean

    fun existsByPatientIdAndStartsAtAndStatus(patientId: Long, startsAt: Instant, status: AppointmentStatus): Boolean
}
