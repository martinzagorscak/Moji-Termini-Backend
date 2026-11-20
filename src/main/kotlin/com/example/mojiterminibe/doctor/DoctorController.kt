package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.dto.DoctorResponse
import com.example.mojiterminibe.doctor.dto.FreeSlotResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/doctors")
class DoctorController(private val doctorService: DoctorService) {

    @GetMapping
    fun getDoctors(@RequestParam specialty: String? = null): List<DoctorResponse> =
        doctorService.getDoctors(specialty)

    @GetMapping("/{id}")
    fun getDoctor(@PathVariable id: Long): DoctorResponse = doctorService.getDoctor(id)

    @GetMapping("/{id}/slots")
    fun getDoctorSlots(@PathVariable id: Long): List<FreeSlotResponse> = doctorService.getFreeSlots(id)
}
