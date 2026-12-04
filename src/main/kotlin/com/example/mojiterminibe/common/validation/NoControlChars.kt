package com.example.mojiterminibe.common.validation

import jakarta.validation.Constraint
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext
import jakarta.validation.Payload
import kotlin.reflect.KClass

/**
 * The text must not contain control characters (e.g. \u0000, \u001B, tab), except line breaks (\n, \r).
 * Invisible control characters can break logs, terminals and how the app displays the text.
 *
 * `null` is valid: whether the field is required is decided by @NotNull, not by this constraint.
 */
@Target(AnnotationTarget.FIELD, AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.PROPERTY_GETTER)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Constraint(validatedBy = [NoControlCharsValidator::class])
annotation class NoControlChars(
    // message, groups and payload are required by Bean Validation for every constraint annotation.
    val message: String = "must not contain control characters",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = [],
)

class NoControlCharsValidator : ConstraintValidator<NoControlChars, String?> {

    override fun isValid(value: String?, context: ConstraintValidatorContext): Boolean =
        value == null || value.none { it.isISOControl() && it != '\n' && it != '\r' }
}
