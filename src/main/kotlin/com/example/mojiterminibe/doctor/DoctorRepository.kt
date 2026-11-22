package com.example.mojiterminibe.doctor

import org.springframework.data.jpa.repository.JpaRepository

interface DoctorRepository : JpaRepository<Doctor, Long> {

    fun findByIdAndActiveTrue(id: Long): Doctor?

    fun findAllByActiveTrueOrderByNameAscIdAsc(): List<Doctor>

    fun findAllByActiveTrueAndSpecialtyIgnoreCaseOrderByNameAscIdAsc(specialty: String): List<Doctor>
}
