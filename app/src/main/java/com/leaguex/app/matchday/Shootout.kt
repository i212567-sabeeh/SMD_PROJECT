package com.leaguex.app.matchday

/** The rules of a shootout between Margalla (who kick first) and Capital: five kicks each, then sudden death. */
internal object Shootout {
    const val HOME = "MAR"
    const val AWAY = "CAP"
    const val ROUNDS = 5

    /**
     * Who has won after [home] and [away]'s kicks (true scored), or null while it goes on. In the first five rounds
     * a team wins once the other can't catch up with the kicks it has left; after that, a round ends it when one
     * team scored and the other didn't.
     */
    fun winner(home: List<Boolean>, away: List<Boolean>): String? {
        val homeGoals = home.count { it }
        val awayGoals = away.count { it }
        if (home.size <= ROUNDS && away.size <= ROUNDS) {
            if (homeGoals > awayGoals + (ROUNDS - away.size)) return HOME
            if (awayGoals > homeGoals + (ROUNDS - home.size)) return AWAY
            if (home.size < ROUNDS || away.size < ROUNDS) return null
        }
        return if (home.size == away.size && homeGoals != awayGoals) (if (homeGoals > awayGoals) HOME else AWAY) else null
    }

    /** "1st", "2nd", "3rd", "4th" … "11th", "21st". */
    fun ordinal(n: Int): String {
        val suffix = if (n % 100 in 11..13) {
            "th"
        } else {
            when (n % 10) {
                1 -> "st"
                2 -> "nd"
                3 -> "rd"
                else -> "th"
            }
        }
        return "$n$suffix"
    }
}
