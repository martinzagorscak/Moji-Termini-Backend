package com.example.mojiterminibe.appointment

import org.springframework.data.domain.Sort

enum class AppointmentScope(val sort: Sort) {
    UPCOMING(Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"))),
    PAST(Sort.by(Sort.Order.desc("startsAt"), Sort.Order.desc("id"))),
    ALL(UPCOMING.sort),
}
