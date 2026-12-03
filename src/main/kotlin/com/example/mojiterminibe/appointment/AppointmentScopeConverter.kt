package com.example.mojiterminibe.appointment

import org.springframework.core.convert.converter.Converter
import org.springframework.stereotype.Component

@Component
class AppointmentScopeConverter : Converter<String, AppointmentScope> {

    override fun convert(source: String): AppointmentScope =
        AppointmentScope.entries.firstOrNull { it.name.equals(source.trim(), ignoreCase = true) }
            ?: throw IllegalArgumentException("Unknown scope")
}
