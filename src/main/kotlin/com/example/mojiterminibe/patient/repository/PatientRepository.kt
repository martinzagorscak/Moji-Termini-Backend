package com.example.mojiterminibe.patient.repository

import com.example.mojiterminibe.patient.entity.Patient
import org.springframework.data.jpa.repository.JpaRepository

interface PatientRepository : JpaRepository<Patient, Long> {

    // Only used by the temporary CurrentPatientProvider until the token filter arrives (M17).
    fun findFirstByOrderByIdAsc(): Patient?
}
