package com.sicmatik.app.ui.crowns

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Scoring
import com.sicmatik.app.domain.Standing
import com.sicmatik.app.domain.WeekResult
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.RollingNumber
import com.sicmatik.app.ui.components.colorOf
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.palette
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun CrownsScreen(state: AppState, contentPadding: PaddingValues) {
    val crew = state.crew
    val week = crew.weeks.startOf(state.now)
    val standings = remember(crew, state.logs, week) { Scoring.week(crew.everyone, state.logs, crew.weeks, week) }
    val history = remember(crew, state.logs, week) { Scoring.history(crew.everyone, state.logs, crew.weeks, state.now) }
    val titles = remember(history) { history.flatMap { it.winners }.groupingBy { it.player.id }.eachCount() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Title(stringResource(R.string.crowns)) }
        for (type in LogType.entries) item(type.wire) { CrownCard(type, standings) }
        item { Title(stringResource(R.string.hall_of_fame)) }
        if (history.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.no_history), style = MaterialTheme.typography.bodyLarge, color = palette.faint)
                }
            }
        } else {
            item {
                Card(Modifier.fillMaxWidth(), PaddingValues(vertical = 18.dp)) {
                    // Spread out when they fit, scrolling when they don't.
                    BoxWithConstraints { Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).padding(horizontal = 9.dp), horizontalArrangement = Arrangement.SpaceAround) {
                        for (p in crew.everyone.filter { !it.hasLeft || it.id in titles }) {
                            Column(
                                Modifier.padding(horizontal = 9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Avatar(p, 48.dp)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Image(painterResource(R.drawable.ic_crown), stringResource(R.string.weeks_won), Modifier.size(20.dp))
                                    Text("${titles[p.id] ?: 0}", style = MaterialTheme.typography.titleLarge, color = palette.text)
                                }
                            }
                        }
                    } }
                }
            }
        }
        items(history, key = { it.week.toString() }) { WeekCard(it) }
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text, style = MaterialTheme.typography.headlineLarge, color = palette.text,
        modifier = Modifier.padding(horizontal = 6.dp).semantics { heading() },
    )
}

/** A race to one crown, everyone on their own track. */
@Composable
private fun CrownCard(type: LogType, standings: List<Standing>) {
    val shit = type == LogType.Shit
    fun Standing.count() = if (shit) shits else pisses
    val best = standings.maxOfOrNull { it.count() }?.coerceAtLeast(1) ?: 1
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(if (shit) R.drawable.ic_poop else R.drawable.ic_drop), null, Modifier.size(34.dp))
                Text(
                    stringResource(if (shit) R.string.shit_crown else R.string.piss_crown),
                    style = MaterialTheme.typography.titleLarge, color = palette.text,
                )
            }
            for (s in standings.sortedWith(compareByDescending<Standing> { it.count() }.thenBy { it.player.position })) {
                key(s.player.id) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Avatar(s.player, 36.dp)
                        val length by animateFloatAsState(s.count().toFloat() / best, Motion.bouncy(), label = "race")
                        val color = colorOf(s.player)
                        val track = palette.line
                        Box(
                            Modifier.weight(1f).height(20.dp).drawBehind {
                                val round = CornerRadius(size.height / 2)
                                drawRoundRect(track, cornerRadius = round)
                                if (length > 0f) {
                                    val w = (size.width * length).coerceIn(size.height, size.width)
                                    drawRoundRect(color, size = size.copy(width = w), cornerRadius = round)
                                }
                            },
                        )
                        RollingNumber(s.count(), MaterialTheme.typography.titleLarge, palette.text, minPlaces = "$best".length)
                        Box(Modifier.size(24.dp)) {
                            if (if (shit) s.shitCrown else s.pissCrown) {
                                Image(painterResource(R.drawable.ic_crown), stringResource(R.string.leader), Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekCard(result: WeekResult) {
    Card(Modifier.fillMaxWidth(), PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (w in result.winners.take(2)) Avatar(w.player, 46.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    result.winners.joinToString(" & ") { it.player.name },
                    style = MaterialTheme.typography.titleMedium, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(weekRange(result.week), style = MaterialTheme.typography.labelMedium, color = palette.faint)
                for ((type, holders) in listOf(
                    LogType.Shit to result.standings.filter { it.shitCrown }, LogType.Piss to result.standings.filter { it.pissCrown },
                )) {
                    if (holders.isEmpty()) continue
                    val shit = type == LogType.Shit
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Image(
                            painterResource(if (shit) R.drawable.ic_poop else R.drawable.ic_drop),
                            stringResource(if (shit) R.string.shit_crown else R.string.piss_crown), Modifier.size(16.dp),
                        )
                        Text(
                            holders.joinToString(" & ") { it.player.name } + " · " + holders.first().let { if (shit) it.shits else it.pisses },
                            style = MaterialTheme.typography.labelMedium, color = palette.faint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            val points = result.winners.firstOrNull()?.points ?: 0
            Text(pluralStringResource(R.plurals.points_short, points, points), style = MaterialTheme.typography.titleMedium, color = palette.text)
        }
    }
}

@Composable
private fun weekRange(start: LocalDate): String {
    val format = DateTimeFormatter.ofPattern("d MMM", LocalConfiguration.current.locales[0])
    return "${format.format(start)} – ${format.format(start.plusDays(6))}"
}
