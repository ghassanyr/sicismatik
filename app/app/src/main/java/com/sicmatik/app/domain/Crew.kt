package com.sicmatik.app.domain

/** Your group, the seat you have in it, and who else is there. */
data class Crew(
    val group: Group,
    /** Your seat. */
    val me: String,
    /** Everyone who sits or sat in this group, and your own seats in earlier groups. In a fixed order. */
    val players: List<Player>,
) {
    val self = players.first { it.id == me }

    /** Including those who left. They stay visible in the weeks they played in. */
    val everyone = players.filter { it.group == group.id }
    val members = everyone.filter { !it.hasLeft }
    val people = members.filter { !it.isPet }
    val pets = members.filter { it.isPet }

    /** All of your own seats, this one and earlier ones. */
    private val seats = players.filter { it.user == self.user }.mapTo(HashSet()) { it.id }
    val weeks = Weeks(group.zone)

    fun find(id: String?) = everyone.find { it.id == id }

    /** Everything you logged, whichever group you were in. */
    fun mine(logs: Collection<LogEntry>) = logs.filter { it.playerId in seats }

    companion object {
        fun of(group: Group?, me: String?, players: List<Player>): Crew? =
            if (group == null || me == null || players.none { it.id == me && it.group == group.id }) null
            else Crew(group, me, players.sortedBy { it.position })
    }
}
