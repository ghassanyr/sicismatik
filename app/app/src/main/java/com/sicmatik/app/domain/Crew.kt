package com.sicmatik.app.domain

/** Your group, the seat you have in it, and who else is there. */
data class Crew(
    val group: Group,
    /** Your seat. */
    val me: String,
    /** Everyone who sits or sat in this group, and your own seats in earlier groups. In a fixed order. */
    val players: List<Player>,
    /** The accounts you blocked. They still count, but you don't see their photo, notes and reactions. */
    val blocked: Set<String> = emptySet(),
) {
    val self = players.first { it.id == me }

    /** Including those who left. They stay visible in the weeks they played in. */
    val everyone = players.filter { it.group == group.id }.map { if (isBlocked(it)) it.copy(photo = "") else it }
    val members = everyone.filter { !it.hasLeft }
    val people = members.filter { !it.isPet }
    val pets = members.filter { it.isPet }

    /** All of your own seats, this one and earlier ones. */
    private val seats = players.filter { it.user == self.user }.mapTo(HashSet()) { it.id }
    val weeks = Weeks(group.zone)

    fun isBlocked(player: Player) = player.user.isNotEmpty() && player.user in blocked

    private val silenced = players.filter(::isBlocked).mapTo(HashSet()) { it.id }

    /** What you get to see of a log. */
    fun shown(log: LogEntry) = if (log.playerId in silenced || log.byId in silenced) log.copy(note = "", place = "", pin = null) else log

    fun shown(reactions: List<Reaction>) = reactions.filter { it.playerId !in silenced }

    fun find(id: String?) = everyone.find { it.id == id }

    /** Whether you can call bullshit on it. Pointless when nobody else could agree, and settled after two days. */
    fun canDoubt(log: LogEntry, now: Long) =
        log.byId != me && !log.rejected && now - log.at < DOUBT_WITHIN && people.count { it.id != log.byId } >= LEAST_DOUBTS

    /** Whether you can give the place stars. Not when you logged it yourself. */
    fun canRate(log: LogEntry) = log.hasPlace && log.byId != me

    /** Everything you logged, whichever group you were in. */
    fun mine(logs: Collection<LogEntry>) = logs.filter { it.playerId in seats }

    companion object {
        /** The reaction that calls bullshit. This and the two below are the same as in the server's doubts.js. */
        const val DOUBT = "🤥"
        private const val LEAST_DOUBTS = 2
        private const val DOUBT_WITHIN = 48 * 3_600_000L

        fun of(group: Group?, me: String?, players: List<Player>, blocked: Set<String> = emptySet()): Crew? =
            if (group == null || me == null || players.none { it.id == me && it.group == group.id }) null
            else Crew(group, me, players.sortedBy { it.position }, blocked)
    }
}
