package com.leaguex.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage

/** Builds the one Supabase client the app talks to: accounts, tables, image storage and live updates. */
object Backend {

    /** Thrown when the app was built without the Supabase address or key in local.properties. */
    class NotSetUpException : IllegalStateException("LeagueX was built without its Supabase address and key")

    fun client(url: String, key: String): SupabaseClient {
        if (url.isBlank() || key.isBlank()) throw NotSetUpException()
        return createSupabaseClient(supabaseUrl = url, supabaseKey = key) {
            install(Auth)
            install(Postgrest)
            install(Storage)
            install(Realtime)
        }
    }
}

/** The app's connections to the backend, one per area. Tests swap in fakes. Later tasks add each area. */
interface Remotes

/** The real [Remotes], all built on one lazily made Supabase client. */
class SupabaseRemotes(client: () -> SupabaseClient) : Remotes {
    @Suppress("unused")
    private val supabase: SupabaseClient by lazy(client)
}
