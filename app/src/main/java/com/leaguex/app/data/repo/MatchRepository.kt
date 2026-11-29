package com.leaguex.app.data.repo

import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A match to add when fixtures are made: teams, round, kick-off (ISO-8601) and venue. */
data class NewMatch(
    val round: Int,
    val homeTeamId: String,
    val awayTeamId: String,
    val kickoffAt: String?,
    val venue: String?,
) {
    fun columns(competitionId: String): JsonObject = buildJsonObject {
        put("id", UUID.randomUUID().toString())
        put("competition_id", competitionId)
        put("round", round)
        put("home_team_id", homeTeamId)
        put("away_team_id", awayTeamId)
        put("kickoff_at", kickoffAt)
        put("venue", venue)
    }
}

/** Fixtures, results, line-ups and events. Recording a match goes through the outbox (see recordEvent and friends). */
class MatchRepository(
    private val remote: LeagueRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val pending: suspend () -> Set<String> = { emptySet() },
) {
    fun observeCompetition(competitionId: String): Flow<List<MatchRec>> = db.matches().observeCompetition(competitionId)

    fun observe(id: String): Flow<MatchRec?> = db.matches().observe(id)

    fun observeOfTeam(teamId: String): Flow<List<MatchRec>> = db.matches().observeOfTeam(teamId)

    fun observeEvents(matchId: String): Flow<List<EventRec>> = db.events().observe(matchId)

    fun observeCompetitionEvents(competitionId: String): Flow<List<EventRec>> = db.events().observeCompetition(competitionId)

    fun observeLineups(matchId: String): Flow<List<LineupRec>> = db.lineups().observe(matchId)

    /** A competition's matches and their events, keeping anything recorded here that hasn't uploaded yet. */
    suspend fun refreshCompetition(competitionId: String): Outcome<Unit> = attempt(connectivity) {
        val waiting = pending()
        db.matches().replaceCompetition(competitionId, remote.matches(competitionId), waiting)
        val events = remote.eventsOfCompetition(competitionId)
        for ((matchId, ofMatch) in events.groupBy { it.matchId }) db.events().replaceFor(matchId, ofMatch, waiting)
    }

    suspend fun refreshMatch(id: String): Outcome<Unit> = attempt(connectivity) {
        val waiting = pending()
        if (id !in waiting) db.matches().upsert(remote.match(id))
        db.events().replaceFor(id, remote.events(id), waiting)
        db.lineups().replaceFor(id, remote.lineups(id))
    }

    suspend fun saveFixtures(competitionId: String, matches: List<NewMatch>): Outcome<Unit> = attempt(connectivity) {
        remote.insertMatches(matches.map { it.columns(competitionId) })
        db.matches().replaceCompetition(competitionId, remote.matches(competitionId), pending())
        remote.updateCompetition(competitionId, buildJsonObject { put("status", "running") })
    }

    /** A new kick-off time or venue; the database tells followers the match moved. */
    suspend fun reschedule(id: String, kickoffAt: String?, venue: String?): Outcome<Unit> = attempt(connectivity) {
        remote.updateMatch(id, buildJsonObject { put("kickoff_at", kickoffAt); put("venue", venue) })
        db.matches().upsert(remote.match(id))
    }
}
