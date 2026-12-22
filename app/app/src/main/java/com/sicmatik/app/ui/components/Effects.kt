package com.sicmatik.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.ui.theme.palette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Things that fly over the whole screen: the splat and the points on their way to the podium. */
@Stable
class Effects {
    internal class Flight(val logId: String, val type: LogType, val from: Offset, val to: Offset)
    internal class Splat(val type: LogType, val at: Offset, val spread: Float) {
        val seed = Random.nextInt()
    }

    internal var root: LayoutCoordinates? = null
    internal val flights = mutableStateListOf<Flight>()
    internal val splats = mutableStateListOf<Splat>()
    private val targets = mutableMapOf<String, LayoutCoordinates>()

    /** Logs whose points are still in the air. The podium counts them when they land. */
    val inFlight = mutableStateSetOf<String>()

    fun target(playerId: String): Modifier = Modifier.onGloballyPositioned { targets[playerId] = it }

    fun splat(type: LogType, from: LayoutCoordinates) {
        val root = root?.takeIf { it.isAttached } ?: return
        if (!from.isAttached) return
        splats += Splat(type, root.localPositionOf(from, from.size.toSize().center), from.size.width / 2f)
    }

    fun fly(logId: String, type: LogType, from: LayoutCoordinates, playerId: String) {
        val root = root?.takeIf { it.isAttached } ?: return
        val target = targets[playerId]?.takeIf { it.isAttached } ?: return
        if (!from.isAttached) return
        val end = root.localPositionOf(target, target.size.toSize().center)
        if (end.y < 0f) return // the podium is scrolled away
        inFlight += logId
        flights += Flight(logId, type, root.localPositionOf(from, from.size.toSize().center), end)
    }
}

val LocalEffects = staticCompositionLocalOf { Effects() }

@Composable
fun EffectsLayer(effects: Effects, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().onGloballyPositioned { effects.root = it }) {
        for (splat in effects.splats) key(splat) { SplatDrops(splat) { effects.splats -= splat } }
        for (flight in effects.flights) {
            key(flight.logId) {
                FlyingPoints(flight) {
                    effects.inFlight -= flight.logId
                    effects.flights -= flight
                }
            }
        }
    }
}

private val Launch = CubicBezierEasing(0.45f, 0f, 0.7f, 1f)

@Composable
private fun FlyingPoints(flight: Effects.Flight, onLanded: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(flight) {
        t.animateTo(1f, tween(620, easing = Launch))
        onLanded()
    }
    val shit = flight.type == LogType.Shit
    Text(
        text = "+${flight.type.points}",
        style = MaterialTheme.typography.displayLarge,
        color = if (shit) palette.shit else palette.pissDeep,
        modifier = Modifier.graphicsLayer {
            val p = t.value
            // Swings out to one side, then homes in.
            val bend = Offset((flight.from.x + flight.to.x) / 2 + (flight.from.x - flight.to.x) * 0.6f, flight.to.y - 40.dp.toPx())
            val q = 1 - p
            translationX = q * q * flight.from.x + 2 * q * p * bend.x + p * p * flight.to.x - size.width / 2
            translationY = q * q * flight.from.y + 2 * q * p * bend.y + p * p * flight.to.y - size.height / 2
            val scale = if (p < 0.25f) 0.5f + p * 3.2f else 1.3f - (p - 0.25f) * 0.95f
            scaleX = scale
            scaleY = scale
            alpha = if (p > 0.9f) (1 - p) * 10 else 1f
        },
    )
}

private class Drop(val angle: Float, val speed: Float, val radius: Float, val light: Boolean)

@Composable
private fun SplatDrops(splat: Effects.Splat, onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(splat) {
        t.animateTo(1f, tween(750, easing = LinearEasing))
        onDone()
    }
    val drops = remember(splat) {
        val random = Random(splat.seed)
        val count = if (splat.type == LogType.Shit) 16 else 24
        List(count) {
            Drop(
                angle = (-PI * (0.08 + 0.84 * (it + random.nextFloat()) / count)).toFloat(),
                speed = 0.65f + random.nextFloat() * 0.75f,
                radius = if (splat.type == LogType.Shit) 5f + random.nextFloat() * 9f else 3f + random.nextFloat() * 5f,
                light = random.nextInt(3) == 0,
            )
        }
    }
    val (main, other) = if (splat.type == LogType.Shit) palette.shit to palette.shitDeep else palette.piss to palette.pissDeep
    Canvas(Modifier.fillMaxSize()) {
        val p = t.value
        val seconds = p * 0.75f
        val launch = 520.dp.toPx()
        val gravity = 1500.dp.toPx()
        for (drop in drops) {
            val vx = cos(drop.angle) * launch * drop.speed
            val vy = sin(drop.angle) * launch * drop.speed
            val start = splat.at + Offset(cos(drop.angle) * splat.spread * 0.7f, 0f)
            val at = start + Offset(vx * seconds, vy * seconds + gravity * seconds * seconds / 2)
            val shrink = if (p > 0.6f) (1 - p) / 0.4f else 1f
            drawCircle(if (drop.light) other else main, drop.radius.dp.toPx() * shrink, at)
        }
    }
}
