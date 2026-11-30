package com.leaguex.app.data.repo

import androidx.room.withTransaction
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.sync.OutboxItem
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.remote.ProfileRemote
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.domain.PlayerRecord
import com.leaguex.app.domain.Stats
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** A match someone played in (live or finished), with what they did in it. */
data class PlayedMatch(val match: MatchRec, val goals: Int, val assists: Int)

/** Everything a player page shows: who they are, their teams, their numbers and their matches, newest first. */
data class PlayerPage(
    val profile: ProfileRec?,
    val teams: List<TeamRec>,
    val record: PlayerRecord,
    val history: List<PlayedMatch>,
)

/** Players' pages, drawn from the phone's copy and refreshed from the backend (anyone signed in can see them). */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerRepository(
    private val remote: LeagueRemote,
    private val profiles: ProfileRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
) {
    fun observe(playerId: String): Flow<PlayerPage> = combine(
        db.people().observeMany(listOf(playerId)).map { it.firstOrNull() },
        db.members().observeMemberships(playerId),
        db.events().observeOfPlayer(playerId),
        db.lineups().observeOfPlayer(playerId),
    ) { profile, members, events, lineups -> Quad(profile, members, events, lineups) }
        .flatMapLatest { (profile, members, events, lineups) ->
            val teamIds = members.filter { it.status == MemberRec.STATUS_ACTIVE }.map { it.teamId }
            val matchIds = (events.map { it.matchId } + lineups.map { it.matchId }).distinct()
            combine(db.teams().observeMany(teamIds), db.matches().observeMany(matchIds)) { teams, matches ->
                val played = matches.filter { it.isLive || it.isFinished }
                val playedIds = played.map { it.id }.toSet()
                val counted = events.filter { it.matchId in playedIds }
                PlayerPage(
                    profile = profile,
                    teams = teams,
                    record = Stats.playerRecord(playerId, counted, lineups.filter { it.matchId in playedIds }),
                    history = played.map { m -> PlayedMatch(m, counted.goalsOf(playerId, m.id), counted.assistsOf(playerId, m.id)) },
                )
            }
        }

    /** Loads the player's profile, teams, events, line-ups and matches, keeping anything recorded here not yet uploaded. */
    suspend fun refresh(playerId: String): Outcome<Unit> = attempt(connectivity) {
        try {
            db.people().upsert(profiles.profile(playerId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoSuchElementException) {
            // A profile the rules don't show; the rest still loads.
        }
        val members = remote.memberships(playerId)
        db.members().upsert(*members.toTypedArray())
        db.teams().upsert(*remote.teams(members.map { it.teamId }.distinct()).toTypedArray())
        val waiting = (db.outbox().entityIds() + db.outbox().matchIds()).toSet()
        val events = remote.eventsOfPlayer(playerId).filter { it.id !in waiting }
        val editingLineups = db.outbox().matchIdsOfKind(OutboxItem.LINEUPS).toSet()
        val lineups = remote.lineupsOfPlayer(playerId)
        db.events().upsert(*events.toTypedArray())
        db.withTransaction {
            val stillEditing = editingLineups + db.outbox().matchIdsOfKind(OutboxItem.LINEUPS)
            db.lineups().upsert(*lineups.filter { it.matchId !in stillEditing }.toTypedArray())
        }
        val matches = remote.matchesByIds((events.map { it.matchId } + lineups.map { it.matchId }).distinct())
        db.matches().upsert(*matches.filter { it.id !in waiting }.toTypedArray())
    }

    private fun List<EventRec>.goalsOf(player: String, match: String) = count { it.matchId == match && it.kind == EventRec.GOAL && !it.isOwnGoal && it.playerId == player }

    private fun List<EventRec>.assistsOf(player: String, match: String) = count { it.matchId == match && it.kind == EventRec.GOAL && it.assistId == player }

    private data class Quad(val profile: ProfileRec?, val members: List<MemberRec>, val events: List<EventRec>, val lineups: List<com.leaguex.app.data.rows.LineupRec>)
}
