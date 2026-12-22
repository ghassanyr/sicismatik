package com.sicmatik.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

/** Weeks start Monday 00:00 Istanbul time for everyone, wherever their phone is. */
object Weeks {
    val zone: ZoneOffset = ZoneOffset.ofHours(3)

    fun startOf(at: Long): LocalDate =
        Instant.ofEpochMilli(at).atOffset(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun millis(weekStart: LocalDate): Long = weekStart.atStartOfDay(zone).toInstant().toEpochMilli()

    fun endMillis(weekStart: LocalDate): Long = millis(weekStart.plusWeeks(1))
}
