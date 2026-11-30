package com.leaguex.app

import com.leaguex.app.data.remote.LeagueRemote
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
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The league backend in memory, behaving like the database where tests depend on it: codes are made, joining is
 * idempotent, an event uploaded twice is kept once, and unknown codes are refused. [me] is the signed-in account.
 */
class FakeLeagueRemote : LeagueRemote {
    var me: String = "me"
    val competitions = mutableMapOf<String, CompetitionRec>()
    val joinCodes = mutableMapOf<String, String>()
    val follows = mutableSetOf<FollowRec>()
    val teams = mutableMapOf<String, TeamRec>()
    val inviteCodes = mutableMapOf<String, String>()
    val members = mutableListOf<MemberRec>()
    val entries = mutableListOf<EntryRec>()
    val matches = mutableMapOf<String, MatchRec>()
    val lineups = mutableListOf<LineupRec>()
    val events = mutableMapOf<String, EventRec>()
    val announcements = mutableListOf<AnnouncementRec>()
    val notifications = mutableListOf<NotificationRec>()
    val profiles = mutableMapOf<String, ProfileRec>()
    var prefs: PrefsRec? = null
    val eventUploads = mutableListOf<String>()

    /** When set, every call throws it (to act out a dropped connection or a refusal). */
    var failure: Exception? = null

    private fun check() = failure?.let { throw it }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonObject.bool(key: String) = this[key]?.jsonPrimitive?.booleanOrNull

    override suspend fun follows(userId: String) = check().let { follows.filter { it.userId == userId } }
    override suspend fun competitions(ids: List<String>) = check().let { ids.mapNotNull { competitions[it] } }
    override suspend fun competition(id: String) = check().let { competitions[id] ?: throw NoSuchElementException(id) }
    override suspend fun latestCompetitions(limit: Int) = check().let { competitions.values.take(limit) }

    override suspend fun createCompetition(row: JsonObject): CompetitionRec {
        check()
        val c = CompetitionRec(
            id = UUID.randomUUID().toString(), kind = row.text("kind") ?: "league", name = row.text("name").orEmpty(),
            season = row.text("season"), venue = row.text("venue"), organizerId = me,
            homeAndAway = row.bool("home_and_away") ?: false, pointsWin = row.int("points_win") ?: 3,
            pointsDraw = row.int("points_draw") ?: 1, pointsLoss = row.int("points_loss") ?: 0,
            halfMinutes = row.int("half_minutes") ?: 20,
        )
        competitions[c.id] = c
        joinCodes[c.id] = "TST-" + "${joinCodes.size + 1}".padStart(6, 'K') // the real form: initials, a hyphen and six
        follows += FollowRec(me, c.id)
        return c
    }

    override suspend fun updateCompetition(id: String, columns: JsonObject) {
        check()
        val c = competitions.getValue(id)
        competitions[id] = c.copy(name = columns.text("name") ?: c.name, status = columns.text("status") ?: c.status)
    }

    override suspend fun joinCode(competitionId: String) = check().let { joinCodes[competitionId] }
    override suspend fun follow(userId: String, competitionId: String) = check().let { follows += FollowRec(userId, competitionId); Unit }
    override suspend fun unfollow(userId: String, competitionId: String) = check().let { follows -= FollowRec(userId, competitionId); Unit }

    override suspend fun teams(ids: List<String>) = check().let { ids.mapNotNull { teams[it] } }
    override suspend fun memberships(userId: String) = check().let { members.filter { it.playerId == userId } }
    override suspend fun squads(teamIds: List<String>) = check().let { members.filter { it.teamId in teamIds } }

    override suspend fun createTeam(row: JsonObject): TeamRec {
        check()
        val t = TeamRec(UUID.randomUUID().toString(), row.text("name").orEmpty(), row.text("short_code").orEmpty(), row.text("color") ?: "#1F3FD1", captainId = me)
        teams[t.id] = t
        inviteCodes[t.id] = "INV" + "${inviteCodes.size + 1}".padStart(7, 'K') // the real form: ten letters and numbers
        members += MemberRec(t.id, me, status = MemberRec.STATUS_ACTIVE)
        return t
    }

    override suspend fun updateTeam(id: String, columns: JsonObject) {
        check()
        val t = teams.getValue(id)
        teams[id] = t.copy(name = columns.text("name") ?: t.name, shortCode = columns.text("short_code") ?: t.shortCode, logoPath = columns.text("logo_path") ?: t.logoPath)
    }

    override suspend fun inviteCode(teamId: String) = check().let { inviteCodes[teamId] }

    override suspend fun teamByInvite(code: String): TeamPreview? {
        check()
        val teamId = inviteCodes.entries.firstOrNull { it.value == code.trim().uppercase() }?.key ?: return null
        val t = teams.getValue(teamId)
        return TeamPreview(t.id, t.name, t.shortCode, t.color, captainName = profiles[t.captainId]?.fullName.orEmpty(), members = members.count { it.teamId == teamId })
    }

    override suspend fun joinTeam(code: String): String {
        check()
        val teamId = inviteCodes.entries.firstOrNull { it.value == code.trim().uppercase() }?.key ?: throw NoSuchElementException("code")
        members.removeAll { it.teamId == teamId && it.playerId == me }
        members += MemberRec(teamId, me, status = MemberRec.STATUS_ACTIVE)
        return teamId
    }

    override suspend fun respondInvite(teamId: String, accept: Boolean) {
        check()
        val invite = members.first { it.teamId == teamId && it.playerId == me }
        members -= invite
        if (accept) members += invite.copy(status = MemberRec.STATUS_ACTIVE)
    }

    override suspend fun invite(teamId: String, playerId: String) = check().let { members += MemberRec(teamId, playerId, status = MemberRec.STATUS_INVITED); Unit }

    override suspend fun updateMember(teamId: String, playerId: String, number: Int?, position: String?) {
        check()
        val i = members.indexOfFirst { it.teamId == teamId && it.playerId == playerId }
        members[i] = members[i].copy(shirtNumber = number, position = position)
    }

    override suspend fun removeMember(teamId: String, playerId: String) = check().let { members.removeAll { it.teamId == teamId && it.playerId == playerId }; Unit }
    override suspend fun profiles(ids: List<String>) = check().let { ids.mapNotNull { profiles[it] } }

    override suspend fun searchCompetitions(query: String, limit: Int, city: String?) =
        check().let { competitions.values.filter { it.name.contains(query.trim(), ignoreCase = true) && (city == null || it.city.equals(city, ignoreCase = true)) }.take(limit) }
    override suspend fun searchTeams(query: String, limit: Int): List<TeamRec> {
        check()
        val text = query.trim()
        return teams.values.filter {
            it.name.contains(text, ignoreCase = true) || it.shortCode.equals(text, ignoreCase = true)
        }.take(limit)
    }
    override suspend fun searchProfiles(query: String, position: String?, limit: Int, city: String?) =
        check().let {
            profiles.values.filter {
                it.fullName.contains(query.trim(), ignoreCase = true) &&
                    (position == null || position in it.positions) &&
                    (city == null || it.city.equals(city, ignoreCase = true))
            }.take(limit)
        }

    override suspend fun entries(competitionId: String) = check().let { entries.filter { it.competitionId == competitionId } }
    override suspend fun entriesOfTeams(teamIds: List<String>) = check().let { entries.filter { it.teamId in teamIds } }

    override suspend fun requestEntry(joinCode: String, teamId: String): String {
        check()
        val cid = joinCodes.entries.firstOrNull { it.value == joinCode.trim().uppercase() }?.key ?: throw NoSuchElementException("code")
        entries.removeAll { it.competitionId == cid && it.teamId == teamId }
        entries += EntryRec(cid, teamId, EntryRec.STATUS_PENDING, requestedByCaptain = true)
        return cid
    }

    override suspend fun decideEntry(competitionId: String, teamId: String, status: String) {
        check()
        val i = entries.indexOfFirst { it.competitionId == competitionId && it.teamId == teamId }
        entries[i] = entries[i].copy(status = status)
    }

    override suspend fun addTeam(competitionId: String, teamId: String) = check().let { entries += EntryRec(competitionId, teamId, EntryRec.STATUS_APPROVED); Unit }

    override suspend fun matches(competitionId: String) = check().let { matches.values.filter { it.competitionId == competitionId } }
    override suspend fun match(id: String) = check().let { matches[id] ?: throw NoSuchElementException(id) }

    override suspend fun publishFixtures(competitionId: String, matches: List<JsonObject>) {
        check()
        val competition = competitions.getValue(competitionId)
        if (this.matches.values.none { it.competitionId == competitionId }) {
            require(matches.isNotEmpty())
            for (row in matches) {
                val m = MatchRec(
                    id = UUID.randomUUID().toString(), competitionId = competitionId,
                    round = row.int("round") ?: 1, homeTeamId = row.text("home_team_id"), awayTeamId = row.text("away_team_id"),
                    kickoffAt = row.text("kickoff_at"), venue = row.text("venue"),
                )
                this.matches[m.id] = m
            }
        }
        if (competition.status == "open") competitions[competitionId] = competition.copy(status = "running")
    }

    override suspend fun updateMatch(id: String, columns: JsonObject) {
        check()
        val m = matches.getValue(id)
        matches[id] = m.copy(
            status = columns.text("status") ?: m.status, period = columns.text("period") ?: m.period,
            kickoffAt = columns.text("kickoff_at") ?: m.kickoffAt, venue = columns.text("venue") ?: m.venue,
            clockSeconds = columns.int("clock_seconds") ?: m.clockSeconds,
        )
    }

    override suspend fun lineups(matchId: String) = check().let { lineups.filter { it.matchId == matchId } }
    override suspend fun saveLineups(matchId: String, lineups: List<LineupRec>) {
        check()
        this.lineups.removeAll { it.matchId == matchId }
        this.lineups += lineups
    }

    override suspend fun events(matchId: String) = check().let { events.values.filter { it.matchId == matchId } }
    override suspend fun eventsOfCompetition(competitionId: String) =
        check().let { events.values.filter { matches[it.matchId]?.competitionId == competitionId } }

    override suspend fun insertEvent(event: EventRec) {
        check()
        eventUploads += event.id
        events.putIfAbsent(event.id, event)
        val m = matches[event.matchId] ?: return
        val goals = events.values.filter { it.matchId == m.id && it.kind == EventRec.GOAL }
        matches[m.id] = m.copy(homeScore = goals.count { it.teamId == m.homeTeamId }, awayScore = goals.count { it.teamId == m.awayTeamId })
    }

    override suspend fun deleteEvent(id: String) = check().let { events.remove(id); Unit }

    override suspend fun eventsOfPlayer(playerId: String) =
        check().let { events.values.filter { it.playerId == playerId || it.assistId == playerId || it.playerOnId == playerId } }
    override suspend fun lineupsOfPlayer(playerId: String) = check().let { lineups.filter { it.playerId == playerId } }
    override suspend fun matchesByIds(ids: List<String>) = check().let { ids.mapNotNull { matches[it] } }

    override suspend fun announcements(competitionId: String) = check().let { announcements.filter { it.competitionId == competitionId } }

    override suspend fun postAnnouncement(row: JsonObject): AnnouncementRec {
        check()
        val a = AnnouncementRec(UUID.randomUUID().toString(), row.text("competition_id")!!, row.text("title")!!, row.text("body")!!, row.text("audience") ?: "everyone", row.bool("send_push") ?: false, me, "2026-11-30T10:00:00+00:00")
        announcements += a
        return a
    }

    override suspend fun announcement(id: String) = check().let { announcements.firstOrNull { it.id == id } }
    override suspend fun notifications() = check().let { notifications.filter { it.userId == me } }
    override suspend fun markRead(id: String, at: String) {
        check()
        val i = notifications.indexOfFirst { it.id == id }
        if (i >= 0 && notifications[i].readAt == null) notifications[i] = notifications[i].copy(readAt = at)
    }
    override suspend fun markAllRead(userId: String, at: String) = check().let {
        val cutoff = Instant.parse(at)
        notifications.replaceAll { note ->
            if (note.userId == me && note.userId == userId && note.readAt == null && note.createdAt?.let { Instant.parse(it) <= cutoff } == true) {
                note.copy(readAt = at)
            } else note
        }
    }
    override suspend fun prefs(userId: String) = check().let { prefs }
    override suspend fun savePrefs(prefs: PrefsRec) = check().let { this.prefs = prefs }
}
