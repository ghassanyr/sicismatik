package com.sicmatik.app

import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.LogType.Piss
import com.sicmatik.app.domain.LogType.Shit
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.domain.Scoring
import com.sicmatik.app.domain.Weeks
import com.sicmatik.app.domain.stars
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoringTest {
    private val a = Player("a", "A", false, 0, "", 1)
    private val b = Player("b", "B", false, 0, "", 2)
    private val jc = Player("jc", "Jc", true, 0, "", 4)
    private val players = listOf(a, b, jc)
    private val weeks = Weeks(ZoneId.of("Europe/Istanbul"))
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

    @Test fun `deleted, refused and doubted logs do not count`() {
        val s = Scoring.standings(players, listOf(log(a, Shit).copy(deleted = true), log(a, Piss).copy(rejected = true), log(a, Shit).copy(doubted = true)))
        assertEquals(0, s.first().points)
    }

    @Test fun `the week turns at Monday midnight in Istanbul`() {
        fun week(t: String) = weeks.startOf(Instant.parse(t).toEpochMilli())
        assertEquals(LocalDate.of(2026, 6, 1), week("2026-06-07T20:59:59.999Z"))
        assertEquals(LocalDate.of(2026, 6, 8), week("2026-06-07T21:00:00Z"))
        val logs = listOf(log(a, Shit, "2026-06-07T20:59:59Z"), log(b, Piss, "2026-06-07T21:00:00Z"))
        assertEquals("b", Scoring.week(players, logs, weeks, LocalDate.of(2026, 6, 8)).first().player.id)
    }

    @Test fun `history leaves out the running week and empty weeks`() {
        val logs = listOf(log(a, Shit, "2026-05-20T12:00:00Z"), log(b, Shit, "2026-06-03T12:00:00Z"), log(b, Piss))
        val h = Scoring.history(players, logs, weeks, Instant.parse("2026-06-10T13:00:00Z").toEpochMilli())
        assertEquals(listOf("2026-06-01", "2026-05-18"), h.map { it.week.toString() })
        assertEquals(listOf("b"), h.first().winners.map { it.player.id })
    }

    @Test fun `another group's week turns on its own clock, also when that one changes`() {
        val newYork = Weeks(ZoneId.of("America/New_York"))
        fun week(t: String) = newYork.startOf(Instant.parse(t).toEpochMilli())
        assertEquals(LocalDate.of(2026, 6, 1), week("2026-06-08T03:59:59Z"))
        assertEquals(LocalDate.of(2026, 6, 8), week("2026-06-08T04:00:00Z"))
        assertEquals("winter time", LocalDate.of(2026, 11, 2), week("2026-11-09T04:59:59Z"))
        assertEquals("the week the clock goes back is an hour longer", 169 * 3_600_000L, LocalDate.of(2026, 10, 26).let { newYork.endMillis(it) - newYork.millis(it) })
    }

    @Test fun `someone who left only shows in weeks they scored in`() {
        val gone = b.copy(leftAt = 1)
        val everyone = listOf(a, gone, jc)
        val logs = listOf(log(gone, Shit, "2026-05-20T12:00:00Z"), log(a, Piss, "2026-05-20T12:00:00Z"), log(a, Piss, "2026-06-03T12:00:00Z"))
        val h = Scoring.history(everyone, logs, weeks, Instant.parse("2026-06-10T13:00:00Z").toEpochMilli())
        assertEquals(listOf(listOf("a", "jc"), listOf("b", "a", "jc")), h.map { w -> w.standings.map { it.player.id } })
        assertEquals("and can still have won", listOf("b"), h.last().winners.map { it.player.id })
    }

    private fun crew(vararg players: Player) = Crew.of(Group("g", "", "Europe/Istanbul", "CODE"), "a", players.toList())

    @Test fun `your own seats in earlier groups are yours, but not part of this one`() {
        val before = Player("old", "A", false, 0, "", 1, group = "other", user = "ua", leftAt = 1)
        val me = a.copy(group = "g", user = "ua"); val friend = b.copy(group = "g", user = "ub", leftAt = 1); val pet = jc.copy(group = "g")
        val crew = crew(me, before, friend, pet)!!
        assertEquals(listOf("a", "b", "jc"), crew.everyone.map { it.id })
        assertEquals(listOf("a", "jc"), crew.members.map { it.id })
        assertEquals(listOf("a", "old"), crew.mine(listOf(log(me, Shit), log(before, Shit), log(friend, Shit), log(pet, Shit))).map { it.playerId })
        assertEquals("not known until your seat is", null, crew(before, friend))
        assertEquals("an unknown time zone is no reason to crash", "Europe/Istanbul", crew.group.copy(timezone = "Mars/Base").zone.id)
    }

    @Test fun `you can doubt what others logged, for two days, if someone could agree`() {
        val now = Instant.parse("2026-06-10T12:00:00Z").toEpochMilli()
        val c = Player("c", "C", false, 0, "", 3)
        fun crew(vararg players: Player) = Crew.of(Group("g", "", "Europe/Istanbul", ""), "a", players.map { it.copy(group = "g") })!!
        val three = crew(a, b, c, jc)
        assertTrue(three.canDoubt(log(b, Shit), now))
        assertFalse("your own", three.canDoubt(log(a, Shit), now))
        assertFalse("yours for a pet", three.canDoubt(log(jc, Shit).copy(byId = "a"), now))
        assertTrue("a friend's for a pet", three.canDoubt(log(jc, Shit).copy(byId = "b"), now))
        assertTrue(three.canDoubt(log(b, Shit, "2026-06-08T12:01:00Z"), now))
        assertFalse("settled", three.canDoubt(log(b, Shit, "2026-06-08T12:00:00Z"), now))
        assertFalse("just the two of you", crew(a, b, jc).canDoubt(log(b, Shit), now))
        assertFalse("the third one left", crew(a, b, c.copy(leftAt = 1)).canDoubt(log(b, Shit), now))
    }

    @Test fun `friends rate the place, and you don't rate your own`() {
        val crew = Crew.of(Group("g", "", "Europe/Istanbul", ""), "a", listOf(a, b.copy(user = "ub"), jc).map { it.copy(group = "g") })!!
        assertTrue(crew.canRate(log(b, Shit).copy(place = "Ofis")))
        assertFalse("nowhere to rate", crew.canRate(log(b, Shit)))
        assertFalse(crew.canRate(log(a, Shit).copy(place = "Ofis")))
        assertFalse("a pet you logged for", crew.canRate(log(jc, Shit).copy(byId = "a", place = "Park")))
        val blocking = crew.copy(blocked = setOf("ub"))
        assertEquals("", blocking.shown(log(b, Shit).copy(place = "Ofis")).place)
        fun reaction(stars: Int) = Reaction("$stars", "x", "p$stars", "", stars = stars)
        assertEquals(4.5, listOf(reaction(4), reaction(5), reaction(0)).stars()!!, 0.0)
        assertEquals(null, listOf(reaction(0)).stars())
    }

    @Test fun `someone you blocked has no face, but keeps their points`() {
        val players = listOf(Player("a", "A", false, 0, "a.jpg", 1, "g", "ua"), Player("b", "B", false, 0, "b.jpg", 2, "g", "ub"), Player("c", "C", true, 0, "c.jpg", 3, "g"))
        val crew = Crew.of(Group("g", "", "Europe/Istanbul", "CODE"), "a", players, blocked = setOf("ub"))!!
        assertEquals(listOf("a.jpg", "", "c.jpg"), crew.members.map { it.photo })
        assertEquals("what is saved on the phone stays complete", "b.jpg", crew.players[1].photo)
        val written = listOf("a", "b").map { LogEntry(it, "c", it, LogType.Shit, 0, note = "by $it") }
        assertEquals("a pet's log can be theirs, too", listOf("by a", ""), written.map { crew.shown(it).note })
        val week = Scoring.week(crew.everyone, listOf(LogEntry("x", "b", "b", LogType.Shit, 0)), crew.weeks, crew.weeks.startOf(0))
        assertEquals("b", week.first().player.id)
    }
}
