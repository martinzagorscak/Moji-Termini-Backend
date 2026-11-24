package com.example.mojiterminibe.patient.exception

// The message deliberately does not contain the value: exception messages end up in logs.
class InvalidOibException : RuntimeException("Invalid OIB")
