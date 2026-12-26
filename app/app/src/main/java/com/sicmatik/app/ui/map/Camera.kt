package com.sicmatik.app.ui.map

import com.sicmatik.app.domain.Pin
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/** Which part of the world the map shows. Positions are in pixels from the top left of the map. */
class Camera(at: Pin = ISTANBUL, zoom: Double = FAR) {
    // The middle in world units: 0 to 1 across the whole map, west to east and north to south.
    var x = worldX(at); private set
    var y = worldY(at); private set
    var zoom = zoom; private set

    internal var width = 0
    internal var height = 0
    internal var density = 1f
    internal var onMove: () -> Unit = {}
    private var toFit: List<Pin>? = null

    val middle: Pin get() = pinAt(width / 2f, height / 2f)

    /** The whole world is this wide. */
    internal val worldPixels get() = TILE * density * 2.0.pow(zoom)

    internal fun screenX(pin: Pin) = ((worldX(pin) - x) * worldPixels + width / 2f).toFloat()
    internal fun screenY(pin: Pin) = ((worldY(pin) - y) * worldPixels + height / 2f).toFloat()

    internal fun pinAt(px: Float, py: Float): Pin {
        val wx = x + (px - width / 2f) / worldPixels
        val wy = y + (py - height / 2f) / worldPixels
        return Pin(atan(sinh(PI * (1 - 2 * wy))) * 180 / PI, wx * 360 - 180)
    }

    fun show(pin: Pin, zoom: Double = max(this.zoom, NEAR)) {
        toFit = null
        this.zoom = zoom
        moveTo(worldX(pin), worldY(pin))
    }

    /** Shows all of them, as close as possible. */
    fun fit(pins: List<Pin>) {
        if (pins.isEmpty()) return
        toFit = pins
        if (width == 0 || height == 0) return // as soon as there is a size
        toFit = null
        val across = pins.maxOf(::worldX) - pins.minOf(::worldX)
        val down = pins.maxOf(::worldY) - pins.minOf(::worldY)
        val margin = 2 * 56 * density
        val scale = min((width - margin) / max(across, 1e-9), (height - margin) / max(down, 1e-9))
        zoom = (ln(max(scale, 1.0) / (TILE * density)) / ln(2.0)).coerceIn(MIN_ZOOM, NEAR)
        moveTo((pins.maxOf(::worldX) + pins.minOf(::worldX)) / 2, (pins.maxOf(::worldY) + pins.minOf(::worldY)) / 2)
    }

    internal fun resize(width: Int, height: Int, density: Float) {
        this.width = width
        this.height = height
        this.density = density
        toFit?.let(::fit)
    }

    internal fun drag(dx: Float, dy: Float) = moveTo(x + dx / worldPixels, y + dy / worldPixels)

    /** Keeps what is under [px], [py] where it is. */
    internal fun zoomBy(factor: Double, px: Float, py: Float) {
        val before = worldPixels
        zoom = (zoom + ln(factor) / ln(2.0)).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val after = worldPixels
        moveTo(x + (px - width / 2f) * (1 / before - 1 / after), y + (py - height / 2f) * (1 / before - 1 / after))
    }

    private fun moveTo(x: Double, y: Double) {
        this.x = x.coerceIn(0.0, 1.0)
        this.y = y.coerceIn(0.0, 1.0)
        onMove()
    }

    companion object {
        /** The size of one picture. */
        internal const val TILE = 256.0
        internal const val MIN_ZOOM = 1.0
        internal const val MAX_ZOOM = 19.0
        const val FAR = 10.0
        /** Close enough to tell buildings apart. */
        const val NEAR = 17.0
        val ISTANBUL = Pin(41.02, 29.0)

        private fun worldX(pin: Pin) = (pin.lon + 180) / 360
        private fun worldY(pin: Pin) = (1 - ln(tan(pin.lat * PI / 180) + 1 / cos(pin.lat * PI / 180)) / PI) / 2
    }
}
