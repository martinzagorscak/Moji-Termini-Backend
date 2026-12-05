package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.dto.AppointmentResponse
import com.example.mojiterminibe.appointment.dto.BookAppointmentRequest
import com.example.mojiterminibe.appointment.exception.AppointmentNotCancellableException
import com.example.mojiterminibe.appointment.exception.AppointmentNotFoundException
import com.example.mojiterminibe.appointment.exception.BookingRejectedException
import com.example.mojiterminibe.appointment.exception.SlotNotOfferedException
import com.example.mojiterminibe.common.PageResponse
import com.example.mojiterminibe.security.CurrentPatient
import com.example.mojiterminibe.security.CurrentPatientProvider
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasSize
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.BDDMockito.given
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.http.MediaType
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.time.OffsetDateTime

/**
 * Web slice for /api/v1/me/appointments: query parameter validation, `scope` parsing and the booking body.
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

    // POST /api/v1/me/appointments

    // Mockito's any() returns null, which a Kotlin non-null parameter would reject; return a placeholder instead.
    private fun anyRequest(): BookAppointmentRequest =
        any(BookAppointmentRequest::class.java) ?: BookAppointmentRequest(1, null)

    private fun book(json: String) = mockMvc.post("/api/v1/me/appointments") {
        contentType = MediaType.APPLICATION_JSON
        content = json
    }

    private val booked = AppointmentResponse(
        id = 7,
        status = "booked",
        startsAt = OffsetDateTime.parse("2026-12-06T08:00:00+01:00"),
        doctorId = 1,
        doctorName = "dr. Marko Babić",
        specialty = "Kardiologija",
        clinic = "Poliklinika Centar",
        address = "Ilica 12, Zagreb",
        phone = "01 4567 890",
        room = "Ordinacija 3",
        note = "Donijeti nalaze",
        cancellable = true,
        createdAt = OffsetDateTime.parse("2026-12-05T10:00:00+01:00"),
        cancelledAt = null,
    )

    @Test
    fun `booking returns 201 with a Location header and the appointment`() {
        given(appointmentService.book(eq(patientId), anyRequest())).willReturn(booked)

        book("""{"slotId": 2, "note": "Donijeti nalaze"}""").andExpect {
            status { isCreated() }
            header { string("Location", "/api/v1/me/appointments/7") }
            jsonPath("$.id") { value(7) }
            jsonPath("$.status") { value("booked") }
        }
    }

    @Test
    fun `missing slotId is reported on slotId`() {
        book("""{"note": "Donijeti nalaze"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_FAILED") }
            jsonPath("$.errors[0].field") { value("slotId") }
        }
        verifyNoInteractions(appointmentService)
    }

    @Test
    fun `note longer than 500 characters is rejected`() {
        val note = "a".repeat(501)

        book("""{"slotId": 2, "note": "$note"}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.errors[0].field") { value("note") }
        }
        verifyNoInteractions(appointmentService)
    }

    @Test
    fun `unknown property is rejected with its name`() {
        book("""{"slotID": 2}""").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_FAILED") }
            jsonPath("$.errors[0].field") { value("slotID") }
        }
        verifyNoInteractions(appointmentService)
    }

    @Test
    fun `malformed JSON is rejected with 400`() {
        book("""{"slotId": """).andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("VALIDATION_FAILED") }
        }
        verifyNoInteractions(appointmentService)
    }

    @Test
    fun `taken slot returns 409 SLOT_TAKEN`() {
        given(appointmentService.book(eq(patientId), anyRequest()))
            .willThrow(BookingRejectedException(BookingProblem.SLOT_TAKEN))

        book("""{"slotId": 2}""").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("SLOT_TAKEN") }
        }
    }

    @Test
    fun `unknown slot returns 422 SLOT_NOT_OFFERED`() {
        given(appointmentService.book(eq(patientId), anyRequest())).willThrow(SlotNotOfferedException(99999))

        book("""{"slotId": 99999}""").andExpect {
            status { isUnprocessableContent() }
            jsonPath("$.code") { value("SLOT_NOT_OFFERED") }
        }
    }

    // POST /api/v1/me/appointments/{id}/cancel

    @Test
    fun `cancelling returns 200 with the cancelled appointment`() {
        val cancelled = booked.copy(
            status = "cancelled",
            cancellable = false,
            cancelledAt = OffsetDateTime.parse("2026-12-05T11:00:00+01:00"),
        )
        given(appointmentService.cancel(patientId, 7)).willReturn(cancelled)

        mockMvc.post("/api/v1/me/appointments/7/cancel").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("cancelled") }
            jsonPath("$.cancellable") { value(false) }
            jsonPath("$.cancelledAt") { value("2026-12-05T11:00:00+01:00") }
        }
    }

    @Test
    fun `cancelling an unknown or another patient's appointment returns 404`() {
        given(appointmentService.cancel(patientId, 6)).willThrow(AppointmentNotFoundException(6))

        mockMvc.post("/api/v1/me/appointments/6/cancel").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("APPOINTMENT_NOT_FOUND") }
        }
    }

    @Test
    fun `cancelling a done or started appointment returns 409`() {
        given(appointmentService.cancel(patientId, 1)).willThrow(AppointmentNotCancellableException(1))

        mockMvc.post("/api/v1/me/appointments/1/cancel").andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("APPOINTMENT_NOT_CANCELLABLE") }
        }
    }
}
