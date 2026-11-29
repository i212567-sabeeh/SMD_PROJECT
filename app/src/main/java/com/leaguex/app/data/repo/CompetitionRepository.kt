package com.leaguex.app.data.repo

import android.content.Context
import com.leaguex.app.data.Failure
import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.rows.CodeRec
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.FollowRec
import com.leaguex.app.domain.CompetitionDraft
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Your part in a competition, for Switch league and the tabs. */
enum class Role { ORGANIZER, CAPTAIN, PLAYER, FOLLOWER }

data class MyCompetition(val competition: CompetitionRec, val role: Role)

/** The competition picked at the top of Home; every tab shows it. Kept on the phone between visits. */
class PickedCompetition(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getString(KEY, null))
    val id: StateFlow<String?> = state

    fun pick(id: String?) {
        prefs.edit().putString(KEY, id).apply()
        state.value = id
    }

    private companion object {
        const val KEY = "picked_competition"
    }
}

/** Leagues and tournaments: the ones you follow, organize or play in, and making and changing them. */
@OptIn(ExperimentalCoroutinesApi::class)
class CompetitionRepository(
    private val remote: LeagueRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val auth: AuthRepository,
    val picked: PickedCompetition,
) {
    private val me: String? get() = auth.userId

    /** Your competitions, with your role in each, from the phone's copy. */
    fun observeMine(): Flow<List<MyCompetition>> {
        val userId = me ?: return flowOf(emptyList())
        return combine(
            db.competitions().observeFollowed(userId),
            db.teams().observeMine(userId),
            db.members().observeMemberships(userId),
        ) { competitions, teams, memberships -> Triple(competitions, teams, memberships) }
            .flatMapLatest { (competitions, teams, _) ->
                db.entries().observeOfTeams(teams.map { it.id }).map { entries ->
                    competitions.map { c -> MyCompetition(c, roleIn(c, userId, teams.filter { it.captainId == userId }.map { it.id }.toSet(), teams.map { it.id }.toSet(), entries)) }
                }
            }
    }

    private fun roleIn(c: CompetitionRec, userId: String, captained: Set<String>, mine: Set<String>, entries: List<EntryRec>): Role {
        val approved = entries.filter { it.competitionId == c.id && it.status == EntryRec.STATUS_APPROVED }.map { it.teamId }
        return when {
            c.organizerId == userId -> Role.ORGANIZER
            approved.any { it in captained } -> Role.CAPTAIN
            approved.any { it in mine } -> Role.PLAYER
            else -> Role.FOLLOWER
        }
    }

    fun observe(id: String): Flow<CompetitionRec?> = db.competitions().observe(id)

    /** The competition picked on Home (or your first), which every tab shows; null when you follow nothing. */
    fun observePicked(): Flow<MyCompetition?> =
        combine(observeMine(), picked.id) { mine, id -> mine.firstOrNull { it.competition.id == id } ?: mine.firstOrNull() }

    fun observeFollowing(id: String): Flow<Boolean> {
        val userId = me ?: return flowOf(false)
        return db.competitions().observeFollows(userId).map { follows -> follows.any { it.competitionId == id } }
    }

    fun observeJoinCode(id: String): Flow<String?> = db.codes().observe(id).map { it?.code }

    /** Fetches the competitions you follow (organizers and approved squads follow theirs automatically). */
    suspend fun refreshMine(): Outcome<Unit> {
        val userId = me ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            val follows = remote.follows(userId)
            val competitions = remote.competitions(follows.map { it.competitionId })
            db.competitions().upsert(*competitions.toTypedArray())
            db.competitions().replaceFollows(userId, follows)
            val picked = picked.id.value
            if (picked == null || follows.none { it.competitionId == picked }) this.picked.pick(follows.firstOrNull()?.competitionId)
        }
    }

    /** A competition, with its organizer's name. */
    suspend fun refresh(id: String): Outcome<CompetitionRec> = attempt(connectivity) {
        remote.competition(id).also {
            db.competitions().upsert(it)
            db.people().upsert(*remote.profiles(listOf(it.organizerId)).toTypedArray())
        }
    }

    suspend fun refreshJoinCode(id: String): Outcome<String?> = attempt(connectivity) {
        remote.joinCode(id)?.also { db.codes().upsert(CodeRec(id, it)) }
    }

    /** Publishes a new competition; you organize and follow it, and it becomes the one Home shows. */
    suspend fun create(draft: CompetitionDraft): Outcome<CompetitionRec> {
        val userId = me ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        if (draft.problems().isNotEmpty()) return Outcome.Failed(Failure.INVALID)
        return attempt(connectivity) {
            val created = remote.createCompetition(draft.columns())
            db.competitions().upsert(created)
            db.competitions().upsertFollows(FollowRec(userId, created.id))
            remote.joinCode(created.id)?.let { db.codes().upsert(CodeRec(created.id, it)) }
            picked.pick(created.id)
            created
        }
    }

    suspend fun update(id: String, draft: CompetitionDraft): Outcome<Unit> {
        if (draft.problems().isNotEmpty()) return Outcome.Failed(Failure.INVALID)
        return attempt(connectivity) {
            remote.updateCompetition(id, draft.columns())
            db.competitions().upsert(remote.competition(id))
        }
    }

    suspend fun setBanner(id: String, path: String): Outcome<Unit> = attempt(connectivity) {
        remote.updateCompetition(id, buildJsonObject { put("banner_path", path) })
        db.competitions().get(id)?.let { db.competitions().upsert(it.copy(bannerPath = path)) }
    }

    suspend fun endSeason(id: String): Outcome<Unit> = attempt(connectivity) {
        remote.updateCompetition(id, buildJsonObject { put("status", "finished") })
        db.competitions().get(id)?.let { db.competitions().upsert(it.copy(status = "finished")) }
    }

    suspend fun follow(id: String): Outcome<Unit> {
        val userId = me ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            remote.follow(userId, id)
            db.competitions().upsertFollows(FollowRec(userId, id))
            picked.pick(id)
        }
    }

    suspend fun unfollow(id: String): Outcome<Unit> {
        val userId = me ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            remote.unfollow(userId, id)
            db.competitions().deleteFollow(userId, id)
            if (picked.id.value == id) picked.pick(null)
        }
    }

    /** The newest competitions still running, for someone who follows nothing yet. */
    suspend fun latest(limit: Int = 5): Outcome<List<CompetitionRec>> = attempt(connectivity) {
        remote.latestCompetitions(limit).also { db.competitions().upsert(*it.toTypedArray()) }
    }
}
