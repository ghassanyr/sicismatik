package com.sicmatik.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import com.sicmatik.app.R
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.components.colorOf
import com.sicmatik.app.ui.components.initial
import com.sicmatik.app.ui.components.inkOn
import com.sicmatik.app.ui.components.petPicture
import kotlin.math.roundToInt

/** Pictures for the widget. Older phones can't clip or overlap things inside a widget, so that is done here. */
internal object Throne {
    private const val GOLD = 0xFFFFC531.toInt()
    private const val GOLD_EDGE = 0xFFD98F00.toInt()
    private const val PET_BACKGROUND = 0xFFFFE9BD.toInt()

    private const val MOST_FACES = 4
    private val Greyed = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })

    /** A round face: the photo, or else a pet or an initial. */
    fun face(context: Context, player: Player, photo: Bitmap?, size: Int): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { Canvas(it).face(context, player, photo, 0f, 0f, size.toFloat()) }

    /** Whoever leads, crowned, in a gold ring. More than one when they are level, nobody when the week is still empty. */
    fun picture(context: Context, everyone: List<Player>, photos: Map<String, Bitmap>): Bitmap {
        val leaders = everyone.take(MOST_FACES)
        val seats = leaders.size.coerceAtLeast(1)
        val ring = if (seats == 1) 260f else 170f
        val edge = ring * 0.03f
        val above = ring * 0.27f // how far the crown sticks out
        val step = ring * 0.9f
        val bitmap = Bitmap.createBitmap((ring + step * (seats - 1)).roundToInt(), (above + ring + edge).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // The first one goes on last, so nobody covers their face.
        for (i in seats - 1 downTo 0) {
            val left = i * step
            val radius = ring / 2
            canvas.drawCircle(left + radius, above + radius + edge, radius, paint.apply { color = GOLD_EDGE })
            canvas.drawCircle(left + radius, above + radius, radius, paint.apply { color = GOLD })
            val border = ring * 0.045f
            val leader = leaders.getOrNull(i)
            if (leader == null) {
                canvas.drawCircle(left + radius, above + radius, radius - border, paint.apply { color = PET_BACKGROUND })
                canvas.crown(context, left + radius, above + radius, ring * 0.52f, 0f)
            } else {
                canvas.face(context, leader, photos[leader.id], left + border, above + border, ring - border * 2)
                canvas.crown(context, left + radius, above * 0.98f, ring * 0.5f, -8f)
            }
        }
        return bitmap
    }

    /** Without a crown, but in the same frame as [picture] has for one leader, so that faces next to each other line up. */
    fun seat(context: Context, player: Player, photo: Bitmap?): Bitmap {
        val ring = 260f
        val above = ring * 0.27f
        val border = ring * 0.045f
        return Bitmap.createBitmap(ring.roundToInt(), (above + ring * 1.03f).roundToInt(), Bitmap.Config.ARGB_8888)
            .also { Canvas(it).face(context, player, photo, border, above + border, ring - border * 2) }
    }

    private fun Canvas.crown(context: Context, centerX: Float, centerY: Float, size: Float, tilt: Float) {
        val half = (size / 2).roundToInt()
        save()
        translate(centerX, centerY)
        rotate(tilt)
        context.getDrawable(R.drawable.ic_crown)!!.apply { setBounds(-half, -half, half, half) }.draw(this)
        restore()
    }

    private fun Canvas.face(context: Context, player: Player, photo: Bitmap?, left: Float, top: Float, size: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val radius = size / 2
        val (x, y) = left + radius to top + radius
        if (photo != null) {
            // Halving first keeps small faces from looking jagged.
            var photo: Bitmap = photo
            while (minOf(photo.width, photo.height) > size * 2) photo = Bitmap.createScaledBitmap(photo, photo.width / 2, photo.height / 2, true)
            val scale = size / minOf(photo.width, photo.height)
            paint.shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(x - photo.width * scale / 2, y - photo.height * scale / 2)
                })
            }
            if (player.hasLeft) paint.colorFilter = Greyed
            drawCircle(x, y, radius, paint)
            return
        }
        val color = colorOf(player)
        paint.color = if (player.isPet) PET_BACKGROUND else color.toArgb()
        drawCircle(x, y, radius, paint)
        if (player.isPet) {
            val inset = size * 0.07f
            context.getDrawable(petPicture(player))!!.apply {
                setBounds((left + inset).roundToInt(), (top + inset).roundToInt(), (left + size - inset).roundToInt(), (top + size - inset).roundToInt())
            }.draw(this)
            return
        }
        paint.color = inkOn(color).toArgb()
        paint.typeface = context.resources.getFont(R.font.baloo2_extrabold)
        paint.textSize = size * 0.5f
        paint.textAlign = Paint.Align.CENTER
        val capital = Rect().also { paint.getTextBounds("H", 0, 1, it) } // the same height for Ç and İ
        drawText(initial(player), x, y - capital.exactCenterY(), paint)
    }
}
