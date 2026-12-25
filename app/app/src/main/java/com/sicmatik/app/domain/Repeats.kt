package com.sicmatik.app.domain

import kotlin.math.abs

/** The same player logging the same thing again within a few minutes. It counts, but it is suspicious. */
object Repeats {
    /** The same as in the server's push.js, which sends these without a sound. */
    const val WITHIN = 5 * 60_000L

    /** What a new log would repeat. */
    data class Earlier(val log: LogEntry, val minutes: Int)

    /** The [number]th in a row, all of them within [minutes]. */
    data class Mark(val number: Int, val minutes: Int)

    /** A dog on a walk pisses on every tree. */
    private fun suspicious(player: Player, type: LogType) = !(player.isPet && type == LogType.Piss)

    private fun minutes(from: Long, to: Long) = (abs(to - from) / 60_000).toInt().coerceAtLeast(1)

    fun before(logs: Collection<LogEntry>, player: Player, type: LogType, now: Long): Earlier? {
        if (!suspicious(player, type)) return null
        return logs
            // Someone else's clock can be a little ahead.
            .filter { it.playerId == player.id && it.type == type && !it.deleted && !it.rejected && abs(now - it.at) < WITHIN }
            .maxByOrNull { it.at }
            ?.let { Earlier(it, minutes(it.at, now)) }
    }

    /** By log, only for those that repeat another. */
    fun marks(logs: Collection<LogEntry>, players: Collection<Player>): Map<String, Mark> = buildMap {
        val known = players.associateBy { it.id }
        val kinds = logs.filter { !it.deleted && !it.rejected }.groupBy { it.playerId to it.type }
        for ((kind, same) in kinds) {
            val player = known[kind.first] ?: continue
            if (!suspicious(player, kind.second)) continue
            var first: LogEntry? = null
            var last: LogEntry? = null
            var number = 0
            for (log in same.sortedWith(compareBy({ it.at }, { it.id }))) {
                if (last == null || log.at - last.at >= WITHIN) {
                    first = log
                    number = 0
                }
                number++
                if (number > 1) put(log.id, Mark(number, minutes(first!!.at, log.at)))
                last = log
            }
        }
    }
}
