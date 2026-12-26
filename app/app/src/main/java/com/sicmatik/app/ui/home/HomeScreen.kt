package com.sicmatik.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Repeats
import com.sicmatik.app.domain.Scoring
import com.sicmatik.app.domain.stars
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.LocalEffects
import com.sicmatik.app.ui.components.LogButton
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.PillShape
import com.sicmatik.app.ui.theme.palette
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FEED_DAYS = 14
private const val UNDO_MILLIS = 6_000

@Composable
fun HomeScreen(
    state: AppState,
    onAdd: (LogType, Player) -> LogEntry,
    onUndo: (LogEntry) -> Unit,
    onOpenLog: (LogEntry) -> Unit,
    onOpenPlayer: (Player) -> Unit,
    onGroup: () -> Unit,
    contentPadding: PaddingValues,
    /** What logging this now would repeat. */
    earlier: (LogType, Player) -> Repeats.Earlier? = { _, _ -> null },
) {
    val effects = LocalEffects.current
    val crew = state.crew
    val weeks = crew.weeks
    val week = weeks.startOf(state.now)
    val flying = effects.inFlight.toSet()
    val standings = remember(crew, state.logs, week, flying) {
        Scoring.week(crew.everyone, state.logs.filter { it.id !in flying }, weeks, week)
    }
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(state.now).atZone(zone).toLocalDate()
    val days = remember(state.logs, today) {
        val from = today.minusDays(FEED_DAYS.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        state.logs.filter { it.at >= from }
            .sortedByDescending { it.at }
            .groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
            .toList()
    }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val target = crew.pets.find { it.id == chosen } ?: crew.self
    var justLogged by remember { mutableStateOf<LogEntry?>(null) }
    val marks = remember(crew, state.logs) { Repeats.marks(state.logs, crew.everyone) }
    var suspect by remember { mutableStateOf<Suspect?>(null) }
    val list = rememberLazyListState()

    fun log(type: LogType, player: Player, from: LayoutCoordinates?) {
        val entry = onAdd(type, player)
        justLogged = entry
        if (from != null) {
            effects.splat(type, from)
            effects.fly(entry.id, type, from, player.id)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("top") { TopBar(state, weeks.endMillis(week)) }
            item("podium") { Podium(standings, state.me, onOpenPlayer) }
            item("buttons") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (crew.pets.isNotEmpty()) WhoSwitch(listOf(crew.self) + crew.pets, target, crew.me) { chosen = it.id }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (type in LogType.entries) {
                            LogButton(
                                type = type,
                                title = when {
                                    target.isPet -> didIt(target.name, type)
                                    type == LogType.Shit -> stringResource(R.string.i_shit)
                                    else -> stringResource(R.string.i_pissed)
                                },
                                onLogged = { from ->
                                    val before = earlier(type, target)
                                    if (before == null) log(type, target, from) else suspect = Suspect(target, before, from)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            if (standings.size > MOST_COLUMNS) item("others") { Others(standings, state.me, onOpenPlayer) }
            if (crew.people.size == 1) item("alone") { Alone(onGroup) }
            if (days.isEmpty()) item("empty") { EmptyFeed() }
            for ((day, entries) in days) {
                item("day-$day") {
                    Text(
                        dayName(day, today),
                        style = MaterialTheme.typography.titleLarge, color = palette.text,
                        modifier = Modifier.animateItem(placementSpec = Motion.glide()).padding(start = 6.dp, top = 12.dp).semantics { heading() },
                    )
                }
                items(entries, key = { it.id }) { entry ->
                    val player = crew.find(entry.playerId) ?: return@items
                    FeedRow(
                        entry, player,
                        loggedBy = crew.find(entry.byId),
                        reactions = state.reactions[entry.id].orEmpty().map { it.emoji }.filter { it.isNotEmpty() },
                        stars = state.reactions[entry.id]?.stars(),
                        mark = marks[entry.id],
                        onClick = { onOpenLog(entry) },
                        modifier = Modifier.animateItem(
                            fadeInSpec = tween(260), placementSpec = Motion.glide(), fadeOutSpec = tween(180),
                        ),
                    )
                }
            }
        }

        UndoBar(
            justLogged,
            crew.everyone,
            onUndo = { onUndo(it); justLogged = null },
            onDetails = { onOpenLog(it); justLogged = null },
            onTimeout = { justLogged = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding() + 12.dp, start = 16.dp, end = 16.dp),
        )
    }

    suspect?.let { (player, before, from) ->
        Suspicion(
            player, before,
            loggedBy = crew.find(before.log.byId)?.takeIf { it.id != crew.me }?.name,
            onLog = { suspect = null; log(before.log.type, player, from) },
            onCancel = { suspect = null },
        )
    }
}

/** Held, but not logged yet. [from] is the button. */
private data class Suspect(val player: Player, val before: Repeats.Earlier, val from: LayoutCoordinates?)

@Composable
private fun TopBar(state: AppState, weekEnd: Long) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge, color = palette.text,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        val waiting = state.logs.count { it.rev > 0 }
        AnimatedVisibility(!state.live, enter = fadeIn(tween(200, delayMillis = 1500)), exit = fadeOut()) {
            Row(
                Modifier.padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(painterResource(R.drawable.ic_cloud_off), stringResource(R.string.offline), Modifier.size(18.dp), tint = palette.faint)
                if (waiting > 0) Text("$waiting", style = MaterialTheme.typography.labelLarge, color = palette.faint)
            }
        }
        val hours = ((weekEnd - state.now) / 3_600_000L).toInt().coerceAtLeast(0)
        Text(
            when {
                hours >= 24 -> pluralStringResource(R.plurals.days_left, hours / 24, hours / 24)
                hours >= 1 -> pluralStringResource(R.plurals.hours_left, hours, hours)
                else -> stringResource(R.string.last_hour)
            },
            style = MaterialTheme.typography.labelLarge, color = palette.onPiss,
            modifier = Modifier.clip(PillShape).background(palette.piss).padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}

/** You, or one of the pets. With more than two of them there is only room for faces. */
@Composable
private fun WhoSwitch(choices: List<Player>, chosen: Player, me: String, onChange: (Player) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(PillShape).background(palette.line).padding(5.dp),
    ) {
        val slot = maxWidth / choices.size
        val x by animateDpAsState(slot * choices.indexOf(chosen), Motion.glide(), label = "who")
        Box(Modifier.offset { IntOffset(x.roundToPx(), 0) }.width(slot).height(46.dp).clip(PillShape).background(palette.raised))
        Row {
            for (player in choices) {
                val name = if (player.id == me) stringResource(R.string.me) else player.name
                val withName = choices.size <= 3
                Row(
                    Modifier.weight(1f).height(46.dp).squishy { onChange(player) }.semantics {
                        selected = player == chosen
                        if (!withName) contentDescription = name
                    }.padding(horizontal = if (withName) 8.dp else 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(player, 32.dp)
                    if (withName) {
                        Text(name, style = MaterialTheme.typography.labelLarge, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Racing against nobody is no fun. */
@Composable
private fun Alone(onGroup: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.alone_title), style = MaterialTheme.typography.titleLarge, color = palette.text)
            Text(stringResource(R.string.alone_text), style = MaterialTheme.typography.bodyMedium, color = palette.faint)
            Pill(onGroup, Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Icon(painterResource(R.drawable.ic_group), null, Modifier.size(20.dp))
                Text(stringResource(R.string.alone_button))
            }
        }
    }
}

@Composable
private fun EmptyFeed() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(painterResource(R.drawable.ic_poop), null, Modifier.size(72.dp))
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleLarge, color = palette.text, textAlign = TextAlign.Center)
        Text(stringResource(R.string.empty_text), style = MaterialTheme.typography.bodyMedium, color = palette.faint, textAlign = TextAlign.Center)
    }
}

/** Shown for a few seconds after logging. The background empties like a timer. */
@Composable
private fun UndoBar(
    entry: LogEntry?,
    players: List<Player>,
    onUndo: (LogEntry) -> Unit,
    onDetails: (LogEntry) -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier,
) {
    var last by remember { mutableStateOf(entry) }
    if (entry != null) last = entry
    val left = remember { Animatable(1f) }
    LaunchedEffect(entry?.id) {
        if (entry == null) return@LaunchedEffect
        left.snapTo(1f)
        launch { left.animateTo(0f, tween(UNDO_MILLIS, easing = LinearEasing)) }
        delay(UNDO_MILLIS.toLong()) // on its own, so it takes as long with animations turned off
        onTimeout()
    }
    AnimatedVisibility(
        entry != null, modifier,
        enter = slideInVertically(Motion.bouncy()) { it * 2 } + fadeIn(),
        exit = slideOutVertically(Motion.glide()) { it * 2 } + fadeOut(),
    ) {
        val shown = last ?: return@AnimatedVisibility
        val track = palette.text
        val fill = palette.faint
        Row(
            Modifier
                .fillMaxWidth()
                .clip(PillShape)
                .drawBehind {
                    drawRect(track)
                    drawRect(fill, size = Size(size.width * left.value, size.height), alpha = 0.35f)
                }
                .padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.logged, players.find { it.id == shown.playerId }?.name.orEmpty(), shown.type.points),
                color = palette.background, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Pill({ onDetails(shown) }, color = palette.background.copy(alpha = 0.16f), ink = palette.background) { Text(stringResource(R.string.details)) }
            Pill({ onUndo(shown) }, selected = true) { Text(stringResource(R.string.undo)) }
        }
    }
}
