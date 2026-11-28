package com.leaguex.app.domain

import com.leaguex.app.data.rows.CompetitionRec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class DraftProblem { NAME_REQUIRED, POINTS_ORDER, HALF_LENGTH }

/** A league or tournament being set up in the Create steps (32–35), before it's published. */
data class CompetitionDraft(
    val kind: String = CompetitionRec.KIND_LEAGUE,
    val name: String = "",
    val season: String = "",
    val province: String? = null,
    val city: String? = null,
    val venue: String = "",
    val homeAndAway: Boolean = true,
    val pointsWin: Int = 3,
    val pointsDraw: Int = 1,
    val pointsLoss: Int = 0,
    val playoffTeams: Int = 0,
    val halfMinutes: Int = 20,
    val extraTime: Boolean = false,
    val penalties: Boolean = true,
    val thirdPlace: Boolean = false,
) {
    fun problems(): List<DraftProblem> = buildList {
        if (name.isBlank()) add(DraftProblem.NAME_REQUIRED)
        if (!(pointsWin > pointsDraw && pointsDraw >= pointsLoss && pointsLoss >= 0)) add(DraftProblem.POINTS_ORDER)
        if (halfMinutes !in 5..60) add(DraftProblem.HALF_LENGTH)
    }

    /** The competition's columns as Supabase stores them; the organizer and join code are set by the database. */
    fun columns(): JsonObject = buildJsonObject {
        put("kind", kind)
        put("name", name.trim())
        put("season", season.trim().ifEmpty { null })
        put("province", province)
        put("city", city)
        put("venue", venue.trim().ifEmpty { null })
        put("home_and_away", homeAndAway)
        put("points_win", pointsWin)
        put("points_draw", pointsDraw)
        put("points_loss", pointsLoss)
        put("playoff_teams", playoffTeams)
        put("half_minutes", halfMinutes)
        put("extra_time", extraTime)
        put("penalties", penalties)
        put("third_place", thirdPlace)
    }

    companion object {
        /** A draft of [competition], for editing its details and rules from League settings. */
        fun of(competition: CompetitionRec) = CompetitionDraft(
            kind = competition.kind, name = competition.name, season = competition.season.orEmpty(),
            province = competition.province, city = competition.city, venue = competition.venue.orEmpty(),
            homeAndAway = competition.homeAndAway, pointsWin = competition.pointsWin, pointsDraw = competition.pointsDraw,
            pointsLoss = competition.pointsLoss, playoffTeams = competition.playoffTeams,
            halfMinutes = competition.halfMinutes, extraTime = competition.extraTime, penalties = competition.penalties,
            thirdPlace = competition.thirdPlace,
        )
    }
}

/**
 * The draft the Create steps share: Type, Details, Rules and Review each change it. [editing] is the competition League
 * settings is changing, or null when a new one is being made.
 */
object CreateDraftStore {
    var draft = CompetitionDraft()
    var editing: String? = null

    fun startNew() {
        draft = CompetitionDraft()
        editing = null
    }

    fun startEditing(competition: CompetitionRec) {
        draft = CompetitionDraft.of(competition)
        editing = competition.id
    }
}

enum class TeamProblem { NAME, SHORT_CODE, COLOR }

/** A team being made or edited (Register a team, Edit team). */
data class TeamDraft(val name: String, val shortCode: String, val color: String) {
    /** The short code as it's stored: trimmed, upper case. */
    val code: String get() = shortCode.trim().uppercase()

    fun problems(): List<TeamProblem> = buildList {
        if (name.trim().length !in 2..40) add(TeamProblem.NAME)
        if (!SHORT_CODE.matches(code)) add(TeamProblem.SHORT_CODE)
        if (!COLOR.matches(color)) add(TeamProblem.COLOR)
    }

    fun columns(): JsonObject = buildJsonObject {
        put("name", name.trim())
        put("short_code", code)
        put("color", color)
    }

    companion object {
        internal val SHORT_CODE = Regex("^[A-Z0-9]{2,4}$")
        private val COLOR = Regex("^#[0-9A-Fa-f]{6}$")
    }
}
