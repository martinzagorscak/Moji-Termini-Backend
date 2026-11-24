package com.example.mojiterminibe.security

// The patient making the request. Services get the patient id from here, never from the request.
data class CurrentPatient(val id: Long)
