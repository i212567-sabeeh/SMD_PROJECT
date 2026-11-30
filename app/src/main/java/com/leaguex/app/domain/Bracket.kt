package com.leaguex.app.domain

import com.leaguex.app.data.rows.MatchRec
import kotlin.random.Random

/**
 * Knockout rounds: a tournament's draw and a league's playoffs. A knockout match keeps its round and its place in the
 * bracket in `round`, as round × 100 + slot (league matchdays stay under 100), so the next round always pairs the
 * winners of slots 0 and 1, 2 and 3 and so on, whatever happens to kick-off times.
 */
object Bracket {
    const val BASE = 100

    fun code(round: Int, slot: Int): Int = round * BASE + slot

    fun isKnockout(round: Int): Boolean = round >= BASE

    /** The knockout round (1 for the first) of a match's `round`, or 0 for a league matchday. */
    fun stage(round: Int): Int = round / BASE

    fun slot(round: Int): Int = round % BASE

    /**
     * Round one of a draw: the teams shuffled into a bracket of 2, 4, 8, 16, 32 or 64 places. A team with no opponent
     * has a bye (null), and byes are spread across the bracket, so two of them never meet in round two.
     */
    fun draw(teamIds: List<String>, random: Random): List<Pair<String, String?>> {
        require(teamIds.size >= 2) { "a draw needs two teams" }
        var size = 2
        while (size < teamIds.size) size *= 2
        val teams = teamIds.shuffled(random)
        val matches = size / 2
        val byeSlots = ((0 until matches step 2) + (1 until matches step 2)).take(size - teams.size).toSet()
        var next = 0
        return (0 until matches).map { slot ->
            if (slot in byeSlots) teams[next++] to null else teams[next++] to teams[next++]
        }
    }

    /** Who goes through: a bye's team, the higher score, or on a level score the shootout's winner; null until decided. */
    fun winner(match: MatchRec): String? = when {
        match.awayTeamId == null -> match.homeTeamId
        match.homeTeamId == null -> match.awayTeamId
        !match.isFinished -> null
        match.homeScore > match.awayScore -> match.homeTeamId
        match.awayScore > match.homeScore -> match.awayTeamId
        (match.homePens ?: 0) > (match.awayPens ?: 0) -> match.homeTeamId
        (match.awayPens ?: 0) > (match.homePens ?: 0) -> match.awayTeamId
        else -> null
    }

    /** The latest knockout round's matches, in bracket order. */
    fun latestRound(matches: List<MatchRec>): List<MatchRec> {
        val knockout = matches.filter { isKnockout(it.round) }
        val latest = knockout.maxOfOrNull { stage(it.round) } ?: return emptyList()
        return knockout.filter { stage(it.round) == latest }.sortedBy { slot(it.round) }
    }

    /**
     * The next round, once every match of the latest knockout round has a winner: the winners of slots 0 and 1 meet,
     * then 2 and 3, and so on. Null while a match is undecided, after the final, or before any knockout round.
     */
    fun nextRound(matches: List<MatchRec>): List<Pair<String, String>>? {
        val round = latestRound(matches)
        if (round.size < 2) return null
        val winners = round.map { winner(it) ?: return null }
        return winners.chunked(2).map { (a, b) -> a to b }
    }

    /** The final's winner, once it's decided. */
    fun champion(matches: List<MatchRec>): String? = latestRound(matches).singleOrNull()?.let(::winner)

    /**
     * The playoffs' first round from the final table (best first): 1 v 2 for two teams, 1 v 4 and 2 v 3 for four,
     * 1 v 8, 4 v 5, 2 v 7 and 3 v 6 for eight, so the top two can only meet in the final.
     */
    fun playoffSeeds(table: List<String>, size: Int): List<Pair<String, String>> {
        var order = listOf(1, 2)
        while (order.size < size) {
            val n = order.size * 2
            order = order.flatMap { listOf(it, n + 1 - it) }
        }
        return order.chunked(2).map { (a, b) -> table[a - 1] to table[b - 1] }
    }

    /** "Final", "Semi-finals", "Quarter-finals" or "Round of 16", from how many matches the round has. */
    fun stageName(matchesInRound: Int): String = when (matchesInRound) {
        1 -> "Final"
        2 -> "Semi-finals"
        4 -> "Quarter-finals"
        else -> "Round of ${matchesInRound * 2}"
    }
}
