package com.sicmatik.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Achievement { First, NightShift, FiveInADay, WeekStreak, Legendary, Marathon, Fountain, Hundred }

data class DayCount(val day: LocalDate, val shits: Int, val pisses: Int)

data class PlayerStats(
    val shits: Int,
    val pisses: Int,
    /** Days in a row with at least one shit. Today only counts once it happened. */
    val streak: Int,
    val longestStreak: Int,
    val mostShitsInADay: Int,
    val mostPissesInADay: Int,
    val longestSeconds: Int,
    /** The last [Stats.DAYS] days, oldest first. */
    val days: List<DayCount>,
    val shitsByHour: List<Int>,
    val pissesByHour: List<Int>,
    val achievements: Set<Achievement>,
) {
    val points get() = shits * LogType.Shit.points + pisses * LogType.Piss.points
}

object Stats {
    const val DAYS = 14

    fun of(playerId: String, logs: Collection<LogEntry>, now: Long, zone: ZoneId): PlayerStats {
        val mine = logs.filter { it.playerId == playerId && !it.deleted && !it.rejected }
        fun time(entry: LogEntry) = Instant.ofEpochMilli(entry.at).atZone(zone)
        val (shits, pisses) = mine.partition { it.type == LogType.Shit }
        val shitDays = shits.groupingBy { time(it).toLocalDate() }.eachCount()
        val pissDays = pisses.groupingBy { time(it).toLocalDate() }.eachCount()
        val shitHours = shits.groupingBy { time(it).hour }.eachCount()
        val pissHours = pisses.groupingBy { time(it).hour }.eachCount()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

        val last = if (today in shitDays) today else today.minusDays(1)
        val streak = generateSequence(last) { it.minusDays(1) }.takeWhile { it in shitDays }.count()
        val longest = shitDays.keys.filter { it.minusDays(1) !in shitDays }
            .maxOfOrNull { first -> generateSequence(first) { it.plusDays(1) }.takeWhile { it in shitDays }.count() } ?: 0
        val mostShits = shitDays.values.maxOrNull() ?: 0
        val mostPisses = pissDays.values.maxOrNull() ?: 0
        val longestSeconds = mine.maxOfOrNull { it.durationSeconds } ?: 0

        val earned = buildSet {
            if (shits.isNotEmpty()) add(Achievement.First)
            if (mine.any { time(it).hour in 2..4 }) add(Achievement.NightShift)
            if (mostShits >= 5) add(Achievement.FiveInADay)
            if (longest >= 7) add(Achievement.WeekStreak)
            if (shits.any { it.size == LogSize.Legendary }) add(Achievement.Legendary)
            if (longestSeconds >= 30 * 60) add(Achievement.Marathon)
            if (mostPisses >= 10) add(Achievement.Fountain)
            if (shits.size >= 100) add(Achievement.Hundred)
        }
        return PlayerStats(
            shits = shits.size,
            pisses = pisses.size,
            streak = streak,
            longestStreak = longest,
            mostShitsInADay = mostShits,
            mostPissesInADay = mostPisses,
            longestSeconds = longestSeconds,
            days = List(DAYS) { today.minusDays((DAYS - 1 - it).toLong()) }
                .map { DayCount(it, shitDays[it] ?: 0, pissDays[it] ?: 0) },
            shitsByHour = List(24) { shitHours[it] ?: 0 },
            pissesByHour = List(24) { pissHours[it] ?: 0 },
            achievements = earned,
        )
    }
}
