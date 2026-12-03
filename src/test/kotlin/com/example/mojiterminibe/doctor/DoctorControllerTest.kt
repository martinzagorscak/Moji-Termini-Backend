package com.example.mojiterminibe.doctor

import com.example.mojiterminibe.doctor.exception.DoctorNotFoundException
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.hasKey
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

/**
 * Web slice only: controller, GlobalExceptionHandler, Jackson and converters. No database, no real service.
 * Checks the Problem Details shape of every kind of error (SPEC.md section 6, "Errors").
 */
@WebMvcTest(DoctorController::class)
class DoctorControllerTest(@Autowired private val mockMvc: MockMvc) {

    @MockitoBean
    private lateinit var doctorService: DoctorService

    @Test
    fun `unknown doctor returns 404 problem details`() {
        given(doctorService.getDoctor(999L, null, null)).willThrow(DoctorNotFoundException(999L))

        mockMvc.get("/api/v1/doctors/999").andExpect {
            status { isNotFound() }
            content { contentType("application/problem+json") }
            jsonPath("$.type") { value("https://moji-termini.example/problems/doctor-not-found") }
            jsonPath("$.title") { value("Doctor not found") }
            jsonPath("$.status") { value(404) }
            jsonPath("$.detail") { value("Doctor 999 was not found.") }
            jsonPath("$.instance") { value("/api/v1/doctors/999") }
            jsonPath("$.code") { value("DOCTOR_NOT_FOUND") }
            // The key must be present even while its value is still null (filled in M21).
            jsonPath("$") { value(hasKey("requestId")) }
        }
    }

    @Test
    fun `id that is not a number returns 400 validation failed`() {
        mockMvc.get("/api/v1/doctors/abc").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_FAILED") }
            jsonPath("$.instance") { value("/api/v1/doctors/abc") }
        }
    }

    @Test
    fun `unexpected error returns a generic 500 without internal details`() {
        given(doctorService.getDoctors(null, null, null)).willThrow(RuntimeException("SELECT * FROM secret"))

        mockMvc.get("/api/v1/doctors").andExpect {
            status { isInternalServerError() }
            jsonPath("$.code") { value("INTERNAL_ERROR") }
            jsonPath("$.detail") { value("An unexpected error occurred.") }
            content { string(not(containsString("SELECT"))) }
            content { string(not(containsString("RuntimeException"))) }
        }
    }
}
