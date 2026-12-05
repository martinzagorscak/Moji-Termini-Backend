package com.example.mojiterminibe.appointment

import com.example.mojiterminibe.appointment.entity.AppointmentStatus.BOOKED
import com.example.mojiterminibe.appointment.entity.AppointmentStatus.CANCELLED
import com.example.mojiterminibe.appointment.entity.AppointmentStatus.DONE
import org.junit.jupiter.api.Test
import org.springframework.data.domain.Sort
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppointmentRulesTest {

    private val now = Instant.parse("2026-11-24T10:00:00Z")
    private val rules = AppointmentRules(Clock.fixed(now, ZoneOffset.UTC))

    private val inOneHour = now.plus(Duration.ofHours(1))
    private val oneHourAgo = now.minus(Duration.ofHours(1))

    // R-07: upcoming = startsAt > now and status is not DONE

    @Test
    fun `booked appointment in the future is upcoming`() {
        assertTrue(rules.isUpcoming(BOOKED, inOneHour))
    }

    @Test
    fun `cancelled appointment in the future stays upcoming`() {
        assertTrue(rules.isUpcoming(CANCELLED, inOneHour))
    }

    @Test
    fun `done appointment is never upcoming`() {
        assertFalse(rules.isUpcoming(DONE, inOneHour))
    }

    @Test
    fun `booked appointment in the past is past`() {
        assertFalse(rules.isUpcoming(BOOKED, oneHourAgo))
    }

    @Test
    fun `appointment starting exactly now is past`() {
        assertFalse(rules.isUpcoming(BOOKED, now))
    }

    // R-05: cancellable = BOOKED and startsAt > now

    @Test
    fun `booked appointment in the future is cancellable`() {
        assertTrue(rules.isCancellable(BOOKED, inOneHour))
    }

    @Test
    fun `cancelled appointment is not cancellable again`() {
        assertFalse(rules.isCancellable(CANCELLED, inOneHour))
    }

    @Test
    fun `done appointment is not cancellable`() {
        assertFalse(rules.isCancellable(DONE, inOneHour))
    }

    @Test
    fun `booked appointment that already started is not cancellable`() {
        assertFalse(rules.isCancellable(BOOKED, oneHourAgo))
    }

    @Test
    fun `appointment starting exactly now is not cancellable`() {
        assertFalse(rules.isCancellable(BOOKED, now))
    }

    // R-08: upcoming ascending, past descending, ties broken by id in the same direction; all is sorted like upcoming

    @Test
    fun `upcoming is sorted by startsAt then id, ascending`() {
        val expected = Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"))

        assertEquals(expected, AppointmentScope.UPCOMING.sort)
    }

    @Test
    fun `past is sorted by startsAt then id, descending`() {
        val expected = Sort.by(Sort.Order.desc("startsAt"), Sort.Order.desc("id"))

        assertEquals(expected, AppointmentScope.PAST.sort)
    }

    @Test
    fun `all is sorted like upcoming`() {
        assertEquals(AppointmentScope.UPCOMING.sort, AppointmentScope.ALL.sort)
    }

    // R-01 … R-04: checkBooking returns the problem, or null when the slot can be booked

    private fun check(
        doctorActive: Boolean = true,
        slotStartsAt: Instant = inOneHour,
        slotTaken: Boolean = false,
        patientBusy: Boolean = false,
    ) = rules.checkBooking(doctorActive, slotStartsAt, slotTaken, patientBusy)

    @Test
    fun `free future slot of an active doctor can be booked`() {
        assertNull(check())
    }

    @Test
    fun `slot of an inactive doctor is rejected`() {
        assertEquals(BookingProblem.DOCTOR_UNAVAILABLE, check(doctorActive = false))
    }

    @Test
    fun `slot in the past is rejected`() {
        assertEquals(BookingProblem.SLOT_IN_PAST, check(slotStartsAt = oneHourAgo))
    }

    @Test
    fun `slot starting exactly now is in the past`() {
        assertEquals(BookingProblem.SLOT_IN_PAST, check(slotStartsAt = now))
    }

    @Test
    fun `taken slot is rejected`() {
        assertEquals(BookingProblem.SLOT_TAKEN, check(slotTaken = true))
    }

    @Test
    fun `patient with another booking at the same time is rejected`() {
        assertEquals(BookingProblem.PATIENT_BUSY, check(patientBusy = true))
    }

    @Test
    fun `permanent problems win over temporary ones`() {
        // A past slot will never become bookable, even if it is freed, so SLOT_IN_PAST is the real reason.
        assertEquals(BookingProblem.SLOT_IN_PAST, check(slotStartsAt = oneHourAgo, slotTaken = true))
        assertEquals(BookingProblem.DOCTOR_UNAVAILABLE, check(doctorActive = false, slotStartsAt = oneHourAgo))
        assertEquals(BookingProblem.SLOT_TAKEN, check(slotTaken = true, patientBusy = true))
    }

    // R-05: only a BOOKED appointment that has not started yet can be cancelled; CANCELLED is idempotent

    @Test
    fun `booked appointment in the future is cancelled`() {
        assertEquals(CancelDecision.CANCEL, rules.checkCancel(BOOKED, inOneHour))
    }

    @Test
    fun `cancelled appointment is already cancelled, in the future or in the past`() {
        assertEquals(CancelDecision.ALREADY_CANCELLED, rules.checkCancel(CANCELLED, inOneHour))
        assertEquals(CancelDecision.ALREADY_CANCELLED, rules.checkCancel(CANCELLED, oneHourAgo))
    }

    @Test
    fun `done appointment cannot be cancelled`() {
        assertEquals(CancelDecision.NOT_CANCELLABLE, rules.checkCancel(DONE, oneHourAgo))
    }

    @Test
    fun `booked appointment that already started cannot be cancelled`() {
        assertEquals(CancelDecision.NOT_CANCELLABLE, rules.checkCancel(BOOKED, oneHourAgo))
    }

    @Test
    fun `booked appointment starting exactly now cannot be cancelled`() {
        assertEquals(CancelDecision.NOT_CANCELLABLE, rules.checkCancel(BOOKED, now))
    }
}
