package com.leaguex.app

import android.content.Context
import com.leaguex.app.data.local.LocalDb
import com.leaguex.app.data.net.Connectivity
import com.leaguex.app.data.remote.Remotes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The application every Robolectric test runs in (robolectric.properties): the real app with an in-memory database,
 * a connectivity switch and fake servers, so no test reaches the internet.
 */
class TestApp : LeagueXApp() {
    override fun createGraph(): AppGraph = TestGraph.make(this)
}

object TestGraph {
    fun make(context: Context, connectivity: FakeConnectivity = FakeConnectivity()): AppGraph =
        AppGraph(context, connectivity, LocalDb.inMemory(context), FakeRemotes())
}

/** Online or offline, as a test sets it. */
class FakeConnectivity(online: Boolean = true) : Connectivity {
    val state = MutableStateFlow(online)
    override val online: StateFlow<Boolean> = state
}

/** The fake servers; later tasks give it a fake for each area. */
class FakeRemotes : Remotes
