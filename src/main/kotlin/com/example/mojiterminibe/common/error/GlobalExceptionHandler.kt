package com.example.mojiterminibe.common.error

import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import tools.jackson.databind.exc.UnrecognizedPropertyException
import java.net.URI

/**
 * Turns every error into RFC 9457 Problem Details with the spec's `code` and `requestId` extensions.
 *
 * - Our own errors ([ApiException]) carry their [ErrorCode].
 * - Spring's own errors (bad parameter type, unknown route, wrong HTTP method...) are handled by
 *   [ResponseEntityExceptionHandler] and get a code from their status in [handleExceptionInternal].
 * - Anything else is a 500 with a generic message; the details only go to the log.
 */
@RestControllerAdvice
class GlobalExceptionHandler : ResponseEntityExceptionHandler() {

    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ApiException::class)
    fun handleApiException(ex: ApiException, request: HttpServletRequest): ResponseEntity<ProblemDetail> =
        ResponseEntity
            .status(ex.code.status)
            .body(problem(ex.code, ex.code.status, ex.detail, request.requestURI))

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(ex: Exception, request: HttpServletRequest): ResponseEntity<ProblemDetail> {
        // The full stack trace goes to the log, never to the client: it may contain SQL, class names or personal data.
        log.error("Unexpected error on {} {}", request.method, request.requestURI, ex)

        val code = ErrorCode.INTERNAL_ERROR
        return ResponseEntity
            .status(code.status)
            .body(problem(code, code.status, "An unexpected error occurred.", request.requestURI))
    }

    // Every Spring MVC error handled by ResponseEntityExceptionHandler passes through here.
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val code = when (statusCode.value()) {
            404 -> ErrorCode.NOT_FOUND
            405 -> ErrorCode.METHOD_NOT_ALLOWED
            in 400..499 -> ErrorCode.VALIDATION_FAILED
            else -> ErrorCode.INTERNAL_ERROR
        }
        val errors = fieldErrors(ex)
        val detail = when {
            errors != null -> "Request has invalid fields."
            // Spring's own detail ("Method 'DELETE' is not supported.") is safe to keep; fall back to the title.
            else -> (body as? ProblemDetail)?.detail ?: code.title
        }
        val path = (request as ServletWebRequest).request.requestURI

        val problem = problem(code, statusCode, detail, path)
        if (errors != null) problem.setProperty("errors", errors)

        return ResponseEntity
            .status(statusCode)
            .headers(headers) // keeps e.g. the Allow header on 405
            .body(problem)
    }

    // One {field, message} entry per invalid field, as in the spec's validation error example.
    private fun fieldErrors(ex: Exception): List<FieldError>? = when (ex) {
        // Constraint on a controller parameter: @Min(0) page, @Max(100) size, @Size(max = 80) specialty
        is HandlerMethodValidationException -> ex.parameterValidationResults.flatMap { result ->
            val field = result.methodParameter.parameterName ?: "unknown"
            result.resolvableErrors.map { FieldError(field, it.defaultMessage ?: INVALID) }
        }
        // Constraint on a request body field: @Valid @RequestBody BookAppointmentRequest (M13)
        is MethodArgumentNotValidException -> ex.bindingResult.fieldErrors.map { FieldError(it.field, it.defaultMessage ?: INVALID) }
        // Value that cannot be converted to the parameter type: ?scope=soon, /doctors/abc
        is MethodArgumentTypeMismatchException -> listOf(FieldError(ex.name, "has an invalid value"))
        // Unknown property in the JSON body: {"slotID": 5} (FAIL_ON_UNKNOWN_PROPERTIES = true)
        is HttpMessageNotReadableException -> (ex.cause as? UnrecognizedPropertyException)
            ?.let { listOf(FieldError(it.propertyName, "is not a known field")) }
        else -> null
    }

    private fun problem(code: ErrorCode, status: HttpStatusCode, detail: String, path: String): ProblemDetail =
        ProblemDetail.forStatusAndDetail(status, detail).apply {
            type = URI.create(code.type)
            title = code.title
            instance = URI.create(path)
            setProperty("code", code.name)
            setProperty("requestId", null) // filled by the request-id filter in M21
        }

    private companion object {
        const val INVALID = "is invalid"
    }
}
