package com.example.mojiterminibe.security

import com.example.mojiterminibe.patient.repository.PatientRepository
import org.springframework.stereotype.Component

/**
 * Temporary: there is no authentication yet, so "me" is the first patient in the database.
 * Replaced by the API token filter and Spring Security in M17; services do not change.
 */
@Component
class CurrentPatientProvider(private val patientRepository: PatientRepository) {

    fun get(): CurrentPatient {
        val patient = checkNotNull(patientRepository.findFirstByOrderByIdAsc()) { "No patient in the database" }
        return CurrentPatient(requireNotNull(patient.id))
    }
}
