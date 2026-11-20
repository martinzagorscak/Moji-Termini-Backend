package com.example.mojiterminibe

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class HelloController(private val greetingService: GreetingService) {

    @GetMapping("/hello")
    fun hello(@RequestParam userName: String = "World") = greetingService.greet(userName)
}
