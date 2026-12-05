package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.entity.AppointmentStatus
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class AppointmentRules(private val clock: Clock) {

    fun now(): Instant = Instant.now(clock)

    fun isUpcoming(status: AppointmentStatus, startsAt: Instant): Boolean =
        startsAt.isAfter(now()) && status != AppointmentStatus.DONE

    fun isCancellable(status: AppointmentStatus, startsAt: Instant): Boolean =
        status == AppointmentStatus.BOOKED && startsAt.isAfter(now())

    fun checkBooking(
        doctorActive: Boolean,
        slotStartsAt: Instant,
        slotTaken: Boolean,
        patientBusy: Boolean
    ): BookingProblem? =
        when {
            !doctorActive -> BookingProblem.DOCTOR_UNAVAILABLE
            !slotStartsAt.isAfter(now()) -> BookingProblem.SLOT_IN_PAST
            slotTaken -> BookingProblem.SLOT_TAKEN
            patientBusy -> BookingProblem.PATIENT_BUSY
            else -> null
        }

    fun checkCancel(status: AppointmentStatus, startsAt: Instant): CancelDecision = when {
        status == AppointmentStatus.CANCELLED -> CancelDecision.ALREADY_CANCELLED
        isCancellable(status, startsAt) -> CancelDecision.CANCEL
        else -> CancelDecision.NOT_CANCELLABLE
    }
}
