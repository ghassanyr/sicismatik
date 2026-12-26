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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.sicmatik.app.data.ApiException
import com.sicmatik.app.data.Poke
import com.sicmatik.app.data.PushPrefs
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.domain.Repeats
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.Main
import com.sicmatik.app.ui.TABS
import com.sicmatik.app.ui.components.Task
import com.sicmatik.app.ui.components.rememberTask
import com.sicmatik.app.ui.group.GroupScreen
import com.sicmatik.app.ui.group.GroupSettingsSheet
import com.sicmatik.app.ui.group.JoinSheet
import com.sicmatik.app.ui.home.HomeScreen
import com.sicmatik.app.ui.home.LogSheet
import com.sicmatik.app.ui.home.Suspicion
import com.sicmatik.app.ui.profile.AccountSettings
import com.sicmatik.app.ui.profile.FriendSheet
import com.sicmatik.app.ui.profile.PhoneSettings
import com.sicmatik.app.ui.profile.ProfileSheet
import com.sicmatik.app.ui.profile.ReportSheet
import com.sicmatik.app.ui.theme.SicmatikTheme
import com.sicmatik.app.ui.theme.palette
import com.sicmatik.app.ui.welcome.ConsentScreen
import com.sicmatik.app.ui.welcome.Greeting
import com.sicmatik.app.ui.welcome.WelcomeScreen
import java.io.IOException
import java.time.Instant
import java.util.TimeZone
import kotlin.random.Random
import org.json.JSONObject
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
    private val hour = 3_600_000L
    private val everyone = listOf(
        Player("a", "Ayça", false, 0xFFE4683A.toInt(), "", 1, "g", "ua"),
        Player("b", "Mert", false, 0xFF3E8E7E.toInt(), "", 2, "g", "ub"),
        Player("c", "Işıl", false, 0xFF7C6BC4.toInt(), "", 3, "g", "uc"),
        Player("jc", "Jc", true, 0xFFE0A030.toInt(), "", 4, "g", walks = true),
        Player("d", "Kaan", false, 0xFF4A90C2.toInt(), "", 5, "g", "ud"),
        Player("e", "Elif", false, 0xFFD1495B.toInt(), "", 6, "g", "ue"),
        Player("bo", "Boncuk", true, 0xFF8DA63F.toInt(), "", 7, "g"),
        Player("f", "Şükrü Efendi", false, 0xFFC65FA0.toInt(), "", 8, "g", "uf"),
    )
    private fun crew(size: Int, name: String = "") = Crew.of(Group("g", name, "Europe/Istanbul", "K7RWX4PM"), "a", everyone.take(size))!!

    private fun state(size: Int, name: String = "", left: Set<String> = emptySet()): AppState {
        val random = Random(7)
        val players = everyone.take(size).map { if (it.id in left) it.copy(leftAt = now - hour) else it }
        val logs = buildList {
            for (d in 0 until 40) for (p in players) repeat(3 + random.nextInt(5)) {
                val type = if (random.nextInt(4) == 0) LogType.Shit else LogType.Piss
                add(LogEntry("$d${p.id}$it", p.id, if (p.isPet) "b" else p.id, type, now - d * 24 * hour - random.nextLong(20 * hour) - 40 * 60_000, onServer = true))
            }
            if (size > 1) add(LogEntry("x1", "b", "b", LogType.Shit, now - 11 * 60_000, rating = 5, size = LogSize.Legendary, durationSeconds = 1800, note = "Tarihe geçti", onServer = true))
            if (size > 3) add(LogEntry("x2", "jc", "a", LogType.Piss, now - 25 * 60_000, rev = 1))
            add(LogEntry("x3", "a", "a", LogType.Shit, now - 38 * 60_000, size = LogSize.Medium, onServer = true))
        }
        val reactions = mapOf("x1" to listOf(Reaction("r1", "x1", "a", "👑"), Reaction("r2", "x1", "c", "🔥")))
        return AppState.of(crew(size, name).copy(players = players), logs, reactions, live = true, now = now)
    }
    private val state = state(4)

    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        compose.setContent { SicmatikTheme(dark) { Box(Modifier.fillMaxSize().background(palette.background)) { content() } } }
        compose.mainClock.advanceTimeBy(3_000)
        compose.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Composable private fun Pages(state: AppState, page: Int = 0) = Main(
        state,
        home = { padding, _ -> HomeScreen(state, { t, p -> LogEntry("new", p.id, "a", t, now) }, {}, {}, {}, {}, padding) },
        group = { GroupScreen(state.crew, {}, {}, {}, {}, {}, {}, it) },
        pager = rememberPagerState(page) { TABS },
    )

    @Test fun home() = shot("home") { Pages(state) }
    @Test fun homeDark() = shot("home-dark", dark = true) { Pages(state) }
    @Test fun stats() = shot("stats") { Pages(state, 1) }
    @Test fun crowns() = shot("crowns") { Pages(state, 2) }
    @Test fun crownsDark() = shot("crowns-dark", dark = true) { Pages(state, 2) }

    @Test fun group() = shot("group") { Pages(state(4, "Üç Silahşor"), 3) }
    @Test fun groupDark() = shot("group-dark", dark = true) { Pages(state, 3) }

    @Test fun homeEmptyOffline() = shot("home-empty") { Pages(state.copy(logs = emptyList(), live = false)) }

    @Test fun aloneHome() = shot("1-home") { Pages(state(1)) }
    @Test fun aloneEmpty() = shot("1-home-empty") { Pages(state(1).copy(logs = emptyList(), mine = emptyList())) }
    @Test fun aloneCrowns() = shot("1-crowns") { Pages(state(1), 2) }
    @Test fun aloneGroup() = shot("1-group") { Pages(state(1), 3) }
    @Test fun twoHome() = shot("2-home") { Pages(state(2)) }

    @Test fun eightHome() = shot("8-home") { Pages(state(8)) }
    @Test fun eightHomeDark() = shot("8-home-dark", dark = true) { Pages(state(8, left = setOf("b", "f"))) }
    @Test fun eightStats() = shot("8-stats") { Pages(state(8), 1) }
    @Test fun eightCrowns() = shot("8-crowns") { Pages(state(8, left = setOf("b")), 2) }
    @Test @Config(qualifiers = "tr-rTR-w393dp-h1700dp-xhdpi") fun eightCrownsLong() = shot("8-crowns-long") { Pages(state(8, left = setOf("b")), 2) }
    @Test fun eightGroup() = shot("8-group") { Pages(state(8, "Ev arkadaşları ve hayvanları"), 3) }

    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun englishAlone() = shot("1-home-en") { Pages(state(1)) }
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun englishEight() = shot("8-home-en") { Pages(state(8)) }
    @Test @Config(qualifiers = "en-rUS-w360dp-h1400dp-xhdpi") fun englishGroup() = shot("8-group-en") { Pages(state(8), 3) }
    @Test @Config(qualifiers = "en-rUS-w360dp-h1400dp-xhdpi") fun englishAloneGroup() = shot("1-group-en") { Pages(state(1), 3) }

    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi")
    fun homeSmallEnglishLargeText() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("home-small-large-text") { Pages(state) }
    }

    @Test fun midSwipe() = shot("mid-swipe", dark = true) {
        Main(
            state, home = { padding, _ -> HomeScreen(state, { _, _ -> error("") }, {}, {}, {}, {}, padding) }, group = {},
            pager = rememberPagerState(0, 0.45f) { TABS },
        )
    }

    @Test fun logging() {
        var added = 0
        compose.setContent {
            SicmatikTheme(false) {
                val shown = remember { mutableStateOf(state) }
                Main(shown.value, group = {}, home = { padding, _ ->
                    HomeScreen(shown.value, { t, p ->
                        LogEntry("new", p.id, "a", t, now).also { e -> added++; shown.value = shown.value.copy(logs = shown.value.logs + e) }
                    }, {}, {}, {}, {}, padding)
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
        Box(Modifier.padding(top = 24.dp)) { LogSheet(state, state.logs.first { it.id == "x3" }.copy(rating = 4), {}, {}, {}, {}) }
    }

    private fun somewhere(place: String = "Ofis, 3. kat") = state.copy(
        logs = state.logs.map { if (it.id in listOf("x1", "x3")) it.copy(place = place) else it },
        reactions = mapOf(
            "x1" to listOf(Reaction("r1", "x1", "a", "👑", stars = 4), Reaction("r2", "x1", "c", "", stars = 5)),
            "x3" to listOf(Reaction("r3", "x3", "b", "😂", stars = 2), Reaction("r4", "x3", "c", "", stars = 3)),
        ),
    )
    private fun sheet(state: AppState, id: String, onRate: (Int) -> Unit = {}): @Composable () -> Unit =
        { Box(Modifier.padding(top = 24.dp)) { LogSheet(state, state.logs.first { it.id == id }, {}, {}, {}, {}, onRate) } }
    @Test @Config(qualifiers = "tr-rTR-w393dp-h1300dp-xhdpi") fun myPlace() = shot("log-sheet-place", content = sheet(somewhere(), "x3"))
    @Test @Config(qualifiers = "tr-rTR-w393dp-h1300dp-xhdpi") fun noPlaceYet() = shot("log-sheet-long", dark = true, content = sheet(state, "x3"))
    @Test @Config(qualifiers = "tr-rTR-w393dp-h1500dp-xhdpi") fun homePlaces() = shot("home-places") { Pages(somewhere("Kadıköy'deki kafenin en arkadaki tuvaleti")) }
    @Test fun friendsPlaceDark() = shot("log-sheet-friend-place-dark", dark = true, content = sheet(somewhere(), "x1"))
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun ratingAPlace() {
        val given = mutableListOf<Int>()
        shot("log-sheet-friend-place", content = sheet(somewhere(), "x1") { given += it })
        compose.onNodeWithContentDescription("Rate the place: 5/5").performClick()
        compose.onNodeWithContentDescription("Rate the place: 4/5").performClick()
        assertEquals("the same again takes it away", listOf(5, 0), given)
    }

    @Test fun friendsLogSheet() = shot("log-sheet-friend", dark = true) {
        Box(Modifier.padding(top = 24.dp)) { LogSheet(state, state.logs.first { it.id == "x1" }, {}, {}, {}, {}) }
    }

    @Test fun formerLogSheet() = shot("log-sheet-left") {
        val left = state(4, left = setOf("b"))
        Box(Modifier.padding(top = 24.dp)) { LogSheet(left, left.logs.first { it.id == "x1" }, {}, {}, {}, {}) }
    }

    // --- too soon ----------------------------------------------------------------------

    @Test fun repeating() {
        val added = mutableListOf<LogEntry>()
        compose.setContent {
            SicmatikTheme(false) {
                Main(state, group = {}, home = { padding, _ ->
                    HomeScreen(
                        state, { t, p -> LogEntry("new", p.id, "a", t, now).also { added += it } }, {}, {}, {}, {}, padding,
                        earlier = { t, _ -> if (t == LogType.Shit) Repeats.Earlier(LogEntry("x", "a", "a", t, now - 3 * 60_000), 3) else null },
                    )
                })
            }
        }
        fun hold(button: String) = compose.onNodeWithContentDescription(button).performSemanticsAction(SemanticsActions.OnClick)
        hold("Sıçtım, +3")
        compose.onNodeWithText("3 dakika sonra bir tane daha mı?").assertExists()
        compose.onNodeWithText("Vazgeç").performClick()
        compose.onNodeWithText("Vazgeç").assertDoesNotExist()
        assertEquals("nothing until you say so", 0, added.size)
        hold("Sıçtım, +3")
        compose.onNodeWithText("Kaydet").performClick()
        assertEquals(listOf(LogType.Shit), added.map { it.type })
        hold("İşedim, +1")
        assertEquals("nothing to ask", 2, added.size)
    }

    private fun suspicion(name: String, player: Player, type: LogType, by: String? = null, dark: Boolean = false) {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        compose.setContent { SicmatikTheme(dark) { Suspicion(player, Repeats.Earlier(LogEntry("x", player.id, "b", type, now), 3), by, {}, {}) } }
        compose.onNode(isDialog()).captureRoboImage("build/shots/$name.png")
    }
    @Test fun suspicionShit() = suspicion("suspicion", everyone[0], LogType.Shit)
    @Test fun suspicionPet() = suspicion("suspicion-pet", everyone[3], LogType.Shit, by = "Mert", dark = true)
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun suspicionEnglish() = suspicion("suspicion-en", everyone[0], LogType.Piss)

    private fun repeated() = state.copy(
        logs = state.logs + LogEntry("again", "b", "b", LogType.Shit, now - 7 * 60_000, onServer = true, doubted = true),
        reactions = mapOf("again" to listOf(Reaction("r1", "again", "a", "🤥"), Reaction("r2", "again", "c", "🤥"))),
    )
    @Test fun doubted() = shot("log-sheet-doubted") { Box(Modifier.padding(top = 24.dp)) { LogSheet(repeated(), repeated().logs.last(), {}, {}, {}, {}) } }
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun doubting() {
        var given: String? = null
        shot("log-sheet-friend-en") { Box(Modifier.padding(top = 24.dp)) { LogSheet(state, state.logs.first { it.id == "x1" }, {}, { given = it }, {}, {}) } }
        compose.onNodeWithText("🤥 Bullshit").performClick()
        assertEquals("🤥", given)
    }
    @Test fun homeRepeated() = shot("home-repeated") { Pages(repeated()) }
    @Test @Config(qualifiers = "en-rUS-w360dp-h1000dp-xhdpi") fun homeRepeatedEnglish() = shot("home-repeated-en", dark = true) { Pages(repeated()) }

    @Test fun choosingAPet() {
        var logged = ""
        compose.setContent {
            SicmatikTheme {
                Main(state(8), home = { padding, _ -> HomeScreen(state(8), { t, p -> logged = p.id; LogEntry("new", p.id, "a", t, now) }, {}, {}, {}, {}, padding) }, group = {})
            }
        }
        compose.onNode(hasText("Boncuk") and SemanticsMatcher.expectValue(SemanticsProperties.Selected, false)).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("build/shots/8-home-cat.png")
        compose.onNodeWithContentDescription("Boncuk işedi, +1").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("bo", logged)
    }

    // --- first screen ----------------------------------------------------------------

    @Composable private fun Hello(greeting: Greeting, task: Task = rememberTask(), retry: Boolean = false) = WelcomeScreen(greeting, task, {}, if (retry) ({}) else null)

    @Test fun welcome() = shot("welcome") { Hello(Greeting()) }
    @Test fun welcomeInvited() = shot("welcome-invited", dark = true) { Hello(Greeting(invited = true)) }
    @Test fun welcomeAgain() = shot("welcome-again") { Hello(Greeting(again = true, unsent = 3)) }
    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun welcomeEnglish() = shot("welcome-en") { Hello(Greeting()) }
    @Test fun welcomeFailed() = shot("welcome-failed") {
        Hello(Greeting(), rememberTask().also { it.error = R.string.no_connection }, retry = true)
    }

    // --- sheets ------------------------------------------------------------------------

    @Composable private fun Sheet(content: @Composable () -> Unit) = Box(Modifier.padding(top = 24.dp)) { content() }

    @Test fun myProfile() = shot("my-profile") {
        Sheet { ProfileSheet(everyone[0], { _, _, _ -> }, {}) { Mine() } }
    }
    @Test @Config(qualifiers = "tr-rTR-w393dp-h1900dp-xhdpi") fun myProfileLong() = shot("my-profile-long") {
        Sheet { ProfileSheet(everyone[0], { _, _, _ -> }, {}) { Mine() } }
    }
    @Composable private fun Mine() {
        PhoneSettings(PushPrefs(overtakes = false), true, {}, {}, {})
        AccountSettings({ byteArrayOf() }, {}, {})
    }

    @Test fun pet() = shot("pet") { Sheet { ProfileSheet(everyone[3], { _, _, _ -> }, {}, {}) } }
    @Test fun newPet() = shot("pet-new", dark = true) { Sheet { ProfileSheet(Player("", "", true, 0, "", 0, walks = false), { _, _, _ -> }, {}) } }

    @Test fun friend() = shot("player") { Sheet { Friend() } }
    @Test fun former() = shot("player-left") { Sheet { Friend(everyone[1].copy(leftAt = now)) } }
    @Test fun blocked() = shot("player-blocked", dark = true) { Sheet { Friend(blocked = true) } }

    @Composable private fun Friend(
        player: Player = everyone[1], blocked: Boolean = false, onPoke: suspend () -> Poke = { Poke.Sent },
        onBlock: suspend (Boolean) -> Unit = {}, onRemove: suspend () -> Unit = {}, onDone: () -> Unit = {},
    ) = FriendSheet(player, blocked, onPoke, {}, onBlock, onRemove, onDone)

    @Test fun blocking() {
        val blocked = mutableListOf<Boolean>()
        compose.setContent { SicmatikTheme { Box(Modifier.fillMaxSize().background(palette.background)) { Sheet { Friend(onBlock = { blocked += it }) } } } }
        compose.onNodeWithText("Engelle").performClick()
        compose.onRoot().captureRoboImage("build/shots/player-blocking.png")
        assertEquals("asks first", emptyList<Boolean>(), blocked)
        compose.onNodeWithText("Engelle").performClick()
        compose.waitForIdle()
        assertEquals(listOf(true), blocked)
    }

    @Test fun reporting() {
        var sent = ""
        compose.setContent {
            SicmatikTheme { Box(Modifier.fillMaxSize().background(palette.background)) { Sheet { ReportSheet(everyone[1].copy(photo = "x.jpg"), null, { reason, text -> sent = "${reason.wire} $text" }, {}, {}) } } }
        }
        compose.onNodeWithText("Gönder").assertIsNotEnabled()
        compose.onNodeWithText("Beni rahatsız ediyor").performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Durmadan yazıyor ")
        compose.onRoot().captureRoboImage("build/shots/report.png")
        compose.onNodeWithText("Gönder").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("harassment Durmadan yazıyor", sent)
        compose.onRoot().captureRoboImage("build/shots/report-sent.png")
        compose.onNodeWithText("Engelle").assertExists()
    }

    @Test fun reportingANote() = shot("report-note", dark = true) { Sheet { ReportSheet(everyone[1], state.logs.first { it.id == "x1" }, { _, _ -> }, null, {}) } }

    // --- agreeing ----------------------------------------------------------------------

    @Test fun consent() = shot("consent") { ConsentScreen(rememberTask(), false, {}, {}) }
    @Test fun consentChanged() = shot("consent-changed", dark = true) { ConsentScreen(rememberTask(), true, {}, {}) }

    @Test @Config(qualifiers = "en-rUS-w360dp-h700dp-xhdpi") fun consentSmallLargeText() {
        RuntimeEnvironment.setFontScale(1.3f)
        shot("consent-small-large-text") { ConsentScreen(rememberTask(), false, {}, {}) }
    }

    @Test fun agreeing() {
        var agreed = 0
        compose.setContent { SicmatikTheme { ConsentScreen(rememberTask(), false, { agreed++ }, {}) } }
        val boxes = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        boxes.assertCountEquals(2)
        val go = compose.onNodeWithText("Kabul et ve başla")
        for (i in 0..1) { boxes[i].assertIsOff(); go.assertIsNotEnabled(); boxes[i].performScrollTo().performClick() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("build/shots/consent-ticked.png")
        boxes[1].performClick(); go.assertIsNotEnabled(); boxes[1].performClick()
        go.performClick()
        assertEquals(1, agreed)
    }

    @Test fun removing() {
        var removed = 0
        var closed = 0
        compose.setContent {
            SicmatikTheme(true) { Box(Modifier.fillMaxSize().background(palette.background)) { Sheet { Friend(onRemove = { removed++; if (removed == 1) throw IOException() }, onDone = { closed++ }) } } }
        }
        compose.onNodeWithText("Gruptan çıkar").performClick()
        compose.onRoot().captureRoboImage("build/shots/player-removing.png")
        assertEquals("asks first", 0, removed)
        compose.onNodeWithText("Çıkar").performClick()
        compose.onNodeWithText("Olmadı. İnternetini kontrol edip tekrar dene.").assertExists()
        assertEquals("stays open when it failed", 0, closed)
        compose.onNodeWithText("Çıkar").performClick()
        compose.waitForIdle()
        assertEquals(2 to 1, removed to closed)
    }

    @Test fun joining() {
        var typed = ""
        compose.setContent {
            SicmatikTheme { Box(Modifier.fillMaxSize().background(palette.background)) { Sheet { JoinSheet(crew(4), "", { typed = it; throw ApiException(400, JSONObject("""{"data":{"group":{"code":"code_unknown"}}}""")) }, {}) } } }
        }
        compose.onNode(hasSetTextAction()).performTextInput("k7rw x4pm")
        compose.onNode(hasText("Katıl") and hasClickAction()).performClick()
        compose.onNodeWithText("Böyle bir kod yok. Değişmiş olabilir, arkadaşına sor.").assertExists()
        assertEquals("K7RW X4PM", typed)
        compose.onRoot().captureRoboImage("build/shots/join.png")
    }

    @Test fun joiningWithPets() = shot("join-pets") {
        val home = Crew.of(crew(1).group, "a", listOf(everyone[0], everyone[3], everyone[6]))!!
        Sheet { JoinSheet(home, "K7RWX4PM", {}, {}) }
    }

    @Test fun groupSettings() {
        var saved = ""
        compose.setContent {
            SicmatikTheme { Box(Modifier.fillMaxSize().background(palette.background)) { Sheet { GroupSettingsSheet(crew(4, "Üç Silahşor").group, now, { n, z -> saved = "$n $z" }, {}) } } }
        }
        compose.onRoot().captureRoboImage("build/shots/group-settings.png")
        val search = compose.onNode(hasSetTextAction() and hasText("Şehir ara"))
        search.performTextInput("new y")
        compose.onRoot().captureRoboImage("build/shots/group-settings-search.png")
        compose.onNodeWithText("New York (UTC-05:00)").performClick()
        compose.onNodeWithText("Kaydet").performClick()
        compose.waitForIdle()
        assertEquals("Üç Silahşor America/New_York", saved)
    }

    @Test fun poked() {
        compose.setContent {
            SicmatikTheme(true) { Box(Modifier.fillMaxSize().background(palette.background).padding(top = 24.dp)) { Friend() } }
        }
        compose.onNodeWithText("Dürt").performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithText("Dürtüldü!").assertExists()
        compose.onRoot().captureRoboImage("build/shots/poked.png")
    }

    @Test fun poking() {
        compose.setContent {
            SicmatikTheme { Box(Modifier.fillMaxSize().background(palette.background).padding(top = 24.dp)) { Friend(onPoke = { Poke.TooSoon(9_600) }) } }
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
