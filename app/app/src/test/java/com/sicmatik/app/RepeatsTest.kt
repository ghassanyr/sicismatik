package com.sicmatik.app

import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.LogType.Piss
import com.sicmatik.app.domain.LogType.Shit
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Repeats
import com.sicmatik.app.domain.Repeats.Mark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RepeatsTest {
    private val a = Player("a", "A", false, 0, "", 1)
    private val b = Player("b", "B", false, 0, "", 2)
    private val jc = Player("jc", "Jc", true, 0, "", 4)
    private val minute = 60_000L
    private val now = 1_800_000_000_000L
    private fun log(p: Player, type: LogType, minutesAgo: Double, id: String = "$minutesAgo") =
        LogEntry(id, p.id, "b", type, now - (minutesAgo * minute).toLong())

    @Test fun `asks within five minutes, and not after that`() {
        fun before(minutesAgo: Double) = Repeats.before(listOf(log(a, Shit, minutesAgo)), a, Shit, now)
        assertEquals(3, before(3.5)!!.minutes)
        assertEquals("never zero minutes", 1, before(0.1)!!.minutes)
        assertNotNull(before(4.99))
        assertNull(before(5.0))
        assertNotNull("a friend's clock is a little ahead", before(-0.5))
    }

    @Test fun `only about the same player and the same thing`() {
        val logs = listOf(log(a, Shit, 1.0))
        assertNull("both in one visit", Repeats.before(logs, a, Piss, now))
        assertNull(Repeats.before(logs, b, Shit, now))
        assertNull("taken back", Repeats.before(logs.map { it.copy(deleted = true) }, a, Shit, now))
        assertNull("refused", Repeats.before(logs.map { it.copy(rejected = true) }, a, Shit, now))
    }

    @Test fun `a dog may piss on every tree, but shits once`() {
        val walk = listOf(log(jc, Piss, 2.0), log(jc, Piss, 1.0), log(jc, Shit, 1.0, "first"), log(jc, Shit, 0.0, "second"))
        assertNull(Repeats.before(walk, jc, Piss, now))
        assertEquals("first" to "b", Repeats.before(walk.take(3), jc, Shit, now)!!.log.let { it.id to it.byId })
        assertEquals(mapOf("second" to Mark(2, 1)), Repeats.marks(walk, listOf(jc)))
    }

    @Test fun `counts on while they keep following each other`() {
        val logs = listOf(
            log(a, Piss, 60.0, "old"), log(a, Piss, 12.0, "1"), log(a, Piss, 8.0, "2"), log(a, Piss, 4.0, "3"),
            log(a, Piss, 6.0, "gone").copy(deleted = true), log(a, Shit, 4.0, "other"), log(b, Piss, 4.0, "friend"),
        )
        assertEquals(mapOf("2" to Mark(2, 4), "3" to Mark(3, 8)), Repeats.marks(logs.shuffled(), listOf(a, b)))
        assertEquals("someone unknown", emptyMap<String, Mark>(), Repeats.marks(logs, listOf(b)))
    }
}
