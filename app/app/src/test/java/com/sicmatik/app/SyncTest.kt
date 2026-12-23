package com.sicmatik.app

import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.data.Api
import com.sicmatik.app.data.LocalDb
import com.sicmatik.app.data.Poke
import com.sicmatik.app.data.PushPrefs
import com.sicmatik.app.data.Repository
import com.sicmatik.app.domain.LogType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Two phones against a real, throwaway server. Set PB_BIN to the pocketbase binary to run it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SyncTest {
    private val server = TestServer(18095)
    private val phones = mutableListOf<Phone>()

    inner class Phone(var clock: () -> Long = System::currentTimeMillis) {
        var token: String? = null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val api = Api(server.url, TestServer.KEY, Api.baseClient().build(), { token }, { token = it })
        val db = LocalDb(ApplicationProvider.getApplicationContext(), "phone${phones.size}.db")
        val repo = Repository(db, api, scope, now = { clock() }).also { phones += this }
        val visible get() = repo.logs.value.values.filter { !it.deleted }
        fun goLive(): Job = scope.launch { repo.stayLive() }
    }

    private fun check(block: suspend () -> Unit) = runBlocking { withTimeout(20_000) { block() } }

    @Before fun setUp() = server.create()

    @After fun tearDown() {
        phones.forEach { it.scope.cancel(); it.db.close() }
        server.destroy()
    }

    @Test fun `a log shows up live on the other phone, and so does deleting it`() = check {
        val a = Phone(); val b = Phone()
        assertTrue(a.repo.sync())
        val (me, _, _, jc) = a.repo.players.value
        a.repo.choosePlayer(me.id)
        b.goLive()
        b.repo.live.first { it }
        val entry = a.repo.add(LogType.Shit, jc.id)
        assertEquals("visible at once on your own phone", 1, a.visible.size)
        val seen = b.repo.logs.first { entry.id in it }.getValue(entry.id)
        assertEquals(jc.id, seen.playerId)
        assertEquals(me.id, seen.byId)
        a.repo.change(entry.id) { it.copy(deleted = true) }
        b.repo.logs.first { it.getValue(entry.id).deleted }
        a.repo.change(entry.id) { it.copy(deleted = false, note = "geri aldım") }
        b.repo.logs.first { it.getValue(entry.id).note == "geri aldım" }
    }

    @Test fun `logs made offline survive a restart and arrive exactly once`() = check {
        val a = Phone(); a.repo.sync()
        val me = a.repo.players.value.first()
        a.repo.choosePlayer(me.id)
        server.stop()
        val entry = a.repo.add(LogType.Piss, me.id)
        a.repo.change(entry.id) { it.copy(rating = 4) }
        assertFalse(a.repo.sync())

        val db = LocalDb(ApplicationProvider.getApplicationContext(), "phone0.db")
        val reopened = Repository(db, a.api, a.scope)
        reopened.awaitReady()
        assertEquals(me.id, reopened.me.value)
        assertEquals(4, reopened.logs.value.getValue(entry.id).rating)

        server.start()
        assertTrue(reopened.sync()); assertTrue(reopened.sync())
        assertEquals(0, reopened.logs.value.getValue(entry.id).rev)
        val b = Phone(); assertTrue(b.repo.sync())
        assertEquals(listOf(4), b.visible.map { it.rating })
    }

    @Test fun `an answer that got lost does not make a duplicate`() = check {
        val a = Phone(); a.repo.sync()
        val me = a.repo.players.value.first()
        server.stop()
        val entry = a.repo.add(LogType.Shit, me.id)
        server.start()
        a.api.createLog(entry) // arrives, but the phone never hears about it
        assertTrue(a.repo.sync())
        val saved = a.repo.logs.value.getValue(entry.id)
        assertTrue(saved.onServer); assertEquals(0, saved.rev)
    }

    @Test fun `a log the server refuses is marked, not lost, and does not block others`() = check {
        val a = Phone(); a.repo.sync()
        val me = a.repo.players.value.first()
        server.stop()
        a.clock = { System.currentTimeMillis() - 60 * 3600_000L }
        val old = a.repo.add(LogType.Shit, me.id)
        a.clock = System::currentTimeMillis
        val fresh = a.repo.add(LogType.Piss, me.id)
        server.start()
        assertTrue(a.repo.sync())
        assertTrue(a.repo.logs.value.getValue(old.id).rejected)
        assertTrue(a.repo.logs.value.getValue(fresh.id).onServer)
    }

    @Test fun `reactions, names and photos reach the other phone`() = check {
        val a = Phone(); val b = Phone()
        a.repo.sync(); b.repo.sync()
        val (one, two) = a.repo.players.value
        a.repo.choosePlayer(one.id); b.repo.choosePlayer(two.id)
        a.goLive(); a.repo.live.first { it }
        val entry = a.repo.add(LogType.Shit, one.id)
        a.repo.logs.first { it.getValue(entry.id).onServer }
        b.repo.sync()
        b.repo.react(entry.id, "👏"); b.repo.react(entry.id, "🔥")
        a.repo.reactions.first { r -> r.values.singleOrNull()?.emoji == "🔥" }
        b.repo.react(entry.id, null)
        a.repo.reactions.first { r -> r.values.single().deleted }

        val jpeg = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
        b.repo.updatePlayer(one.id, "Işıl", jpeg)
        val changed = a.repo.players.first { it.first().name == "Işıl" }.first()
        assertTrue(a.repo.photo(changed.id, changed.photo).contentEquals(jpeg))
    }

    @Test fun `a reaction waits for its log instead of getting lost`() = check {
        val a = Phone(); val b = Phone()
        a.repo.sync(); b.repo.sync()
        val (one, two) = a.repo.players.value
        a.repo.choosePlayer(one.id); b.repo.choosePlayer(two.id)
        server.stop()
        val entry = a.repo.add(LogType.Shit, one.id)
        server.start()
        b.repo.react(entry.id, "🔥") // b's server has never heard of this log
        assertTrue(b.repo.sync())
        assertTrue(b.repo.reactions.value.values.single().rev > 0)
        assertTrue(a.repo.sync())
        assertTrue(b.repo.sync()); assertTrue(b.repo.sync())
        assertTrue(a.repo.sync())
        assertEquals("🔥", a.repo.reactions.value.values.single().emoji)
    }

    @Test fun `a phone registers for push once it knows whose it is, and again when something changes`() = check {
        val a = Phone(); a.repo.sync()
        a.repo.setPushToken("phone-a")
        assertTrue(a.repo.sync())
        assertEquals("nobody chosen yet", emptyList<String>(), server.devices())
        a.repo.choosePlayer(a.repo.players.value.first().id); a.repo.sync()
        assertEquals(listOf("phone-a 111111"), server.devices())
        server.stop()
        a.repo.setPushPrefs(PushPrefs(logs = false)); assertFalse(a.repo.sync())
        server.start()
        assertTrue(a.repo.sync())
        assertEquals("caught up after being offline", listOf("phone-a 011111"), server.devices())
    }

    @Test fun `switches saved by an older version are kept, and the new ones are on`() {
        assertEquals(PushPrefs(overtakes = false), PushPrefs.parse("1,0,1"))
        assertEquals(PushPrefs(logs = false, dog = false), PushPrefs.parse(PushPrefs(logs = false, dog = false).toString()))
    }

    @Test fun `poking a friend who has no phone yet says so`() = check {
        val a = Phone(); a.repo.sync()
        val (me, friend) = a.repo.players.value
        a.repo.choosePlayer(me.id)
        assertEquals(Poke.Unreachable, a.repo.poke(friend.id))
    }

    @Test fun `the live connection comes back after the server was away`() = check {
        val a = Phone(); val b = Phone()
        a.repo.sync()
        a.goLive(); a.repo.live.first { it }
        server.stop()
        a.repo.live.first { !it }
        server.start()
        b.repo.sync()
        b.repo.add(LogType.Piss, b.repo.players.value.first().id)
        a.repo.networkAvailable()
        a.repo.logs.first { it.size == 1 }
    }
}
