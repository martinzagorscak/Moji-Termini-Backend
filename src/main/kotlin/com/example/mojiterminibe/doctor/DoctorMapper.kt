package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.dto.DoctorResponse
import com.example.mojiterminibe.doctor.dto.FreeSlotResponse
import com.example.mojiterminibe.doctor.entity.Doctor
import com.example.mojiterminibe.doctor.entity.Slot
import java.time.ZoneId

fun Doctor.toResponse(slots: List<Slot>) = DoctorResponse(
    id = requireNotNull(id),
    name = name,
    specialty = specialty,
    clinic = clinic.name,
    address = clinic.address,
    phone = phone,
    room = defaultRoom,
    freeSlots = slots.map { it.toResponse(this) },
)

// A slot's own room overrides the doctor's default room.
// startsAt is shown in the clinic's time zone, e.g. 2026-11-24T08:00+01:00.
fun Slot.toResponse(doctor: Doctor) = FreeSlotResponse(
    id = requireNotNull(id),
    startsAt = startsAt.atZone(ZoneId.of(doctor.clinic.zoneId)).toOffsetDateTime(),
    room = room ?: doctor.defaultRoom,
)
