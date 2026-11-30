package com.leaguex.app.kit

import com.leaguex.app.data.EventType
import com.leaguex.app.data.MatchEvent
import com.leaguex.app.data.MatchRow
import com.leaguex.app.data.MatchState
import com.leaguex.app.data.Side
import com.leaguex.app.data.TableRow
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.domain.Bracket
import com.leaguex.app.domain.ClockState
import com.leaguex.app.domain.Period
import com.leaguex.app.domain.StandingRow

/** The match clock as the match row stores it. */
fun MatchRec.clock(): ClockState = ClockState(Period.of(period), clockSeconds, Dates.parse(clockRunningSince)?.toEpochMilli())

/** The live minute ("33'", "20+1'"), or the period's name at a break, for [competition]'s half length. */
fun MatchRec.minuteText(halfMinutes: Int, now: Long = System.currentTimeMillis()): String {
    val clock = clock()
    return when (clock.period) {
        Period.HALF_TIME -> "HT"
        Period.EXTRA_BREAK -> "ET"
        Period.PENALTIES -> "Pens"
        Period.FULL_TIME -> "FT"
        else -> MatchClock.minute(clock.elapsedAt(now), clock.period.endMinute(halfMinutes))
    }
}

/** A match as the kit's match and result rows show it. Team fields hold team ids (kit/Crest.kt Teams). */
fun MatchRec.row(competition: CompetitionRec? = null): MatchRow = MatchRow(
    home = homeTeamId.orEmpty(),
    away = awayTeamId.orEmpty(),
    state = when {
        isLive -> MatchState.LIVE
        isFinished -> MatchState.RESULT
        else -> MatchState.UPCOMING
    },
    homeScore = homeScore,
    awayScore = awayScore,
    time = Dates.time(kickoffAt),
    venue = venue,
    minute = if (isLive) minuteText(competition?.halfMinutes ?: 20) else null,
    meta = if (homePens != null && awayPens != null) "Pens\u00A0$homePens–$awayPens" else null,
)

/** An event's minute as the timeline writes it: "33'", or "20+1'" in added time. */
fun EventRec.minuteLabel(): String = if (addedMinute > 0) "$minute+$addedMinute'" else "$minute'"

/**
 * An event as the kit's timeline shows it, with player names from [names]; [waiting] marks one recorded here that
 * hasn't uploaded yet. Shoot-out kicks aren't timeline rows (the penalties card shows them).
 */
fun EventRec.display(match: MatchRec, names: Map<String, String>, waiting: Boolean = false): MatchEvent? {
    val side = if (teamId != null && teamId == match.awayTeamId) Side.AWAY else Side.HOME
    fun name(id: String?) = id?.let { names[it] }?.ifBlank { null } ?: "Player"
    return when (kind) {
        EventRec.GOAL -> MatchEvent(
            minuteLabel(), EventType.GOAL, side, name(playerId),
            listOfNotNull(note, assistId?.let { "Assist: ${name(it)}" }).joinToString(", ").ifEmpty { null }, waiting,
        )
        EventRec.YELLOW -> MatchEvent(minuteLabel(), EventType.YELLOW, side, name(playerId), "Yellow card", waiting)
        EventRec.RED -> MatchEvent(minuteLabel(), EventType.RED, side, name(playerId), "Red card", waiting)
        EventRec.SUB -> MatchEvent(minuteLabel(), EventType.SUB, side, "${name(playerOnId)} on", "${name(playerId)} off", waiting)
        EventRec.PERIOD -> MatchEvent(null, EventType.PERIOD, Side.HOME, note.orEmpty(), waiting = waiting)
        else -> null
    }
}

/** A table line as the kit's table rows show it. */
fun StandingRow.row(position: Int): TableRow = TableRow(position, teamId, p, w, d, l, gd, pts)

/** Matchday N, or the knockout round's name. */
fun roundName(competition: CompetitionRec?, round: Int, rounds: Int): String =
    if (Bracket.isKnockout(round)) "Knockout round\u00A0${Bracket.stage(round)}"
    else if (competition == null || competition.isLeague) "Matchday\u00A0$round"
    else when (rounds - round) {
        0 -> "Final"
        1 -> "Semi-finals"
        2 -> "Quarter-finals"
        else -> "Round\u00A0$round"
    }
