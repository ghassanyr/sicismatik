package com.sicmatik.app.ui.profile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.data.Poke
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.rememberHaptics
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.palette
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Asks a friend whether they have shat yet. [jab] runs from 0 to 1 and back, so their face can feel it. */
@Composable
fun PokeButton(player: Player, jab: Animatable<Float, AnimationVector1D>, onPoke: suspend () -> Poke) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var busy by remember(player.id) { mutableStateOf(false) }
    var failed by remember(player.id) { mutableStateOf(false) }
    var answer by remember(player.id) { mutableStateOf<Poke?>(null) }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(
            onClick = {
                if (busy || answer == Poke.Sent) return@Pill
                haptics.tick()
                busy = true
                scope.launch {
                    jab.animateTo(1f, tween(90))
                    jab.animateTo(0f, Motion.bouncy())
                }
                scope.launch {
                    failed = false
                    try {
                        answer = onPoke()
                    } catch (_: IOException) {
                        failed = true
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth(), selected = true, enabled = answer !is Poke.TooSoon,
        ) {
            Icon(
                painterResource(R.drawable.ic_poke), null,
                Modifier.size(24.dp).graphicsLayer { translationX = jab.value * 7.dp.toPx() }, tint = palette.onPiss,
            )
            AnimatedContent(answer == Poke.Sent, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "poked") { sent ->
                Text(stringResource(if (sent) R.string.poked else R.string.poke))
            }
        }
        val result = answer
        val note = when {
            failed -> stringResource(R.string.poke_failed)
            result is Poke.TooSoon -> stringResource(R.string.poke_soon, wait(result.waitSeconds))
            result == Poke.Unreachable -> stringResource(R.string.poke_unreachable, player.name)
            else -> null
        }
        if (note != null) {
            Text(
                note, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = if (failed) palette.alert else palette.faint,
            )
        }
    }
}

@Composable
private fun wait(seconds: Int): String {
    val minutes = (seconds + 59) / 60
    if (minutes < 90) return pluralStringResource(R.plurals.minutes_long, minutes, minutes)
    val hours = (minutes / 60f).roundToInt()
    return pluralStringResource(R.plurals.hours, hours, hours)
}
