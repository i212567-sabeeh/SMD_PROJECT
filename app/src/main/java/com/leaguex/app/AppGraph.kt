package com.leaguex.app

import android.content.Context
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.AndroidConnectivity
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.Remotes
import com.leaguex.app.data.remote.SupabaseRemotes
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.repo.CompetitionRepository
import com.leaguex.app.data.repo.MatchRepository
import com.leaguex.app.data.repo.PickedCompetition
import com.leaguex.app.data.repo.ProfileRepository
import com.leaguex.app.data.repo.TeamRepository
import com.leaguex.app.data.sync.SyncProcessor
import com.leaguex.app.data.sync.SyncScheduler
import com.leaguex.app.data.sync.Uploader

/**
 * The app's shared pieces, made once: connectivity, the phone's database, the connections to the backend, and the
 * repositories screens use. Tests make one with fakes instead (TestApp).
 */
class AppGraph(
    val context: Context,
    val connectivity: Connectivity,
    val db: LocalDb,
    val remotes: Remotes,
    /** Asks for the waiting changes to be uploaded (the real app schedules [SyncScheduler]; tests leave it be). */
    val requestSync: () -> Unit = {},
) {
    val auth: AuthRepository by lazy { AuthRepository(remotes.auth, db, connectivity) }
    val profiles: ProfileRepository by lazy { ProfileRepository(remotes.profiles, db, connectivity, auth, requestSync) }
    val picked: PickedCompetition by lazy { PickedCompetition(context) }
    val competitions: CompetitionRepository by lazy { CompetitionRepository(remotes.league, db, connectivity, auth, picked) }
    val teams: TeamRepository by lazy { TeamRepository(remotes.league, db, connectivity, auth) }
    val matches: MatchRepository by lazy { MatchRepository(remotes.league, db, connectivity, requestSync) }

    /** Uploaders for the kinds of change the core remotes don't cover (photos, Task 9). */
    val uploaders: MutableMap<String, Uploader> = mutableMapOf()
    val sync: SyncProcessor by lazy { SyncProcessor(db, remotes.league, remotes.profiles, remotes.auth, uploaders) }

    companion object {
        fun real(context: Context): AppGraph = AppGraph(
            context = context,
            connectivity = AndroidConnectivity(context),
            db = LocalDb.open(context),
            remotes = SupabaseRemotes { Backend.client(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) },
            requestSync = { SyncScheduler.request(context) },
        )
    }
}
