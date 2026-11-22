package com.example.mojiterminibe.doctor

import org.springframework.data.jpa.repository.JpaRepository

interface ClinicRepository : JpaRepository<Clinic, Long>
