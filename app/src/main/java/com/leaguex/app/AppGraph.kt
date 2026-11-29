package com.leaguex.app

import android.content.Context
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.AndroidConnectivity
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.Remotes
import com.leaguex.app.data.remote.SupabaseRemotes
import com.leaguex.app.data.repo.AuthRepository
import com.leaguex.app.data.repo.ProfileRepository

/**
 * The app's shared pieces, made once: connectivity, the phone's database, the connections to the backend, and the
 * repositories screens use. Tests make one with fakes instead (TestApp).
 */
class AppGraph(
    val context: Context,
    val connectivity: Connectivity,
    val db: LocalDb,
    val remotes: Remotes,
) {
    val auth: AuthRepository by lazy { AuthRepository(remotes.auth, db, connectivity) }
    val profiles: ProfileRepository by lazy { ProfileRepository(remotes.profiles, db, connectivity, auth) }

    companion object {
        fun real(context: Context): AppGraph = AppGraph(
            context = context,
            connectivity = AndroidConnectivity(context),
            db = LocalDb.open(context),
            remotes = SupabaseRemotes { Backend.client(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) },
        )
    }
}
