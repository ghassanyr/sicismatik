package com.sicmatik.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.sicmatik.app.ui.theme.Motion
import kotlin.math.floor
import kotlin.math.pow

/** A number that turns like an odometer when it changes. Only redraws, never lays out again. */
@Composable
fun RollingNumber(value: Int, style: TextStyle, color: Color, modifier: Modifier = Modifier, minPlaces: Int = 1) {
    val shown by animateFloatAsState(value.toFloat(), Motion.smooth(), label = "number")
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 10)
    val digits = remember(style, density) {
        List(10) { measurer.measure("$it", style.copy(fontFeatureSettings = "tnum")) }
    }
    val cell = digits[0].size
    val places = value.toString().length.coerceAtLeast(minPlaces)
    val size = with(density) { (cell.width * places).toDp() to cell.height.toDp() }

    Canvas(
        modifier
            .size(size.first, size.second)
            .clipToBounds()
            .semantics { contentDescription = "$value" },
    ) {
        val v = shown.coerceAtLeast(0f)
        repeat(places) { place ->
            val unit = 10f.pow(place)
            val whole = floor(v / unit)
            // A wheel only turns while every wheel to its right passes from 9 to 0.
            val turn = (v - whole * unit - (unit - 1f)).coerceIn(0f, 1f)
            val x = (cell.width * (places - 1 - place)).toFloat()
            val digit = whole.toInt() % 10
            if (place == 0 || whole > 0f) {
                drawText(digits[digit], color, Offset(x, -turn * cell.height))
            }
            if (turn > 0f) {
                drawText(digits[(digit + 1) % 10], color, Offset(x, (1f - turn) * cell.height))
            }
        }
    }
}
