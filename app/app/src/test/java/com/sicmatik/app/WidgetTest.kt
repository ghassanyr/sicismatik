package com.sicmatik.app

import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.push.Notifications
import com.sicmatik.app.widget.WidgetContent
import com.sicmatik.app.widget.WidgetState
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "tr-rTR-w393dp-h852dp-xhdpi")
class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val zone = ZoneId.of("Europe/Istanbul")
    private val now = Instant.parse("2026-12-23T18:40:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private val players = listOf(
        Player("a", "Ayça", false, 0xFFE4683A.toInt(), "", 1), Player("b", "Mert", false, 0xFF3E8E7E.toInt(), "", 2),
        Player("c", "Işıl", false, 0xFF7C6BC4.toInt(), "", 3), Player("jc", "Jc", true, 0xFFE0A030.toInt(), "", 4),
    )
    private fun log(id: String, p: String, type: LogType, hoursAgo: Int) = LogEntry(id, p, p, type, now - hoursAgo * hour)
    private val logs = listOf(
        log("1", "a", LogType.Shit, 2), log("2", "a", LogType.Piss, 1), log("3", "a", LogType.Piss, 5), log("4", "a", LogType.Piss, 22),
        log("5", "jc", LogType.Piss, 1), log("9", "b", LogType.Piss, 4), log("6", "b", LogType.Shit, 3), log("7", "b", LogType.Shit, 30), log("8", "a", LogType.Shit, 1).copy(deleted = true),
    )
    private fun state(me: String? = "a", forDog: Boolean = false, undo: String? = null) = WidgetState.of(players, logs, me, forDog, undo, now, zone)

    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))

    @Test fun `counts today for whoever is chosen`() {
        assertEquals(1 to 2, state()!!.let { it.shitsToday to it.pissesToday }) // yesterday's and deleted ones are out
        assertEquals("Jc" to 1, state(forDog = true)!!.let { it.player.name to it.pissesToday })
        assertEquals(listOf("b", "a"), state()!!.standings.take(2).map { it.player.id })
        assertNull("unclaimed phone", state(me = null))
        assertNull("an undone log can't be undone again", state(undo = "8")!!.undo)
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun shot(name: String, size: DpSize, state: WidgetState?, night: Boolean = false) = runBlocking<Unit> {
        if (night) RuntimeEnvironment.setQualifiers("+night")
        val views = GlanceRemoteViews().compose(context, size) { WidgetContent(state) }.remoteViews
        val density = context.resources.displayMetrics.density
        val (w, h) = (size.width.value * density).toInt() to (size.height.value * density).toInt()
        val parent = FrameLayout(context)
        val view = views.apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { parent.draw(Canvas(it)) }
        File("build/shots").mkdirs()
        File("build/shots/widget-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun flat() { shot("flat", DpSize(220.dp, 60.dp), state()); shot("flat-undo", DpSize(220.dp, 60.dp), state(undo = "1")) }
    @Test fun square() { shot("square", DpSize(220.dp, 130.dp), state(forDog = true)); shot("square-undo", DpSize(220.dp, 130.dp), state(undo = "1")) }
    @Test fun tall() = shot("tall", DpSize(260.dp, 240.dp), state())
    @Test fun tallNight() = shot("tall-night", DpSize(260.dp, 240.dp), state(), night = true)
    @Test fun unclaimed() = shot("unclaimed", DpSize(220.dp, 130.dp), null)

    private val shown get() = context.getSystemService(NotificationManager::class.java).activeNotifications
        .associate { it.tag to it.notification.run { extras.getString("android.title") to extras.getCharSequence("android.text").toString() } }

    @Test fun `messages become notifications in the phone's language`() {
        Notifications.createChannels(context)
        val data = mapOf("event" to "log", "log" to "x1", "name" to "Mert", "type" to "shit", "at" to "$now")
        Notifications.show(context, data + ("overtaken" to "0"))
        assertEquals("Mert sıçtı" to "21:40 · +3", shown["x1"])
        Notifications.show(context, data + ("overtaken" to "1"))
        assertEquals("Mert sıçtı" to "Seni geçti! · 21:40 · +3", shown["x1"])
        Notifications.remove(context, "x1")
        assertEquals(0, shown.size)
        Notifications.show(context, mapOf("event" to "results", "winner" to "Ayça & Jc", "points" to "28", "shit" to "Ayça", "piss" to ""))
        assertEquals("Haftanın kazananı: Ayça & Jc" to "28 puan · Bok tacı: Ayça · Çiş tacı: –", shown["results"])
    }
}
