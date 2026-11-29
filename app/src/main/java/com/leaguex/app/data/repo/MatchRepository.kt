package com.leaguex.app.data.repo

import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.domain.ClockState
import java.time.Instant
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

/**
 * Fixtures, results, line-ups and events. Recording a match works offline: every change is saved on the phone at once
 * and queued in the outbox, which [onQueued] asks to upload as soon as there's a connection.
 */
class MatchRepository(
    private val remote: LeagueRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val onQueued: () -> Unit = {},
) {
    /** Matches and events with changes still to upload, which a refresh must not overwrite. */
    private suspend fun pending(): Set<String> = (db.outbox().entityIds() + db.outbox().matchIds()).toSet()

    /** Records an event: shown at once, uploaded when there's a connection. */
    suspend fun recordEvent(event: EventRec, label: String, detail: String) {
        db.events().upsert(event)
        recount(event.matchId)
        db.outbox().upsert(OutboxItem(kind = OutboxItem.EVENT_INSERT, payload = Backend.json.encodeToString(event), label = label, detail = detail, matchId = event.matchId, entityId = event.id))
        onQueued()
    }

    /** Removes a wrongly recorded event; one that hasn't uploaded yet is simply forgotten. */
    suspend fun removeEvent(event: EventRec, label: String, detail: String) {
        db.events().delete(event.id)
        recount(event.matchId)
        if (db.outbox().deleteEventInsert(event.id) == 0) {
            db.outbox().upsert(OutboxItem(kind = OutboxItem.EVENT_DELETE, payload = event.id, label = label, detail = detail, matchId = event.matchId))
            onQueued()
        }
    }

    /** The clock, period and status, saved at once; only the latest state waits to upload. */
    suspend fun updateClock(match: MatchRec, clock: ClockState, status: String, label: String, detail: String) {
        val running = clock.runningSince?.let { Instant.ofEpochMilli(it).toString() }
        db.matches().upsert(match.copy(period = clock.period.key, clockSeconds = clock.elapsedSeconds, clockRunningSince = running, status = status))
        val columns = buildJsonObject {
            put("status", status)
            put("period", clock.period.key)
            put("clock_seconds", clock.elapsedSeconds)
            put("clock_running_since", running)
        }
        db.outbox().deleteSuperseded(OutboxItem.MATCH_STATE, match.id)
        db.outbox().upsert(OutboxItem(kind = OutboxItem.MATCH_STATE, payload = columns.toString(), label = label, detail = detail, matchId = match.id))
        onQueued()
    }

    /** Who plays, saved at once and uploaded when there's a connection (line-ups are often set at the venue). */
    suspend fun saveLineups(matchId: String, lineups: List<LineupRec>, label: String, detail: String) {
        db.lineups().replaceFor(matchId, lineups)
        db.outbox().deleteSuperseded(OutboxItem.LINEUPS, matchId)
        db.outbox().upsert(OutboxItem(kind = OutboxItem.LINEUPS, payload = Backend.json.encodeToString(lineups), label = label, detail = detail, matchId = matchId))
        onQueued()
    }

    /** The score on the phone follows its events, as the database's does. */
    private suspend fun recount(matchId: String) {
        val m = db.matches().get(matchId) ?: return
        val goals = db.events().of(matchId).filter { it.kind == EventRec.GOAL }
        db.matches().upsert(m.copy(homeScore = goals.count { it.teamId == m.homeTeamId }, awayScore = goals.count { it.teamId == m.awayTeamId }))
    }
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
