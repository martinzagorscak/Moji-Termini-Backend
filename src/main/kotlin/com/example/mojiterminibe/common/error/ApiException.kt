package com.example.mojiterminibe.common.error

/**
 * Base class for errors the API reports to the client. Services throw a subclass with a business meaning
 * (e.g. DoctorNotFoundException); GlobalExceptionHandler turns the [code] and [detail] into Problem Details.
 *
 * [detail] is for developers and must never contain personal data: it is sent to the client and may be logged.
 */
abstract class ApiException(val code: ErrorCode, val detail: String) : RuntimeException(detail)
