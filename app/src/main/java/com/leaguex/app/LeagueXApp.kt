package com.leaguex.app

import android.app.Application
import android.content.Context
import com.leaguex.app.kit.Teams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The app itself: it builds the [AppGraph] that every screen reaches through [Context.graph]. */
open class LeagueXApp : Application() {

    /** Replaced only by tests, which install a graph of fakes. */
    lateinit var graph: AppGraph

    /** Work that lasts as long as the app: keeping shared lookups up to date. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        graph = createGraph()
        // Rows and cards draw a team from its id, so the team directory follows the phone's copy of the teams.
        scope.launch { graph.db.teams().observeAll().collect { teams -> Teams.current = teams.associateBy { it.id } } }
    }

    protected open fun createGraph(): AppGraph = AppGraph.real(this)
}

/** The app's shared pieces, from any screen or service. */
val Context.graph: AppGraph get() = (applicationContext as LeagueXApp).graph
