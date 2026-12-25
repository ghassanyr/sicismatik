package com.sicmatik.app.domain

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The server decides when to remind. The phone has the last word, because it may know of logs that weren't sent yet. */
object Reminders {
    private const val WALK = 8 * 3_600_000L

    private fun Collection<LogEntry>.counted() = filter { !it.deleted && !it.rejected }
    private fun day(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    /** [mine] is everything you ever logged, whichever group it was in. */
    fun shatToday(mine: Collection<LogEntry>, zone: ZoneId, now: Long) =
        mine.counted().any { it.type == LogType.Shit && day(it.at, zone) == day(now, zone) }

    fun stillTrue(data: Map<String, String>, logs: Collection<LogEntry>, mine: Collection<LogEntry>, zone: ZoneId, now: Long): Boolean =
        when (data["event"]) {
            "pet" -> logs.counted().none { it.playerId == data["player"] && it.at > now - WALK }
            "reminder" -> when (data["kind"]) {
                "forgot", "streak" -> !shatToday(mine, zone, now)
                "empty" -> mine.counted().none { day(it.at, zone) == day(now, zone) }
                else -> true
            }
            else -> true
        }

    /** Hours until midnight on the group's clock, rounded, at least 1. On Sunday that is also the end of the week. */
    fun hoursLeft(now: Long, zone: ZoneId): Int {
        val time = Instant.ofEpochMilli(now).atZone(zone)
        val midnight = time.toLocalDate().plusDays(1).atStartOfDay(zone)
        return ((Duration.between(time, midnight).toMinutes() + 30) / 60).toInt().coerceAtLeast(1)
    }
}
