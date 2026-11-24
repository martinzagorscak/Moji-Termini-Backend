package com.example.mojiterminibe.doctor.repository

import com.example.mojiterminibe.doctor.entity.Slot
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface SlotRepository : JpaRepository<Slot, Long> {

    @Query(
        """
    select s from Slot s
    where s.doctor.id in :doctorIds
      and s.startsAt > :after
      and s.startsAt < :before
    order by s.startsAt, s.id
    """,
    )
    fun findFreeSlots(doctorIds: Collection<Long>, after: Instant, before: Instant): List<Slot>
}
