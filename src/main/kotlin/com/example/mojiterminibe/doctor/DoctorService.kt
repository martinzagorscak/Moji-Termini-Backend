package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.appointment.entity.AppointmentStatus
import com.example.mojiterminibe.doctor.dto.DoctorResponse
import com.example.mojiterminibe.doctor.dto.FreeSlotResponse
import com.example.mojiterminibe.doctor.entity.Doctor
import com.example.mojiterminibe.doctor.entity.Slot
import com.example.mojiterminibe.doctor.exception.DoctorNotFoundException
import com.example.mojiterminibe.doctor.repository.DoctorRepository
import com.example.mojiterminibe.doctor.repository.SlotRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Service
@Transactional(readOnly = true)
class DoctorService(
    private val clock: Clock,
    private val doctorRepository: DoctorRepository,
    private val slotRepository: SlotRepository,
) {

    companion object {
        // Used for validating the requested dates ("not before today"). All clinics are in Croatia today.
        val DEFAULT_ZONE: ZoneId = ZoneId.of("Europe/Zagreb")
    }

    fun getDoctors(specialty: String?, from: LocalDate?, to: LocalDate?): List<DoctorResponse> {
        val dateWindow = resolveWindow(from, to)

        val doctors = if (specialty == null) {
            doctorRepository.findAllByActiveTrueOrderByNameAscIdAsc()
        } else {
            doctorRepository.findAllByActiveTrueAndSpecialtyIgnoreCaseOrderByNameAscIdAsc(specialty)
        }

        val slotsByDoctorId = freeSlotsOf(doctors, dateWindow).groupBy { it.doctor.id }

        return doctors.map { it.toResponse(slotsByDoctorId[it.id].orEmpty()) }
    }

    fun getDoctor(id: Long, from: LocalDate?, to: LocalDate?): DoctorResponse {
        val dateWindow = resolveWindow(from, to)
        val doctor = findActiveDoctor(id)
        return doctor.toResponse(freeSlotsOf(listOf(doctor), dateWindow))
    }

    fun getFreeSlots(id: Long, from: LocalDate?, to: LocalDate?): List<FreeSlotResponse> {
        val dateWindow = resolveWindow(from, to)
        val doctor = findActiveDoctor(id)
        return freeSlotsOf(listOf(doctor), dateWindow).map { it.toResponse(doctor) }
    }

    // Unknown and inactive doctors are both "not found" for the client.
    private fun findActiveDoctor(id: Long): Doctor =
        doctorRepository.findByIdAndActiveTrue(id) ?: throw DoctorNotFoundException(id)

    private fun resolveWindow(from: LocalDate?, to: LocalDate?): DateWindow =
        DateWindow.resolve(from, to, today = LocalDate.now(clock.withZone(DEFAULT_ZONE)))

    // One query per clinic time zone (today: one), because day boundaries depend on the zone.
    private fun freeSlotsOf(doctors: List<Doctor>, window: DateWindow): List<Slot> {
        val now = Instant.now(clock)
        val doctorsByZone = doctors.groupBy { ZoneId.of(it.clinic.zoneId) }
        return doctorsByZone.flatMap { (zone, zoneDoctors) ->
            slotRepository.findFreeSlots(
                doctorIds = zoneDoctors.map { requireNotNull(it.id) },
                after = maxOf(now, window.startIn(zone)),
                before = window.endExclusiveIn(zone),
                cancelled = AppointmentStatus.CANCELLED,
            )
        }
    }
}
