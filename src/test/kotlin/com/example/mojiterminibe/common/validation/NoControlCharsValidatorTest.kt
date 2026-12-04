package com.example.mojiterminibe.common.validation

import jakarta.validation.ConstraintValidatorContext
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NoControlCharsValidatorTest {

    private val validator = NoControlCharsValidator()

    // The validator never uses the context, so an empty mock is enough.
    private val context = mock(ConstraintValidatorContext::class.java)

    private fun isValid(value: String?) = validator.isValid(value, context)

    @Test
    fun `plain text is valid`() {
        assertTrue(isValid("Donijeti nalaze EKG-a"))
    }

    @Test
    fun `Croatian letters are valid`() {
        assertTrue(isValid("Ne voziti nakon pregleda (kapi za širenje zjenica) – čćžšđ"))
    }

    @Test
    fun `line breaks are valid`() {
        assertTrue(isValid("Prvi red\nDrugi red"))
        assertTrue(isValid("Prvi red\r\nDrugi red"))
    }

    @Test
    fun `null is valid, because @NotNull decides whether the field is required`() {
        assertTrue(isValid(null))
    }

    @Test
    fun `null character is rejected`() {
        assertFalse(isValid("Donijeti\u0000nalaze"))
    }

    @Test
    fun `escape character is rejected`() {
        assertFalse(isValid("\u001B[31mcrveno"))
    }

    @Test
    fun `tab is rejected`() {
        assertFalse(isValid("Donijeti\tnalaze"))
    }
}
