package com.sicmatik.app.domain

import java.time.DateTimeException
import java.time.ZoneId

/** Points must match POINTS in the server's push.js. */
enum class LogType(val wire: String, val points: Int) {
    Shit("shit", 3),
    Piss("piss", 1);

    companion object {
        fun of(wire: String) = if (wire == Piss.wire) Piss else Shit
    }
}

enum class LogSize(val wire: String) {
    Small("small"), Medium("medium"), Large("large"), Legendary("legendary");

    companion object {
        fun of(wire: String) = entries.find { it.wire == wire }
    }
}

/** A private group. Only its members can see each other. */
data class Group(
    val id: String,
    /** Empty until someone gives it one. */
    val name: String,
    val timezone: String,
    val inviteCode: String,
) {
    /** Decides when a week starts and ends, for everyone in the group. */
    val zone: ZoneId = try {
        ZoneId.of(timezone)
    } catch (_: DateTimeException) {
        ZoneId.of("Europe/Istanbul") // a zone this phone has never heard of
    }

    companion object {
        /** People and pets together. The server decides, this only saves asking it. */
        const val LIMIT = 8
    }
}

/** A seat in a group. Someone who changes groups gets another one, and the old one keeps its logs. */
data class Player(
    val id: String,
    val name: String,
    val isPet: Boolean,
    val color: Int,
    /** File name on the server, empty when there is no photo. */
    val photo: String,
    val position: Int,
    val group: String = "",
    /** The account it belongs to. Empty for pets, and for someone from before there were accounts. */
    val user: String = "",
    /** When they left the group, or null while they are in it. */
    val leftAt: Long? = null,
    /** A pet that has to go out, so there are reminders about it. */
    val walks: Boolean = false,
) {
    val hasLeft get() = leftAt != null
}

/** Anything that is saved on the phone first and sent to the server later. */
interface Syncable {
    val id: String

    /** 0 when the server has this version, otherwise it grows with every local change. */
    val rev: Int
    val onServer: Boolean

    /** The server's timestamp of the version we have, to ignore older ones that arrive late. */
    val updated: String
}

data class LogEntry(
    override val id: String,
    val playerId: String,
    /** Whose phone it came from. Differs from [playerId] when someone logs for a pet. */
    val byId: String,
    val type: LogType,
    val at: Long,
    val deleted: Boolean = false,
    val rating: Int = 0,
    val size: LogSize? = null,
    val durationSeconds: Int = 0,
    val note: String = "",
    /** Where it happened, in your own words. */
    val place: String = "",
    /** And exactly where, on the map. */
    val pin: Pin? = null,
    override val rev: Int = 0,
    override val onServer: Boolean = false,
    override val updated: String = "",
    /** The server refused it, for example because it was more than 48 hours old. */
    val rejected: Boolean = false,
    /** Most of the group called bullshit. Only the server decides that. */
    val doubted: Boolean = false,
) : Syncable {
    /** Worth points. */
    val counts get() = !deleted && !rejected && !doubted
    val hasPlace get() = place.isNotEmpty() || pin != null

    /**
     * With what was changed from [shown] to [draft]. The rest stays as it is, because there can be a note and a place
     * on it that you don't get to see, from someone you blocked.
     */
    fun edited(shown: LogEntry, draft: LogEntry) = copy(
        at = draft.at, rating = draft.rating, size = draft.size, durationSeconds = draft.durationSeconds,
        note = if (draft.note.trim() == shown.note) note else draft.note.trim(),
        place = if (draft.place.trim() == shown.place) place else draft.place.trim(),
        pin = if (draft.pin == shown.pin) pin else draft.pin,
    )
}

/** What one player thinks of one log. */
data class Reaction(
    override val id: String,
    val logId: String,
    val playerId: String,
    /** Empty when there are only [stars]. */
    val emoji: String,
    val deleted: Boolean = false,
    /** For the place, 1 to 5, or 0. */
    val stars: Int = 0,
    override val rev: Int = 0,
    override val onServer: Boolean = false,
    override val updated: String = "",
) : Syncable

/** What friends think of the place, on average. Null when nobody rated it. */
fun Collection<Reaction>.stars(): Double? = map { it.stars }.filter { it > 0 }.ifEmpty { null }?.average()
