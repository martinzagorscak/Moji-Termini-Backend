package com.example.mojiterminibe.patient.entity

import com.example.mojiterminibe.patient.Oib
import com.example.mojiterminibe.patient.OibConverter
import com.example.mojiterminibe.patient.OibHash
import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "patient")
class Patient(
    var name: String,

    @Convert(converter = OibConverter::class)
    @Column(name = "oib_encrypted")
    var oib: Oib,

    // The column is CHAR(64); without this Hibernate's validate expects VARCHAR.
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 64)
    var oibHash: String = OibHash.of(oib),
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    // No personal data (name, OIB) in toString: it may end up in logs.
    override fun toString(): String = "Patient(id=$id)"
}
