package com.example.mojiterminibe.doctor.dto

data class DoctorResponse(
    val id: Long,
    val name: String,
    val specialty: String,
    val clinic: String,
    val address: String,
    val phone: String,
    val room: String?,
    val freeSlots: List<FreeSlotResponse>,
)
