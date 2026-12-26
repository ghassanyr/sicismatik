package com.sicmatik.app

import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.data.Api
import com.sicmatik.app.data.ApiException
import com.sicmatik.app.data.LocalDb
import com.sicmatik.app.data.Poke
import com.sicmatik.app.data.PushPrefs
import com.sicmatik.app.data.Repository
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.profile.ReportReason
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Phones against a real, throwaway server. Set PB_BIN to the pocketbase binary to run it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SyncTest {
    private val server = TestServer(18095)
    private val phones = mutableListOf<Phone>()

    inner class Phone(var clock: () -> Long = System::currentTimeMillis) {
        var token: String? = null
        var wiped = 0
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val api = Api(server.url, Api.client(), { token }, { token = it })
        val db = LocalDb(ApplicationProvider.getApplicationContext(), "phone${phones.size}.db")
        val repo = Repository(db, api, scope, onWipe = { wiped++ }, now = { clock() }).also { phones += this }
        val crew get() = repo.crew.value!!
        val me get() = crew.me
        val names get() = crew.members.map { it.name }
        val visible get() = repo.logs.value.values.filter { !it.deleted }
        fun goLive(): Job = scope.launch { repo.stayLive() }
        suspend fun signIn(name: String) = also { repo.signIn(server.idToken(name), name, agreed = true) }
        suspend fun join(host: Phone) = also { repo.join(host.crew.group.inviteCode) }

        /** The app is closed and opened again. */
        suspend fun reopened() = Repository(LocalDb(ApplicationProvider.getApplicationContext(), db.databaseName), api, scope).also { it.awaitReady() }
    }

    private suspend fun alone(name: String) = Phone().signIn(name)

    /** Two people in one group. */
    private suspend fun friends(): Pair<Phone, Phone> {
        val a = alone("Ayça")
        val b = alone("Mert").join(a)
        assertTrue(a.repo.sync())
        return a to b
    }

    private fun check(block: suspend () -> Unit) = runBlocking { withTimeout(30_000) { block() } }

    private suspend fun fails(block: suspend () -> Unit): IOException {
        try { block() } catch (e: IOException) { return e }
        throw AssertionError("should have failed")
    }

    @Before fun setUp() = server.create()

    @After fun tearDown() {
        runBlocking { phones.forEach { it.scope.coroutineContext.job.cancelAndJoin(); it.db.close() } }
        server.destroy()
    }

    @Test fun `a log shows up live on the other phone, and so does deleting it`() = check {
        val (a, b) = friends()
        a.repo.addPet("Jc", null, walks = true)
        b.goLive()
        b.repo.live.first { it }
        val jc = b.repo.crew.first { it!!.pets.isNotEmpty() }!!.pets.single()
        assertTrue(jc.walks)
        val entry = a.repo.add(LogType.Shit, jc.id)
        assertEquals("visible at once on your own phone", 1, a.visible.size)
        val seen = b.repo.logs.first { entry.id in it }.getValue(entry.id)
        assertEquals(jc.id, seen.playerId)
        assertEquals(a.me, seen.byId)
        a.repo.change(entry.id) { it.copy(deleted = true) }
        b.repo.logs.first { it.getValue(entry.id).deleted }
        a.repo.change(entry.id) { it.copy(deleted = false, note = "geri aldım") }
        b.repo.logs.first { it.getValue(entry.id).note == "geri aldım" }
    }

    @Test fun `logs made offline survive a restart and arrive exactly once`() = check {
        val (a, b) = friends()
        server.stop()
        val entry = a.repo.add(LogType.Piss, a.me)
        a.repo.change(entry.id) { it.copy(rating = 4) }
        assertFalse(a.repo.sync())

        val reopened = a.reopened()
        assertEquals("who you are, and with whom", a.crew, reopened.crew.value)
        assertTrue(reopened.signedIn.value)
        assertEquals(4, reopened.logs.value.getValue(entry.id).rating)

        server.start()
        assertTrue(reopened.sync()); assertTrue(reopened.sync())
        assertEquals(0, reopened.logs.value.getValue(entry.id).rev)
        assertTrue(b.repo.sync())
        assertEquals(listOf(4), b.visible.map { it.rating })
    }

    @Test fun `an answer that got lost does not make a duplicate`() = check {
        val a = alone("Ayça")
        server.stop()
        val entry = a.repo.add(LogType.Shit, a.me)
        server.start()
        a.api.createLog(entry) // arrives, but the phone never hears about it
        assertTrue(a.repo.sync())
        val saved = a.repo.logs.value.getValue(entry.id)
        assertTrue(saved.onServer); assertEquals(0, saved.rev)
    }

    @Test fun `a log the server refuses is marked, not lost, and does not block others`() = check {
        val a = alone("Ayça")
        server.stop()
        a.clock = { System.currentTimeMillis() - 60 * 3600_000L }
        val old = a.repo.add(LogType.Shit, a.me)
        a.clock = System::currentTimeMillis
        val fresh = a.repo.add(LogType.Piss, a.me)
        server.start()
        assertTrue(a.repo.sync())
        assertTrue(a.repo.logs.value.getValue(old.id).rejected)
        assertTrue(a.repo.logs.value.getValue(fresh.id).onServer)
    }

    @Test fun `reactions, names, photos and the group's settings reach the other phone`() = check {
        val (a, b) = friends()
        a.goLive(); a.repo.live.first { it }
        val entry = a.repo.add(LogType.Shit, a.me)
        a.repo.logs.first { it.getValue(entry.id).onServer }
        b.repo.sync()
        b.repo.react(entry.id, "👏"); b.repo.react(entry.id, "🔥")
        a.repo.reactions.first { r -> r.values.singleOrNull()?.emoji == "🔥" }
        b.repo.react(entry.id, null)
        a.repo.reactions.first { r -> r.values.single().deleted }

        val jpeg = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
        b.repo.updatePlayer(b.crew.self, "Işıl", jpeg, walks = false)
        val changed = a.repo.crew.first { it!!.find(b.me)!!.name == "Işıl" }!!.find(b.me)!!
        assertTrue(a.repo.photo(changed.id, changed.photo).contentEquals(jpeg))
        val stranger = alone("Yabancı")
        assertEquals("photos are only for the group", 404, (fails { stranger.repo.photo(changed.id, changed.photo) } as ApiException).status)

        b.repo.updateGroup("Bizim ev", "America/New_York")
        val group = a.repo.crew.first { it!!.group.name == "Bizim ev" }!!.group
        assertEquals("America/New_York", group.zone.id)
        a.repo.sync() // nothing half written: the next start has it too
        assertEquals(group, a.reopened().crew.value!!.group)
    }

    @Test fun `a reaction waits for its log instead of getting lost`() = check {
        val (a, b) = friends()
        server.stop()
        val entry = a.repo.add(LogType.Shit, a.me)
        server.start()
        b.repo.react(entry.id, "🔥") // b's server has never heard of this log
        assertTrue(b.repo.sync())
        assertTrue(b.repo.reactions.value.values.single().rev > 0)
        assertTrue(a.repo.sync())
        assertTrue(b.repo.sync()); assertTrue(b.repo.sync())
        assertTrue(a.repo.sync())
        assertEquals("🔥", a.repo.reactions.value.values.single().emoji)
    }

    @Test fun `a phone registers for push once someone signed in, and again when something changes`() = check {
        val a = Phone()
        a.repo.setPushToken("phone-a")
        assertTrue(a.repo.sync())
        assertEquals("nobody signed in yet", emptyList<String>(), server.devices())
        a.signIn("Ayça")
        assertEquals(listOf("phone-a 111111"), server.devices())
        server.stop()
        a.repo.setPushPrefs(PushPrefs(logs = false)); assertFalse(a.repo.sync())
        server.start()
        assertTrue(a.repo.sync())
        assertEquals("caught up after being offline", listOf("phone-a 011111"), server.devices())
    }

    @Test fun `switches saved by an older version are kept, and the new ones are on`() {
        assertEquals(PushPrefs(overtakes = false), PushPrefs.parse("1,0,1"))
        assertEquals(PushPrefs(logs = false, pets = false), PushPrefs.parse(PushPrefs(logs = false, pets = false).toString()))
    }

    @Test fun `poking a friend who has no phone yet says so`() = check {
        val (a, b) = friends()
        assertEquals(Poke.Unreachable, a.repo.poke(b.me))
    }

    @Test fun `the live connection comes back after the server was away`() = check {
        val (a, b) = friends()
        a.goLive(); a.repo.live.first { it }
        server.stop()
        a.repo.live.first { !it }
        server.start()
        b.repo.add(LogType.Piss, b.me)
        a.repo.networkAvailable()
        a.repo.logs.first { it.size == 1 }
    }

    // --- groups --------------------------------------------------------------------

    @Test fun `strangers see nothing of each other until one joins with a code, and then live`() = check {
        val a = alone("Ayça"); val b = alone("Mert")
        assertEquals("a wrong code", "code_unknown", (fails { b.repo.join("NOPE2345") } as ApiException).codeFor("group"))
        val before = b.repo.add(LogType.Piss, b.me)
        a.repo.add(LogType.Shit, a.me)
        assertTrue(a.repo.sync()); assertTrue(b.repo.sync())
        assertEquals(listOf(1, 1, 1, 1), listOf(a.crew.players.size, a.visible.size, b.crew.players.size, b.visible.size))

        a.goLive(); b.goLive(); a.repo.live.first { it }; b.repo.live.first { it }
        val typed = a.crew.group.inviteCode.lowercase().chunked(4).joinToString(" ")
        b.repo.join(typed)
        assertEquals(listOf("Ayça", "Mert"), b.names)
        assertEquals("a's log came along", 2, b.visible.size)
        a.repo.crew.first { it!!.members.size == 2 }
        assertEquals("what b did before is b's own business", 1, a.visible.size)
        assertEquals(listOf(before.id), b.crew.mine(b.visible).map { it.id })
        assertNull("not part of this group's scores", b.crew.find(before.playerId))

        // The connection from before the move hears the new group.
        val entry = a.repo.add(LogType.Piss, a.me)
        b.repo.logs.first { entry.id in it }
        val back = b.repo.add(LogType.Shit, b.me)
        a.repo.logs.first { back.id in it }
    }

    @Test fun `leaving takes your own logs along and nobody else's, and the others keep your results`() = check {
        val (a, b) = friends()
        val hers = a.repo.add(LogType.Shit, a.me)
        val his = b.repo.add(LogType.Shit, b.me)
        assertTrue(a.repo.sync()); assertTrue(b.repo.sync())
        b.repo.react(hers.id, "🔥"); b.repo.sync()
        val oldSeat = b.me
        b.repo.leave()
        assertEquals(listOf("Mert"), b.names)
        assertTrue(b.me != oldSeat)
        assertEquals("only his own", listOf(his.id), b.visible.map { it.id })
        assertEquals(emptyList<Any>(), b.repo.reactions.value.values.toList())
        val reopened = b.reopened()
        assertEquals("and that is what the phone remembers", setOf(his.id), reopened.logs.value.keys)
        assertEquals(b.crew, reopened.crew.value)

        assertTrue(a.repo.sync())
        val former = a.crew.find(oldSeat)!!
        assertTrue(former.hasLeft)
        assertEquals(listOf("Ayça"), a.names)
        assertEquals(2, a.visible.size)

        b.join(a)
        assertEquals("the same seat as before", oldSeat, b.me)
        assertEquals("everything again, also from before", 2, b.visible.size)
        assertEquals("🔥", b.repo.reactions.value.values.single().emoji)
    }

    @Test fun `someone who was removed is told by the live connection, and keeps their own logs`() = check {
        val (a, b) = friends()
        a.repo.addPet("Jc", null, walks = false)
        b.repo.add(LogType.Piss, b.me); b.repo.sync()
        b.goLive(); b.repo.live.first { it }
        val code = a.crew.group.inviteCode
        a.repo.remove(b.me)
        assertEquals(listOf("Ayça", "Jc"), a.names)
        assertTrue("the old code is worthless", a.crew.group.inviteCode != code)
        b.repo.crew.first { it!!.members.size == 1 }
        b.repo.logs.first { it.size == 1 }
        val new = b.repo.add(LogType.Shit, b.me)
        b.repo.logs.first { it.getValue(new.id).onServer }
        a.repo.sync()
        assertEquals("nothing newer reaches the old group", 1, a.visible.size)
    }

    @Test fun `what you log offline while being removed counts in the right group`() = check {
        val (a, b) = friends()
        val c = alone("Işıl").join(a)
        b.repo.add(LogType.Piss, b.me); b.repo.sync() // b has played here, c hasn't
        val (oldB, oldC) = b.me to c.me
        val (tokenB, tokenC) = b.token to c.token
        b.token = null; c.token = null // stands in for having no signal
        b.repo.sync(); c.repo.sync()
        assertFalse(b.repo.signedIn.value)
        b.clock = { System.currentTimeMillis() - 60_000 }
        val before = b.repo.add(LogType.Shit, oldB)
        a.repo.sync()
        a.repo.remove(oldB); a.repo.remove(oldC)
        b.clock = { System.currentTimeMillis() + 5_000 }
        val after = b.repo.add(LogType.Piss, oldB)
        val only = c.repo.add(LogType.Shit, oldC)
        b.token = tokenB; c.token = tokenC
        b.signIn("Mert"); c.signIn("Işıl")
        assertEquals(listOf(oldB, b.me), listOf(before, after).map { b.repo.logs.value.getValue(it.id).playerId })
        assertEquals("the empty seat is gone, the log isn't", c.me, c.repo.logs.value.getValue(only.id).playerId)
        assertTrue((b.visible + c.visible).all { it.onServer && !it.rejected })
        a.repo.sync()
        assertEquals("the old group got what was from before", 2, a.visible.size)
    }

    // --- signing in and out ----------------------------------------------------------

    @Test fun `an expired sign-in keeps everything until the same person is back`() = check {
        val (a, _) = friends()
        a.repo.add(LogType.Piss, a.me); a.repo.sync()
        a.token = "expired"
        val entry = a.repo.add(LogType.Shit, a.me)
        assertTrue("nothing to retry until someone signs in", a.repo.sync())
        assertFalse(a.repo.signedIn.value)
        val kept = a.repo.logs.value.getValue(entry.id)
        assertEquals("not refused, still waiting", listOf(false, false, true), listOf(kept.rejected, kept.onServer, kept.rev > 0))
        assertEquals(2, a.crew.members.size)
        assertFalse(a.reopened().signedIn.value)
        a.signIn("Ayça")
        assertTrue(a.repo.logs.value.getValue(entry.id).onServer)
        assertEquals("nothing was thrown away", listOf(2, 1), listOf(a.visible.size, a.wiped)) // the one from the very first time
    }

    @Test fun `another account starts with an empty phone`() = check {
        val (a, b) = friends()
        a.repo.setPushToken("phone-a"); a.repo.setWidgetFor("x"); a.repo.setPushPrefs(PushPrefs(pokes = false))
        a.repo.add(LogType.Shit, a.me); a.repo.sync()
        a.token = "expired"
        a.repo.sync()
        a.repo.add(LogType.Piss, a.me)
        a.signIn("Yabancı")
        assertEquals(listOf("Yabancı"), a.names)
        assertEquals(0, a.repo.logs.value.size)
        assertEquals(listOf(null, PushPrefs()), listOf(a.repo.widgetFor.value, a.repo.pushPrefs.value))
        assertEquals("the phone now belongs to the new account", listOf("phone-a 111111"), server.devices())
        assertEquals(0, a.reopened().logs.value.size)
        b.repo.sync()
        assertEquals("and the old one still has its place", listOf("Ayça", "Mert"), b.names)
    }

    @Test fun `signing out needs everything to be sent, and then leaves nothing behind`() = check {
        val (a, b) = friends()
        a.repo.setPushToken("phone-a"); a.repo.sync()
        a.goLive(); a.repo.live.first { it }
        server.stop()
        a.repo.add(LogType.Shit, a.me)
        fails { a.repo.signOut() }
        assertTrue(a.repo.signedIn.value); assertEquals(1, a.visible.size)
        server.start()
        a.repo.signOut()
        assertEquals(listOf(false, null, null, 0), listOf(a.repo.signedIn.value, a.repo.crew.value, a.token, a.repo.logs.value.size))
        assertEquals("no more messages for this phone", emptyList<String>(), server.devices())
        a.repo.live.first { !it }
        b.repo.add(LogType.Piss, b.me); assertTrue(b.repo.sync())
        assertEquals("nothing trickles in any more", 0, a.repo.logs.value.size)
        assertEquals("but it was sent", 2, b.visible.size)
        val reopened = a.reopened()
        assertEquals(listOf(null, 0), listOf(reopened.crew.value, reopened.logs.value.size))
        a.signIn("Ayça")
        assertEquals(2, a.visible.size)
        assertEquals(listOf("phone-a 111111"), server.devices())
    }

    @Test fun `a phone with version 1 starts over`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        context.openOrCreateDatabase("old.db", 0, null).use { old ->
            old.execSQL("CREATE TABLE logs (id TEXT PRIMARY KEY)"); old.execSQL("CREATE TABLE reactions (id TEXT PRIMARY KEY)")
            old.execSQL("CREATE TABLE players (id TEXT PRIMARY KEY, dog INTEGER)"); old.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)")
            old.execSQL("INSERT INTO kv VALUES ('me', 'someone')")
            old.version = 1
        }
        LocalDb(context, "old.db").use {
            assertNull(it["me"])
            it.savePlayers(listOf(Player("p", "Jc", isPet = true, color = 1, photo = "", position = 1, group = "g", leftAt = 5, walks = true)))
            assertEquals(5L, it.players().single().leftAt)
        }
    }

    @Test fun `updating from version 2, 3 or 4 keeps what wasn't sent yet`() = listOf(2, 3, 4).forEach { version ->
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        context.openOrCreateDatabase("v$version.db", 0, null).use { old ->
            old.execSQL("CREATE TABLE logs (id TEXT PRIMARY KEY, player TEXT NOT NULL, by TEXT NOT NULL, type TEXT NOT NULL, at INTEGER NOT NULL, deleted INTEGER NOT NULL, rating INTEGER NOT NULL, size TEXT NOT NULL, duration INTEGER NOT NULL, note TEXT NOT NULL, rev INTEGER NOT NULL, on_server INTEGER NOT NULL, updated TEXT NOT NULL, rejected INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)")
            old.execSQL("CREATE TABLE reactions (id TEXT PRIMARY KEY, log TEXT NOT NULL, player TEXT NOT NULL, emoji TEXT NOT NULL, deleted INTEGER NOT NULL, rev INTEGER NOT NULL, on_server INTEGER NOT NULL, updated TEXT NOT NULL)")
            old.execSQL("INSERT INTO logs VALUES ('x', 'p', 'p', 'shit', 5, 0, 4, '', 0, 'mine', 1, 0, '', 0)")
            old.execSQL("INSERT INTO reactions VALUES ('r', 'x', 'p', '🔥', 0, 1, 0, '')")
            if (version >= 3) old.execSQL("ALTER TABLE logs ADD COLUMN doubted INTEGER NOT NULL DEFAULT 0")
            if (version >= 4) {
                old.execSQL("ALTER TABLE logs ADD COLUMN place TEXT NOT NULL DEFAULT ''")
                old.execSQL("ALTER TABLE reactions ADD COLUMN stars INTEGER NOT NULL DEFAULT 0")
            }
            old.execSQL("INSERT INTO kv VALUES ('me', 'p')")
            old.version = version
        }
        LocalDb(context, "v$version.db").use {
            val log = it.logs().single()
            assertEquals(listOf("x", "mine", 1, false), listOf(log.id, log.note, log.rev, log.doubted))
            assertEquals("p", it["me"])
            assertEquals(listOf("🔥", 0, 1), it.reactions().single().let { r -> listOf(r.emoji, r.stars, r.rev) })
            assertNull(log.pin)
            val changed = log.copy(doubted = true, place = "Ofis", pin = Pin(41.02, -0.00001))
            it.saveLogs(listOf(changed))
            assertEquals(changed, it.logs().single())
            it.saveLogs(listOf(changed.copy(pin = null)))
            assertNull(it.logs().single().pin)
            it.saveReactions(listOf(it.reactions().single().copy(stars = 3)))
            assertEquals(3, it.reactions().single().stars)
        }
    }

    @Test fun `what nobody believes gets no points, on every phone`() = check {
        val (a, b) = friends()
        val c = alone("Işıl").join(a)
        a.goLive(); a.repo.live.first { it }
        val entry = a.repo.add(LogType.Shit, a.me)
        a.repo.logs.first { it.getValue(entry.id).onServer }
        for (friend in listOf(b, c)) {
            friend.repo.sync()
            assertTrue(friend.crew.canDoubt(friend.repo.logs.value.getValue(entry.id), System.currentTimeMillis()))
            assertFalse(a.repo.logs.value.getValue(entry.id).doubted)
            friend.repo.react(entry.id, Crew.DOUBT)
            friend.repo.reactions.first { r -> r.values.any { it.playerId == friend.me && it.onServer } }
        }
        a.repo.logs.first { it.getValue(entry.id).doubted }
        a.repo.change(entry.id) { it.copy(note = "Yemin ederim") }
        a.repo.logs.first { it.getValue(entry.id).rev == 0 }
        assertTrue("a note doesn't change that", a.repo.logs.value.getValue(entry.id).doubted)
        c.repo.sync()
        assertFalse(c.repo.logs.value.getValue(entry.id).counts)
        assertTrue("after a restart too", a.reopened().logs.value.getValue(entry.id).doubted)

        c.repo.react(entry.id, null)
        a.repo.logs.first { it.getValue(entry.id).counts }
    }

    @Test fun `where it happened, and what a friend gives it`() = check {
        val (a, b) = friends()
        a.goLive(); a.repo.live.first { it }
        val entry = a.repo.add(LogType.Shit, a.me)
        a.repo.change(entry.id) { it.copy(place = "Ofis, 3. kat") }
        a.repo.logs.first { it.getValue(entry.id).run { onServer && rev == 0 } }
        b.repo.sync()
        assertEquals("Ofis, 3. kat", b.repo.logs.value.getValue(entry.id).place)

        val pin = Pin(40.99012, 29.02541)
        suspend fun pinned(to: Pin?) {
            a.repo.change(entry.id) { it.copy(pin = to) }
            a.repo.logs.first { it.getValue(entry.id).rev == 0 }
            b.repo.sync()
            assertEquals(listOf(to, to), listOf(a, b).map { it.repo.logs.value.getValue(entry.id).pin })
        }
        pinned(pin); pinned(null); pinned(pin)
        assertEquals("after a restart too", pin, b.reopened().logs.value.getValue(entry.id).pin)

        suspend fun arrives(emoji: String, stars: Int, gone: Boolean = false) =
            a.repo.reactions.first { r -> r.values.singleOrNull()?.let { it.deleted == gone && (gone || it.emoji == emoji && it.stars == stars) } == true }
        b.repo.rate(entry.id, 4); arrives("", 4)
        b.repo.react(entry.id, "🔥"); arrives("🔥", 4)
        b.repo.react(entry.id, null); arrives("", 4)
        b.repo.react(entry.id, "👑"); b.repo.rate(entry.id, 0); arrives("👑", 0)
        b.repo.react(entry.id, null); arrives("", 0, gone = true)
        b.repo.rate(entry.id, 2); arrives("", 2)
        assertEquals("after a restart too", 2, a.reopened().reactions.value.values.single().stars)
    }

    // --- strangers -----------------------------------------------------------------

    @Test fun `someone new has to agree first, and until then nothing is kept`() = check {
        val a = Phone()
        val e = fails { a.repo.signIn(server.idToken("Yeni"), "Yeni", agreed = false) } as ApiException
        assertTrue(e.needsTerms)
        assertFalse(a.repo.signedIn.value)
        assertNull(a.token)
        assertEquals("0", server.sql("select count(*) from users"))
        a.signIn("Yeni")
        assertTrue(a.repo.agreed.value)
        // The next time, on another phone, nobody asks again.
        Phone().also { it.repo.signIn(server.idToken("Yeni"), "Yeni", agreed = false) }.let { assertEquals(a.me, it.me) }
    }

    @Test fun `when the terms change, logs wait on the phone until you agree`() = check {
        val (a, b) = friends()
        assertEquals("", server.sql("update users set terms_version = 0 where id = '${a.crew.self.user}'"))
        val entry = a.repo.add(LogType.Shit, a.me)
        assertTrue(a.repo.sync())
        assertFalse(a.repo.agreed.value)
        a.repo.logs.value.getValue(entry.id).let { assertTrue(it.rev > 0); assertFalse(it.rejected); assertFalse(it.onServer) }
        assertFalse("also after a restart", a.reopened().agreed.value)
        assertEquals("and you still see your friends", listOf("Ayça", "Mert"), a.names)

        a.repo.agree()
        assertTrue(a.repo.agreed.value)
        assertEquals(0, a.repo.logs.value.getValue(entry.id).rev)
        assertTrue(b.repo.sync())
        assertEquals(1, b.visible.size)
    }

    @Test fun `blocking hides what they write and show, but not what they score`() = check {
        val (a, b) = friends()
        val rude = b.repo.add(LogType.Shit, b.me)
        b.repo.change(rude.id) { it.copy(note = "kaba") }
        val mine = a.repo.add(LogType.Piss, a.me)
        assertTrue(a.repo.sync() && b.repo.sync())
        b.repo.react(mine.id, "💀")
        assertTrue(b.repo.sync() && a.repo.sync())
        fun seen(phone: Phone) = AppState.of(phone.crew, phone.repo.logs.value.values, phone.repo.reactions.value.values.groupBy { it.logId }, true, 0)
        assertEquals("kaba", seen(a).logs.first { it.id == rude.id }.note)

        a.repo.block(b.me, true)
        assertTrue(a.crew.isBlocked(a.crew.find(b.me)!!))
        seen(a).let { state ->
            assertEquals("", state.logs.first { it.id == rude.id }.note)
            assertEquals(emptyList<Any>(), state.reactions.getValue(mine.id))
            assertEquals(2, state.logs.size)
        }
        assertEquals("still there when the app opens again", a.crew, a.reopened().crew.value)
        assertEquals(Poke.Unreachable, b.repo.poke(a.me))
        assertTrue(b.repo.sync())
        assertTrue("they don't find out", b.crew.blocked.isEmpty())
        assertTrue(fails { a.repo.block(a.me, true) } is ApiException)

        a.repo.block(b.me, false)
        assertEquals("kaba", seen(a).logs.first { it.id == rude.id }.note)
    }

    @Test fun `a report arrives`() = check {
        val (a, b) = friends()
        val rude = b.repo.add(LogType.Shit, b.me)
        b.repo.change(rude.id) { it.copy(note = "kaba") }
        assertTrue(b.repo.sync() && a.repo.sync())
        a.repo.report(b.me, rude.id, ReportReason.Note.wire, "bak şuna")
        for (reason in ReportReason.entries - ReportReason.Note) a.repo.report(b.me, null, reason.wire, "")
        assertEquals("note|Mert|kaba|bak şuna", server.sql("select reason, name, note, text from reports where log = '${rude.id}'"))
        assertEquals("${ReportReason.entries.size}", server.sql("select count(*) from reports"))
    }

    @Test fun `deleting your account empties this phone, and your friends' phones forget you`() = check {
        val (a, b) = friends()
        a.repo.add(LogType.Shit, a.me)
        val kept = b.repo.add(LogType.Piss, b.me)
        assertTrue(a.repo.sync() && b.repo.sync() && a.repo.sync())
        b.repo.react(a.visible.first { it.playerId == a.me }.id, "🔥")
        a.repo.react(kept.id, "👑")
        assertTrue(a.repo.sync() && b.repo.sync())
        assertTrue(String(a.repo.myData()).contains("\"terms_version\": 1"))
        b.goLive()
        b.repo.live.first { it }

        server.stop()
        fails { a.repo.deleteAccount() }
        assertTrue("nothing happens without a connection", a.repo.signedIn.value && a.visible.size == 2)
        server.start()

        a.repo.deleteAccount()
        assertFalse(a.repo.signedIn.value)
        assertNull(a.repo.crew.value)
        assertTrue(a.repo.logs.value.isEmpty() && a.db.logs().isEmpty() && a.db.players().isEmpty())
        assertEquals(1, a.wiped - 1) // the first was signing in on an empty phone

        withTimeout(15_000) { b.repo.crew.first { it!!.everyone.size == 1 } }
        assertTrue(b.repo.sync())
        assertEquals(listOf(kept.id), b.repo.logs.value.keys.toList())
        assertTrue(b.repo.reactions.value.isEmpty())
        assertEquals(b.db.logs().map { it.id }, listOf(kept.id))
        assertTrue(b.db.reactions().isEmpty())
        assertEquals("1", server.sql("select count(*) from users"))
        assertTrue("starting over", (fails { a.repo.signIn(server.idToken("Ayça"), "Ayça", agreed = false) } as ApiException).needsTerms)
    }
}
