package com.example.mojiterminibe.appointment.exception

import com.example.mojiterminibe.common.error.ApiException
import com.example.mojiterminibe.common.error.ErrorCode

class AppointmentNotCancellableException(id: Long) :
    ApiException(ErrorCode.APPOINTMENT_NOT_CANCELLABLE, "Appointment $id cannot be cancelled.")
