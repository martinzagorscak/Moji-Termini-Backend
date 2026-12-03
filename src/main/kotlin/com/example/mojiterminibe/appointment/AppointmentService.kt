package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.dto.AppointmentResponse
import com.example.mojiterminibe.appointment.entity.Appointment
import com.example.mojiterminibe.appointment.entity.AppointmentStatus
import com.example.mojiterminibe.appointment.exception.AppointmentNotFoundException
import com.example.mojiterminibe.appointment.repository.AppointmentRepository
import com.example.mojiterminibe.common.PageResponse
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class AppointmentService(
    private val appointmentRepository: AppointmentRepository,
    private val rules: AppointmentRules,
) {

    fun getAppointments(
        patientId: Long,
        scope: AppointmentScope,
        page: Int,
        size: Int,
    ): PageResponse<AppointmentResponse> {
        val pageable = PageRequest.of(page, size, scope.sort)
        val now = rules.now()

        val appointments = when (scope) {
            AppointmentScope.UPCOMING ->
                appointmentRepository.findUpcoming(patientId, now, AppointmentStatus.DONE, pageable)
            AppointmentScope.PAST ->
                appointmentRepository.findPast(patientId, now, AppointmentStatus.DONE, pageable)
            AppointmentScope.ALL ->
                appointmentRepository.findAllByPatientId(patientId, pageable)
        }

        return PageResponse.of(appointments.map { it.toResponse() })
    }

    fun getAppointment(patientId: Long, id: Long): AppointmentResponse {
        val appointment = appointmentRepository.findByIdAndPatientId(id, patientId)
            ?: throw AppointmentNotFoundException(id)
        return appointment.toResponse()
    }

    private fun Appointment.toResponse(): AppointmentResponse =
        toResponse(cancellable = rules.isCancellable(status, startsAt))
}
