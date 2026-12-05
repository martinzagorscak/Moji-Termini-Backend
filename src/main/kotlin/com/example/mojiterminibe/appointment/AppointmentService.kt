package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.dto.AppointmentResponse
import com.example.mojiterminibe.appointment.dto.BookAppointmentRequest
import com.example.mojiterminibe.appointment.entity.Appointment
import com.example.mojiterminibe.appointment.entity.AppointmentStatus
import com.example.mojiterminibe.appointment.exception.AppointmentNotCancellableException
import com.example.mojiterminibe.appointment.exception.AppointmentNotFoundException
import com.example.mojiterminibe.appointment.exception.BookingRejectedException
import com.example.mojiterminibe.appointment.exception.SlotNotOfferedException
import com.example.mojiterminibe.appointment.repository.AppointmentRepository
import com.example.mojiterminibe.common.PageResponse
import com.example.mojiterminibe.doctor.repository.SlotRepository
import com.example.mojiterminibe.patient.repository.PatientRepository
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.data.domain.PageRequest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class AppointmentService(
    private val appointmentRepository: AppointmentRepository,
    private val slotRepository: SlotRepository,
    private val patientRepository: PatientRepository,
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

    @Transactional
    fun book(patientId: Long, request: BookAppointmentRequest): AppointmentResponse {
        val slotId = requireNotNull(request.slotId)
        val slot = slotRepository.findWithDoctorById(slotId) ?: throw SlotNotOfferedException(slotId)

        val isSlotTaken =
            appointmentRepository.existsBySlotIdAndStatusNot(slotId = slotId, status = AppointmentStatus.CANCELLED)
        val isPatientBusy =
            appointmentRepository.existsByPatientIdAndStartsAtAndStatus(
                patientId = patientId,
                startsAt = slot.startsAt,
                status = AppointmentStatus.BOOKED,
            )

        rules.checkBooking(
            doctorActive = slot.doctor.active,
            slotStartsAt = slot.startsAt,
            slotTaken = isSlotTaken,
            patientBusy = isPatientBusy,
        )?.let { problem ->
            throw BookingRejectedException(problem)
        }

        val newAppointment = Appointment(
            patient = patientRepository.getReferenceById(patientId),
            slot = slot,
            status = AppointmentStatus.BOOKED,
            note = request.note,
            createdAt = rules.now(),
        )

        try {
            appointmentRepository.saveAndFlush(newAppointment)
        } catch (ex: DataIntegrityViolationException) {
            val constraint = (ex.cause as? ConstraintViolationException)?.constraintName
            throw when (constraint) {
                "uq_appointment_active_slot" -> BookingRejectedException(BookingProblem.SLOT_TAKEN)
                "uq_appointment_patient_booked_time" -> BookingRejectedException(BookingProblem.PATIENT_BUSY)
                else -> ex
            }
        }

        return newAppointment.toResponse()
    }

    @Transactional
    fun cancel(patientId: Long, appointmentId: Long): AppointmentResponse {
        val appointment = appointmentRepository.findByIdAndPatientId(id = appointmentId, patientId = patientId)
            ?: throw AppointmentNotFoundException(appointmentId)

        return when(rules.checkCancel(status = appointment.status, startsAt = appointment.startsAt)) {
            CancelDecision.CANCEL -> {
                appointment.status = AppointmentStatus.CANCELLED
                appointment.cancelledAt = rules.now()
                try {
                    appointmentRepository.flush()
                } catch (e: OptimisticLockingFailureException) {
                    throw AppointmentNotCancellableException(id = appointmentId)
                }
                appointment.toResponse()
            }
            CancelDecision.ALREADY_CANCELLED -> appointment.toResponse()
            CancelDecision.NOT_CANCELLABLE -> throw AppointmentNotCancellableException(id = appointmentId)
        }
    }

    private fun Appointment.toResponse(): AppointmentResponse =
        toResponse(cancellable = rules.isCancellable(status, startsAt))
}
