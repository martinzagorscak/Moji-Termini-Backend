package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.dto.DoctorResponse
import com.example.mojiterminibe.doctor.dto.FreeSlotResponse

fun Doctor.toResponse() = DoctorResponse(
    id = id,
    name = name,
    specialty = specialty,
    clinic = clinic.name,
    address = clinic.address,
    phone = phone,
    room = defaultRoom,
    freeSlots = slots.map { it.toResponse(this) },
)

// A slot's own room overrides the doctor's default room.
fun Slot.toResponse(doctor: Doctor) = FreeSlotResponse(
    id = id,
    startsAt = startsAt,
    room = room ?: doctor.defaultRoom,
)
