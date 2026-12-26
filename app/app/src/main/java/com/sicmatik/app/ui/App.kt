package com.sicmatik.app.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sicmatik.app.R
import com.sicmatik.app.SicmatikApp
import com.sicmatik.app.data.ApiException
import com.sicmatik.app.data.GoogleIdentity
import com.sicmatik.app.data.Repository
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.ui.components.Effects
import com.sicmatik.app.ui.components.EffectsLayer
import com.sicmatik.app.ui.components.LocalEffects
import com.sicmatik.app.ui.components.LocalPhotos
import com.sicmatik.app.ui.components.rememberTask
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.crowns.CrownsScreen
import com.sicmatik.app.ui.group.GroupScreen
import com.sicmatik.app.ui.group.GroupSettingsSheet
import com.sicmatik.app.ui.group.JoinSheet
import com.sicmatik.app.ui.home.HomeScreen
import com.sicmatik.app.ui.home.LogSheet
import com.sicmatik.app.ui.map.LocalTiles
import com.sicmatik.app.ui.map.PinPicker
import com.sicmatik.app.ui.map.PinWarning
import com.sicmatik.app.ui.map.PlacesMap
import com.sicmatik.app.ui.profile.AccountSettings
import com.sicmatik.app.ui.profile.FriendSheet
import com.sicmatik.app.ui.profile.PhoneSettings
import com.sicmatik.app.ui.profile.ProfileSheet
import com.sicmatik.app.ui.profile.ReportButton
import com.sicmatik.app.ui.profile.ReportSheet
import com.sicmatik.app.ui.stats.StatsScreen
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.PillShape
import com.sicmatik.app.ui.theme.palette
import com.sicmatik.app.ui.welcome.ConsentScreen
import com.sicmatik.app.ui.welcome.Greeting
import com.sicmatik.app.ui.welcome.WelcomeScreen
import com.sicmatik.app.widget.ScoreWidgetReceiver
import com.sicmatik.app.widget.SicmatikWidgetReceiver
import java.io.IOException
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the screens draw. Plain data, so they can be shown without a server or a database. */
@Immutable
data class AppState(
    val crew: Crew,
    /** Of this group, without deleted ones. */
    val logs: List<LogEntry>,
    /** Everything you ever logged, in earlier groups as well. */
    val mine: List<LogEntry>,
    /** By log. */
    val reactions: Map<String, List<Reaction>>,
    val live: Boolean,
    val now: Long,
) {
    val me get() = crew.me

    /** What you logged yourself, also for a pet. */
    val byMe by lazy { (mine + logs.filter { it.byId == me }).distinctBy { it.id } }

    companion object {
        fun of(crew: Crew, logs: Collection<LogEntry>, reactions: Map<String, List<Reaction>>, live: Boolean, now: Long): AppState {
            val here = crew.everyone.mapTo(HashSet()) { it.id }
            val kept = logs.filter { !it.deleted }
            return AppState(crew, kept.filter { it.playerId in here }.map(crew::shown), crew.mine(kept), reactions.mapValues { crew.shown(it.value) }, live, now)
        }
    }
}

@Composable
fun App(app: SicmatikApp) {
    val repository = app.repository
    val ready by repository.ready.collectAsStateWithLifecycle()
    val signedIn by repository.signedIn.collectAsStateWithLifecycle()
    val agreed by repository.agreed.collectAsStateWithLifecycle()
    val crew by repository.crew.collectAsStateWithLifecycle()
    if (!ready) return
    val known = crew
    CompositionLocalProvider(LocalPhotos provides app.photos, LocalTiles provides app.tiles) {
        when {
            !signedIn || known == null -> Welcome(app, signedIn, wasHere = known != null)
            !agreed -> NewTerms(repository)
            else -> Game(app, known)
        }
    }
}

@Composable
private fun NewTerms(repository: Repository) {
    val task = rememberTask()
    ConsentScreen(
        task, changed = true,
        onAgree = { task.run { repository.agree() } },
        onCancel = { task.run(R.string.sign_out_failed) { repository.signOut() } },
    )
}

@Composable
private fun Welcome(app: SicmatikApp, signedIn: Boolean, wasHere: Boolean) {
    val repository = app.repository
    val task = rememberTask()
    val activity = LocalActivity.current
    val invite by app.invite.collectAsStateWithLifecycle()
    val logs by repository.logs.collectAsStateWithLifecycle()
    fun fetch() = task.run(R.string.no_connection) { if (!repository.sync()) throw IOException("nothing fetched") }
    LaunchedEffect(Unit) { if (signedIn) fetch() }

    // Someone new, who still has to agree. Until they do, only this screen knows about them.
    var newcomer by remember { mutableStateOf<GoogleIdentity?>(null) }
    suspend fun enter(who: GoogleIdentity, agreed: Boolean) {
        try {
            repository.signIn(who.idToken, who.name, agreed)
        } catch (e: ApiException) {
            newcomer = if (e.needsTerms && !agreed) who else null
            if (newcomer == null) throw e
        }
    }
    newcomer?.let { who ->
        ConsentScreen(
            task, changed = false,
            onAgree = { task.run(R.string.sign_in_failed) { enter(who, agreed = true) } },
            onCancel = { newcomer = null; task.error = null },
        )
        return
    }
    WelcomeScreen(
        Greeting(invited = invite != null, again = wasHere, unsent = logs.values.count { it.rev > 0 }), task,
        onSignIn = {
            task.run(R.string.sign_in_failed) { activity?.let { app.google.ask(it) }?.let { enter(it, agreed = false) } }
        },
        onRetry = if (signedIn) ::fetch else null,
    )
}

/** What the sheet over the screen is about. */
private sealed interface Open {
    data class Log(val entry: LogEntry) : Open
    data class Who(val player: Player) : Open
    data object NewPet : Open
    data object GroupSettings : Open
    data class Join(val code: String) : Open

    /** [entry] when it is about what someone wrote. */
    data class Report(val player: Player, val entry: LogEntry? = null) : Open
}

@Composable
private fun Game(app: SicmatikApp, crew: Crew) {
    val repository = app.repository
    val allLogs by repository.logs.collectAsStateWithLifecycle()
    val allReactions by repository.reactions.collectAsStateWithLifecycle()
    val live by repository.live.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000)
        }
    }
    val reactions = remember(allReactions) { allReactions.values.filter { !it.deleted }.groupBy { it.logId } }
    val state = remember(crew, allLogs, reactions, live, now) {
        // A log made this minute is newer than the minute clock.
        val newest = allLogs.values.maxOfOrNull { it.at }?.coerceAtMost(System.currentTimeMillis()) ?: 0
        AppState.of(crew, allLogs.values, reactions, live, maxOf(now, newest))
    }
    var open by remember { mutableStateOf<Open?>(null) }
    var map by remember { mutableStateOf<OpenMap?>(null) }
    val invite by app.invite.collectAsStateWithLifecycle()
    LaunchedEffect(invite) {
        invite?.let { open = Open.Join(it) }
        app.invite.value = null
    }

    AskForNotifications(repository)
    Main(
        state,
        home = { padding, toGroup ->
            HomeScreen(
                state,
                earlier = repository::earlier,
                onAdd = { type, player -> repository.add(type, player.id) },
                onUndo = { entry -> repository.change(entry.id) { it.copy(deleted = true) } },
                onOpenLog = { open = Open.Log(it) },
                onOpenPlayer = { open = Open.Who(it) },
                onGroup = toGroup,
                contentPadding = padding,
            )
        },
        group = { padding ->
            GroupScreen(
                crew,
                onOpenPlayer = { open = Open.Who(it) },
                onAddPet = { open = Open.NewPet },
                onSettings = { open = Open.GroupSettings },
                onJoin = { open = Open.Join("") },
                onNewCode = repository::newInviteCode,
                onLeave = repository::leave,
                contentPadding = padding,
            )
        },
        onMap = { map = OpenMap(null) },
    )

    fun closed() { open = null }
    when (val opened = open) {
        null -> Unit
        is Open.Log -> key(opened.entry.id) {
            OpenLog(repository, state, allLogs, opened.entry, onReport = { player, entry -> open = Open.Report(player, entry) }, onMap = { map = OpenMap(it) }, ::closed)
        }
        is Open.Who -> Sheet(::closed) { close ->
            val player = crew.find(opened.player.id) ?: opened.player
            OpenPlayer(repository, crew, player, onReport = { open = Open.Report(player) }, close)
        }
        is Open.Report -> key(opened) {
            Sheet(::closed) { close ->
                val (player, entry) = opened
                ReportSheet(
                    player, entry,
                    onSend = { reason, text -> repository.report(player.id, entry?.id, reason.wire, text) },
                    onBlock = if (player.user.isEmpty() || crew.isBlocked(player)) null else { { repository.block(player.id, true) } },
                    onDone = close,
                )
            }
        }
        Open.NewPet -> Sheet(::closed) { close ->
            ProfileSheet(Player("", "", isPet = true, color = 0, photo = "", position = 0, walks = true), repository::addPet, close)
        }
        Open.GroupSettings -> Sheet(::closed) { close -> GroupSettingsSheet(crew.group, state.now, repository::updateGroup, close) }
        is Open.Join -> key(opened.code) { Sheet(::closed) { close -> JoinSheet(crew, opened.code, repository::join, close) } }
    }
    // After the sheets, so it comes on top of them.
    map?.let { (at) -> PlacesMap(state, at, onOpenLog = { map = null; open = Open.Log(it) }, onClose = { map = null }) }
}

/** The map of all places, opened on the one that has [at]. */
private data class OpenMap(val at: Pin?)

@Composable
private fun OpenLog(
    repository: Repository, state: AppState, allLogs: Map<String, LogEntry>, opened: LogEntry,
    onReport: (Player, LogEntry) -> Unit, onMap: (Pin?) -> Unit, onClosed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var warning by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    // Edited as a draft and saved once, when the sheet closes.
    var draft by remember(opened.id) { mutableStateOf(state.crew.shown(allLogs[opened.id] ?: opened)) }
    var deleted by remember(opened.id) { mutableStateOf(false) }
    fun save() {
        val original = allLogs[opened.id]?.let(state.crew::shown) ?: return
        if (deleted) {
            repository.change(opened.id) { it.copy(deleted = true) }
        } else if (!sameDetails(draft, original)) {
            repository.change(opened.id) { it.edited(original, draft) }
        }
    }
    Sheet(onClosed = { save(); onClosed() }) { close ->
        LogSheet(
            state, draft,
            onChange = { draft = it },
            onReact = { repository.react(opened.id, it) },
            onReport = { state.crew.find(opened.playerId)?.let { onReport(it, state.crew.shown(allLogs[opened.id] ?: opened)) } },
            onDelete = { deleted = true; close() },
            onRate = { repository.rate(opened.id, it) },
            onPin = { scope.launch { if (repository.did(FIRST_PIN)) picking = true else warning = true } },
            onMap = { onMap(draft.pin) },
        )
    }
    if (warning) PinWarning(
        onGo = { warning = false; picking = true; scope.launch { repository.firstTime(FIRST_PIN) } },
        onCancel = { warning = false },
    )
    if (picking) PinPicker(
        draft.pin, near = state.byMe.filter { it.pin != null }.maxByOrNull { it.at }?.pin,
        onPut = { draft = draft.copy(pin = it); picking = false },
        onClose = { picking = false },
    )
}

@Composable
private fun OpenPlayer(repository: Repository, crew: Crew, player: Player, onReport: () -> Unit, close: () -> Unit) {
    val isMe = player.id == crew.me
    if (!isMe && !(player.isPet && !player.hasLeft)) {
        FriendSheet(
            player, crew.isBlocked(player),
            onPoke = { repository.poke(player.id) },
            onReport = onReport,
            onBlock = { repository.block(player.id, it) },
            onRemove = { repository.remove(player.id) },
            onDone = close,
        )
        return
    }
    ProfileSheet(
        player,
        onSave = { name, photo, walks -> repository.updatePlayer(player, name, photo, walks) },
        onDone = close,
        onRemove = if (isMe) null else { { repository.remove(player.id) } },
    ) {
        if (!isMe) {
            if (crew.people.size > 1) ReportButton(onReport)
            return@ProfileSheet
        }
        val prefs by repository.pushPrefs.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val widgets = remember { GlanceAppWidgetManager(context) }
        val canPin = remember { AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true }
        PhoneSettings(
            prefs, hasWalks = crew.pets.any { it.walks }, repository::setPushPrefs,
            onAddWidget = if (!canPin) null else {
                { scope.launch { widgets.requestPinGlanceAppWidget(SicmatikWidgetReceiver::class.java) } }
            },
            onAddScores = if (!canPin) null else {
                { scope.launch { widgets.requestPinGlanceAppWidget(ScoreWidgetReceiver::class.java) } }
            },
        )
        AccountSettings(repository::myData, repository::signOut, repository::deleteAccount)
    }
}

/** Once, as soon as you are in. After that it is up to the switches in your profile. */
@Composable
private fun AskForNotifications(repository: Repository) {
    if (Build.VERSION.SDK_INT < 33) return
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted && repository.firstTime("ask_notifications")) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

private fun sameDetails(a: LogEntry, b: LogEntry) =
    a.at == b.at && a.rating == b.rating && a.size == b.size && a.durationSeconds == b.durationSeconds &&
        a.note.trim() == b.note && a.place.trim() == b.place && a.pin == b.pin

private const val FIRST_PIN = "pin"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onClosed: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onClosed, sheetState = sheet,
        containerColor = palette.background, contentColor = palette.text,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
    ) {
        content { scope.launch { sheet.hide(); onClosed() } }
    }
}

const val TABS = 4

@Composable
fun Main(
    state: AppState,
    home: @Composable (PaddingValues, toGroup: () -> Unit) -> Unit,
    group: @Composable (PaddingValues) -> Unit,
    onMap: () -> Unit = {},
    pager: PagerState = rememberPagerState { TABS },
) {
    val scope = rememberCoroutineScope()
    val effects = remember { Effects() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val padding = PaddingValues(
        top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding() + 84.dp,
    )
    CompositionLocalProvider(LocalEffects provides effects) {
        Box(Modifier.fillMaxSize().background(palette.background)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
                when (page) {
                    0 -> home(padding) { scope.launch { pager.animateScrollToPage(TABS - 1, animationSpec = Motion.glide()) } }
                    1 -> StatsScreen(state, padding, onMap)
                    2 -> CrownsScreen(state, padding)
                    else -> group(padding)
                }
            }
            TabBar(pager, Modifier.align(Alignment.BottomCenter).padding(bottom = insets.calculateBottomPadding() + 12.dp))
            EffectsLayer(effects)
        }
    }
}

/** Floating tabs. The marker stretches between them as you swipe, like something thick. */
@Composable
private fun TabBar(pager: PagerState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val tabs = listOf(R.drawable.ic_home to R.string.home, R.drawable.ic_stats to R.string.stats, R.drawable.ic_crown_solid to R.string.crowns, R.drawable.ic_group to R.string.group)
    val marker = palette.piss
    Row(
        modifier
            .shadow(14.dp, PillShape, ambientColor = palette.shitDeep, spotColor = palette.shitDeep)
            .background(palette.raised, PillShape)
            .padding(7.dp)
            .drawBehind {
                val slot = size.width / tabs.size
                val at = pager.currentPage + pager.currentPageOffsetFraction
                val away = (at - at.toInt()).let { if (it > 0.5f) 1 - it else it } * 2 // 0 on a tab, 1 halfway
                val width = slot * (1f + away * 0.45f)
                val height = size.height * (1f - away * 0.22f)
                drawRoundRect(
                    marker,
                    Offset(slot * (at + 0.5f) - width / 2, (size.height - height) / 2),
                    Size(width, height), CornerRadius(height / 2),
                )
            },
    ) {
        tabs.forEachIndexed { index, (icon, label) ->
            Box(
                Modifier
                    .width(72.dp).height(50.dp)
                    .squishy { scope.launch { pager.animateScrollToPage(index, animationSpec = Motion.glide()) } }
                    .semantics { role = Role.Tab; selected = pager.currentPage == index },
                contentAlignment = Alignment.Center,
            ) {
                val near = 1f - (pager.currentPage + pager.currentPageOffsetFraction - index).absoluteValue.coerceAtMost(1f)
                Icon(painterResource(icon), stringResource(label), Modifier.size(25.dp), tint = lerp(palette.faint, palette.onPiss, near))
            }
        }
    }
}
