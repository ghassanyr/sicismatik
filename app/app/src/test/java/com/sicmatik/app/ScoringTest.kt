package com.sicmatik.app

import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.LogType.Piss
import com.sicmatik.app.domain.LogType.Shit
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Scoring
import com.sicmatik.app.domain.Weeks
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoringTest {
    private val a = Player("a", "A", false, 0, "", 1)
    private val b = Player("b", "B", false, 0, "", 2)
    private val jc = Player("jc", "Jc", true, 0, "", 4)
    private val players = listOf(a, b, jc)
    private var n = 0
    private fun log(p: Player, type: LogType, at: String = "2026-06-10T12:00:00Z") =
        LogEntry("${n++}", p.id, p.id, type, Instant.parse(at).toEpochMilli())

    @Test fun `a shit is worth three pisses`() {
        val s = Scoring.standings(players, listOf(log(a, Shit), log(b, Piss), log(b, Piss), log(b, Piss)))
        assertEquals(listOf("a" to 3, "b" to 3, "jc" to 0), s.map { it.player.id to it.points })
        assertEquals("a tie shares first place", listOf(1, 1, 3), s.map { it.rank })
    }

    @Test fun `crowns are separate from points and nobody gets one for zero`() {
        val s = Scoring.standings(players, listOf(log(a, Shit), log(a, Shit), log(jc, Piss), log(jc, Piss))).associateBy { it.player.id }
        assertTrue(s.getValue("a").shitCrown); assertFalse(s.getValue("a").pissCrown)
        assertTrue(s.getValue("jc").pissCrown); assertFalse(s.getValue("b").shitCrown)
        assertFalse(Scoring.standings(players, emptyList()).any { it.shitCrown || it.pissCrown })
    }

    @Test fun `deleted and refused logs do not count`() {
        val s = Scoring.standings(players, listOf(log(a, Shit).copy(deleted = true), log(a, Piss).copy(rejected = true)))
        assertEquals(0, s.first().points)
    }

    @Test fun `the week turns at Monday midnight in Istanbul`() {
        fun week(t: String) = Weeks.startOf(Instant.parse(t).toEpochMilli())
        assertEquals(LocalDate.of(2026, 6, 1), week("2026-06-07T20:59:59.999Z"))
        assertEquals(LocalDate.of(2026, 6, 8), week("2026-06-07T21:00:00Z"))
        val logs = listOf(log(a, Shit, "2026-06-07T20:59:59Z"), log(b, Piss, "2026-06-07T21:00:00Z"))
        assertEquals("b", Scoring.week(players, logs, LocalDate.of(2026, 6, 8)).first().player.id)
    }

    @Test fun `history leaves out the running week and empty weeks`() {
        val logs = listOf(log(a, Shit, "2026-05-20T12:00:00Z"), log(b, Shit, "2026-06-03T12:00:00Z"), log(b, Piss))
        val h = Scoring.history(players, logs, Instant.parse("2026-06-10T13:00:00Z").toEpochMilli())
        assertEquals(listOf("2026-06-01", "2026-05-18"), h.map { it.week.toString() })
        assertEquals(listOf("b"), h.first().winners.map { it.player.id })
    }
}
