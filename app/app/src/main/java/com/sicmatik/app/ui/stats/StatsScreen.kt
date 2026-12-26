package com.sicmatik.app.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.Achievement
import com.sicmatik.app.domain.Stats
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.RollingNumber
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.palette
import java.time.ZoneId
import java.time.format.TextStyle

@Composable
fun StatsScreen(state: AppState, contentPadding: PaddingValues, onMap: () -> Unit = {}) {
    var chosen by rememberSaveable { mutableStateOf(state.me) }
    val player = state.crew.members.find { it.id == chosen } ?: state.crew.self
    val minute = state.now / 60_000
    val stats = remember(player.id, state.logs, state.mine, minute) {
        val logs = if (player.id == state.me) state.mine else state.logs.filter { it.playerId == player.id }
        Stats.of(logs, state.now, ZoneId.systemDefault())
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.stats), style = MaterialTheme.typography.headlineLarge, color = palette.text,
            modifier = Modifier.padding(horizontal = 22.dp).semantics { heading() },
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in state.crew.members) {
                Pill({ chosen = p.id }, selected = p.id == player.id) {
                    Avatar(p, 30.dp)
                    Text(p.name.ifBlank { stringResource(R.string.nameless) })
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Total(stats.shits, R.drawable.ic_poop, stringResource(R.string.shits), Modifier.weight(1f))
            Total(stats.pisses, R.drawable.ic_drop, stringResource(R.string.pisses), Modifier.weight(1f))
            Total(stats.points, R.drawable.ic_crown, stringResource(R.string.points), Modifier.weight(1f))
        }
        Pill(onMap, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Image(painterResource(R.drawable.ic_pin), null, Modifier.size(20.dp, 24.dp))
            Text(stringResource(R.string.places_map))
        }
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val locale = LocalConfiguration.current.locales[0]
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ChartTitle(stringResource(R.string.last_days, Stats.DAYS))
                Bars(
                    shits = stats.days.map { it.shits }, pisses = stats.days.map { it.pisses },
                    labels = stats.days.map { it.day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale) },
                )
            }
        }
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ChartTitle(stringResource(R.string.by_hour))
                Bars(stats.shitsByHour, stats.pissesByHour, List(24) { if (it % 6 == 0) "%02d".format(it) else "" })
            }
        }
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.records), style = MaterialTheme.typography.titleLarge, color = palette.text)
                Record(stringResource(R.string.streak), pluralStringResource(R.plurals.days, stats.streak, stats.streak))
                Record(stringResource(R.string.longest_streak), pluralStringResource(R.plurals.days, stats.longestStreak, stats.longestStreak))
                Record(stringResource(R.string.most_shits), "${stats.mostShitsInADay}")
                Record(stringResource(R.string.most_pisses), "${stats.mostPissesInADay}")
                Record(
                    stringResource(R.string.longest_sitting),
                    if (stats.longestSeconds > 0) stringResource(R.string.minutes, stats.longestSeconds / 60) else "–",
                )
                Text(stringResource(R.string.streak_note), style = MaterialTheme.typography.labelMedium, color = palette.faint)
            }
        }
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    stringResource(R.string.achievements, stats.achievements.size, Achievement.entries.size),
                    style = MaterialTheme.typography.titleLarge, color = palette.text,
                )
                for (pair in Achievement.entries.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (a in pair) Medal(a, a in stats.achievements, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Total(value: Int, icon: Int, label: String, modifier: Modifier) {
    Card(modifier, PaddingValues(vertical = 14.dp, horizontal = 8.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(icon), null, Modifier.size(32.dp))
            RollingNumber(value, MaterialTheme.typography.headlineLarge, palette.text)
            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.faint)
        }
    }
}

@Composable
private fun ChartTitle(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = palette.text, modifier = Modifier.weight(1f))
        for ((color, label) in listOf(palette.shit to R.string.shits, palette.piss to R.string.pisses)) {
            Box(Modifier.size(11.dp).background(color, CircleShape))
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = palette.faint, modifier = Modifier.padding(end = 4.dp))
        }
    }
}

/** Stacked bars that grow from the ground, one just after the other. */
@Composable
private fun Bars(shits: List<Int>, pisses: List<Int>, labels: List<String>) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900)) }
    val top = shits.indices.maxOf { shits[it] + pisses[it] }.coerceAtLeast(4)
    val (shit, piss, line) = Triple(palette.shit, palette.piss, palette.line)
    val summary = "${stringResource(R.string.shits)}: ${shits.sum()}, ${stringResource(R.string.pisses)}: ${pisses.sum()}"
    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = summary }) {
        Canvas(Modifier.fillMaxWidth().height(130.dp)) {
            val slot = size.width / shits.size
            val width = (slot * 0.66f).coerceAtMost(22.dp.toPx())
            val gap = 2.dp.toPx()
            val round = CornerRadius(minOf(width / 2, 6.dp.toPx()))
            for (i in shits.indices) {
                val t = Motion.pop((grow.value * 1.6f - 0.6f * i / shits.size).coerceIn(0f, 1f))
                val x = slot * i + (slot - width) / 2
                val unit = (size.height - gap) / top * t
                if (shits[i] + pisses[i] == 0) {
                    drawRoundRect(line, Offset(x, size.height - 4.dp.toPx()), Size(width, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
                    continue
                }
                val low = shits[i] * unit
                val high = pisses[i] * unit
                if (low > 0) drawRoundRect(shit, Offset(x, size.height - low), Size(width, low), round)
                val space = if (low > 0) gap else 0f
                if (high > space) drawRoundRect(piss, Offset(x, size.height - low - high), Size(width, high - space), round)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            // Hour labels are wider than their slot, so only the labelled ones take up room.
            val shown = labels.withIndex().filter { it.value.isNotEmpty() }
            for (label in shown) {
                Text(
                    label.value, style = MaterialTheme.typography.labelSmall, color = palette.faint,
                    textAlign = if (shown.size == labels.size) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun Record(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = palette.text, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleMedium, color = palette.text)
    }
}

@Composable
private fun Medal(achievement: Achievement, earned: Boolean, modifier: Modifier) {
    val (emoji, title, text) = when (achievement) {
        Achievement.First -> Triple("💩", R.string.ach_first, R.string.ach_first_text)
        Achievement.NightShift -> Triple("🌙", R.string.ach_night, R.string.ach_night_text)
        Achievement.FiveInADay -> Triple("🖐️", R.string.ach_five, R.string.ach_five_text)
        Achievement.WeekStreak -> Triple("🔥", R.string.ach_streak, R.string.ach_streak_text)
        Achievement.Legendary -> Triple("🐉", R.string.ach_legend, R.string.ach_legend_text)
        Achievement.Marathon -> Triple("⏳", R.string.ach_marathon, R.string.ach_marathon_text)
        Achievement.Fountain -> Triple("⛲", R.string.ach_fountain, R.string.ach_fountain_text)
        Achievement.Hundred -> Triple("💯", R.string.ach_hundred, R.string.ach_hundred_text)
    }
    Row(modifier.graphicsLayer { alpha = if (earned) 1f else 0.5f }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(46.dp).background(if (earned) palette.piss else palette.line, CircleShape), contentAlignment = Alignment.Center) {
            Text(if (earned) emoji else "?", style = MaterialTheme.typography.titleLarge, color = palette.faint)
        }
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.labelLarge, color = palette.text)
            Text(stringResource(text), style = MaterialTheme.typography.labelMedium, color = palette.faint)
        }
    }
}
