package com.leaguex.app.home

import com.leaguex.app.data.rows.CompetitionRec

enum class HomeKind { NOTHING_FOLLOWED, LEAGUE, TOURNAMENT }

/** What Home shows: nothing followed yet, a league or a tournament, with its live, offline and organizer parts. */
data class HomeState(val kind: HomeKind, val live: Boolean, val offline: Boolean, val organizer: Boolean)

/** Home's state for the [picked] competition (null when the person follows nothing), seen by [me]. */
fun homeState(picked: CompetitionRec?, me: String?, hasLiveMatch: Boolean, online: Boolean): HomeState = HomeState(
    kind = when {
        picked == null -> HomeKind.NOTHING_FOLLOWED
        picked.isLeague -> HomeKind.LEAGUE
        else -> HomeKind.TOURNAMENT
    },
    live = picked != null && hasLiveMatch,
    offline = !online,
    organizer = picked != null && me != null && picked.organizerId == me,
)
