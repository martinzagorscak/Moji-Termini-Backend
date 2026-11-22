package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.dto.DoctorResponse
import com.example.mojiterminibe.doctor.dto.FreeSlotResponse
import org.springframework.stereotype.Service

@Service
class DoctorService(
    private val doctorRepository: DoctorRepository,
    private val slotRepository: SlotRepository,
) {

    fun getDoctors(specialty: String?): List<DoctorResponse> {
        val doctors = if (specialty == null) {
            doctorRepository.findAllByActiveTrueOrderByNameAscIdAsc()
        } else {
            doctorRepository.findAllByActiveTrueAndSpecialtyIgnoreCaseOrderByNameAscIdAsc(specialty)
        }
        return doctors.map { it.toResponse(slotsOf(it)) }
    }

    fun getDoctor(id: Long): DoctorResponse {
        val doctor = findActiveDoctor(id)
        return doctor.toResponse(slotsOf(doctor))
    }

    fun getFreeSlots(id: Long): List<FreeSlotResponse> {
        val doctor = findActiveDoctor(id)
        return slotsOf(doctor).map { it.toResponse(doctor) }
    }

    // Unknown and inactive doctors are both "not found" for the client.
    private fun findActiveDoctor(id: Long): Doctor =
        doctorRepository.findByIdAndActiveTrue(id) ?: throw DoctorNotFoundException(id)

    private fun slotsOf(doctor: Doctor): List<Slot> =
        slotRepository.findAllByDoctorIdOrderByStartsAtAsc(requireNotNull(doctor.id))
}
