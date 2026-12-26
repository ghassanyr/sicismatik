package com.sicmatik.app.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.staticCompositionLocalOf
import com.sicmatik.app.BuildConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request

/** The square pictures that make up the map, as they are needed. */
class Tiles(private val source: Source, private val workers: Executor = NewestFirst()) {
    fun interface Source {
        /** Null when there is none. Can take a while. */
        fun load(zoom: Int, x: Int, y: Int): Bitmap?
        fun clear() {}
    }

    private val memory = object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    private val asked = HashSet<Long>()
    private val retryAt = HashMap<Long, Long>()

    /** Told when a picture came in, on any thread. */
    internal val listeners = CopyOnWriteArraySet<() -> Unit>()

    /** What is there already. The rest is fetched, unless [load] is off. */
    fun get(zoom: Int, x: Int, y: Int, load: Boolean = true): Bitmap? {
        val key = (zoom.toLong() shl 48) or (x.toLong() shl 24) or y.toLong()
        memory.get(key)?.let { return it }
        if (!load) return null
        synchronized(asked) {
            if (System.currentTimeMillis() < (retryAt[key] ?: 0) || !asked.add(key)) return null
        }
        workers.execute {
            val picture = runCatching { source.load(zoom, x, y) }.getOrNull()
            if (picture != null) memory.put(key, picture)
            synchronized(asked) {
                asked -= key
                if (picture == null) retryAt[key] = System.currentTimeMillis() + 15_000 else retryAt -= key
            }
            if (picture != null) listeners.forEach { it() }
        }
        return memory.get(key)
    }

    /** They show where someone has been looking. */
    fun clear() {
        (workers as? NewestFirst)?.queue?.clear()
        synchronized(asked) { asked.clear(); retryAt.clear() }
        memory.evictAll()
        source.clear()
    }

    /** So what is on screen now comes before what was passed on the way. */
    private class NewestFirst : ThreadPoolExecutor(
        2, 2, 10, TimeUnit.SECONDS, object : LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) },
    ) {
        init { allowCoreThreadTimeOut(true) }
    }
}

/**
 * OpenStreetMap's own pictures, following its rules (operations.osmfoundation.org/policies/tiles): the app says who
 * it is, only asks for what is on screen, and keeps every picture for as long as the server says.
 * This has a client of its own, so nothing about the person using the app goes along.
 */
class OpenStreetMap(folder: File, private val server: String = "https://tile.openstreetmap.org") : Tiles.Source {
    constructor(context: Context) : this(File(context.cacheDir, "map"))

    private val cache = Cache(folder, 100L * 1024 * 1024)
    private val client by lazy { OkHttpClient.Builder().cache(cache).connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build() }

    override fun load(zoom: Int, x: Int, y: Int): Bitmap? {
        val request = Request.Builder().url("$server/$zoom/$x/$y.png").header("User-Agent", "Sicismatik/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})").build()
        val picture = try {
            fetch(request)
        } catch (_: IOException) {
            null
        } ?: fetch(request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build()) // an old one is better than none
        val small = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        return picture?.let { BitmapFactory.decodeByteArray(it, 0, it.size, small) }
    }

    private fun fetch(request: Request): ByteArray? = client.newCall(request).execute().use { if (it.isSuccessful) it.body.bytes() else null }

    override fun clear() {
        try {
            cache.evictAll()
        } catch (_: IOException) {
            // Android clears it when it needs the room.
        }
    }
}

val LocalTiles = staticCompositionLocalOf<Tiles?> { null }
