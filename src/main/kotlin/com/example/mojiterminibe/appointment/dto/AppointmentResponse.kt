package com.example.mojiterminibe.appointment.dto

import java.time.OffsetDateTime

data class AppointmentResponse(
    val id: Long,
    val status: String,
    val startsAt: OffsetDateTime,
    val doctorId: Long,
    val doctorName: String,
    val specialty: String,
    val clinic: String,
    val address: String,
    val phone: String,
    val room: String?,
    val note: String?,
    val cancellable: Boolean,
    val createdAt: OffsetDateTime,
    val cancelledAt: OffsetDateTime?,
)
