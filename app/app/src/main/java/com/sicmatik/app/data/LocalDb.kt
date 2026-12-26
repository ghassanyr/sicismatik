package com.sicmatik.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction

/** The phone's own copy of everything, so the app opens instantly and works offline. */
class LocalDb(context: Context, name: String? = "sicmatik.db") : SQLiteOpenHelper(context, name, null, 5) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE logs (id TEXT PRIMARY KEY, player TEXT NOT NULL, by TEXT NOT NULL, type TEXT NOT NULL,
               at INTEGER NOT NULL, deleted INTEGER NOT NULL, rating INTEGER NOT NULL, size TEXT NOT NULL,
               duration INTEGER NOT NULL, note TEXT NOT NULL, rev INTEGER NOT NULL, on_server INTEGER NOT NULL,
               updated TEXT NOT NULL, rejected INTEGER NOT NULL, doubted INTEGER NOT NULL DEFAULT 0,
               place TEXT NOT NULL DEFAULT '', lat REAL, lon REAL)""",
        )
        db.execSQL(
            """CREATE TABLE reactions (id TEXT PRIMARY KEY, log TEXT NOT NULL, player TEXT NOT NULL,
               emoji TEXT NOT NULL, deleted INTEGER NOT NULL, rev INTEGER NOT NULL, on_server INTEGER NOT NULL,
               updated TEXT NOT NULL, stars INTEGER NOT NULL DEFAULT 0)""",
        )
        db.execSQL(
            """CREATE TABLE players (id TEXT PRIMARY KEY, name TEXT NOT NULL, pet INTEGER NOT NULL,
               color INTEGER NOT NULL, photo TEXT NOT NULL, position INTEGER NOT NULL, grp TEXT NOT NULL,
               user TEXT NOT NULL, left_at INTEGER, walks INTEGER NOT NULL)""",
        )
        db.execSQL("CREATE TABLE groups (id TEXT PRIMARY KEY, name TEXT NOT NULL, timezone TEXT NOT NULL, code TEXT NOT NULL)")
        db.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)")
    }

    /** Version 1 was from before there were accounts. The server hands everything over after signing in. */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            for (table in listOf("logs", "reactions", "players", "kv")) db.execSQL("DROP TABLE $table")
            onCreate(db)
            return
        }
        // Everything else stays, because there can be logs that weren't sent yet.
        if (oldVersion < 3) db.execSQL("ALTER TABLE logs ADD COLUMN doubted INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE logs ADD COLUMN place TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE reactions ADD COLUMN stars INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL("ALTER TABLE logs ADD COLUMN lat REAL")
        db.execSQL("ALTER TABLE logs ADD COLUMN lon REAL")
    }

    /** Someone else's phone from here on. */
    fun clear() = transaction { for (table in listOf("logs", "reactions", "players", "groups", "kv")) delete(table, null, null) }

    fun logs(): List<LogEntry> = all("logs") {
        LogEntry(
            id = text("id"), playerId = text("player"), byId = text("by"), type = LogType.of(text("type")),
            at = long("at"), deleted = flag("deleted"), rating = int("rating"), size = LogSize.of(text("size")),
            durationSeconds = int("duration"), note = text("note"), rev = int("rev"),
            onServer = flag("on_server"), updated = text("updated"), rejected = flag("rejected"), doubted = flag("doubted"),
            place = text("place"), pin = number("lat")?.let { lat -> number("lon")?.let { Pin(lat, it) } },
        )
    }

    fun reactions(): List<Reaction> = all("reactions") {
        Reaction(
            id = text("id"), logId = text("log"), playerId = text("player"), emoji = text("emoji"), stars = int("stars"),
            deleted = flag("deleted"), rev = int("rev"), onServer = flag("on_server"), updated = text("updated"),
        )
    }

    fun players(): List<Player> = all("players") {
        Player(
            id = text("id"), name = text("name"), isPet = flag("pet"), color = int("color"), photo = text("photo"),
            position = int("position"), group = text("grp"), user = text("user"),
            leftAt = getColumnIndexOrThrow("left_at").let { if (isNull(it)) null else getLong(it) }, walks = flag("walks"),
        )
    }

    fun group(): Group? = all("groups") { Group(text("id"), text("name"), text("timezone"), text("code")) }.firstOrNull()

    fun saveLogs(entries: Collection<LogEntry>) = save("logs", entries) {
        put("id", it.id); put("player", it.playerId); put("by", it.byId); put("type", it.type.wire)
        put("at", it.at); put("deleted", it.deleted); put("rating", it.rating); put("size", it.size?.wire.orEmpty())
        put("duration", it.durationSeconds); put("note", it.note); put("rev", it.rev)
        put("on_server", it.onServer); put("updated", it.updated); put("rejected", it.rejected); put("doubted", it.doubted)
        put("place", it.place); put("lat", it.pin?.lat); put("lon", it.pin?.lon)
    }

    fun saveReactions(entries: Collection<Reaction>) = save("reactions", entries) {
        put("id", it.id); put("log", it.logId); put("player", it.playerId); put("emoji", it.emoji); put("stars", it.stars)
        put("deleted", it.deleted); put("rev", it.rev); put("on_server", it.onServer); put("updated", it.updated)
    }

    /** Takes the place of everyone who was there. */
    fun savePlayers(entries: Collection<Player>) = transaction {
        delete("players", null, null)
        save("players", entries) {
            put("id", it.id); put("name", it.name); put("pet", it.isPet); put("color", it.color)
            put("photo", it.photo); put("position", it.position); put("grp", it.group)
            put("user", it.user); put("left_at", it.leftAt); put("walks", it.walks)
        }
    }

    fun saveGroup(group: Group) = transaction {
        delete("groups", null, null)
        save("groups", listOf(group)) { put("id", it.id); put("name", it.name); put("timezone", it.timezone); put("code", it.inviteCode) }
    }

    fun deleteLogs(ids: Collection<String>) = transaction { for (id in ids) delete("logs", "id = ?", arrayOf(id)) }

    fun deleteReactions(ids: Collection<String>) = transaction { for (id in ids) delete("reactions", "id = ?", arrayOf(id)) }

    operator fun get(key: String): String? =
        readableDatabase.rawQuery("SELECT v FROM kv WHERE k = ?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    operator fun set(key: String, value: String?) {
        if (value == null) {
            writableDatabase.delete("kv", "k = ?", arrayOf(key))
        } else {
            writableDatabase.replace("kv", null, ContentValues().apply { put("k", key); put("v", value) })
        }
    }

    private fun <T> all(table: String, read: Cursor.() -> T): List<T> =
        readableDatabase.query(table, null, null, null, null, null, null).use { c ->
            buildList(c.count) { while (c.moveToNext()) add(c.read()) }
        }

    private fun <T> save(table: String, items: Collection<T>, fill: ContentValues.(T) -> Unit) {
        if (items.isEmpty()) return
        transaction { items.forEach { replaceOrThrow(table, null, ContentValues().apply { fill(it) }) } }
    }

    private fun transaction(work: SQLiteDatabase.() -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.work()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

private fun Cursor.text(name: String): String = getString(getColumnIndexOrThrow(name))
private fun Cursor.int(name: String): Int = getInt(getColumnIndexOrThrow(name))
private fun Cursor.long(name: String): Long = getLong(getColumnIndexOrThrow(name))
private fun Cursor.number(name: String): Double? = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getDouble(it) }
private fun Cursor.flag(name: String): Boolean = int(name) != 0
