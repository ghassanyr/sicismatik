package com.sicmatik.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.palette
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Hold to log. Liquid rises inside while the vibration builds, then it bursts.
 * A short tap only shows the hint, so nothing gets logged by accident.
 */
@Composable
fun LogButton(
    type: LogType,
    title: String,
    onLogged: (LayoutCoordinates?) -> Unit,
    modifier: Modifier = Modifier,
    previewFill: Float = 0f,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val currentOnLogged by rememberUpdatedState(onLogged)

    var fill by remember { mutableFloatStateOf(previewFill) }
    var time by remember { mutableFloatStateOf(0f) }
    var hinting by remember { mutableStateOf(false) }
    val drain = remember { Animatable(0f) }
    val press = remember { Animatable(0f) }
    val stretch = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val shit = type == LogType.Shit
    val base = if (shit) palette.shit else palette.piss
    val deep = if (shit) palette.shitDeep else palette.pissDeep
    val ink = if (shit) palette.onShit else palette.onPiss
    val hold = stringResource(R.string.hold)
    val shape = RoundedCornerShape(34.dp)
    val wave = remember { Path() }

    fun empty() = scope.launch {
        drain.snapTo(fill)
        drain.animateTo(0f, Motion.smooth()) {
            fill = value
            time += 16f
        }
    }

    fun finish() {
        haptics.land(type)
        currentOnLogged(coordinates)
        empty()
        scope.launch {
            stretch.animateTo(1f, keyframes {
                durationMillis = 170
                0.80f at 70
                1.10f at 170
            })
            stretch.animateTo(1f, Motion.bouncy())
        }
    }

    Box(
        modifier
            .height(158.dp)
            .onGloballyPositioned { coordinates = it }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = "$title, +${type.points}"
                onClick { finish(); true }
            }
            .pointerInput(type) {
                detectTapGestures(
                    onPress = {
                        val holding = scope.launch {
                            drain.stop()
                            launch { press.animateTo(1f, Motion.snappy()) }
                            haptics.build()
                            // Timed by hand: holding must take as long even with animations turned off.
                            val from = fill
                            val start = withFrameNanos { it }
                            while (fill < 1f) {
                                val passed = (withFrameNanos { it } - start) / 1_000_000f
                                time = passed
                                fill = (from + passed / Motion.HOLD_MILLIS).coerceAtMost(1f)
                            }
                            finish()
                        }
                        tryAwaitRelease()
                        scope.launch { press.animateTo(0f, Motion.bouncy()) }
                        if (!holding.isActive) return@detectTapGestures
                        val short = fill < 0.35f
                        holding.cancel()
                        haptics.release()
                        empty()
                        if (short) {
                            scope.launch {
                                hinting = true
                                shake.animateTo(0f, keyframes {
                                    durationMillis = 320
                                    -7f at 50
                                    6f at 120
                                    -4f at 190
                                    2f at 250
                                })
                                delay(900)
                                hinting = false
                            }
                        }
                    },
                )
            }
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleY = stretch.value
                scaleX = 2f - stretch.value
                translationX = shake.value.dp.toPx()
            }
            .drawBehind {
                // The thick edge the button is pressed into.
                val lip = 9.dp.toPx()
                drawRoundRect(deep, Offset(0f, lip), size.copy(height = size.height - lip), CornerRadius(34.dp.toPx()))
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = 9.dp)
                .graphicsLayer { translationY = press.value * 7.dp.toPx() }
                .clip(shape)
                .drawBehind {
                    drawRect(base)
                    if (fill <= 0f) return@drawBehind
                    val swell = 7.dp.toPx() * (1f - fill * 0.4f)
                    val top = size.height - fill * (size.height + swell * 2) + swell
                    wave.rewind()
                    wave.moveTo(0f, size.height)
                    var x = 0f
                    while (x <= size.width + 8f) {
                        val y = top + swell * sin(x / size.width * 2.4f * PI.toFloat() + time / 90f)
                        wave.lineTo(x, y)
                        x += 8f
                    }
                    wave.lineTo(size.width, size.height)
                    wave.close()
                    drawPath(wave, deep)
                },
        ) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(
                    painterResource(if (shit) R.drawable.ic_poop_solid else R.drawable.ic_drop_solid),
                    contentDescription = null,
                    modifier = Modifier.size(50.dp),
                    colorFilter = ColorFilter.tint(ink),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    title, color = ink, style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (hinting) hold else "+${type.points}",
                    color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                )
            }
        }
    }
}
