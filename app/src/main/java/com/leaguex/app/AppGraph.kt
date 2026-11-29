package com.leaguex.app

import android.content.Context
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.AndroidConnectivity
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.Backend
import com.leaguex.app.data.remote.Remotes
import com.leaguex.app.data.remote.SupabaseRemotes

/**
 * The app's shared pieces, made once: connectivity, the phone's database and the connections to the backend.
 * Repositories are built from these. Tests make one with fakes instead (TestApp).
 */
class AppGraph(
    val context: Context,
    val connectivity: Connectivity,
    val db: LocalDb,
    val remotes: Remotes,
) {
    companion object {
        fun real(context: Context): AppGraph = AppGraph(
            context = context,
            connectivity = AndroidConnectivity(context),
            db = LocalDb.open(context),
            remotes = SupabaseRemotes { Backend.client(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) },
        )
    }
}
