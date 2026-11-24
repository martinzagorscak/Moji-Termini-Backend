package com.example.mojiterminibe.doctor.repository

import com.example.mojiterminibe.doctor.entity.Clinic
import org.springframework.data.jpa.repository.JpaRepository

interface ClinicRepository : JpaRepository<Clinic, Long>
