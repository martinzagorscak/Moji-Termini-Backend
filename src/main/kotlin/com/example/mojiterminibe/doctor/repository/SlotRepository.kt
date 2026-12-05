package com.example.mojiterminibe.doctor.repository

import com.example.mojiterminibe.appointment.entity.AppointmentStatus
import com.example.mojiterminibe.doctor.entity.Slot
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface SlotRepository : JpaRepository<Slot, Long> {

    // A slot is free when it starts in the future (window) and has no BOOKED or DONE appointment.
    // A cancelled appointment frees its slot again (R-06), so it is excluded via :cancelled.
    @Query(
        """
    select s from Slot s
    where s.doctor.id in :doctorIds
      and s.startsAt > :after
      and s.startsAt < :before
      and not exists (
          select 1 from Appointment a
          where a.slot = s and a.status <> :cancelled
      )
    order by s.startsAt, s.id
    """,
    )
    fun findFreeSlots(
        doctorIds: Collection<Long>,
        after: Instant,
        before: Instant,
        cancelled: AppointmentStatus,
    ): List<Slot>

    @EntityGraph(attributePaths = ["doctor"])
    fun findWithDoctorById(id: Long): Slot?
}
