package com.leaguex.app.data.remote

import com.leaguex.app.data.rows.AnnouncementRec
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.EntryRec
import com.leaguex.app.data.rows.EventRec
import com.leaguex.app.data.rows.FollowRec
import com.leaguex.app.data.rows.LineupRec
import com.leaguex.app.data.rows.MatchRec
import com.leaguex.app.data.rows.MemberRec
import com.leaguex.app.data.rows.NotificationRec
import com.leaguex.app.data.rows.PrefsRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamPreview
import com.leaguex.app.data.rows.TeamRec
import com.leaguex.app.domain.TeamDraft
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Everything about leagues on the backend: competitions and follows, teams and squads, entries, matches, line-ups and
 * events, announcements, notifications and alert settings. The database's access rules decide who may do what.
 */
interface LeagueRemote {
    suspend fun follows(userId: String): List<FollowRec>
    suspend fun competitions(ids: List<String>): List<CompetitionRec>
    suspend fun competition(id: String): CompetitionRec
    suspend fun latestCompetitions(limit: Int): List<CompetitionRec>
    suspend fun createCompetition(row: JsonObject): CompetitionRec
    suspend fun updateCompetition(id: String, columns: JsonObject)
    suspend fun joinCode(competitionId: String): String?
    suspend fun follow(userId: String, competitionId: String)
    suspend fun unfollow(userId: String, competitionId: String)

    suspend fun teams(ids: List<String>): List<TeamRec>
    suspend fun memberships(userId: String): List<MemberRec>
    suspend fun squads(teamIds: List<String>): List<MemberRec>
    suspend fun createTeam(row: JsonObject): TeamRec
    suspend fun updateTeam(id: String, columns: JsonObject)
    suspend fun inviteCode(teamId: String): String?
    suspend fun teamByInvite(code: String): TeamPreview?
    suspend fun joinTeam(code: String): String
    suspend fun respondInvite(teamId: String, accept: Boolean)
    suspend fun invite(teamId: String, playerId: String)
    suspend fun updateMember(teamId: String, playerId: String, number: Int?, position: String?)
    suspend fun removeMember(teamId: String, playerId: String)
    suspend fun profiles(ids: List<String>): List<ProfileRec>

    suspend fun searchCompetitions(query: String, limit: Int, city: String? = null): List<CompetitionRec>
    suspend fun searchTeams(query: String, limit: Int): List<TeamRec>
    suspend fun searchProfiles(query: String, position: String?, limit: Int, city: String? = null): List<ProfileRec>

    suspend fun entries(competitionId: String): List<EntryRec>
    suspend fun entriesOfTeams(teamIds: List<String>): List<EntryRec>
    suspend fun requestEntry(joinCode: String, teamId: String): String
    suspend fun decideEntry(competitionId: String, teamId: String, status: String)
    suspend fun addTeam(competitionId: String, teamId: String)

    suspend fun matches(competitionId: String): List<MatchRec>
    suspend fun match(id: String): MatchRec
    suspend fun publishFixtures(competitionId: String, matches: List<JsonObject>)
    suspend fun updateMatch(id: String, columns: JsonObject)
    suspend fun lineups(matchId: String): List<LineupRec>
    suspend fun saveLineups(matchId: String, lineups: List<LineupRec>)
    suspend fun events(matchId: String): List<EventRec>
    suspend fun eventsOfCompetition(competitionId: String): List<EventRec>
    suspend fun eventsOfPlayer(playerId: String): List<EventRec>
    suspend fun lineupsOfPlayer(playerId: String): List<LineupRec>
    suspend fun matchesByIds(ids: List<String>): List<MatchRec>

    /** Uploads an event; one the server already has is ignored, so an event never lands twice. */
    suspend fun insertEvent(event: EventRec)
    suspend fun deleteEvent(id: String)

    suspend fun announcements(competitionId: String): List<AnnouncementRec>
    suspend fun postAnnouncement(row: JsonObject): AnnouncementRec
    suspend fun announcement(id: String): AnnouncementRec?
    suspend fun notifications(): List<NotificationRec>
    suspend fun markRead(id: String, at: String)
    suspend fun markAllRead(userId: String, at: String)
    suspend fun prefs(userId: String): PrefsRec?
    suspend fun savePrefs(prefs: PrefsRec)
}

/** `%`, `_` and `\` typed into a search match themselves, not any text. */
fun likePattern(query: String): String =
    "%" + escapeLike(query) + "%"

private fun escapeLike(text: String): String =
    text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

class SupabaseLeagueRemote(private val client: () -> SupabaseClient) : LeagueRemote {

    private fun table(name: String) = client().from(name)

    override suspend fun follows(userId: String): List<FollowRec> =
        table("follows").select { filter { eq("user_id", userId) } }.decodeList()

    override suspend fun competitions(ids: List<String>): List<CompetitionRec> =
        if (ids.isEmpty()) emptyList() else table("competitions").select { filter { isIn("id", ids) } }.decodeList()

    override suspend fun competition(id: String): CompetitionRec =
        table("competitions").select { filter { eq("id", id) } }.decodeSingle()

    override suspend fun latestCompetitions(limit: Int): List<CompetitionRec> =
        table("competitions").select {
            filter { neq("status", "finished") }
            order("created_at", Order.DESCENDING)
            limit(limit.toLong())
        }.decodeList()

    override suspend fun createCompetition(row: JsonObject): CompetitionRec =
        table("competitions").insert(row) { select() }.decodeSingle()

    override suspend fun updateCompetition(id: String, columns: JsonObject) {
        table("competitions").update(columns) { filter { eq("id", id) } }
    }

    override suspend fun joinCode(competitionId: String): String? =
        table("competition_codes").select { filter { eq("competition_id", competitionId) } }
            .decodeSingleOrNull<CompetitionCode>()?.joinCode

    override suspend fun follow(userId: String, competitionId: String) {
        table("follows").upsert(FollowRec(userId, competitionId)) { ignoreDuplicates = true }
    }

    override suspend fun unfollow(userId: String, competitionId: String) {
        table("follows").delete { filter { eq("user_id", userId); eq("competition_id", competitionId) } }
    }

    override suspend fun teams(ids: List<String>): List<TeamRec> =
        if (ids.isEmpty()) emptyList() else table("teams").select { filter { isIn("id", ids) } }.decodeList()

    override suspend fun memberships(userId: String): List<MemberRec> =
        table("team_members").select { filter { eq("player_id", userId) } }.decodeList()

    override suspend fun squads(teamIds: List<String>): List<MemberRec> =
        if (teamIds.isEmpty()) emptyList() else table("team_members").select { filter { isIn("team_id", teamIds) } }.decodeList()

    override suspend fun createTeam(row: JsonObject): TeamRec = table("teams").insert(row) { select() }.decodeSingle()

    override suspend fun updateTeam(id: String, columns: JsonObject) {
        table("teams").update(columns) { filter { eq("id", id) } }
    }

    override suspend fun inviteCode(teamId: String): String? =
        table("team_codes").select { filter { eq("team_id", teamId) } }.decodeSingleOrNull<TeamCode>()?.inviteCode

    override suspend fun teamByInvite(code: String): TeamPreview? =
        client().postgrest.rpc("team_by_invite", buildJsonObject { put("p_code", code) }).decodeList<TeamPreview>().firstOrNull()

    // A wrong code answers null (the database counts wrong codes, and an error would undo the count).
    override suspend fun joinTeam(code: String): String =
        client().postgrest.rpc("join_team", buildJsonObject { put("p_code", code) }).decodeAs<String?>()
            ?: throw NoSuchElementException("No team has that invite code")

    override suspend fun respondInvite(teamId: String, accept: Boolean) {
        client().postgrest.rpc("respond_invite", buildJsonObject { put("p_team_id", teamId); put("p_accept", accept) })
    }

    // Only the columns set here: an explicit null would override joined_at's default and be refused.
    override suspend fun invite(teamId: String, playerId: String) {
        table("team_members").insert(
            buildJsonObject {
                put("team_id", teamId)
                put("player_id", playerId)
                put("status", MemberRec.STATUS_INVITED)
            },
        )
    }

    override suspend fun updateMember(teamId: String, playerId: String, number: Int?, position: String?) {
        table("team_members").update(buildJsonObject { put("shirt_number", number); put("position", position) }) {
            filter { eq("team_id", teamId); eq("player_id", playerId) }
        }
    }

    override suspend fun removeMember(teamId: String, playerId: String) {
        table("team_members").delete { filter { eq("team_id", teamId); eq("player_id", playerId) } }
    }

    override suspend fun profiles(ids: List<String>): List<ProfileRec> =
        if (ids.isEmpty()) emptyList() else table("profiles").select { filter { isIn("id", ids) } }.decodeList()

    override suspend fun searchCompetitions(query: String, limit: Int, city: String?): List<CompetitionRec> =
        table("competitions").select {
            filter {
                if (query.isNotBlank()) ilike("name", likePattern(query))
                if (city != null) ilike("city", escapeLike(city))
            }
            limit(limit.toLong())
        }.decodeList()

    override suspend fun searchTeams(query: String, limit: Int): List<TeamRec> {
        val text = query.trim()
        val code = text.uppercase()
        val couldBeCode = text.all { it.code < 128 } && TeamDraft.SHORT_CODE.matches(code)
        return table("teams").select {
            filter {
                // Only code-shaped search terms go into a compound PostgREST filter.
                if (couldBeCode) {
                    or {
                        ilike("name", likePattern(text))
                        eq("short_code", code)
                    }
                } else {
                    ilike("name", likePattern(text))
                }
            }
            limit(limit.toLong())
        }.decodeList()
    }

    override suspend fun searchProfiles(query: String, position: String?, limit: Int, city: String?): List<ProfileRec> =
        table("profiles").select {
            filter {
                if (query.isNotBlank()) ilike("full_name", likePattern(query))
                if (position != null) contains("positions", listOf(position))
                if (city != null) ilike("city", escapeLike(city))
            }
            limit(limit.toLong())
        }.decodeList()

    override suspend fun entries(competitionId: String): List<EntryRec> =
        table("competition_teams").select { filter { eq("competition_id", competitionId) } }.decodeList()

    override suspend fun entriesOfTeams(teamIds: List<String>): List<EntryRec> =
        if (teamIds.isEmpty()) emptyList() else table("competition_teams").select { filter { isIn("team_id", teamIds) } }.decodeList()

    override suspend fun requestEntry(joinCode: String, teamId: String): String =
        client().postgrest.rpc("request_entry", buildJsonObject { put("p_join_code", joinCode); put("p_team_id", teamId) }).decodeAs<String?>()
            ?: throw NoSuchElementException("No open competition has that join code")

    override suspend fun decideEntry(competitionId: String, teamId: String, status: String) {
        table("competition_teams").update(buildJsonObject { put("status", status) }) {
            filter { eq("competition_id", competitionId); eq("team_id", teamId) }
        }
    }

    // Only the columns set here, so requested_at and decided_at keep their defaults.
    override suspend fun addTeam(competitionId: String, teamId: String) {
        table("competition_teams").insert(
            buildJsonObject {
                put("competition_id", competitionId)
                put("team_id", teamId)
                put("status", EntryRec.STATUS_APPROVED)
            },
        )
    }

    override suspend fun matches(competitionId: String): List<MatchRec> =
        table("matches").select { filter { eq("competition_id", competitionId) }; order("round", Order.ASCENDING) }.decodeList()

    override suspend fun match(id: String): MatchRec = table("matches").select { filter { eq("id", id) } }.decodeSingle()

    override suspend fun publishFixtures(competitionId: String, matches: List<JsonObject>) {
        client().postgrest.rpc("publish_fixtures", buildJsonObject {
            put("p_competition_id", competitionId)
            put("p_matches", JsonArray(matches))
        })
    }

    override suspend fun updateMatch(id: String, columns: JsonObject) {
        table("matches").update(columns) { filter { eq("id", id) } }
    }

    override suspend fun eventsOfPlayer(playerId: String): List<EventRec> =
        table("match_events").select {
            filter {
                or {
                    eq("player_id", playerId)
                    eq("assist_id", playerId)
                    eq("player_on_id", playerId)
                }
            }
        }.decodeList()

    override suspend fun lineupsOfPlayer(playerId: String): List<LineupRec> =
        table("match_lineups").select { filter { eq("player_id", playerId) } }.decodeList()

    override suspend fun matchesByIds(ids: List<String>): List<MatchRec> =
        if (ids.isEmpty()) emptyList() else table("matches").select { filter { isIn("id", ids) } }.decodeList()

    override suspend fun lineups(matchId: String): List<LineupRec> =
        table("match_lineups").select { filter { eq("match_id", matchId) } }.decodeList()

    override suspend fun saveLineups(matchId: String, lineups: List<LineupRec>) {
        table("match_lineups").delete { filter { eq("match_id", matchId) } }
        if (lineups.isNotEmpty()) table("match_lineups").insert(lineups)
    }

    override suspend fun events(matchId: String): List<EventRec> =
        table("match_events").select { filter { eq("match_id", matchId) } }.decodeList()

    override suspend fun eventsOfCompetition(competitionId: String): List<EventRec> =
        table("match_events").select(Columns.raw("*, matches!inner(competition_id)")) {
            filter { eq("matches.competition_id", competitionId) }
        }.decodeList()

    override suspend fun insertEvent(event: EventRec) {
        table("match_events").upsert(event) {
            onConflict = "id"
            ignoreDuplicates = true
        }
    }

    override suspend fun deleteEvent(id: String) {
        table("match_events").delete { filter { eq("id", id) } }
    }

    override suspend fun announcements(competitionId: String): List<AnnouncementRec> =
        table("announcements").select {
            filter { eq("competition_id", competitionId) }
            order("created_at", Order.DESCENDING)
        }.decodeList()

    override suspend fun postAnnouncement(row: JsonObject): AnnouncementRec =
        table("announcements").insert(row) { select() }.decodeSingle()

    override suspend fun announcement(id: String): AnnouncementRec? =
        table("announcements").select { filter { eq("id", id) } }.decodeSingleOrNull()

    override suspend fun notifications(): List<NotificationRec> =
        table("notifications").select { order("created_at", Order.DESCENDING); limit(100) }.decodeList()

    override suspend fun markRead(id: String, at: String) {
        table("notifications").update(buildJsonObject { put("read_at", at) }) {
            filter { eq("id", id); exact("read_at", null) }
        }
    }

    override suspend fun markAllRead(userId: String, at: String) {
        // A queued read must not mark notifications that arrived after the tap.
        table("notifications").update(buildJsonObject { put("read_at", at) }) {
            filter { eq("user_id", userId); exact("read_at", null); lte("created_at", at) }
        }
    }

    override suspend fun prefs(userId: String): PrefsRec? =
        table("notification_prefs").select { filter { eq("user_id", userId) } }.decodeSingleOrNull()

    override suspend fun savePrefs(prefs: PrefsRec) {
        table("notification_prefs").update(
            buildJsonObject {
                put("reminders", prefs.reminders)
                put("scores", prefs.scores)
                put("schedule", prefs.schedule)
                put("announcements", prefs.announcements)
            },
        ) { filter { eq("user_id", prefs.userId) } }
    }

    @Serializable
    private data class CompetitionCode(@kotlinx.serialization.SerialName("join_code") val joinCode: String)

    @Serializable
    private data class TeamCode(@kotlinx.serialization.SerialName("invite_code") val inviteCode: String)
}
