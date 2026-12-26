package com.sicmatik.app.ui.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import com.sicmatik.app.R
import com.sicmatik.app.domain.Pin
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min

/** Draws the map, and moves it under your fingers unless it is [still]. */
@SuppressLint("ViewConstructor")
class MapView(context: Context, private val tiles: Tiles?, private val camera: Camera, private val still: Boolean) : View(context) {
    /** A sign with a [label], or a pin without one. */
    data class Marker(val pin: Pin, val label: String = "", val chosen: Boolean = false)

    var markers: List<Marker> = emptyList()
        set(value) { field = value; invalidate() }

    /** With its place in [markers], or null for the map itself. */
    var onTap: (Int?) -> Unit = {}
    var onCredit: () -> Unit = {}

    var dark = false
        set(value) {
            field = value
            picture.colorFilter = if (value) DARK else null
            empty.color = if (value) Color.rgb(0x33, 0x26, 0x1C) else Color.rgb(0xF2, 0xEF, 0xE9)
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val empty = Paint().apply { color = Color.rgb(0xF2, 0xEF, 0xE9) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resources.getFont(R.font.baloo2_bold)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
        color = INK
    }
    private val credit = context.getString(R.string.map_credit)
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f * density }
    private val pin = context.getDrawable(R.drawable.ic_pin)!!
    private val part = Rect()
    private val box = RectF()
    private val creditBox = RectF()

    private val loaded: () -> Unit = { postInvalidate() }
    private val scroller = OverScroller(context)
    private var flungX = 0
    private var flungY = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tiles?.listeners?.add(loaded)
        camera.onMove = { invalidate() }
    }

    override fun onDetachedFromWindow() {
        tiles?.listeners?.remove(loaded)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = camera.resize(w, h, density)

    // --- fingers -----------------------------------------------------------------------

    private val pinches = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            camera.zoomBy(detector.scaleFactor.toDouble(), detector.focusX, detector.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(first: MotionEvent?, now: MotionEvent, dx: Float, dy: Float): Boolean {
            camera.drag(dx, dy)
            return true
        }

        override fun onFling(first: MotionEvent?, now: MotionEvent, vx: Float, vy: Float): Boolean {
            flungX = 0
            flungY = 0
            scroller.fling(0, 0, -vx.toInt(), -vy.toInt(), -20_000, 20_000, -20_000, 20_000)
            postInvalidateOnAnimation()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            camera.zoomBy(2.0, e.x, e.y)
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            performClick()
            if (creditBox.contains(e.x, e.y)) onCredit() else onTap(markerAt(e.x, e.y))
            return true
        }
    })

    private fun markerAt(x: Float, y: Float): Int? = markers.indices
        .map { it to hypot(camera.screenX(markers[it].pin) - x, camera.screenY(markers[it].pin) - LIFT * density - y) }
        .filter { it.second < 30 * density }.minByOrNull { it.second }?.first

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (still) return false
        pinches.onTouchEvent(e)
        if (!pinches.isInProgress) gestures.onTouchEvent(e)
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        camera.drag((scroller.currX - flungX).toFloat(), (scroller.currY - flungY).toFloat())
        flungX = scroller.currX
        flungY = scroller.currY
        postInvalidateOnAnimation()
    }

    // --- drawing -----------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        canvas.drawPaint(empty)
        if (tiles != null) drawTiles(canvas, tiles)
        for (marker in markers.sortedBy { it.chosen }) draw(canvas, marker)
        drawCredit(canvas)
    }

    private fun drawTiles(canvas: Canvas, tiles: Tiles) {
        val zoom = floor(camera.zoom + 0.35).toInt().coerceIn(0, Camera.MAX_ZOOM.toInt())
        val count = 1 shl zoom
        val size = camera.worldPixels / count
        val left = camera.x * count - width / 2 / size
        val top = camera.y * count - height / 2 / size
        for (y in floor(top).toInt()..floor(top + height / size).toInt()) {
            for (x in floor(left).toInt()..floor(left + width / size).toInt()) {
                if (x !in 0 until count || y !in 0 until count) continue
                box.set(((x - left) * size).toFloat(), ((y - top) * size).toFloat(), ((x + 1 - left) * size).toFloat(), ((y + 1 - top) * size).toFloat())
                // Until a picture arrives, show the same part of a coarser one.
                for (up in 0..min(4, zoom)) {
                    val tile = tiles.get(zoom - up, x shr up, y shr up, load = up == 0) ?: continue
                    val piece = tile.width shr up
                    val px = (x and ((1 shl up) - 1)) * piece
                    val py = (y and ((1 shl up) - 1)) * piece
                    part.set(px, py, px + piece, py + piece)
                    canvas.drawBitmap(tile, part, box, picture)
                    break
                }
            }
        }
    }

    private fun draw(canvas: Canvas, marker: Marker) {
        val x = camera.screenX(marker.pin)
        val y = camera.screenY(marker.pin)
        if (abs(x - width / 2) > width || abs(y - height / 2) > height) return
        if (marker.label.isEmpty()) {
            val scale = if (marker.chosen) 1.25f else 1f
            val w = pin.intrinsicWidth * scale / 2
            pin.setBounds((x - w).toInt(), (y - pin.intrinsicHeight * scale).toInt(), (x + w).toInt(), y.toInt())
            pin.draw(canvas)
            return
        }
        // A sign on a dot, so you can see where it points.
        fill.color = if (marker.chosen) BROWN else CREAM
        canvas.drawCircle(x, y, 5 * density, fill)
        fill.color = if (marker.chosen) CREAM else BROWN
        canvas.drawCircle(x, y, 3 * density, fill)
        val half = text.measureText(marker.label) / 2 + 11 * density
        val tall = text.textSize * 0.95f
        val middle = y - LIFT * density
        box.set(x - half, middle - tall, x + half, middle + tall)
        fill.color = if (marker.chosen) BROWN else CREAM
        canvas.drawRoundRect(box, tall, tall, fill)
        box.inset(2 * density, 2 * density)
        fill.color = GOLD
        canvas.drawRoundRect(box, tall, tall, fill)
        canvas.drawText(marker.label, x, middle - (text.ascent() + text.descent()) / 2, text)
    }

    private fun drawCredit(canvas: Canvas) {
        val pad = 6 * density
        val right = width - if (still) 18 * density else 0f // a small map has round corners
        creditBox.set(right - small.measureText(credit) - 2 * pad, height - 18 * density, right, height.toFloat())
        fill.color = if (dark) Color.argb(200, 0x2B, 0x1D, 0x13) else Color.argb(210, 0xFF, 0xFC, 0xF5)
        canvas.drawRect(creditBox, fill)
        small.color = if (dark) Color.rgb(0xFC, 0xEB, 0xD0) else INK
        canvas.drawText(credit, creditBox.left + pad, creditBox.centerY() - (small.ascent() + small.descent()) / 2, small)
    }

    private companion object {
        /** How far a sign is above its place, in dp. The middle of a pin is about as high. */
        const val LIFT = 24
        val INK = Color.rgb(0x43, 0x28, 0x1A)
        val BROWN = Color.rgb(0x5F, 0x37, 0x1C)
        val CREAM = Color.rgb(0xFF, 0xFC, 0xF5)
        val GOLD = Color.rgb(0xFF, 0xC5, 0x31)

        /** Turns light into dark but keeps the hues: water stays blue, and parks green. */
        val DARK = ColorMatrixColorFilter(ColorMatrix().apply {
            setScale(0.78f, 0.76f, 0.74f, 1f)
            preConcat(ColorMatrix(floatArrayOf(
                0.574f, -1.430f, -0.144f, 0f, 255f,
                -0.426f, -0.430f, -0.144f, 0f, 255f,
                -0.426f, -1.430f, 0.856f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            )))
            postConcat(ColorMatrix(floatArrayOf(
                1f, 0f, 0f, 0f, 34f,
                0f, 1f, 0f, 0f, 24f,
                0f, 0f, 1f, 0f, 16f,
                0f, 0f, 0f, 1f, 0f,
            )))
        })
    }
}
