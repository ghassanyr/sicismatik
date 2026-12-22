package com.sicmatik.app.domain

/** Points must match the week_scores view on the server. */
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

data class Player(
    val id: String,
    val name: String,
    val isDog: Boolean,
    val color: Int,
    /** File name on the server, empty when there is no photo. */
    val photo: String,
    val position: Int,
) {
    val isFree get() = name.isBlank()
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
    /** Whose phone it came from. Differs from [playerId] when someone logs for the dog. */
    val byId: String,
    val type: LogType,
    val at: Long,
    val deleted: Boolean = false,
    val rating: Int = 0,
    val size: LogSize? = null,
    val durationSeconds: Int = 0,
    val note: String = "",
    override val rev: Int = 0,
    override val onServer: Boolean = false,
    override val updated: String = "",
    /** The server refused it, for example because it was more than 48 hours old. */
    val rejected: Boolean = false,
) : Syncable {
    val hasDetails get() = rating > 0 || size != null || durationSeconds > 0 || note.isNotEmpty()
}

data class Reaction(
    override val id: String,
    val logId: String,
    val playerId: String,
    val emoji: String,
    val deleted: Boolean = false,
    override val rev: Int = 0,
    override val onServer: Boolean = false,
    override val updated: String = "",
) : Syncable
