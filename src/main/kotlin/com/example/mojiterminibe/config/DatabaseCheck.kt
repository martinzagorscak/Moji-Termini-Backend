package com.example.mojiterminibe.config

import org.slf4j.LoggerFactory
import org.springframework.boot.CommandLineRunner
import org.springframework.context.annotation.Profile
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component

@Component
@Profile("dev")
class DatabaseCheck(private val jdbcTemplate: JdbcTemplate) : CommandLineRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(vararg args: String) {
        val version = jdbcTemplate.queryForObject("select version()", String::class.java)
        log.info("Connected to {}", version)
    }
}
