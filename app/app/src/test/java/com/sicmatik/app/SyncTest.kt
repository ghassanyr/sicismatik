package com.sicmatik.app

import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.data.Api
import com.sicmatik.app.data.LocalDb
import com.sicmatik.app.data.Repository
import com.sicmatik.app.domain.LogType
import java.io.File
import java.net.Socket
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
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Two phones against a real, throwaway server. Set PB_BIN to the pocketbase binary to run it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SyncTest {
    private val port = 18095
    private lateinit var dir: File
    private var server: Process? = null
    private val phones = mutableListOf<Phone>()

    private fun pocketbase(vararg args: String): Process {
        val root = File(System.getProperty("user.dir")!!).resolve("../../server").canonicalPath
        return ProcessBuilder(
            System.getenv("PB_BIN"), *args, "--dir=$dir", "--hooksDir=$root/pb_hooks",
            "--migrationsDir=$root/pb_migrations", "--automigrate=false",
        ).redirectErrorStream(true).redirectOutput(File(dir.path + ".log")).start()
    }

    private fun startServer() {
        server = pocketbase("serve", "--http=127.0.0.1:$port")
        repeat(100) { if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return; Thread.sleep(50) }
        error("server did not start: " + File(dir.path + ".log").readText())
    }

    private fun stopServer() = server?.run { destroy(); waitFor() }

    inner class Phone(var clock: () -> Long = System::currentTimeMillis) {
        var token: String? = null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val api = Api("http://127.0.0.1:$port", "test-key-123", Api.baseClient().build(), { token }, { token = it })
        val db = LocalDb(ApplicationProvider.getApplicationContext(), "phone${phones.size}.db")
        val repo = Repository(db, api, scope, now = { clock() }).also { phones += this }
        val visible get() = repo.logs.value.values.filter { !it.deleted }
        fun goLive(): Job = scope.launch { repo.stayLive() }
    }

    private fun check(block: suspend () -> Unit) = runBlocking { withTimeout(20_000) { block() } }

    @Before fun setUp() {
        assumeTrue("PB_BIN is not set", System.getenv("PB_BIN") != null)
        dir = File.createTempFile("sicmatik", "pb").apply { delete(); mkdirs() }
        pocketbase("migrate", "up").waitFor()
        pocketbase("group-key", "test-key-123").waitFor()
        startServer()
    }

    @After fun tearDown() {
        phones.forEach { it.scope.cancel(); it.db.close() }
        stopServer()
        if (::dir.isInitialized) { dir.deleteRecursively(); File(dir.path + ".log").delete() }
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
        stopServer()
        val entry = a.repo.add(LogType.Piss, me.id)
        a.repo.change(entry.id) { it.copy(rating = 4) }
        assertFalse(a.repo.sync())

        val db = LocalDb(ApplicationProvider.getApplicationContext(), "phone0.db")
        val reopened = Repository(db, a.api, a.scope)
        reopened.awaitReady()
        assertEquals(me.id, reopened.me.value)
        assertEquals(4, reopened.logs.value.getValue(entry.id).rating)

        startServer()
        assertTrue(reopened.sync()); assertTrue(reopened.sync())
        assertEquals(0, reopened.logs.value.getValue(entry.id).rev)
        val b = Phone(); assertTrue(b.repo.sync())
        assertEquals(listOf(4), b.visible.map { it.rating })
    }

    @Test fun `an answer that got lost does not make a duplicate`() = check {
        val a = Phone(); a.repo.sync()
        val me = a.repo.players.value.first()
        stopServer()
        val entry = a.repo.add(LogType.Shit, me.id)
        startServer()
        a.api.createLog(entry) // arrives, but the phone never hears about it
        assertTrue(a.repo.sync())
        val saved = a.repo.logs.value.getValue(entry.id)
        assertTrue(saved.onServer); assertEquals(0, saved.rev)
    }

    @Test fun `a log the server refuses is marked, not lost, and does not block others`() = check {
        val a = Phone(); a.repo.sync()
        val me = a.repo.players.value.first()
        stopServer()
        a.clock = { System.currentTimeMillis() - 60 * 3600_000L }
        val old = a.repo.add(LogType.Shit, me.id)
        a.clock = System::currentTimeMillis
        val fresh = a.repo.add(LogType.Piss, me.id)
        startServer()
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

    @Test fun `the live connection comes back after the server was away`() = check {
        val a = Phone(); val b = Phone()
        a.repo.sync()
        a.goLive(); a.repo.live.first { it }
        stopServer()
        a.repo.live.first { !it }
        startServer()
        b.repo.sync()
        b.repo.add(LogType.Piss, b.repo.players.value.first().id)
        a.repo.networkAvailable()
        a.repo.logs.first { it.size == 1 }
    }
}
