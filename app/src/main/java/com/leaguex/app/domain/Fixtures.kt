package com.leaguex.app.domain

/** A matchday: its number and its matches, as (home, away) team ids. */
data class Round(val number: Int, val pairs: List<Pair<String, String>>)

object Fixtures {

    /**
     * Every team plays every other team once (or twice, home and away), by the circle method: one team stays put and
     * the rest rotate. With an odd number of teams, one team sits out each round. Home and away alternate, and with
     * home and away the second half repeats the first with sides swapped.
     */
    fun roundRobin(teamIds: List<String>, homeAndAway: Boolean): List<Round> {
        if (teamIds.size < 2) return emptyList()
        val slots = teamIds.toMutableList<String?>()
        if (slots.size % 2 != 0) slots.add(null)
        val rounds = List(slots.lastIndex) { roundIndex ->
            val pairs = buildList {
                repeat(slots.size / 2) { pairIndex ->
                    val first = slots[pairIndex]
                    val second = slots[slots.lastIndex - pairIndex]
                    if (first != null && second != null) {
                        add(if ((roundIndex + pairIndex) % 2 == 0) first to second else second to first)
                    }
                }
            }
            // Rotate every slot but the first one place clockwise.
            slots.add(1, slots.removeAt(slots.lastIndex))
            Round(roundIndex + 1, pairs)
        }
        if (!homeAndAway) return rounds
        return rounds + rounds.map { round ->
            Round(round.number + rounds.size, round.pairs.map { (home, away) -> away to home })
        }
    }
}
