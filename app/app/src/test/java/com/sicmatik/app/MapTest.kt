package com.sicmatik.app

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.home.LogSheet
import com.sicmatik.app.ui.map.LocalTiles
import com.sicmatik.app.ui.map.OpenStreetMap
import com.sicmatik.app.ui.map.PinPicker
import com.sicmatik.app.ui.map.PinWarning
import com.sicmatik.app.ui.map.PlacesMap
import com.sicmatik.app.ui.map.Tiles
import com.sicmatik.app.ui.profile.ReportSheet
import com.sicmatik.app.ui.theme.SicmatikTheme
import com.sicmatik.app.ui.theme.palette
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.time.Instant
import java.util.TimeZone
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The map, drawn from made-up pictures. Nothing here ever asks OpenStreetMap for anything. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "tr-rTR-w393dp-h852dp-xhdpi")
class MapTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-23T18:40:00Z").toEpochMilli()
    private val hour = 3_600_000L
    private val office = Pin(41.0205, 29.0012)
    private val cafe = Pin(41.0291, 28.9874)
    private val park = Pin(40.9921, 29.0244)
    private val people = listOf(
        Player("a", "Ayça", false, 0xFFE4683A.toInt(), "", 1, "g", "ua"), Player("b", "Mert", false, 0xFF3E8E7E.toInt(), "", 2, "g", "ub"),
        Player("c", "Işıl", false, 0xFF7C6BC4.toInt(), "", 3, "g", "uc"), Player("jc", "Jc", true, 0xFFE0A030.toInt(), "", 4, "g", walks = true),
    )
    private val logs = listOf(
        LogEntry("m1", "a", "a", LogType.Shit, now - hour, place = "Ofis, 3. kat", pin = office, onServer = true),
        LogEntry("m2", "b", "b", LogType.Shit, now - 26 * hour, place = "Ofis, 3. kat", pin = office, note = "Kapı kilitlenmiyor", onServer = true),
        LogEntry("m3", "c", "c", LogType.Piss, now - 50 * hour, place = "Ofis", pin = office.copy(lat = office.lat + 0.0001), onServer = true),
        LogEntry("m4", "b", "b", LogType.Shit, now - 5 * hour, place = "Galata'daki kahveci", pin = cafe, onServer = true),
        LogEntry("m5", "jc", "a", LogType.Piss, now - 3 * hour, pin = park, onServer = true),
        LogEntry("m6", "a", "a", LogType.Piss, now - 9 * hour, place = "Ev", onServer = true),
        LogEntry("m7", "b", "b", LogType.Piss, now - 7 * hour, pin = cafe.copy(lon = 28.97), onServer = true),
    )
    private val reactions = listOf(
        Reaction("r1", "m1", "b", "", stars = 5), Reaction("r2", "m2", "a", "🔥", stars = 4), Reaction("r3", "m4", "c", "", stars = 2),
    ).groupBy { it.logId }
    private val state = AppState.of(Crew.of(Group("g", "", "Europe/Istanbul", ""), "a", people)!!, logs, reactions, live = true, now = now)

    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))

    /** Something like a city, in the colours of the real one. */
    private val city = Tiles({ zoom, x, y ->
        Bitmap.createBitmap(256, 256, Bitmap.Config.RGB_565).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(0xF2, 0xEF, 0xE9))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            if ((x + y) % 5 == 0) { paint.color = Color.rgb(0xC8, 0xFA, 0xCC); canvas.drawRoundRect(30f, 40f, 190f, 200f, 20f, 20f, paint) }
            if (x % 4 == 0) { paint.color = Color.rgb(0xAA, 0xD3, 0xDF); canvas.drawRect(120f, 0f, 256f, 256f, paint) }
            paint.color = Color.rgb(0xD9, 0xD0, 0xC9)
            for (i in 0..3) for (j in 0..3) if ((i * 7 + j * 3 + x) % 3 == 0) canvas.drawRect(i * 64f + 14, j * 64f + 14, i * 64f + 46, j * 64f + 44, paint)
            paint.color = Color.WHITE; paint.strokeWidth = 7f
            for (i in 0..3) { canvas.drawLine(i * 64f, 0f, i * 64f, 256f, paint); canvas.drawLine(0f, i * 64f, 256f, i * 64f, paint) }
            paint.color = Color.rgb(0xF9, 0xB2, 0x9C); paint.strokeWidth = 11f
            canvas.drawLine(0f, 128f, 256f, 128f, paint)
            paint.color = Color.DKGRAY; paint.textSize = 15f
            canvas.drawText("$zoom/$x/$y", 74f, 118f, paint)
        }
    }, { it.run() })

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        compose.setContent {
            SicmatikTheme(dark) { CompositionLocalProvider(LocalTiles provides city) { Box(Modifier.fillMaxSize().background(palette.background)) { content() } } }
        }
        compose.mainClock.advanceTimeBy(2_000)
    }
    private fun screen(name: String) = compose.onNode(isDialog()).captureRoboImage("build/shots/$name.png")

    // --- pictures ----------------------------------------------------------------------

    @Composable private fun Sheet(id: String, onPin: () -> Unit = {}, onMap: () -> Unit = {}, onChange: (LogEntry) -> Unit = {}, state: AppState = this.state) =
        Box(Modifier.padding(top = 24.dp)) { LogSheet(state, state.logs.first { it.id == id }, onChange, {}, {}, {}, {}, onPin, onMap) }

    @Test @Config(qualifiers = "tr-rTR-w393dp-h1500dp-xhdpi") fun mySheet() { show { Sheet("m1") }; compose.onRoot().captureRoboImage("build/shots/map-sheet.png") }
    @Test @Config(qualifiers = "en-rUS-w360dp-h1500dp-xhdpi") fun mySheetEnglish() { show(true) { Sheet("m6") }; compose.onRoot().captureRoboImage("build/shots/map-sheet-en.png") }
    @Test fun friendsSheet() { show(true) { Sheet("m4") }; compose.onRoot().captureRoboImage("build/shots/map-sheet-friend.png") }
    @Test fun reportingAPin() { show { Box(Modifier.padding(top = 24.dp)) { ReportSheet(people[1], logs.first { it.id == "m7" }, { _, _ -> }, {}, {}) } }; compose.onRoot().captureRoboImage("build/shots/map-report.png") }
    @Test fun warning() { show { PinWarning({}, {}) }; screen("map-warning") }
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun warningEnglish() { show(true) { PinWarning({}, {}) }; screen("map-warning-en") }
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun pickerEnglish() { show(true) { PinPicker(office, null, {}, {}) }; screen("map-picker-en") }
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun placesEnglish() { show(true) { PlacesMap(state, null, {}, {}) }; screen("map-places-en") }
    @Test fun noPlaces() { show { PlacesMap(state.copy(logs = emptyList()), null, {}, {}) }; screen("map-places-none") }

    // --- behaviour ---------------------------------------------------------------------

    @Test fun placing() {
        val put = mutableListOf<Pin?>()
        show { PinPicker(office, cafe, { put += it }, {}) }
        screen("map-picker")
        compose.onNodeWithText("Buraya koy").performClick()
        assertEquals("nothing moved", listOf<Pin?>(office), put)
        compose.onNode(isDialog()).performTouchInput { swipe(center, center.copy(x = center.x - 300, y = center.y - 200), 400) }
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Buraya koy").performClick()
        assertTrue("the map went north-west under the finger, so the pin is south-east: ${put[1]}", put[1]!!.lat < office.lat && put[1]!!.lon > office.lon)
        compose.onNodeWithText("İğneyi kaldır").performClick()
        assertNull(put[2])
    }

    @Test fun placingTheFirst() {
        val put = mutableListOf<Pin?>()
        show { PinPicker(null, cafe, { put += it }, {}) }
        compose.onNodeWithText("İğneyi kaldır").assertDoesNotExist()
        compose.onNodeWithText("Buraya koy").performClick()
        assertEquals("starts at the last one", listOf<Pin?>(cafe), put)
    }

    @Test fun lookingAround() {
        val opened = mutableListOf<String>()
        show { PlacesMap(state, null, { opened += it.id }, {}) }
        screen("map-places")
        compose.onNode(hasText("★ 4,5") and hasClickAction()).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        screen("map-places-chosen")
        compose.onNodeWithText("★ 4,5 · 3 ziyaret").assertExists()
        compose.onNodeWithText("Mert sıçtı").performClick()
        assertEquals(listOf("m2"), opened)
    }

    @Test fun openingAtOnePlace() {
        show { PlacesMap(state, cafe, {}, {}) }
        compose.onNodeWithText("Galata'daki kahveci").assertExists()
        compose.onNodeWithText("★ 2 · 1 ziyaret").assertExists()
    }

    @Test fun usualPlaces() {
        var changed: LogEntry? = null
        var pins = 0
        show { Sheet("m6", onPin = { pins++ }, onChange = { changed = it }) }
        compose.onNodeWithText("Ofis, 3. kat").performScrollTo().performClick()
        assertEquals("Ofis, 3. kat" to office, changed!!.place to changed!!.pin)
        compose.onNodeWithText("📍 Haritaya koy").performScrollTo().performClick()
        assertEquals(1, pins)
    }

    @Test fun fromAFriendsLogToTheMap() {
        var maps = 0
        show { Sheet("m4", onMap = { maps++ }) }
        compose.onNodeWithContentDescription("Mekânlarımızın haritası").performClick()
        assertEquals(1, maps)
        compose.onNodeWithContentDescription("Haritadaki yeri değiştir").assertDoesNotExist()
    }

    // --- where I am --------------------------------------------------------------------

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val locations get() = shadowOf(app.getSystemService(LocationManager::class.java))

    /** Stands in for Android's question, and answers it. */
    private fun picker(allow: Boolean, put: MutableList<Pin?>): MutableList<String> {
        val asked = mutableListOf<String>()
        val registry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                @Suppress("UNCHECKED_CAST") val permissions = (input as Array<String>).toList()
                asked += permissions
                if (allow) shadowOf(app).grantPermissions(*permissions.toTypedArray())
                dispatchResult(requestCode, permissions.associateWith { allow } as O)
            }
        }
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        show { CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) { PinPicker(null, null, { put += it }, {}) } }
        assertEquals("not before the button", emptyList<String>(), asked)
        return asked
    }

    @Test fun whereIAm() {
        val put = mutableListOf<Pin?>()
        for (provider in listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)) locations.setProviderEnabled(provider, true)
        val asked = picker(allow = true, put)
        compose.onNodeWithText("Bulunduğum yer").performClick()
        assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), asked)
        compose.onNodeWithText("Seni arıyorum…").assertExists()
        assertEquals("only looking doesn't save anything", 0, put.size)
        locations.simulateLocation(Location(LocationManager.FUSED_PROVIDER).apply {
            latitude = 40.123456; longitude = 29.654321; accuracy = 8f; time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        })
        compose.waitForIdle()
        compose.onNodeWithText("Bulunduğum yer").assertExists()
        compose.onNodeWithText("Buraya koy").performClick()
        assertEquals(listOf<Pin?>(Pin(40.12346, 29.65432)), put)
        compose.onNodeWithText("Bulunduğum yer").performClick()
        assertEquals("it asks only once", 2, asked.size)
    }

    @Test fun whereIAmNotAllowed() {
        val put = mutableListOf<Pin?>()
        picker(allow = false, put)
        compose.onNodeWithText("Bulunduğum yer").performClick()
        compose.onNodeWithText("izni yok", substring = true).assertExists()
        screen("map-picker-denied")
        compose.onNodeWithText("Buraya koy").performClick()
        assertEquals("by hand still works", listOf<Pin?>(Pin(41.02, 29.0)), put)
    }

    @Test fun whereIAmTurnedOff() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        locations.setLocationEnabled(false)
        picker(allow = true, mutableListOf())
        compose.onNodeWithText("Bulunduğum yer").performClick()
        compose.onNodeWithText("konum kapalı", substring = true).assertExists()
    }

    // --- the real pictures, from a stand-in ----------------------------------------------

    /** Answers with a picture, and remembers what was asked. */
    private class Pictures : AutoCloseable {
        private val socket = ServerSocket(0)
        val url = "http://127.0.0.1:${socket.localPort}"
        val asked = mutableListOf<List<String>>()
        var headers = "Cache-Control: max-age=600\r\nETag: \"one\""
        private val png = ByteArrayOutputStream().also { Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) runCatching {
                    socket.accept().use { connection ->
                        val lines = connection.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine()?.ifEmpty { null } }.toList() }
                        asked += lines
                        val same = lines.any { it.startsWith("If-None-Match", ignoreCase = true) }
                        val out = connection.getOutputStream()
                        out.write("HTTP/1.1 ${if (same) "304 Not Modified" else "200 OK"}\r\n$headers\r\nContent-Length: ${if (same) 0 else png.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        if (!same) out.write(png)
                    }
                }
            }
        }

        override fun close() = socket.close()
    }

    @Test fun `asks for pictures the way OpenStreetMap wants it`() {
        val folder = File.createTempFile("map", "").apply { delete() }
        Pictures().use { server ->
            val map = OpenStreetMap(folder, server.url)
            assertNotNull(map.load(16, 38000, 24000))
            val (first, headers) = server.asked.single().let { it.first() to it.drop(1) }
            assertEquals("GET /16/38000/24000.png HTTP/1.1", first)
            assertEquals(listOf("User-Agent: Sicismatik/${BuildConfig.VERSION_NAME} (com.sicismatik.app)"), headers.filter { it.startsWith("User-Agent") })
            assertEquals("nothing else about whoever is looking", setOf("Accept-Encoding", "Connection", "Host", "User-Agent"), headers.mapTo(HashSet()) { it.substringBefore(":") })
            assertNotNull(map.load(16, 38000, 24000))
            assertEquals("kept for as long as it said", 1, server.asked.size)

            server.headers = "Cache-Control: max-age=0\r\nETag: \"two\""
            map.load(16, 1, 1); map.load(16, 1, 1)
            assertTrue("asks whether it changed", server.asked.last().any { it.equals("If-None-Match: \"two\"", ignoreCase = true) })
            server.close()
            assertNotNull("an old one is better than none", map.load(16, 1, 1))
            assertNull(runCatching { map.load(16, 2, 2) }.onFailure { assertTrue("$it", it is IOException) }.getOrNull())
            map.clear()
            assertNull("gone after signing out", runCatching { map.load(16, 38000, 24000) }.getOrNull())
        }
        folder.deleteRecursively()
    }
}
