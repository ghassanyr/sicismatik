package com.sicmatik.app.ui.map

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.domain.Places
import com.sicmatik.app.ui.AppState
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.home.average
import com.sicmatik.app.ui.home.clock
import com.sicmatik.app.ui.home.dayName
import com.sicmatik.app.ui.home.didIt
import com.sicmatik.app.ui.home.named
import com.sicmatik.app.ui.theme.palette
import java.time.Instant
import java.time.ZoneId

/** Everywhere the group has been. Opens on the place that has [at], or on all of them. */
@Composable
fun PlacesMap(state: AppState, at: Pin?, onOpenLog: (LogEntry) -> Unit, onClose: () -> Unit) {
    val places = remember(state.logs, state.reactions) { Places.of(state.logs, state.reactions) }
    // By its pin, because the order changes when someone adds a log.
    var chosen by remember { mutableStateOf(places.find { place -> place.visits.any { it.pin == at } }?.pin) }
    val place = places.find { it.pin == chosen }
    val camera = remember { if (at != null) Camera(at, Camera.NEAR) else Camera().apply { fit(places.map { it.pin }) } }
    MapScreen(
        stringResource(R.string.places_map), onClose,
        map = {
            val markers = places.map { MapView.Marker(it.pin, it.stars?.let { s -> average(s) }.orEmpty(), it.pin == chosen) }
            MapBox(camera, markers, Modifier.fillMaxSize()) { tapped -> chosen = tapped?.let { places[it].pin } }
        },
    ) {
        when {
            places.isEmpty() -> Text(stringResource(R.string.places_empty), style = MaterialTheme.typography.bodyLarge, color = palette.text)
            place != null -> Visits(state, place, onOpenLog)
            // Also for those who can't see or reach the signs on the map.
            else -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (p in places) {
                    Pill({ chosen = p.pin; camera.show(p.pin) }) {
                        Text(named(p.name), maxLines = 1)
                        if (p.stars != null) Text(average(p.stars))
                    }
                }
            }
        }
    }
}

@Composable
private fun Visits(state: AppState, place: Places.Place, onOpenLog: (LogEntry) -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(state.now).atZone(zone).toLocalDate()
    Column {
        Text(
            named(place.name), style = MaterialTheme.typography.titleLarge, color = palette.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(place.stars?.let { average(it) }, pluralStringResource(R.plurals.visits, place.visits.size, place.visits.size)).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = palette.faint,
        )
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 216.dp).verticalScroll(rememberScrollState())) {
        for (log in place.visits) {
            val player = state.crew.find(log.playerId) ?: continue
            Row(
                Modifier.fillMaxWidth().squishy { onOpenLog(log) }.padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(player, 42.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        didIt(player.name.ifBlank { stringResource(R.string.nameless) }, log.type), style = MaterialTheme.typography.titleMedium, color = palette.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val day = Instant.ofEpochMilli(log.at).atZone(zone).toLocalDate()
                    val called = log.place.takeIf { it.isNotEmpty() && it != place.name }
                    Text(
                        listOfNotNull(dayName(day, today), clock(log.at), called).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = palette.faint,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
