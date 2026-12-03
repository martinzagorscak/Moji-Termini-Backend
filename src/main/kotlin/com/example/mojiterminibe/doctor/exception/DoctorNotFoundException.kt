package com.example.mojiterminibe.doctor.exception

import com.example.mojiterminibe.common.error.ApiException
import com.example.mojiterminibe.common.error.ErrorCode

// Thrown for unknown and inactive doctors alike: both are "not found" for the client.
class DoctorNotFoundException(id: Long) :
    ApiException(ErrorCode.DOCTOR_NOT_FOUND, "Doctor $id was not found.")
