package com.example.mojiterminibe.appointment.exception

import com.example.mojiterminibe.appointment.BookingProblem
import com.example.mojiterminibe.common.error.ApiException

class BookingRejectedException(problem: BookingProblem) :
    ApiException(code = problem.code, detail = "Booking rejected: ${problem.name}")
