package com.sicmatik.app.ui.home

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Places
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.TextArea
import com.sicmatik.app.ui.components.rememberHaptics
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.map.StillMap
import com.sicmatik.app.ui.profile.ReportButton
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.palette
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** The server takes only these, see rules.js. */
private val Reactions = listOf("👏", "😂", "🔥", "🤢", "👑", "💀")
private val Minutes = listOf(1, 3, 5, 10, 20, 30, 45)
private const val NOTE_LIMIT = 140
private const val PLACE_LIMIT = 60
private const val USUAL_PLACES = 4
private const val OLDEST = 48 * 3_600_000L

/** Everything about one log. You can change your own and a pet's, and react to the rest. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogSheet(
    state: AppState,
    entry: LogEntry,
    onChange: (LogEntry) -> Unit,
    onReact: (String?) -> Unit,
    onReport: () -> Unit,
    onDelete: () -> Unit,
    /** Gives the place stars, 0 takes them away. */
    onRate: (Int) -> Unit = {},
    /** Puts it on the map, or changes that. */
    onPin: () -> Unit = {},
    /** Shows where it is among the other places. */
    onMap: () -> Unit = {},
) {
    val player = state.crew.find(entry.playerId) ?: return
    val editable = player.id == state.me || (player.isPet && !player.hasLeft)
    // Someone else wrote something here. For a pet that can be anyone in the group.
    val reportable = remember(entry.id) { (entry.note.isNotEmpty() || entry.hasPlace) && entry.byId != state.me }
    val haptics = rememberHaptics()
    var editingTime by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(state.now).atZone(zone).toLocalDate()
    val day = Instant.ofEpochMilli(entry.at).atZone(zone).toLocalDate()

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
            .padding(bottom = 20.dp)
            .navigationBarsPadding()
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Avatar(player, 60.dp)
            Column(Modifier.weight(1f)) {
                Text(didIt(player.name.ifBlank { stringResource(R.string.nameless) }, entry.type), style = MaterialTheme.typography.headlineMedium, color = palette.text)
                val by = state.crew.find(entry.byId)?.takeIf { it.id != player.id }
                Text(
                    listOfNotNull(dayName(day, today), clock(entry.at), by?.let { stringResource(R.string.logged_by, it.name) }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = palette.faint,
                )
            }
            Image(painterResource(if (entry.type == LogType.Shit) R.drawable.ic_poop else R.drawable.ic_drop), null, Modifier.size(44.dp))
        }

        val reactions = state.reactions[entry.id].orEmpty()
        ReactionRow(state, reactions, onReact = { haptics.tick(); onReact(it) })
        // From the state, because it can change while this is open.
        val saved = state.logs.find { it.id == entry.id } ?: entry
        val canDoubt = state.crew.canDoubt(entry, state.now)
        if (canDoubt || saved.doubted) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canDoubt) {
                    val on = reactions.any { it.playerId == state.me && it.emoji == Crew.DOUBT }
                    Pill({ haptics.tick(); onReact(Crew.DOUBT.takeIf { !on }) }, Modifier.fillMaxWidth(), selected = on) {
                        Text("${Crew.DOUBT} ${stringResource(R.string.doubt)}")
                    }
                }
                Text(
                    stringResource(if (saved.doubted) R.string.doubted else R.string.doubt_hint),
                    style = MaterialTheme.typography.bodyMedium, color = if (saved.doubted) palette.alert else palette.faint,
                )
            }
        }

        val canRate = state.crew.canRate(saved)
        if (canRate || (saved.hasPlace && !editable)) {
            Section(place(saved, null)) {
                // What you can change is further down, with its own map.
                if (!editable) saved.pin?.let { StillMap(it, stringResource(R.string.places_map), onMap) }
                if (canRate) Stars(reactions.find { it.playerId == state.me }?.stars ?: 0) { haptics.tick(); onRate(it) }
                GivenStars(state, reactions)
            }
        }

        if (!editable) {
            details(entry).takeIf { it.isNotEmpty() }?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = palette.text)
            }
            if (reportable) ReportButton(onReport)
            return@Column
        }

        Section(stringResource(R.string.rating)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (n in 1..5) {
                    val on = n <= entry.rating
                    val scale by animateFloatAsState(if (on) 1f else 0.82f, Motion.bouncy(), label = "rating")
                    Box(
                        Modifier
                            .size(52.dp)
                            .squishy { haptics.tick(); onChange(entry.copy(rating = if (entry.rating == n) 0 else n)) }
                            .semantics { selected = on; contentDescription = "$n/5" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painterResource(if (entry.type == LogType.Shit) R.drawable.ic_poop else R.drawable.ic_drop), null,
                            Modifier.size(42.dp).graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (on) 1f else 0.28f },
                        )
                    }
                }
            }
        }
        Section(stringResource(R.string.size)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (size in LogSize.entries) {
                    Pill({ haptics.tick(); onChange(entry.copy(size = size.takeIf { it != entry.size })) }, selected = entry.size == size) {
                        Text(size.label())
                    }
                }
            }
        }
        Section(stringResource(R.string.duration)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (minutes in Minutes) {
                    val on = entry.durationSeconds == minutes * 60
                    Pill({ haptics.tick(); onChange(entry.copy(durationSeconds = if (on) 0 else minutes * 60)) }, selected = on) {
                        Text(stringResource(R.string.minutes, minutes))
                    }
                }
            }
        }
        Section(stringResource(R.string.place)) {
            TextArea(entry.place, stringResource(R.string.place_hint), singleLine = true) { onChange(entry.copy(place = it.take(PLACE_LIMIT))) }
            val usual = remember(state.logs, state.mine) { Places.usual(state.byMe).take(USUAL_PLACES) }
            if (usual.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((name, pin) in usual) {
                        val on = entry.place == name && entry.pin == pin
                        Pill(
                            {
                                haptics.tick()
                                // A pin that was put there first stays when the name brings none.
                                onChange(if (on) entry.copy(place = "", pin = null) else entry.copy(place = name, pin = pin ?: entry.pin.takeIf { entry.place.isEmpty() }))
                            },
                            selected = on,
                        ) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            val pin = entry.pin
            if (pin == null) Pill(onPin, Modifier.fillMaxWidth()) { Text("📍 ${stringResource(R.string.put_on_map)}") }
            else StillMap(pin, stringResource(R.string.change_pin), onPin)
            if (!canRate && saved.hasPlace) GivenStars(state, reactions)
        }
        Section(stringResource(R.string.note)) {
            TextArea(entry.note, stringResource(R.string.note_hint)) { onChange(entry.copy(note = it.take(NOTE_LIMIT))) }
        }
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill({ editingTime = !editingTime }, Modifier.weight(1f), selected = editingTime, enabled = state.now - entry.at < OLDEST) {
                    Icon(painterResource(R.drawable.ic_clock), null, Modifier.size(20.dp))
                    Text(stringResource(R.string.change_time))
                }
                Pill(onDelete, Modifier.weight(1f), ink = palette.alert) {
                    Icon(painterResource(R.drawable.ic_trash), null, Modifier.size(20.dp))
                    Text(stringResource(R.string.delete))
                }
            }
            AnimatedVisibility(editingTime) { TimeEditor(state.now, entry.at) { onChange(entry.copy(at = it)) } }
        }
        if (reportable) ReportButton(onReport)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = palette.text)
        content()
    }
}

@Composable
private fun Stars(mine: Int, onRate: (Int) -> Unit) {
    val rate = stringResource(R.string.rate_place)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(rate, style = MaterialTheme.typography.bodyMedium, color = palette.faint)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (n in 1..5) {
                val on = n <= mine
                val scale by animateFloatAsState(if (on) 1f else 0.82f, Motion.bouncy(), label = "stars")
                Box(
                    Modifier
                        .size(52.dp)
                        .squishy { onRate(if (mine == n) 0 else n) }
                        .semantics { selected = on; contentDescription = "$rate: $n/5" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_star), null,
                        Modifier.size(42.dp).graphicsLayer { scaleX = scale; scaleY = scale }, tint = if (on) palette.piss else palette.line,
                    )
                }
            }
        }
    }
}

/** Who gave how many. */
@Composable
private fun GivenStars(state: AppState, given: List<Reaction>) {
    val all = given.filter { it.stars > 0 }.mapNotNull { r -> state.crew.find(r.playerId)?.let { "★ ${r.stars} ${it.name}" } }
    if (all.isNotEmpty()) Text(all.joinToString("   "), style = MaterialTheme.typography.bodyMedium, color = palette.faint)
}

@Composable
private fun ReactionRow(state: AppState, given: List<Reaction>, onReact: (String?) -> Unit) {
    val mine = given.find { it.playerId == state.me }?.emoji
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (emoji in Reactions) {
                val on = emoji == mine
                val scale by animateFloatAsState(if (on) 1.18f else 1f, Motion.bouncy(), label = "reaction")
                Box(
                    Modifier
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .squishy { onReact(emoji.takeIf { !on }) }
                        .semantics { selected = on }
                        .size(48.dp)
                        .background(if (on) palette.piss else palette.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
            }
        }
        val others = given.filter { it.emoji.isNotEmpty() }.mapNotNull { r -> state.crew.find(r.playerId)?.let { "${r.emoji} ${it.name}" } }
        if (others.isNotEmpty()) {
            Text(others.joinToString("   "), style = MaterialTheme.typography.bodyMedium, color = palette.faint)
        }
    }
}

/** Day and time, limited to the last 48 hours like on the server. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeEditor(now: Long, at: Long, onChange: (Long) -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val start = remember { Instant.ofEpochMilli(at).atZone(zone) }
    var day by remember { mutableStateOf(start.toLocalDate()) }
    val time = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(LocalContext.current))
    val picked = day.atTime(LocalTime.of(time.hour, time.minute)).atZone(zone).toInstant().toEpochMilli()
    val valid = picked <= now && picked > now - OLDEST
    LaunchedEffect(picked, valid) {
        val changed = day != start.toLocalDate() || time.hour != start.hour || time.minute != start.minute
        if (valid && (changed || at != start.toInstant().toEpochMilli())) onChange(picked)
    }

    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (back in 2 downTo 0) {
                val d = today.minusDays(back.toLong())
                Pill({ day = d }, selected = d == day) {
                    Text(if (back == 2) pluralStringResource(R.plurals.days_ago, 2, 2) else dayName(d, today))
                }
            }
        }
        TimeInput(time)
        if (!valid) {
            Text(stringResource(R.string.time_invalid), style = MaterialTheme.typography.labelMedium, color = palette.alert)
        }
    }
}
