package com.sicmatik.app

import com.sicmatik.app.domain.Achievement
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Stats
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsTest {
    private val zone = ZoneId.of("Europe/Istanbul")
    private var n = 0
    private fun at(t: String) = LocalDateTime.parse(t).atZone(zone).toInstant().toEpochMilli()
    private fun shit(t: String) = LogEntry("${n++}", "a", "a", LogType.Shit, at(t))
    private fun piss(t: String) = LogEntry("${n++}", "a", "a", LogType.Piss, at(t))
    private val now = at("2026-12-10T12:00")
    private fun stats(vararg logs: LogEntry) = Stats.of(logs.toList(), now, zone)

    @Test fun `nothing logged yet`() {
        val s = stats()
        assertEquals(listOf(0, 0, 0, 0), listOf(s.points, s.streak, s.longestStreak, s.mostShitsInADay))
        assertTrue(s.achievements.isEmpty())
        assertEquals(Stats.DAYS, s.days.size)
    }

    @Test fun `a streak is still alive in the morning before today's shit`() {
        val until = arrayOf(shit("2026-12-07T08:00"), shit("2026-12-08T23:59"), shit("2026-12-09T00:01"))
        assertEquals(3, stats(*until).streak)
        assertEquals(4, stats(*until, shit("2026-12-10T09:00")).streak)
        assertEquals("a missed day ends it", 0, stats(shit("2026-12-08T10:00")).streak)
        assertEquals("pissing does not keep it", 0, stats(piss("2026-12-10T10:00")).streak)
    }

    @Test fun `the longest streak is remembered`() {
        val s = stats(*Array(7) { shit("2026-11-0${it + 1}T10:00") }, shit("2026-12-10T10:00"))
        assertEquals(1, s.streak)
        assertEquals(7, s.longestStreak)
        assertTrue(Achievement.WeekStreak in s.achievements)
    }

    @Test fun `days and hours use the local clock`() {
        val s = stats(shit("2026-12-10T00:30"), piss("2026-12-10T03:15"), piss("2026-12-09T23:59"))
        assertEquals(1 to 1, s.days.last().let { it.shits to it.pisses })
        assertEquals(1, s.days[s.days.size - 2].pisses)
        assertEquals(1, s.shitsByHour[0]); assertEquals(1, s.pissesByHour[23])
        assertTrue(Achievement.NightShift in s.achievements)
    }

    @Test fun `deleted, refused and doubted logs are left out`() {
        val s = stats(
            shit("2026-12-10T10:00").copy(deleted = true),
            shit("2026-12-10T10:00").copy(doubted = true),
            shit("2026-12-10T10:00").copy(rejected = true), shit("2026-12-10T10:00").copy(size = LogSize.Legendary, durationSeconds = 1800),
        )
        assertEquals(1, s.shits)
        assertEquals(setOf(Achievement.First, Achievement.Legendary, Achievement.Marathon), s.achievements)
    }
}
