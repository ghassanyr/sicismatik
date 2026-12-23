package com.sicmatik.app.widget

import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Scoring
import com.sicmatik.app.domain.Standing
import com.sicmatik.app.domain.Weeks
import java.time.Instant
import java.time.ZoneId

/** Everything the widget shows. Null when nobody has claimed this phone yet. */
data class WidgetState(
    val player: Player,
    val shitsToday: Int,
    val pissesToday: Int,
    /** This week, best first. */
    val standings: List<Standing>,
    val undo: LogEntry?,
) {
    companion object {
        fun of(
            players: List<Player>, logs: Collection<LogEntry>, me: String?, forDog: Boolean, undoId: String?, now: Long, zone: ZoneId,
        ): WidgetState? {
            val self = players.find { it.id == me } ?: return null
            val player = players.find { it.isDog && forDog } ?: self
            val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
            val today = logs.filter { it.playerId == player.id && it.at >= midnight && !it.deleted && !it.rejected }
            return WidgetState(
                player = player,
                shitsToday = today.count { it.type == LogType.Shit },
                pissesToday = today.count { it.type == LogType.Piss },
                standings = Scoring.week(players, logs, Weeks.startOf(now)),
                undo = logs.find { it.id == undoId && !it.deleted },
            )
        }
    }
}
