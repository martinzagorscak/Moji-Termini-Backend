package com.example.mojiterminibe.doctor.repository

import com.example.mojiterminibe.doctor.entity.Doctor
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository

interface DoctorRepository : JpaRepository<Doctor, Long> {

    @EntityGraph(attributePaths = ["clinic"])
    fun findByIdAndActiveTrue(id: Long): Doctor?

    @EntityGraph(attributePaths = ["clinic"])
    fun findAllByActiveTrueOrderByNameAscIdAsc(): List<Doctor>

    @EntityGraph(attributePaths = ["clinic"])
    fun findAllByActiveTrueAndSpecialtyIgnoreCaseOrderByNameAscIdAsc(specialty: String): List<Doctor>
}
