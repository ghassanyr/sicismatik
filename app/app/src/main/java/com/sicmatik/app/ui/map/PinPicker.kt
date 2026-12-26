package com.sicmatik.app.ui.map

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.theme.palette

/**
 * Puts a pin on the map by moving the map under it. It starts at the [pin] that is there already, or else [near] the last one.
 * [onPut] gets null when the pin is taken away.
 */
@Composable
fun PinPicker(pin: Pin?, near: Pin?, onPut: (Pin?) -> Unit, onClose: () -> Unit) {
    val camera = remember {
        when {
            pin != null -> Camera(pin, Camera.NEAR)
            near != null -> Camera(near, 15.0)
            else -> Camera()
        }
    }
    val where = rememberWhereIAm { camera.show(it) }
    MapScreen(
        stringResource(R.string.pin_title), onClose,
        map = {
            MapBox(camera, emptyList(), Modifier.fillMaxSize())
            // With its tip in the middle.
            Image(painterResource(R.drawable.ic_pin), null, Modifier.align(Alignment.Center).offset(y = (-26).dp).size(43.dp, 52.dp))
        },
    ) {
        Text(
            stringResource(where.problem ?: R.string.pin_hint), Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, color = if (where.problem == null) palette.faint else palette.alert,
        )
        Pill(where::find, Modifier.fillMaxWidth(), enabled = !where.looking) {
            Icon(painterResource(R.drawable.ic_here), null, Modifier.size(20.dp))
            Text(stringResource(if (where.looking) R.string.looking else R.string.where_i_am))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pin != null) Pill({ onPut(null) }, Modifier.weight(1f), ink = palette.alert) { Text(stringResource(R.string.remove_pin), textAlign = TextAlign.Center) }
            Pill({ onPut(camera.middle.rounded()) }, Modifier.weight(1f), selected = true) { Text(stringResource(R.string.put_here), textAlign = TextAlign.Center) }
        }
    }
}
