package com.example.mojiterminibe.appointment.exception

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ResponseStatus

@ResponseStatus(HttpStatus.NOT_FOUND)
class AppointmentNotFoundException(id: Long) : RuntimeException("Appointment $id not found")
