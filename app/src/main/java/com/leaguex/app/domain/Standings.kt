package com.leaguex.app.domain

import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec

/** Points for a win, a draw and a loss; the organizer can change them. */
data class PointsRules(val win: Int = 3, val draw: Int = 1, val loss: Int = 0)

/** A team's line in the table. */
data class StandingRow(
    val teamId: String,
    val p: Int = 0,
    val w: Int = 0,
    val d: Int = 0,
    val l: Int = 0,
    val gf: Int = 0,
    val ga: Int = 0,
    val pts: Int = 0,
) {
    val gd: Int get() = gf - ga
}

object Standings {

    /**
     * The league table from the finished matches: points, then goal difference, then goals scored, then the points
     * the level teams took off each other, then name. Teams that haven't played are in it with zeros.
     */
    fun table(
        matches: List<MatchRec>,
        teamIds: List<String>,
        rules: PointsRules,
        nameOf: (String) -> String = { it },
    ): List<StandingRow> {
        val finished = matches.filter { it.isFinished && it.homeTeamId != null && it.awayTeamId != null }
        val rows = teamIds.associateWith { StandingRow(it) }.toMutableMap()
        for (m in finished) {
            val home = m.homeTeamId!!
            val away = m.awayTeamId!!
            rows[home] = rows.getOrPut(home) { StandingRow(home) }.add(m.homeScore, m.awayScore, rules)
            rows[away] = rows.getOrPut(away) { StandingRow(away) }.add(m.awayScore, m.homeScore, rules)
        }
        val byRecord = rows.values.sortedWith(
            compareByDescending<StandingRow> { it.pts }.thenByDescending { it.gd }.thenByDescending { it.gf },
        )
        return byRecord
            .groupBy { Triple(it.pts, it.gd, it.gf) }
            .values
            .flatMap { level ->
                if (level.size == 1) level
                else {
                    val ids = level.map { it.teamId }.toSet()
                    // When every team is level, head to head is the whole table again: names decide instead.
                    val headToHead = if (level.size < rows.size) {
                        table(finished.filter { it.homeTeamId in ids && it.awayTeamId in ids }, ids.toList(), rules)
                            .associate { it.teamId to it.pts }
                    } else {
                        emptyMap()
                    }
                    level.sortedWith(compareByDescending<StandingRow> { headToHead[it.teamId] ?: 0 }.thenBy { nameOf(it.teamId) })
                }
            }
    }

    private fun StandingRow.add(scored: Int, conceded: Int, rules: PointsRules): StandingRow = when {
        scored > conceded -> copy(p = p + 1, w = w + 1, gf = gf + scored, ga = ga + conceded, pts = pts + rules.win)
        scored == conceded -> copy(p = p + 1, d = d + 1, gf = gf + scored, ga = ga + conceded, pts = pts + rules.draw)
        else -> copy(p = p + 1, l = l + 1, gf = gf + scored, ga = ga + conceded, pts = pts + rules.loss)
    }
}

/** A player's count in one statistic. */
data class StatLine(val playerId: String, val value: Int)

/** A player's cards. */
data class CardLine(val playerId: String, val yellow: Int, val red: Int)

/** A player's record: appearances, goals, assists and cards. */
data class PlayerRecord(val apps: Int, val goals: Int, val assists: Int, val yellow: Int, val red: Int)

object Stats {

    /** Goals per player; an own goal counts for the other team, not for whoever put it in. */
    fun goals(events: List<EventRec>): List<StatLine> = count(events.filter { it.kind == EventRec.GOAL && !it.isOwnGoal }.mapNotNull { it.playerId })

    fun assists(events: List<EventRec>): List<StatLine> = count(events.filter { it.kind == EventRec.GOAL }.mapNotNull { it.assistId })

    /** Cards per player, the most red first, then the most yellow. */
    fun cards(events: List<EventRec>): List<CardLine> =
        events.filter { it.kind == EventRec.YELLOW || it.kind == EventRec.RED }
            .groupBy { it.playerId }
            .mapNotNull { (player, cards) ->
                player?.let { CardLine(it, cards.count { c -> c.kind == EventRec.YELLOW }, cards.count { c -> c.kind == EventRec.RED }) }
            }
            .sortedWith(compareByDescending<CardLine> { it.red }.thenByDescending { it.yellow })

    fun playerRecord(playerId: String, events: List<EventRec>, lineups: List<LineupRec>): PlayerRecord = PlayerRecord(
        apps = lineups.filter { it.playerId == playerId }.map { it.matchId }.distinct().size,
        goals = events.count { it.kind == EventRec.GOAL && !it.isOwnGoal && it.playerId == playerId },
        assists = events.count { it.kind == EventRec.GOAL && it.assistId == playerId },
        yellow = events.count { it.kind == EventRec.YELLOW && it.playerId == playerId },
        red = events.count { it.kind == EventRec.RED && it.playerId == playerId },
    )

    private fun count(players: List<String>): List<StatLine> =
        players.groupingBy { it }.eachCount().map { StatLine(it.key, it.value) }.sortedByDescending { it.value }
}
