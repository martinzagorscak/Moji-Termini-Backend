package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.dto.AppointmentResponse
import com.example.mojiterminibe.appointment.dto.BookAppointmentRequest
import com.example.mojiterminibe.common.PageResponse
import com.example.mojiterminibe.security.CurrentPatientProvider
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI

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

    @PostMapping
    fun book(@Valid @RequestBody request: BookAppointmentRequest): ResponseEntity<AppointmentResponse> {
        val appointment = appointmentService.book(currentPatientProvider.get().id, request)
        return ResponseEntity
            .created(URI.create("/api/v1/me/appointments/${appointment.id}"))
            .body(appointment)
    }

    @PostMapping("/{id}/cancel")
    fun cancel(@PathVariable id: Long): AppointmentResponse =
        appointmentService.cancel(currentPatientProvider.get().id, id)
}
