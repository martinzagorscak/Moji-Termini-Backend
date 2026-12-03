package com.example.mojiterminibe.appointment.exception

import com.example.mojiterminibe.common.error.ApiException
import com.example.mojiterminibe.common.error.ErrorCode

// Also thrown for another patient's appointment (R-09): it must look exactly like one that does not exist.
class AppointmentNotFoundException(id: Long) :
    ApiException(ErrorCode.APPOINTMENT_NOT_FOUND, "Appointment $id was not found.")
