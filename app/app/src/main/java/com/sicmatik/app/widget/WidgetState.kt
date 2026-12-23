package com.sicmatik.app.widget

import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Scoring
import com.sicmatik.app.domain.Standing
import com.sicmatik.app.domain.Weeks

/** Everything the widget shows. Null when nobody has claimed this phone yet. */
data class WidgetState(
    val player: Player,
    /** This week, best first. */
    val standings: List<Standing>,
    val undo: LogEntry?,
) {
    /** On the throne: everyone level at the top, or nobody while the week is still empty. */
    val leaders get() = standings.filter { it.rank == 1 && it.points > 0 }

    companion object {
        fun of(
            players: List<Player>, logs: Collection<LogEntry>, me: String?, forDog: Boolean, undoId: String?, now: Long,
        ): WidgetState? {
            val self = players.find { it.id == me } ?: return null
            return WidgetState(
                player = players.find { it.isDog && forDog } ?: self,
                standings = Scoring.week(players, logs, Weeks.startOf(now)),
                undo = logs.find { it.id == undoId && !it.deleted },
            )
        }
    }
}
