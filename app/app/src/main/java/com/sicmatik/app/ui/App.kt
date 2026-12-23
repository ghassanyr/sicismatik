package com.sicmatik.app.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.pm.PackageManager
import android.os.Build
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
import com.sicmatik.app.data.Repository
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.ui.components.Effects
import com.sicmatik.app.ui.components.EffectsLayer
import com.sicmatik.app.ui.components.LocalEffects
import com.sicmatik.app.ui.components.LocalPhotos
import com.sicmatik.app.ui.components.PhotoStore
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.crowns.CrownsScreen
import com.sicmatik.app.ui.home.HomeScreen
import com.sicmatik.app.ui.home.LogSheet
import com.sicmatik.app.ui.profile.PhoneSettings
import com.sicmatik.app.ui.profile.PlayerSheet
import com.sicmatik.app.ui.profile.WhoAreYou
import com.sicmatik.app.ui.stats.StatsScreen
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.PillShape
import com.sicmatik.app.ui.theme.palette
import com.sicmatik.app.widget.SicmatikWidgetReceiver
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the screens draw. Plain data, so they can be shown without a server or a database. */
@Immutable
data class AppState(
    val players: List<Player>,
    /** Without deleted ones. */
    val logs: List<LogEntry>,
    /** By log. */
    val reactions: Map<String, List<Reaction>>,
    val me: String?,
    val live: Boolean,
    val now: Long,
)

@Composable
fun App(repository: Repository, photos: PhotoStore) {
    val ready by repository.ready.collectAsStateWithLifecycle()
    val players by repository.players.collectAsStateWithLifecycle()
    val allLogs by repository.logs.collectAsStateWithLifecycle()
    val allReactions by repository.reactions.collectAsStateWithLifecycle()
    val me by repository.me.collectAsStateWithLifecycle()
    val live by repository.live.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000)
        }
    }
    if (!ready) return

    val logs = remember(allLogs) { allLogs.values.filter { !it.deleted } }
    val reactions = remember(allReactions) { allReactions.values.filter { !it.deleted }.groupBy { it.logId } }
    // A log made this minute is newer than the minute clock.
    val state = AppState(players, logs, reactions, me, live, maxOf(now, logs.maxOfOrNull { it.at }?.coerceAtMost(System.currentTimeMillis()) ?: 0))
    val scope = rememberCoroutineScope()
    var openLog by remember { mutableStateOf<LogEntry?>(null) }
    var openPlayer by remember { mutableStateOf<Player?>(null) }

    CompositionLocalProvider(LocalPhotos provides photos) {
        if (me == null || players.isEmpty()) {
            var failed by remember { mutableStateOf(false) }
            fun load() = scope.launch { failed = false; failed = !repository.sync() }
            LaunchedEffect(Unit) { load() }
            WhoAreYou(players, failed, onRetry = { load() }) { if (it.isFree) openPlayer = it else repository.choosePlayer(it.id) }
        } else {
            AskForNotifications(repository)
            Main(
                state,
                home = { padding ->
                    HomeScreen(
                        state,
                        onAdd = { type, player -> repository.add(type, player.id) },
                        onUndo = { entry -> repository.change(entry.id) { it.copy(deleted = true) } },
                        onOpenLog = { openLog = it },
                        onOpenPlayer = { openPlayer = it },
                        contentPadding = padding,
                    )
                },
            )
        }

        openLog?.let { opened ->
            // Edited as a draft and saved once, when the sheet closes.
            var draft by remember(opened.id) { mutableStateOf(allLogs[opened.id] ?: opened) }
            var deleted by remember(opened.id) { mutableStateOf(false) }
            fun save() {
                val original = allLogs[opened.id] ?: return
                if (deleted) {
                    repository.change(opened.id) { it.copy(deleted = true) }
                } else if (!sameDetails(draft, original)) {
                    repository.change(opened.id) {
                        it.copy(at = draft.at, rating = draft.rating, size = draft.size, durationSeconds = draft.durationSeconds, note = draft.note.trim())
                    }
                }
            }
            Sheet(onClosed = { save(); openLog = null }) { close ->
                LogSheet(
                    state, draft,
                    onChange = { draft = it },
                    onReact = { repository.react(opened.id, it) },
                    onDelete = { deleted = true; close() },
                )
            }
        }

        openPlayer?.let { opened ->
            val player = players.find { it.id == opened.id } ?: opened
            val choosing = me == null
            Sheet(onClosed = { openPlayer = null }) { close ->
                PlayerSheet(
                    player, isMe = player.id == me,
                    onSave = { name, photo ->
                        repository.updatePlayer(player.id, name, photo)
                        if (choosing) repository.choosePlayer(player.id)
                    },
                    onBecome = { repository.choosePlayer(player.id); close() },
                    onDone = close,
                    onPoke = if (choosing) null else { { repository.poke(player.id) } },
                    extra = {
                        if (player.id == me) {
                            val prefs by repository.pushPrefs.collectAsStateWithLifecycle()
                            val context = LocalContext.current
                            val widgets = remember { GlanceAppWidgetManager(context) }
                            val canPin = remember { AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true }
                            PhoneSettings(
                                prefs, dogName = players.find { it.isDog }?.name, repository::setPushPrefs,
                                onAddWidget = if (!canPin) null else {
                                    { scope.launch { widgets.requestPinGlanceAppWidget(SicmatikWidgetReceiver::class.java) } }
                                },
                            )
                        }
                    },
                )
            }
        }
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
    a.at == b.at && a.rating == b.rating && a.size == b.size && a.durationSeconds == b.durationSeconds && a.note.trim() == b.note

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

@Composable
fun Main(
    state: AppState,
    home: @Composable (PaddingValues) -> Unit,
    pager: PagerState = rememberPagerState { 3 },
) {
    val effects = remember { Effects() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val padding = PaddingValues(
        top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding() + 84.dp,
    )
    CompositionLocalProvider(LocalEffects provides effects) {
        Box(Modifier.fillMaxSize().background(palette.background)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
                when (page) {
                    0 -> home(padding)
                    1 -> StatsScreen(state, padding)
                    else -> CrownsScreen(state, padding)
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
    val tabs = listOf(R.drawable.ic_home to R.string.home, R.drawable.ic_stats to R.string.stats, R.drawable.ic_crown_solid to R.string.crowns)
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
                    .width(76.dp).height(50.dp)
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
