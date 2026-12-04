package com.example.mojiterminibe.appointment.dto

import com.example.mojiterminibe.common.validation.NoControlChars
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size

class BookAppointmentRequest(
    // Nullable on purpose: a missing slotId then reaches validation and gets a precise
    // {"field": "slotId", "message": "must not be null"} instead of a generic "malformed JSON" error.
    @NotNull
    @Positive
    val slotId: Long?,

    // Raw value from the JSON; only used to build the normalised `note` below.
    note: String?,
) {
    // Spec: trimmed, blank becomes null, and only then checked for length (max 500 after trimming).
    @Size(max = 500)
    @NoControlChars
    val note: String? = note?.trim()?.ifBlank { null }
}
