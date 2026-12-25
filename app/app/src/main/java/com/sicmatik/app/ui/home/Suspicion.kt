package com.sicmatik.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Repeats
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.theme.palette
import kotlin.random.Random

/** Asks whether it really happened again so soon. [loggedBy] is who logged the one before, or null when that was you. */
@Composable
fun Suspicion(player: Player, earlier: Repeats.Earlier, loggedBy: String?, onLog: () -> Unit, onCancel: () -> Unit) {
    val insults = stringArrayResource(if (earlier.log.type == LogType.Shit) R.array.repeat_shit else R.array.repeat_piss)
    val insult = remember { insults[Random.nextInt(insults.size)] }
    Dialog(onCancel, DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    stringResource(R.string.repeat_title, pluralStringResource(R.plurals.minutes_long, earlier.minutes, earlier.minutes)),
                    style = MaterialTheme.typography.titleLarge, color = palette.text,
                )
                Text(
                    when {
                        !player.isPet -> insult
                        loggedBy == null -> stringResource(R.string.repeat_pet_you)
                        else -> stringResource(R.string.repeat_pet, loggedBy)
                    },
                    style = MaterialTheme.typography.bodyLarge, color = palette.text,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(onLog, Modifier.weight(1f)) { Text(stringResource(R.string.log_it), maxLines = 1) }
                    Pill(onCancel, Modifier.weight(1f), selected = true) { Text(stringResource(R.string.cancel), maxLines = 1) }
                }
            }
        }
    }
}
