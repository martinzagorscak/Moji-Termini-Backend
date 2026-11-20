package com.example.mojiterminibe.doctor.dto

import java.time.OffsetDateTime

data class FreeSlotResponse(
    val id: Long,
    val startsAt: OffsetDateTime,
    val room: String?,
)
