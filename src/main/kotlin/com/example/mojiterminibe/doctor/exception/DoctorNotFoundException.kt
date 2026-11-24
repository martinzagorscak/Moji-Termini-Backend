package com.example.mojiterminibe.doctor.exception

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

@ResponseStatus(HttpStatus.NOT_FOUND)
class DoctorNotFoundException(id: Long) : RuntimeException("Doctor $id not found")
