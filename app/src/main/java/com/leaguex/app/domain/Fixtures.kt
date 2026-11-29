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
        val slots: MutableList<String?> = teamIds.toMutableList<String?>().apply { if (size % 2 == 1) add(null) }
        val n = slots.size
        val firstHalf = (0 until n - 1).map { r ->
            val pairs = (0 until n / 2).mapNotNull { i ->
                val a = slots[i]
                val b = slots[n - 1 - i]
                if (a == null || b == null) null else if ((r + i) % 2 == 0) a to b else b to a
            }
            // Rotate every slot but the first one place clockwise.
            slots.add(1, slots.removeAt(n - 1))
            Round(r + 1, pairs)
        }
        if (!homeAndAway) return firstHalf
        return firstHalf + firstHalf.map { round ->
            Round(round.number + firstHalf.size, round.pairs.map { (home, away) -> away to home })
        }
    }
}
