package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.dto.DoctorResponse
import com.example.mojiterminibe.doctor.dto.FreeSlotResponse
import org.springframework.stereotype.Service

@Service
class DoctorService(private val doctorRepository: DoctorRepository) {

    fun getDoctors(specialty: String?): List<DoctorResponse> =
        doctorRepository.findAll()
            .filter { it.active }
            .filter { specialty == null || it.specialty.equals(specialty, ignoreCase = true) }
            .sortedWith(compareBy({ it.name }, { it.id }))
            .map { it.toResponse() }

    fun getDoctor(id: Long): DoctorResponse = findActiveDoctor(id).toResponse()

    fun getFreeSlots(id: Long): List<FreeSlotResponse> {
        val doctor = findActiveDoctor(id)
        return doctor.slots.map { it.toResponse(doctor) }
    }

    // Unknown and inactive doctors are both "not found" for the client.
    private fun findActiveDoctor(id: Long): Doctor =
        doctorRepository.findById(id)?.takeIf { it.active } ?: throw DoctorNotFoundException(id)
}
