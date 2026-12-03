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
}
