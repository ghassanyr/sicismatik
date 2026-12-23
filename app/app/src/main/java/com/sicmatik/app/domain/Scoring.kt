package com.sicmatik.app.domain

import java.time.LocalDate

data class Standing(
    val player: Player,
    val shits: Int,
    val pisses: Int,
    /** 1 is first. Ties share a rank. */
    val rank: Int,
    val shitCrown: Boolean,
    val pissCrown: Boolean,
) {
    val points get() = shits * LogType.Shit.points + pisses * LogType.Piss.points
}

data class WeekResult(val week: LocalDate, val standings: List<Standing>) {
    val winners get() = standings.filter { it.rank == 1 && it.points > 0 }
}

object Scoring {
    /**
     * Best first. Players on equal points keep their fixed order, so the podium doesn't flicker.
     * Someone who left the group is only in it if they scored.
     */
    fun standings(everyone: Collection<Player>, logs: Collection<LogEntry>): List<Standing> {
        val counted = logs.filter { !it.deleted && !it.rejected }.groupBy { it.playerId }
        val players = everyone.filter { !it.hasLeft || it.id in counted }
        val counts = players.associate { p ->
            val mine = counted[p.id].orEmpty()
            val shits = mine.count { it.type == LogType.Shit }
            p.id to (shits to mine.size - shits)
        }
        val maxShits = counts.values.maxOfOrNull { it.first } ?: 0
        val maxPisses = counts.values.maxOfOrNull { it.second } ?: 0
        fun points(id: String) = counts.getValue(id).let { (s, p) -> s * LogType.Shit.points + p * LogType.Piss.points }

        return players
            .sortedWith(compareByDescending<Player> { points(it.id) }.thenBy { it.position })
            .map { p ->
                val (shits, pisses) = counts.getValue(p.id)
                Standing(
                    player = p,
                    shits = shits,
                    pisses = pisses,
                    rank = 1 + players.count { points(it.id) > points(p.id) },
                    shitCrown = shits > 0 && shits == maxShits,
                    pissCrown = pisses > 0 && pisses == maxPisses,
                )
            }
    }

    fun week(players: Collection<Player>, logs: Collection<LogEntry>, weeks: Weeks, week: LocalDate): List<Standing> {
        val range = weeks.millis(week) until weeks.endMillis(week)
        return standings(players, logs.filter { it.at in range })
    }

    /** Finished weeks that had at least one log, newest first. */
    fun history(players: Collection<Player>, logs: Collection<LogEntry>, weeks: Weeks, now: Long): List<WeekResult> {
        val current = weeks.startOf(now)
        return logs.filter { !it.deleted && !it.rejected }
            .groupBy { weeks.startOf(it.at) }
            .filterKeys { it < current }
            .toSortedMap(reverseOrder())
            .map { (week, entries) -> WeekResult(week, standings(players, entries)) }
    }
}
