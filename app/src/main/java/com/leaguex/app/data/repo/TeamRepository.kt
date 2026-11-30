package com.leaguex.app.data.repo

import com.leaguex.app.data.Codes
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
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamPreview
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.domain.TeamDraft
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A squad member with their profile. */
data class SquadMember(val member: MemberRec, val profile: ProfileRec?) {
    val name: String get() = profile?.fullName?.ifBlank { null } ?: "Player"
}

/** An entry into a competition, with the team. */
data class EntryWithTeam(val entry: EntryRec, val team: TeamRec?)

/** An invite waiting for you. */
data class Invite(val team: TeamRec, val member: MemberRec)

/** Teams: making them, squads and invites, and entering competitions. */
@OptIn(ExperimentalCoroutinesApi::class)
class TeamRepository(
    private val remote: LeagueRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
    private val auth: AuthRepository,
) {
    private val me: String? get() = auth.userId

    fun observeMine(): Flow<List<TeamRec>> = me?.let { db.teams().observeMine(it) } ?: flowOf(emptyList())

    /** Teams you captain. */
    fun observeCaptained(): Flow<List<TeamRec>> = observeMine().map { teams -> teams.filter { it.captainId == me } }

    fun observe(id: String): Flow<TeamRec?> = db.teams().observe(id)

    fun observeSquad(teamId: String): Flow<List<SquadMember>> =
        db.members().observeSquad(teamId).flatMapLatest { members ->
            db.people().observeMany(members.map { it.playerId }).map { people ->
                val byId = people.associateBy { it.id }
                members.map { SquadMember(it, byId[it.playerId]) }
            }
        }

    fun observeApproved(competitionId: String): Flow<List<TeamRec>> = db.teams().observeApproved(competitionId)

    fun observeEntries(competitionId: String): Flow<List<EntryWithTeam>> =
        db.entries().observe(competitionId).flatMapLatest { entries ->
            db.teams().observeMany(entries.map { it.teamId }).map { teams ->
                val byId = teams.associateBy { it.id }
                entries.map { EntryWithTeam(it, byId[it.teamId]) }
            }
        }

    /** Entries of the teams you captain. */
    fun observeMyEntries(): Flow<List<EntryRec>> =
        observeCaptained().flatMapLatest { teams -> db.entries().observeOfTeams(teams.map { it.id }) }

    fun observeInviteCode(teamId: String): Flow<String?> = db.codes().observe(teamId).map { it?.code }

    fun observeMyInvites(): Flow<List<Invite>> {
        val userId = me ?: return flowOf(emptyList())
        return db.members().observeMemberships(userId).flatMapLatest { memberships ->
            val invited = memberships.filter { it.status == MemberRec.STATUS_INVITED }
            db.teams().observeMany(invited.map { it.teamId }).map { teams ->
                invited.mapNotNull { m -> teams.firstOrNull { it.id == m.teamId }?.let { Invite(it, m) } }
            }
        }
    }

    /** People in [teamIds]' squads, with names, from the phone's copy. */
    fun observePeople(ids: List<String>): Flow<List<ProfileRec>> = db.people().observeMany(ids)

    /** Your teams, their squads and entries, and invites waiting for you. */
    suspend fun refreshMine(): Outcome<Unit> {
        val userId = me ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            val memberships = remote.memberships(userId)
            db.members().replaceMemberships(userId, memberships)
            loadTeams(memberships.map { it.teamId }.distinct())
        }
    }

    suspend fun refreshTeam(id: String): Outcome<Unit> = attempt(connectivity) { loadTeams(listOf(id)) }

    /** A competition's entries and the teams in them, with their squads (for line-ups and the Teams tab). */
    suspend fun refreshCompetitionTeams(competitionId: String): Outcome<Unit> = attempt(connectivity) {
        val entries = refreshEntries(competitionId)
        loadTeams(entries.map { it.teamId }.distinct())
    }

    private suspend fun refreshEntries(competitionId: String): List<EntryRec> {
        val entries = remote.entries(competitionId)
        db.entries().replaceFor(competitionId, entries)
        return entries
    }

    private suspend fun loadTeams(teamIds: List<String>) {
        if (teamIds.isEmpty()) return
        val teams = remote.teams(teamIds)
        db.teams().upsert(*teams.toTypedArray())
        val squads = remote.squads(teamIds)
        for (teamId in teamIds) db.members().replaceSquad(teamId, squads.filter { it.teamId == teamId })
        val entries = remote.entriesOfTeams(teamIds)
        db.entries().upsert(*entries.toTypedArray())
        val competitionIds = entries.map { it.competitionId }.distinct()
        val known = competitionIds.filter { db.competitions().get(it) == null }
        if (known.isNotEmpty()) db.competitions().upsert(*remote.competitions(known).toTypedArray())
        val people = (squads.map { it.playerId } + teams.map { it.captainId }).distinct()
        db.people().upsert(*remote.profiles(people).toTypedArray())
    }

    suspend fun refreshInviteCode(teamId: String): Outcome<String?> = attempt(connectivity) {
        remote.inviteCode(teamId)?.also { db.codes().upsert(CodeRec(teamId, it)) }
    }

    /** Makes a team you captain (you're in its squad). */
    suspend fun createTeam(draft: TeamDraft): Outcome<TeamRec> {
        if (draft.problems().isNotEmpty()) return Outcome.Failed(Failure.INVALID)
        return attempt(connectivity) {
            val team = remote.createTeam(draft.columns())
            loadTeams(listOf(team.id))
            team
        }
    }

    suspend fun updateTeam(id: String, draft: TeamDraft): Outcome<Unit> {
        if (draft.problems().isNotEmpty()) return Outcome.Failed(Failure.INVALID)
        return attempt(connectivity) {
            remote.updateTeam(id, draft.columns())
            loadTeams(listOf(id))
        }
    }

    suspend fun setLogo(id: String, path: String): Outcome<Unit> = attempt(connectivity) {
        remote.updateTeam(id, buildJsonObject { put("logo_path", path) })
        db.teams().get(id)?.let { db.teams().upsert(it.copy(logoPath = path)) }
    }

    /** Enters your team with a competition's join code; the organizer then approves it. */
    suspend fun requestEntry(joinCode: String, teamId: String): Outcome<CompetitionRec> = attempt(connectivity) {
        val competitionId = remote.requestEntry(Codes.join(joinCode), teamId)
        val competition = remote.competition(competitionId)
        db.competitions().upsert(competition)
        db.entries().upsert(*remote.entriesOfTeams(listOf(teamId)).toTypedArray())
        competition
    }

    suspend fun decideEntry(competitionId: String, teamId: String, approve: Boolean): Outcome<Unit> = attempt(connectivity) {
        val status = if (approve) EntryRec.STATUS_APPROVED else EntryRec.STATUS_DECLINED
        remote.decideEntry(competitionId, teamId, status)
        refreshEntries(competitionId)
    }

    /** An organizer enters an existing team straight away. */
    suspend fun addTeam(competitionId: String, teamId: String): Outcome<Unit> = attempt(connectivity) {
        remote.addTeam(competitionId, teamId)
        refreshEntries(competitionId)
        loadTeams(listOf(teamId))
    }

    suspend fun previewInvite(code: String): Outcome<TeamPreview> = attempt(connectivity) {
        remote.teamByInvite(Codes.invite(code)) ?: throw NoSuchElementException(code)
    }

    /** Joins a team with its invite code; joining twice is still one membership. */
    suspend fun joinTeam(code: String): Outcome<String> {
        val userId = me ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            val teamId = remote.joinTeam(Codes.invite(code))
            loadTeams(listOf(teamId))
            db.members().replaceMemberships(userId, remote.memberships(userId))
            remote.follows(userId).let { follows -> db.competitions().upsertFollows(*follows.toTypedArray()) }
            teamId
        }
    }

    suspend fun respondInvite(teamId: String, accept: Boolean): Outcome<Unit> {
        val userId = me ?: return Outcome.Failed(Failure.NOT_SIGNED_IN)
        return attempt(connectivity) {
            remote.respondInvite(teamId, accept)
            db.members().replaceMemberships(userId, remote.memberships(userId))
            if (accept) loadTeams(listOf(teamId)) else db.members().delete(teamId, userId)
            db.competitions().upsertFollows(*remote.follows(userId).map { FollowRec(it.userId, it.competitionId) }.toTypedArray())
        }
    }

    suspend fun invite(teamId: String, playerId: String): Outcome<Unit> = attempt(connectivity) {
        remote.invite(teamId, playerId)
        loadTeams(listOf(teamId))
    }

    suspend fun updateMember(teamId: String, playerId: String, number: Int?, position: String?): Outcome<Unit> = attempt(connectivity) {
        remote.updateMember(teamId, playerId, number, position)
        loadTeams(listOf(teamId))
    }

    suspend fun removeMember(teamId: String, playerId: String): Outcome<Unit> = attempt(connectivity) {
        remote.removeMember(teamId, playerId)
        db.members().delete(teamId, playerId)
    }

    suspend fun searchPlayers(query: String, position: String?): Outcome<List<ProfileRec>> = attempt(connectivity) {
        remote.searchProfiles(query, listOfNotNull(position), null, null, 20).also { db.people().upsert(*it.toTypedArray()) }
    }

    suspend fun searchTeams(query: String): Outcome<List<TeamRec>> = attempt(connectivity) {
        remote.searchTeams(query, 20).also { db.teams().upsert(*it.toTypedArray()) }
    }
}

/** Squads with names: helps screens that only have ids. */
fun List<SquadMember>.active(): List<SquadMember> = filter { it.member.status == MemberRec.STATUS_ACTIVE }

/** Combines a list flow with a lookup of names. */
fun <A, B> Flow<A>.with(other: Flow<B>): Flow<Pair<A, B>> = combine(this, other) { a, b -> a to b }
