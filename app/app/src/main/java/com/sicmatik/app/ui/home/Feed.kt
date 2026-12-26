package com.sicmatik.app.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Repeats
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.CardShape
import com.sicmatik.app.ui.theme.palette
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun didIt(name: String, type: LogType): String =
    stringResource(if (type == LogType.Shit) R.string.did_shit else R.string.did_piss, name)

@Composable
fun clock(at: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
        .format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
}

@Composable
fun dayName(day: LocalDate, today: LocalDate): String = when (day) {
    today -> stringResource(R.string.today)
    today.minusDays(1) -> stringResource(R.string.yesterday)
    else -> DateTimeFormatter.ofPattern("d MMMM EEEE", LocalConfiguration.current.locales[0]).format(day)
}

@Composable
fun LogSize.label(): String = stringResource(
    when (this) {
        LogSize.Small -> R.string.size_small
        LogSize.Medium -> R.string.size_medium
        LogSize.Large -> R.string.size_large
        LogSize.Legendary -> R.string.size_legendary
    },
)

/** "📍 Office ★ 4.5", with what friends think of it when they said so. */
@Composable
fun place(entry: LogEntry, stars: Double?): String {
    val given = stars?.let { " " + average(it) }.orEmpty()
    return "📍 ${named(entry.place)}$given"
}

/** A place can be only a pin, without a name. */
@Composable
fun named(place: String): String = place.ifEmpty { stringResource(R.string.on_the_map) }

/** "★ 4.5" */
@Composable
fun average(stars: Double): String =
    "★ " + DecimalFormat("0.#", DecimalFormatSymbols(LocalConfiguration.current.locales[0])).format(stars)

@Composable
fun details(entry: LogEntry): String = listOfNotNull(
    entry.size?.label(),
    entry.durationSeconds.takeIf { it > 0 }?.let { stringResource(R.string.minutes, it / 60) },
    entry.rating.takeIf { it > 0 }?.let { "$it/5" },
    entry.note.takeIf { it.isNotEmpty() },
).joinToString(" · ")

@Composable
fun FeedRow(
    entry: LogEntry,
    player: Player,
    loggedBy: Player?,
    reactions: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mark: Repeats.Mark? = null,
    /** What friends think of the place. */
    stars: Double? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .squishy(onClick = onClick)
            .clip(CardShape)
            .background(palette.card)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Avatar(player, 46.dp)
            Box(
                Modifier.align(Alignment.BottomEnd).offset(6.dp, 4.dp).size(25.dp).background(palette.card, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painterResource(if (entry.type == LogType.Shit) R.drawable.ic_poop else R.drawable.ic_drop),
                    null, Modifier.size(19.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 2.dp)) {
            Text(
                didIt(player.name.ifBlank { stringResource(R.string.nameless) }, entry.type),
                style = MaterialTheme.typography.titleMedium, color = palette.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val second = listOf(
                if (entry.hasPlace) place(entry, stars) else "",
                details(entry),
                if (loggedBy != null && loggedBy.id != player.id) stringResource(R.string.logged_by, loggedBy.name) else "",
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            if (second.isNotEmpty()) {
                Text(second, style = MaterialTheme.typography.labelMedium, color = palette.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (mark != null) {
                Text(stringResource(R.string.repeat_mark, mark.number, mark.minutes), style = MaterialTheme.typography.labelMedium, color = palette.alert)
            }
            if (entry.doubted) {
                Text(stringResource(R.string.doubted), style = MaterialTheme.typography.labelMedium, color = palette.alert)
            }
            if (entry.rejected) {
                Text(stringResource(R.string.rejected), style = MaterialTheme.typography.labelMedium, color = palette.alert)
            }
        }
        if (reactions.isNotEmpty()) {
            Text(reactions.joinToString(""), style = MaterialTheme.typography.bodyLarge)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(clock(entry.at), style = MaterialTheme.typography.titleMedium, color = palette.text)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (entry.rev > 0) {
                    Icon(painterResource(R.drawable.ic_clock), stringResource(R.string.waiting), Modifier.size(13.dp), tint = palette.faint)
                }
                Text(
                    "+${entry.type.points}", style = MaterialTheme.typography.labelMedium, color = palette.faint,
                    textDecoration = if (entry.doubted) TextDecoration.LineThrough else null,
                )
            }
        }
    }
}
