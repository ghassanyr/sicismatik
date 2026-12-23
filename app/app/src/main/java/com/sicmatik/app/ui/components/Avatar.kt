package com.sicmatik.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import androidx.collection.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.sicmatik.app.R
import com.sicmatik.app.data.Repository
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.theme.Baloo
import com.sicmatik.app.ui.theme.palette
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Profile photos, kept on the phone. A new photo gets a new file name, so these never go stale. */
class PhotoStore(context: Context, private val repository: Repository) {
    private val dir = File(context.cacheDir, "photos")
    private val memory = LruCache<String, ImageBitmap>(12)

    fun cached(player: Player): ImageBitmap? = if (player.photo.isEmpty()) null else memory[player.photo]

    /** Only from this phone, so it never waits for the internet. */
    suspend fun saved(player: Player): ImageBitmap? = cached(player) ?: withContext(Dispatchers.IO) {
        val file = File(dir, player.photo)
        if (player.photo.isEmpty() || !file.exists()) null else show(player, file.readBytes())
    }

    suspend fun load(player: Player): ImageBitmap? = saved(player) ?: withContext(Dispatchers.IO) {
        if (player.photo.isEmpty()) return@withContext null
        try {
            val bytes = repository.photo(player.id, player.photo)
            dir.mkdirs()
            // Renamed when complete, because the app and the widget can both be reading.
            val part = File.createTempFile("photo", null, dir)
            part.writeBytes(bytes)
            part.renameTo(File(dir, player.photo))
            show(player, bytes)
        } catch (_: IOException) {
            null // offline: the initial is shown until next time
        }
    }

    fun clear() {
        memory.evictAll()
        dir.deleteRecursively()
    }

    private fun show(player: Player, jpeg: ByteArray) =
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap()?.also { memory.put(player.photo, it) }
}

val LocalPhotos = staticCompositionLocalOf<PhotoStore?> { null }

/** A pet that has to be taken out is a dog. The others could be anything. */
fun petPicture(pet: Player): Int = if (pet.walks) R.drawable.ic_dog else R.drawable.ic_paw

fun initial(player: Player): String = player.name.trim().take(1).uppercase(Locale.getDefault()).ifEmpty { "?" }

/** Readable ink for text on a player's colour. */
fun inkOn(color: Color): Color = if (color.luminance() > 0.35f) Color(0xFF43281A) else Color.White

/** Someone who left has no colour any more. */
fun colorOf(player: Player): Color = if (player.hasLeft) Color(0xFFB3ACA6) else Color(player.color)

private val Greyed = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
fun Avatar(player: Player, size: Dp, modifier: Modifier = Modifier) {
    val photos = LocalPhotos.current
    val photo by produceState(photos?.cached(player), player.photo, photos) { value = photos?.load(player) }
    val color = colorOf(player)
    val filter = if (player.hasLeft) Greyed else null

    Box(modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        val bitmap = photo
        when {
            bitmap != null -> Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = filter)
            player.isPet -> {
                Box(Modifier.fillMaxSize().background(if (player.hasLeft) palette.line else Color(0xFFFFE9BD)))
                Image(painterResource(petPicture(player)), null, Modifier.size(size * 0.86f), colorFilter = filter)
            }
            else -> Text(
                initial(player),
                color = inkOn(color),
                style = TextStyle(
                    fontFamily = Baloo, fontWeight = FontWeight(800),
                    fontSize = with(LocalDensity.current) { (size * 0.5f).toSp() },
                ),
            )
        }
    }
}
