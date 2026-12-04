package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.common.PageResponse
import com.example.mojiterminibe.security.CurrentPatient
import com.example.mojiterminibe.security.CurrentPatientProvider
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

/**
 * Web slice: query parameter validation and `scope` parsing for GET /api/v1/me/appointments.
 * Invalid requests must be rejected with 400 VALIDATION_FAILED and a field error, before the service is called.
 */
@WebMvcTest(AppointmentController::class)
class AppointmentControllerTest(@Autowired private val mockMvc: MockMvc) {

    @MockitoBean
    private lateinit var appointmentService: AppointmentService

    @MockitoBean
    private lateinit var currentPatientProvider: CurrentPatientProvider

    private val patientId = 1L

    @BeforeEach
    fun currentPatient() {
        given(currentPatientProvider.get()).willReturn(CurrentPatient(patientId))
    }

    @Test
    fun `defaults are scope all, page 0 and size 50`() {
        given(appointmentService.getAppointments(patientId, AppointmentScope.ALL, 0, 50))
            .willReturn(PageResponse(items = emptyList(), page = 0, size = 50, totalItems = 0, totalPages = 0))

        mockMvc.get("/api/v1/me/appointments").andExpect {
            status { isOk() }
            jsonPath("$.page") { value(0) }
            jsonPath("$.size") { value(50) }
        }
    }

    @Test
    fun `scope is case-insensitive`() {
        given(appointmentService.getAppointments(patientId, AppointmentScope.UPCOMING, 0, 50))
            .willReturn(PageResponse(items = emptyList(), page = 0, size = 50, totalItems = 0, totalPages = 0))

        mockMvc.get("/api/v1/me/appointments?scope=UPCOMING").andExpect { status { isOk() } }
        mockMvc.get("/api/v1/me/appointments?scope=upcoming").andExpect { status { isOk() } }
    }

    @Test
    fun `negative page is rejected`() {
        mockMvc.get("/api/v1/me/appointments?page=-1").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_FAILED") }
            jsonPath("$.errors", hasSize<Any>(1))
            jsonPath("$.errors[0].field") { value("page") }
        }
        verifyNoInteractions(appointmentService)
    }

    @Test
    fun `size above 100 is rejected`() {
        mockMvc.get("/api/v1/me/appointments?size=101").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_FAILED") }
            jsonPath("$.errors[0].field") { value("size") }
        }
        verifyNoInteractions(appointmentService)
    }

    @Test
    fun `size 0 is rejected`() {
        mockMvc.get("/api/v1/me/appointments?size=0").andExpect {
            status { isBadRequest() }
            jsonPath("$.errors[0].field") { value("size") }
        }
    }

    @Test
    fun `every invalid parameter is reported at once`() {
        mockMvc.get("/api/v1/me/appointments?page=-1&size=0").andExpect {
            status { isBadRequest() }
            jsonPath("$.errors", hasSize<Any>(2))
            jsonPath("$.errors[*].field", containsInAnyOrder("page", "size"))
        }
    }

    @Test
    fun `unknown scope is rejected`() {
        mockMvc.get("/api/v1/me/appointments?scope=soon").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_FAILED") }
            jsonPath("$.errors[0].field") { value("scope") }
        }
        verifyNoInteractions(appointmentService)
    }
}
