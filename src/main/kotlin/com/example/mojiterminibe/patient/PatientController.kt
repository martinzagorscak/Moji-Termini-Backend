package com.example.mojiterminibe.patient

import com.example.mojiterminibe.patient.dto.MeResponse
import com.example.mojiterminibe.security.CurrentPatientProvider
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/me")
class PatientController(
    private val patientService: PatientService,
    private val currentPatientProvider: CurrentPatientProvider,
) {

    @GetMapping
    fun me(): MeResponse = patientService.getProfile(currentPatientProvider.get().id)
}
