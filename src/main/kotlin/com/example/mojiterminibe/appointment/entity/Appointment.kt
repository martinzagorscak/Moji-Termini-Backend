package com.example.mojiterminibe.appointment.entity

import com.example.mojiterminibe.doctor.entity.Doctor
import com.example.mojiterminibe.doctor.entity.Slot
import com.example.mojiterminibe.patient.entity.Patient
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.Version
import java.time.Instant

@Entity
@Table(name = "appointment")
class Appointment(
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "patient_id") val patient: Patient,
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "slot_id") val slot: Slot,
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "doctor_id") val doctor: Doctor = slot.doctor,
    @Column(updatable = false) val startsAt: Instant = slot.startsAt,
    @Enumerated(EnumType.STRING) var status: AppointmentStatus,
    var note: String?,
    @Column(updatable = false) val createdAt: Instant,
    var cancelledAt: Instant? = null,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null
    @Version
    var version: Long = 0

    // No personal or health data (note) in toString: it may end up in logs.
    override fun toString(): String = "Appointment(id=$id, status=$status)"
}
