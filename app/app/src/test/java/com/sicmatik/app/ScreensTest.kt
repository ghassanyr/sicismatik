package com.sicmatik.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.sicmatik.app.data.Poke
import com.sicmatik.app.data.PushPrefs
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.Main
import com.sicmatik.app.ui.home.HomeScreen
import com.sicmatik.app.ui.home.LogSheet
import com.sicmatik.app.ui.profile.PhoneSettings
import com.sicmatik.app.ui.profile.PlayerSheet
import com.sicmatik.app.ui.profile.WhoAreYou
import com.sicmatik.app.ui.theme.SicmatikTheme
import com.sicmatik.app.ui.theme.palette
import java.time.Instant
import java.util.TimeZone
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws every screen to app/app/build/shots, to look at them without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "tr-rTR-w393dp-h852dp-xhdpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-23T18:40:00Z").toEpochMilli() // a Wednesday
    private val players = listOf(
        Player("a", "Ayça", false, 0xFFE4683A.toInt(), "", 1),
        Player("b", "Mert", false, 0xFF3E8E7E.toInt(), "", 2),
        Player("c", "Işıl", false, 0xFF7C6BC4.toInt(), "", 3),
        Player("jc", "Jc", true, 0xFFE0A030.toInt(), "", 4),
    )
    private val state = run {
        val random = Random(7)
        val hour = 3_600_000L
        val logs = buildList {
            for (d in 0 until 40) for (p in players) repeat(3 + random.nextInt(5)) {
                val type = if (random.nextInt(4) == 0) LogType.Shit else LogType.Piss
                add(LogEntry("$d${p.id}$it", p.id, if (p.isDog) "b" else p.id, type, now - d * 24 * hour - random.nextLong(20 * hour) - 40 * 60_000, onServer = true))
            }
            add(LogEntry("x1", "b", "b", LogType.Shit, now - 11 * 60_000, rating = 5, size = LogSize.Legendary, durationSeconds = 1800, note = "Tarihe geçti", onServer = true))
            add(LogEntry("x2", "jc", "a", LogType.Piss, now - 25 * 60_000, rev = 1))
            add(LogEntry("x3", "a", "a", LogType.Shit, now - 38 * 60_000, size = LogSize.Medium, onServer = true))
        }
        val reactions = mapOf("x1" to listOf(Reaction("r1", "x1", "a", "👑"), Reaction("r2", "x1", "c", "🔥")))
        AppState(players, logs, reactions, me = "a", live = true, now = now)
    }

    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        compose.setContent { SicmatikTheme(dark) { Box(Modifier.fillMaxSize().background(palette.background)) { content() } } }
        compose.mainClock.advanceTimeBy(3_000)
        compose.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Composable private fun Pages(state: AppState, page: Int = 0) = Main(
        state,
        home = { HomeScreen(state, { t, p -> LogEntry("new", p.id, "a", t, now) }, {}, {}, {}, it) },
        pager = rememberPagerState(page) { 3 },
    )

    @Test fun home() = shot("home") { Pages(state) }
    @Test fun homeDark() = shot("home-dark", dark = true) { Pages(state) }
    @Test fun stats() = shot("stats") { Pages(state, 1) }
    @Test fun crowns() = shot("crowns") { Pages(state, 2) }
    @Test fun crownsDark() = shot("crowns-dark", dark = true) { Pages(state, 2) }

    @Test fun homeEmptyOffline() = shot("home-empty") { Pages(state.copy(logs = emptyList(), live = false)) }

    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi")
    fun homeSmallEnglishLargeText() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("home-small-large-text") { Pages(state) }
    }

    @Test fun midSwipe() = shot("mid-swipe", dark = true) {
        Main(state, home = { HomeScreen(state, { _, _ -> error("") }, {}, {}, {}, it) }, pager = rememberPagerState(0, 0.45f) { 3 })
    }

    @Test fun logging() {
        var added = 0
        compose.setContent {
            SicmatikTheme(false) {
                val shown = remember { mutableStateOf(state) }
                Main(shown.value, home = {
                    HomeScreen(shown.value, { t, p ->
                        LogEntry("new", p.id, "a", t, now).also { e -> added++; shown.value = shown.value.copy(logs = shown.value.logs + e) }
                    }, {}, {}, {}, it)
                })
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = false
        val button = compose.onNodeWithContentDescription("Sıçtım, +3")

        // A quick tap only hints.
        button.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(100)
        button.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(200)
        assertEquals(0, added)
        compose.mainClock.advanceTimeBy(3_000)

        button.performTouchInput { down(center) }
        for ((frame, millis) in listOf(300L, 280L, 150L, 250L, 250L, 700L).withIndex()) {
            if (frame == 2) button.performTouchInput { up() }
            compose.mainClock.advanceTimeBy(millis)
            compose.onRoot().captureRoboImage("build/shots/logging-$frame.png")
        }
        assertEquals("logged exactly once", 1, added)
    }

    @Test fun logSheet() = shot("log-sheet") {
        Box(Modifier.padding(top = 24.dp)) { LogSheet(state, state.logs.first { it.id == "x3" }.copy(rating = 4), {}, {}, {}) }
    }

    @Test fun friendsLogSheet() = shot("log-sheet-friend", dark = true) {
        Box(Modifier.padding(top = 24.dp)) { LogSheet(state, state.logs.first { it.id == "x1" }, {}, {}, {}) }
    }

    @Test fun whoAreYou() = shot("who") {
        WhoAreYou(players.map { if (it.id == "c") it.copy(name = "") else it }, false, {}, {})
    }

    @Test fun myProfile() = shot("my-profile") {
        Box(Modifier.padding(top = 24.dp)) {
            PlayerSheet(players[0], true, { _, _ -> }, null, {}) { PhoneSettings(PushPrefs(overtakes = false), "Jc", {}, {}) }
        }
    }

    @Test fun player() = shot("player") {
        Box(Modifier.padding(top = 24.dp)) { PlayerSheet(players[1], false, { _, _ -> }, {}, {}, { Poke.Sent }) }
    }

    @Test fun poked() {
        compose.setContent {
            SicmatikTheme(true) { Box(Modifier.fillMaxSize().background(palette.background).padding(top = 24.dp)) { PlayerSheet(players[1], false, { _, _ -> }, {}, {}, { Poke.Sent }) } }
        }
        compose.onNodeWithText("Dürt").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Dürtüldü!").assertExists()
        compose.onRoot().captureRoboImage("build/shots/poked.png")
    }

    @Test fun poking() {
        compose.setContent {
            SicmatikTheme { Box(Modifier.fillMaxSize().background(palette.background).padding(top = 24.dp)) { PlayerSheet(players[1], false, { _, _ -> }, {}, {}, { Poke.TooSoon(9_600) }) } }
        }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Dürt").performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onRoot().captureRoboImage("build/shots/poking-0.png")
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/shots/poking-1.png")
        compose.onNodeWithText("3 saat sonra tekrar dürtebilirsin.").assertExists()
    }
}
