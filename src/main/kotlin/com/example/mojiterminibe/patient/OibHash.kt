package com.example.mojiterminibe.patient

import java.security.MessageDigest

// Plain SHA-256 can be brute-forced for an 11-digit number. In M18 this becomes HMAC-SHA256 with a secret key.
object OibHash {

    fun of(oib: Oib): String =
        MessageDigest.getInstance("SHA-256").digest(oib.value.toByteArray()).toHexString()
}
