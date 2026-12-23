package com.sicmatik.app.ui.group

import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.ui.components.LineField
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.SheetColumn
import com.sicmatik.app.ui.components.TaskError
import com.sicmatik.app.ui.components.rememberTask
import com.sicmatik.app.ui.theme.palette
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

private const val CODE_LIMIT = 16
private const val GROUP_NAME_LIMIT = 40
private const val MATCHES = 6

/** [typed] is the code from an invite link, or empty. */
@Composable
fun JoinSheet(crew: Crew, typed: String, onJoin: suspend (String) -> Unit, onDone: () -> Unit) {
    val task = rememberTask()
    var code by rememberSaveable { mutableStateOf(typed) }
    SheetColumn {
        Text(stringResource(R.string.join_title), style = MaterialTheme.typography.headlineMedium, color = palette.text)
        Text(stringResource(R.string.join_text), style = MaterialTheme.typography.bodyLarge, color = palette.faint, textAlign = TextAlign.Center)
        LineField(
            code, stringResource(R.string.code_hint), { code = it.take(CODE_LIMIT).uppercase(Locale.ROOT); task.error = null },
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        val alone = crew.people.size == 1
        val warning = when {
            !alone -> stringResource(R.string.join_leaves)
            crew.pets.isNotEmpty() -> stringResource(R.string.join_pets, crew.pets.joinToString { it.name })
            else -> null
        }
        if (warning != null) {
            Text(warning, style = MaterialTheme.typography.bodyMedium, color = if (alone) palette.alert else palette.faint, textAlign = TextAlign.Center)
        }
        TaskError(task)
        Pill({ task.run { onJoin(code); onDone() } }, Modifier.fillMaxWidth(), selected = true, enabled = code.isNotBlank() && !task.busy) {
            Text(stringResource(if (task.busy) R.string.one_moment else R.string.join))
        }
    }
}

/** The name of the group, and whose clock its weeks follow. */
@Composable
fun GroupSettingsSheet(group: Group, now: Long, onSave: suspend (name: String, timezone: String) -> Unit, onDone: () -> Unit) {
    val task = rememberTask()
    var name by rememberSaveable { mutableStateOf(group.name) }
    var zone by rememberSaveable { mutableStateOf(group.timezone) }
    SheetColumn {
        Text(stringResource(R.string.group_settings), style = MaterialTheme.typography.headlineMedium, color = palette.text)
        LineField(
            name, stringResource(R.string.group_name), { name = it.take(GROUP_NAME_LIMIT) },
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        Text(stringResource(R.string.time_zone), style = MaterialTheme.typography.titleMedium, color = palette.text)
        ZonePicker(zone, now) { zone = it }
        TaskError(task)
        Pill({ task.run(R.string.save_failed) { onSave(name.trim(), zone); onDone() } }, Modifier.fillMaxWidth(), selected = true, enabled = !task.busy) {
            Text(stringResource(if (task.busy) R.string.saving else R.string.save))
        }
    }
}

private class City(val zone: String, val name: String) {
    val plain = plain(name) + " " + plain(zone.replace('_', ' '))
}

/** So "istanbul", "İstanbul" and "ISTANBUL" are all the same. */
private fun plain(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace('ı', 'i')

@Composable
private fun ZonePicker(chosen: String, now: Long, onChoose: (String) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val cities = remember(locale) {
        val names = TimeZoneNames.getInstance(locale)
        fun city(zone: String) = City(zone, names.getExemplarLocationName(zone) ?: zone.substringAfterLast('/').replace('_', ' '))
        TimeZone.getAvailableIDs(TimeZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null).map(::city).sortedBy { it.name }
    }
    var search by rememberSaveable { mutableStateOf("") }
    val shown = remember(cities, search, chosen) {
        // Without a search only the likely ones: what it is now, and where this phone is.
        if (search.isBlank()) setOf(chosen, ZoneId.systemDefault().id).map { id -> cities.find { it.zone == id } ?: City(id, id) }
        else cities.filter { plain(search.trim()) in it.plain }.take(MATCHES)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (city in shown) {
            Pill({ onChoose(city.zone); search = "" }, Modifier.fillMaxWidth(), selected = city.zone == chosen) {
                Text("${city.name} (${offset(city.zone, now)})", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (shown.isEmpty()) {
            Text(stringResource(R.string.no_city), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = palette.faint, textAlign = TextAlign.Center)
        }
        LineField(search, stringResource(R.string.find_city), { search = it }, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun offset(zone: String, now: Long): String =
    "UTC" + ZoneId.of(zone).rules.getOffset(Instant.ofEpochMilli(now)).id.let { if (it == "Z") "" else it }
