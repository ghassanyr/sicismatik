package com.sicmatik.app.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sicmatik.app.R
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.CardShape
import com.sicmatik.app.ui.theme.palette

private const val CREDIT = "https://www.openstreetmap.org/copyright"

/** The map itself. [onTap] tells which of the [markers], or null for a spot without one. */
@Composable
internal fun MapBox(
    camera: Camera, markers: List<MapView.Marker>, modifier: Modifier = Modifier, still: Boolean = false, onTap: (Int?) -> Unit = {},
) {
    val tiles = LocalTiles.current
    val links = LocalUriHandler.current
    val dark = palette.background.luminance() < 0.5f
    key(camera) {
        AndroidView({ MapView(it, tiles, camera, still) }, modifier.clipToBounds()) {
            it.markers = markers
            it.onTap = onTap
            it.onCredit = { runCatching { links.openUri(CREDIT) } } // a phone can be without a browser
            it.dark = dark
        }
    }
}

/** A small picture of where [pin] is. */
@Composable
fun StillMap(pin: Pin, label: String, onClick: () -> Unit) {
    val camera = remember(pin) { Camera(pin, STILL_ZOOM) }
    Box(Modifier.fillMaxWidth().height(150.dp).squishy(onClick = onClick).semantics { contentDescription = label }.clip(CardShape)) {
        MapBox(camera, listOf(MapView.Marker(pin)), Modifier.fillMaxSize(), still = true)
    }
}

private const val STILL_ZOOM = 15.5

/** A map over everything else, with [panel] below it. */
@Composable
internal fun MapScreen(
    title: String, onClose: () -> Unit, map: @Composable BoxScope.() -> Unit, panel: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(palette.background)) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                map()
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    val close = stringResource(R.string.close)
                    Box(
                        Modifier.squishy(onClick = onClose).semantics { contentDescription = close }
                            .shadow(6.dp, CircleShape).size(48.dp).background(palette.card, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(painterResource(R.drawable.ic_close), null, Modifier.size(20.dp), tint = palette.text) }
                    Text(
                        title, Modifier.shadow(6.dp, CardShape).background(palette.card, CardShape).padding(horizontal = 18.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.titleMedium, color = palette.text,
                    )
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp), content = panel,
            )
        }
    }
}

/** Before the first pin, because an address is easily given away. */
@Composable
fun PinWarning(onGo: () -> Unit, onCancel: () -> Unit) {
    Dialog(onCancel, DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.pin_warning_title), style = MaterialTheme.typography.titleLarge, color = palette.text)
                Text(stringResource(R.string.pin_warning), style = MaterialTheme.typography.bodyLarge, color = palette.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(onCancel, Modifier.weight(1f)) { Text(stringResource(R.string.cancel), maxLines = 1) }
                    Pill(onGo, Modifier.weight(1f), selected = true) { Text(stringResource(R.string.go_on), maxLines = 1) }
                }
            }
        }
    }
}
