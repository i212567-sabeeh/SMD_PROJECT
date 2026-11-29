package com.leaguex.app.data.rows

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The league's rows: each is a Supabase table (by its column names) and its copy on the phone (by property names).
// Timestamps stay as Supabase's ISO-8601 text; kit/Dates.kt reads them.

/** A league or knockout tournament (`competitions`). */
@Serializable
@Entity(tableName = "competitions")
data class CompetitionRec(
    @PrimaryKey val id: String,
    val kind: String = KIND_LEAGUE,
    val name: String,
    val season: String? = null,
    val province: String? = null,
    val city: String? = null,
    val venue: String? = null,
    @SerialName("banner_path") val bannerPath: String? = null,
    @SerialName("organizer_id") val organizerId: String,
    @SerialName("home_and_away") val homeAndAway: Boolean = false,
    @SerialName("points_win") val pointsWin: Int = 3,
    @SerialName("points_draw") val pointsDraw: Int = 1,
    @SerialName("points_loss") val pointsLoss: Int = 0,
    @SerialName("playoff_teams") val playoffTeams: Int = 0,
    @SerialName("half_minutes") val halfMinutes: Int = 20,
    @SerialName("extra_time") val extraTime: Boolean = false,
    val penalties: Boolean = true,
    @SerialName("third_place") val thirdPlace: Boolean = false,
    val status: String = "open",
    @SerialName("created_at") val createdAt: String? = null,
) {
    val isLeague: Boolean get() = kind == KIND_LEAGUE

    companion object {
        const val KIND_LEAGUE = "league"
        const val KIND_TOURNAMENT = "tournament"
    }
}

/** A competition's join code or a team's invite code, which only its organizer or captain can read. */
@Entity(tableName = "codes")
data class CodeRec(@PrimaryKey val ownerId: String, val code: String)

/** A team (`teams`), made once and entered into any competition. */
@Serializable
@Entity(tableName = "teams")
data class TeamRec(
    @PrimaryKey val id: String,
    val name: String,
    @SerialName("short_code") val shortCode: String,
    val color: String = "#1F3FD1",
    @SerialName("logo_path") val logoPath: String? = null,
    @SerialName("captain_id") val captainId: String,
    @SerialName("created_at") val createdAt: String? = null,
)

/** A squad member (`team_members`): joined (active) or invited by the captain. */
@Serializable
@Entity(tableName = "members", primaryKeys = ["teamId", "playerId"])
data class MemberRec(
    @SerialName("team_id") val teamId: String,
    @SerialName("player_id") val playerId: String,
    @SerialName("shirt_number") val shirtNumber: Int? = null,
    val position: String? = null,
    val status: String = STATUS_ACTIVE,
    @SerialName("joined_at") val joinedAt: String? = null,
) {
    companion object {
        const val STATUS_ACTIVE = "active"
        const val STATUS_INVITED = "invited"
    }
}

/** A team's entry into a competition (`competition_teams`): pending, approved or declined. */
@Serializable
@Entity(tableName = "entries", primaryKeys = ["competitionId", "teamId"])
data class EntryRec(
    @SerialName("competition_id") val competitionId: String,
    @SerialName("team_id") val teamId: String,
    val status: String = STATUS_PENDING,
    @SerialName("requested_by_captain") val requestedByCaptain: Boolean = false,
    @SerialName("requested_at") val requestedAt: String? = null,
    @SerialName("decided_at") val decidedAt: String? = null,
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_APPROVED = "approved"
        const val STATUS_DECLINED = "declined"
    }
}

/** Someone following a competition (`follows`). */
@Serializable
@Entity(tableName = "follows", primaryKeys = ["userId", "competitionId"])
data class FollowRec(
    @SerialName("user_id") val userId: String,
    @SerialName("competition_id") val competitionId: String,
)

/** A fixture and its live state (`matches`). The score comes from the match's goal events. */
@Serializable
@Entity(tableName = "matches")
data class MatchRec(
    @PrimaryKey val id: String,
    @SerialName("competition_id") val competitionId: String,
    val round: Int,
    @SerialName("home_team_id") val homeTeamId: String? = null,
    @SerialName("away_team_id") val awayTeamId: String? = null,
    @SerialName("kickoff_at") val kickoffAt: String? = null,
    val venue: String? = null,
    val status: String = STATUS_SCHEDULED,
    val period: String = "not_started",
    @SerialName("clock_seconds") val clockSeconds: Int = 0,
    @SerialName("clock_running_since") val clockRunningSince: String? = null,
    @SerialName("home_score") val homeScore: Int = 0,
    @SerialName("away_score") val awayScore: Int = 0,
    @SerialName("home_pens") val homePens: Int? = null,
    @SerialName("away_pens") val awayPens: Int? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val isLive: Boolean get() = status == STATUS_LIVE
    val isFinished: Boolean get() = status == STATUS_FINISHED

    companion object {
        const val STATUS_SCHEDULED = "scheduled"
        const val STATUS_LIVE = "live"
        const val STATUS_FINISHED = "finished"
    }
}

/** A player picked to play in a match (`match_lineups`). */
@Serializable
@Entity(tableName = "lineups", primaryKeys = ["matchId", "playerId"])
data class LineupRec(
    @SerialName("match_id") val matchId: String,
    @SerialName("player_id") val playerId: String,
    @SerialName("team_id") val teamId: String,
)

/** A goal, card, substitution, period mark or shoot-out kick (`match_events`). The phone makes its id. */
@Serializable
@Entity(tableName = "events")
data class EventRec(
    @PrimaryKey val id: String,
    @SerialName("match_id") val matchId: String,
    val kind: String,
    @SerialName("team_id") val teamId: String? = null,
    @SerialName("player_id") val playerId: String? = null,
    @SerialName("assist_id") val assistId: String? = null,
    @SerialName("player_on_id") val playerOnId: String? = null,
    val minute: Int = 0,
    @SerialName("added_minute") val addedMinute: Int = 0,
    val note: String? = null,
    @SerialName("recorded_at") val recordedAt: String,
) {
    companion object {
        const val GOAL = "goal"
        const val YELLOW = "yellow"
        const val RED = "red"
        const val SUB = "sub"
        const val PERIOD = "period"
        const val PEN_SCORED = "pen_scored"
        const val PEN_MISSED = "pen_missed"

        /** The note on a goal a player scored into their own net: it counts for the other team, not for them. */
        const val NOTE_OWN_GOAL = "Own goal"
        const val NOTE_PENALTY = "Penalty"
    }

    val isOwnGoal: Boolean get() = kind == GOAL && note == NOTE_OWN_GOAL
}

/** A competition announcement (`announcements`), for everyone following or for captains only. */
@Serializable
@Entity(tableName = "announcements")
data class AnnouncementRec(
    @PrimaryKey val id: String,
    @SerialName("competition_id") val competitionId: String,
    val title: String,
    val body: String,
    val audience: String = AUDIENCE_EVERYONE,
    @SerialName("send_push") val sendPush: Boolean = false,
    @SerialName("author_id") val authorId: String,
    @SerialName("created_at") val createdAt: String? = null,
) {
    companion object {
        const val AUDIENCE_EVERYONE = "everyone"
        const val AUDIENCE_CAPTAINS = "captains"
    }
}

/** One of the signed-in person's in-app notifications (`notifications`). */
@Serializable
@Entity(tableName = "notifications")
data class NotificationRec(
    @PrimaryKey val id: String,
    @SerialName("user_id") val userId: String,
    val kind: String,
    val title: String,
    val body: String,
    @SerialName("competition_id") val competitionId: String? = null,
    @SerialName("match_id") val matchId: String? = null,
    @SerialName("team_id") val teamId: String? = null,
    @SerialName("announcement_id") val announcementId: String? = null,
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

/** Which alerts the signed-in person wants (`notification_prefs`). */
@Serializable
@Entity(tableName = "prefs")
data class PrefsRec(
    @PrimaryKey @SerialName("user_id") val userId: String,
    val reminders: Boolean = true,
    val scores: Boolean = true,
    val schedule: Boolean = true,
    val announcements: Boolean = true,
)

/** A team as an invite code shows it before joining (`team_by_invite`). */
@Serializable
data class TeamPreview(
    val id: String,
    val name: String,
    @SerialName("short_code") val shortCode: String,
    val color: String,
    @SerialName("logo_path") val logoPath: String? = null,
    @SerialName("captain_name") val captainName: String = "",
    val members: Int = 0,
)
