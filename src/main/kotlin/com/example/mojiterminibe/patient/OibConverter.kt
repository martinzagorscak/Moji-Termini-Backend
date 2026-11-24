package com.example.mojiterminibe.patient

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

// Stores the OIB as plain text for now. In M18 this converter encrypts it (AES-GCM); nothing else changes.
@Converter
class OibConverter : AttributeConverter<Oib, String> {

    override fun convertToDatabaseColumn(attribute: Oib): String = attribute.value

    override fun convertToEntityAttribute(dbData: String): Oib = Oib.of(dbData)
}
