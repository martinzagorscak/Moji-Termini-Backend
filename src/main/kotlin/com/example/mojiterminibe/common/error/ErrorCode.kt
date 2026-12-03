package com.example.mojiterminibe.common.error

import org.springframework.http.HttpStatus

enum class ErrorCode(val status: HttpStatus, val title: String) {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Unauthorized"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"), // unknown route; not in the spec table
    APPOINTMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Appointment not found"),
    DOCTOR_NOT_FOUND(HttpStatus.NOT_FOUND, "Doctor not found"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    SLOT_TAKEN(HttpStatus.CONFLICT, "Slot already taken"),
    PATIENT_BUSY(HttpStatus.CONFLICT, "Patient already has an appointment at this time"),
    APPOINTMENT_NOT_CANCELLABLE(HttpStatus.CONFLICT, "Appointment cannot be cancelled"),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.CONFLICT, "Idempotency key reused"),
    SLOT_NOT_OFFERED(HttpStatus.UNPROCESSABLE_CONTENT, "Slot not offered"),
    DOCTOR_UNAVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "Doctor unavailable"),
    SLOT_IN_PAST(HttpStatus.UNPROCESSABLE_CONTENT, "Slot is in the past"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error"),
    ;

    // SLOT_TAKEN → https://moji-termini.example/problems/slot-taken
    val type: String
        get() = "https://moji-termini.example/problems/" + name.lowercase().replace('_', '-')
}
