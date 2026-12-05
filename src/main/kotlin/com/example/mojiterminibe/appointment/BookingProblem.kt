package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.common.error.ErrorCode

enum class BookingProblem(val code: ErrorCode) {
    DOCTOR_UNAVAILABLE(ErrorCode.DOCTOR_UNAVAILABLE),
    SLOT_IN_PAST(ErrorCode.SLOT_IN_PAST),
    SLOT_TAKEN(ErrorCode.SLOT_TAKEN),
    PATIENT_BUSY(ErrorCode.PATIENT_BUSY),
}
