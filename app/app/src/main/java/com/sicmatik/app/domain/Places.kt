package com.sicmatik.app.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong

/** A point on the map. */
data class Pin(val lat: Double, val lon: Double) {
    /** To about a metre. */
    fun rounded() = Pin((lat * 100_000).roundToLong() / 100_000.0, (lon * 100_000).roundToLong() / 100_000.0)

    /** Close enough for short distances. */
    fun metresTo(other: Pin): Double =
        hypot(other.lat - lat, (other.lon - lon) * cos((lat + other.lat) / 2 * PI / 180)) * METRES_PER_DEGREE

    private companion object { const val METRES_PER_DEGREE = 111_195.0 }
}

/** Where a group has been, put together from the pins on its logs. */
object Places {
    /** Two pins this close are the same place. Phones are easily this far off. */
    const val SAME_METRES = 25.0

    data class Place(
        val pin: Pin,
        /** The one that is used most, or empty. */
        val name: String,
        /** Newest first. */
        val visits: List<LogEntry>,
        /** What friends think of it, on average. Null when nobody rated it. */
        val stars: Double?,
    )

    /** A name you used before, with the pin that it had last. */
    data class Usual(val name: String, val pin: Pin?)

    /** [reactions] are by log. The most visited place comes first. */
    fun of(logs: Collection<LogEntry>, reactions: Map<String, List<Reaction>>): List<Place> {
        // From old to new, so that a new log doesn't move the places that were there already.
        val found = LinkedHashMap<Pin, MutableList<LogEntry>>()
        for (log in logs.filter { it.pin != null && !it.deleted && !it.rejected }.sortedWith(oldestFirst)) {
            val pin = log.pin!!
            val near = found.keys.minByOrNull { it.metresTo(pin) }?.takeIf { it.metresTo(pin) <= SAME_METRES }
            found.getOrPut(near ?: pin) { mutableListOf() } += log
        }
        return found.map { (pin, visits) ->
            Place(
                pin, names(visits).firstOrNull()?.name.orEmpty(), visits.reversed(),
                visits.flatMap { reactions[it.id].orEmpty() }.stars(),
            )
        }.sortedByDescending { it.visits.size }
    }

    /** What to offer when you log something, the most used first. */
    fun usual(mine: Collection<LogEntry>): List<Usual> = names(mine.filter { !it.deleted }.sortedWith(oldestFirst))

    private fun names(logs: List<LogEntry>): List<Usual> =
        logs.filter { it.place.isNotBlank() }.groupBy { it.place.trim().lowercase() }.values
            .sortedWith(compareByDescending<List<LogEntry>> { it.size }.thenByDescending { it.last().at })
            .map { same -> Usual(same.last().place.trim(), same.lastOrNull { it.pin != null }?.pin) }

    private val oldestFirst = compareBy<LogEntry>({ it.at }, { it.id })
}
