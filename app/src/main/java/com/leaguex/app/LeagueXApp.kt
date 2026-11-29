package com.leaguex.app

import android.app.Application
import android.content.Context

/** The app itself: it builds the [AppGraph] that every screen reaches through [Context.graph]. */
open class LeagueXApp : Application() {

    /** Replaced only by tests, which install a graph of fakes. */
    lateinit var graph: AppGraph

    override fun onCreate() {
        super.onCreate()
        graph = createGraph()
    }

    protected open fun createGraph(): AppGraph = AppGraph.real(this)
}

/** The app's shared pieces, from any screen or service. */
val Context.graph: AppGraph get() = (applicationContext as LeagueXApp).graph
