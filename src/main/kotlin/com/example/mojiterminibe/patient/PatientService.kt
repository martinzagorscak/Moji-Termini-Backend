package com.example.mojiterminibe.patient

import com.example.mojiterminibe.patient.dto.MeResponse
import com.example.mojiterminibe.patient.repository.PatientRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class PatientService(private val patientRepository: PatientRepository) {

    fun getProfile(patientId: Long): MeResponse {
        // The id always comes from the current patient, so a missing patient is a server error, not a 404.
        val patient = patientRepository.findById(patientId).orElseThrow()
        return MeResponse(name = patient.name, oibMasked = patient.oib.masked())
    }
}
