package com.sicmatik.app

import android.app.Notification
import android.app.NotificationManager
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.ActionCallback
import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.data.Api
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reminders
import com.sicmatik.app.push.Notifications
import com.sicmatik.app.widget.AddLog
import com.sicmatik.app.widget.CancelLog
import com.sicmatik.app.widget.ConfirmLog
import com.sicmatik.app.widget.SwitchPlayer
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real app, without a server. */
class OfflineApp : SicmatikApp() {
    override fun createApi(loadToken: () -> String?, saveToken: (String?) -> Unit) =
        Api("http://127.0.0.1:1", OkHttpClient(), loadToken, saveToken)
    override fun startPush() = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(application = OfflineApp::class, qualifiers = "tr-rTR-w393dp-h852dp-xhdpi")
class RemindersTest {
    private val app = ApplicationProvider.getApplicationContext<OfflineApp>()
    private val now = Instant.parse("2026-12-23T18:02:00Z").toEpochMilli() // 21:02 in Istanbul
    private val hour = 3_600_000L
    private val zone = ZoneId.of("Europe/Istanbul")
    private fun log(player: String, type: LogType, hoursAgo: Int) = LogEntry("$player$type$hoursAgo", player, player, type, now - hoursAgo * hour)

    @Before fun phoneZone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))

    private fun posted(tag: String): Notification? =
        app.getSystemService(NotificationManager::class.java).activeNotifications.find { it.tag == tag }?.notification
    private fun text(tag: String) = posted(tag)?.run { extras.getString("android.title") to extras.getCharSequence("android.text").toString() }
    private fun remind(vararg data: Pair<String, String>): Pair<String?, String>? {
        Notifications.show(app, mapOf("event" to "reminder", *data), zone, now = now)
        return text("reminders")
    }

    @Test fun `each reminder in Turkish`() {
        assertEquals(
            "Kaydetmeyi mi unuttun?" to "Normalde bu saate kadar sıçmış olurdun. 6 günlük serin gece yarısı bitiyor.",
            remind("kind" to "forgot", "streak" to "6"),
        )
        assertEquals("Kaydetmeyi mi unuttun?" to "Normalde bu saate kadar sıçmış olurdun.", remind("kind" to "forgot", "streak" to "1"))
        assertEquals("6 günlük serin 3 saat sonra ölüyor" to "Tek bir bok onu kurtarır.", remind("kind" to "streak", "streak" to "6"))
        assertEquals("Bugün hiç kayıt yok", remind("kind" to "empty")?.first)
        assertEquals(
            "Haftanın bitmesine 3 saat" to "Kaan senden 1 puan önde. Tek bir bok tahtı alır.",
            remind("kind" to "chase", "gap" to "1", "shits" to "1", "rival" to "Kaan"),
        )
        assertEquals("efe ile berabersin. Bir çiş yeter.", remind("kind" to "tied", "rival" to "efe")?.second)
        assertEquals("Tahttasın ama efe sadece 4 puan geride.", remind("kind" to "defend", "gap" to "4", "rival" to "efe")?.second)
    }

    @Test @Config(qualifiers = "en-rGB") fun `and in English`() {
        assertEquals("Your 6-day streak dies in 3 hours" to "One shit saves it.", remind("kind" to "streak", "streak" to "6"))
        assertEquals(
            "3 hours left this week" to "You're 4 points behind Kaan. 2 shits take the throne.",
            remind("kind" to "chase", "gap" to "4", "shits" to "2", "rival" to "Kaan"),
        )
    }

    @Test fun `pets and pokes`() {
        val walk = mapOf("event" to "pet", "player" to "jc", "name" to "Jc", "type" to "piss")
        Notifications.show(app, walk + ("at" to "${now - 9 * hour}"), zone, now = now)
        assertEquals("Jc dışarı çıktı mı?" to "Son çiş: 12:02", text("pet-jc"))
        assertEquals(listOf("Jc sıçtı", "Jc işedi"), posted("pet-jc")!!.actions.map { it.title.toString() })
        Notifications.show(app, walk + ("at" to "${now - 23 * hour}"), zone, now = now)
        assertEquals("Son çiş: Dün 22:02", text("pet-jc")?.second)

        val poke = mapOf("event" to "poke", "name" to "efe", "silent" to "0")
        Notifications.show(app, poke, zone, shatToday = false, now = now)
        assertEquals("efe seni dürttü" to "Bugün sıçtın mı?", text("pokes"))
        Notifications.show(app, poke, zone, shatToday = true, now = now)
        assertEquals("Bir tane daha yok mu?", text("pokes")?.second)
        Notifications.clearReminders(app)
        assertEquals(null, text("pokes"))
        assertEquals("every pet's as well", null, text("pet-jc"))
    }

    @Test fun `coming and going in the group`() {
        Notifications.show(app, mapOf("event" to "joined", "player" to "x", "name" to "Kaan"), zone)
        assertEquals("Kaan gruba katıldı" to "Artık o da yarışıyor.", text("joined-x"))
        Notifications.show(app, mapOf("event" to "removed", "name" to "Kaan", "by" to "efe"), zone)
        assertEquals("Kaan gruptan çıkarıldı" to "Çıkaran: efe", text("removed-Kaan"))
        Notifications.show(app, mapOf("event" to "expelled", "by" to "efe"), zone)
        assertEquals("Gruptan çıkarıldın" to "Çıkaran: efe. Kendi istatistiklerin duruyor.", text("expelled"))
        Notifications.show(app, mapOf("event" to "report", "name" to "Kaan", "reason" to "photo"), zone, now = 5)
        assertEquals("Yeni şikayet: Kaan" to "Uygunsuz fotoğraf", text("report-5"))
        Notifications.clearReminders(app)
        assertEquals("news stays until it is read", "Gruptan çıkarıldın", text("expelled")?.first)
    }

    @Test fun `nothing is shown when the phone already knows better`() {
        fun ok(logs: List<LogEntry>, vararg data: Pair<String, String>) = Reminders.stillTrue(mapOf(*data), logs, logs.filter { it.playerId == "me" }, zone, now)
        val forgot = arrayOf("event" to "reminder", "kind" to "forgot")
        assertTrue(ok(listOf(log("me", LogType.Piss, 1), log("me", LogType.Shit, 22), log("efe", LogType.Shit, 1)), *forgot))
        assertFalse("logged offline", ok(listOf(log("me", LogType.Shit, 1).copy(rev = 1)), *forgot))
        assertTrue("taken back", ok(listOf(log("me", LogType.Shit, 1).copy(deleted = true)), *forgot))
        assertFalse(ok(listOf(log("me", LogType.Piss, 1)), "event" to "reminder", "kind" to "empty"))
        assertTrue(ok(listOf(log("me", LogType.Shit, 1)), "event" to "reminder", "kind" to "chase"))
        assertTrue(ok(listOf(log("jc", LogType.Piss, 9)), "event" to "pet", "player" to "jc"))
        assertFalse(ok(listOf(log("jc", LogType.Piss, 2)), "event" to "pet", "player" to "jc"))
    }

    @Test fun `hours left`() {
        assertEquals(4, Reminders.hoursLeft(Instant.parse("2026-12-27T17:05:00Z").toEpochMilli(), zone))
        assertEquals(1, Reminders.hoursLeft(Instant.parse("2026-12-27T20:50:00Z").toEpochMilli(), zone))
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        repeat(200) { shadowOf(android.os.Looper.getMainLooper()).idle(); if (check()) return; Thread.sleep(25) }
        error("timed out: $what")
    }

    private fun logs() = app.repository.logs.value.values.toList()
    private fun moveIn() {
        waitFor("ready") { app.repository.ready.value }
        val field = app.repository.javaClass.getDeclaredField("_crew").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(app.repository) as kotlinx.coroutines.flow.MutableStateFlow<Crew?>).value = Crew.of(
            Group("g", "", "Europe/Istanbul", "CODE"), "me",
            listOf(Player("me", "Ayça", false, 0, "", 1, group = "g", user = "u"), Player("jc", "Jc", true, 0, "", 4, group = "g")),
        )
    }

    @Test fun `the buttons log and undo without opening the app`() {
        moveIn()
        remind("kind" to "streak", "streak" to "6")
        assertEquals(listOf("Sıçtım", "İşedim"), posted("reminders")!!.actions.map { it.title.toString() })
        posted("reminders")!!.actions[1].actionIntent.send()
        waitFor("log") { logs().size == 1 && text("reminders")?.first == "Ayça işedi" }
        assertEquals(listOf("me", LogType.Piss, "+1 puan"), listOf(logs()[0].playerId, logs()[0].type, text("reminders")!!.second))

        posted("reminders")!!.actions.single().actionIntent.send()
        waitFor("undo") { logs().single().deleted && posted("reminders") == null }

        Notifications.show(app, mapOf("event" to "pet", "player" to "jc", "name" to "Jc", "type" to "piss", "at" to "${now - 9 * hour}"), zone, now = now)
        posted("pet-jc")!!.actions[0].actionIntent.send()
        waitFor("dog log") { logs().any { it.playerId == "jc" && it.byId == "me" && it.type == LogType.Shit } }
    }

    @Test fun `a repeat is only logged when you say so`() {
        moveIn()
        fun tap(button: String) = posted("reminders")!!.actions.first { it.title == button }.actionIntent.send()
        app.repository.add(LogType.Shit, "me")
        remind("kind" to "streak", "streak" to "6")
        tap("Sıçtım")
        waitFor("question") { text("reminders")?.first == "1 dakika sonra bir tane daha mı?" }
        assertEquals(1, logs().size)
        tap("Vazgeç")
        waitFor("gone") { posted("reminders") == null }
        assertEquals(1, logs().size)

        remind("kind" to "streak", "streak" to "6")
        tap("Sıçtım")
        waitFor("question again") { posted("reminders")!!.actions.any { it.title == "Kaydet" } }
        tap("Kaydet")
        waitFor("logged") { logs().size == 2 && text("reminders")?.first == "Ayça sıçtı" }

        remind("kind" to "streak", "streak" to "6")
        tap("İşedim")
        waitFor("the other kind doesn't ask") { logs().size == 3 }
    }

    @Test fun `the widget asks as well, and no answer means no`() {
        moveIn()
        val nowhere = object : GlanceId {}
        val shit = actionParametersOf(ActionParameters.Key<String>("type") to "shit")
        fun tap(action: ActionCallback) = app.scope.launch { action.onAction(app, nowhere, shit) }
        fun asked() = app.repository.widgetAsk.value
        tap(AddLog()); waitFor("first") { logs().size == 1 }
        tap(AddLog()); waitFor("asked") { asked()?.type == LogType.Shit }
        tap(CancelLog()); waitFor("cancelled") { asked() == null }
        tap(ConfirmLog()).let { late -> waitFor("nothing to confirm") { late.isCompleted } }
        assertEquals(1, logs().size)

        tap(AddLog()); waitFor("asked again") { asked() != null }
        tap(SwitchPlayer()); waitFor("about someone else now") { asked() == null }
        app.repository.setWidgetFor(null)

        tap(AddLog()).let { ignored -> waitFor("asked a third time") { asked() != null }; Thread.sleep(6_200); waitFor("timed out") { ignored.isCompleted && asked() == null } }
        assertEquals(1, logs().size)

        tap(AddLog()); waitFor("asked a fourth time") { asked() != null }
        tap(ConfirmLog()); tap(ConfirmLog())
        waitFor("logged once") { logs().size == 2 && app.repository.widgetUndo.value != null }
        assertEquals(listOf("me", "me"), logs().map { it.playerId })
    }
}
