package com.example.mojiterminibe.doctor

import java.time.OffsetDateTime

data class Clinic(
    val id: Long,
    val name: String,
    val address: String,
)

data class Doctor(
    val id: Long,
    val name: String,
    val specialty: String,
    val phone: String,
    val defaultRoom: String?,
    val clinic: Clinic,
    val active: Boolean,
    val slots: List<Slot>,
)

data class Slot(
    val id: Long,
    val startsAt: OffsetDateTime,
    val room: String?,
)
