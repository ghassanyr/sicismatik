package com.sicmatik.app

import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.domain.Places
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.ui.map.Camera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    private val office = Pin(41.02, 29.0)
    /** Going north, a degree is about 111 km everywhere. */
    private fun north(metres: Double) = office.copy(lat = office.lat + metres / 111_195)
    private var clock = 0L
    private fun log(pin: Pin?, place: String = "", id: String = "l${clock + 1}") = LogEntry(id, "a", "a", LogType.Shit, ++clock, place = place, pin = pin)

    @Test fun `pins within 25 metres are one place`() {
        assertEquals(24.0, office.metresTo(north(24.0)), 0.01)
        assertEquals("a degree is shorter from west to east", 83_900.0, office.metresTo(office.copy(lon = 30.0)), 100.0)
        assertEquals(listOf(2), Places.of(listOf(log(office), log(north(24.0))), emptyMap()).map { it.visits.size })
        assertEquals(listOf(1, 1), Places.of(listOf(log(office), log(north(26.0))), emptyMap()).map { it.visits.size })
    }

    @Test fun `a new log doesn't move the places that are there`() {
        val logs = listOf(log(office), log(north(20.0)), log(north(40.0)))
        val places = Places.of(logs.shuffled(), emptyMap())
        assertEquals("the third is too far from the first", listOf(office to 2, north(40.0) to 1), places.map { it.pin to it.visits.size })
        assertEquals(places, Places.of(logs.reversed(), emptyMap()))
        assertEquals("newest first", listOf("l2", "l1"), places[0].visits.map { it.id })
        assertEquals("with the nearest, not the first", 2, Places.of(logs + log(north(35.0)), emptyMap()).last().visits.size)
    }

    @Test fun `a place has the name that is used most, and everyone's stars`() {
        val logs = listOf(log(office, "Ofis"), log(office, "İş"), log(office), log(office, "ofis "), log(null, "Ev"), log(office, "Çöp").copy(deleted = true), log(office, "Yok").copy(rejected = true))
        fun stars(log: Int, vararg given: Int) = "l$log" to given.map { Reaction("$log$it", "l$log", "p$it", "", stars = it) }
        val place = Places.of(logs, mapOf(stars(1, 5, 4), stars(2, 0), stars(4, 3), stars(5, 1))).single()
        assertEquals(listOf("ofis", 4, 4.0), listOf(place.name, place.visits.size, place.stars))
        assertEquals(listOf("", null), Places.of(listOf(log(office)), emptyMap()).single().let { listOf(it.name, it.stars) })
    }

    @Test fun `what you used most is offered first, with its last pin`() {
        val logs = listOf(log(null, "Ev"), log(office, "Ofis"), log(north(500.0), "Ofis"), log(null, "Ofis"), log(null, "Kafe"), log(office), log(office, "X").copy(deleted = true))
        assertEquals(listOf(Places.Usual("Ofis", north(500.0)), Places.Usual("Kafe", null), Places.Usual("Ev", null)), Places.usual(logs))
    }

    @Test fun `what you can't see on a log survives your changes`() {
        val stored = log(office, "Ev").copy(note = "gizli")
        val shown = stored.copy(note = "", place = "", pin = null)
        assertEquals(stored.copy(rating = 4), stored.edited(shown, shown.copy(rating = 4)))
        assertEquals(stored.copy(pin = north(9.0)), stored.edited(shown, shown.copy(pin = north(9.0))))
        assertEquals("when you do see it, you can take it away", stored.copy(place = "", pin = null), stored.edited(stored, stored.copy(place = " ", pin = null)))
    }

    @Test fun `the map knows where everything is`() {
        val camera = Camera(office, 16.0)
        camera.resize(1080, 1920, 3f)
        assertEquals(office, camera.middle.rounded())
        assertEquals(540f to 960f, camera.screenX(office) to camera.screenY(office))
        val corner = camera.pinAt(100f, 200f)
        assertEquals(100f, camera.screenX(corner), 0.1f); assertEquals(200f, camera.screenY(corner), 0.1f)
        assertTrue("up is north, left is west", corner.lat > office.lat && corner.lon < office.lon)
        camera.zoomBy(2.0, 100f, 200f)
        assertEquals("what is between the fingers stays there", 100f, camera.screenX(corner), 0.1f)
        camera.drag(50f, -30f)
        assertEquals(50f, camera.screenX(corner), 0.1f); assertEquals(230f, camera.screenY(corner), 0.1f)
    }

    @Test fun `the map can show everything at once`() {
        val far = listOf(office, Pin(51.5072, -0.1276), Pin(-33.87, 151.21))
        val camera = Camera()
        camera.fit(far) // before it has a size
        camera.resize(1080, 1920, 3f)
        for (pin in far) assertTrue("$pin", camera.screenX(pin) in 0f..1080f && camera.screenY(pin) in 0f..1920f)
        camera.fit(listOf(office))
        assertEquals(Camera.NEAR to office, camera.zoom to camera.middle.rounded())
        camera.fit(emptyList())
        assertEquals(office, camera.middle.rounded())
    }
}
