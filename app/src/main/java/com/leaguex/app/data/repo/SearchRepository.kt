package com.leaguex.app.data.repo

import com.leaguex.app.data.Outcome
import com.leaguex.app.data.attempt
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.LeagueRemote
import com.leaguex.app.data.rows.CompetitionRec
import com.leaguex.app.data.rows.ProfileRec
import com.leaguex.app.data.rows.TeamRec
import java.text.Normalizer
import java.util.Locale

/** What a search found, by kind. */
data class SearchResults(
    val leagues: List<CompetitionRec> = emptyList(),
    val teams: List<TeamRec> = emptyList(),
    val players: List<ProfileRec> = emptyList(),
) {
    val isEmpty: Boolean get() = leagues.isEmpty() && teams.isEmpty() && players.isEmpty()
    val size: Int get() = leagues.size + teams.size + players.size
}

/**
 * Finds leagues, teams and players by name. Online it asks the backend (a case-insensitive match, with the query's own
 * % and _ taken literally) and keeps what it found on the phone; offline, or when the backend can't be reached, it
 * searches the phone's copy, ignoring case and Unicode forms, so Urdu names are found as typed.
 */
class SearchRepository(
    private val remote: LeagueRemote,
    private val db: LocalDb,
    private val connectivity: Connectivity,
) {
    suspend fun search(query: String): SearchResults {
        val q = query.trim()
        if (q.isEmpty()) return SearchResults()
        val online = attempt(connectivity) {
            SearchResults(remote.searchCompetitions(q, LIMIT), remote.searchTeams(q, LIMIT), remote.searchProfiles(q, null, LIMIT))
        }
        if (online is Outcome.Ok) {
            val found = online.value
            db.competitions().upsert(*found.leagues.toTypedArray())
            db.teams().upsert(*found.teams.toTypedArray())
            db.people().upsert(*found.players.toTypedArray())
            return found
        }
        val wanted = fold(q)
        return SearchResults(
            db.competitions().all().filter { fold(it.name).contains(wanted) }.take(LIMIT),
            db.teams().all().filter { fold(it.name).contains(wanted) || fold(it.shortCode) == wanted }.take(LIMIT),
            db.people().all().filter { fold(it.fullName).contains(wanted) }.take(LIMIT),
        )
    }

    companion object {
        const val LIMIT = 20

        /** [text] compared without case, Unicode forms or repeated spaces. */
        fun fold(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")
    }
}
