package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.dto.AppointmentResponse
import com.example.mojiterminibe.common.PageResponse
import com.example.mojiterminibe.security.CurrentPatientProvider
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/me/appointments")
class AppointmentController(
    private val appointmentService: AppointmentService,
    private val currentPatientProvider: CurrentPatientProvider,
) {

    @GetMapping
    fun getAppointments(
        @RequestParam scope: AppointmentScope = AppointmentScope.ALL,
        @RequestParam @Min(0) page: Int = 0,
        @RequestParam @Min(1) @Max(100) size: Int = 50,
    ): PageResponse<AppointmentResponse> =
        appointmentService.getAppointments(currentPatientProvider.get().id, scope, page, size)

    @GetMapping("/{id}")
    fun getAppointment(@PathVariable id: Long): AppointmentResponse =
        appointmentService.getAppointment(currentPatientProvider.get().id, id)
}
