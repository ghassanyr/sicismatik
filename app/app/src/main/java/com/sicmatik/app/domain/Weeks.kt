package com.sicmatik.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Weeks start Monday 00:00 on the group's clock, wherever each phone is. */
data class Weeks(val zone: ZoneId) {
    fun startOf(at: Long): LocalDate =
        Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun millis(weekStart: LocalDate): Long = weekStart.atStartOfDay(zone).toInstant().toEpochMilli()

    fun endMillis(weekStart: LocalDate): Long = millis(weekStart.plusWeeks(1))
}
