package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.dto.AppointmentResponse
import com.example.mojiterminibe.appointment.entity.Appointment
import java.time.ZoneId

fun Appointment.toResponse(cancellable: Boolean): AppointmentResponse {
    val zone = ZoneId.of(doctor.clinic.zoneId)

    return AppointmentResponse(
        id = requireNotNull(id),
        status = status.name.lowercase(),
        startsAt = startsAt.atZone(zone).toOffsetDateTime(),
        doctorId = requireNotNull(doctor.id),
        doctorName = doctor.name,
        specialty = doctor.specialty,
        clinic = doctor.clinic.name,
        address = doctor.clinic.address,
        phone = doctor.phone,
        room = slot.room ?: doctor.defaultRoom,
        note = note,
        cancellable = cancellable,
        createdAt = createdAt.atZone(zone).toOffsetDateTime(),
        cancelledAt = cancelledAt?.atZone(zone)?.toOffsetDateTime(),
    )
}
