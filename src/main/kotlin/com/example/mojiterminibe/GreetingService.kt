package com.example.mojiterminibe

import org.springframework.stereotype.Service

@Service
class GreetingService {

    fun greet(userName: String): HelloResponse {
        return HelloResponse(message = "Hello $userName")
    }
}

data class HelloResponse(val message: String)