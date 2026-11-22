package com.example.mojiterminibe.doctor

import org.springframework.data.jpa.repository.JpaRepository

interface SlotRepository : JpaRepository<Slot, Long> {

    fun findAllByDoctorIdOrderByStartsAtAsc(doctorId: Long): List<Slot>
}
