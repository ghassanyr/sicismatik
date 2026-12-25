package com.sicmatik.app

import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.data.WidgetAsk
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.push.Notifications
import com.sicmatik.app.widget.ScoreContent
import com.sicmatik.app.widget.ScoreWidget
import com.sicmatik.app.widget.SicmatikWidget
import com.sicmatik.app.widget.WidgetContent
import com.sicmatik.app.widget.WidgetState
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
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
    private val now = Instant.parse("2026-12-23T18:40:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private val zone = ZoneId.of("Europe/Istanbul")
    private val players = listOf(
        Player("a", "Ayça", false, 0xFFE4683A.toInt(), "", 1, "g", "ua"), Player("b", "Mert", false, 0xFF3E8E7E.toInt(), "", 2, "g", "ub"),
        Player("c", "Işıl", false, 0xFF7C6BC4.toInt(), "", 3, "g", "uc"), Player("jc", "Jc", true, 0xFFE0A030.toInt(), "", 4, "g", walks = true),
    )
    /** A full house: eight, of which two are pets. */
    private val eight = players + listOf(
        Player("d", "Kaan", false, 0xFF4A90C2.toInt(), "", 5, "g", "ud"), Player("e", "Elif", false, 0xFFD1495B.toInt(), "", 6, "g", "ue"),
        Player("bo", "Boncuk", true, 0xFF8DA63F.toInt(), "", 7, "g"), Player("f", "Şükrü", false, 0xFFC65FA0.toInt(), "", 8, "g", "uf"),
    )
    private fun crew(players: List<Player> = this.players) = Crew.of(Group("g", "", "Europe/Istanbul", "CODE"), "a", players)
    private fun log(id: String, p: String, type: LogType, hoursAgo: Int) = LogEntry(id, p, p, type, now - hoursAgo * hour)
    private val logs = listOf(
        log("1", "a", LogType.Shit, 2), log("2", "a", LogType.Piss, 1), log("3", "a", LogType.Piss, 5), log("4", "a", LogType.Piss, 22),
        log("5", "jc", LogType.Piss, 1), log("9", "b", LogType.Piss, 4), log("6", "b", LogType.Shit, 3), log("7", "b", LogType.Shit, 30), log("8", "a", LogType.Shit, 1).copy(deleted = true),
    )
    private fun state(forPet: String? = null, undo: String? = null, logs: List<LogEntry> = this.logs, players: List<Player> = this.players, ask: WidgetAsk? = null) =
        WidgetState.of(crew(players), logs, forPet, undo, now, ask)

    /** The pictures live outside Java's own memory, so it doesn't notice by itself how much they take. */
    @After fun freePictures() = System.gc()

    @Before fun phoneZone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))

    private val tied = logs + log("10", "a", LogType.Piss, 6)
    private val names = { state: WidgetState? -> state!!.leaders.map { it.player.name } }

    @Test fun `the throne belongs to this week's leader`() {
        assertEquals(listOf("Mert"), names(state()))
        assertEquals("whoever the buttons log for", listOf("Mert"), names(state(forPet = "jc")))
        assertEquals("level players share it", listOf("Ayça", "Mert"), names(state(logs = tied)))
        assertEquals("nobody has logged yet", emptyList<String>(), names(state(logs = emptyList())))
        assertEquals("last week doesn't count", emptyList<String>(), names(state(logs = listOf(log("1", "a", LogType.Shit, 24 * 7)))))
        assertEquals("Ayça" to "Jc", state()!!.player.name to state(forPet = "jc")!!.player.name)
        assertNull("nobody signed in", WidgetState.of(null, logs, null, null, now))
        assertEquals("a pet that is gone", "Ayça", state(forPet = "x")!!.player.name)
        assertNull("an undone log can't be undone again", state(undo = "8")!!.undo)
    }

    @Test fun `the question goes before undo, and is only about who the buttons are for`() {
        val ask = WidgetAsk(LogType.Shit, "a")
        assertEquals(LogType.Shit, state(undo = "1", ask = ask)!!.ask)
        assertNull(state(forPet = "jc", ask = ask)!!.ask)
        assertNull(state()!!.ask)
    }

    @Test fun asking() {
        val state = state(undo = "1", ask = WidgetAsk(LogType.Shit, "a"))
        val sizes = mapOf("flat" to SicmatikWidget.Flat, "strip" to SicmatikWidget.Strip, "small" to SicmatikWidget.Small, "wide" to SicmatikWidget.Wide, "tall" to SicmatikWidget.Tall)
        for ((name, size) in sizes) shot("ask-$name", size, state)
        shot("ask-night", SicmatikWidget.Tall, state, night = true)
    }
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun askingEnglish() {
        for ((name, size) in mapOf("flat" to SicmatikWidget.Flat, "wide" to SicmatikWidget.Wide, "tall" to SicmatikWidget.Tall)) {
            shot("ask-$name-en", size, state(ask = WidgetAsk(LogType.Shit, "a")))
        }
    }

    @Test fun `you are always among the next few`() {
        val logs = eight.flatMapIndexed { i, p -> List(10 - i) { log("${p.id}$it", p.id, LogType.Piss, 1) } }
        fun next(me: String) = WidgetState.of(crew(eight)!!.copy(me = me), logs, null, null, now)!!.runnersUp.map { it.player.id }
        assertEquals("on the throne yourself", listOf("b", "c", "jc"), next("a"))
        assertEquals(listOf("b", "c", "jc"), next("c"))
        assertEquals("second to last", listOf("b", "c", "f"), next("f"))
    }

    @Test fun `the scoreboard has the top three`() {
        fun top(state: WidgetState?) = state!!.topThree.map { Triple(it.player.name, it.points, it.rank) }
        assertEquals(listOf(Triple("Mert", 7, 1), Triple("Ayça", 6, 2), Triple("Jc", 1, 3)), top(state()))
        assertEquals("level at the top", listOf(1, 1, 3), top(state(logs = tied)).map { it.third })
        assertEquals("alone", listOf("Ayça"), top(state(players = players.take(1))).map { it.first })
        assertEquals("two of us", 2, top(state(players = players.take(2))).size)
        assertEquals("nobody has logged yet", 0, state(logs = emptyList())!!.topThree.size)
        val fourth = listOf("b", "c", "jc").map { log(it, it, LogType.Shit, 1) } + log("me", "a", LogType.Piss, 1)
        assertEquals("fourth isn't in it", listOf("Mert", "Işıl", "Jc"), top(state(logs = fourth)).map { it.first })
    }

    /** Stands in for a profile photo, not square on purpose. */
    private val photo = Bitmap.createBitmap(512, 640, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(0xFF7FB7D6.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(256f, 640f, 230f, paint.apply { color = 0xFF33506B.toInt() })
        canvas.drawCircle(256f, 300f, 130f, paint.apply { color = 0xFFE8B48C.toInt() })
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun shot(name: String, size: DpSize, state: WidgetState?, night: Boolean = false, photos: Map<String, Bitmap> = emptyMap(), content: @Composable () -> Unit = { WidgetContent(state, photos) }) = runBlocking<Unit> {
        if (night) RuntimeEnvironment.setQualifiers("+night")
        val views = GlanceRemoteViews().compose(context, size) { content() }.remoteViews
        draw(name, views.apply(context, FrameLayout(context)), size)
    }

    private fun draw(name: String, view: View, size: DpSize) {
        val density = context.resources.displayMetrics.density
        val (w, h) = (size.width.value * density).toInt() to (size.height.value * density).toInt()
        val parent = FrameLayout(context)
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { parent.draw(Canvas(it)) }
        File("build/shots").mkdirs()
        File("build/shots/widget-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val flat = DpSize(130.dp, 56.dp)
    private val strip = DpSize(220.dp, 60.dp)
    private val small = DpSize(150.dp, 150.dp)
    private val wide = DpSize(220.dp, 130.dp)
    private val tall = DpSize(260.dp, 240.dp)
    private val withPhoto = mapOf("b" to photo)

    @Test fun oneRow() {
        shot("flat", flat, state(), photos = withPhoto)
        shot("strip", strip, state(), photos = withPhoto)
        shot("strip-tie", strip, state(logs = tied))
        shot("strip-undo", strip, state(undo = "1"))
    }
    private fun scores(name: String, size: DpSize, state: WidgetState?, night: Boolean = false, photos: Map<String, Bitmap> = withPhoto) =
        shot("scores-$name", size, state, night) { ScoreContent(state, photos) }

    @Test fun scores() {
        val many = List(120) { log("m$it", "b", LogType.Piss, 1) } + List(40) { log("n$it", "a", LogType.Shit, 1) } + List(34) { log("o$it", "jc", LogType.Shit, 1) }
        for ((name, size) in listOf("smallest" to ScoreWidget.Narrow, "48" to DpSize(110.dp, 48.dp), "narrow" to flat, "roomy" to DpSize(170.dp, 84.dp), "broad" to strip, "large" to ScoreWidget.Large)) {
            scores(name, size, state())
            scores("$name-many", size, state(logs = many), photos = emptyMap())
        }
        scores("tie", flat, state(logs = tied))
        scores("two", flat, state(players = players.take(2)))
        scores("alone", flat, state(players = players.take(1)))
        scores("empty", flat, state(logs = emptyList()))
        scores("unclaimed", flat, null)
        val view = LayoutInflater.from(context).inflate(R.layout.widget_scores_preview, FrameLayout(context), false)
        draw("scores-preview", view, flat)
    }
    @Test fun `scores at night`() {
        scores("night", flat, state(), night = true)
        scores("night-broad", strip, state(), night = true)
    }
    @Test fun small() {
        shot("small", small, state(), photos = withPhoto)
        shot("small-smallest", SicmatikWidget.Small, state(forPet = "jc"))
        shot("small-undo", small, state(undo = "1"))
    }
    @Test fun wide() {
        shot("wide", wide, state(), photos = withPhoto)
        shot("wide-dog", wide, state(forPet = "jc", logs = List(9) { log("$it", "jc", LogType.Piss, 1) }))
        shot("wide-smallest", SicmatikWidget.Wide, state(), photos = withPhoto)
        shot("wide-tie", wide, state(logs = tied), photos = withPhoto)
        shot("wide-empty", wide, state(logs = emptyList()))
        shot("wide-undo", wide, state(undo = "1"), photos = withPhoto)
        val long = state().let { s -> s!!.copy(player = s.player.copy(name = "Ghassan"), standings = s.standings.map { it.copy(player = it.player.copy(name = "Ghassan"), pisses = it.pisses + 110) }) }
        shot("wide-long-name", wide, long)
        shot("wide-longer-name", wide, long.copy(standings = long.standings.map { it.copy(player = it.player.copy(name = "Alexander the Great")) }))
        shot("wide-big", DpSize(300.dp, 200.dp), state(), photos = withPhoto)
    }
    @Test fun tall() {
        shot("tall", tall, state(), photos = withPhoto)
        shot("tall-smallest", SicmatikWidget.Tall, state())
        shot("tall-tie", tall, state(logs = tied), photos = withPhoto)
        shot("tall-smallest-tie", SicmatikWidget.Tall, state(logs = tied), photos = withPhoto)
        shot("tall-everyone", tall, state(logs = players.map { log(it.id, it.id, LogType.Shit, 1) }), photos = withPhoto)
        shot("tall-undo", tall, state(undo = "1"), photos = withPhoto)
    }
    @Test fun `big group`() {
        val logs = eight.flatMapIndexed { i, p -> List(10 - i) { log("${p.id}$it", p.id, if (it < 3) LogType.Shit else LogType.Piss, 1) } }
        shot("tall-eight", tall, state(logs = logs, players = eight), photos = withPhoto)
        shot("tall-eight-tie", tall, state(logs = eight.map { log(it.id, it.id, LogType.Shit, 1) }, players = eight), photos = withPhoto)
        shot("wide-cat", wide, state(forPet = "bo", logs = List(9) { log("$it", "bo", LogType.Piss, 1) }, players = eight))
        val gone = players.map { if (it.id == "b") it.copy(leftAt = now) else it }
        shot("wide-left", wide, state(players = gone), photos = withPhoto)
    }
    @Test fun alone() {
        shot("wide-alone", wide, state(players = players.take(1)))
        shot("tall-alone", tall, state(players = players.take(1)))
    }
    @Test fun night() {
        shot("wide-night", wide, state(), night = true, photos = withPhoto)
        shot("tall-night", tall, state(), night = true, photos = withPhoto)
    }
    @Test fun unclaimed() = shot("unclaimed", wide, null)
    @Test fun preview() {
        val view = LayoutInflater.from(context).inflate(R.layout.widget_preview, FrameLayout(context), false)
        draw("preview", view, wide)
    }

    private val shown get() = context.getSystemService(NotificationManager::class.java).activeNotifications
        .associate { it.tag to it.notification.run { extras.getString("android.title") to extras.getCharSequence("android.text").toString() } }

    @Test fun `messages become notifications in the phone's language`() {
        Notifications.createChannels(context)
        val data = mapOf("event" to "log", "log" to "x1", "name" to "Mert", "type" to "shit", "at" to "$now")
        Notifications.show(context, data + ("overtaken" to "0"), zone)
        assertEquals("Mert sıçtı" to "21:40 · +3", shown["x1"])
        Notifications.show(context, data + ("overtaken" to "1"), zone)
        assertEquals("Mert sıçtı" to "Seni geçti! · 21:40 · +3", shown["x1"])
        Notifications.remove(context, "x1")
        assertEquals(0, shown.size)
        Notifications.show(context, mapOf("event" to "results", "winner" to "Ayça & Jc", "points" to "28", "shit" to "Ayça", "piss" to ""), zone)
        assertEquals("Haftanın kazananı: Ayça & Jc" to "28 puan · Bok tacı: Ayça · Çiş tacı: –", shown["results"])
    }
}
