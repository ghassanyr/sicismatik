package com.sicmatik.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import com.sicmatik.app.R
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Standing
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.LocalEffects
import com.sicmatik.app.ui.components.RollingNumber
import com.sicmatik.app.ui.components.colorOf
import com.sicmatik.app.ui.components.inkOn
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.CardShape
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.PillShape
import com.sicmatik.app.ui.theme.palette

private val PodiumHeight = 270.dp
private val EmptyPodiumHeight = 170.dp
private val ShortestBar = 54.dp
private val TallestBar = 158.dp

private val WidestColumn = 124.dp
internal const val MOST_COLUMNS = 4

/** Up to four get a column each. In a bigger group only the first three do. */
private fun columnsFor(standings: List<Standing>) = if (standings.size > MOST_COLUMNS) MOST_COLUMNS - 1 else standings.size

/** Everyone there is no room for on the podium. */
@Composable
fun Others(standings: List<Standing>, me: String, onPlayer: (Player) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (standing in standings.drop(columnsFor(standings))) key(standing.player.id) { PlayerRow(standing, standing.player.id == me, onPlayer) }
    }
}

/** Best on the left. Columns grow with the points and trade places when someone is overtaken. */
@Composable
fun Podium(all: List<Standing>, me: String, onPlayer: (Player) -> Unit) {
    val standings = all.take(columnsFor(all))
    val best = standings.maxOfOrNull { it.points }?.coerceAtLeast(1) ?: 1
    val height by animateDpAsState(if (standings.any { it.points > 0 }) PodiumHeight else EmptyPodiumHeight, Motion.glide(), label = "podium")
    BoxWithConstraints(Modifier.fillMaxWidth().height(height).clipToBounds()) {
        if (standings.isEmpty()) return@BoxWithConstraints
        val slot = min(maxWidth / standings.size, WidestColumn)
        val left = (maxWidth - slot * standings.size) / 2
        // Composed in a fixed order, so a player keeps their column and only its place changes.
        for (standing in standings.sortedBy { it.player.position }) {
            key(standing.player.id) {
                PlayerColumn(standing, left + slot * standings.indexOf(standing), slot, best, standing.player.id == me, onPlayer)
            }
        }
    }
}

@Composable
private fun PlayerColumn(standing: Standing, left: Dp, slot: Dp, best: Int, isMe: Boolean, onPlayer: (Player) -> Unit) {
    val player = standing.player
    val density = LocalDensity.current
    val color = colorOf(player)
    val ink = inkOn(color)
    val leads = standing.rank == 1 && standing.points > 0

    val x by animateFloatAsState(with(density) { left.toPx() }, Motion.glide(), label = "place")
    val bar by animateFloatAsState(
        with(density) { (ShortestBar + (TallestBar - ShortestBar) * (standing.points.toFloat() / best)).toPx() },
        Motion.bouncy(), label = "bar",
    )

    Box(
        Modifier
            .width(slot)
            .fillMaxHeight()
            .zIndex(if (leads) 1f else 0f)
            .graphicsLayer { translationX = x }
            .squishy { onPlayer(player) },
    ) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 5.dp).drawBehind {
                // Reaches below the edge, so a bounce never shows a gap.
                val overshoot = 60.dp.toPx()
                drawRoundRect(color, Offset(0f, size.height - bar), size.copy(height = bar + overshoot), CornerRadius(22.dp.toPx()))
            },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .graphicsLayer { translationY = ShortestBar.toPx() - bar },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.TopCenter) {
                val ring = if (isMe) palette.text else Color.Transparent
                Avatar(player, 54.dp, Modifier.padding(top = 24.dp).border(3.dp, ring, CircleShape))
                LeaderCrown(leads)
                Badge(standing.shitCrown, R.drawable.ic_poop, stringResource(R.string.shit_crown), Modifier.align(Alignment.BottomStart).offset(x = (-7).dp, y = 3.dp))
                Badge(standing.pissCrown, R.drawable.ic_drop, stringResource(R.string.piss_crown), Modifier.align(Alignment.BottomEnd).offset(x = 7.dp, y = 3.dp))
            }
            Text(
                player.name.ifBlank { stringResource(R.string.nameless) },
                style = MaterialTheme.typography.labelMedium, color = palette.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            )
            Box(LocalEffects.current.target(player.id).height(ShortestBar), contentAlignment = Alignment.Center) {
                RollingNumber(standing.points, MaterialTheme.typography.headlineLarge, ink)
            }
        }
    }
}

/** For who isn't among the first three. */
@Composable
private fun PlayerRow(standing: Standing, isMe: Boolean, onPlayer: (Player) -> Unit) {
    val player = standing.player
    val color = colorOf(player)
    Row(
        Modifier.fillMaxWidth().squishy { onPlayer(player) }.clip(CardShape).background(palette.card).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "${standing.rank}", Modifier.width(18.dp), style = MaterialTheme.typography.titleMedium, color = palette.faint, textAlign = TextAlign.Center,
        )
        Box {
            Avatar(player, 42.dp, Modifier.border(2.5.dp, if (isMe) palette.text else Color.Transparent, CircleShape))
            Badge(standing.shitCrown, R.drawable.ic_poop, stringResource(R.string.shit_crown), Modifier.align(Alignment.BottomStart).offset(x = (-8).dp, y = 4.dp))
            Badge(standing.pissCrown, R.drawable.ic_drop, stringResource(R.string.piss_crown), Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 4.dp))
        }
        Text(
            player.name.ifBlank { stringResource(R.string.nameless) }, Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Box(
            LocalEffects.current.target(player.id).widthIn(min = 56.dp).clip(PillShape).background(color).padding(horizontal = 14.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) { RollingNumber(standing.points, MaterialTheme.typography.titleLarge, inkOn(color)) }
    }
}

@Composable
private fun LeaderCrown(visible: Boolean) {
    AnimatedVisibility(visible, enter = scaleIn(Motion.bouncy()) + fadeIn(), exit = scaleOut() + fadeOut()) {
        Image(
            painterResource(R.drawable.ic_crown), stringResource(R.string.leader),
            Modifier.size(34.dp).graphicsLayer { rotationZ = -8f },
        )
    }
}

@Composable
private fun Badge(visible: Boolean, icon: Int, label: String, modifier: Modifier) {
    AnimatedVisibility(visible, modifier, enter = scaleIn(Motion.bouncy()), exit = scaleOut()) {
        Box(Modifier.size(24.dp).background(palette.card, CircleShape), contentAlignment = Alignment.Center) {
            Image(painterResource(icon), label, Modifier.size(17.dp))
        }
    }
}
