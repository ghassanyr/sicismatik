package com.sicmatik.app.domain

import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime

/** The server decides when to remind. The phone has the last word, because it may know of logs that weren't sent yet. */
object Reminders {
    private const val WALK = 8 * 3_600_000L

    private fun Collection<LogEntry>.of(playerId: String?) = filter { it.playerId == playerId && !it.deleted && !it.rejected }
    private fun day(at: Long) = Instant.ofEpochMilli(at).atOffset(Weeks.zone).toLocalDate()

    fun shatToday(logs: Collection<LogEntry>, playerId: String?, now: Long) =
        logs.of(playerId).any { it.type == LogType.Shit && day(it.at) == day(now) }

    fun stillTrue(data: Map<String, String>, logs: Collection<LogEntry>, me: String?, now: Long): Boolean = when (data["event"]) {
        "dog" -> logs.of(data["player"]).none { it.at > now - WALK }
        "reminder" -> when (data["kind"]) {
            "forgot", "streak" -> !shatToday(logs, me, now)
            "empty" -> logs.of(me).none { day(it.at) == day(now) }
            else -> true
        }
        else -> true
    }

    /** Hours until midnight in Istanbul, rounded, at least 1. On Sunday that is also the end of the week. */
    fun hoursLeft(now: Long): Int {
        val time: ZonedDateTime = Instant.ofEpochMilli(now).atZone(Weeks.zone)
        val midnight = time.toLocalDate().plusDays(1).atStartOfDay(Weeks.zone)
        return ((Duration.between(time, midnight).toMinutes() + 30) / 60).toInt().coerceAtLeast(1)
    }
}
