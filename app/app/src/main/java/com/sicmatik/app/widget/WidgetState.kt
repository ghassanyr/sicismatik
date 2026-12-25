package com.sicmatik.app.widget

import com.sicmatik.app.data.WidgetAsk
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Scoring
import com.sicmatik.app.domain.Standing

/** Everything the widget shows. Null when nobody has signed in on this phone yet. */
data class WidgetState(
    val player: Player,
    /** This week, best first. */
    val standings: List<Standing>,
    val undo: LogEntry?,
    /** What the widget wants to be sure about before logging it. Goes before [undo]. */
    val ask: LogType?,
    /** There are pets to log for as well. */
    val canSwitch: Boolean,
) {
    val isAsking get() = ask != null || undo != null

    /** On the throne: everyone level at the top, or nobody while the week is still empty. */
    val leaders get() = standings.filter { it.rank == 1 && it.points > 0 }

    /** Best first. Nobody while the week is still empty. */
    val topThree get() = if (leaders.isEmpty()) emptyList() else standings.take(3)

    /** The next ones, as many as there is room for. You are always one of them. */
    val runnersUp: List<Standing> get() {
        val rest = standings - leaders.toSet()
        val you = rest.drop(ROOM - 1).find { it.player.id == player.id }
        return if (you == null) rest.take(ROOM) else rest.take(ROOM - 1) + you
    }

    companion object {
        private const val ROOM = 3

        /** [petId] is who the buttons are for, when that isn't you. */
        fun of(crew: Crew?, logs: Collection<LogEntry>, petId: String?, undoId: String?, now: Long, ask: WidgetAsk? = null): WidgetState? {
            if (crew == null) return null
            val player = crew.pets.find { it.id == petId } ?: crew.self
            return WidgetState(
                player = player,
                standings = Scoring.week(crew.everyone, logs, crew.weeks, crew.weeks.startOf(now)),
                undo = logs.find { it.id == undoId && !it.deleted },
                ask = ask?.takeIf { it.playerId == player.id }?.type,
                canSwitch = crew.pets.isNotEmpty(),
            )
        }
    }
}
