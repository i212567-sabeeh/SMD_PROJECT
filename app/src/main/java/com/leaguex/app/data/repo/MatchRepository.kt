package com.leaguex.app.data.repo

import androidx.room.withTransaction
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.domain.ClockState
import com.leaguex.app.domain.Period
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A match to add when fixtures are made: teams, round, kick-off (ISO-8601) and venue. In a knockout round a team with
 * no opponent has a bye: it's saved as a finished match with no away team, and the team goes through.
 */
data class NewMatch(
    val round: Int,
    val homeTeamId: String,
    val awayTeamId: String?,
    val kickoffAt: String?,
    val venue: String?,
) {
    fun columns(): JsonObject = buildJsonObject {
        put("round", round)
        put("home_team_id", homeTeamId)
        // Every row has the same columns: PostgREST refuses a batch whose rows differ.
        put("away_team_id", awayTeamId)
        put("kickoff_at", kickoffAt)
        put("venue", venue)
        put("status", if (isBye) MatchRec.STATUS_FINISHED else MatchRec.STATUS_SCHEDULED)
        put("period", if (isBye) Period.FULL_TIME.key else Period.NOT_STARTED.key)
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

    /**
     * Removes a wrongly recorded event. Its waiting upload is dropped, and a delete is always queued too: the upload
     * may already have reached the server (or be on its way), and deleting an event that isn't there does nothing.
     */
    suspend fun removeEvent(event: EventRec, label: String, detail: String) {
        db.events().delete(event.id)
        recount(event.matchId)
        db.outbox().deleteEventInsert(event.id)
        db.outbox().upsert(
            OutboxItem(kind = OutboxItem.EVENT_DELETE, payload = event.id, label = label, detail = detail, matchId = event.matchId, entityId = event.id),
        )
        onQueued()
    }

    /** The clock, period and status, saved at once; only the latest state waits to upload. */
    suspend fun updateClock(
        match: MatchRec,
        clock: ClockState,
        status: String,
        label: String,
        detail: String,
        shootout: Pair<Int, Int>? = null,
    ) {
        val running = clock.runningSince?.let { Instant.ofEpochMilli(it).toString() }
        // Only the clock changes: the score on the phone may have been recounted since the screen read [match].
        val current = db.matches().get(match.id) ?: match
        db.matches().upsert(
            current.copy(
                period = clock.period.key, clockSeconds = clock.elapsedSeconds, clockRunningSince = running, status = status,
                homePens = shootout?.first ?: current.homePens, awayPens = shootout?.second ?: current.awayPens,
            ),
        )
        val columns = buildJsonObject {
            put("status", status)
            put("period", clock.period.key)
            put("clock_seconds", clock.elapsedSeconds)
            put("clock_running_since", running)
            // A knockout match level at full time is decided by its penalty shootout.
            if (shootout != null) {
                put("home_pens", shootout.first)
                put("away_pens", shootout.second)
            }
        }
        db.outbox().deleteSuperseded(OutboxItem.MATCH_STATE, match.id)
        db.outbox().upsert(OutboxItem(kind = OutboxItem.MATCH_STATE, payload = columns.toString(), label = label, detail = detail, matchId = match.id))
        onQueued()
    }

    /** Who plays, saved at once and uploaded when there's a connection (line-ups are often set at the venue). */
    suspend fun saveLineups(matchId: String, lineups: List<LineupRec>, label: String, detail: String) {
        db.withTransaction {
            db.lineups().replaceFor(matchId, lineups)
            db.outbox().deleteChangesForMatch(OutboxItem.LINEUPS, matchId)
            db.outbox().upsert(OutboxItem(kind = OutboxItem.LINEUPS, payload = Backend.json.encodeToString(lineups), label = label, detail = detail, matchId = matchId))
        }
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

    /**
     * A competition's matches and their events, keeping anything recorded here that hasn't uploaded yet. Every match
     * gets the server's events, so one whose last event was removed elsewhere is left with none.
     */
    suspend fun refreshCompetition(competitionId: String): Outcome<Unit> = attempt(connectivity) {
        val waiting = pending()
        val removing = db.outbox().removingEventIds().toSet()
        val matches = remote.matches(competitionId)
        db.matches().replaceCompetition(competitionId, matches, waiting)
        val events = remote.eventsOfCompetition(competitionId).filter { it.id !in removing }.groupBy { it.matchId }
        for (m in matches) db.events().replaceFor(m.id, events[m.id].orEmpty(), waiting)
    }

    suspend fun refreshMatch(id: String): Outcome<Unit> = attempt(connectivity) {
        val waiting = pending()
        val removing = db.outbox().removingEventIds().toSet()
        if (id !in waiting) db.matches().upsert(remote.match(id))
        db.events().replaceFor(id, remote.events(id).filter { it.id !in removing }, waiting)
        refreshLineups(id)
    }

    private suspend fun refreshLineups(id: String) {
        val before = db.withTransaction {
            if (id in db.outbox().matchIdsOfKind(OutboxItem.LINEUPS)) null else db.lineups().of(id).toSet()
        } ?: return
        val latest = remote.lineups(id)
        db.withTransaction {
            // The local lineup might have changed while the server request was in flight.
            val hasPendingEdit = id in db.outbox().matchIdsOfKind(OutboxItem.LINEUPS)
            if (!hasPendingEdit && db.lineups().of(id).toSet() == before) {
                db.lineups().replaceFor(id, latest)
            }
        }
    }

    suspend fun saveFixtures(competitionId: String, matches: List<NewMatch>): Outcome<Unit> = attempt(connectivity) {
        val fixtureColumns = matches.map(NewMatch::columns)
        remote.publishFixtures(competitionId, fixtureColumns)
        val competition = remote.competition(competitionId)
        val fixtures = remote.matches(competitionId)
        db.withTransaction {
            db.competitions().upsert(competition)
            db.matches().replaceCompetition(competitionId, fixtures, pending())
        }
    }

    /** A new kick-off time or venue; the database tells followers the match moved. */
    suspend fun reschedule(id: String, kickoffAt: String?, venue: String?): Outcome<Unit> = attempt(connectivity) {
        val columns = buildJsonObject {
            put("kickoff_at", kickoffAt)
            put("venue", venue)
        }
        remote.updateMatch(id, columns)
        db.matches().upsert(remote.match(id))
    }
}
