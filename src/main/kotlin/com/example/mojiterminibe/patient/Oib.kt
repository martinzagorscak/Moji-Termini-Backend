package com.example.mojiterminibe.patient

import com.example.mojiterminibe.patient.exception.InvalidOibException

/**
 * Croatian personal ID number: 11 digits with an ISO 7064 MOD 11,10 check digit.
 * An instance always holds a valid OIB. toString() is masked so the value never ends up in logs by accident.
 */
class Oib private constructor(val value: String) {

    fun masked(): String = "*".repeat(9) + value.takeLast(2)

    override fun toString(): String = masked()

    override fun equals(other: Any?): Boolean = other is Oib && other.value == value

    override fun hashCode(): Int = value.hashCode()

    companion object {
        private val ELEVEN_DIGITS = Regex("\\d{11}")

        fun of(raw: String): Oib {
            if (!isValid(raw)) throw InvalidOibException()
            return Oib(raw)
        }

        fun isValid(raw: String): Boolean {
            if (!ELEVEN_DIGITS.matches(raw)) return false

            var a = 10
            for (i in 0 until 10) {
                a = (a + raw[i].digitToInt()) % 10
                if (a == 0) a = 10
                a = (a * 2) % 11
            }
            val checkDigit = (11 - a) % 10
            return checkDigit == raw[10].digitToInt()
        }
    }
}
